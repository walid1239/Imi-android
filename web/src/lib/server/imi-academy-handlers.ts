import { existsSync, readFileSync } from "node:fs";
import path from "node:path";
import type { App } from "firebase-admin/app";
import { getAuth } from "firebase-admin/auth";
import { FieldValue, Timestamp, type Firestore } from "firebase-admin/firestore";
import { CoreError } from "../../../../functions/src/shared/serverCore";
import { serverFirestore } from "./firebase-project";
import {
  ACADEMY_SUBJECT_IDS,
  computeConsentExpiryMillis,
  deterministicReplayDocId,
  getConsentExpiryHours,
  isConsentExpired,
  isEligibleReplayRecord,
  isValidHttpsUrl,
  transitionLiveWorkflow,
  type LiveWorkflowState,
} from "./academy-live-machine";
import {
  buildPreparedReplayUploadConfig,
  isReplayUploadConfigured,
  MAX_ACADEMY_P2P_VIEWERS,
  validateReplayVideoUrlForSubmission,
} from "./academy-replay-upload.mjs";
import {
  buildCloudinaryDestroyRequest,
  parseCloudinaryDestroyOutcome,
} from "./reels-upload-core.mjs";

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

// =====================================================================
// IMI Academy v1.0 — Teacher Page, Live Transitions & Replay Consent
// =====================================================================


type CachedPathEntry = {
  id: string;
  levelId: string;
  trackId: string;
  subjectId: string;
  lessonIds: Set<string>;
};

let cachedCatalogPaths: Map<string, CachedPathEntry> | null = null;

function loadCatalogPaths(): Map<string, CachedPathEntry> {
  if (cachedCatalogPaths) return cachedCatalogPaths;
  const candidates = [
    path.join(process.cwd(), "public", "data", "imi-academy-v1.json"),
    path.join(process.cwd(), "..", "data", "imi-academy-v1.json"),
    path.join(process.cwd(), "data", "imi-academy-v1.json"),
  ];
  const file = candidates.find(candidate => existsSync(candidate));
  const map = new Map<string, CachedPathEntry>();
  if (file) {
    const raw = JSON.parse(readFileSync(file, "utf8")) as {
      cours?: {
        paths?: Array<{
          id: string;
          levelId: string;
          trackId: string;
          subjectId: string;
          lessonIds?: string[];
        }>;
      };
    };
    for (const p of raw.cours?.paths ?? []) {
      map.set(`${p.levelId}::${p.trackId}::${p.subjectId}`, {
        id: p.id,
        levelId: p.levelId,
        trackId: p.trackId,
        subjectId: p.subjectId,
        lessonIds: new Set(p.lessonIds ?? []),
      });
    }
  }
  cachedCatalogPaths = map;
  return map;
}

function isLiveRecordingProviderConfigured(): boolean {
  return process.env.IMI_LIVE_RECORDING_ENABLED === "true"
    && Boolean(process.env.IMI_LIVE_PROVIDER_URL?.trim());
}

export async function handleUpsertTeacherPage(app: App, uid: string, body: Record<string, unknown>) {
  const db = serverFirestore(app);
  const userRecord = await getAuth(app).getUser(uid);
  const isVerified = userRecord.customClaims?.teacherVerified === true;

  const pageRef = db.doc(`teacherPages/${uid}`);
  return db.runTransaction(async tx => {
    const existing = await tx.get(pageRef);

    const hasName = typeof body.teacherName === "string" && body.teacherName.trim().length > 0;
    const hasSubject = typeof body.subjectId === "string" && body.subjectId.trim().length > 0;
    const hasPhoto = Object.prototype.hasOwnProperty.call(body, "photoUrl");

    if (existing.exists && !hasName && !hasSubject && !hasPhoto) {
      return {
        reused: true,
        teacherUid: uid,
        teacherName: String(existing.get("teacherName") ?? ""),
        subjectId: String(existing.get("subjectId") ?? ""),
        photoUrl: typeof existing.get("photoUrl") === "string" ? (existing.get("photoUrl") as string) : null,
        verified: isVerified,
        verificationStatus: isVerified ? "verified" : "waiting",
        nextState: isVerified ? "prepare" : "waiting",
      };
    }

    const teacherName = hasName
      ? (body.teacherName as string).trim()
      : String(existing.get("teacherName") ?? "").trim();
    const subjectId = hasSubject
      ? (body.subjectId as string).trim().toUpperCase()
      : String(existing.get("subjectId") ?? "").trim().toUpperCase();
    const photoUrlRaw = hasPhoto
      ? (typeof body.photoUrl === "string" ? body.photoUrl.trim() : "")
      : (typeof existing.get("photoUrl") === "string" ? (existing.get("photoUrl") as string).trim() : "");

    if (teacherName.length < 2 || teacherName.length > 80) {
      throw new CoreError("invalid-argument", "اسم الأستاذ يجب أن يكون بين حرفين و80 حرفاً.");
    }
    if (!ACADEMY_SUBJECT_IDS.has(subjectId)) {
      throw new CoreError("invalid-argument", "اختر مادة صالحة من مواد الأكاديمية الخمس.");
    }
    if (photoUrlRaw && !isValidHttpsUrl(photoUrlRaw)) {
      throw new CoreError("invalid-argument", "رابط صورة الأستاذ يجب أن يكون HTTPS صالحاً.");
    }

    if (existing.exists) {
      tx.set(pageRef, {
        teacherUid: uid,
        teacherName,
        subjectId,
        photoUrl: photoUrlRaw || null,
        verified: isVerified,
        updatedAt: FieldValue.serverTimestamp(),
      }, { merge: true });
    } else {
      tx.create(pageRef, {
        teacherUid: uid,
        teacherName,
        subjectId,
        photoUrl: photoUrlRaw || null,
        verified: isVerified,
        createdAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      });
    }

    return {
      reused: existing.exists,
      updated: existing.exists,
      teacherUid: uid,
      teacherName,
      subjectId,
      photoUrl: photoUrlRaw || null,
      verified: isVerified,
      verificationStatus: isVerified ? "verified" : "waiting",
      nextState: isVerified ? "prepare" : "waiting",
    };
  });
}

export async function handleAcademyLiveLifecycle(app: App, uid: string, body: Record<string, unknown>) {
  const action = typeof body.action === "string" ? body.action.trim() : "";
  const db = serverFirestore(app);
  const nowMillis = Date.now();

  if (action === "prepare_start") {
    const [userRecord, pageSnap] = await Promise.all([
      getAuth(app).getUser(uid),
      db.doc(`teacherPages/${uid}`).get(),
    ]);
    if (!pageSnap.exists) {
      throw new CoreError("failed-precondition", "أنشئ صفحة الأستاذ أولاً قبل بدء البث المباشر.");
    }
    if (userRecord.customClaims?.teacherVerified !== true) {
      throw new CoreError("permission-denied", "حساب الأستاذ بانتظار التوثيق من الإدارة قبل بدء البث.");
    }

    const title = typeof body.title === "string" ? body.title.trim() : "";
    const levelId = typeof body.levelId === "string" ? body.levelId.trim().toUpperCase() : "";
    const trackId = typeof body.trackId === "string" ? body.trackId.trim().toUpperCase() : "";
    const lessonId = typeof body.lessonId === "string" && body.lessonId.trim() ? body.lessonId.trim() : null;
    const subjectId = String(pageSnap.get("subjectId") ?? "").toUpperCase();
    const teacherName = String(pageSnap.get("teacherName") ?? "");
    const teacherPhotoUrl = typeof pageSnap.get("photoUrl") === "string" ? (pageSnap.get("photoUrl") as string) : null;

    if (title.length < 3 || title.length > 120) {
      throw new CoreError("invalid-argument", "عنوان الحصة يجب أن يكون بين 3 و120 حرفاً.");
    }
    const paths = loadCatalogPaths();
    const pathEntry = paths.get(`${levelId}::${trackId}::${subjectId}`);
    if (!pathEntry) {
      throw new CoreError("invalid-argument", "المسار الدراسي المختار غير موجود لهذه المادة.");
    }
    if (lessonId && !pathEntry.lessonIds.has(lessonId)) {
      throw new CoreError("invalid-argument", "الدرس المختار لا ينتمي للمسار المحدد.");
    }

    const streamUrlRaw = typeof body.streamUrl === "string" ? body.streamUrl.trim() : "";
    const hasCustomStream = Boolean(streamUrlRaw);
    if (hasCustomStream && !isValidExternalHttpsMediaUrl(streamUrlRaw)) {
      throw new CoreError("invalid-argument", "رابط البث يجب أن يكون HTTPS صالحاً وليس رابط YouTube.");
    }

    // Prevent duplicate concurrent broadcasts from the same teacher account.
    const activeSessionsSnap = await db.collection("teacherLiveSessions")
      .where("teacherUid", "==", uid)
      .where("status", "in", ["connecting", "live"])
      .limit(1)
      .get();
    if (!activeSessionsSnap.empty) {
      throw new CoreError("failed-precondition", "لديك بث مباشر نشط بالفعل. أنهِ البث الحالي قبل بدء بث جديد.");
    }

    // Never claim an external meeting link records automatically.
    const broadcastMode = hasCustomStream ? "external_https" : "webrtc_p2p";
    const maxViewers = hasCustomStream ? null : MAX_ACADEMY_P2P_VIEWERS;
    const recordingUploadConfigured = !hasCustomStream && (isReplayUploadConfigured() || isLiveRecordingProviderConfigured());
    const recordingAvailable = !hasCustomStream;
    const sessionRef = db.collection("teacherLiveSessions").doc();
    await sessionRef.create({
      id: sessionRef.id,
      title,
      teacherUid: uid,
      teacherName,
      teacherPhotoUrl,
      subjectId,
      subject: subjectId,
      levelId,
      trackId,
      lessonId,
      status: "connecting",
      workflowState: "connecting",
      broadcastMode,
      maxViewers,
      streamUrl: hasCustomStream ? streamUrlRaw : "",
      recordingAvailable,
      recordingUploadConfigured,
      recordingMode: hasCustomStream ? "none" : "local_temporary_private",
      consentState: "none",
      consentExpiryHours: getConsentExpiryHours(),
      viewerCount: 0,
      startedAt: null,
      endedAt: null,
      createdAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
    });

    return {
      id: sessionRef.id,
      status: "connecting",
      workflowState: "connecting",
      broadcastMode,
      maxViewers,
      recordingAvailable,
      recordingUploadConfigured,
      notice: hasCustomStream
        ? "البث عبر رابط خارجي لا يُسجَّل تلقائياً."
        : recordingUploadConfigured
          ? `البث المباشر يعمل عبر WebRTC P2P مجاناً (حد أقصى ${MAX_ACADEMY_P2P_VIEWERS} مشاهدين متزامنين) مع تسجيل محلي مؤقت خاص حتى تقرر الحفظ أو الحذف.`
          : `البث المباشر يعمل عبر WebRTC P2P مجاناً (حد أقصى ${MAX_ACADEMY_P2P_VIEWERS} مشاهدين متزامنين). رفع الإعادات للسحابة يتطلب ضبط مفاتيح Cloudinary المجانية على الخادم.`,
    };
  }

  const sessionId = typeof body.sessionId === "string" ? body.sessionId.trim() : "";
  if (!SAFE_ID_RE.test(sessionId)) {
    throw new CoreError("invalid-argument", "معرّف جلسة البث غير صالح.");
  }

  const sessionRef = db.doc(`teacherLiveSessions/${sessionId}`);
  const assetRef = db.doc(`liveRecordingAssets/${sessionId}`);
  const consentRef = db.doc(`liveReplayConsents/${sessionId}`);

  if (action === "mark_connected") {
    return db.runTransaction(async tx => {
      const snap = await tx.get(sessionRef);
      if (!snap.exists) throw new CoreError("not-found", "جلسة البث غير موجودة.");
      if (snap.get("teacherUid") !== uid) throw new CoreError("permission-denied", "لست مالك هذه الجلسة.");
      const curState = String(snap.get("workflowState") ?? "connecting") as LiveWorkflowState;
      const next = transitionLiveWorkflow(curState, "connected");
      if (!next) throw new CoreError("failed-precondition", "لا يمكن تفعيل البث في حالته الحالية.");
      const streamUrl = typeof body.streamUrl === "string" && body.streamUrl.trim()
        ? body.streamUrl.trim()
        : String(snap.get("streamUrl") ?? "");
      if (streamUrl && !isValidExternalHttpsMediaUrl(streamUrl)) {
        throw new CoreError("invalid-argument", "رابط البث يجب أن يكون HTTPS صالحاً.");
      }
      const broadcastMode = streamUrl ? "external_https" : "webrtc_p2p";
      const maxViewers = streamUrl ? null : MAX_ACADEMY_P2P_VIEWERS;
      tx.update(sessionRef, {
        status: "live",
        workflowState: "live",
        broadcastMode,
        maxViewers,
        streamUrl,
        startedAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      });
      return { id: sessionId, status: "live", workflowState: "live", broadcastMode, maxViewers };
    });
  }

  if (action === "connection_failed") {
    return db.runTransaction(async tx => {
      const snap = await tx.get(sessionRef);
      if (!snap.exists) throw new CoreError("not-found", "جلسة البث غير موجودة.");
      if (snap.get("teacherUid") !== uid) throw new CoreError("permission-denied", "لست مالك هذه الجلسة.");
      const curState = String(snap.get("workflowState") ?? "connecting") as LiveWorkflowState;
      const next = transitionLiveWorkflow(curState, "failed");
      if (!next) throw new CoreError("failed-precondition", "لا يمكن تسجيل فشل الاتصال في هذه الحالة.");
      tx.update(sessionRef, {
        status: "ended",
        workflowState: "prepare",
        updatedAt: FieldValue.serverTimestamp(),
      });
      return { id: sessionId, status: "ended", workflowState: "prepare" };
    });
  }

  if (action === "end" || action === "disconnected") {
    const hasRecordingReady = body.recordingReady === true;
    const recordingUrl = typeof body.recordingUrl === "string" ? body.recordingUrl.trim() : "";
    const durationSec = typeof body.durationSec === "number" && Number.isFinite(body.durationSec) && body.durationSec >= 0
      ? Math.trunc(body.durationSec)
      : 0;
    const thumbnailUrl = typeof body.thumbnailUrl === "string" && isValidHttpsUrl(body.thumbnailUrl.trim())
      ? body.thumbnailUrl.trim()
      : null;

    return db.runTransaction(async tx => {
      const snap = await tx.get(sessionRef);
      if (!snap.exists) throw new CoreError("not-found", "جلسة البث غير موجودة.");
      if (snap.get("teacherUid") !== uid) throw new CoreError("permission-denied", "لست مالك هذه الجلسة.");
      const curState = String(snap.get("workflowState") ?? (snap.get("status") === "live" ? "live" : "finalizing")) as LiveWorkflowState;
      const finalizing = transitionLiveWorkflow(curState, action === "disconnected" ? "disconnected" : "end");
      if (!finalizing) throw new CoreError("failed-precondition", "لا يمكن إنهاء هذه الجلسة في حالتها الحالية.");

      const recordingAllowed = snap.get("recordingAvailable") === true
        && hasRecordingReady
        && isValidHttpsUrl(recordingUrl);

      if (!recordingAllowed) {
        tx.update(sessionRef, {
          status: "ended",
          workflowState: "ended",
          consentState: "none",
          recordingAvailable: false,
          endedAt: FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp(),
        });
        return {
          id: sessionId,
          status: "ended",
          workflowState: "ended",
          consentState: "none",
          recordingReady: false,
        };
      }

      const expiresAtMillis = computeConsentExpiryMillis(nowMillis);
      tx.set(assetRef, {
        liveSessionId: sessionId,
        teacherUid: uid,
        mediaUrl: recordingUrl,
        thumbnailUrl,
        durationSec,
        assetReady: true,
        tempDeleted: false,
        expiresAtMillis,
        createdAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      });
      tx.update(sessionRef, {
        status: "ended",
        workflowState: "awaiting_consent",
        consentState: "pending",
        consentExpiresAtMillis: expiresAtMillis,
        endedAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      });
      return {
        id: sessionId,
        status: "ended",
        workflowState: "awaiting_consent",
        consentState: "pending",
        consentExpiresAtMillis: expiresAtMillis,
        recordingReady: true,
      };
    });
  }

  if (action === "consent_dismiss") {
    return db.runTransaction(async tx => {
      const snap = await tx.get(sessionRef);
      if (!snap.exists) throw new CoreError("not-found", "جلسة البث غير موجودة.");
      if (snap.get("teacherUid") !== uid) throw new CoreError("permission-denied", "لست مالك هذه الجلسة.");
      // Dismiss MUST NOT approve or publish; keep awaiting_consent private until expiry.
      if (snap.get("workflowState") !== "awaiting_consent") {
        throw new CoreError("failed-precondition", "لا يوجد تسجيل بانتظار قرارك.");
      }
      return {
        id: sessionId,
        workflowState: "awaiting_consent",
        consentState: "pending",
        published: false,
        consentExpiresAtMillis: snap.get("consentExpiresAtMillis") ?? null,
      };
    });
  }

  if (action === "consent_approve" || action === "consent_retry") {
    const replayId = deterministicReplayDocId(sessionId);
    const replayRef = db.doc(`teacherContent/${replayId}`);

    return db.runTransaction(async tx => {
      const [sessionSnap, assetSnap, consentSnap, existingReplaySnap] = await Promise.all([
        tx.get(sessionRef),
        tx.get(assetRef),
        tx.get(consentRef),
        tx.get(replayRef),
      ]);
      if (!sessionSnap.exists) throw new CoreError("not-found", "جلسة البث غير موجودة.");
      if (sessionSnap.get("teacherUid") !== uid) {
        throw new CoreError("permission-denied", "المالك فقط يمكنه نشر تسجيل البث.");
      }
      if (sessionSnap.get("status") !== "ended") {
        throw new CoreError("failed-precondition", "يجب إنهاء البث قبل نشر التسجيل.");
      }

      // Idempotency: if already published for this liveSessionId, return existing single record.
      if (existingReplaySnap.exists && existingReplaySnap.get("published") === true) {
        return {
          id: replayId,
          liveSessionId: sessionId,
          workflowState: "published",
          consentState: "approved",
          published: true,
          deduplicated: true,
        };
      }

      const curState = String(sessionSnap.get("workflowState") ?? "") as LiveWorkflowState;
      const expectedEvent = action === "consent_retry" ? "retry" : "approve";
      const savingState = transitionLiveWorkflow(curState, expectedEvent);
      if (!savingState) {
        throw new CoreError("failed-precondition", "حالة الموافقة لا تسمح بالنشر حالياً.");
      }
      if (isConsentExpired(sessionSnap.get("consentExpiresAtMillis"), nowMillis)) {
        throw new CoreError("failed-precondition", "انتهت مهلة الموافقة المؤقتة وتم جدولة حذف التسجيل.");
      }
      if (!assetSnap.exists || assetSnap.get("assetReady") !== true) {
        throw new CoreError("failed-precondition", "ملف التسجيل المؤقت غير جاهز.");
      }
      if (action === "consent_approve" && consentSnap.exists) {
        throw new CoreError("already-exists", "تم تسجيل قرار مسبق لهذه الجلسة.");
      }

      const mediaUrl = String(assetSnap.get("mediaUrl") ?? "");
      const eligible = isEligibleReplayRecord({
        origin: "live_replay",
        published: true,
        state: "saved",
        liveSessionId: sessionId,
        ownerUid: sessionSnap.get("teacherUid"),
        sessionTeacherUid: uid,
        sessionEnded: sessionSnap.get("status") === "ended",
        consentDecision: "approved",
        assetReady: assetSnap.get("assetReady") === true,
        mediaUrl,
      });
      if (!eligible) {
        tx.update(sessionRef, {
          workflowState: "save_failed",
          consentState: "save_failed",
          updatedAt: FieldValue.serverTimestamp(),
        });
        throw new CoreError("failed-precondition", "تعذر التحقق من شروط نشر الإعادة.");
      }

      // Persist explicit consent record (one decision per session).
      tx.set(consentRef, {
        liveSessionId: sessionId,
        teacherUid: uid,
        decision: "approved",
        decidedAt: FieldValue.serverTimestamp(),
      });

      // Single upsert keyed by deterministic replayId => uniqueBy: liveSessionId guaranteed.
      tx.set(replayRef, {
        id: replayId,
        liveSessionId: sessionId,
        ownerUid: uid,
        teacherUid: uid,
        teacherName: String(sessionSnap.get("teacherName") ?? ""),
        teacherPhotoUrl: sessionSnap.get("teacherPhotoUrl") ?? null,
        title: String(sessionSnap.get("title") ?? ""),
        subjectId: String(sessionSnap.get("subjectId") ?? ""),
        subjectNodeId: String(sessionSnap.get("subjectId") ?? ""),
        levelId: String(sessionSnap.get("levelId") ?? ""),
        trackId: String(sessionSnap.get("trackId") ?? ""),
        lessonId: sessionSnap.get("lessonId") ?? null,
        mediaUrl,
        thumbnailUrl: assetSnap.get("thumbnailUrl") ?? null,
        durationSec: Number(assetSnap.get("durationSec") ?? 0),
        origin: "live_replay",
        state: "saved",
        published: true,
        publishedAt: FieldValue.serverTimestamp(),
        createdAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      });

      tx.update(assetRef, {
        tempDeleted: true,
        deletedAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      });
      tx.update(sessionRef, {
        workflowState: "published",
        consentState: "approved",
        replayContentId: replayId,
        updatedAt: FieldValue.serverTimestamp(),
      });

      return {
        id: replayId,
        liveSessionId: sessionId,
        workflowState: "published",
        consentState: "approved",
        published: true,
        deduplicated: false,
      };
    });
  }

  if (action === "consent_decline" || action === "consent_cancel" || action === "expire_unanswered") {
    return db.runTransaction(async tx => {
      const [sessionSnap, assetSnap] = await Promise.all([
        tx.get(sessionRef),
        tx.get(assetRef),
      ]);
      if (!sessionSnap.exists) throw new CoreError("not-found", "جلسة البث غير موجودة.");
      const ownerUid = String(sessionSnap.get("teacherUid") ?? "");

      if (action === "expire_unanswered") {
        if (!isConsentExpired(sessionSnap.get("consentExpiresAtMillis"), nowMillis)) {
          throw new CoreError("failed-precondition", "لم تنتهِ مهلة الموافقة بعد.");
        }
      } else if (ownerUid !== uid) {
        throw new CoreError("permission-denied", "المالك فقط يمكنه حذف أو رفض التسجيل.");
      }

      const curState = String(sessionSnap.get("workflowState") ?? "") as LiveWorkflowState;
      const event = action === "consent_decline" ? "decline" : action === "consent_cancel" ? "cancel" : "expired";
      const discardingState = transitionLiveWorkflow(curState, event);
      if (!discardingState) {
        throw new CoreError("failed-precondition", "لا يمكن حذف التسجيل في هذه الحالة.");
      }

      const decision = action === "expire_unanswered" ? "expired" : "declined";
      tx.set(consentRef, {
        liveSessionId: sessionId,
        teacherUid: ownerUid,
        decision,
        decidedAt: FieldValue.serverTimestamp(),
      });

      if (assetSnap.exists) {
        tx.update(assetRef, {
          assetReady: false,
          mediaUrl: "",
          tempDeleted: true,
          deletedAt: FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp(),
        });
      }

      tx.update(sessionRef, {
        workflowState: "ended",
        consentState: decision,
        recordingAvailable: false,
        updatedAt: FieldValue.serverTimestamp(),
      });

      return {
        id: sessionId,
        workflowState: "ended",
        consentState: decision,
        deleted: true,
      };
    });
  }

  throw new CoreError("invalid-argument", "إجراء دورة حياة البث غير معروف.");
}

export async function handleDeleteOwnReplay(app: App, uid: string, body: Record<string, unknown>) {
  const replayId = typeof body.replayId === "string" ? body.replayId.trim() : "";
  if (!SAFE_ID_RE.test(replayId)) {
    throw new CoreError("invalid-argument", "معرّف الإعادة غير صالح.");
  }
  const db = serverFirestore(app);
  const replayRef = db.doc(`teacherContent/${replayId}`);
  const phase1 = await db.runTransaction(async tx => {
    const snap = await tx.get(replayRef);
    if (!snap.exists) throw new CoreError("not-found", "الإعادة غير موجودة.");
    if (snap.get("ownerUid") !== uid) {
      throw new CoreError("permission-denied", "المالك فقط يمكنه حذف أو إلغاء نشر هذا التسجيل.");
    }
    const publicId = typeof snap.get("publicId") === "string"
      ? (snap.get("publicId") as string)
      : (typeof snap.get("liveSessionId") === "string" ? `imi_academy_replays/${uid}/replay_${snap.get("liveSessionId")}` : "");
    tx.delete(replayRef);
    return { id: replayId, publicId, ownerUid: uid };
  });

  if (phase1.publicId) {
    const destroyReq = buildCloudinaryDestroyRequest({ publicId: phase1.publicId, resourceType: "video" });
    if (destroyReq) {
      let destroyed = false;
      let failureReason = "network_or_timeout";
      try {
        const res = await fetch(destroyReq.destroyUrl, {
          method: "POST",
          headers: { "Content-Type": "application/x-www-form-urlencoded" },
          body: new URLSearchParams(destroyReq.body).toString(),
          signal: AbortSignal.timeout(5000),
        });
        const bodyText = await res.text();
        const parsed = parseCloudinaryDestroyOutcome({ ok: res.ok, status: res.status, bodyText });
        if (parsed.ok) {
          destroyed = true;
        } else {
          destroyed = false;
          failureReason = parsed.reason;
        }
      } catch {
        destroyed = false;
      }
      if (!destroyed) {
        await db.doc(`mediaCleanupOutbox/replay_${replayId}`).set({
          provider: "cloudinary",
          publicId: phase1.publicId,
          resourceType: "video",
          targetId: replayId,
          ownerUid: uid,
          status: "pending",
          attempts: 1,
          lastError: failureReason.slice(0, 200),
          nextRetryAtMillis: Date.now() + 60_000,
          createdAt: FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp(),
        }, { merge: true });
      }
    }
  }

  return { id: replayId, deleted: true };
}

export async function handlePrepareAcademyReplayUpload(app: App, uid: string, body: Record<string, unknown>) {
  const sessionId = typeof body.sessionId === "string" ? body.sessionId.trim() : "";
  if (!SAFE_ID_RE.test(sessionId)) {
    throw new CoreError("invalid-argument", "معرّف جلسة البث غير صالح.");
  }
  const db = serverFirestore(app);
  const snap = await db.doc(`teacherLiveSessions/${sessionId}`).get();
  if (!snap.exists) throw new CoreError("not-found", "جلسة البث غير موجودة.");
  if (snap.get("teacherUid") !== uid) {
    throw new CoreError("permission-denied", "مالك البث فقط يمكنه رفع تسجيل هذه الجلسة.");
  }
  const prepared = buildPreparedReplayUploadConfig({ uid, sessionId });
  if (!prepared) {
    throw new CoreError(
      "failed-precondition",
      "رفع تسجيلات البث غير مفعّل لأن مفاتيح Cloudinary غير مضبوطة على الخادم.",
    );
  }
  return {
    sessionId,
    provider: prepared.provider,
    maxBytes: prepared.maxBytes,
    uploadUrl: prepared.uploadUrl,
    uploadParams: prepared.uploadParams,
  };
}

export async function handleConfirmAcademyReplayUpload(app: App, uid: string, body: Record<string, unknown>) {
  const sessionId = typeof body.sessionId === "string" ? body.sessionId.trim() : "";
  const videoUrl = typeof body.videoUrl === "string" ? body.videoUrl.trim() : "";
  const durationSec = typeof body.durationSec === "number" && Number.isFinite(body.durationSec) && body.durationSec >= 0
    ? Math.trunc(body.durationSec)
    : 0;
  if (!SAFE_ID_RE.test(sessionId)) {
    throw new CoreError("invalid-argument", "معرّف جلسة البث غير صالح.");
  }
  const check = validateReplayVideoUrlForSubmission({ videoUrl, uid, sessionId });
  if (!check.ok) {
    throw new CoreError(check.code as "invalid-argument" | "failed-precondition", check.message);
  }
  const db = serverFirestore(app);
  const sessionRef = db.doc(`teacherLiveSessions/${sessionId}`);
  const assetRef = db.doc(`liveRecordingAssets/${sessionId}`);
  const nowMillis = Date.now();
  const expiresAtMillis = computeConsentExpiryMillis(nowMillis);

  return db.runTransaction(async tx => {
    const snap = await tx.get(sessionRef);
    if (!snap.exists) throw new CoreError("not-found", "جلسة البث غير موجودة.");
    if (snap.get("teacherUid") !== uid) {
      throw new CoreError("permission-denied", "مالك البث فقط يمكنه تأكيد رفع التسجيل.");
    }
    if (snap.get("status") !== "ended") {
      throw new CoreError("failed-precondition", "يجب إنهاء البث قبل تأكيد التسجيل.");
    }
    tx.set(assetRef, {
      liveSessionId: sessionId,
      teacherUid: uid,
      mediaUrl: check.videoUrl,
      thumbnailUrl: null,
      durationSec,
      assetReady: true,
      tempDeleted: false,
      expiresAtMillis,
      createdAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
    });
    tx.update(sessionRef, {
      workflowState: "awaiting_consent",
      consentState: "pending",
      recordingAvailable: true,
      consentExpiresAtMillis: expiresAtMillis,
      updatedAt: FieldValue.serverTimestamp(),
    });
    return {
      sessionId,
      workflowState: "awaiting_consent",
      consentState: "pending",
      assetReady: true,
      mediaUrl: check.videoUrl,
      consentExpiresAtMillis: expiresAtMillis,
    };
  });
}
