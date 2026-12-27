import { applicationDefault, getApps, initializeApp, type App } from "firebase-admin/app";
import { existsSync, writeFileSync } from "node:fs";
import { getAuth } from "firebase-admin/auth";
import { getStorage } from "firebase-admin/storage";
import { getMessaging } from "firebase-admin/messaging";
import { FieldValue, Timestamp } from "firebase-admin/firestore";
import { APPROVED_FIREBASE_PROJECT_ID, isUsingEmulators, serverFirestore } from "./firebase-project";
import { createHash } from "node:crypto";
import { reserveRateLimitWindows } from "./rate-limit-core.mjs";
import {
  buildCloudinaryThumbnailUrl,
  buildPreparedReelUploadConfig,
  canRePrepareReelDraft,
  extractHashtags,
  hasValidBearerHeaderFormat,
  isCloudinarySignatureExpired,
  isValidUniqueUploadId,
  mapLegacyStatusToPublicationState,
  sanitizeOptionalMediaMetadata,
  validateReelVideoUrlForSubmission,
  verifyCloudinaryVideoHeaders,
} from "./reels-upload-core.mjs";
import { applyTeacherClaimsOutboxOperation } from "../../../../functions/src/teacherClaimsOutbox";
import { createTeacherAgreementAcceptances } from "../../../../functions/src/teacherAgreements";
import { cleanupAccountData } from "../../../../functions/src/shared/accountDeletion";
import { directConversationId } from "../../../../functions/src/conversationLogic";
import { NextResponse } from "next/server";
import {
  createStatus, sendFriendRequest, cancelFriendRequest, createOrGetDirectConversation,
  acceptFriendRequest, rejectFriendRequest, removeFriend,
  blockUser, unblockUser, createGroupConversation, addGroupParticipants, removeGroupParticipant,
  type StorePort, type TransactionPort, CoreError,
} from "../../../../functions/src/shared/serverCore";
import { authenticateBearer, publicErrorMessage } from "../../../../functions/src/shared/serverAuth";
import {
  handleAddReelComment,
  handleCancelReel,
  handleDeleteReel,
  handleGetReelStatus,
  handleGetTurnCredentials,
  handleMatchContacts,
  handleNotifyConversationMessage,
  handlePrepareConversationVoice,
  handleProcessMediaCleanupOutbox,
  handleRecordReelView,
  handleReportReel,
  handleSubmitConversationVoice,
  handleSyncUserProfile,
  handleToggleFollowCreator,
  handleToggleReelLike,
} from "./imi-social-handlers";
import {
  handleAcademyLiveLifecycle,
  handleConfirmAcademyReplayUpload,
  handleCreateLiveSession,
  handleDecidePostLiveVideo,
  handleDeleteOwnReplay,
  handlePrepareAcademyReplayUpload,
  handlePublishRecordedVideo,
  handleToggleReaction,
  handleUpdateLiveSessionStatus,
  handleUpsertTeacherPage,
} from "./imi-academy-handlers";

export async function sendPushToUser(
  app: App,
  targetUid: string,
  payload: {
    kind?: "message" | "call" | "academy";
    title: string;
    body: string;
    data: Record<string, string>;
  }
): Promise<{ sent: number; failed: number }> {
  try {
    const db = serverFirestore(app);
    const userSnap = await db.doc(`users/${targetUid}`).get();
    if (userSnap.exists) {
      if (payload.kind === "call" && userSnap.get("pushCallsEnabled") === false) {
        return { sent: 0, failed: 0 };
      }
      if (payload.kind === "message" && userSnap.get("pushMessagesEnabled") === false) {
        return { sent: 0, failed: 0 };
      }
    }

    const tokenSnapshot = await db.collection("users").doc(targetUid)
      .collection("fcmTokens").limit(50).get();
    const tokens = tokenSnapshot.docs
      .map(d => d.get("token"))
      .filter((t): t is string => typeof t === "string" && t.length > 20);

    if (tokens.length === 0) return { sent: 0, failed: 0 };

    const messaging = getMessaging(app);
    // Data-only high-priority payload ensures ImiMessagingService.onMessageReceived
    // executes consistently in foreground, background, and killed states.
    const result = await messaging.sendEachForMulticast({
      tokens,
      data: {
        title: payload.title,
        body: payload.body,
        ...payload.data,
      },
      android: {
        priority: "high",
        ttl: payload.kind === "call" ? 45_000 : 24 * 60 * 60_000,
      },
    });

    const invalidTokenRefs = result.responses.flatMap((res, idx) => {
      const code = res.error?.code;
      return code === "messaging/registration-token-not-registered"
        || code === "messaging/invalid-registration-token"
        ? [tokenSnapshot.docs[idx].ref]
        : [];
    });
    if (invalidTokenRefs.length > 0) {
      await Promise.all(invalidTokenRefs.map(ref => ref.delete()));
    }
    return { sent: result.successCount, failed: result.failureCount };
  } catch {
    return { sent: 0, failed: 0 };
  }
}

type Operation =
  | "submitTeacherApplication" | "reviewTeacherApplication" | "saveTeacherProfile" | "publishCurriculum"
  | "createStatus" | "sendFriendRequest" | "cancelFriendRequest" | "createOrGetDirectConversation"
  | "acceptFriendRequest" | "rejectFriendRequest" | "removeFriend" | "blockUser" | "unblockUser"
  | "createGroupConversation" | "addGroupParticipants" | "removeGroupParticipant"
  | "notifyConversationMessage" | "getTurnCredentials" | "syncUserProfile" | "matchContacts"
  | "toggleReelLike" | "addReelComment" | "recordReelView" | "reportReel" | "deleteReel" | "cancelReel" | "getReelStatus" | "toggleFollowCreator"
  | "prepareReel" | "submitReel" | "reviewReel" | "deleteMyAccount" | "createCall" | "respondToCall"
  | "prepareConversationVoice" | "submitConversationVoice"
  | "createAcademyLiveSession" | "updateAcademyLiveSessionStatus"
  | "publishAcademyVideo" | "decideAcademyVideo" | "toggleAcademyReaction" | "retryMediaCleanup"
  | "upsertAcademyTeacherPage" | "academyLiveLifecycle" | "deleteAcademyOwnReplay"
  | "prepareAcademyReplayUpload" | "confirmAcademyReplayUpload";
const limits: Record<Operation, { count: number; windowMs: number }> = {
  submitTeacherApplication: { count: 3, windowMs: 24 * 60 * 60_000 },
  reviewTeacherApplication: { count: 60, windowMs: 60_000 },
  saveTeacherProfile: { count: 5, windowMs: 60_000 },
  createStatus: { count: 2, windowMs: 60_000 },
  sendFriendRequest: { count: 10, windowMs: 60 * 60_000 },
  cancelFriendRequest: { count: 20, windowMs: 60_000 },
  createOrGetDirectConversation: { count: 20, windowMs: 60_000 },
  acceptFriendRequest: { count: 30, windowMs: 60_000 },
  rejectFriendRequest: { count: 30, windowMs: 60_000 },
  removeFriend: { count: 10, windowMs: 60_000 },
  blockUser: { count: 10, windowMs: 60_000 },
  unblockUser: { count: 20, windowMs: 60_000 },
  createGroupConversation: { count: 5, windowMs: 60_000 },
  addGroupParticipants: { count: 10, windowMs: 60_000 },
  removeGroupParticipant: { count: 15, windowMs: 60_000 },
  notifyConversationMessage: { count: 60, windowMs: 60_000 },
  getTurnCredentials: { count: 20, windowMs: 60_000 },
  syncUserProfile: { count: 20, windowMs: 60_000 },
  matchContacts: { count: 15, windowMs: 60_000 },
  toggleReelLike: { count: 60, windowMs: 60_000 },
  addReelComment: { count: 20, windowMs: 60_000 },
  recordReelView: { count: 60, windowMs: 60_000 },
  reportReel: { count: 10, windowMs: 60 * 60_000 },
  deleteReel: { count: 10, windowMs: 60_000 },
  cancelReel: { count: 20, windowMs: 60_000 },
  getReelStatus: { count: 60, windowMs: 60_000 },
  toggleFollowCreator: { count: 30, windowMs: 60_000 },
  prepareReel: { count: 10, windowMs: 60 * 60_000 },
  submitReel: { count: 10, windowMs: 60 * 60_000 },
  reviewReel: { count: 60, windowMs: 60_000 },
  deleteMyAccount: { count: 1, windowMs: 24 * 60 * 60_000 },
  publishCurriculum: { count: 5, windowMs: 60_000 },
  createCall: { count: 10, windowMs: 60_000 },
  respondToCall: { count: 20, windowMs: 60_000 },
  prepareConversationVoice: { count: 20, windowMs: 60_000 },
  submitConversationVoice: { count: 20, windowMs: 60_000 },
  createAcademyLiveSession: { count: 10, windowMs: 60_000 },
  updateAcademyLiveSessionStatus: { count: 20, windowMs: 60_000 },
  publishAcademyVideo: { count: 10, windowMs: 60_000 },
  decideAcademyVideo: { count: 20, windowMs: 60_000 },
  toggleAcademyReaction: { count: 60, windowMs: 60_000 },
  retryMediaCleanup: { count: 10, windowMs: 60_000 },
  upsertAcademyTeacherPage: { count: 10, windowMs: 60_000 },
  academyLiveLifecycle: { count: 30, windowMs: 60_000 },
  deleteAcademyOwnReplay: { count: 15, windowMs: 60_000 },
  prepareAcademyReplayUpload: { count: 10, windowMs: 60_000 },
  confirmAcademyReplayUpload: { count: 10, windowMs: 60_000 },
};

export function adminApp(request: Request): App {
  const projectId = process.env.FIREBASE_PROJECT_ID || process.env.NEXT_PUBLIC_FIREBASE_PROJECT_ID;
  const usingEmulators = isUsingEmulators(projectId);
  if (!projectId || (!usingEmulators && projectId !== APPROVED_FIREBASE_PROJECT_ID)) {
    throw new Error("Firebase project configuration is unavailable.");
  }
  const existing = getApps().find(app => app.name === "imi-server-api");
  if (usingEmulators) return existing ?? initializeApp({ projectId }, "imi-server-api");

  const oidcToken = request.headers.get("x-vercel-oidc-token") || process.env.VERCEL_OIDC_TOKEN;
  if (!oidcToken) throw new Error("Vercel OIDC identity token is unavailable.");

  const projectNumber = process.env.GCP_PROJECT_NUMBER;
  const poolId = process.env.GCP_WORKLOAD_IDENTITY_POOL_ID;
  const providerId = process.env.GCP_WORKLOAD_IDENTITY_POOL_PROVIDER_ID;
  const serviceAccountEmail = process.env.FIREBASE_SERVICE_ACCOUNT_EMAIL;
  if (!projectNumber || !poolId || !providerId || !serviceAccountEmail) {
    throw new Error("Google Workload Identity Federation is not configured.");
  }

  const TOKEN_FILE = "/tmp/imi-vercel-oidc-token";
  const WIF_FILE = "/tmp/imi-wif-config.json";
  writeFileSync(TOKEN_FILE, oidcToken, { mode: 0o600 });
  if (!existsSync(WIF_FILE)) {
    writeFileSync(
      WIF_FILE,
      JSON.stringify({
        type: "external_account",
        audience: `//iam.googleapis.com/projects/${projectNumber}/locations/global/workloadIdentityPools/${poolId}/providers/${providerId}`,
        subject_token_type: "urn:ietf:params:oauth:token-type:jwt",
        token_url: "https://sts.googleapis.com/v1/token",
        service_account_impersonation_url: `https://iamcredentials.googleapis.com/v1/projects/-/serviceAccounts/${serviceAccountEmail}:generateAccessToken`,
        credential_source: { file: { path: TOKEN_FILE } },
      }),
      { mode: 0o600 }
    );
  }
  process.env.GOOGLE_APPLICATION_CREDENTIALS = WIF_FILE;

  if (existing) return existing;

  return initializeApp({ credential: applicationDefault(), projectId }, "imi-server-api");
}

function assertOrigin(request: Request): void {
  const origin = request.headers.get("origin");
  if (!origin) return; // Native clients do not send Origin; bearer auth remains mandatory.
  const url = new URL(request.url);
  const forwardedHost = request.headers.get("x-forwarded-host")?.split(",")[0]?.trim();
  const host = request.headers.get("host")?.trim();
  const forwardedProto = request.headers.get("x-forwarded-proto")?.split(",")[0]?.trim();
  const protocol = forwardedProto || url.protocol.slice(0, -1);
  const allowedOrigins = new Set<string>([url.origin]);
  if (host) allowedOrigins.add(`${protocol}://${host}`);
  if (forwardedHost) allowedOrigins.add(`${protocol}://${forwardedHost}`);
  if (!allowedOrigins.has(origin)) {
    throw new Error("ORIGIN_REJECTED");
  }
}

function makeStore(app: App): StorePort {
  const db = serverFirestore(app);
  const auth = getAuth(app);
  return {
    runTransaction: <T>(work: (tx: TransactionPort) => Promise<T>) => db.runTransaction(async transaction => work({
      get: async path => {
        const snapshot = await transaction.get(db.doc(path));
        return { exists: snapshot.exists, data: snapshot.data() ?? {} };
      },
      create: (path, data) => transaction.create(db.doc(path), data),
      set: (path, data) => transaction.set(db.doc(path), data),
      update: (path, data) => transaction.update(db.doc(path), data),
      delete: path => transaction.delete(db.doc(path)),
    })),
    getDocument: async path => { const snapshot = await db.doc(path).get(); return { exists: snapshot.exists, data: snapshot.data() ?? {} }; },
    getActiveCalls: async (callerUid, calleeUid) => {
      const snapshot = await db.collection("calls").where("callerUid", "==", callerUid)
        .where("calleeUid", "==", calleeUid).where("status", "in", ["ringing", "accepted"]).get();
      return snapshot.docs.map(item => ({ id: item.id }));
    },
    newId: () => db.collection("_imi_ids").doc().id,
    nowMillis: () => Date.now(),
    serverTimestamp: () => FieldValue.serverTimestamp(),
    timestampFromMillis: value => Timestamp.fromMillis(value),
    timestampToMillis: value => {
      if (value && typeof (value as { toMillis?: unknown }).toMillis === "function") return (value as Timestamp).toMillis();
      if (value instanceof Date) return value.getTime();
      return typeof value === "number" ? value : undefined;
    },
    isVerifiedTeacher: async uid => (await auth.getUser(uid)).customClaims?.teacherVerified === true,
    directConversationId,
  };
}

async function applyRateLimit(app: App, uid: string, operation: Operation): Promise<void> {
  const db = serverFirestore(app);
  const policies = operation === "sendFriendRequest"
    ? [{ label: "hour", count: 10, windowMs: 60 * 60_000 }, { label: "day", count: 30, windowMs: 24 * 60 * 60_000 }]
    : [{ label: "window", ...limits[operation] }];
  const now = Date.now();
  const key = createHash("sha256").update(`${operation}:${uid}`).digest("hex");
  const ref = db.doc(`apiRateLimits/${key}`);
  await reserveRateLimitWindows({
    runTransaction: work => db.runTransaction(async transaction => work({
      get: async () => {
        const snapshot = await transaction.get(ref);
        if (!snapshot.exists) return null;
        const stored = (snapshot.get("windows") ?? {}) as Record<string, { windowStartedAt: Timestamp; count: number }>;
        return {
          windows: Object.fromEntries(Object.entries(stored).map(([label, value]) => [
            label, { windowStartedAt: value.windowStartedAt.toMillis(), count: Number(value.count) }
          ]))
        };
      },
      set: (_key, value) => transaction.set(ref, {
        operation,
        uidHash: key,
        windows: Object.fromEntries(Object.entries(value.windows).map(([label, window]) => [
          label, { windowStartedAt: Timestamp.fromMillis(window.windowStartedAt), count: window.count }
        ]))
      })
    }))
  }, key, policies, now);
}

export async function handleDeleteAccount(request: Request): Promise<Response> {
  try {
    assertOrigin(request);
    if (request.method !== "POST") return NextResponse.json({ error: "Method not allowed." }, { status: 405 });
    if (process.env.IMI_ACCOUNT_DELETION_ENABLED !== "true") {
      return NextResponse.json(
        { error: "حذف الحساب معطّل افتراضياً حتى اكتمال التحقق من جميع مسارات التنظيف." },
        { status: 503 }
      );
    }
    if (!(request.headers.get("content-type") ?? "").toLowerCase().includes("application/json")) {
      return NextResponse.json({ error: "Content-Type must be application/json." }, { status: 415 });
    }
    const raw = await request.text();
    if (new TextEncoder().encode(raw).byteLength > 2048) {
      return NextResponse.json({ error: "Request body is too large." }, { status: 413 });
    }
    let body: Record<string, unknown>;
    try {
      const parsed: unknown = JSON.parse(raw);
      if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) throw new Error("invalid");
      body = parsed as Record<string, unknown>;
    } catch {
      return NextResponse.json({ error: "Invalid JSON body." }, { status: 400 });
    }
    if (body.confirmation !== "DELETE") {
      return NextResponse.json({ error: "اكتب DELETE لتأكيد حذف الحساب وبياناته." }, { status: 400 });
    }

    const authorization = request.headers.get("authorization") ?? "";
    const match = /^Bearer\s+(.+)$/i.exec(authorization);
    if (!match) return NextResponse.json({ error: "Unauthorized." }, { status: 401 });
    const app = adminApp(request);
    const decoded = await getAuth(app).verifyIdToken(match[1], true);
    const authTime = Number(decoded.auth_time ?? 0) * 1000;
    if (!authTime || Date.now() - authTime > 5 * 60_000) {
      return NextResponse.json({ error: "لأمان حسابك، سجّل الدخول من جديد ثم أعد طلب الحذف." }, { status: 412 });
    }

    await applyRateLimit(app, decoded.uid, "deleteMyAccount");
    let bucket: Parameters<typeof cleanupAccountData>[1] = null;
    try {
      bucket = getStorage(app).bucket() as unknown as Parameters<typeof cleanupAccountData>[1];
    } catch {
      bucket = null;
    }
    await cleanupAccountData(
      serverFirestore(app) as unknown as Parameters<typeof cleanupAccountData>[0],
      bucket,
      decoded.uid
    );
    await getAuth(app).deleteUser(decoded.uid);
    return NextResponse.json({ ok: true, data: { deleted: true } });
  } catch (error) {
    const code = typeof error === "object" && error && "code" in error ? String((error as { code: unknown }).code) : "";
    const status = code === "auth/id-token-expired" || code === "auth/invalid-id-token" ? 401
      : code === "RATE_LIMIT" || code === "resource-exhausted" ? 429
      : 500;
    return NextResponse.json(
      { error: status === 500 ? "تعذر حذف الحساب بالكامل. أعد المحاولة بعد مراجعة حالة التخزين." : "تعذر تنفيذ طلب الحذف." },
      { status }
    );
  }
}

async function publishedNodeIds(app: App, value: unknown, type: "level" | "subject"): Promise<string[]> {
  if (!Array.isArray(value) || value.length < 1 || value.length > 12
    || value.some(id => typeof id !== "string" || !/^[a-z0-9][a-z0-9_-]{1,100}$/.test(id))) {
    throw new CoreError("invalid-argument", "اختيارات المستوى أو المواد غير صالحة.");
  }
  const ids = [...new Set(value as string[])];
  const db = serverFirestore(app);
  const docs = await Promise.all(ids.map(id => db.collection("curriculumNodes").doc(id).get()));
  if (docs.some(d => !d.exists || d.get("status") !== "published"
    || d.get("needsReview") === true || d.get("type") !== type)) {
    throw new CoreError("failed-precondition", "تتضمن الاختيارات عقدة غير منشورة أو من نوع غير صحيح.");
  }
  return ids;
}

export async function handleImiPost(request: Request, operation: Operation): Promise<Response> {
  try {
    assertOrigin(request);
    if (request.method !== "POST") return NextResponse.json({ error: "Method not allowed." }, { status: 405 });
    if (!(request.headers.get("content-type") ?? "").toLowerCase().includes("application/json")) {
      return NextResponse.json({ error: "Content-Type must be application/json." }, { status: 415 });
    }
    const raw = await request.text();
    if (new TextEncoder().encode(raw).byteLength > 8192) {
      return NextResponse.json({ error: "Request body is too large." }, { status: 413 });
    }
    let body: Record<string, unknown>;
    try {
      const parsed: unknown = JSON.parse(raw);
      if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) throw new Error("invalid");
      body = parsed as Record<string, unknown>;
    } catch {
      return NextResponse.json({ error: "Invalid JSON body." }, { status: 400 });
    }

    const authHeader = request.headers.get("authorization");
    const bearerCheck = hasValidBearerHeaderFormat(authHeader);
    if (!bearerCheck.ok) {
      throw new CoreError("unauthenticated", bearerCheck.message);
    }

    const app = adminApp(request);
    let emailVerifiedRequired = false;
    let accountDisabled = false;
    const uid = await authenticateBearer(authHeader, {
      verifyIdToken: async token => {
        try {
          const decoded = await getAuth(app).verifyIdToken(token, true);
          const signInProvider = decoded.firebase?.sign_in_provider;
          if (signInProvider === "password" && decoded.email_verified !== true) {
            emailVerifiedRequired = true;
            throw new Error("EMAIL_NOT_VERIFIED");
          }
          return decoded;
        } catch (err) {
          const code = typeof err === "object" && err && "code" in err
            ? String((err as { code?: unknown }).code)
            : "";
          if (code === "auth/user-disabled") {
            accountDisabled = true;
          }
          throw err;
        }
      },
    }).catch(err => {
      if (accountDisabled) {
        throw new CoreError("permission-denied", "تم تعطيل هذا الحساب.");
      }
      if (emailVerifiedRequired) {
        throw new CoreError("permission-denied", "يرجى تأكيد بريدك الإلكتروني أولاً.");
      }
      throw err;
    });
    await applyRateLimit(app, uid, operation);
    const store = makeStore(app);
    const handlers: Record<Operation, () => Promise<unknown>> = {
      createStatus: () => createStatus(store, uid, body),
      sendFriendRequest: () => sendFriendRequest(store, uid, body),
      cancelFriendRequest: () => cancelFriendRequest(store, uid, body),
      createOrGetDirectConversation: () => createOrGetDirectConversation(store, uid, body),
      acceptFriendRequest: () => acceptFriendRequest(store, uid, body),
      rejectFriendRequest: () => rejectFriendRequest(store, uid, body),
      removeFriend: () => removeFriend(store, uid, body),
      blockUser: () => blockUser(store, uid, body),
      unblockUser: () => unblockUser(store, uid, body),
      createGroupConversation: () => createGroupConversation(store, uid, body),
      addGroupParticipants: () => addGroupParticipants(store, uid, body),
      removeGroupParticipant: () => removeGroupParticipant(store, uid, body),
      notifyConversationMessage: () => handleNotifyConversationMessage(app, uid, body, sendPushToUser),
      getTurnCredentials: async () => handleGetTurnCredentials(uid),
      syncUserProfile: () => handleSyncUserProfile(app, uid, body),
      matchContacts: () => handleMatchContacts(app, uid, body),
      toggleReelLike: () => handleToggleReelLike(app, uid, body),
      addReelComment: () => handleAddReelComment(app, uid, body),
      recordReelView: () => handleRecordReelView(app, uid, body),
      reportReel: () => handleReportReel(app, uid, body),
      deleteReel: () => handleDeleteReel(app, uid, body),
      cancelReel: () => handleCancelReel(app, uid, body),
      getReelStatus: () => handleGetReelStatus(app, uid, body),
      toggleFollowCreator: () => handleToggleFollowCreator(app, uid, body),
      publishCurriculum: async () => {
        const admin = await getAuth(app).getUser(uid);
        if (admin.customClaims?.admin !== true) {
          throw new CoreError("permission-denied", "هذه العملية للمشرفين فقط.");
        }
        const scopeId = typeof body.scopeId === "string" ? body.scopeId.trim() : "";
        if (!/^[a-z0-9][a-z0-9_-]{1,100}$/.test(scopeId)) {
          throw new CoreError("invalid-argument", "معرّف النطاق غير صالح.");
        }
        const dryRun = body.dryRun !== false;
        if (!dryRun && body.confirmation !== "PUBLISH") {
          throw new CoreError("invalid-argument", "اكتب PUBLISH للتأكيد.");
        }
        const db = serverFirestore(app);
        const all = await db.collection("curriculumNodes").get();
        const nodes = new Map<string, { parentId: string | null; type: string; status: string; needsReview: boolean; nameAr: string }>();
        for (const document of all.docs) {
          const value = document.data();
          nodes.set(document.id, {
            parentId: typeof value.parentId === "string" ? value.parentId : null,
            type: String(value.type ?? ""),
            status: String(value.status ?? ""),
            needsReview: value.needsReview === true,
            nameAr: typeof value.nameAr === "string" ? value.nameAr : "",
          });
        }
        const scope = nodes.get(scopeId);
        if (!scope || scope.type !== "level") {
          throw new CoreError("invalid-argument", "نطاق النشر يجب أن يكون مستوى دراسياً موجوداً.");
        }
        if (scope.parentId) {
          const parent = nodes.get(scope.parentId);
          if (!parent || parent.status !== "published" || parent.needsReview) {
            throw new CoreError("invalid-argument", "انشر العقدة الأب أولاً.");
          }
        }
        const children = new Map<string, string[]>();
        for (const [id, node] of nodes) {
          if (node.parentId) children.set(node.parentId, [...(children.get(node.parentId) ?? []), id]);
        }
        const targets: string[] = [];
        const seen = new Set<string>();
        const queue = [scopeId];
        while (queue.length) {
          const id = queue.shift() as string;
          if (seen.has(id)) continue;
          seen.add(id);
          const node = nodes.get(id);
          if (!node) continue;
          if (node.status === "hidden" && node.needsReview
            && ["level", "track", "subject", "unit"].includes(node.type)
            && node.nameAr.trim()) targets.push(id);
          queue.push(...(children.get(id) ?? []));
        }
        if (targets.length > 5000) {
          throw new CoreError("resource-exhausted", "نطاق النشر أكبر من الحد الآمن؛ قسّمه إلى مستويات أصغر.");
        }
        const byType: Record<string, number> = {};
        for (const id of targets) {
          const type = nodes.get(id)?.type ?? "unknown";
          byType[type] = (byType[type] ?? 0) + 1;
        }
        if (!dryRun) {
          for (let offset = 0; offset < targets.length; offset += 400) {
            const batch = db.batch();
            for (const id of targets.slice(offset, offset + 400)) {
              batch.update(db.collection("curriculumNodes").doc(id), {
                status: "published",
                needsReview: false,
                updatedAt: FieldValue.serverTimestamp(),
              });
            }
            await batch.commit();
          }
          await db.collection("adminAuditLogs").add({
            action: "publishCurriculum",
            actorUid: uid,
            scopeId,
            count: targets.length,
            byType,
            createdAt: FieldValue.serverTimestamp(),
          });
        }
        return { dryRun, scopeId, count: targets.length, byType };
      },
      prepareReel: async () => {
        const reelId = typeof body.reelId === "string" ? body.reelId.trim() : "";
        const rawUploadId = typeof body.uploadId === "string" ? body.uploadId.trim() : "";
        const uploadId = rawUploadId ? rawUploadId : reelId;
        const caption = typeof body.caption === "string" ? body.caption.trim() : "";
        const contentType = body.contentType;
        if (!/^[A-Za-z0-9_-]{8,128}$/.test(reelId)) throw new CoreError("invalid-argument", "معرّف المقطع غير صالح.");
        if (!isValidUniqueUploadId(uploadId)) throw new CoreError("invalid-argument", "معرّف عملية الرفع غير صالح.");
        if (caption.length > 300) throw new CoreError("invalid-argument", "الوصف يتجاوز 300 حرف.");
        if (contentType !== "video/mp4" && contentType !== "video/webm") throw new CoreError("invalid-argument", "صيغة الفيديو غير مدعومة.");
        const nowSeconds = Math.floor(Date.now() / 1000);
        const prepared = buildPreparedReelUploadConfig({ uid, reelId, nowSeconds });
        if (!prepared) {
          throw new CoreError("unavailable", "رفع مقاطع Reels عبر Cloudinary غير مفعّل حالياً على الخادم.");
        }
        const extension = contentType === "video/webm" ? "webm" : "mp4";
        const storagePath = `reels/${uid}/${reelId}/video.${extension}`;
        const publicId = prepared.provider === "cloudinary" ? `imi_reels/${uid}/${reelId}` : "";
        const signatureExpiresAt = typeof prepared.signatureExpiresAt === "number"
          ? prepared.signatureExpiresAt
          : undefined;
        const hashtags = extractHashtags(caption);
        const reelRef = serverFirestore(app).collection("reels").doc(reelId);
        let rePrepared = false;
        await serverFirestore(app).runTransaction(async transaction => {
          const existing = await transaction.get(reelRef);
          if (existing.exists) {
            const canRetry = canRePrepareReelDraft({
              existingOwnerUid: existing.get("ownerUid"),
              requestUid: uid,
              existingStatus: existing.get("status"),
              existingPublicationState: existing.get("publicationState"),
              existingStoragePath: existing.get("storagePath"),
              expectedStoragePath: storagePath,
            });
            if (!canRetry) {
              throw new CoreError("already-exists", "هذا المقطع مسجل مسبقاً أو ملغى أو محذوف.");
            }
            const updatePatch: Record<string, unknown> = {
              caption,
              description: caption,
              hashtags,
              uploadId,
              uploadProvider: prepared.provider,
              publicationState: "UPLOADING",
              uploadTimestamp: nowSeconds,
              updatedAt: FieldValue.serverTimestamp(),
            };
            if (publicId) updatePatch.publicId = publicId;
            if (signatureExpiresAt !== undefined) {
              updatePatch.signatureExpiresAt = signatureExpiresAt;
            }
            transaction.update(reelRef, updatePatch);
            rePrepared = true;
            return;
          }
          const draftDoc: Record<string, unknown> = {
            reelId,
            uploadId,
            ownerUid: uid,
            caption,
            description: caption,
            hashtags,
            visibility: "public",
            storagePath,
            publicId: publicId || null,
            providerAssetId: publicId || null,
            contentType,
            uploadProvider: prepared.provider,
            status: "uploading",
            publicationState: "DRAFT",
            likesCount: 0,
            commentsCount: 0,
            viewsCount: 0,
            interactionCounters: { likes: 0, comments: 0, views: 0 },
            uploadTimestamp: nowSeconds,
            createdAt: FieldValue.serverTimestamp(),
            updatedAt: FieldValue.serverTimestamp(),
            reviewedAt: null,
            reviewedBy: null,
          };
          if (signatureExpiresAt !== undefined) {
            draftDoc.signatureExpiresAt = signatureExpiresAt;
          }
          transaction.create(reelRef, draftDoc);
        });

        return {
          reelId,
          uploadId,
          status: "uploading",
          publicationState: rePrepared ? "UPLOADING" : "DRAFT",
          storagePath,
          publicId: publicId || undefined,
          uploadProvider: prepared.provider,
          uploadUrl: prepared.uploadUrl,
          signatureExpiresAt,
          uploadParams: prepared.uploadParams,
          rePrepared,
        };
      },
      submitReel: async () => {
        const reelId = typeof body.reelId === "string" ? body.reelId.trim() : "";
        const rawUploadId = typeof body.uploadId === "string" ? body.uploadId.trim() : "";
        const caption = typeof body.caption === "string" ? body.caption.trim() : "";
        const contentType = body.contentType;
        if (!/^[A-Za-z0-9_-]{8,128}$/.test(reelId)) throw new CoreError("invalid-argument", "معرّف المقطع غير صالح.");
        if (rawUploadId && !isValidUniqueUploadId(rawUploadId)) throw new CoreError("invalid-argument", "معرّف عملية الرفع غير صالح.");
        if (caption.length > 300) throw new CoreError("invalid-argument", "الوصف يتجاوز 300 حرف.");
        if (contentType !== "video/mp4" && contentType !== "video/webm") throw new CoreError("invalid-argument", "صيغة الفيديو غير مدعومة.");
        const extension = contentType === "video/webm" ? "webm" : "mp4";
        const expectedPath = `reels/${uid}/${reelId}/video.${extension}`;
        if (body.storagePath !== expectedPath) throw new CoreError("invalid-argument", "مسار الفيديو لا يطابق حسابك أو معرّف المقطع.");
        const optMeta = sanitizeOptionalMediaMetadata(body);
        const hashtags = extractHashtags(caption);

        const reelRef = serverFirestore(app).collection("reels").doc(reelId);
        const currentSnap = await reelRef.get();
        if (!currentSnap.exists || currentSnap.get("ownerUid") !== uid
          || currentSnap.get("storagePath") !== expectedPath
          || currentSnap.get("contentType") !== contentType) {
          throw new CoreError("failed-precondition", "لم يتم تجهيز مستند المقطع أو لا تطابق بياناته الملف.");
        }
        const storedUploadId = typeof currentSnap.get("uploadId") === "string" ? (currentSnap.get("uploadId") as string) : "";
        if (storedUploadId && rawUploadId && storedUploadId !== rawUploadId) {
          throw new CoreError("failed-precondition", "معرّف عملية الرفع لا يطابق المسودة الأصلية.");
        }

        const currentStatus = String(currentSnap.get("status") ?? "");
        const currentPubState = mapLegacyStatusToPublicationState(currentStatus, currentSnap.get("publicationState"));
        if (["CANCELLED", "DELETING", "DELETE_FAILED", "DELETED"].includes(currentPubState)) {
          throw new CoreError("failed-precondition", "تم إلغاء هذا المقطع أو حذفه ولا يمكن نشره.");
        }

        const preparedProvider = typeof currentSnap.get("uploadProvider") === "string"
          ? (currentSnap.get("uploadProvider") as string)
          : undefined;
        const urlCheck = validateReelVideoUrlForSubmission({
          videoUrl: body.videoUrl,
          uid,
          reelId,
          expectedStoragePath: expectedPath,
          preparedProvider,
        });
        if (!urlCheck.ok) {
          throw new CoreError(urlCheck.code, urlCheck.message);
        }

        const derivedThumbnailUrl = urlCheck.mode === "cloudinary" && urlCheck.videoUrl
          ? buildCloudinaryThumbnailUrl(urlCheck.videoUrl)
          : null;

        // Idempotent retry: if a prior /submit succeeded right before a client timeout, return success safely.
        if (
          (currentStatus === "pending" || currentStatus === "approved" || currentPubState === "PUBLISHING" || currentPubState === "PUBLISHED")
          && typeof currentSnap.get("videoUrl") === "string"
          && currentSnap.get("videoUrl") === urlCheck.videoUrl
        ) {
          return {
            reelId,
            uploadId: storedUploadId || rawUploadId || reelId,
            status: currentStatus,
            publicationState: currentPubState,
            videoUrl: urlCheck.videoUrl || undefined,
            thumbnailUrl: typeof currentSnap.get("thumbnailUrl") === "string" ? (currentSnap.get("thumbnailUrl") as string) : (derivedThumbnailUrl || undefined),
            idempotent: true,
          };
        }

        if (currentStatus !== "uploading" && !["DRAFT", "UPLOADING", "PUBLISH_FAILED"].includes(currentPubState)) {
          throw new CoreError("failed-precondition", "حالة المقطع لا تسمح بتأكيد النشر.");
        }

        if (preparedProvider === "cloudinary") {
          const expired = isCloudinarySignatureExpired({
            preparedTimestampSeconds: Number(currentSnap.get("uploadTimestamp") ?? 0) || null,
            signatureExpiresAtSeconds: Number(currentSnap.get("signatureExpiresAt") ?? 0) || null,
          });
          if (expired) {
            throw new CoreError("failed-precondition", "انتهت صلاحية توقيع الرفع؛ أعد تجهيز الفيديو وحاول مجدداً.");
          }
        }

        // Server-side verification OUTSIDE Firestore transaction (Saga pattern).
        let verifiedSizeBytes: number | null = null;
        if (urlCheck.mode === "cloudinary" && urlCheck.videoUrl) {
          try {
            const headRes = await fetch(urlCheck.videoUrl, {
              method: "HEAD",
              redirect: "manual",
              signal: AbortSignal.timeout(6_000),
            });
            const verification = verifyCloudinaryVideoHeaders({
              ok: headRes.ok,
              status: headRes.status,
              contentType: headRes.headers.get("content-type"),
              contentLength: headRes.headers.get("content-length"),
            });
            if (!verification.ok) {
              throw new CoreError(verification.code, verification.message);
            }
            verifiedSizeBytes = verification.sizeBytes;
          } catch (verifyErr) {
            if (verifyErr instanceof CoreError) throw verifyErr;
            throw new CoreError("unavailable", "تعذر التحقق من الفيديو المرفوع حالياً؛ أعد المحاولة بعد قليل.");
          }
        } else if (urlCheck.mode === "storage" && !urlCheck.videoUrl) {
          let metadata: Record<string, unknown>;
          try {
            const [actual] = await getStorage(app).bucket().file(expectedPath).getMetadata();
            metadata = actual as Record<string, unknown>;
          } catch {
            throw new CoreError("not-found", "لم يتم العثور على الفيديو المرفوع.");
          }
          const size = Number(metadata.size ?? 0);
          if (metadata.contentType !== contentType || !Number.isFinite(size) || size <= 0 || size > 100 * 1024 * 1024) {
            throw new CoreError("failed-precondition", "بيانات الفيديو أو حجمه لا تطابق الشروط.");
          }
          verifiedSizeBytes = size;
        }

        const canonicalPublicId = preparedProvider === "cloudinary" ? `imi_reels/${uid}/${reelId}` : null;
        const committed = await serverFirestore(app).runTransaction(async transaction => {
          const existing = await transaction.get(reelRef);
          if (!existing.exists || existing.get("ownerUid") !== uid
            || existing.get("storagePath") !== expectedPath
            || existing.get("contentType") !== contentType) {
            throw new CoreError("failed-precondition", "لم يتم تجهيز مستند المقطع أو لا تطابق بياناته الملف.");
          }
          const latestStatus = String(existing.get("status") ?? "");
          const latestPubState = mapLegacyStatusToPublicationState(latestStatus, existing.get("publicationState"));
          if (["CANCELLED", "DELETING", "DELETE_FAILED", "DELETED"].includes(latestPubState)) {
            throw new CoreError("failed-precondition", "تم إلغاء هذا المقطع أو حذفه ولا يمكن نشره.");
          }
          if (
            (latestStatus === "pending" || latestStatus === "approved" || latestPubState === "PUBLISHING" || latestPubState === "PUBLISHED")
            && existing.get("videoUrl") === urlCheck.videoUrl
          ) {
            return { status: latestStatus, publicationState: latestPubState, idempotent: true };
          }
          if (latestStatus !== "uploading" && !["DRAFT", "UPLOADING", "PUBLISH_FAILED"].includes(latestPubState)) {
            throw new CoreError("failed-precondition", "حالة المقطع لا تسمح بتأكيد النشر.");
          }
          const updateData: Record<string, unknown> = {
            reelId,
            uploadId: storedUploadId || rawUploadId || reelId,
            caption,
            description: caption,
            hashtags,
            visibility: optMeta.visibility,
            status: "pending",
            publicationState: "PUBLISHING",
            updatedAt: FieldValue.serverTimestamp(),
          };
          if (canonicalPublicId) {
            updateData.publicId = canonicalPublicId;
            updateData.providerAssetId = canonicalPublicId;
          }
          if (urlCheck.videoUrl) {
            updateData.videoUrl = urlCheck.videoUrl;
          }
          if (derivedThumbnailUrl) {
            updateData.thumbnailUrl = derivedThumbnailUrl;
          }
          if (verifiedSizeBytes !== null) {
            updateData.byteSize = verifiedSizeBytes;
            updateData.size = verifiedSizeBytes;
          }
          if (optMeta.duration !== null) updateData.duration = optMeta.duration;
          if (optMeta.width !== null) updateData.width = optMeta.width;
          if (optMeta.height !== null) updateData.height = optMeta.height;
          if (optMeta.codec !== null) updateData.codec = optMeta.codec;
          transaction.update(reelRef, updateData);
          return { status: "pending", publicationState: "PUBLISHING", idempotent: false };
        });
        return {
          reelId,
          uploadId: storedUploadId || rawUploadId || reelId,
          status: committed.status,
          publicationState: committed.publicationState,
          videoUrl: urlCheck.videoUrl || undefined,
          thumbnailUrl: derivedThumbnailUrl || undefined,
          idempotent: committed.idempotent || undefined,
        };
      },
      reviewReel: async () => {
        const admin = await getAuth(app).getUser(uid);
        if (admin.customClaims?.admin !== true) throw new CoreError("permission-denied", "هذه العملية للمشرفين فقط.");
        const reelId = typeof body.reelId === "string" ? body.reelId.trim() : "";
        const decision = body.decision;
        const note = typeof body.note === "string" ? body.note.trim().slice(0, 500) : "";
        if (!/^[A-Za-z0-9_-]{8,128}$/.test(reelId) || !["approved", "rejected"].includes(String(decision))) {
          throw new CoreError("invalid-argument", "طلب المراجعة غير صالح.");
        }
        const validDecision = decision as "approved" | "rejected";
        const db = serverFirestore(app);
        const reelRef = db.collection("reels").doc(reelId);
        await db.runTransaction(async transaction => {
          const reel = await transaction.get(reelRef);
          if (!reel.exists) throw new CoreError("not-found", "المقطع غير موجود.");
          const curPubState = mapLegacyStatusToPublicationState(reel.get("status"), reel.get("publicationState"));
          if (reel.get("status") !== "pending" || ["CANCELLED", "DELETING", "DELETE_FAILED", "DELETED"].includes(curPubState)) {
            throw new CoreError("failed-precondition", "تمت مراجعة هذا المقطع أو إلغاؤه مسبقاً.");
          }
          const reviewPatch: Record<string, unknown> = {
            status: validDecision,
            publicationState: validDecision === "approved" ? "PUBLISHED" : "PUBLISH_FAILED",
            reviewedBy: uid,
            reviewedAt: FieldValue.serverTimestamp(),
            updatedAt: FieldValue.serverTimestamp(),
            reviewNote: note,
          };
          if (validDecision === "approved") {
            reviewPatch.publishedAt = FieldValue.serverTimestamp();
          }
          transaction.update(reelRef, reviewPatch);
          transaction.create(db.collection("moderationLogs").doc(), {
            actorUid: uid, action: validDecision === "approved" ? "reel_approved" : "reel_rejected",
            targetId: reelId, createdAt: FieldValue.serverTimestamp(),
          });
        });
        return { reelId, status: validDecision };
      },
      submitTeacherApplication: async () => {
        const record = await getAuth(app).getUser(uid);
        if (record.customClaims?.teacherVerified === true) {
          throw new CoreError("already-exists", "هذا الحساب موثق كأستاذ بالفعل.");
        }
        const fullName = typeof body.fullName === "string" ? body.fullName.trim() : "";
        if (fullName.length < 3 || fullName.length > 80) {
          throw new CoreError("invalid-argument", "الاسم الكامل مطلوب (3-80 حرفاً).");
        }
        const proofUrl = typeof body.proofUrl === "string" ? body.proofUrl.trim() : "";
        let parsed: URL;
        try { parsed = new URL(proofUrl); }
        catch { throw new CoreError("invalid-argument", "رابط الإثبات غير صالح."); }
        if (parsed.protocol !== "https:" || !parsed.hostname || proofUrl.length > 500
          || parsed.username || parsed.password) {
          throw new CoreError("invalid-argument", "يجب أن يكون رابط الإثبات https صالحاً.");
        }
        const [subjectIds, levelIds] = await Promise.all([
          publishedNodeIds(app, body.subjectIds, "subject"),
          publishedNodeIds(app, body.levelIds, "level"),
        ]);
        const db = serverFirestore(app);
        const ref = db.collection("teacherApplications").doc(uid);
        await db.runTransaction(async tx => {
          const old = await tx.get(ref);
          if (old.exists && old.get("status") === "pending") {
            throw new CoreError("already-exists", "لديك طلب توثيق قيد المراجعة بالفعل.");
          }
          tx.set(ref, {
            uid, fullName, subjectIds, levelIds, proofUrl, status: "pending",
            submittedAt: FieldValue.serverTimestamp(), reviewedAt: null, reviewedBy: null,
          });
        });
        return { status: "pending" };
      },
      saveTeacherProfile: async () => {
        const account = await getAuth(app).getUser(uid);
        if (account.customClaims?.teacherVerified !== true) {
          throw new CoreError("permission-denied", "يجب توثيق حساب الأستاذ أولاً.");
        }
        const bio = typeof body.bio === "string" ? body.bio.trim() : "";
        if (bio.length < 30 || bio.length > 1200) {
          throw new CoreError("invalid-argument", "النبذة مطلوبة ويجب أن تتراوح بين 30 و1200 حرف.");
        }
        const photoPath = typeof body.photoPath === "string" ? body.photoPath.trim() : "";
        if (photoPath !== "") {
          throw new CoreError("failed-precondition", "رفع صورة الأستاذ غير متاح حالياً؛ أرسل photoPath فارغاً.");
        }
        if (body.contentAgreement !== true || body.childSafetyAgreement !== true) {
          throw new CoreError("failed-precondition", "يجب قبول اتفاقية المحتوى والحقوق وقواعد حماية القاصرين.");
        }
        const [subjectIds, levelIds] = await Promise.all([
          publishedNodeIds(app, body.subjectIds, "subject"),
          publishedNodeIds(app, body.levelIds, "level"),
        ]);
        const db = serverFirestore(app);
        const application = await db.collection("teacherApplications").doc(uid).get();
        if (!application.exists || application.get("status") !== "approved") {
          throw new CoreError("failed-precondition", "يجب اعتماد طلب توثيق الأستاذ قبل إنشاء الملف المهني.");
        }
        const displayName = typeof application.get("fullName") === "string"
          ? application.get("fullName") as string : "أستاذ IMI";
        const timestamp = FieldValue.serverTimestamp();
        await db.collection("teacherProfiles").doc(uid).set({
          uid, displayName, bio, photoPath: "", subjectIds, levelIds,
          verified: true, badge: "أستاذ موثّق",
          contentAgreement: true, childSafetyAgreement: true,
          agreementAcceptances: createTeacherAgreementAcceptances(uid, timestamp),
          profileComplete: true, published: true, updatedAt: timestamp,
        }, { merge: true });
        return { profileComplete: true, photoPath: "" };
      },
      reviewTeacherApplication: async () => {
        const actor = await getAuth(app).getUser(uid);
        if (actor.customClaims?.admin !== true) {
          throw new CoreError("permission-denied", "المشرف الموثق فقط يمكنه المراجعة.");
        }
        const targetUid = typeof body.uid === "string" ? body.uid : "";
        if (!/^[A-Za-z0-9_-]{2,128}$/.test(targetUid)) {
          throw new CoreError("invalid-argument", "معرّف الحساب غير صالح.");
        }
        if (typeof body.approved !== "boolean") {
          throw new CoreError("invalid-argument", "قرار المراجعة غير صالح.");
        }
        const approved = body.approved;
        const note = typeof body.note === "string" ? body.note.trim().slice(0, 500) : "";
        const db = serverFirestore(app);
        const ref = db.collection("teacherApplications").doc(targetUid);
        const status = approved ? "approved" : "rejected";
        await db.runTransaction(async tx => {
          const snap = await tx.get(ref);
          if (!snap.exists) throw new CoreError("not-found", "طلب الأستاذ غير موجود.");
          if (snap.get("status") === status) return;
          if (snap.get("status") !== "pending") {
            throw new CoreError("failed-precondition", "لم يعد الطلب قيد الانتظار.");
          }
          tx.update(ref, {
            status, reviewedBy: uid, reviewedAt: FieldValue.serverTimestamp(), reviewNote: note,
          });
          tx.create(db.collection("moderationAudit").doc(), {
            actorUid: uid, targetUid,
            action: approved ? "teacher_application_approved" : "teacher_application_rejected",
            note, createdAt: FieldValue.serverTimestamp(),
          });
        });
        // Keep the reviewed decision durable and synchronize Auth claims synchronously.
        // Repeating the same review safely retries claim synchronization after a transient failure.
        const operationId = `teacher-application-${targetUid}-${status}`;
        const outboxRef = db.collection("teacherClaimsOutbox").doc(operationId);
        await applyTeacherClaimsOutboxOperation({
          targetUid, desiredTeacher: approved,
        }, {
          getUser: async userId => {
            const user = await getAuth(app).getUser(userId);
            return { customClaims: user.customClaims ?? {} };
          },
          setCustomClaims: async (userId, claims) => getAuth(app).setCustomUserClaims(userId, claims),
          markApplied: async () => {
            await outboxRef.set({
              targetUid, desiredTeacher: approved, status: "applied",
              updatedAt: FieldValue.serverTimestamp(), appliedAt: FieldValue.serverTimestamp(),
            }, { merge: true });
          },
          markPending: async error => {
            await outboxRef.set({
              targetUid, desiredTeacher: approved, status: "pending",
              updatedAt: FieldValue.serverTimestamp(),
              lastError: error instanceof Error ? error.message.slice(0, 500) : "Unknown Auth claim synchronization error",
              attempts: FieldValue.increment(1),
            }, { merge: true });
          },
        });
        return { status, claimsSync: "applied" };
      },
      deleteMyAccount: async () => {
        throw new CoreError("failed-precondition", "Use the dedicated account deletion route.");
      },
      createCall: async () => {
        const calleeUid = typeof body.calleeUid === "string" ? body.calleeUid.trim() : "";
        const kind = body.kind === "video" ? "video" : "audio";
        if (!calleeUid || calleeUid === uid) {
          throw new CoreError("invalid-argument", "معرّف الطرف الآخر غير صالح.");
        }
        const [actorTeacher, targetTeacher] = await Promise.all([
          store.isVerifiedTeacher(uid),
          store.isVerifiedTeacher(calleeUid),
        ]);
        if (actorTeacher !== targetTeacher) {
          throw new CoreError("permission-denied", "التواصل الخاص بين الأستاذ والتلميذ غير متاح.");
        }

        const db = serverFirestore(app);
        const convId = directConversationId(uid, calleeUid);
        const callRef = db.collection("calls").doc();

        await db.runTransaction(async tx => {
          const [callerFriend, calleeFriend, callerBlock, calleeBlock] = await Promise.all([
            tx.get(db.doc(`users/${uid}/friends/${calleeUid}`)),
            tx.get(db.doc(`users/${calleeUid}/friends/${uid}`)),
            tx.get(db.doc(`users/${uid}/blockedUsers/${calleeUid}`)),
            tx.get(db.doc(`users/${calleeUid}/blockedUsers/${uid}`)),
          ]);

          if (callerBlock.exists || calleeBlock.exists) {
            throw new CoreError("permission-denied", "لا يمكن بدء مكالمة بسبب إعدادات الحظر.");
          }
          if (!callerFriend.exists || callerFriend.get("status") !== "accepted"
            || !calleeFriend.exists || calleeFriend.get("status") !== "accepted") {
            throw new CoreError("failed-precondition", "المكالمات متاحة بين الأصدقاء المؤكدين فقط.");
          }

          const now = Timestamp.now();
          tx.create(callRef, {
            callerUid: uid,
            calleeUid,
            conversationId: convId,
            kind,
            status: "ringing",
            offerRevision: 0,
            answerRevision: -1,
            iceRestartCount: 0,
            createdAt: now,
            updatedAt: now,
            expiresAt: Timestamp.fromMillis(now.toMillis() + 45_000),
          });
        });

        const callerProfileSnap = await db.doc(`publicProfiles/${uid}`).get();
        const callerName = (callerProfileSnap.data()?.displayName as string) || "صديق في IMI";
        await sendPushToUser(app, calleeUid, {
          kind: "call",
          title: "مكالمة واردة في IMI",
          body: kind === "video" ? `${callerName} يتصل بك عبر الفيديو.` : `${callerName} يتصل بك صوتياً.`,
          data: {
            type: "call",
            targetUid: calleeUid,
            callId: callRef.id,
            conversationId: convId,
            callerUid: uid,
            senderUid: uid,
            senderName: callerName,
            kind,
            callType: kind,
          },
        });

        return {
          callId: callRef.id,
          status: "ringing",
          expiresAtMillis: Date.now() + 45_000,
        };
      },
      respondToCall: async () => {
        const callId = typeof body.callId === "string" ? body.callId.trim() : "";
        const decision = body.decision;
        if (!callId || !["accepted", "declined", "ended"].includes(String(decision))) {
          throw new CoreError("invalid-argument", "طلب الاستجابة للمكالمة غير صالح.");
        }
        const validDecision = decision as "accepted" | "declined" | "ended";
        const db = serverFirestore(app);
        const ref = db.collection("calls").doc(callId);
        let finalStatus = validDecision;
        const stopRingingFor = await db.runTransaction(async tx => {
          const snap = await tx.get(ref);
          if (!snap.exists) throw new CoreError("not-found", "المكالمة غير موجودة.");
          const callerUid = snap.get("callerUid") as string;
          const calleeUid = snap.get("calleeUid") as string;
          const currentStatus = String(snap.get("status") ?? "");
          if (uid !== callerUid && uid !== calleeUid) {
            throw new CoreError("permission-denied", "لست طرفاً في هذه المكالمة.");
          }
          if (validDecision === "accepted") {
            if (uid !== calleeUid) {
              throw new CoreError("permission-denied", "الطرف المستقبل فقط يمكنه قبول المكالمة.");
            }
            if (currentStatus === "accepted") {
              finalStatus = "accepted";
              return;
            }
            if (currentStatus !== "ringing") {
              throw new CoreError("failed-precondition", "لم تعد المكالمة في حالة رنين.");
            }
            tx.update(ref, {
              status: "accepted",
              acceptedAt: FieldValue.serverTimestamp(),
              updatedAt: FieldValue.serverTimestamp(),
            });
          } else if (validDecision === "declined") {
            if (uid !== calleeUid) {
              throw new CoreError("permission-denied", "الطرف المستقبل فقط يمكنه رفض المكالمة.");
            }
            if (currentStatus === "declined" || currentStatus === "ended") {
              finalStatus = currentStatus === "declined" ? "declined" : "ended";
              return;
            }
            if (currentStatus !== "ringing") {
              throw new CoreError("failed-precondition", "لا يمكن رفض المكالمة في حالتها الحالية.");
            }
            tx.update(ref, {
              status: "declined",
              endedBy: uid,
              endedAt: FieldValue.serverTimestamp(),
              updatedAt: FieldValue.serverTimestamp(),
            });
          } else {
            if (currentStatus === "ended" || currentStatus === "declined") {
              finalStatus = currentStatus === "declined" ? "declined" : "ended";
              return;
            }
            tx.update(ref, {
              status: "ended",
              endedBy: uid,
              endedAt: FieldValue.serverTimestamp(),
              updatedAt: FieldValue.serverTimestamp(),
            });
          }
          // Return the recipient from the committed attempt, never send inside a retryable transaction.
          return currentStatus === "ringing" ? calleeUid : undefined;
        });
        if (stopRingingFor) {
          await sendPushToUser(app, stopRingingFor, {
            kind: "call",
            title: "", body: "",
            data: { type: "call_ended", callId, targetUid: stopRingingFor, status: finalStatus },
          });
        }
        return { callId, status: finalStatus };
      },
      prepareConversationVoice: () => handlePrepareConversationVoice(app, uid, body),
      submitConversationVoice: () => handleSubmitConversationVoice(app, uid, body, sendPushToUser),
      createAcademyLiveSession: () => handleCreateLiveSession(app, uid, body),
      updateAcademyLiveSessionStatus: () => handleUpdateLiveSessionStatus(app, uid, body),
      publishAcademyVideo: () => handlePublishRecordedVideo(app, uid, body),
      decideAcademyVideo: () => handleDecidePostLiveVideo(app, uid, body),
      toggleAcademyReaction: () => handleToggleReaction(app, uid, body),
      retryMediaCleanup: () => handleProcessMediaCleanupOutbox(app, uid),
      upsertAcademyTeacherPage: () => handleUpsertTeacherPage(app, uid, body),
      academyLiveLifecycle: () => handleAcademyLiveLifecycle(app, uid, body),
      deleteAcademyOwnReplay: () => handleDeleteOwnReplay(app, uid, body),
      prepareAcademyReplayUpload: () => handlePrepareAcademyReplayUpload(app, uid, body),
      confirmAcademyReplayUpload: () => handleConfirmAcademyReplayUpload(app, uid, body),
    };
    const result = await handlers[operation]();
    return NextResponse.json({ ok: true, data: result }, { status: 200 });
  } catch (error) {
    if (error instanceof Error && error.message === "ORIGIN_REJECTED") {
      return NextResponse.json({ error: "Origin not allowed." }, { status: 403 });
    }
    if (error instanceof Error && error.message === "RATE_LIMIT") {
      return NextResponse.json({ error: "تم تجاوز حد الطلبات؛ حاول لاحقاً." }, { status: 429 });
    }
    if (error && typeof error === "object" && "code" in error && (error as { code?: string }).code === "unauthenticated") {
      const mapped = publicErrorMessage(error);
      return NextResponse.json({ error: mapped.message }, { status: mapped.status });
    }
    const mapped = publicErrorMessage(error);
    if (mapped.status !== 500) return NextResponse.json({ error: mapped.message }, { status: mapped.status });
    // No exception text, tokens, service-account data or Firebase response bodies are returned or logged.
    return NextResponse.json({ error: "الخدمة غير متاحة حالياً أو حدث خطأ داخلي." }, { status: 503 });
  }
}
