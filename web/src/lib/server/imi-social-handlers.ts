import type { App } from "firebase-admin/app";
import { FieldValue, type Firestore } from "firebase-admin/firestore";
import { getAuth } from "firebase-admin/auth";
import { createHmac } from "node:crypto";
import { CoreError } from "../../../../functions/src/shared/serverCore";
import { serverFirestore } from "./firebase-project";
import {
  buildPreparedVoiceUploadConfig,
  validateVoiceUrlForSubmission,
} from "./reels-upload-core.mjs";

export interface PushSender {
  (
    app: App,
    targetUid: string,
    payload: {
      kind?: "message" | "call" | "academy";
      title: string;
      body: string;
      data: Record<string, string>;
    }
  ): Promise<{ sent: number; failed: number }>;
}

function buildSearchTokens(displayName: string, username: string): string[] {
  const tokens = new Set<string>();
  const addPrefixes = (raw: string) => {
    const clean = raw.trim().toLowerCase();
    if (clean.length < 2) return;
    tokens.add(clean);
    const maxLen = Math.min(clean.length, 12);
    for (let i = 2; i <= maxLen; i += 1) {
      tokens.add(clean.slice(0, i));
    }
  };
  addPrefixes(displayName);
  for (const part of displayName.toLowerCase().split(/\s+/)) {
    addPrefixes(part);
  }
  if (username) {
    addPrefixes(username);
    addPrefixes(`@${username}`);
  }
  return [...tokens].slice(0, 40);
}

function normalizeHandle(raw: unknown): string {
  if (raw === undefined || raw === null) return "";
  if (typeof raw !== "string") throw new CoreError("invalid-argument", "اسم المستخدم غير صالح.");
  const stripped = raw.trim().replace(/^@+/, "").toLowerCase();
  if (!stripped) return "";
  if (!/^[a-z0-9_]{3,24}$/.test(stripped)) {
    throw new CoreError("invalid-argument", "اسم المستخدم يجب أن يكون 3-24 حرفاً إنجليزياً أو رقماً أو _.");
  }
  return stripped;
}

async function isBlockedBetween(db: Firestore, uidA: string, uidB: string): Promise<boolean> {
  const [a, b] = await Promise.all([
    db.doc(`users/${uidA}/blockedUsers/${uidB}`).get(),
    db.doc(`users/${uidB}/blockedUsers/${uidA}`).get(),
  ]);
  return a.exists || b.exists;
}

export async function handleNotifyConversationMessage(
  app: App,
  uid: string,
  body: Record<string, unknown>,
  sendPushToUser: PushSender
) {
  const conversationId = typeof body.conversationId === "string" ? body.conversationId.trim() : "";
  const messageId = typeof body.messageId === "string" ? body.messageId.trim() : "";
  if (!/^[A-Za-z0-9_-]{2,128}$/.test(conversationId) || !/^[A-Za-z0-9_-]{2,128}$/.test(messageId)) {
    throw new CoreError("invalid-argument", "معرّف المحادثة أو الرسالة غير صالح.");
  }
  const db = serverFirestore(app);
  const [convSnap, msgSnap, senderProfileSnap] = await Promise.all([
    db.doc(`conversations/${conversationId}`).get(),
    db.doc(`conversations/${conversationId}/messages/${messageId}`).get(),
    db.doc(`publicProfiles/${uid}`).get(),
  ]);
  if (!convSnap.exists || convSnap.get("status") === "blocked") {
    throw new CoreError("not-found", "المحادثة غير متاحة.");
  }
  const participants = convSnap.get("participants");
  if (!Array.isArray(participants) || !participants.includes(uid)) {
    throw new CoreError("permission-denied", "لست عضواً في هذه المحادثة.");
  }
  if (!msgSnap.exists || msgSnap.get("senderUid") !== uid) {
    throw new CoreError("not-found", "الرسالة غير موجودة أو لا تخص المرسل.");
  }
  const msgType = String(msgSnap.get("type") ?? "text");
  const rawText = typeof msgSnap.get("text") === "string" ? (msgSnap.get("text") as string) : "";
  const preview = msgType === "text"
    ? rawText.slice(0, 140)
    : msgType === "image" ? "📷 صورة" : msgType === "audio" ? "🎤 رسالة صوتية" : "🎬 فيديو";
  const senderName = typeof senderProfileSnap.get("displayName") === "string" && senderProfileSnap.get("displayName")
    ? (senderProfileSnap.get("displayName") as string)
    : "IMI";
  const groupTitle = convSnap.get("type") === "group" && typeof convSnap.get("name") === "string"
    ? `${convSnap.get("name")}: ${senderName}`
    : senderName;

  const recipients = participants
    .filter((p): p is string => typeof p === "string" && p !== uid)
    .slice(0, 50);

  let notifiedRecipients = 0;
  await Promise.all(recipients.map(async targetUid => {
    if (await isBlockedBetween(db, uid, targetUid)) return;
    const res = await sendPushToUser(app, targetUid, {
      kind: "message",
      title: groupTitle,
      body: preview,
      data: {
        type: "message",
        chatId: conversationId,
        conversationId,
        messageId,
        senderUid: uid,
        senderName: groupTitle,
        text: preview,
      },
    });
    if (res.sent > 0) notifiedRecipients += 1;
  }));

  return { notifiedRecipients };
}

export function handleGetTurnCredentials(uid: string) {
  const stunUrls = ["stun:stun.l.google.com:19302", "stun:stun1.l.google.com:19302"];
  const iceServers: Array<{ urls: string[]; username?: string; credential?: string }> = [
    { urls: stunUrls },
  ];
  const rawTurnUrls = (process.env.TURN_URLS ?? "")
    .split(",")
    .map(v => v.trim())
    .filter(v => v.startsWith("turn:") || v.startsWith("turns:"));

  const ttlSeconds = Math.max(60, Math.min(86_400, Number(process.env.TURN_TTL_SECONDS ?? 3600) || 3600));
  const staticSecret = (process.env.TURN_STATIC_SECRET ?? "").trim();
  const staticUser = (process.env.TURN_USERNAME ?? "").trim();
  const staticCred = (process.env.TURN_CREDENTIAL ?? "").trim();

  let turnAvailable = false;
  if (rawTurnUrls.length > 0 && staticSecret) {
    const expiry = Math.floor(Date.now() / 1000) + ttlSeconds;
    const username = `${expiry}:${uid}`;
    const credential = createHmac("sha1", staticSecret).update(username).digest("base64");
    iceServers.push({ urls: rawTurnUrls, username, credential });
    turnAvailable = true;
  } else if (rawTurnUrls.length > 0 && staticUser && staticCred) {
    iceServers.push({ urls: rawTurnUrls, username: staticUser, credential: staticCred });
    turnAvailable = true;
  }

  return {
    iceServers,
    turnAvailable,
    ttlSeconds: turnAvailable ? ttlSeconds : 0,
  };
}

export async function handleSyncUserProfile(app: App, uid: string, body: Record<string, unknown>) {
  const displayName = typeof body.displayName === "string" ? body.displayName.trim() : "";
  if (displayName.length < 2 || displayName.length > 60) {
    throw new CoreError("invalid-argument", "الاسم الظاهر يجب أن يكون بين حرفين و60 حرفاً.");
  }
  const username = normalizeHandle(body.username);
  const city = typeof body.city === "string" ? body.city.trim().slice(0, 80) : "";
  const bio = typeof body.bio === "string" ? body.bio.trim().slice(0, 300) : "";
  const languages = Array.isArray(body.languages)
    ? body.languages.filter((v): v is string => typeof v === "string" && v.trim().length > 0).slice(0, 10)
    : undefined;
  const showOnlineStatus = body.showOnlineStatus !== false;
  const showLastSeen = body.showLastSeen !== false;
  const showReadReceipts = body.showReadReceipts !== false;
  const phoneDiscoverable = body.phoneDiscoverable !== false;
  const pushMessagesEnabled = body.pushMessagesEnabled !== false;
  const pushCallsEnabled = body.pushCallsEnabled !== false;

  const rawPhoneHash = typeof body.phoneHash === "string" ? body.phoneHash.trim().toLowerCase() : "";
  if (rawPhoneHash && !/^[a-f0-9]{64}$/.test(rawPhoneHash)) {
    throw new CoreError("invalid-argument", "بصمة رقم الهاتف غير صالحة.");
  }
  const hmacSecret = (process.env.CONTACTS_HMAC_SECRET ?? "").trim();
  const phoneHmac = phoneDiscoverable && rawPhoneHash && hmacSecret
    ? createHmac("sha256", hmacSecret).update(rawPhoneHash).digest("hex")
    : null;

  const db = serverFirestore(app);
  const userRef = db.doc(`users/${uid}`);
  const publicRef = db.doc(`publicProfiles/${uid}`);
  const contactRef = db.doc(`contactDirectory/${uid}`);
  const searchTokens = buildSearchTokens(displayName, username);

  await db.runTransaction(async tx => {
    const [publicSnap] = await Promise.all([tx.get(publicRef)]);
    const previousUsername = publicSnap.exists && typeof publicSnap.get("usernameLower") === "string"
      ? (publicSnap.get("usernameLower") as string)
      : "";

    if (username && username !== previousUsername) {
      const targetHandleSnap = await tx.get(db.doc(`usernames/${username}`));
      if (targetHandleSnap.exists && targetHandleSnap.get("uid") !== uid) {
        throw new CoreError("already-exists", "اسم المستخدم هذا مستخدم بالفعل.");
      }
      tx.set(db.doc(`usernames/${username}`), {
        uid,
        username,
        updatedAt: FieldValue.serverTimestamp(),
      });
    } else if (username && username === previousUsername) {
      tx.set(db.doc(`usernames/${username}`), {
        uid,
        username,
        updatedAt: FieldValue.serverTimestamp(),
      }, { merge: true });
    }

    if (previousUsername && previousUsername !== username) {
      const prevHandleSnap = await tx.get(db.doc(`usernames/${previousUsername}`));
      if (prevHandleSnap.exists && prevHandleSnap.get("uid") === uid) {
        tx.delete(db.doc(`usernames/${previousUsername}`));
      }
    }

    const now = FieldValue.serverTimestamp();
    tx.set(userRef, {
      displayName,
      username,
      city,
      bio,
      ...(languages ? { languages } : {}),
      showOnlineStatus,
      showLastSeen,
      showReadReceipts,
      phoneDiscoverable,
      pushMessagesEnabled,
      pushCallsEnabled,
      updatedAt: now,
    }, { merge: true });

    const existingFollowers = publicSnap.exists && typeof publicSnap.get("followersCount") === "number"
      ? (publicSnap.get("followersCount") as number)
      : 0;
    tx.set(publicRef, {
      uid,
      displayName,
      username,
      usernameLower: username,
      city,
      searchTokens,
      followersCount: Math.max(0, existingFollowers),
      phoneHmac: FieldValue.delete(),
      updatedAt: now,
    }, { merge: true });

    if (phoneHmac) {
      tx.set(contactRef, {
        uid,
        phoneHmac,
        updatedAt: now,
      }, { merge: true });
    } else {
      tx.delete(contactRef);
    }
  });

  return {
    uid,
    displayName,
    username,
    phoneDiscoverable,
    contactsHmacConfigured: Boolean(hmacSecret),
  };
}

export async function handleMatchContacts(app: App, uid: string, body: Record<string, unknown>) {
  const rawHashes = body.phoneHashes;
  if (!Array.isArray(rawHashes) || rawHashes.length === 0 || rawHashes.length > 200) {
    throw new CoreError("invalid-argument", "أرسل من 1 إلى 200 بصمة رقم صالحة.");
  }
  const normalizedHashes = [...new Set(
    rawHashes
      .filter((h): h is string => typeof h === "string")
      .map(h => h.trim().toLowerCase())
      .filter(h => /^[a-f0-9]{64}$/.test(h))
  )];
  if (normalizedHashes.length === 0) {
    throw new CoreError("invalid-argument", "لا توجد بصمات هواتف صالحة.");
  }

  const secret = (process.env.CONTACTS_HMAC_SECRET ?? "").trim();
  if (!secret) {
    return { matches: [], configured: false };
  }

  const hmacToHash = new Map<string, string>();
  const hmacs: string[] = [];
  for (const hash of normalizedHashes) {
    const hmac = createHmac("sha256", secret).update(hash).digest("hex");
    hmacToHash.set(hmac, hash);
    hmacs.push(hmac);
  }

  const db = serverFirestore(app);
  const blockedSnapshot = await db.collection(`users/${uid}/blockedUsers`).get();
  const blockedIds = new Set(blockedSnapshot.docs.map(d => d.id));

  const matchedHashByUid = new Map<string, string>();

  for (let offset = 0; offset < hmacs.length; offset += 10) {
    const chunk = hmacs.slice(offset, offset + 10);
    const snap = await db.collection("contactDirectory").where("phoneHmac", "in", chunk).get();
    for (const doc of snap.docs) {
      if (doc.id === uid || blockedIds.has(doc.id)) continue;
      const phoneHmac = doc.get("phoneHmac");
      const matchedHash = typeof phoneHmac === "string" ? (hmacToHash.get(phoneHmac) ?? "") : "";
      if (!matchedHash) continue;
      matchedHashByUid.set(doc.id, matchedHash);
    }
  }

  // Filter out any user who blocked the caller and hydrate minimal public profile fields
  const matches: Array<{ uid: string; displayName: string; username: string; city: string; phoneHash: string }> = [];
  await Promise.all([...matchedHashByUid.entries()].map(async ([candidateUid, phoneHash]) => {
    const [reverseBlock, profileSnap] = await Promise.all([
      db.doc(`users/${candidateUid}/blockedUsers/${uid}`).get(),
      db.doc(`publicProfiles/${candidateUid}`).get(),
    ]);
    if (reverseBlock.exists) return;
    matches.push({
      uid: candidateUid,
      displayName: profileSnap.exists && typeof profileSnap.get("displayName") === "string"
        ? (profileSnap.get("displayName") as string)
        : "مستخدم IMI",
      username: profileSnap.exists && typeof profileSnap.get("username") === "string"
        ? (profileSnap.get("username") as string)
        : "",
      city: profileSnap.exists && typeof profileSnap.get("city") === "string"
        ? (profileSnap.get("city") as string)
        : "",
      phoneHash,
    });
  }));

  return { matches, configured: true };
}

function requireReelId(body: Record<string, unknown>): string {
  const reelId = typeof body.reelId === "string" ? body.reelId.trim() : "";
  if (!/^[A-Za-z0-9_-]{3,128}$/.test(reelId)) {
    throw new CoreError("invalid-argument", "معرّف المقطع غير صالح.");
  }
  return reelId;
}

export async function handleToggleReelLike(app: App, uid: string, body: Record<string, unknown>) {
  const reelId = requireReelId(body);
  const db = serverFirestore(app);
  const reelRef = db.doc(`reels/${reelId}`);
  const likeRef = db.doc(`reels/${reelId}/likes/${uid}`);

  return db.runTransaction(async tx => {
    const [reelSnap, likeSnap] = await Promise.all([tx.get(reelRef), tx.get(likeRef)]);
    if (!reelSnap.exists) throw new CoreError("not-found", "المقطع غير موجود.");
    const status = reelSnap.get("status");
    const ownerUid = reelSnap.get("ownerUid");
    if (status !== "approved" && ownerUid !== uid) {
      throw new CoreError("permission-denied", "هذا المقطع غير متاح للتفاعل.");
    }
    const currentLikes = Math.max(0, Number(reelSnap.get("likesCount") ?? 0) || 0);
    if (likeSnap.exists) {
      tx.delete(likeRef);
      const nextLikes = Math.max(0, currentLikes - 1);
      tx.update(reelRef, { likesCount: nextLikes, updatedAt: FieldValue.serverTimestamp() });
      return { reelId, liked: false, likesCount: nextLikes };
    } else {
      tx.set(likeRef, { uid, createdAt: FieldValue.serverTimestamp() });
      const nextLikes = currentLikes + 1;
      tx.update(reelRef, { likesCount: nextLikes, updatedAt: FieldValue.serverTimestamp() });
      return { reelId, liked: true, likesCount: nextLikes };
    }
  });
}

export async function handleAddReelComment(app: App, uid: string, body: Record<string, unknown>) {
  const reelId = requireReelId(body);
  const text = typeof body.text === "string" ? body.text.trim() : "";
  if (text.length < 1 || text.length > 400) {
    throw new CoreError("invalid-argument", "التعليق يجب أن يكون بين حرف واحد و400 حرف.");
  }
  const db = serverFirestore(app);
  const reelRef = db.doc(`reels/${reelId}`);
  const profileSnap = await db.doc(`publicProfiles/${uid}`).get();
  const username = typeof profileSnap.get("username") === "string" ? (profileSnap.get("username") as string) : "";
  const displayName = typeof profileSnap.get("displayName") === "string" ? (profileSnap.get("displayName") as string) : "مستخدم IMI";
  const authorHandle = username ? `@${username}` : displayName;
  const commentRef = db.collection(`reels/${reelId}/comments`).doc();

  return db.runTransaction(async tx => {
    const reelSnap = await tx.get(reelRef);
    if (!reelSnap.exists) throw new CoreError("not-found", "المقطع غير موجود.");
    const status = reelSnap.get("status");
    const ownerUid = reelSnap.get("ownerUid");
    if (status !== "approved" && ownerUid !== uid) {
      throw new CoreError("permission-denied", "لا يمكن التعليق على هذا المقطع.");
    }
    const currentComments = Math.max(0, Number(reelSnap.get("commentsCount") ?? 0) || 0);
    const nextComments = currentComments + 1;
    tx.create(commentRef, {
      id: commentRef.id,
      authorUid: uid,
      authorHandle,
      text,
      createdAt: FieldValue.serverTimestamp(),
    });
    tx.update(reelRef, { commentsCount: nextComments, updatedAt: FieldValue.serverTimestamp() });
    return { reelId, commentId: commentRef.id, authorHandle, commentsCount: nextComments };
  });
}

export async function handleRecordReelView(app: App, uid: string, body: Record<string, unknown>) {
  const reelId = requireReelId(body);
  const db = serverFirestore(app);
  const reelRef = db.doc(`reels/${reelId}`);
  const viewRef = db.doc(`reels/${reelId}/views/${uid}`);

  return db.runTransaction(async tx => {
    const [reelSnap, viewSnap] = await Promise.all([tx.get(reelRef), tx.get(viewRef)]);
    if (!reelSnap.exists) throw new CoreError("not-found", "المقطع غير موجود.");
    const status = reelSnap.get("status");
    const ownerUid = reelSnap.get("ownerUid");
    if (status !== "approved" && ownerUid !== uid) {
      throw new CoreError("permission-denied", "هذا المقطع غير متاح.");
    }
    const currentViews = Math.max(0, Number(reelSnap.get("viewsCount") ?? 0) || 0);
    if (viewSnap.exists) {
      return { reelId, counted: false, viewsCount: currentViews };
    }
    tx.create(viewRef, { uid, createdAt: FieldValue.serverTimestamp() });
    const nextViews = currentViews + 1;
    tx.update(reelRef, { viewsCount: nextViews, updatedAt: FieldValue.serverTimestamp() });
    return { reelId, counted: true, viewsCount: nextViews };
  });
}

export async function handleReportReel(app: App, uid: string, body: Record<string, unknown>) {
  const reelId = requireReelId(body);
  const reason = typeof body.reason === "string" ? body.reason.trim() : "";
  if (reason.length < 3 || reason.length > 400) {
    throw new CoreError("invalid-argument", "سبب البلاغ يجب أن يكون بين 3 و400 حرف.");
  }
  const db = serverFirestore(app);
  const reelRef = db.doc(`reels/${reelId}`);
  const rateRef = db.doc(`reportRateLimits/${uid}`);
  const reportRef = db.collection("contentReports").doc();
  const now = Date.now();

  await db.runTransaction(async tx => {
    const [reelSnap, rateSnap] = await Promise.all([tx.get(reelRef), tx.get(rateRef)]);
    if (!reelSnap.exists) throw new CoreError("not-found", "المقطع غير موجود.");
    const lastReportMs = rateSnap.exists && typeof rateSnap.get("lastReportedAtMs") === "number"
      ? (rateSnap.get("lastReportedAtMs") as number)
      : 0;
    if (now - lastReportMs < 30_000) {
      throw new CoreError("resource-exhausted", "انتظر قليلاً قبل إرسال بلاغ آخر.");
    }
    tx.set(rateRef, { uid, lastReportedAtMs: now });
    tx.create(reportRef, {
      targetType: "reel",
      targetId: reelId,
      reporterUid: uid,
      reason,
      status: "open",
      createdAt: FieldValue.serverTimestamp(),
    });
  });

  return { reportId: reportRef.id, status: "open" };
}

export async function handleDeleteReel(app: App, uid: string, body: Record<string, unknown>) {
  const reelId = requireReelId(body);
  const db = serverFirestore(app);
  const reelRef = db.doc(`reels/${reelId}`);
  const [reelSnap, actor] = await Promise.all([reelRef.get(), getAuth(app).getUser(uid)]);
  if (!reelSnap.exists) throw new CoreError("not-found", "المقطع غير موجود.");
  const isOwner = reelSnap.get("ownerUid") === uid;
  const isAdmin = actor.customClaims?.admin === true;
  if (!isOwner && !isAdmin) {
    throw new CoreError("permission-denied", "يمكن لصاحب المقطع فقط حذفه.");
  }
  await db.recursiveDelete(reelRef);
  return { reelId, deleted: true };
}

export async function handleToggleFollowCreator(app: App, uid: string, body: Record<string, unknown>) {
  const targetUid = typeof body.targetUid === "string" ? body.targetUid.trim() : "";
  if (!/^[A-Za-z0-9_-]{2,128}$/.test(targetUid) || targetUid === uid) {
    throw new CoreError("invalid-argument", "معرّف المبدع غير صالح.");
  }
  const db = serverFirestore(app);
  if (await isBlockedBetween(db, uid, targetUid)) {
    throw new CoreError("permission-denied", "لا يمكن المتابعة بسبب إعدادات الحظر.");
  }
  const targetProfileRef = db.doc(`publicProfiles/${targetUid}`);
  const followRef = db.doc(`users/${uid}/following/${targetUid}`);

  return db.runTransaction(async tx => {
    const [targetSnap, followSnap] = await Promise.all([tx.get(targetProfileRef), tx.get(followRef)]);
    if (!targetSnap.exists) throw new CoreError("not-found", "حساب المبدع غير موجود.");
    const currentFollowers = Math.max(0, Number(targetSnap.get("followersCount") ?? 0) || 0);
    if (followSnap.exists) {
      tx.delete(followRef);
      const nextFollowers = Math.max(0, currentFollowers - 1);
      tx.update(targetProfileRef, { followersCount: nextFollowers, updatedAt: FieldValue.serverTimestamp() });
      return { targetUid, following: false, followersCount: nextFollowers };
    } else {
      tx.set(followRef, { targetUid, createdAt: FieldValue.serverTimestamp() });
      const nextFollowers = currentFollowers + 1;
      tx.update(targetProfileRef, { followersCount: nextFollowers, updatedAt: FieldValue.serverTimestamp() });
      return { targetUid, following: true, followersCount: nextFollowers };
    }
  });
}

const VOICE_ID_RE = /^[A-Za-z0-9_-]{2,128}$/;

export async function handlePrepareConversationVoice(
  app: App,
  uid: string,
  body: Record<string, unknown>
) {
  const conversationId = typeof body.conversationId === "string" ? body.conversationId.trim() : "";
  const voiceId = typeof body.voiceId === "string" ? body.voiceId.trim() : "";
  const contentType = typeof body.contentType === "string" ? body.contentType.trim() : "audio/mp4";
  if (!VOICE_ID_RE.test(conversationId) || !VOICE_ID_RE.test(voiceId)) {
    throw new CoreError("invalid-argument", "معرّف المحادثة أو الرسالة الصوتية غير صالح.");
  }
  if (!["audio/mp4", "audio/m4a", "audio/aac", "audio/webm", "audio/ogg"].includes(contentType)) {
    throw new CoreError("invalid-argument", "صيغة الصوت غير مدعومة.");
  }
  const db = serverFirestore(app);
  const convSnap = await db.doc(`conversations/${conversationId}`).get();
  if (!convSnap.exists || convSnap.get("status") === "blocked") {
    throw new CoreError("not-found", "المحادثة غير متاحة.");
  }
  const participants = convSnap.get("participants");
  if (!Array.isArray(participants) || !participants.includes(uid)) {
    throw new CoreError("permission-denied", "لست عضواً في هذه المحادثة.");
  }

  const prepared = buildPreparedVoiceUploadConfig({ uid, conversationId, voiceId });
  if (!prepared) {
    throw new CoreError(
      "failed-precondition",
      "رفع الرسائل الصوتية عبر Cloudinary غير مفعّل حالياً على الخادم."
    );
  }
  return {
    conversationId,
    voiceId,
    uploadProvider: prepared.provider,
    uploadUrl: prepared.uploadUrl,
    uploadParams: prepared.uploadParams,
  };
}

export async function handleSubmitConversationVoice(
  app: App,
  uid: string,
  body: Record<string, unknown>,
  sendPushToUser: PushSender
) {
  const conversationId = typeof body.conversationId === "string" ? body.conversationId.trim() : "";
  const voiceId = typeof body.voiceId === "string" ? body.voiceId.trim() : "";
  const clientMessageId = typeof body.clientMessageId === "string" && VOICE_ID_RE.test(body.clientMessageId.trim())
    ? body.clientMessageId.trim()
    : voiceId;
  const contentType = typeof body.contentType === "string" ? body.contentType.trim() : "audio/mp4";
  const durationSeconds = typeof body.durationSeconds === "number" && Number.isFinite(body.durationSeconds)
    ? Math.max(1, Math.min(600, Math.trunc(body.durationSeconds)))
    : 1;

  if (!VOICE_ID_RE.test(conversationId) || !VOICE_ID_RE.test(voiceId)) {
    throw new CoreError("invalid-argument", "معرّف المحادثة أو الرسالة الصوتية غير صالح.");
  }
  const rawUrl = typeof body.voiceUrl === "string" ? body.voiceUrl.trim() : "";
  const validation = validateVoiceUrlForSubmission({
    voiceUrl: rawUrl,
    uid,
    conversationId,
    voiceId,
  });
  if (!validation.ok) {
    throw new CoreError(validation.code, validation.message);
  }

  const db = serverFirestore(app);
  const convRef = db.doc(`conversations/${conversationId}`);
  const msgRef = convRef.collection("messages").doc(clientMessageId);

  const { participants, messageId, audioUrl } = await db.runTransaction(async tx => {
    const convSnap = await tx.get(convRef);
    if (!convSnap.exists || convSnap.get("status") === "blocked") {
      throw new CoreError("not-found", "المحادثة غير متاحة.");
    }
    const participantsList = Array.isArray(convSnap.get("participants"))
      ? (convSnap.get("participants") as string[])
      : [];
    if (!participantsList.includes(uid)) {
      throw new CoreError("permission-denied", "لست عضواً في هذه المحادثة.");
    }

    if (convSnap.get("type") === "direct" && participantsList.length === 2) {
      const otherUid = participantsList.find(p => p !== uid);
      if (otherUid) {
        const [myBlock, theirBlock] = await Promise.all([
          tx.get(db.doc(`users/${uid}/blockedUsers/${otherUid}`)),
          tx.get(db.doc(`users/${otherUid}/blockedUsers/${uid}`)),
        ]);
        if (myBlock.exists || theirBlock.exists) {
          throw new CoreError("permission-denied", "لا يمكن إرسال الرسالة بسبب إعدادات الحظر.");
        }
      }
    }

    const messagePayload = {
      id: clientMessageId,
      conversationId,
      senderUid: uid,
      senderId: uid,
      type: "audio",
      text: "🎤 رسالة صوتية",
      mediaPath: validation.voiceUrl,
      mediaUrl: validation.voiceUrl,
      audioUrl: validation.voiceUrl,
      mediaDurationSeconds: durationSeconds,
      contentType,
      status: "sent",
      createdAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
    };

    tx.set(msgRef, messagePayload);
    tx.update(convRef, {
      lastMessage: "🎤 رسالة صوتية",
      lastMessageType: "audio",
      lastMessageSenderId: uid,
      lastMessageAt: FieldValue.serverTimestamp(),
      lastMessageId: clientMessageId,
      updatedAt: FieldValue.serverTimestamp(),
    });

    return {
      participants: participantsList,
      messageId: clientMessageId,
      audioUrl: validation.voiceUrl,
    };
  });

  const otherRecipients = participants.filter(p => p !== uid).slice(0, 50);
  await Promise.all(
    otherRecipients.map(async recipientUid => {
      if (await isBlockedBetween(db, uid, recipientUid)) return;
      await sendPushToUser(app, recipientUid, {
        kind: "message",
        title: "رسالة صوتية جديدة",
        body: "أرسل لك تسجيلاً صوتياً",
        data: {
          type: "message",
          chatId: conversationId,
          conversationId,
          messageId,
          senderUid: uid,
          text: "🎤 رسالة صوتية",
        },
      });
    })
  );

  return {
    messageId,
    conversationId,
    audioUrl,
    durationSeconds,
    createdAtMillis: Date.now(),
    status: "sent",
  };
}
