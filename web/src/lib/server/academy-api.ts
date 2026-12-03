import { createHash } from "node:crypto";
import { NextResponse } from "next/server";
import { getAuth } from "firebase-admin/auth";
import { getMessaging } from "firebase-admin/messaging";
import { FieldValue, Timestamp, getFirestore, type Firestore, type DocumentData } from "firebase-admin/firestore";
import { adminApp, applyIpRateLimit } from "./imi-api";
import { authenticateBearer, publicErrorMessage } from "../../../../functions/src/shared/serverAuth";
import { CoreError } from "../../../../functions/src/shared/serverCore";
import { parseLiveSessionCreate, parseLiveSessionStatus, canTransitionSession, buildRecordedVideoContent, parseTeacherVideoInput, parseVideoDecision, resolveVideoDecision, parseReactionInput, reactionDocId, nextReactionCounts, parsePushInput } from "./academy-contract-core.mjs";
import { isNotificationsDispatchEnabled } from "./calls-core.mjs";
import { validateLessonSource } from "../../../../functions/src/academyContent";
import { isAllowedOrigin, readJsonRequest, nextRateLimitWindow, isVerifiedTeacherAccount } from "./academy-request-core.mjs";

export function assertOrigin(request: Request): void {
  const origin = request.headers.get("origin");
  if (!origin) return;
  const url = new URL(request.url);
  const host = request.headers.get("host");
  const proto = request.headers.get("x-forwarded-proto")?.split(",")[0]?.trim() || url.protocol.slice(0, -1);
  const requestOrigin = host ? `${proto}://${host}` : url.origin;
  if (!isAllowedOrigin(origin, requestOrigin) && origin !== url.origin) throw new Error("ORIGIN_REJECTED");
}

export async function readJsonObject(request: Request): Promise<Record<string, unknown>> {
  try {
    return await readJsonRequest(request, 8192);
  } catch (error) {
    if (error instanceof Error && (error.message === "CONTENT_TYPE_REJECTED" || error.message === "BODY_TOO_LARGE")) throw error;
    throw new CoreError("invalid-argument", "Invalid JSON body.");
  }
}

export async function reserveRateLimit(
  db: Firestore,
  uid: string,
  operation: string,
  countLimit: number,
  windowMs: number
): Promise<void> {
  const key = createHash("sha256").update(`${operation}:${uid}`).digest("hex");
  const ref = db.doc(`apiRateLimits/${key}`);
  const now = Date.now();
  await db.runTransaction(async transaction => {
    const snapshot = await transaction.get(ref);
    const storedStart = snapshot.exists ? snapshot.get("windowStartedAt") : null;
    const startMs = storedStart && typeof storedStart.toMillis === "function" ? storedStart.toMillis() : 0;
    const currentCount = snapshot.exists ? Number(snapshot.get("count") ?? 0) : 0;
    const state = nextRateLimitWindow(startMs, currentCount, now, countLimit, windowMs);
    if (!state.allowed) {
      throw new CoreError("resource-exhausted", "تم تجاوز حد الطلبات؛ حاول لاحقاً.");
    }
    transaction.set(ref, {
      operation,
      uidHash: key,
      windowStartedAt: Timestamp.fromMillis(state.windowStartedAtMs),
      count: state.count,
      updatedAt: FieldValue.serverTimestamp()
    });
  });
}

async function requireVerifiedTeacher(
  app: ReturnType<typeof adminApp>,
  uid: string
): Promise<{ profile: DocumentData }> {
  const [account, application, profile] = await Promise.all([
    getAuth(app).getUser(uid),
    getFirestore(app).collection("teacherApplications").doc(uid).get(),
    getFirestore(app).collection("teacherProfiles").doc(uid).get()
  ]);
  if (!isVerifiedTeacherAccount(
    account,
    application.exists ? application.data() : null,
    profile.exists ? profile.data() : null
  )) {
    throw new CoreError("permission-denied", "يجب أن يكون حساب الأستاذ موثقاً وملفه المهني مكتملاً ومنشوراً.");
  }
  return { profile: profile.data() ?? {} };
}

async function resolvePublishedSubject(
  db: Firestore,
  subjectId: string,
  profile: DocumentData
): Promise<{ levelId: string; trackId: string }> {
  const allowedSubjects = Array.isArray(profile.subjectIds) ? profile.subjectIds : [];
  if (!allowedSubjects.includes(subjectId)) {
    throw new CoreError("permission-denied", "المادة ليست ضمن ملف الأستاذ المهني.");
  }
  const subject = await db.collection("curriculumNodes").doc(subjectId).get();
  if (!subject.exists || subject.get("type") !== "subject" || subject.get("status") !== "published" || subject.get("needsReview") === true) {
    throw new CoreError("failed-precondition", "المادة غير منشورة أو غير صالحة.");
  }
  const trackId = subject.get("parentId");
  if (typeof trackId !== "string" || !trackId) throw new CoreError("failed-precondition", "المادة غير مرتبطة بشعبة صالحة.");
  const track = await db.collection("curriculumNodes").doc(trackId).get();
  if (!track.exists || track.get("type") !== "track" || track.get("status") !== "published" || track.get("needsReview") === true) {
    throw new CoreError("failed-precondition", "الشعبة المرتبطة بالمادة غير منشورة.");
  }
  const levelId = track.get("parentId");
  const allowedLevels = Array.isArray(profile.levelIds) ? profile.levelIds : [];
  if (typeof levelId !== "string" || !allowedLevels.includes(levelId)) {
    throw new CoreError("permission-denied", "المستوى المرتبط بالمادة ليس ضمن ملف الأستاذ.");
  }
  const level = await db.collection("curriculumNodes").doc(levelId).get();
  if (!level.exists || level.get("type") !== "level" || level.get("status") !== "published" || level.get("needsReview") === true) {
    throw new CoreError("failed-precondition", "المستوى المرتبط بالمادة غير منشور.");
  }
  return { levelId, trackId };
}

async function createLiveSession(
  app: ReturnType<typeof adminApp>,
  uid: string,
  body: Record<string, unknown>
): Promise<Response> {
  let input: ReturnType<typeof parseLiveSessionCreate>;
  try {
    input = parseLiveSessionCreate(body);
  } catch {
    throw new CoreError("invalid-argument", "بيانات الجلسة أو موعدها غير صالح.");
  }
  const { profile } = await requireVerifiedTeacher(app, uid);
  const db = getFirestore(app);
  const { levelId, trackId } = await resolvePublishedSubject(db, input.subjectId, profile);
  const session = db.collection("teacherLiveSessions").doc();
  await session.create({
    id: session.id,
    teacherUid: uid,
    title: input.title,
    subjectId: input.subjectId,
    levelId,
    trackId,
    startsAt: Timestamp.fromMillis(input.startsAtMillis),
    status: "scheduled",
    liveEnabled: false,
    createdAt: FieldValue.serverTimestamp(),
    updatedAt: FieldValue.serverTimestamp()
  });
  return NextResponse.json({
    ok: true,
    data: { sessionId: session.id, status: "scheduled", liveEnabled: false }
  }, { status: 201 });
}


async function changeLiveSessionStatus(
  app: ReturnType<typeof adminApp>,
  uid: string,
  body: Record<string, unknown>
): Promise<Response> {
  let input: ReturnType<typeof parseLiveSessionStatus>;
  try {
    input = parseLiveSessionStatus(body);
  } catch {
    throw new CoreError("invalid-argument", "بيانات تغيير حالة الجلسة غير صالحة.");
  }
  if (input.status === "live" && input.recordingUrl) {
    throw new CoreError("invalid-argument", "رابط التسجيل لا يقبل إلا عند إنهاء الجلسة.");
  }
  const db = getFirestore(app);
  const sessionRef = db.collection("teacherLiveSessions").doc(input.sessionId);
  const existing = await sessionRef.get();
  if (!existing.exists) throw new CoreError("not-found", "الجلسة غير موجودة.");
  const teacherUid = String(existing.get("teacherUid") ?? "");
  const actor = await getAuth(app).getUser(uid);
  const isAdmin = actor.customClaims?.admin === true;
  if (!isAdmin && teacherUid !== uid) {
    throw new CoreError("permission-denied", "لا تملك صلاحية تغيير هذه الجلسة.");
  }
  if (!isAdmin) await requireVerifiedTeacher(app, uid);

  const recordedContentRef = db.collection("teacherContent").doc();
  const result = await db.runTransaction(async transaction => {
    const session = await transaction.get(sessionRef);
    if (!session.exists) throw new CoreError("not-found", "الجلسة غير موجودة.");
    const currentStatus = session.get("status");
    if (input.status === "ended" && currentStatus === "ended") {
      const existingContentId = session.get("recordedContentId");
      if (typeof existingContentId === "string" && existingContentId) {
        return { status: "ended" as const, recordedContentId: existingContentId };
      }
      throw new CoreError("failed-precondition", "الجلسة منتهية دون سجل محتوى مرتبط.");
    }
    if (!canTransitionSession(currentStatus, input.status)) {
      throw new CoreError("failed-precondition", "انتقال حالة الجلسة غير مسموح.");
    }
    const now = FieldValue.serverTimestamp();
    if (input.status === "live") {
      transaction.update(sessionRef, {
        status: "live",
        startedAt: now,
        updatedAt: now
      });
      return { status: "live" as const, recordedContentId: null };
    }
    const content = buildRecordedVideoContent({
      ownerUid: teacherUid,
      contentId: recordedContentRef.id,
      sessionId: input.sessionId,
      title: String(session.get("title") ?? "تسجيل جلسة الأستاذ"),
      subjectId: String(session.get("subjectId") ?? ""),
      levelId: String(session.get("levelId") ?? ""),
      trackId: String(session.get("trackId") ?? ""),
      recordingUrl: input.recordingUrl
    });
    transaction.create(recordedContentRef, {
      ...content,
      createdAt: now,
      updatedAt: now
    });
    transaction.update(sessionRef, {
      status: "ended",
      endedAt: now,
      updatedAt: now,
      recordedContentId: recordedContentRef.id
    });
    return { status: "ended" as const, recordedContentId: recordedContentRef.id };
  });
  return NextResponse.json({
    ok: true,
    data: {
      sessionId: input.sessionId,
      status: result.status,
      recordedContentId: result.recordedContentId
    }
  });
}


async function createTeacherVideo(
  app: ReturnType<typeof adminApp>,
  uid: string,
  body: Record<string, unknown>
): Promise<Response> {
  let input: ReturnType<typeof parseTeacherVideoInput>;
  try {
    input = parseTeacherVideoInput(body);
  } catch {
    throw new CoreError("invalid-argument", "بيانات المحتوى أو رابط الوسائط غير صالحة.");
  }
  const { profile } = await requireVerifiedTeacher(app, uid);
  const db = getFirestore(app);
  const hierarchy = await resolvePublishedSubject(db, input.subjectId, profile);
  if (hierarchy.levelId !== input.levelId || hierarchy.trackId !== input.trackId) {
    throw new CoreError("failed-precondition", "المستوى أو الشعبة لا يطابقان المادة المختارة.");
  }
  if (input.unitId) {
    const unit = await db.collection("curriculumNodes").doc(input.unitId).get();
    if (!unit.exists || unit.get("type") !== "unit" || unit.get("parentId") !== input.subjectId
      || unit.get("status") !== "published" || unit.get("needsReview") === true) {
      throw new CoreError("failed-precondition", "الوحدة غير منشورة أو لا تتبع المادة المختارة.");
    }
  }
  let source;
  try {
    source = validateLessonSource({
      sourceType: input.sourceType,
      sourceName: input.sourceName,
      sourceUrl: input.sourceUrl,
      license: input.license,
      permissionNote: input.permissionNote
    });
  } catch {
    throw new CoreError("invalid-argument", "بيانات مصدر المحتوى أو حقوقه غير مكتملة.");
  }
  const contentRef = db.collection("teacherContent").doc();
  await contentRef.create({
    ownerUid: uid,
    title: input.title,
    kind: input.kind,
    status: "saved",
    published: false,
    subjectId: input.subjectId,
    levelId: input.levelId,
    trackId: input.trackId,
    unitId: input.unitId,
    body: input.body,
    mediaUrl: input.mediaUrl,
    ...source,
    id: contentRef.id,
    curriculumNodeIds: [input.levelId, input.trackId, input.subjectId, ...(input.unitId ? [input.unitId] : [])],
    mediaPath: null,
    contentType: null,
    fileName: null,
    reviewTier: "light",
    reviewStatus: "pending",
    needsHumanReview: true,
    likeCount: 0,
    saveCount: 0,
    createdAt: FieldValue.serverTimestamp(),
    updatedAt: FieldValue.serverTimestamp()
  });
  return NextResponse.json({
    ok: true,
    data: { contentId: contentRef.id, status: "saved", published: false }
  }, { status: 201 });
}


async function decideTeacherVideo(
  app: ReturnType<typeof adminApp>,
  uid: string,
  body: Record<string, unknown>
): Promise<Response> {
  let input: ReturnType<typeof parseVideoDecision>;
  try { input = parseVideoDecision(body); }
  catch { throw new CoreError("invalid-argument", "بيانات قرار المحتوى غير صالحة."); }
  const actor = await getAuth(app).getUser(uid);
  if (actor.customClaims?.admin !== true) {
    throw new CoreError("permission-denied", "هذه العملية للمشرفين فقط.");
  }
  const db = getFirestore(app);
  const contentRef = db.collection("teacherContent").doc(input.contentId);
  const auditRef = db.collection("moderationAudit").doc();
  const result = await db.runTransaction(async transaction => {
    const content = await transaction.get(contentRef);
    if (!content.exists) throw new CoreError("not-found", "المحتوى غير موجود.");
    const rawStatus = String(content.get("status") ?? (content.get("published") === true ? "published" : "saved"));
    const currentStatus = rawStatus === "draft" ? "saved" : rawStatus === "rejected" ? "removed" : rawStatus;
    let nextStatus: "saved" | "published" | "removed";
    try { nextStatus = resolveVideoDecision(currentStatus, input.decision); }
    catch { throw new CoreError("failed-precondition", "انتقال حالة المحتوى غير مسموح."); }
    if (nextStatus === currentStatus) {
      if (rawStatus !== currentStatus) {
        transaction.update(contentRef, {
          status: currentStatus,
          published: currentStatus === "published",
          updatedAt: FieldValue.serverTimestamp()
        });
      }
      return { status: nextStatus, published: nextStatus === "published" };
    }
    if (nextStatus === "published" && content.get("kind") === "recorded-video"
      && (typeof content.get("mediaUrl") !== "string" || !String(content.get("mediaUrl")).startsWith("https://"))) {
      throw new CoreError("failed-precondition", "لا يمكن نشر تسجيل الجلسة قبل إضافة رابط تسجيل HTTPS صالح.");
    }
    const now = FieldValue.serverTimestamp();
    transaction.update(contentRef, {
      status: nextStatus,
      published: nextStatus === "published",
      reviewedAt: now,
      reviewedBy: uid,
      reviewNote: input.note,
      reviewStatus: nextStatus === "published" ? "approved" : nextStatus === "removed" ? "rejected" : "pending",
      needsHumanReview: nextStatus !== "published",
      updatedAt: now
    });
    transaction.create(auditRef, {
      actorUid: uid,
      action: nextStatus === "published" ? "teacher_content_published"
        : nextStatus === "saved" ? "teacher_content_saved" : "teacher_content_removed",
      targetId: input.contentId,
      note: input.note,
      createdAt: now
    });
    return { status: nextStatus, published: nextStatus === "published" };
  });
  return NextResponse.json({
    ok: true,
    data: { contentId: input.contentId, status: result.status, published: result.published }
  });
}


async function setTeacherContentReaction(
  app: ReturnType<typeof adminApp>,
  uid: string,
  body: Record<string, unknown>
): Promise<Response> {
  let input: ReturnType<typeof parseReactionInput>;
  try { input = parseReactionInput(body); }
  catch { throw new CoreError("invalid-argument", "بيانات التفاعل غير صالحة."); }
  const db = getFirestore(app);
  const contentRef = db.collection("teacherContent").doc(input.contentId);
  const reactionRef = db.collection("teacherContentReactions").doc(reactionDocId(input.contentId, uid));
  const result = await db.runTransaction(async transaction => {
    const content = await transaction.get(contentRef);
    const existingReaction = await transaction.get(reactionRef);
    if (!content.exists) throw new CoreError("not-found", "المحتوى غير موجود.");
    const status = content.get("status");
    const isPublished = status === "published" && content.get("published") === true
      || status === undefined && content.get("published") === true;
    if (!isPublished) throw new CoreError("not-found", "المحتوى غير متاح للتفاعل.");
    let previous: "like" | "save" | "none" = "none";
    if (existingReaction.exists) {
      try {
        previous = parseReactionInput({
          contentId: input.contentId,
          reaction: existingReaction.get("reaction")
        }).reaction;
      } catch {
        throw new CoreError("failed-precondition", "حالة التفاعل المخزنة غير صالحة.");
      }
    }
    const counts = nextReactionCounts(
      Number(content.get("likeCount") ?? 0),
      Number(content.get("saveCount") ?? 0),
      previous,
      input.reaction
    );
    if (previous !== input.reaction) {
      const now = FieldValue.serverTimestamp();
      if (input.reaction === "none") {
        if (existingReaction.exists) transaction.delete(reactionRef);
      } else if (existingReaction.exists) {
        transaction.update(reactionRef, { reaction: input.reaction, updatedAt: now });
      } else {
        transaction.create(reactionRef, {
          contentId: input.contentId,
          uid,
          reaction: input.reaction,
          createdAt: now,
          updatedAt: now
        });
      }
      transaction.update(contentRef, {
        likeCount: counts.likeCount,
        saveCount: counts.saveCount,
        updatedAt: now
      });
    }
    return { reaction: input.reaction, ...counts };
  });
  return NextResponse.json({
    ok: true,
    data: {
      contentId: input.contentId,
      reaction: result.reaction,
      likeCount: result.likeCount,
      saveCount: result.saveCount
    }
  });
}


async function sendChatPush(
  app: ReturnType<typeof adminApp>,
  uid: string,
  body: Record<string, unknown>
): Promise<Response> {
  const chatId = typeof body.chatId === "string" ? body.chatId.trim() : "";
  const messageId = typeof body.messageId === "string" ? body.messageId.trim() : "";
  if (!/^[A-Za-z0-9_-]{2,128}$/.test(chatId) || !/^[A-Za-z0-9_-]{2,128}$/.test(messageId)) {
    throw new CoreError("invalid-argument", "معرّف المحادثة أو الرسالة غير صالح.");
  }

  const db = getFirestore(app);
  const conversationRef = db.collection("conversations").doc(chatId);
  const messageRef = conversationRef.collection("messages").doc(messageId);
  const [conversation, message, senderProfile] = await Promise.all([
    conversationRef.get(),
    messageRef.get(),
    db.collection("users").doc(uid).get()
  ]);
  if (!conversation.exists || !message.exists) throw new CoreError("not-found", "المحادثة أو الرسالة غير موجودة.");
  const participants = conversation.get("participants");
  if (!Array.isArray(participants) || !participants.includes(uid)) {
    throw new CoreError("permission-denied", "لست عضواً في هذه المحادثة.");
  }
  if (conversation.get("status") === "blocked" || message.get("senderUid") !== uid) {
    throw new CoreError("permission-denied", "لا يمكن إرسال إشعار لهذه الرسالة.");
  }

  const uniqueRecipients = [...new Set(participants.filter((value): value is string =>
    typeof value === "string" && value !== uid && /^[A-Za-z0-9_-]{2,128}$/.test(value)
  ))].slice(0, 100);
  const senderName = String(senderProfile.get("displayName") ?? "IMI").trim().slice(0, 60) || "IMI";
  const messageType = String(message.get("type") ?? "text");
  const rawText = typeof message.get("text") === "string" ? String(message.get("text")).trim() : "";
  const preview = (rawText || (messageType === "image" ? "أرسل صورة" :
    messageType === "audio" ? "أرسل رسالة صوتية" :
    messageType === "video" ? "أرسل مقطع فيديو" : "أرسل رسالة جديدة")).slice(0, 120);
  const createdAt = message.get("createdAt");
  const timestamp = String(createdAt && typeof createdAt.toMillis === "function" ? createdAt.toMillis() : Date.now());
  const dispatchEnabled = isNotificationsDispatchEnabled(process.env.NOTIFICATIONS_DISPATCH_ENABLED);
  let sentCount = 0;
  let failedCount = 0;
  let skippedCount = 0;

  for (const recipientUid of uniqueRecipients) {
    const recipientBlockedSender = db.collection("users").doc(recipientUid).collection("blockedUsers").doc(uid);
    const senderBlockedRecipient = db.collection("users").doc(uid).collection("blockedUsers").doc(recipientUid);
    const [blockedA, blockedB, tokenSnapshot] = await Promise.all([
      recipientBlockedSender.get(),
      senderBlockedRecipient.get(),
      db.collection("users").doc(recipientUid).collection("fcmTokens").get()
    ]);
    if (blockedA.exists || blockedB.exists) {
      skippedCount += 1;
      continue;
    }

    // Deterministic per-recipient ID makes repeated push requests idempotent.
    const notificationId = createHash("sha256")
      .update(`${chatId}:${messageId}:${recipientUid}`)
      .digest("hex");
    const notificationRef = db.collection("users").doc(recipientUid)
      .collection("notifications").doc(`message_${notificationId}`);
    const tokenDocs = tokenSnapshot.docs.filter(doc => {
      const token = doc.get("token");
      return typeof token === "string" && token.length > 20 && token === doc.id;
    });
    // Transactional create prevents concurrent retries from dispatching the same push twice.
    const created = await db.runTransaction(async transaction => {
      const existingNotification = await transaction.get(notificationRef);
      if (existingNotification.exists) return false;
      transaction.create(notificationRef, {
        type: "message",
        title: senderName,
        body: preview,
        data: { chatId, messageId, senderUid: uid, senderName, text: preview, type: "message", timestamp },
        createdAt: FieldValue.serverTimestamp(),
        readAt: null,
        delivery: { sent: 0, failed: 0, status: !dispatchEnabled ? "disabled" : tokenDocs.length ? "pending" : "no_tokens" }
      });
      return true;
    });
    if (!created) {
      skippedCount += 1;
      continue;
    }

    if (!dispatchEnabled || tokenDocs.length === 0) continue;

    const invalidTokenIds: string[] = [];
    let recipientSent = 0;
    let recipientFailed = 0;
    const tokens = tokenDocs.map(doc => ({ id: doc.id, token: String(doc.get("token")) }));
    try {
      for (let offset = 0; offset < tokens.length; offset += 500) {
        const batch = tokens.slice(offset, offset + 500);
        const result = await getMessaging(app).sendEachForMulticast({
          tokens: batch.map(item => item.token),
          // Data-only delivery lets ImiMessagingService build a PRIVATE lock-screen notification.
          data: { chatId, messageId, senderUid: uid, senderName, text: preview, type: "message", timestamp },
          android: { priority: "high" }
        });
        recipientSent += result.successCount;
        recipientFailed += result.failureCount;
        result.responses.forEach((response, index) => {
          const code = response.error?.code ?? "";
          if (code === "messaging/registration-token-not-registered" || code === "messaging/invalid-registration-token") {
            invalidTokenIds.push(batch[index].id);
          }
        });
      }
    } catch {
      recipientFailed = Math.max(recipientFailed, tokens.length - recipientSent);
    }
    for (let offset = 0; offset < invalidTokenIds.length; offset += 450) {
      const cleanup = db.batch();
      for (const tokenId of invalidTokenIds.slice(offset, offset + 450)) {
        cleanup.delete(db.collection("users").doc(recipientUid).collection("fcmTokens").doc(tokenId));
      }
      await cleanup.commit();
    }
    sentCount += recipientSent;
    failedCount += recipientFailed;
    await notificationRef.update({
      delivery: {
        sent: recipientSent,
        failed: recipientFailed,
        status: recipientFailed === 0 ? "sent" : recipientSent > 0 ? "partial" : "failed"
      },
      updatedAt: FieldValue.serverTimestamp()
    });
  }

  return NextResponse.json({
    ok: true,
    data: { chatId, messageId, sentCount, failedCount, skippedCount, dispatch: dispatchEnabled ? "enabled" : "disabled" }
  });
}


async function sendAcademyPush(
  app: ReturnType<typeof adminApp>,
  uid: string,
  body: Record<string, unknown>
): Promise<Response> {
  let input: ReturnType<typeof parsePushInput>;
  try { input = parsePushInput(body); }
  catch { throw new CoreError("invalid-argument", "بيانات الإشعار غير صالحة."); }
  const actor = await getAuth(app).getUser(uid);
  if (actor.customClaims?.admin !== true) {
    throw new CoreError("permission-denied", "إرسال إشعارات الأكاديمية متاح للمشرف فقط.");
  }
  const db = getFirestore(app);
  const target = await getAuth(app).getUser(input.targetUid).catch(() => null);
  if (!target) throw new CoreError("not-found", "المستخدم المستهدف غير موجود.");
  const notificationRef = db.collection("users").doc(input.targetUid).collection("notifications").doc();
  await notificationRef.create({
    type: "academy",
    title: input.title,
    body: input.body,
    data: input.data,
    createdAt: FieldValue.serverTimestamp(),
    readAt: null,
    delivery: { sent: 0, failed: 0, status: "pending" }
  });
  if (!isNotificationsDispatchEnabled(process.env.NOTIFICATIONS_DISPATCH_ENABLED)) {
    await notificationRef.update({ delivery: { sent: 0, failed: 0, status: "disabled" } });
    return NextResponse.json({
      ok: true,
      data: { notificationId: notificationRef.id, targetUid: input.targetUid, sent: 0, failed: 0, pushDispatch: "disabled" }
    });
  }
  const tokenSnapshot = await db.collection("users").doc(input.targetUid).collection("fcmTokens").get();
  const tokenDocs = tokenSnapshot.docs.filter(doc => {
    const token = doc.get("token");
    return typeof token === "string" && token.length > 20 && token === doc.id;
  });
  if (tokenDocs.length === 0) {
    return NextResponse.json({
      ok: true,
      data: { notificationId: notificationRef.id, targetUid: input.targetUid, sent: 0, failed: 0 }
    });
  }
  let sent = 0;
  let failed = 0;
  const invalidTokenIds: string[] = [];
  const tokens = tokenDocs.map(doc => ({ id: doc.id, token: String(doc.get("token")) }));
  try {
    for (let offset = 0; offset < tokens.length; offset += 500) {
      const batch = tokens.slice(offset, offset + 500);
      const result = await getMessaging(app).sendEachForMulticast({
        tokens: batch.map(item => item.token),
        notification: { title: input.title, body: input.body },
        data: input.data
      });
      sent += result.successCount;
      failed += result.failureCount;
      result.responses.forEach((response, index) => {
        const code = response.error?.code ?? "";
        if (code === "messaging/registration-token-not-registered" || code === "messaging/invalid-registration-token") {
          invalidTokenIds.push(batch[index].id);
        }
      });
    }
  } catch {
    await notificationRef.update({
      delivery: { sent, failed: Math.max(failed, tokens.length - sent) },
      updatedAt: FieldValue.serverTimestamp()
    });
    throw new Error("FCM service unavailable or required IAM permission is missing.");
  }
  for (let offset = 0; offset < invalidTokenIds.length; offset += 450) {
    const cleanup = db.batch();
    for (const tokenId of invalidTokenIds.slice(offset, offset + 450)) {
      cleanup.delete(db.collection("users").doc(input.targetUid).collection("fcmTokens").doc(tokenId));
    }
    await cleanup.commit();
  }
  await notificationRef.update({
    delivery: { sent, failed },
    updatedAt: FieldValue.serverTimestamp()
  });
  return NextResponse.json({
    ok: true,
    data: { notificationId: notificationRef.id, targetUid: input.targetUid, sent, failed }
  });
}

export async function handleAcademyPost(request: Request, operation: "createLiveSession" | "changeLiveSessionStatus" | "createTeacherVideo" | "decideTeacherVideo" | "setTeacherContentReaction" | "sendAcademyPush" | "sendChatPush"): Promise<Response> {
  try {
    assertOrigin(request);
    if (request.method !== "POST") return NextResponse.json({ error: "Method not allowed." }, { status: 405 });
    const app = adminApp(request);
    await applyIpRateLimit(app, request, `academy:${operation}`);
    const body = await readJsonObject(request);
    const uid = await authenticateBearer(request.headers.get("authorization"), {
      verifyIdToken: token => getAuth(app).verifyIdToken(token, true)
    });
    const policies = {
      createLiveSession: { count: 5, windowMs: 60 * 60_000 },
      changeLiveSessionStatus: { count: 20, windowMs: 60_000 },
      createTeacherVideo: { count: 5, windowMs: 60 * 60_000 },
      decideTeacherVideo: { count: 60, windowMs: 60_000 },
      setTeacherContentReaction: { count: 30, windowMs: 60_000 },
      sendAcademyPush: { count: 10, windowMs: 60_000 },
      sendChatPush: { count: 30, windowMs: 60_000 }
    };
    await reserveRateLimit(getFirestore(app), uid, operation, policies[operation].count, policies[operation].windowMs);
    if (operation === "createLiveSession") return await createLiveSession(app, uid, body);
    if (operation === "changeLiveSessionStatus") return await changeLiveSessionStatus(app, uid, body);
    if (operation === "createTeacherVideo") return await createTeacherVideo(app, uid, body);
    if (operation === "decideTeacherVideo") return await decideTeacherVideo(app, uid, body);
    if (operation === "setTeacherContentReaction") return await setTeacherContentReaction(app, uid, body);
    if (operation === "sendAcademyPush") return await sendAcademyPush(app, uid, body);
    if (operation === "sendChatPush") return await sendChatPush(app, uid, body);
    throw new CoreError("failed-precondition", "Unsupported Academy operation.");
  } catch (error) {
    if (error instanceof Error && error.message === "ORIGIN_REJECTED") {
      return NextResponse.json({ error: "Origin not allowed." }, { status: 403 });
    }
    if (error instanceof Error && error.message === "CONTENT_TYPE_REJECTED") {
      return NextResponse.json({ error: "Content-Type must be application/json." }, { status: 415 });
    }
    if (error instanceof Error && error.message === "BODY_TOO_LARGE") {
      return NextResponse.json({ error: "Request body is too large." }, { status: 413 });
    }
    if (error instanceof Error && error.message === "RATE_LIMIT") {
      return NextResponse.json({ error: "تم تجاوز حد الطلبات؛ حاول لاحقاً." }, { status: 429 });
    }
    if (error instanceof CoreError && error.code === "resource-exhausted") {
      const tooLarge = error.message === "Request body is too large.";
      return NextResponse.json({ error: error.message }, { status: tooLarge ? 413 : 429 });
    }
    if (error instanceof CoreError && error.code === "invalid-argument") {
      return NextResponse.json({ error: error.message }, { status: 400 });
    }
    if (error && typeof error === "object" && "code" in error && (error as { code?: string }).code === "unauthenticated") {
      const mapped = publicErrorMessage(error);
      return NextResponse.json({ error: mapped.message }, { status: 401 });
    }
    const mapped = publicErrorMessage(error);
    if (mapped.status !== 500) return NextResponse.json({ error: mapped.message }, { status: mapped.status });
    return NextResponse.json({ error: "الخدمة غير متاحة حالياً أو حدث خطأ داخلي." }, { status: 503 });
  }
}
