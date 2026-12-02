import { NextResponse } from "next/server";
import { getAuth } from "firebase-admin/auth";
import { FieldValue, Timestamp, getFirestore, type Firestore } from "firebase-admin/firestore";
import { getMessaging } from "firebase-admin/messaging";
import { adminApp, applyIpRateLimit } from "./imi-api";
import { assertOrigin, readJsonObject, reserveRateLimit } from "./academy-api";
import { authenticateBearer, publicErrorMessage } from "../../../../functions/src/shared/serverAuth";
import { CoreError } from "../../../../functions/src/shared/serverCore";
import { normalizeOpenRelayIceServers, parseStartCallInput, parseCallTransitionInput, parseCallOfferInput, isTurnCredentialsMethodAllowed, isNotificationsDispatchEnabled } from "./calls-core.mjs";

async function verifiedUid(request: Request, app: ReturnType<typeof adminApp>): Promise<string> {
  let signInProvider: unknown;
  const uid = await authenticateBearer(request.headers.get("authorization"), {
    verifyIdToken: async token => {
      const decoded = await getAuth(app).verifyIdToken(token, true);
      signInProvider = (decoded.firebase as { sign_in_provider?: unknown } | undefined)?.sign_in_provider;
      return decoded;
    }
  });
  if (signInProvider === "anonymous") throw new CoreError("unauthenticated", "المكالمات تتطلب حساباً مسجلاً.");
  return uid;
}

function errorResponse(error: unknown): Response {
  if (error instanceof Error && error.message === "ORIGIN_REJECTED") {
    return NextResponse.json({ error: "Origin not allowed." }, { status: 403 });
  }
  if (error instanceof Error && error.message === "CONTENT_TYPE_REJECTED") {
    return NextResponse.json({ error: "Content-Type must be application/json." }, { status: 415 });
  }
  if (error instanceof Error && error.message === "RATE_LIMIT") {
    return NextResponse.json({ error: "تم تجاوز حد الطلبات؛ حاول لاحقاً." }, { status: 429 });
  }
  if (error instanceof Error && error.message === "BODY_TOO_LARGE") {
    return NextResponse.json({ error: "Request body is too large." }, { status: 413 });
  }
  if (error instanceof CoreError) {
    const mapped = publicErrorMessage(error);
    return NextResponse.json({ error: mapped.message }, { status: mapped.status });
  }
  return NextResponse.json({ error: "الخدمة غير متاحة حالياً أو حدث خطأ داخلي." }, { status: 503 });
}

async function sendIncomingCallPush(
  app: ReturnType<typeof adminApp>,
  db: Firestore,
  calleeUid: string,
  callerUid: string,
  conversationId: string,
  callId: string,
  kind: "audio" | "video"
): Promise<void> {
  const snapshot = await db.collection("users").doc(calleeUid).collection("fcmTokens").limit(500).get();
  const tokenDocs = snapshot.docs.filter(item => {
    const token = item.get("token");
    return typeof token === "string" && token.length > 20 && token === item.id;
  });
  if (tokenDocs.length === 0) return;
  try {
    const result = await getMessaging(app).sendEachForMulticast({
      tokens: tokenDocs.map(item => String(item.get("token"))),
      notification: {
        title: "مكالمة واردة في IMI",
        body: kind === "video" ? "لديك مكالمة فيديو واردة." : "لديك مكالمة صوتية واردة."
      },
      data: { type: "call", callId, conversationId, callerUid, kind }
    });
    const invalid = result.responses.flatMap((response, index) => {
      const code = response.error?.code;
      return code === "messaging/registration-token-not-registered"
        || code === "messaging/invalid-registration-token" ? [tokenDocs[index].ref] : [];
    });
    await Promise.all(invalid.map(ref => ref.delete()));
  } catch {
    // The durable in-app notification remains available when FCM is not configured.
  }
}

export async function handleCallStart(request: Request): Promise<Response> {
  try {
    assertOrigin(request);
    if (request.method !== "POST") return NextResponse.json({ error: "Method not allowed." }, { status: 405 });
    const app = adminApp(request);
    await applyIpRateLimit(app, request, "callStart", 20, 60_000);
    const body = await readJsonObject(request);
    const uid = await verifiedUid(request, app);
    const db = getFirestore(app);
    await reserveRateLimit(db, uid, "callStart", 5, 60_000);
    let input: ReturnType<typeof parseStartCallInput>;
    try { input = parseStartCallInput(body, uid); }
    catch { throw new CoreError("invalid-argument", "بيانات بدء المكالمة غير صالحة."); }

    const [caller, callee] = await Promise.all([
      getAuth(app).getUser(uid),
      getAuth(app).getUser(input.calleeUid).catch(() => null)
    ]);
    if (!callee) throw new CoreError("not-found", "المستخدم المطلوب غير موجود.");
    const callerTeacher = caller.customClaims?.teacherVerified === true;
    const calleeTeacher = callee.customClaims?.teacherVerified === true;
    if (callerTeacher !== calleeTeacher) {
      throw new CoreError("permission-denied", "المكالمة الخاصة بين الأستاذ والتلميذ غير متاحة.");
    }

    const conversationRef = db.collection("conversations").doc(input.conversationId);
    const callerFriendRef = db.collection("users").doc(uid).collection("friends").doc(input.calleeUid);
    const calleeFriendRef = db.collection("users").doc(input.calleeUid).collection("friends").doc(uid);
    const callerBlockRef = db.collection("users").doc(uid).collection("blockedUsers").doc(input.calleeUid);
    const calleeBlockRef = db.collection("users").doc(input.calleeUid).collection("blockedUsers").doc(uid);
    const callRef = db.collection("calls").doc();
    const notificationRef = db.collection("users").doc(input.calleeUid).collection("notifications").doc(`call_${callRef.id}`);
    const now = Timestamp.now();
    const expiresAt = Timestamp.fromMillis(now.toMillis() + 45_000);

    await db.runTransaction(async transaction => {
      const conversation = await transaction.get(conversationRef);
      const callerFriend = await transaction.get(callerFriendRef);
      const calleeFriend = await transaction.get(calleeFriendRef);
      const callerBlock = await transaction.get(callerBlockRef);
      const calleeBlock = await transaction.get(calleeBlockRef);
      if (callerBlock.exists || calleeBlock.exists) {
        throw new CoreError("permission-denied", "لا يمكن بدء مكالمة بسبب إعدادات الحظر.");
      }
      if (!conversation.exists) throw new CoreError("not-found", "المحادثة غير موجودة.");
      const participants = conversation.get("participants");
      if (!Array.isArray(participants) || participants.length !== 2
        || !participants.includes(uid) || !participants.includes(input.calleeUid)) {
        throw new CoreError("permission-denied", "المكالمة مسموحة فقط بين طرفي محادثة ثنائية.");
      }
      if (!callerFriend.exists || !calleeFriend.exists
        || callerFriend.get("status") !== "accepted" || calleeFriend.get("status") !== "accepted") {
        throw new CoreError("failed-precondition", "يجب أن تكون الصداقة مؤكدة لدى الطرفين.");
      }
      transaction.create(callRef, {
        callerUid: uid,
        calleeUid: input.calleeUid,
        conversationId: input.conversationId,
        kind: input.kind,
        status: "ringing",
        offerRevision: 0,
        answerRevision: -1,
        iceRestartCount: 0,
        createdAt: now,
        updatedAt: now,
        expiresAt
      });
      transaction.create(notificationRef, {
        type: "call",
        senderUid: uid,
        conversationId: input.conversationId,
        callId: callRef.id,
        preview: input.kind === "video" ? "مكالمة فيديو واردة" : "مكالمة صوتية واردة",
        createdAt: now,
        readAt: null
      });
    });
    if (isNotificationsDispatchEnabled(process.env.NOTIFICATIONS_DISPATCH_ENABLED)) {
      await sendIncomingCallPush(app, db, input.calleeUid, uid, input.conversationId, callRef.id, input.kind);
    }
    return NextResponse.json({
      ok: true,
      data: { callId: callRef.id, status: "ringing", expiresAtMillis: expiresAt.toMillis() }
    }, { status: 201 });
  } catch (error) {
    return errorResponse(error);
  }
}


export async function handleCallTransition(request: Request): Promise<Response> {
  try {
    assertOrigin(request);
    if (request.method !== "POST") {
      return NextResponse.json({ error: "Method not allowed." }, { status: 405, headers: { Allow: "POST" } });
    }
    const app = adminApp(request);
    await applyIpRateLimit(app, request, "callTransition", 30, 60_000);
    const body = await readJsonObject(request);
    const uid = await verifiedUid(request, app);
    const db = getFirestore(app);
    await reserveRateLimit(db, uid, "callTransition", 12, 60_000);

    let input: ReturnType<typeof parseCallTransitionInput>;
    try { input = parseCallTransitionInput(body); }
    catch { throw new CoreError("invalid-argument", "بيانات تغيير حالة المكالمة غير صالحة."); }

    const callRef = db.collection("calls").doc(input.callId);
    const now = Timestamp.now();
    const status = await db.runTransaction(async transaction => {
      const snapshot = await transaction.get(callRef);
      if (!snapshot.exists) throw new CoreError("not-found", "المكالمة غير موجودة.");
      const call = snapshot.data() ?? {};
      const callerUid = typeof call.callerUid === "string" ? call.callerUid : "";
      const calleeUid = typeof call.calleeUid === "string" ? call.calleeUid : "";
      if (!callerUid || !calleeUid || callerUid === calleeUid
        || (uid !== callerUid && uid !== calleeUid)) {
        throw new CoreError("permission-denied", "ليست لديك صلاحية لتغيير هذه المكالمة.");
      }

      const currentStatus = typeof call.status === "string" ? call.status : call.state;
      const targetStatus = input.targetStatus;
      const isCallee = uid === calleeUid;

      if (currentStatus === targetStatus) {
        if (targetStatus === "declined" && !isCallee) {
          throw new CoreError("permission-denied", "رفض المكالمة متاح للطرف المستقبِل فقط.");
        }
        if (targetStatus === "accepted" && input.fromState === "ringing" && !isCallee) {
          throw new CoreError("permission-denied", "قبول المكالمة متاح للطرف المستقبِل فقط.");
        }
        return currentStatus;
      }

      if (currentStatus !== input.expectedStatus) {
        throw new CoreError("failed-precondition", "تغيرت حالة المكالمة؛ حدّث الشاشة ثم حاول مجدداً.");
      }

      if (targetStatus === "accepted" || targetStatus === "declined") {
        if (!isCallee) {
          throw new CoreError("permission-denied", targetStatus === "accepted"
            ? "قبول المكالمة متاح للطرف المستقبِل فقط."
            : "رفض المكالمة متاح للطرف المستقبِل فقط.");
        }
        if (currentStatus !== "ringing") {
          throw new CoreError("failed-precondition", "لم تعد المكالمة في حالة انتظار.");
        }
        const expiresAt = call.expiresAt;
        if (!(expiresAt instanceof Timestamp) || expiresAt.toMillis() <= now.toMillis()) {
          throw new CoreError("failed-precondition", "انتهت مهلة رنين المكالمة.");
        }
      } else if (targetStatus === "missed") {
        if (currentStatus !== "ringing") {
          throw new CoreError("failed-precondition", "لا يمكن تسجيل المكالمة فائتة في حالتها الحالية.");
        }
        const expiresAt = call.expiresAt;
        if (!(expiresAt instanceof Timestamp) || expiresAt.toMillis() > now.toMillis()) {
          throw new CoreError("failed-precondition", "لم تنتهِ مهلة رنين المكالمة بعد.");
        }
      } else if (targetStatus === "ended" || targetStatus === "failed") {
        if (currentStatus !== "ringing" && currentStatus !== "accepted") {
          throw new CoreError("failed-precondition", "لا يمكن إنهاء المكالمة في حالتها الحالية.");
        }
      } else {
        throw new CoreError("invalid-argument", "حالة المكالمة المطلوبة غير مدعومة.");
      }

      transaction.update(callRef, { status: targetStatus, updatedAt: now });
      return targetStatus;
    });

    return NextResponse.json({ ok: true, data: { callId: input.callId, status } });
  } catch (error) {
    return errorResponse(error);
  }
}

export async function handleCallTurnCredentials(request: Request): Promise<Response> {
  try {
    assertOrigin(request);
    if (!isTurnCredentialsMethodAllowed(request.method)) return NextResponse.json({ error: "Method not allowed." }, { status: 405, headers: { Allow: "POST" } });
    const app = adminApp(request);
    await applyIpRateLimit(app, request, "callTurnCredentials", 30, 60_000);
    const uid = await verifiedUid(request, app);
    const db = getFirestore(app);
    await reserveRateLimit(db, uid, "callTurnCredentials", 10, 60_000);
    const appName = process.env.OPENRELAY_APP_NAME?.trim() ?? "";
    const apiKey = process.env.OPENRELAY_API_KEY?.trim() ?? "";
    if (!appName && !apiKey) {
      return NextResponse.json({
        ok: true,
        data: {
          iceServers: [{ urls: ["stun:stun.l.google.com:19302"] }],
          turnAvailable: false,
          expiresAt: null
        }
      });
    }
    if (!/^[a-z0-9-]{2,63}$/i.test(appName) || !apiKey) {
      throw new Error("Open Relay credentials are incomplete.");
    }
    const endpoint = new URL(`https://${appName}.metered.live/api/v1/turn/credentials`);
    endpoint.searchParams.set("apiKey", apiKey);
    const upstream = await fetch(endpoint, { method: "GET", headers: { accept: "application/json" }, cache: "no-store" });
    if (!upstream.ok) throw new Error("Open Relay credential service rejected the request.");
    const payload: unknown = await upstream.json();
    const normalized = normalizeOpenRelayIceServers(payload);
    return NextResponse.json({
      ok: true,
      data: { ...normalized, expiresAt: null }
    });
  } catch (error) {
    return errorResponse(error);
  }
}


export async function handleCallOffer(request: Request): Promise<Response> {
  try {
    assertOrigin(request);
    if (request.method !== "POST") {
      return NextResponse.json({ error: "Method not allowed." }, { status: 405, headers: { Allow: "POST" } });
    }
    const app = adminApp(request);
    await applyIpRateLimit(app, request, "callOffer", 30, 60_000);
    const body = await readJsonObject(request);
    const uid = await verifiedUid(request, app);
    const db = getFirestore(app);
    await reserveRateLimit(db, uid, "callOffer", 20, 60_000);

    let input: ReturnType<typeof parseCallOfferInput>;
    try { input = parseCallOfferInput(body); }
    catch { throw new CoreError("invalid-argument", "بيانات عرض المكالمة غير صالحة."); }

    const callRef = db.collection("calls").doc(input.callId);
    const now = Timestamp.now();
    await db.runTransaction(async transaction => {
      const snapshot = await transaction.get(callRef);
      if (!snapshot.exists) throw new CoreError("not-found", "المكالمة غير موجودة.");
      const call = snapshot.data() ?? {};
      if (call.callerUid !== uid) {
        throw new CoreError("permission-denied", "إرسال عرض المكالمة متاح للطرف الذي بدأها فقط.");
      }
      if (call.status !== "ringing" && call.status !== "accepted") {
        throw new CoreError("failed-precondition", "لم تعد المكالمة تسمح بتحديث الاتصال.");
      }
      if (call.status === "ringing"
        && call.expiresAt instanceof Timestamp
        && call.expiresAt.toMillis() <= now.toMillis()) {
        throw new CoreError("failed-precondition", "انتهت مهلة رنين المكالمة.");
      }
      const currentRevision = Number.isSafeInteger(call.offerRevision) ? call.offerRevision : 0;
      if (input.revision <= currentRevision) {
        throw new CoreError("failed-precondition", "نسخة عرض الاتصال قديمة أو مكررة.");
      }
      transaction.update(callRef, {
        offer: { type: "offer", sdp: input.sdp },
        offerRevision: input.revision,
        answer: FieldValue.delete(),
        answerRevision: -1,
        updatedAt: now
      });
    });

    return NextResponse.json({ ok: true, data: { callId: input.callId, revision: input.revision } });
  } catch (error) {
    return errorResponse(error);
  }
}
