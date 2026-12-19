import type { App } from "firebase-admin/app";
import { getAuth } from "firebase-admin/auth";
import { FieldValue, Timestamp, type Firestore } from "firebase-admin/firestore";
import { CoreError } from "../../../../functions/src/shared/serverCore";
import { serverFirestore } from "./firebase-project";

const SAFE_ID_RE = /^[A-Za-z0-9_-]{2,128}$/;
const NODE_ID_RE = /^[a-z0-9][a-z0-9_-]{1,100}$/;
const VALID_REACTIONS = new Set(["like", "heart", "useful", "question"]);

function isValidExternalHttpsMediaUrl(rawUrl: string): boolean {
  let parsed: URL;
  try {
    parsed = new URL(rawUrl);
  } catch {
    return false;
  }
  if (parsed.protocol !== "https:" || !parsed.hostname || parsed.username || parsed.password) {
    return false;
  }
  const host = parsed.hostname.toLowerCase();
  if (
    host === "youtu.be" ||
    host.endsWith(".youtu.be") ||
    host === "youtube.com" ||
    host.endsWith(".youtube.com") ||
    host === "youtube-nocookie.com" ||
    host.endsWith(".youtube-nocookie.com")
  ) {
    return false;
  }
  return true;
}

async function assertVerifiedTeacherWithPage(app: App, db: Firestore, uid: string): Promise<string> {
  const [userRecord, profileSnap] = await Promise.all([
    getAuth(app).getUser(uid),
    db.doc(`teacherProfiles/${uid}`).get(),
  ]);
  if (userRecord.customClaims?.teacherVerified !== true) {
    throw new CoreError("permission-denied", "يجب توثيق حساب الأستاذ أولاً.");
  }
  const displayName = typeof profileSnap.get("displayName") === "string"
    ? (profileSnap.get("displayName") as string).trim()
    : "";
  if (!profileSnap.exists || profileSnap.get("published") !== true || !displayName) {
    throw new CoreError("failed-precondition", "أكمل صفحة الأستاذ المنشورة قبل إنشاء المحتوى أو البث.");
  }
  return displayName;
}

async function assertPublishedCurriculumPair(db: Firestore, levelId: string, subjectId: string): Promise<string> {
  if (!NODE_ID_RE.test(levelId) || !NODE_ID_RE.test(subjectId)) {
    throw new CoreError("invalid-argument", "اختيارات المستوى أو المادة غير صالحة.");
  }
  const [levelSnap, subjectSnap] = await Promise.all([
    db.doc(`curriculumNodes/${levelId}`).get(),
    db.doc(`curriculumNodes/${subjectId}`).get(),
  ]);
  if (
    !levelSnap.exists ||
    levelSnap.get("status") !== "published" ||
    levelSnap.get("needsReview") === true ||
    levelSnap.get("type") !== "level"
  ) {
    throw new CoreError("failed-precondition", "المستوى الدراسي المختار غير منشور.");
  }
  if (
    !subjectSnap.exists ||
    subjectSnap.get("status") !== "published" ||
    subjectSnap.get("needsReview") === true ||
    subjectSnap.get("type") !== "subject"
  ) {
    throw new CoreError("failed-precondition", "المادة المختارة غير منشورة.");
  }
  return typeof subjectSnap.get("nameAr") === "string" ? (subjectSnap.get("nameAr") as string) : "";
}

export async function handleCreateLiveSession(app: App, uid: string, body: Record<string, unknown>) {
  const db = serverFirestore(app);
  const teacherName = await assertVerifiedTeacherWithPage(app, db, uid);
  const title = typeof body.title === "string" ? body.title.trim() : "";
  if (title.length < 3 || title.length > 120) {
    throw new CoreError("invalid-argument", "عنوان الحصة يجب أن يكون بين 3 و120 حرفاً.");
  }
  const levelId = typeof body.levelId === "string" ? body.levelId.trim() : "";
  const subjectId = typeof body.subjectId === "string" ? body.subjectId.trim() : "";
  const resolvedSubject = await assertPublishedCurriculumPair(db, levelId, subjectId);
  const profile = await db.doc(`teacherProfiles/${uid}`).get();
  if (!profile.get("levelIds")?.includes(levelId) || !profile.get("subjectIds")?.includes(subjectId)) {
    throw new CoreError("failed-precondition", "احفظ المستوى والمادة في ملفك أولاً.");
  }
  const subject = await db.doc(`curriculumNodes/${subjectId}`).get();
  const parent = subject.get("parentId");
  if (parent !== levelId) {
    if (typeof parent !== "string" || !NODE_ID_RE.test(parent)) {
      throw new CoreError("invalid-argument", "المادة غير مرتبطة بمسار صالح.");
    }
    const track = await db.doc(`curriculumNodes/${parent}`).get();
    if (track.get("type") !== "track" || track.get("parentId") !== levelId ||
        track.get("status") !== "published" || track.get("needsReview") !== false) {
      throw new CoreError("failed-precondition", "المادة لا تتبع المستوى المحدد.");
    }
  }
  const subjectName = resolvedSubject;
  const streamUrl = typeof body.streamUrl === "string" ? body.streamUrl.trim() : "";
  if (!isValidExternalHttpsMediaUrl(streamUrl) || streamUrl.length > 500) {
    throw new CoreError("invalid-argument", "رابط البث المباشر يجب أن يكون HTTPS صالحاً وليس رابط YouTube.");
  }

  const startsAtMillis = body.startsAtMillis;
  if (typeof startsAtMillis !== "number" || !Number.isSafeInteger(startsAtMillis)
      || startsAtMillis <= Date.now() || startsAtMillis > 253402300799999) {
    throw new CoreError("invalid-argument", "حدد موعداً صالحاً في المستقبل.");
  }

  const sessionRef = db.collection("teacherLiveSessions").doc();
  await sessionRef.create({
    title,
    teacherUid: uid,
    teacherName,
    status: "scheduled",
    subject: subjectName,
    levelId,
    subjectId,
    streamUrl,
    startsAt: Timestamp.fromMillis(startsAtMillis),
    createdAt: FieldValue.serverTimestamp(),
    updatedAt: FieldValue.serverTimestamp(),
  });

  return {
    id: sessionRef.id,
    title,
    teacherUid: uid,
    teacherName,
    status: "scheduled",
    subject: subjectName,
    levelId,
    subjectId,
    streamUrl,
    startsAtMillis,
  };
}

export async function handleUpdateLiveSessionStatus(app: App, uid: string, body: Record<string, unknown>) {
  const sessionId = typeof body.sessionId === "string" ? body.sessionId.trim() : "";
  const nextStatus = typeof body.nextStatus === "string" ? body.nextStatus.trim() : "";
  if (!SAFE_ID_RE.test(sessionId) || !["live", "ended"].includes(nextStatus)) {
    throw new CoreError("invalid-argument", "طلب تحديث حالة البث غير صالح.");
  }

  const db = serverFirestore(app);
  if (nextStatus === "live") await assertVerifiedTeacherWithPage(app, db, uid);
  const sessionRef = db.doc(`teacherLiveSessions/${sessionId}`);

  return db.runTransaction(async tx => {
    const snap = await tx.get(sessionRef);
    if (!snap.exists) {
      throw new CoreError("not-found", "الحصة المباشرة غير موجودة.");
    }
    if (snap.get("teacherUid") !== uid) {
      throw new CoreError("permission-denied", "لست مالك هذه الحصة المباشرة.");
    }
    const currentStatus = String(snap.get("status") ?? "scheduled");
    const allowed = (currentStatus === "scheduled" && (nextStatus === "live" || nextStatus === "ended"))
      || (currentStatus === "live" && nextStatus === "ended");
    if (!allowed) {
      throw new CoreError("failed-precondition", "انتقال حالة البث غير مسموح به.");
    }
    tx.update(sessionRef, {
      status: nextStatus,
      updatedAt: FieldValue.serverTimestamp(),
    });
    const startsAtRaw = snap.get("startsAt");
    const startsAtMillis = startsAtRaw && typeof (startsAtRaw as { toMillis?: unknown }).toMillis === "function"
      ? (startsAtRaw as Timestamp).toMillis()
      : typeof startsAtRaw === "number" ? startsAtRaw : null;

    return {
      id: snap.id,
      title: String(snap.get("title") ?? ""),
      teacherUid: String(snap.get("teacherUid") ?? ""),
      teacherName: String(snap.get("teacherName") ?? ""),
      status: nextStatus,
      subject: String(snap.get("subject") ?? ""),
      levelId: String(snap.get("levelId") ?? ""),
      subjectId: String(snap.get("subjectId") ?? ""),
      streamUrl: String(snap.get("streamUrl") ?? ""),
      startsAtMillis,
    };
  });
}

export async function handlePublishRecordedVideo(app: App, uid: string, body: Record<string, unknown>) {
  const db = serverFirestore(app);
  await assertVerifiedTeacherWithPage(app, db, uid);
  const title = typeof body.title === "string" ? body.title.trim() : "";
  if (title.length < 3 || title.length > 140) {
    throw new CoreError("invalid-argument", "عنوان الدرس يجب أن يكون بين 3 و140 حرفاً.");
  }
  const description = typeof body.description === "string" ? body.description.trim().slice(0, 1000) : "";
  const sourceUrl = typeof body.sourceUrl === "string" ? body.sourceUrl.trim() : "";
  if (!isValidExternalHttpsMediaUrl(sourceUrl) || sourceUrl.length > 500) {
    throw new CoreError("invalid-argument", "رابط الفيديو يجب أن يكون HTTPS صالحاً وليس رابط YouTube.");
  }
  const levelId = typeof body.levelId === "string" ? body.levelId.trim() : "";
  const subjectId = typeof body.subjectId === "string" ? body.subjectId.trim() : "";
  await assertPublishedCurriculumPair(db, levelId, subjectId);

  const docRef = db.collection("teacherContent").doc();
  const createdAtMillis = Date.now();
  await docRef.create({
    ownerUid: uid,
    title,
    summary: description,
    mediaUrl: sourceUrl,
    levelId,
    subjectNodeId: subjectId,
    origin: "upload",
    state: "saved",
    published: true,
    createdAt: FieldValue.serverTimestamp(),
    updatedAt: FieldValue.serverTimestamp(),
  });

  return {
    id: docRef.id,
    teacherUid: uid,
    title,
    description,
    sourceUrl,
    origin: "upload",
    state: "saved",
    liveSessionId: null,
    levelId,
    subjectId,
    createdAtMillis,
  };
}

export async function handleDecidePostLiveVideo(app: App, uid: string, body: Record<string, unknown>) {
  const videoId = typeof body.videoId === "string" ? body.videoId.trim() : "";
  const saveToPage = body.saveToPage;
  if (!SAFE_ID_RE.test(videoId) || typeof saveToPage !== "boolean") {
    throw new CoreError("invalid-argument", "بيانات قرار الفيديو غير صالحة.");
  }

  const db = serverFirestore(app);
  const docRef = db.doc(`teacherContent/${videoId}`);
  const nextState = saveToPage ? "saved" : "removed";

  return db.runTransaction(async tx => {
    const snap = await tx.get(docRef);
    if (!snap.exists) {
      throw new CoreError("not-found", "المقطع غير موجود.");
    }
    if (snap.get("ownerUid") !== uid) {
      throw new CoreError("permission-denied", "لست مالك هذا المقطع.");
    }
    tx.update(docRef, {
      published: saveToPage,
      state: nextState,
      updatedAt: FieldValue.serverTimestamp(),
    });
    const createdAtRaw = snap.get("createdAt");
    const createdAtMillis = createdAtRaw && typeof (createdAtRaw as { toMillis?: unknown }).toMillis === "function"
      ? (createdAtRaw as Timestamp).toMillis()
      : 0;
    return {
      id: snap.id,
      teacherUid: String(snap.get("ownerUid") ?? ""),
      title: String(snap.get("title") ?? ""),
      description: String(snap.get("summary") ?? ""),
      sourceUrl: String(snap.get("mediaUrl") ?? ""),
      origin: String(snap.get("origin") ?? "upload"),
      state: nextState,
      liveSessionId: typeof snap.get("liveSessionId") === "string" ? (snap.get("liveSessionId") as string) : null,
      levelId: String(snap.get("levelId") ?? ""),
      subjectId: String(snap.get("subjectNodeId") ?? ""),
      createdAtMillis,
    };
  });
}

export async function handleToggleReaction(app: App, uid: string, body: Record<string, unknown>) {
  const targetId = typeof body.targetId === "string" ? body.targetId.trim() : "";
  const targetType = typeof body.targetType === "string" ? body.targetType.trim() : "";
  const selectedReaction = typeof body.selectedReaction === "string" ? body.selectedReaction.trim() : "";
  if (!SAFE_ID_RE.test(targetId) || !targetType || targetType.length > 40 || !VALID_REACTIONS.has(selectedReaction)) {
    throw new CoreError("invalid-argument", "بيانات التفاعل غير صالحة.");
  }

  const db = serverFirestore(app);
  const docRef = db.doc(`reactions/${targetId}`);

  return db.runTransaction(async tx => {
    const snap = await tx.get(docRef);
    const countsRaw = snap.exists && snap.get("counts") && typeof snap.get("counts") === "object"
      ? (snap.get("counts") as Record<string, unknown>)
      : {};
    const userReactionsRaw = snap.exists && snap.get("userReactions") && typeof snap.get("userReactions") === "object"
      ? (snap.get("userReactions") as Record<string, unknown>)
      : {};

    const counts: Record<string, number> = {};
    for (const [k, v] of Object.entries(countsRaw)) {
      if (VALID_REACTIONS.has(k) && typeof v === "number" && Number.isFinite(v) && v > 0) {
        counts[k] = Math.trunc(v);
      }
    }
    const userReactions: Record<string, string> = {};
    for (const [k, v] of Object.entries(userReactionsRaw)) {
      if (typeof v === "string" && VALID_REACTIONS.has(v)) {
        userReactions[k] = v;
      }
    }

    const oldReaction = userReactions[uid];
    if (oldReaction) {
      const prev = counts[oldReaction] ?? 1;
      if (prev <= 1) delete counts[oldReaction];
      else counts[oldReaction] = prev - 1;
    }

    let nextUserReaction: string | null = null;
    if (oldReaction === selectedReaction) {
      delete userReactions[uid];
    } else {
      userReactions[uid] = selectedReaction;
      counts[selectedReaction] = (counts[selectedReaction] ?? 0) + 1;
      nextUserReaction = selectedReaction;
    }

    tx.set(docRef, {
      targetId,
      targetType,
      counts,
      userReactions,
      updatedAt: FieldValue.serverTimestamp(),
    });

    return {
      targetId,
      counts,
      userReaction: nextUserReaction,
    };
  });
}

function lessonField(value: unknown, min: number, max: number, label: string) {
  const text = typeof value === 'string' ? value.trim() : '';
  if (text.length < min || text.length > max) {
    throw new CoreError('invalid-argument', label + ' يجب أن يكون بين ' + min + ' و' + max + ' حرفًا.');
  }
  return text;
}

function lessonUrl(value: unknown, embed = false) {
  try {
    const url = new URL(String(value));
    if (url.protocol !== 'https:' || url.username || url.password || url.href.length > 1000) throw Error();
    if (!embed) return url.href;
    const host = url.hostname;
    const id = host === 'youtu.be' ? url.pathname.slice(1)
      : ['youtube.com','www.youtube.com','m.youtube.com','www.youtube-nocookie.com'].includes(host)
        ? (url.pathname === '/watch' ? url.searchParams.get('v') : url.pathname.split('/embed/')[1]) : '';
    if (!id || !/^[A-Za-z0-9_-]{11}$/.test(id)) throw Error();
    return 'https://www.youtube.com/watch?v=' + id;
  } catch {
    throw new CoreError('invalid-argument', embed ? 'أدخل رابط فيديو يوتيوب صالحًا.' : 'أدخل رابط HTTPS صالحًا.');
  }
}

async function validateLessonPath(tx: FirebaseFirestore.Transaction, db: Firestore, owner: string, data: Record<string, unknown>) {
  const profile = await tx.get(db.doc('teacherProfiles/'+owner));
  if (profile.get('published') !== true || profile.get('profileComplete') !== true ||
      profile.get('contentAgreement') !== true || profile.get('childSafetyAgreement') !== true ||
      !profile.get('levelIds')?.includes(data.levelId) || !profile.get('subjectIds')?.includes(data.subjectId)) {
    throw new CoreError('failed-precondition','أكمل ملف الأستاذ والاتفاقيات واختر مادة ضمن مستوياتك المعتمدة.');
  }
  let parent: string|null = null;
  for (const kind of ['level','track','subject','unit']) {
    const id = data[kind+'Id'];
    if (kind === 'unit' && !id) break;
    if (typeof id !== 'string' || !NODE_ID_RE.test(id)) throw new CoreError('invalid-argument','اختيار غير صالح.');
    const node = await tx.get(db.doc('curriculumNodes/'+id));
    if (node.get('type') !== kind || node.get('status') !== 'published' || node.get('needsReview') !== false ||
        (node.get('parentId') ?? null) !== parent) {
      throw new CoreError('failed-precondition','راجع تسلسل المستوى والشعبة والمادة والوحدة.');
    }
    parent = id;
  }
}

export async function saveLessonDraft(app: App, uid: string, body: Record<string,unknown>) {
  const db = serverFirestore(app);
  await assertVerifiedTeacherWithPage(app,db,uid);
  const kind = String(body.kind);
  const sourceType = String(body.sourceType);
  if (!['text','embed','video','image','pdf'].includes(kind) ||
      !['original','official','open-license','teacher-agreement','embed'].includes(sourceType)) {
    throw new CoreError('invalid-argument','راجع نوع الدرس والمصدر.');
  }
  const id = body.contentId;
  if (typeof id !== 'string' || !/^[A-Za-z0-9]{20}$/.test(id)) throw new CoreError('invalid-argument','معرّف الدرس غير صالح.');
  const ref = db.collection('teacherContent').doc(id);
  const payload = {
    ownerUid:uid, id, kind, sourceType, title:lessonField(body.title,4,140,'العنوان'),
    body:kind==='text'?lessonField(body.body,50,20000,'الشرح'):'',
    mediaUrl:['video','image','pdf'].includes(kind)?lessonUrl(body.mediaUrl):null,
    sourceUrl:kind==='embed'||sourceType!=='original'?lessonUrl(body.sourceUrl,kind==='embed'):null,
    sourceName:lessonField(body.sourceName,2,180,'المصدر'), license:lessonField(body.license,2,200,'الرخصة'),
    permissionNote:lessonField(body.permissionNote,5,600,'إقرار الحقوق'),
    levelId:body.levelId, trackId:body.trackId, subjectId:body.subjectId, unitId:body.unitId||null
  };
  return db.runTransaction(async tx=>{
    const old=await tx.get(ref);
    if (old.exists) {
      if (Object.entries(payload).every(([key,val])=>old.get(key)===val)) return {contentId:id,status:old.get('status')};
      throw new CoreError('already-exists','حُفظت نسخة أخرى من هذا الدرس. راجع سجل دروسك.');
    }
    await validateLessonPath(tx,db,uid,payload);
    const now=FieldValue.serverTimestamp();
    tx.create(ref,{...payload,curriculumNodeIds:[body.levelId,body.trackId,body.subjectId,body.unitId].filter(Boolean),
      createdAt:now,updatedAt:now,published:false,status:'draft',reviewStatus:'pending',needsHumanReview:true});
    return {contentId:id,status:'draft'};
  });
}

export async function reviewLesson(app: App, uid: string, body: Record<string,unknown>) {
  const db=serverFirestore(app);
  if ((await getAuth(app).getUser(uid)).customClaims?.admin!==true) throw new CoreError('permission-denied','المراجعة للمشرفين فقط.');
  const id=body.contentId, approved=body.approved;
  if (typeof id!=='string'||!SAFE_ID_RE.test(id)||typeof approved!=='boolean') throw new CoreError('invalid-argument','قرار غير صالح.');
  const ref=db.doc('teacherContent/'+id);
  const before=await ref.get();
  if(!before.exists) throw new CoreError('not-found','الدرس غير موجود.');
  const owner=before.get('ownerUid');
  if(owner===uid) throw new CoreError('permission-denied','يلزم مشرف آخر لمراجعة محتواك.');
  if(approved) await assertVerifiedTeacherWithPage(app,db,owner);
  const status=approved?'published':'rejected';
  const note=approved?'':lessonField(body.note,3,500,'سبب الرفض');
  return db.runTransaction(async tx=>{
    const draft=await tx.get(ref);
    if(!draft.exists || draft.get('ownerUid')!==owner) throw new CoreError('failed-precondition','تغيرت المسودة.');
    if(draft.get('status')===status) return {status};
    if(draft.get('status')!=='draft') throw new CoreError('failed-precondition','سبق اتخاذ قرار بشأن هذا الدرس.');
    if(approved) await validateLessonPath(tx,db,owner,draft.data()!);
    const now=FieldValue.serverTimestamp();
    const audit=db.collection('moderationAudit').doc();
    tx.update(ref,{status,published:approved,reviewStatus:approved?'approved':'rejected',reviewNote:note,
      needsHumanReview:false,reviewedBy:uid,reviewedAt:now,updatedAt:now,reviewOperationId:audit.id});
    tx.create(audit,{actorUid:uid,targetUid:owner,contentId:id,action:'teacher_content_'+status,createdAt:now});
    return {status};
  });
}

export async function reviewCurriculumItem(app:App,uid:string,body:Record<string,unknown>) {
  if ((await getAuth(app).getUser(uid)).customClaims?.admin!==true)
    throw new CoreError('permission-denied','المراجعة للمشرفين فقط.');
  const {nodeId,approved}=body;
  if(typeof nodeId!=='string'||!NODE_ID_RE.test(nodeId)||typeof approved!=='boolean')
    throw new CoreError('invalid-argument','قرار المراجعة غير صالح.');
  const db=serverFirestore(app);
  const ref=db.doc('curriculumNodes/'+nodeId);
  const status=approved?'published':'hidden';
  return db.runTransaction(async tx=>{
    const item=await tx.get(ref);
    if(!item.exists)throw new CoreError('not-found','عنصر المنهاج غير موجود.');
    if(item.get('status')===status && item.get('needsReview')===!approved)return {status};
    const hierarchy=['level','track','subject','unit'];
    if(approved){
      let current=item;
      let depth=hierarchy.indexOf(current.get('type'));
      if(depth<0 || current.get('mergedInto'))throw new CoreError('failed-precondition','تعذر اعتماد هذا العنصر.');
      while(depth>0){
        const parentId=current.get('parentId');
        if(typeof parentId!=='string'||!NODE_ID_RE.test(parentId))
          throw new CoreError('failed-precondition','لا يوجد أصل صالح لهذا العنصر.');
        current=await tx.get(db.doc('curriculumNodes/'+parentId));
        if(current.get('type')!==hierarchy[--depth] || current.get('status')!=='published'||current.get('needsReview')!==false)
          throw new CoreError('failed-precondition','اعتمد العناصر الأعلى في المنهاج أولاً.');
      }
      if(current.get('parentId'))throw new CoreError('failed-precondition','تحقق من المستوى الدراسي.');
    }else{
      const children=await tx.get(db.collection('curriculumNodes').where('parentId','==',nodeId).where('status','==','published').limit(1));
      if(!children.empty)throw new CoreError('failed-precondition','أخفِ العناصر التابعة المنشورة أولاً.');
    }
    const now=FieldValue.serverTimestamp();
    tx.update(ref,{status,needsReview:!approved,updatedAt:now});
    tx.create(db.collection('moderationAudit').doc(),{actorUid:uid,nodeId,action:'curriculum_'+status,createdAt:now});
    return {status};
  });
}
