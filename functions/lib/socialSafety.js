"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.addGroupParticipants = exports.createGroupConversation = exports.unblockUser = exports.blockUser = void 0;
const requirePassword_1 = require("./requirePassword");
const auth_1 = require("firebase-admin/auth");
const firestore_1 = require("firebase-admin/firestore");
const https_1 = require("firebase-functions/v2/https");
const conversationLogic_1 = require("./conversationLogic");
function validUid(value) {
    if (typeof value !== "string" || !/^[A-Za-z0-9_-]{2,128}$/.test(value)) {
        throw new https_1.HttpsError("invalid-argument", "معرّف المستخدم غير صالح.");
    }
    return value;
}
function requireUser(request) {
    if (!request.auth?.uid)
        throw new https_1.HttpsError("unauthenticated", "يجب تسجيل الدخول أولاً.");
    return request.auth.uid;
}
async function assertSamePrivateChatRole(ids) {
    const users = await Promise.all(ids.map(id => (0, auth_1.getAuth)().getUser(id)));
    const roles = new Set(users.map(user => user.customClaims?.teacherVerified === true));
    if (roles.size > 1) {
        throw new https_1.HttpsError("permission-denied", "المجموعات الخاصة بين الأساتذة والتلاميذ غير متاحة؛ استخدم قنوات الأكاديمية المراقبة.");
    }
}
async function ensureNoBlock(db, a, b) {
    const [ab, ba] = await Promise.all([
        db.doc("users/" + a + "/blockedUsers/" + b).get(),
        db.doc("users/" + b + "/blockedUsers/" + a).get(),
    ]);
    if (ab.exists || ba.exists)
        throw new https_1.HttpsError("permission-denied", "لا يمكن تنفيذ العملية بسبب إعدادات الحظر بين الحسابين.");
}
async function ensureFriends(db, a, b) {
    const [ab, ba] = await Promise.all([
        db.doc("users/" + a + "/friends/" + b).get(),
        db.doc("users/" + b + "/friends/" + a).get(),
    ]);
    if (!ab.exists || !ba.exists || ab.get("status") !== "accepted" || ba.get("status") !== "accepted") {
        throw new https_1.HttpsError("failed-precondition", "يجب أن تكون الصداقة مؤكدة لدى الطرفين.");
    }
}
exports.blockUser = (0, https_1.onCall)(async (request) => {
    (0, requirePassword_1.requirePassword)(request.auth);
    const actor = requireUser(request), target = validUid(request.data?.targetUid);
    if (actor === target)
        throw new https_1.HttpsError("invalid-argument", "لا يمكنك حظر حسابك.");
    const db = (0, firestore_1.getFirestore)();
    const profile = await db.doc("publicProfiles/" + target).get();
    if (!profile.exists)
        throw new https_1.HttpsError("not-found", "الحساب غير موجود.");
    const directRef = db.collection("conversations").doc((0, conversationLogic_1.directConversationId)(actor, target));
    const blockRef = db.doc("users/" + actor + "/blockedUsers/" + target);
    const outgoingCalls = db.collection("calls").where("callerUid", "==", actor)
        .where("calleeUid", "==", target).where("status", "in", ["ringing", "accepted"]);
    const incomingCalls = db.collection("calls").where("callerUid", "==", target)
        .where("calleeUid", "==", actor).where("status", "in", ["ringing", "accepted"]);
    await db.runTransaction(async (transaction) => {
        const [direct, outgoing, incoming] = await Promise.all([
            transaction.get(directRef), transaction.get(outgoingCalls), transaction.get(incomingCalls),
        ]);
        transaction.set(blockRef, { uid: target, blockedAt: firestore_1.FieldValue.serverTimestamp() });
        transaction.delete(db.doc("users/" + actor + "/friends/" + target));
        transaction.delete(db.doc("users/" + target + "/friends/" + actor));
        transaction.delete(db.doc("friendRequests/" + encodeURIComponent(actor) + "__" + encodeURIComponent(target)));
        transaction.delete(db.doc("friendRequests/" + encodeURIComponent(target) + "__" + encodeURIComponent(actor)));
        if (direct.exists)
            transaction.update(directRef, {
                status: "blocked", lastMessage: "", updatedAt: firestore_1.FieldValue.serverTimestamp(),
            });
        for (const call of [...outgoing.docs, ...incoming.docs]) {
            transaction.update(call.ref, {
                status: "ended", endedBy: actor, endReason: "blocked",
                endedAt: firestore_1.FieldValue.serverTimestamp(), updatedAt: firestore_1.FieldValue.serverTimestamp(),
            });
        }
    });
    return { status: "blocked" };
});
exports.unblockUser = (0, https_1.onCall)(async (request) => {
    (0, requirePassword_1.requirePassword)(request.auth);
    const actor = requireUser(request), target = validUid(request.data?.targetUid);
    if (actor === target)
        throw new https_1.HttpsError("invalid-argument", "معرّف الحساب غير صالح.");
    const db = (0, firestore_1.getFirestore)();
    await db.doc("users/" + actor + "/blockedUsers/" + target).delete();
    const reverse = await db.doc("users/" + target + "/blockedUsers/" + actor).get();
    if (!reverse.exists) {
        const directRef = db.collection("conversations").doc((0, conversationLogic_1.directConversationId)(actor, target));
        const direct = await directRef.get();
        if (direct.exists && direct.get("status") === "blocked") {
            await directRef.update({ status: "active", updatedAt: firestore_1.FieldValue.serverTimestamp() });
        }
    }
    return { status: "unblocked" };
});
exports.createGroupConversation = (0, https_1.onCall)(async (request) => {
    (0, requirePassword_1.requirePassword)(request.auth);
    const actor = requireUser(request);
    const name = typeof request.data?.name === "string" ? request.data.name.trim() : "";
    if (name.length < 2 || name.length > 80)
        throw new https_1.HttpsError("invalid-argument", "اسم المجموعة يجب أن يكون بين حرفين و80 حرفاً.");
    if (!Array.isArray(request.data?.participantUids) || request.data.participantUids.length < 2
        || request.data.participantUids.length > 49) {
        throw new https_1.HttpsError("invalid-argument", "اختر من عضوين إلى 49 عضواً بالإضافة إليك.");
    }
    const participants = [...new Set([actor, ...request.data.participantUids.map(validUid)])];
    if (participants.length < 3 || participants.length > 50)
        throw new https_1.HttpsError("invalid-argument", "المجموعة تتطلب ثلاثة أعضاء على الأقل.");
    const db = (0, firestore_1.getFirestore)();
    await assertSamePrivateChatRole(participants);
    const checks = participants.filter(uid => uid !== actor);
    await Promise.all(checks.map(async (uid) => { await ensureNoBlock(db, actor, uid); await ensureFriends(db, actor, uid); }));
    const profiles = await Promise.all(participants.map(uid => db.doc("publicProfiles/" + uid).get()));
    if (profiles.some(profile => !profile.exists))
        throw new https_1.HttpsError("not-found", "تعذر العثور على ملف أحد أعضاء المجموعة.");
    const ref = db.collection("conversations").doc();
    await ref.create({
        type: "group", name, ownerUid: actor, admins: [actor],
        participants: participants.sort(), createdBy: actor,
        createdAt: firestore_1.FieldValue.serverTimestamp(), updatedAt: firestore_1.FieldValue.serverTimestamp(),
        lastMessage: "", lastMessageAt: firestore_1.FieldValue.serverTimestamp(),
    });
    return { conversationId: ref.id, participantCount: participants.length };
});
exports.addGroupParticipants = (0, https_1.onCall)(async (request) => {
    (0, requirePassword_1.requirePassword)(request.auth);
    const actor = requireUser(request);
    const conversationId = validUid(request.data?.conversationId);
    if (!Array.isArray(request.data?.participantUids) || request.data.participantUids.length < 1
        || request.data.participantUids.length > 20)
        throw new https_1.HttpsError("invalid-argument", "عدد الأعضاء غير صالح.");
    const additions = [...new Set(request.data.participantUids.map(validUid))];
    const db = (0, firestore_1.getFirestore)(), ref = db.doc("conversations/" + conversationId);
    const conversation = await ref.get();
    if (!conversation.exists || conversation.get("type") !== "group")
        throw new https_1.HttpsError("not-found", "المجموعة غير موجودة.");
    const admins = conversation.get("admins"), current = conversation.get("participants");
    if (!Array.isArray(admins) || !admins.includes(actor) || !Array.isArray(current)
        || !current.every(uid => typeof uid === "string") || new Set(current).size !== current.length) {
        throw new https_1.HttpsError("permission-denied", "مشرفو المجموعة فقط يمكنهم إضافة أعضاء.");
    }
    const currentSnapshot = [...current].sort();
    const fresh = additions.filter(uid => !current.includes(uid));
    if (current.length + fresh.length > 50)
        throw new https_1.HttpsError("resource-exhausted", "الحد الأقصى للمجموعة 50 عضواً.");
    if (fresh.length === 0)
        return { participantCount: current.length };
    await assertSamePrivateChatRole([...current, ...fresh]);
    await Promise.all(fresh.map(async (uid) => { await ensureNoBlock(db, actor, uid); await ensureFriends(db, actor, uid); }));
    const profiles = await Promise.all(fresh.map(uid => db.doc("publicProfiles/" + uid).get()));
    if (profiles.some(profile => !profile.exists))
        throw new https_1.HttpsError("not-found", "تعذر العثور على ملف أحد الأعضاء.");
    // Revalidate the membership snapshot transactionally. Without this guard, two
    // concurrent admin requests can overwrite each other's participant additions.
    await db.runTransaction(async (transaction) => {
        const latest = await transaction.get(ref);
        if (!latest.exists || latest.get("type") !== "group") {
            throw new https_1.HttpsError("not-found", "المجموعة غير موجودة.");
        }
        const latestAdmins = latest.get("admins");
        const latestParticipants = latest.get("participants");
        if (!Array.isArray(latestAdmins) || !latestAdmins.includes(actor)) {
            throw new https_1.HttpsError("permission-denied", "مشرفو المجموعة فقط يمكنهم إضافة أعضاء.");
        }
        if (!Array.isArray(latestParticipants)
            || latestParticipants.length !== currentSnapshot.length
            || !latestParticipants.every(uid => typeof uid === "string")
            || [...latestParticipants].sort().some((uid, index) => uid !== currentSnapshot[index])) {
            throw new https_1.HttpsError("aborted", "تغيرت عضوية المجموعة أثناء العملية؛ أعد المحاولة.");
        }
        transaction.update(ref, {
            participants: [...currentSnapshot, ...fresh].sort(),
            updatedAt: firestore_1.FieldValue.serverTimestamp(),
        });
    });
    return { participantCount: current.length + fresh.length };
});
