import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { execFileSync } from 'node:child_process';

const DATA_PATH = path.resolve('data/imi-academy-v3.json');

test('IMI-Academy v3 dataset satisfies exact counts, 20-point assignments, zero null lessonIds, HTTPS links, and zero duplicate IDs', () => {
  const raw = JSON.parse(fs.readFileSync(DATA_PATH, 'utf8'));
  assert.equal(raw.schemaVersion, 'IMI.Academy.3.0');
  const { cours } = raw;

  assert.equal(cours.levels.length, 6);
  assert.equal(cours.tracks.length, 25);
  assert.equal(cours.subjects.length, 5);
  assert.equal(cours.paths.length, 100);
  assert.equal(cours.lessons.length, 439);
  assert.equal(cours.exercises.length, 1317);
  assert.equal(cours.assignments.length, 101);
  assert.equal(cours.pastExams.length, 11);
  assert.equal(cours.references.length, 103);

  // Check zero duplicate IDs in every collection
  for (const [key, list] of Object.entries({
    levels: cours.levels,
    tracks: cours.tracks,
    subjects: cours.subjects,
    paths: cours.paths,
    lessons: cours.lessons,
    exercises: cours.exercises,
    assignments: cours.assignments,
    pastExams: cours.pastExams,
    references: cours.references,
  })) {
    const ids = list.map(x => x.id);
    assert.equal(new Set(ids).size, ids.length, `Duplicate ID in ${key}`);
  }

  // Exact assignment task sums == maxPoints (20), zero null lessonId, valid lessonIds[]
  let nullLessonTasks = 0;
  for (const a of cours.assignments) {
    assert.equal(a.maxPoints, 20, `Assignment ${a.id} maxPoints must be 20`);
    assert.ok(a.semester === 1 || a.semester === 2, `Assignment ${a.id} must specify semester 1 or 2`);
    const sum = a.tasks.reduce((acc, t) => acc + Number(t.points || 0), 0);
    assert.ok(Math.abs(sum - 20) < 0.001, `Assignment ${a.id} tasks sum ${sum} != 20`);
    for (const t of a.tasks) {
      if (!t.lessonId) nullLessonTasks++;
      assert.ok(Array.isArray(t.lessonIds) && t.lessonIds.length >= 1, `Task ${a.id}#${t.order} missing lessonIds[]`);
    }
  }
  assert.equal(nullLessonTasks, 0);

  // Misaligned 2BAC-MATH-12/13/14 removed from LET/SH/ECO/SGC, kept on scientific tracks
  for (const lid of ['2BAC-MATH-12', '2BAC-MATH-13', '2BAC-MATH-14']) {
    const l = cours.lessons.find(x => x.id === lid);
    assert.ok(l, `Missing ${lid}`);
    for (const sci of ['2BAC-SMA', '2BAC-SMB', '2BAC-PC', '2BAC-SVT', '2BAC-AGR', '2BAC-STE', '2BAC-STM']) {
      assert.ok(l.trackIds.includes(sci), `${lid} missing from scientific track ${sci}`);
    }
    for (const nonSci of ['2BAC-LET', '2BAC-SH', '2BAC-ECO', '2BAC-SGC']) {
      assert.ok(!l.trackIds.includes(nonSci), `${lid} must be removed from ${nonSci}`);
    }
  }

  // Previously empty/sparse tracks now populated
  for (const pid of ['1BAC-PRO-FR', '2BAC-PRO-MATH', '2BAC-PRO-PC']) {
    const p = cours.paths.find(x => x.id === pid);
    assert.ok(p && p.lessonIds.length >= 10, `${pid} must have >=10 lessons`);
    assert.ok(p.assignmentIds.length >= 2, `${pid} must have >=2 assignments`);
    assert.ok(p.referenceIds.length >= 1, `${pid} must have >=1 reference`);
  }

  // All pastExams & references use HTTPS
  for (const exam of cours.pastExams) {
    assert.ok(exam.url.startsWith('https://'), `Non-HTTPS exam URL: ${exam.id}`);
  }
  for (const ref of cours.references) {
    assert.ok(ref.url.startsWith('https://'), `Non-HTTPS ref URL: ${ref.id}`);
  }

  // Exact pastExams categories
  assert.equal(cours.pastExams.filter(e => e.category === 'local').length, 1);
  assert.equal(cours.pastExams.filter(e => e.category === 'regional').length, 4);
  assert.equal(cours.pastExams.filter(e => e.category === 'national').length, 6);

  // Importer dry-run validate succeeds cleanly
  const out = execFileSync(process.execPath, ['scripts/import-imi-academy.cjs', '--validate'], {
    encoding: 'utf8',
  });
  assert.match(out, /ok/i);
});

test('Bundled Android and Web copies of IMI-Academy JSON are byte-identical to data/imi-academy-v3.json', () => {
  const base = fs.readFileSync('data/imi-academy-v3.json');
  const androidCopy = fs.readFileSync('app/src/main/assets/academy/imi_academy_v1.json');
  const webCopy = fs.readFileSync('web/public/data/imi-academy-v1.json');
  assert.ok(base.equals(androidCopy), 'Android bundled JSON differs from data/imi-academy-v3.json');
  assert.ok(base.equals(webCopy), 'Web bundled JSON differs from data/imi-academy-v3.json');
});
