#!/usr/bin/env node
/**
 * Dedicated validator, coverage-gap reporter, and idempotent Firestore metadata
 * importer for IMI Academy schemaVersion "IMI.Academy.1.0" (data/imi-academy-v1.json).
 *
 * Design notes:
 * - Does NOT touch or overwrite legacy data/curriculum.json or scripts/seed-curriculum.cjs.
 * - Imports ONLY compact index/hierarchy metadata into Firestore (never the entire 955 KB JSON
 *   in a single document, and keeps Spark plan read/write costs minimal).
 * - Uses deterministic stable IDs so repeated runs are strictly idempotent (zero duplicates).
 * - Preserves admin review/publish gating: newly created curriculumNodes start hidden with
 *   needsReview: true; existing admin-approved nodes keep their existing status/createdAt.
 * - Accepts an explicit --input=<path> (default data/imi-academy-v1.json) and refuses to
 *   double-import both JSON and TXT sources in the same run.
 */
'use strict';

const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const { createRequire } = require('node:module');

const EXPECTED_LEVELS = ['1AC', '2AC', '3AC', 'TC', '1BAC', '2BAC'];
const EXPECTED_SUBJECTS = ['MATH', 'FR', 'EN', 'PC', 'SVT'];
const ALLOWED_PAST_EXAM_CATEGORIES = new Set(['local', 'regional', 'national']);
const ALLOWED_SCHEMAS = new Set(['IMI.Academy.1.0', 'IMI.Academy.3.0']);

function getArg(name) {
  const prefix = `--${name}=`;
  const found = process.argv.find(a => a.startsWith(prefix));
  return found ? found.slice(prefix.length) : '';
}

function isValidHttpsUrl(raw) {
  if (typeof raw !== 'string' || !raw.trim()) return false;
  try {
    const parsed = new URL(raw.trim());
    return parsed.protocol === 'https:' && Boolean(parsed.hostname) && !parsed.username && !parsed.password;
  } catch {
    return false;
  }
}

function stableFirestoreId(prefix, rawId) {
  const slug = String(rawId || '')
    .toLowerCase()
    .replace(/[^a-z0-9_-]+/g, '-')
    .replace(/^-+|-+$/g, '');
  const candidate = `${prefix}_${slug}`;
  if (candidate.length >= 3 && candidate.length <= 100 && /^[a-z0-9][a-z0-9_-]{1,100}$/.test(candidate)) {
    return candidate;
  }
  const hash = crypto.createHash('sha256').update(`${prefix}:${rawId}`).digest('hex').slice(0, 20);
  return `${prefix}_${hash}`;
}

function assertUniqueIds(items, label, errors) {
  const seen = new Set();
  for (const item of items) {
    if (!item || typeof item.id !== 'string' || !item.id.trim()) {
      errors.push(`${label}: item missing valid string id`);
      continue;
    }
    if (seen.has(item.id)) {
      errors.push(`${label}: duplicate id "${item.id}"`);
    }
    seen.add(item.id);
  }
  return seen;
}

function validateAcademyPackage(data) {
  const errors = [];
  const warnings = [];

  if (!data || typeof data !== 'object') {
    return { ok: false, errors: ['Root JSON payload must be an object.'], warnings, stats: null };
  }
  if (!ALLOWED_SCHEMAS.has(data.schemaVersion)) {
    errors.push(`Expected schemaVersion in ${[...ALLOWED_SCHEMAS].join(', ')}, got "${data.schemaVersion}".`);
  }
  const cours = data.cours;
  if (!cours || typeof cours !== 'object') {
    return { ok: false, errors: [...errors, 'Missing "cours" object.'], warnings, stats: null };
  }

  for (const key of ['levels', 'tracks', 'subjects', 'paths', 'lessons', 'exercises', 'assignments', 'pastExams', 'references']) {
    if (!Array.isArray(cours[key])) {
      errors.push(`cours.${key} must be an array.`);
    }
  }
  if (errors.length > 0) {
    return { ok: false, errors, warnings, stats: null };
  }

  const levelIds = assertUniqueIds(cours.levels, 'levels', errors);
  const trackIds = assertUniqueIds(cours.tracks, 'tracks', errors);
  const subjectIds = assertUniqueIds(cours.subjects, 'subjects', errors);
  const pathIds = assertUniqueIds(cours.paths, 'paths', errors);
  const lessonIds = assertUniqueIds(cours.lessons, 'lessons', errors);
  const exerciseIds = assertUniqueIds(cours.exercises, 'exercises', errors);
  const assignmentIds = assertUniqueIds(cours.assignments, 'assignments', errors);
  const pastExamIds = assertUniqueIds(cours.pastExams, 'pastExams', errors);
  const referenceIds = assertUniqueIds(cours.references, 'references', errors);

  // Enforce exact 6 levels and exact 5 subjects
  if (levelIds.size !== EXPECTED_LEVELS.length || !EXPECTED_LEVELS.every(id => levelIds.has(id))) {
    errors.push(`Levels must be exactly ${EXPECTED_LEVELS.join(', ')}; got ${[...levelIds].join(', ')}.`);
  }
  if (subjectIds.size !== EXPECTED_SUBJECTS.length || !EXPECTED_SUBJECTS.every(id => subjectIds.has(id))) {
    errors.push(`Subjects must be exactly ${EXPECTED_SUBJECTS.join(', ')}; got ${[...subjectIds].join(', ')}.`);
  }

  const lessonMap = new Map(cours.lessons.map(l => [l.id, l]));
  const exerciseMap = new Map(cours.exercises.map(e => [e.id, e]));
  const assignmentMap = new Map(cours.assignments.map(a => [a.id, a]));
  const pastExamMap = new Map(cours.pastExams.map(e => [e.id, e]));

  // Tracks validation
  for (const track of cours.tracks) {
    if (!levelIds.has(track.levelId)) {
      errors.push(`track ${track.id}: unknown levelId "${track.levelId}"`);
    }
    if (!Array.isArray(track.subjectIds) || track.subjectIds.length === 0) {
      errors.push(`track ${track.id}: subjectIds must be non-empty array`);
    } else {
      for (const sid of track.subjectIds) {
        if (!subjectIds.has(sid)) {
          errors.push(`track ${track.id}: unknown subjectId "${sid}"`);
        }
      }
    }
    if (track.kind === 'resourceGroup') {
      warnings.push(`track ${track.id} is marked as kind="resourceGroup" (partial resources).`);
    }
  }

  // Lessons validation
  for (const lesson of cours.lessons) {
    if (!levelIds.has(lesson.levelId)) errors.push(`lesson ${lesson.id}: invalid levelId "${lesson.levelId}"`);
    if (!subjectIds.has(lesson.subjectId)) errors.push(`lesson ${lesson.id}: invalid subjectId "${lesson.subjectId}"`);
    if (typeof lesson.title !== 'string' || !lesson.title.trim()) errors.push(`lesson ${lesson.id}: empty title`);
    if (typeof lesson.lesson !== 'string' || !lesson.lesson.trim()) errors.push(`lesson ${lesson.id}: empty lesson body`);
    for (const eid of (lesson.exerciseIds || [])) {
      if (!exerciseIds.has(eid)) errors.push(`lesson ${lesson.id}: missing exerciseId "${eid}"`);
    }
  }

  // Exercises validation
  for (const ex of cours.exercises) {
    const parentLesson = lessonMap.get(ex.lessonId);
    if (!parentLesson) {
      errors.push(`exercise ${ex.id}: references unknown lessonId "${ex.lessonId}"`);
    }
    if (typeof ex.question !== 'string' || !ex.question.trim()) {
      errors.push(`exercise ${ex.id}: empty question`);
    }
    if (typeof ex.solution !== 'string' || !ex.solution.trim()) {
      errors.push(`exercise ${ex.id}: empty solution`);
    }
  }

  // Assignments validation
  let assignmentTasksCount = 0;
  let assignmentTasksNullLesson = 0;
  for (const a of cours.assignments) {
    if (!levelIds.has(a.levelId)) errors.push(`assignment ${a.id}: invalid levelId "${a.levelId}"`);
    if (!subjectIds.has(a.subjectId)) errors.push(`assignment ${a.id}: invalid subjectId "${a.subjectId}"`);
    if (a.maxPoints !== 20) errors.push(`assignment ${a.id}: expected maxPoints=20, got ${a.maxPoints}`);
    if (!Array.isArray(a.tasks) || a.tasks.length === 0) {
      errors.push(`assignment ${a.id}: empty tasks`);
      continue;
    }
    let totalPoints = 0;
    for (const task of a.tasks) {
      assignmentTasksCount += 1;
      if (task.lessonId === null || task.lessonId === undefined) {
        assignmentTasksNullLesson += 1;
      } else if (!lessonIds.has(task.lessonId)) {
        errors.push(`assignment ${a.id} task ${task.order}: unknown lessonId "${task.lessonId}"`);
      }
      totalPoints += Number(task.points || 0);
      if (typeof task.question !== 'string' || !task.question.trim()) {
        errors.push(`assignment ${a.id} task ${task.order}: empty question`);
      }
      if (typeof task.solution !== 'string' || !task.solution.trim()) {
        errors.push(`assignment ${a.id} task ${task.order}: empty solution`);
      }
    }
    if (totalPoints !== a.maxPoints) {
      errors.push(`assignment ${a.id}: task points sum ${totalPoints} != maxPoints ${a.maxPoints}`);
    }
  }

  // Past exams validation
  const pastExamsByCategory = { local: 0, regional: 0, national: 0 };
  for (const exam of cours.pastExams) {
    if (!levelIds.has(exam.levelId)) errors.push(`pastExam ${exam.id}: invalid levelId "${exam.levelId}"`);
    if (!subjectIds.has(exam.subjectId)) errors.push(`pastExam ${exam.id}: invalid subjectId "${exam.subjectId}"`);
    if (!ALLOWED_PAST_EXAM_CATEGORIES.has(exam.category)) {
      errors.push(`pastExam ${exam.id}: invalid category "${exam.category}"`);
    } else {
      pastExamsByCategory[exam.category] += 1;
    }
    if (!Number.isInteger(exam.year) || exam.year < 2000 || exam.year > 2035) {
      errors.push(`pastExam ${exam.id}: invalid year "${exam.year}"`);
    }
    if (!isValidHttpsUrl(exam.url)) {
      errors.push(`pastExam ${exam.id}: invalid HTTPS URL "${exam.url}"`);
    }
  }

  // References validation
  for (const ref of cours.references) {
    if (!levelIds.has(ref.levelId)) errors.push(`reference ${ref.id}: invalid levelId "${ref.levelId}"`);
    if (!trackIds.has(ref.trackId)) errors.push(`reference ${ref.id}: invalid trackId "${ref.trackId}"`);
    if (!subjectIds.has(ref.subjectId)) errors.push(`reference ${ref.id}: invalid subjectId "${ref.subjectId}"`);
    if (!isValidHttpsUrl(ref.url)) errors.push(`reference ${ref.id}: invalid HTTPS URL "${ref.url}"`);
  }

  // Paths integrity validation (order & cross-references)
  for (const p of cours.paths) {
    if (!levelIds.has(p.levelId)) errors.push(`path ${p.id}: unknown levelId "${p.levelId}"`);
    if (!trackIds.has(p.trackId)) errors.push(`path ${p.id}: unknown trackId "${p.trackId}"`);
    if (!subjectIds.has(p.subjectId)) errors.push(`path ${p.id}: unknown subjectId "${p.subjectId}"`);
    const pathLessonSet = new Set(p.lessonIds || []);
    for (const lid of (p.lessonIds || [])) {
      const l = lessonMap.get(lid);
      if (!l) {
        errors.push(`path ${p.id}: missing lessonId "${lid}"`);
      } else if (l.levelId !== p.levelId || l.subjectId !== p.subjectId) {
        errors.push(`path ${p.id}: lesson ${lid} mismatched level/subject`);
      }
    }
    for (const eid of (p.exerciseIds || [])) {
      const e = exerciseMap.get(eid);
      if (!e) {
        errors.push(`path ${p.id}: missing exerciseId "${eid}"`);
      } else if (!pathLessonSet.has(e.lessonId)) {
        errors.push(`path ${p.id}: exercise ${eid} lessonId "${e.lessonId}" not in path.lessonIds`);
      }
    }
    for (const aid of (p.assignmentIds || [])) {
      const a = assignmentMap.get(aid);
      if (!a) {
        errors.push(`path ${p.id}: missing assignmentId "${aid}"`);
      } else if (a.levelId !== p.levelId || a.subjectId !== p.subjectId) {
        errors.push(`path ${p.id}: assignment ${aid} mismatched level/subject`);
      }
    }
    for (const xid of (p.pastExamIds || [])) {
      const x = pastExamMap.get(xid);
      if (!x) {
        errors.push(`path ${p.id}: missing pastExamId "${xid}"`);
      } else if (x.levelId !== p.levelId || x.subjectId !== p.subjectId) {
        errors.push(`path ${p.id}: pastExam ${xid} mismatched level/subject`);
      }
    }
    for (const rid of (p.referenceIds || [])) {
      if (!referenceIds.has(rid)) {
        errors.push(`path ${p.id}: missing referenceId "${rid}"`);
      }
    }
  }

  // Validate live/video policy declarations
  if (data.video) {
    if (data.video.directUpload !== false) {
      errors.push('video.directUpload must remain false.');
    }
    if (data.video.manualUrlPublish !== false) {
      errors.push('video.manualUrlPublish must remain false.');
    }
    if (!Array.isArray(data.video.allowedOrigins)
      || data.video.allowedOrigins.length !== 1
      || data.video.allowedOrigins[0] !== 'live_replay') {
      errors.push('video.allowedOrigins must be exactly ["live_replay"].');
    }
  }

  const stats = {
    schemaVersion: data.schemaVersion,
    levels: levelIds.size,
    tracks: trackIds.size,
    subjects: subjectIds.size,
    paths: pathIds.size,
    lessons: lessonIds.size,
    exercises: exerciseIds.size,
    assignments: assignmentIds.size,
    assignmentTasks: assignmentTasksCount,
    assignmentTasksNullLesson,
    pastExams: pastExamIds.size,
    pastExamsByCategory,
    references: referenceIds.size,
  };

  return { ok: errors.length === 0, errors, warnings, stats };
}

function buildCoverageGapReportMarkdown(data, stats) {
  const cours = data.cours;
  const trackMap = new Map(cours.tracks.map(t => [t.id, t]));
  const lines = [];
  lines.push('# تقرير فجوات تغطية منهج أكاديمية IMI (النسخة IMI.Academy.1.0)');
  lines.push('');
  lines.push('> **ملاحظة أمانة تعليمية:** `scope.curriculumCoverage` = `' + (data.scope?.curriculumCoverage ?? 'partial') + '`، `reviewRequired` = `' + String(data.scope?.reviewRequired ?? true) + '`. هذا الترتيب مقترح للتصفح وليس برنامجاً وزارياً مصادقاً رسمياً.');
  lines.push('');
  lines.push('## 1. ملخص الأعداد الفعلية (من الملف الوحيد `IMI-Academy.json`)');
  lines.push('');
  lines.push('| العنصر | العدد الفعلي |');
  lines.push('|---|---:|');
  lines.push(`| المستويات الدراسية (1AC → 2BAC) | ${stats.levels} |`);
  lines.push(`| الشعب والمسالك (tracks) | ${stats.tracks} |`);
  lines.push(`| المواد الدراسية (MATH, FR, EN, PC, SVT) | ${stats.subjects} |`);
  lines.push(`| المسارات التعليمية (paths) | ${stats.paths} |`);
  lines.push(`| الدروس (lessons) | ${stats.lessons} |`);
  lines.push(`| التمارين (exercises — 3 لكل درس) | ${stats.exercises} |`);
  lines.push(`| الفروض المحروسة (assignments — /20) | ${stats.assignments} |`);
  lines.push(`| مهام الفروض (tasks) | ${stats.assignmentTasks} (منها ${stats.assignmentTasksNullLesson} بـ \`lessonId: null\`) |`);
  lines.push(`| الامتحانات السابقة (روابط PDF خارجية) | ${stats.pastExams} (محلي: ${stats.pastExamsByCategory.local}، جهوي: ${stats.pastExamsByCategory.regional}، وطني: ${stats.pastExamsByCategory.national}) |`);
  lines.push(`| المراجع الخارجية (references) | ${stats.references} |`);
  lines.push('');
  lines.push('## 2. المسارات ذات الموارد الجزئية (`resourceGroup`)');
  lines.push('');
  const resourceGroups = cours.tracks.filter(t => t.kind === 'resourceGroup');
  if (resourceGroups.length === 0) {
    lines.push('- لا توجد مجموعات موارد جزئية.');
  } else {
    for (const rg of resourceGroups) {
      lines.push(`- **${rg.id}** (${rg.label?.ar || rg.label?.fr || rg.id}): المواد المشمولة فقط = \`${(rg.subjectIds || []).join(', ')}\`.`);
    }
  }
  lines.push('');
  lines.push('## 3. توزيع المسارات والمواد بدون امتحانات سابقة أو بموارد ناقصة');
  lines.push('');
  const noPastExams = cours.paths.filter(p => !p.pastExamIds || p.pastExamIds.length === 0);
  const noAssignments = cours.paths.filter(p => !p.assignmentIds || p.assignmentIds.length === 0);
  const lowLessons = cours.paths.filter(p => (p.lessonIds || []).length < 5);
  lines.push(`- مسارات بدون امتحانات سابقة (PDF خارجي): **${noPastExams.length}** من أصل **${cours.paths.length}** مساراً.`);
  lines.push(`- مسارات بدون فروض محروسة (/20): **${noAssignments.length}** من أصل **${cours.paths.length}** مساراً.`);
  lines.push(`- مسارات تحتوي أقل من 5 دروس: **${lowLessons.length}** مساراً.`);
  if (lowLessons.length > 0) {
    lines.push('');
    lines.push('| المسار | المستوى | الشعبة | المادة | عدد الدروس | الفروض | الامتحانات السابقة |');
    lines.push('|---|---|---|---|---:|---:|---:|');
    for (const p of lowLessons) {
      const tr = trackMap.get(p.trackId);
      const trLabel = tr?.label?.fr || p.trackId;
      lines.push(`| \`${p.id}\` | ${p.levelId} | ${trLabel} | ${p.subjectId} | ${(p.lessonIds || []).length} | ${(p.assignmentIds || []).length} | ${(p.pastExamIds || []).length} |`);
    }
  }
  lines.push('');
  lines.push('## 4. تغطية المستويات والمواد (جدول شامل)');
  lines.push('');
  lines.push('| المستوى | المادة | عدد المسارات | مجموع الدروس (فريدة) | مجموع الفروض (فريدة) | مجموع الامتحانات السابقة |');
  lines.push('|---|---|---:|---:|---:|---:|');
  for (const lvl of cours.levels) {
    for (const subj of cours.subjects) {
      const matchingPaths = cours.paths.filter(p => p.levelId === lvl.id && p.subjectId === subj.id);
      if (matchingPaths.length === 0) continue;
      const uniqLessons = new Set(matchingPaths.flatMap(p => p.lessonIds || []));
      const uniqAssignments = new Set(matchingPaths.flatMap(p => p.assignmentIds || []));
      const uniqExams = new Set(matchingPaths.flatMap(p => p.pastExamIds || []));
      lines.push(`| ${lvl.id} | ${subj.id} | ${matchingPaths.length} | ${uniqLessons.size} | ${uniqAssignments.size} | ${uniqExams.size} |`);
    }
  }
  lines.push('');
  lines.push('## 5. محاور تحتاج مراجعة بشرية وتوسيع لاحقاً');
  lines.push('');
  lines.push('- **مراجعة تربوية مطلوبة:** جميع الدروس والتمارين والفروض تحتاج مراجعة من أساتذة متخصصين قبل إعلان التغطية الوزارية الكاملة.');
  lines.push('- **المسالك المهنية (`1BAC-PRO`, `2BAC-PRO`):** تغطي مواد جزئية فقط وتُعرض كـ `resourceGroup` مع تنبيه واضح للمتعلم.');
  lines.push('- **الامتحانات السابقة:** حالياً **11** رابط PDF خارجي فقط (محلي 1، جهوي 4، وطني 6). يحتاج التطبيق إضافة امتحانات إضافية للمستويات `3AC` و`1BAC` و`2BAC` بجميع الشعب، علماً أن الروابط الخارجية قد تتغير أو يتوقف الموقع المضيف لها.');
  lines.push('- **الهندسة الفضائية / الاحتمالات / الإحصاء / الجيولوجيا / الوراثة / المؤلفات الأدبية / القواعد:** يُنصح بتدقيق عمق التغطية حسب الإطار المرجعي المغربي الرسمي لكل مسلك (خاصة `2BAC-SMA/SMB`, `2BAC-PC`, `2BAC-SVT`, `2BAC-LET/SH`).');
  lines.push('- **تكلفة البيانات:** تم تجميع المنهج محلياً (`app/src/main/assets/academy/imi_academy_v1.json` و`web/public/data/imi-academy-v1.json`) دون تخزين الملف الكامل في مستند Firestore واحد، التزاماً بخطة Spark المجانية.');
  lines.push('');
  return lines.join('\n');
}

function buildCurriculumIndexDocs(data) {
  const cours = data.cours;
  const docs = [];

  const schemaVer = data.schemaVersion || 'IMI.Academy.3.0';

  for (const lvl of cours.levels) {
    docs.push({
      collection: 'curriculumNodes',
      id: stableFirestoreId('imi_v1_lvl', lvl.id),
      payload: {
        id: stableFirestoreId('imi_v1_lvl', lvl.id),
        packageId: lvl.id,
        parentId: null,
        type: 'level',
        nameAr: lvl.label?.ar || lvl.id,
        nameFr: lvl.label?.fr || lvl.id,
        language: 'mixed',
        order: Number(lvl.order || 0),
        needsReview: true,
        status: 'hidden',
        sourceSchema: schemaVer,
      },
    });
  }

  for (const track of cours.tracks) {
    docs.push({
      collection: 'curriculumNodes',
      id: stableFirestoreId('imi_v1_trk', track.id),
      payload: {
        id: stableFirestoreId('imi_v1_trk', track.id),
        packageId: track.id,
        parentId: stableFirestoreId('imi_v1_lvl', track.levelId),
        type: 'track',
        kind: track.kind || 'track',
        nameAr: track.label?.ar || track.id,
        nameFr: track.label?.fr || track.id,
        language: 'fr',
        order: Number(track.order || 0),
        needsReview: true,
        status: 'hidden',
        sourceSchema: schemaVer,
      },
    });
  }

  const subjectById = new Map(cours.subjects.map(s => [s.id, s]));
  for (const p of cours.paths) {
    const subj = subjectById.get(p.subjectId);
    const subjNodeId = stableFirestoreId('imi_v1_sub', `${p.trackId}_${p.subjectId}`);
    docs.push({
      collection: 'curriculumNodes',
      id: subjNodeId,
      payload: {
        id: subjNodeId,
        packageId: p.id,
        levelPackageId: p.levelId,
        trackPackageId: p.trackId,
        subjectPackageId: p.subjectId,
        parentId: stableFirestoreId('imi_v1_trk', p.trackId),
        type: 'subject',
        nameAr: subj?.label?.ar || p.subjectId,
        nameFr: subj?.label?.fr || p.subjectId,
        language: p.subjectId === 'EN' ? 'en' : 'fr',
        order: Number(subj?.order || 0),
        lessonsCount: (p.lessonIds || []).length,
        exercisesCount: (p.exerciseIds || []).length,
        assignmentsCount: (p.assignmentIds || []).length,
        pastExamsCount: (p.pastExamIds || []).length,
        referencesCount: (p.referenceIds || []).length,
        needsReview: true,
        status: 'hidden',
        sourceSchema: schemaVer,
      },
    });

    docs.push({
      collection: 'academyCatalogPaths',
      id: stableFirestoreId('imi_v1_path', p.id),
      payload: {
        id: p.id,
        levelId: p.levelId,
        trackId: p.trackId,
        subjectId: p.subjectId,
        lessonCount: (p.lessonIds || []).length,
        exerciseCount: (p.exerciseIds || []).length,
        assignmentCount: (p.assignmentIds || []).length,
        pastExamCount: (p.pastExamIds || []).length,
        referenceCount: (p.referenceIds || []).length,
        sourceSchema: schemaVer,
      },
    });
  }

  return docs;
}

async function importToFirestore(docs, projectId, isEmulator) {
  const requireFunctions = createRequire(require.resolve('../functions/package.json'));
  const { initializeApp, getApps } = requireFunctions('firebase-admin/app');
  const { getFirestore, FieldValue } = requireFunctions('firebase-admin/firestore');

  if (!getApps().length) initializeApp({ projectId });
  const db = isEmulator ? getFirestore() : getFirestore('(default)');

  let created = 0;
  let updated = 0;
  let batch = db.batch();
  let pending = 0;

  for (const item of docs) {
    const ref = db.collection(item.collection).doc(item.id);
    const existing = await ref.get();
    if (existing.exists) {
      updated += 1;
      // Preserve admin review status & createdAt on existing nodes!
      const merged = { ...item.payload };
      if (item.collection === 'curriculumNodes') {
        delete merged.status;
        delete merged.needsReview;
      }
      batch.set(ref, {
        ...merged,
        createdAt: existing.get('createdAt') || FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      }, { merge: true });
    } else {
      created += 1;
      batch.set(ref, {
        ...item.payload,
        createdAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      });
    }
    pending += 1;
    if (pending >= 350) {
      await batch.commit();
      batch = db.batch();
      pending = 0;
    }
  }
  if (pending > 0) await batch.commit();
  return { created, updated, total: docs.length };
}

async function main() {
  const mode = process.argv[2] || '--validate';
  const defaultInput = fs.existsSync(path.resolve(process.cwd(), 'data/imi-academy-v3.json'))
    ? 'data/imi-academy-v3.json'
    : 'data/imi-academy-v1.json';
  const inputPath = path.resolve(process.cwd(), getArg('input') || defaultInput);
  const reportPath = path.resolve(process.cwd(), getArg('report') || 'docs/IMI-ACADEMY-COVERAGE-GAPS-AR.md');

  if (!fs.existsSync(inputPath)) {
    throw new Error(`Input file not found: ${inputPath}`);
  }
  const raw = fs.readFileSync(inputPath, 'utf8');
  const data = JSON.parse(raw);

  const validation = validateAcademyPackage(data);
  if (!validation.ok) {
    process.stderr.write(`Validation FAILED (${validation.errors.length} errors):\n`);
    for (const err of validation.errors) process.stderr.write(`  - ${err}\n`);
    process.exitCode = 1;
    return;
  }

  const indexDocs = buildCurriculumIndexDocs(data);
  if (mode === '--validate' || mode === '--dry-run' || mode === '--write-report') {
    if (mode === '--write-report' || getArg('report')) {
      fs.mkdirSync(path.dirname(reportPath), { recursive: true });
      fs.writeFileSync(reportPath, buildCoverageGapReportMarkdown(data, validation.stats), 'utf8');
    }
    process.stdout.write(JSON.stringify({
      ok: true,
      mode,
      stats: validation.stats,
      warningsCount: validation.warnings.length,
      warnings: validation.warnings,
      indexDocsPlanned: indexDocs.length,
      note: 'Dry-run/validation completed; no Firestore documents were written.',
    }, null, 2) + '\n');
    return;
  }

  const isEmulator = mode === '--emulator';
  const isProduction = mode === '--production';
  const projectId = getArg('project') || process.env.GCLOUD_PROJECT || '';
  if (!isEmulator && !isProduction) {
    throw new Error('Use --validate, --dry-run, --write-report, --emulator, or --production explicitly.');
  }
  if (isEmulator && (!process.env.FIRESTORE_EMULATOR_HOST || !projectId.startsWith('demo-'))) {
    throw new Error('Emulator mode requires FIRESTORE_EMULATOR_HOST and a demo-* --project.');
  }
  if (isProduction && (process.env.FIRESTORE_EMULATOR_HOST || projectId !== 'imi-indroid' || getArg('confirm') !== 'imi-indroid')) {
    throw new Error('Production mode requires no emulator and --project=imi-indroid --confirm=imi-indroid.');
  }

  const result = await importToFirestore(indexDocs, projectId, isEmulator);
  process.stdout.write(JSON.stringify({
    ok: true,
    mode,
    projectId,
    stats: validation.stats,
    imported: result,
  }, null, 2) + '\n');
}

if (require.main === module) {
  main().catch(err => {
    process.stderr.write(`${err.stack || err}\n`);
    process.exitCode = 1;
  });
}

module.exports = {
  validateAcademyPackage,
  buildCurriculumIndexDocs,
  buildCoverageGapReportMarkdown,
  stableFirestoreId,
};
