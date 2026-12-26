import type { App } from "firebase-admin/app";
import { FieldValue, type Firestore } from "firebase-admin/firestore";
import { getAuth } from "firebase-admin/auth";
import { createHmac } from "node:crypto";
import { CoreError } from "../../../../functions/src/shared/serverCore";
import { serverFirestore } from "./firebase-project";
import {
  buildCloudinaryDestroyRequest,
  buildPreparedVoiceUploadConfig,
  computeCleanupRetryDelayMs,
  isSafeToDeleteOrphanAsset,
  mapLegacyStatusToPublicationState,
  parseCloudinaryDestroyOutcome,
  validateReelDeleteTarget,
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
  const trimmedText = rawText.trim();
  if (trimmedText.startsWith("imi:e2ee:key:v1:") || trimmedText.startsWith("imi:e2ee:grpkey:v1:")) {
    return { notifiedRecipients: 0, skippedKeyAnnouncement: true };
  }
  const isEncryptedPayload =
    trimmedText.startsWith("imi:e2ee:v2:") ||
    trimmedText.startsWith("imi:e2ee:v1:") ||
    trimmedText.startsWith("imi:e2ee:grp:v1:");
  const preview = msgType === "text"
    ? (isEncryptedPayload ? "🔒 رسالة مشفّرة" : rawText.slice(0, 140))
    : msgType === "image" ? "📷 صورة" : msgType === "audio" ? "🎤 رسالة صوتية" : "🎬 فيديو";
  const senderName = typeof senderProfileSnap.get("displayName") === "string" && senderProfileSnap.get("displayName")
    ? (senderProfileSnap.get("displayName") as string)
    : "IMI";
  const conversationType = String(convSnap.get("type") ?? "direct");
  const groupTitle = conversationType === "group" && typeof convSnap.get("name") === "string"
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
        conversationType,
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
    relayConfigured: turnAvailable,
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

  const db = serverFirestore(app);
  const userRef = db.doc(`users/${uid}`);
  const publicRef = db.doc(`publicProfiles/${uid}`);
  const contactRef = db.doc(`contactDirectory/${uid}`);
  const searchTokens = buildSearchTokens(displayName, username);

  const linked = await db.runTransaction(async tx => {
    const [publicSnap, userSnap] = await Promise.all([tx.get(publicRef), tx.get(userRef)]);
    const previousUsername = publicSnap.exists && typeof publicSnap.get("usernameLower") === "string"
      ? (publicSnap.get("usernameLower") as string)
      : "";
    const existingPhoneHash = userSnap.exists && typeof userSnap.get("phoneHash") === "string"
      ? (userSnap.get("phoneHash") as string).trim().toLowerCase()
      : "";

    if (rawPhoneHash && existingPhoneHash && rawPhoneHash !== existingPhoneHash) {
      throw new CoreError("failed-precondition", "لا يمكن تغيير رقم الهاتف بعد ربطه بالحساب.");
    }

    const effectivePhoneHash = existingPhoneHash || rawPhoneHash;
    const phoneDirRef = effectivePhoneHash ? db.doc(`phoneDirectory/${effectivePhoneHash}`) : null;
    const phoneDirSnap = phoneDirRef ? await tx.get(phoneDirRef) : null;
    if (rawPhoneHash && phoneDirSnap?.exists && phoneDirSnap.get("uid") !== uid) {
      throw new CoreError("already-exists", "رقم الهاتف هذا مرتبط بحساب آخر بالفعل.");
    }

    const effectivePhoneHmac = effectivePhoneHash && hmacSecret
      ? createHmac("sha256", hmacSecret).update(effectivePhoneHash).digest("hex")
      : null;
    const phoneHmacIndexRef = effectivePhoneHmac ? db.doc(`contactHmacIndex/${effectivePhoneHmac}`) : null;
    const phoneHmacIndexSnap = phoneHmacIndexRef ? await tx.get(phoneHmacIndexRef) : null;
    if (rawPhoneHash && phoneHmacIndexSnap?.exists && phoneHmacIndexSnap.get("uid") !== uid) {
      throw new CoreError("already-exists", "رقم الهاتف هذا مرتبط بحساب آخر بالفعل.");
    }

    const oldRef = previousUsername && previousUsername !== username
      ? db.doc('usernames/' + previousUsername) : null;
    const oldSnap = oldRef ? await tx.get(oldRef) : null;
    const newRef = username ? db.doc('usernames/' + username) : null;
    const newSnap = newRef ? await tx.get(newRef) : null;
    if (newSnap?.exists && newSnap.get("uid") !== uid) {
      throw new CoreError("already-exists", "اسم المستخدم هذا مستخدم بالفعل.");
    }
    if (newRef) {
      tx.set(newRef, { uid, username, updatedAt: FieldValue.serverTimestamp() },
        { merge: true });
    }
    if (oldRef && oldSnap?.exists && oldSnap.get("uid") === uid) {
      tx.delete(oldRef);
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
      ...(effectivePhoneHash ? {
        phoneHash: effectivePhoneHash,
        phonePromptCompleted: true,
        phoneVerificationStatus: "PHONE_LINKED",
      } : {}),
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

    if (phoneDirRef && effectivePhoneHash) {
      const dirOwner = phoneDirSnap?.exists ? phoneDirSnap.get("uid") : undefined;
      if (phoneDiscoverable) {
        if (!dirOwner || dirOwner === uid) {
          tx.set(phoneDirRef, {
            uid,
            phoneHash: effectivePhoneHash,
            discoverable: true,
            verified: false,
            verificationMethod: "format_only",
            updatedAt: now,
          });
        }
      } else if (dirOwner === uid) {
        tx.delete(phoneDirRef);
      }
    }

    if (phoneHmacIndexRef && effectivePhoneHmac) {
      const indexOwner = phoneHmacIndexSnap?.exists ? phoneHmacIndexSnap.get("uid") : undefined;
      if (!indexOwner || indexOwner === uid) {
        tx.set(phoneHmacIndexRef, {
          uid,
          phoneHmac: effectivePhoneHmac,
          discoverable: phoneDiscoverable,
          verified: false,
          verificationStatus: "PHONE_LINKED",
          updatedAt: now,
        }, { merge: true });
      }
    }

    if (phoneDiscoverable && effectivePhoneHmac) {
      tx.set(contactRef, {
        uid,
        phoneHmac: effectivePhoneHmac,
        updatedAt: now,
      }, { merge: true });
    } else if (!phoneDiscoverable || !effectivePhoneHash) {
      tx.delete(contactRef);
    }
    return /^[a-f0-9]{64}$/.test(effectivePhoneHash);
  });

  return {
    uid,
    displayName,
    username,
    phoneDiscoverable,
    phoneVerificationStatus: linked ? "PHONE_LINKED" : "NOT_LINKED",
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
  const desiredLiked = typeof body.liked === "boolean" ? body.liked : null;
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
    const shouldLike = desiredLiked !== null ? desiredLiked : !likeSnap.exists;
    if (shouldLike === likeSnap.exists) {
      return { reelId, liked: likeSnap.exists, likesCount: currentLikes, idempotent: true };
    }
    if (!shouldLike) {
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
  const rawClientCommentId = typeof body.clientCommentId === "string" ? body.clientCommentId.trim() : "";
  if (rawClientCommentId && !/^[A-Za-z0-9_-]{8,80}$/.test(rawClientCommentId)) {
    throw new CoreError("invalid-argument", "معرّف التعليق غير صالح.");
  }
  const db = serverFirestore(app);
  const reelRef = db.doc(`reels/${reelId}`);
  const profileSnap = await db.doc(`publicProfiles/${uid}`).get();
  const username = typeof profileSnap.get("username") === "string" ? (profileSnap.get("username") as string) : "";
  const displayName = typeof profileSnap.get("displayName") === "string" ? (profileSnap.get("displayName") as string) : "مستخدم IMI";
  const authorHandle = username ? `@${username}` : displayName;
  const commentRef = rawClientCommentId
    ? db.collection(`reels/${reelId}/comments`).doc(rawClientCommentId)
    : db.collection(`reels/${reelId}/comments`).doc();

  return db.runTransaction(async tx => {
    const [reelSnap, existingCommentSnap] = await Promise.all([
      tx.get(reelRef),
      rawClientCommentId ? tx.get(commentRef) : Promise.resolve(null),
    ]);
    if (!reelSnap.exists) throw new CoreError("not-found", "المقطع غير موجود.");
    const status = reelSnap.get("status");
    const ownerUid = reelSnap.get("ownerUid");
    if (status !== "approved" && ownerUid !== uid) {
      throw new CoreError("permission-denied", "لا يمكن التعليق على هذا المقطع.");
    }
    const currentComments = Math.max(0, Number(reelSnap.get("commentsCount") ?? 0) || 0);
    if (existingCommentSnap?.exists) {
      return {
        reelId,
        commentId: commentRef.id,
        authorHandle,
        commentsCount: currentComments,
        idempotent: true,
      };
    }
    const nextComments = currentComments + 1;
    tx.create(commentRef, {
      id: commentRef.id,
      authorUid: uid,
      authorHandle,
      authorName: authorHandle,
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

export async function handleGetReelStatus(app: App, uid: string, body: Record<string, unknown>) {
  const reelId = requireReelId(body);
  const db = serverFirestore(app);
  const [reelSnap, actor] = await Promise.all([db.doc(`reels/${reelId}`).get(), getAuth(app).getUser(uid)]);
  if (!reelSnap.exists) {
    return { reelId, exists: false, status: "deleted", publicationState: "DELETED" };
  }
  const ownerUid = typeof reelSnap.get("ownerUid") === "string" ? (reelSnap.get("ownerUid") as string) : "";
  const isOwner = ownerUid === uid;
  const isAdmin = actor.customClaims?.admin === true;
  const legacyStatus = typeof reelSnap.get("status") === "string" ? (reelSnap.get("status") as string) : "uploading";
  const publicationState = mapLegacyStatusToPublicationState(legacyStatus, reelSnap.get("publicationState"));
  if (!isOwner && !isAdmin && legacyStatus !== "approved") {
    throw new CoreError("permission-denied", "لا تملك صلاحية عرض حالة هذا المقطع.");
  }
  return {
    reelId,
    exists: true,
    status: legacyStatus,
    publicationState,
    uploadId: typeof reelSnap.get("uploadId") === "string" ? (reelSnap.get("uploadId") as string) : undefined,
    videoUrl: typeof reelSnap.get("videoUrl") === "string" ? (reelSnap.get("videoUrl") as string) : undefined,
    thumbnailUrl: typeof reelSnap.get("thumbnailUrl") === "string" ? (reelSnap.get("thumbnailUrl") as string) : undefined,
  };
}

export async function handleCancelReel(app: App, uid: string, body: Record<string, unknown>) {
  const reelId = requireReelId(body);
  const db = serverFirestore(app);
  const reelRef = db.doc(`reels/${reelId}`);
  const actor = await getAuth(app).getUser(uid);
  const isAdmin = actor.customClaims?.admin === true;

  const txResult = await db.runTransaction(async tx => {
    const snap = await tx.get(reelRef);
    if (!snap.exists) {
      return { existed: false, ownerUid: "", uploadProvider: "", alreadyTerminal: true, publicationState: "DELETED" };
    }
    const ownerUid = typeof snap.get("ownerUid") === "string" ? (snap.get("ownerUid") as string) : "";
    if (ownerUid !== uid && !isAdmin) {
      throw new CoreError("permission-denied", "يمكن لصاحب المقطع فقط إلغاء عملية الرفع.");
    }
    const legacyStatus = String(snap.get("status") ?? "");
    const pubState = mapLegacyStatusToPublicationState(legacyStatus, snap.get("publicationState"));
    if (pubState === "PUBLISHED" || legacyStatus === "approved") {
      throw new CoreError("failed-precondition", "لا يمكن إلغاء مقطع تم نشره بالفعل؛ استخدم الحذف بدلاً من ذلك.");
    }
    if (pubState === "CANCELLED" || pubState === "DELETED" || pubState === "DELETING" || pubState === "DELETE_FAILED") {
      return {
        existed: true,
        ownerUid,
        uploadProvider: String(snap.get("uploadProvider") ?? ""),
        alreadyTerminal: true,
        publicationState: pubState,
      };
    }
    tx.update(reelRef, {
      status: "cancelled",
      publicationState: "CANCELLED",
      cancelledAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
    });
    return {
      existed: true,
      ownerUid,
      uploadProvider: String(snap.get("uploadProvider") ?? ""),
      alreadyTerminal: false,
      publicationState: "CANCELLED",
    };
  });

  if (txResult.existed && txResult.uploadProvider === "cloudinary" && txResult.ownerUid && txResult.publicationState === "CANCELLED") {
    const targetCheck = validateReelDeleteTarget({ ownerUid: txResult.ownerUid, reelId });
    if (targetCheck.ok) {
      const outcome = await attemptCloudinaryDestroy(targetCheck.publicId, "video");
      if (!outcome.deleted) {
        await enqueueMediaCleanupRetry(db, {
          publicId: targetCheck.publicId,
          resourceType: "video",
          reelId,
          ownerUid: txResult.ownerUid,
          reason: outcome.reason,
        });
      }
    }
  }
  return {
    reelId,
    cancelled: true,
    publicationState: txResult.publicationState,
    idempotent: txResult.alreadyTerminal || undefined,
  };
}

export async function handleDeleteReel(app: App, uid: string, body: Record<string, unknown>) {
  const reelId = requireReelId(body);
  const db = serverFirestore(app);
  const reelRef = db.doc(`reels/${reelId}`);
  const actor = await getAuth(app).getUser(uid);
  const isAdmin = actor.customClaims?.admin === true;

  // Phase 1 (Atomic Saga reservation): Verify ownership & hide immediately from Feed before any Cloudinary call.
  const phase1 = await db.runTransaction(async tx => {
    const reelSnap = await tx.get(reelRef);
    if (!reelSnap.exists) {
      return { exists: false as const };
    }
    const ownerUid = typeof reelSnap.get("ownerUid") === "string" ? (reelSnap.get("ownerUid") as string) : "";
    if (ownerUid !== uid && !isAdmin) {
      throw new CoreError("permission-denied", "يمكن لصاحب المقطع فقط حذفه.");
    }
    const uploadProvider = typeof reelSnap.get("uploadProvider") === "string"
      ? (reelSnap.get("uploadProvider") as string)
      : "";
    const storagePath = typeof reelSnap.get("storagePath") === "string"
      ? (reelSnap.get("storagePath") as string)
      : "";
    const publicId = typeof reelSnap.get("publicId") === "string"
      ? (reelSnap.get("publicId") as string)
      : "";
    const targetCheck = validateReelDeleteTarget({
      ownerUid,
      reelId,
      publicId: publicId || undefined,
      storagePath: storagePath || undefined,
    });
    const deleteRequestId = targetCheck.ok ? targetCheck.deleteRequestId : `del_${reelId}`;
    tx.update(reelRef, {
      status: "deleted",
      publicationState: "DELETING",
      deleteRequestId,
      deletedRequestedBy: uid,
      updatedAt: FieldValue.serverTimestamp(),
    });
    return {
      exists: true as const,
      ownerUid,
      uploadProvider,
      targetCheck,
      deleteRequestId,
    };
  });

  if (!phase1.exists) {
    // Idempotent retry: check if an earlier delete already removed Firestore doc and left a pending mediaCleanupOutbox item.
    const outboxSnap = await db.doc(`mediaCleanupOutbox/reel_${reelId}`).get();
    if (outboxSnap.exists && (outboxSnap.get("ownerUid") === uid || isAdmin)) {
      await drainMediaCleanupOutbox(db, isAdmin ? null : uid, 3);
      return {
        reelId,
        deleted: true,
        hidden: true,
        publicationState: "DELETED",
        cloudinaryDeleted: outboxSnap.get("status") === "done",
        queuedForCleanupRetry: outboxSnap.get("status") === "pending",
        idempotent: true,
      };
    }
    throw new CoreError("not-found", "المقطع غير موجود.");
  }

  // Phase 2 (Outside Transaction): Destroy Cloudinary asset using canonical ownerUid/reelId path.
  let cloudinaryDeleted: boolean | null = null;
  let queuedForCleanupRetry = false;
  if (phase1.uploadProvider === "cloudinary" && phase1.ownerUid) {
    if (!phase1.targetCheck.ok) {
      cloudinaryDeleted = false;
      queuedForCleanupRetry = false;
    } else {
      const outcome = await attemptCloudinaryDestroy(phase1.targetCheck.publicId, "video");
      cloudinaryDeleted = outcome.deleted;
      if (!outcome.deleted) {
        await enqueueMediaCleanupRetry(db, {
          publicId: phase1.targetCheck.publicId,
          resourceType: "video",
          reelId,
          ownerUid: phase1.ownerUid,
          reason: outcome.reason,
        });
        queuedForCleanupRetry = true;
      } else {
        await drainMediaCleanupOutbox(db, phase1.ownerUid, 2);
      }
    }
  }

  // Phase 3 (Partial-failure resilient cleanup):
  // If Cloudinary failed, keep the reel doc strictly hidden in DELETE_FAILED so the video never returns to Feed.
  if (queuedForCleanupRetry) {
    await reelRef.set(
      {
        status: "deleted",
        publicationState: "DELETE_FAILED",
        deleteRequestId: phase1.deleteRequestId,
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );
    return {
      reelId,
      deleted: true,
      hidden: true,
      publicationState: "DELETE_FAILED",
      cloudinaryDeleted: false,
      queuedForCleanupRetry: true,
    };
  }

  try {
    await db.recursiveDelete(reelRef);
  } catch {
    await reelRef.set(
      {
        status: "deleted",
        publicationState: "DELETE_FAILED",
        deleteRequestId: phase1.deleteRequestId,
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    ).catch(() => {});
    return {
      reelId,
      deleted: false,
      hidden: true,
      publicationState: "DELETE_FAILED",
      cloudinaryDeleted,
      queuedForCleanupRetry: false,
    };
  }

  return {
    reelId,
    deleted: true,
    hidden: true,
    publicationState: "DELETED",
    cloudinaryDeleted,
    queuedForCleanupRetry: false,
  };
}

async function attemptCloudinaryDestroy(
  publicId: string,
  resourceType: "video" | "image" | "raw"
): Promise<{ deleted: boolean; reason: string }> {
  const destroyReq = buildCloudinaryDestroyRequest({ publicId, resourceType });
  if (!destroyReq) {
    return { deleted: false, reason: "cloudinary_unconfigured" };
  }
  try {
    const res = await fetch(destroyReq.destroyUrl, {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body: new URLSearchParams(destroyReq.body).toString(),
      signal: AbortSignal.timeout(5000),
    });
    const bodyText = await res.text();
    const parsed = parseCloudinaryDestroyOutcome({ ok: res.ok, status: res.status, bodyText });
    return parsed.ok ? { deleted: true, reason: parsed.result } : { deleted: false, reason: parsed.reason };
  } catch {
    return { deleted: false, reason: "network_or_timeout" };
  }
}

async function enqueueMediaCleanupRetry(
  db: Firestore,
  params: {
    publicId: string;
    resourceType: "video" | "image" | "raw";
    reelId: string;
    ownerUid: string;
    reason: string;
  }
) {
  const docId = `reel_${params.reelId}`;
  const nextRetryAtMillis = Date.now() + computeCleanupRetryDelayMs(1);
  await db.doc(`mediaCleanupOutbox/${docId}`).set(
    {
      provider: "cloudinary",
      publicId: params.publicId,
      resourceType: params.resourceType,
      reelId: params.reelId,
      ownerUid: params.ownerUid,
      status: "pending",
      attempts: 1,
      lastError: params.reason.slice(0, 200),
      nextRetryAtMillis,
      createdAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp(),
    },
    { merge: true }
  );
}

async function drainMediaCleanupOutbox(db: Firestore, scopeOwnerUid: string | null, batchLimit = 5) {
  const now = Date.now();
  const baseQuery = scopeOwnerUid
    ? db
        .collection("mediaCleanupOutbox")
        .where("ownerUid", "==", scopeOwnerUid)
        .where("status", "==", "pending")
        .limit(batchLimit)
    : db
        .collection("mediaCleanupOutbox")
        .where("status", "==", "pending")
        .limit(batchLimit);
  const snap = await baseQuery.get();
  let completed = 0;
  let remaining = 0;
  for (const docSnap of snap.docs) {
    const nextRetry = Number(docSnap.get("nextRetryAtMillis") ?? 0);
    if (scopeOwnerUid && nextRetry > now) {
      remaining++;
      continue;
    }
    const publicId = typeof docSnap.get("publicId") === "string" ? (docSnap.get("publicId") as string) : "";
    const resourceType = docSnap.get("resourceType") === "image"
      ? "image"
      : docSnap.get("resourceType") === "raw"
        ? "raw"
        : "video";
    const attempts = Math.max(1, Number(docSnap.get("attempts") ?? 1));
    const entryOwnerUid = typeof docSnap.get("ownerUid") === "string" ? (docSnap.get("ownerUid") as string) : "";
    const entryReelId = typeof docSnap.get("reelId") === "string" ? (docSnap.get("reelId") as string) : "";
    if (!publicId || attempts >= 10) {
      await docSnap.ref.set(
        {
          status: "exhausted",
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
      continue;
    }
    // Safety invariant (DEL-09): NEVER destroy an asset attached to a valid published or in-flight reel.
    if (entryReelId) {
      const reelSnap = await db.doc(`reels/${entryReelId}`).get();
      if (reelSnap.exists) {
        const legacyStatus = String(reelSnap.get("status") ?? "");
        const pubState = mapLegacyStatusToPublicationState(legacyStatus, reelSnap.get("publicationState"));
        const safe = isSafeToDeleteOrphanAsset({
          hasPublishedReelDoc: legacyStatus === "approved" || pubState === "PUBLISHED",
          matchesOwnerPrefix: Boolean(entryOwnerUid && publicId.startsWith(`imi_reels/${entryOwnerUid}/`)),
          hasValidAssetId: publicId.length > 0,
          pastGracePeriod: true,
          lifecycleState: pubState,
        });
        if (!safe) {
          await docSnap.ref.set(
            {
              status: "aborted_active_reel",
              updatedAt: FieldValue.serverTimestamp(),
            },
            { merge: true }
          );
          continue;
        }
      }
    }
    const outcome = await attemptCloudinaryDestroy(publicId, resourceType);
    if (outcome.deleted) {
      completed++;
      await docSnap.ref.set(
        {
          status: "done",
          lastResult: outcome.reason,
          completedAt: FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
      // If a DELETE_FAILED reel doc was waiting on Cloudinary cleanup, finalize its recursive removal safely.
      if (entryReelId) {
        const reelRef = db.doc(`reels/${entryReelId}`);
        const reelSnap = await reelRef.get();
        if (reelSnap.exists && ["DELETING", "DELETE_FAILED", "DELETED"].includes(mapLegacyStatusToPublicationState(reelSnap.get("status"), reelSnap.get("publicationState")))) {
          await db.recursiveDelete(reelRef).catch(() => {});
        }
      }
    } else {
      remaining++;
      const nextAttempts = attempts + 1;
      await docSnap.ref.set(
        {
          status: nextAttempts >= 10 ? "exhausted" : "pending",
          attempts: nextAttempts,
          lastError: outcome.reason.slice(0, 200),
          nextRetryAtMillis: now + computeCleanupRetryDelayMs(nextAttempts),
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
    }
  }
  return { processed: snap.size, completed, remaining };
}

export async function handleProcessMediaCleanupOutbox(app: App, uid: string) {
  const db = serverFirestore(app);
  const actor = await getAuth(app).getUser(uid);
  const isAdmin = actor.customClaims?.admin === true;
  return drainMediaCleanupOutbox(db, isAdmin ? null : uid, isAdmin ? 15 : 5);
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
      lastSenderUid: uid,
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
