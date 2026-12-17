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
  const subjectName = typeof body.subjectName === "string" && body.subjectName.trim()
    ? body.subjectName.trim().slice(0, 80)
    : resolvedSubject;
  const streamUrl = typeof body.streamUrl === "string" ? body.streamUrl.trim() : "";
  if (!isValidExternalHttpsMediaUrl(streamUrl) || streamUrl.length > 500) {
    throw new CoreError("invalid-argument", "رابط البث المباشر يجب أن يكون HTTPS صالحاً وليس رابط YouTube.");
  }

  const rawStartsAt = typeof body.startsAtMillis === "number" && Number.isFinite(body.startsAtMillis)
    ? Math.trunc(body.startsAtMillis)
    : Date.now() + 3600_000;
  const startsAtMillis = Math.max(Date.now() - 300_000, rawStartsAt);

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
