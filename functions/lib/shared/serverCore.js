"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.CoreError = void 0;
exports.validateStatusInput = validateStatusInput;
exports.createStatus = createStatus;
exports.sendFriendRequest = sendFriendRequest;
exports.acceptFriendRequest = acceptFriendRequest;
exports.rejectFriendRequest = rejectFriendRequest;
exports.removeFriend = removeFriend;
exports.createOrGetDirectConversation = createOrGetDirectConversation;
exports.blockUser = blockUser;
exports.unblockUser = unblockUser;
exports.createGroupConversation = createGroupConversation;
exports.addGroupParticipants = addGroupParticipants;
exports.cancelFriendRequest = cancelFriendRequest;
exports.removeGroupParticipant = removeGroupParticipant;
class CoreError extends Error {
    code;
    constructor(code, message) {
        super(message);
        this.code = code;
        this.name = "CoreError";
    }
}
exports.CoreError = CoreError;
function requireUid(value, message, maxLength = 128) {
    if (typeof value !== "string" || value.trim().length < 1 || value.length > maxLength || value.includes("/")) {
        throw new CoreError("invalid-argument", message);
    }
    return value.trim();
}
function assertSamePrivateChatRole(firstTeacher, secondTeacher) {
    if (firstTeacher !== secondTeacher) {
        throw new CoreError("permission-denied", "التواصل الخاص بين الأستاذ والتلميذ غير متاح. استخدم قنوات الأكاديمية العامة والمراقبة.");
    }
}
function validateStatusInput(textValue, mediaTypeValue) {
    const text = typeof textValue === "string" ? textValue.trim() : "";
    if (text.length > 700)
        throw new CoreError("invalid-argument", "نص الحالة يتجاوز 700 حرف.");
    const allowed = ["image/jpeg", "image/png", "image/webp"];
    if (mediaTypeValue !== undefined && !allowed.includes(String(mediaTypeValue))) {
        throw new CoreError("invalid-argument", "نوع صورة الحالة غير مدعوم.");
    }
    if (!text && mediaTypeValue === undefined) {
        throw new CoreError("invalid-argument", "أضف نصاً قبل النشر. رفع الصور غير متاح في مرحلة Spark.");
    }
    // Spark has no Firebase Storage access. Reject media metadata rather than create a broken status.
    if (mediaTypeValue !== undefined) {
        throw new CoreError("failed-precondition", "رفع الوسائط متوقف في المرحلة المجانية؛ انشر حالة نصية فقط.");
    }
    return { text };
}
async function createStatus(store, uidValue, input) {
    const uid = requireUid(uidValue, "معرّف المستخدم غير صالح.");
    const { text } = validateStatusInput(input.text, input.mediaType);
    const now = store.nowMillis();
    const statusId = store.newId();
    const expiresAtMillis = now + 28 * 60 * 60 * 1000;
    const ratePath = `statusRateLimits/${uid}`;
    const statusPath = `users/${uid}/statuses/${statusId}`;
    await store.runTransaction(async (tx) => {
        const rate = await tx.get(ratePath);
        const last = store.timestampToMillis(rate.data.lastCreatedAt);
        if (last !== undefined && now - last < 30_000) {
            throw new CoreError("resource-exhausted", "انتظر قليلاً قبل نشر حالة أخرى.");
        }
        tx.set(ratePath, { uid, lastCreatedAt: store.timestampFromMillis(now) });
        tx.create(statusPath, {
            ownerUid: uid,
            text,
            createdAt: store.serverTimestamp(),
            expiresAt: store.timestampFromMillis(expiresAtMillis),
        });
    });
    return { statusId, expiresAtMillis, mediaPath: null };
}
function friendRequestId(fromUid, toUid) {
    return `${encodeURIComponent(fromUid)}__${encodeURIComponent(toUid)}`;
}
async function sendFriendRequest(store, uidValue, input) {
    const uid = requireUid(uidValue, "معرّف المستخدم غير صالح.");
    const toUid = requireUid(input.toUid, "معرّف المستخدم المستهدف غير صالح.");
    if (toUid === uid)
        throw new CoreError("invalid-argument", "لا يمكنك إرسال طلب صداقة إلى نفسك.");
    const [actorTeacher, targetTeacher] = await Promise.all([
        store.isVerifiedTeacher(uid), store.isVerifiedTeacher(toUid),
    ]);
    assertSamePrivateChatRole(actorTeacher, targetTeacher);
    const outgoing = `friendRequests/${friendRequestId(uid, toUid)}`;
    const incoming = `friendRequests/${friendRequestId(toUid, uid)}`;
    await store.runTransaction(async (tx) => {
        const [profile, out, inc, ownFriend, targetFriend, ownBlock, targetBlock] = await Promise.all([
            tx.get(`publicProfiles/${toUid}`), tx.get(outgoing), tx.get(incoming),
            tx.get(`users/${uid}/friends/${toUid}`), tx.get(`users/${toUid}/friends/${uid}`),
            tx.get(`users/${uid}/blockedUsers/${toUid}`), tx.get(`users/${toUid}/blockedUsers/${uid}`),
        ]);
        if (ownBlock.exists || targetBlock.exists)
            throw new CoreError("permission-denied", "لا يمكن إرسال طلب صداقة بسبب إعدادات الحظر.");
        if (!profile.exists)
            throw new CoreError("not-found", "لم نعثر على هذا المستخدم في دليل IMI.");
        if (ownFriend.exists && ownFriend.data.status === "accepted" && targetFriend.exists && targetFriend.data.status === "accepted") {
            throw new CoreError("already-exists", "هذا المستخدم موجود بالفعل ضمن أصدقائك.");
        }
        if (inc.exists && inc.data.status === "pending") {
            throw new CoreError("failed-precondition", "لديك طلب صداقة وارد من هذا المستخدم؛ افتح الطلبات الواردة لقبوله.");
        }
        if (out.exists && out.data.status === "pending") {
            throw new CoreError("already-exists", "سبق أن أرسلت طلب صداقة وما زال قيد الانتظار.");
        }
        tx.set(outgoing, {
            fromUid: uid, toUid, status: "pending",
            createdAt: store.serverTimestamp(), updatedAt: store.serverTimestamp(),
        });
    });
    return { requestId: friendRequestId(uid, toUid), status: "pending" };
}
async function acceptFriendRequest(store, uidValue, input) {
    const uid = requireUid(uidValue, "معرّف المستخدم غير صالح.");
    const requestId = requireUid(input.requestId, "معرّف طلب الصداقة غير صالح.", 300);
    return store.runTransaction(async (tx) => {
        const requestPath = `friendRequests/${requestId}`;
        const request = await tx.get(requestPath);
        if (!request.exists)
            throw new CoreError("not-found", "طلب الصداقة غير موجود.");
        const fromUid = request.data.fromUid;
        if (request.data.toUid !== uid)
            throw new CoreError("permission-denied", "لا يمكنك قبول طلب موجّه إلى مستخدم آخر.");
        if (request.data.status === "accepted")
            return { status: "accepted" };
        if (request.data.status !== "pending" || typeof fromUid !== "string" || fromUid === uid) {
            throw new CoreError("failed-precondition", "هذا الطلب لم يعد صالحاً للقبول.");
        }
        const ownPath = `users/${uid}/friends/${fromUid}`;
        const senderPath = `users/${fromUid}/friends/${uid}`;
        const [ownFriend, senderFriend, ownBlock, senderBlock] = await Promise.all([
            tx.get(ownPath), tx.get(senderPath),
            tx.get(`users/${uid}/blockedUsers/${fromUid}`),
            tx.get(`users/${fromUid}/blockedUsers/${uid}`),
        ]);
        if (ownBlock.exists || senderBlock.exists)
            throw new CoreError("permission-denied", "لا يمكن قبول طلب الصداقة بسبب إعدادات الحظر.");
        if ((ownFriend.exists && ownFriend.data.status !== "accepted")
            || (senderFriend.exists && senderFriend.data.status !== "accepted")) {
            throw new CoreError("failed-precondition", "توجد علاقة صداقة غير متسقة؛ لم يتم تغييرها.");
        }
        const now = store.serverTimestamp();
        tx.update(requestPath, { status: "accepted", respondedAt: now, updatedAt: now });
        tx.set(ownPath, { uid: fromUid, status: "accepted", createdAt: now, updatedAt: now });
        tx.set(senderPath, { uid, status: "accepted", createdAt: now, updatedAt: now });
        return { status: "accepted" };
    });
}
async function rejectFriendRequest(store, uidValue, input) {
    const uid = requireUid(uidValue, "معرّف المستخدم غير صالح.");
    const requestId = requireUid(input.requestId, "معرّف طلب الصداقة غير صالح.", 300);
    return store.runTransaction(async (tx) => {
        const path = `friendRequests/${requestId}`;
        const request = await tx.get(path);
        if (!request.exists)
            throw new CoreError("not-found", "طلب الصداقة غير موجود.");
        if (request.data.toUid !== uid)
            throw new CoreError("permission-denied", "لا يمكنك رفض طلب موجّه إلى مستخدم آخر.");
        if (request.data.status === "rejected")
            return { status: "rejected" };
        if (request.data.status !== "pending")
            throw new CoreError("failed-precondition", "هذا الطلب لم يعد قيد الانتظار.");
        const now = store.serverTimestamp();
        tx.update(path, { status: "rejected", respondedAt: now, updatedAt: now });
        return { status: "rejected" };
    });
}
async function removeFriend(store, uidValue, input) {
    const uid = requireUid(uidValue, "معرّف المستخدم غير صالح.");
    const friendUid = requireUid(input.friendUid, "معرّف الصديق غير صالح.");
    if (friendUid === uid)
        throw new CoreError("invalid-argument", "لا يمكن حذف نفسك من قائمة الأصدقاء.");
    const forward = `friendRequests/${friendRequestId(uid, friendUid)}`;
    const reverse = `friendRequests/${friendRequestId(friendUid, uid)}`;
    return store.runTransaction(async (tx) => {
        const ownPath = `users/${uid}/friends/${friendUid}`;
        const otherPath = `users/${friendUid}/friends/${uid}`;
        const [ownFriend, otherFriend, forwardRequest, reverseRequest] = await Promise.all([
            tx.get(ownPath), tx.get(otherPath), tx.get(forward), tx.get(reverse),
        ]);
        if (!ownFriend.exists || !otherFriend.exists
            || ownFriend.data.status !== "accepted" || otherFriend.data.status !== "accepted") {
            throw new CoreError("not-found", "هذه العلاقة ليست صداقة مؤكدة بين الحسابين.");
        }
        tx.delete(ownPath);
        tx.delete(otherPath);
        if (forwardRequest.exists && forwardRequest.data.status === "accepted") {
            tx.update(forward, { status: "removed", updatedAt: store.serverTimestamp() });
        }
        if (reverseRequest.exists && reverseRequest.data.status === "accepted") {
            tx.update(reverse, { status: "removed", updatedAt: store.serverTimestamp() });
        }
        return { status: "removed" };
    });
}
async function createOrGetDirectConversation(store, uidValue, input) {
    const uid = requireUid(uidValue, "معرّف المستخدم غير صالح.");
    const otherUid = requireUid(input.otherUid, "معرّف المستخدم الآخر غير صالح.");
    if (otherUid === uid)
        throw new CoreError("invalid-argument", "لا يمكنك بدء محادثة مع نفسك.");
    const [firstTeacher, secondTeacher] = await Promise.all([
        store.isVerifiedTeacher(uid), store.isVerifiedTeacher(otherUid),
    ]);
    assertSamePrivateChatRole(firstTeacher, secondTeacher);
    const participants = [uid, otherUid].sort();
    const conversationId = store.directConversationId(uid, otherUid);
    await store.runTransaction(async (tx) => {
        const [conversation, ownProfile, otherProfile, ownBlock, otherBlock] = await Promise.all([
            tx.get(`conversations/${conversationId}`),
            tx.get(`publicProfiles/${uid}`), tx.get(`publicProfiles/${otherUid}`),
            tx.get(`users/${uid}/blockedUsers/${otherUid}`),
            tx.get(`users/${otherUid}/blockedUsers/${uid}`),
        ]);
        if (ownBlock.exists || otherBlock.exists)
            throw new CoreError("permission-denied", "لا يمكن بدء محادثة بسبب إعدادات الحظر.");
        if (!ownProfile.exists || !otherProfile.exists) {
            throw new CoreError("not-found", "يجب أن يكون الطرفان قد نشرا ملفيهما في دليل IMI أولاً.");
        }
        if (conversation.exists) {
            const current = conversation.data.participants;
            if (!Array.isArray(current) || current.length !== 2
                || current[0] !== participants[0] || current[1] !== participants[1]) {
                throw new CoreError("failed-precondition", "معرّف المحادثة مرتبط بأعضاء مختلفين.");
            }
            return;
        }
        tx.create(`conversations/${conversationId}`, {
            participants, createdBy: uid,
            createdAt: store.serverTimestamp(), lastMessage: "",
            lastMessageAt: store.serverTimestamp(),
        });
    });
    return { conversationId };
}
async function blockUser(store, uidValue, input) {
    const uid = requireUid(uidValue, "معرّف المستخدم غير صالح.");
    const targetUid = requireUid(input.targetUid, "معرّف المستخدم المستهدف غير صالح.");
    if (uid === targetUid)
        throw new CoreError("invalid-argument", "لا يمكنك حظر حسابك.");
    const profile = await store.getDocument(`publicProfiles/${targetUid}`);
    if (!profile.exists)
        throw new CoreError("not-found", "الحساب غير موجود.");
    const directPath = `conversations/${store.directConversationId(uid, targetUid)}`;
    const forward = `friendRequests/${friendRequestId(uid, targetUid)}`;
    const reverse = `friendRequests/${friendRequestId(targetUid, uid)}`;
    // Commit the block first. Call creation reads both block documents in its own
    // transaction, so calls starting after this commit are rejected. Query active
    // calls only after the block is committed to also catch a call created while
    // the original block request was in flight.
    await store.runTransaction(async (tx) => {
        const paths = [
            `users/${uid}/blockedUsers/${targetUid}`, `users/${uid}/friends/${targetUid}`,
            `users/${targetUid}/friends/${uid}`, forward, reverse, directPath,
        ];
        const snapshots = await Promise.all(paths.map(path => tx.get(path)));
        const byPath = new Map(paths.map((path, index) => [path, snapshots[index]]));
        tx.set(paths[0], { uid: targetUid, blockedAt: store.serverTimestamp() });
        tx.delete(paths[1]);
        tx.delete(paths[2]);
        tx.delete(forward);
        tx.delete(reverse);
        const direct = byPath.get(directPath);
        if (direct.exists)
            tx.update(directPath, { status: "blocked", lastMessage: "", updatedAt: store.serverTimestamp() });
    });
    const [outgoingCalls, incomingCalls] = await Promise.all([
        store.getActiveCalls(uid, targetUid),
        store.getActiveCalls(targetUid, uid),
    ]);
    const callPaths = [...new Set([...outgoingCalls, ...incomingCalls].map(call => `calls/${call.id}`))];
    if (callPaths.length) {
        await store.runTransaction(async (tx) => {
            const snapshots = await Promise.all(callPaths.map(path => tx.get(path)));
            for (let index = 0; index < callPaths.length; index += 1) {
                const path = callPaths[index];
                const call = snapshots[index];
                if (call.exists && (call.data.status === "ringing" || call.data.status === "accepted")) {
                    tx.update(path, {
                        status: "ended", endedBy: uid, endReason: "blocked",
                        endedAt: store.serverTimestamp(), updatedAt: store.serverTimestamp(),
                    });
                }
            }
        });
    }
    return { status: "blocked" };
}
async function unblockUser(store, uidValue, input) {
    const uid = requireUid(uidValue, "معرّف المستخدم غير صالح.");
    const targetUid = requireUid(input.targetUid, "معرّف المستخدم المستهدف غير صالح.");
    if (uid === targetUid)
        throw new CoreError("invalid-argument", "معرّف الحساب غير صالح.");
    await store.runTransaction(async (tx) => {
        const ownPath = `users/${uid}/blockedUsers/${targetUid}`;
        const reversePath = `users/${targetUid}/blockedUsers/${uid}`;
        const directPath = `conversations/${store.directConversationId(uid, targetUid)}`;
        const [own, reverse, direct] = await Promise.all([tx.get(ownPath), tx.get(reversePath), tx.get(directPath)]);
        if (own.exists)
            tx.delete(ownPath);
        if (!reverse.exists && direct.exists && direct.data.status === "blocked") {
            tx.update(directPath, { status: "active", updatedAt: store.serverTimestamp() });
        }
    });
    return { status: "unblocked" };
}
async function createGroupConversation(store, uidValue, input) {
    const uid = requireUid(uidValue, "معرّف المستخدم غير صالح.");
    const name = typeof input.name === "string" ? input.name.trim() : "";
    if (name.length < 2 || name.length > 80)
        throw new CoreError("invalid-argument", "اسم المجموعة يجب أن يكون بين حرفين و80 حرفاً.");
    if (!Array.isArray(input.participantUids) || input.participantUids.length < 2 || input.participantUids.length > 49) {
        throw new CoreError("invalid-argument", "اختر من عضوين إلى 49 عضواً بالإضافة إليك.");
    }
    const participants = [...new Set([uid, ...input.participantUids.map(value => requireUid(value, "معرّف عضو المجموعة غير صالح."))])].sort();
    if (participants.length < 3 || participants.length > 50)
        throw new CoreError("invalid-argument", "المجموعة تتطلب ثلاثة أعضاء على الأقل.");
    const roles = await Promise.all(participants.map(id => store.isVerifiedTeacher(id)));
    if (roles.some(role => role !== roles[0]))
        throw new CoreError("permission-denied", "المجموعات الخاصة بين الأساتذة والتلاميذ غير متاحة.");
    const conversationId = store.newId();
    await store.runTransaction(async (tx) => {
        const paths = participants.flatMap(id => [
            `publicProfiles/${id}`,
            ...(id === uid ? [] : [
                `users/${uid}/friends/${id}`, `users/${id}/friends/${uid}`,
                `users/${uid}/blockedUsers/${id}`, `users/${id}/blockedUsers/${uid}`,
            ]),
        ]);
        const snapshots = await Promise.all(paths.map(path => tx.get(path)));
        const byPath = new Map(paths.map((path, index) => [path, snapshots[index]]));
        for (const id of participants) {
            if (!byPath.get(`publicProfiles/${id}`)?.exists)
                throw new CoreError("not-found", "تعذر العثور على ملف أحد أعضاء المجموعة.");
            if (id !== uid) {
                const a = byPath.get(`users/${uid}/friends/${id}`), b = byPath.get(`users/${id}/friends/${uid}`);
                if (!a?.exists || !b?.exists || a.data.status !== "accepted" || b.data.status !== "accepted") {
                    throw new CoreError("failed-precondition", "يجب أن تكون صديقاً مؤكداً لكل عضو في المجموعة.");
                }
                if (byPath.get(`users/${uid}/blockedUsers/${id}`)?.exists || byPath.get(`users/${id}/blockedUsers/${uid}`)?.exists) {
                    throw new CoreError("permission-denied", "لا يمكن إضافة عضو بسبب إعدادات الحظر.");
                }
            }
        }
        const now = store.serverTimestamp();
        tx.create(`conversations/${conversationId}`, {
            type: "group", name, ownerUid: uid, admins: [uid], participants,
            createdBy: uid, createdAt: now, updatedAt: now, lastMessage: "", lastMessageAt: now,
        });
    });
    return { conversationId, participantCount: participants.length };
}
async function addGroupParticipants(store, uidValue, input) {
    const uid = requireUid(uidValue, "معرّف المستخدم غير صالح.");
    const conversationId = requireUid(input.conversationId, "معرّف المجموعة غير صالح.");
    if (!Array.isArray(input.participantUids) || input.participantUids.length < 1 || input.participantUids.length > 20) {
        throw new CoreError("invalid-argument", "عدد الأعضاء غير صالح.");
    }
    const additions = [...new Set(input.participantUids.map(value => requireUid(value, "معرّف عضو المجموعة غير صالح.")))];
    const conversationPath = `conversations/${conversationId}`;
    const current = await store.getDocument(conversationPath);
    if (!current.exists || current.data.type !== "group")
        throw new CoreError("not-found", "المجموعة غير موجودة.");
    const members = current.data.participants;
    const admins = current.data.admins;
    if (!Array.isArray(members) || !members.every(value => typeof value === "string") ||
        new Set(members).size !== members.length || !Array.isArray(admins) || !admins.includes(uid)) {
        throw new CoreError("permission-denied", "مشرفو المجموعة فقط يمكنهم إضافة أعضاء.");
    }
    const fresh = additions.filter(id => !members.includes(id));
    if (!fresh.length)
        return { participantCount: members.length };
    if (members.length + fresh.length > 50)
        throw new CoreError("resource-exhausted", "الحد الأقصى للمجموعة 50 عضواً.");
    const roles = await Promise.all([...members, ...fresh].map(id => store.isVerifiedTeacher(id)));
    if (roles.some(role => role !== roles[0]))
        throw new CoreError("permission-denied", "المجموعات الخاصة بين الأساتذة والتلاميذ غير متاحة.");
    await store.runTransaction(async (tx) => {
        const paths = [
            conversationPath,
            ...fresh.flatMap(id => [
                `publicProfiles/${id}`, `users/${uid}/friends/${id}`, `users/${id}/friends/${uid}`,
                `users/${uid}/blockedUsers/${id}`, `users/${id}/blockedUsers/${uid}`,
            ]),
        ];
        const snapshots = await Promise.all(paths.map(path => tx.get(path)));
        const byPath = new Map(paths.map((path, index) => [path, snapshots[index]]));
        const latest = byPath.get(conversationPath);
        if (!latest.exists || latest.data.type !== "group")
            throw new CoreError("not-found", "المجموعة غير موجودة.");
        const latestMembers = latest.data.participants, latestAdmins = latest.data.admins;
        if (!Array.isArray(latestAdmins) || !latestAdmins.includes(uid))
            throw new CoreError("permission-denied", "مشرفو المجموعة فقط يمكنهم إضافة أعضاء.");
        if (!Array.isArray(latestMembers) || latestMembers.length !== members.length ||
            [...latestMembers].sort().some((id, index) => id !== [...members].sort()[index])) {
            throw new CoreError("failed-precondition", "تغيرت عضوية المجموعة أثناء العملية؛ أعد المحاولة.");
        }
        for (const id of fresh) {
            if (!byPath.get(`publicProfiles/${id}`)?.exists)
                throw new CoreError("not-found", "تعذر العثور على ملف أحد الأعضاء.");
            const a = byPath.get(`users/${uid}/friends/${id}`), b = byPath.get(`users/${id}/friends/${uid}`);
            if (!a?.exists || !b?.exists || a.data.status !== "accepted" || b.data.status !== "accepted") {
                throw new CoreError("failed-precondition", "يجب أن تكون صديقاً مؤكداً لكل عضو جديد.");
            }
            if (byPath.get(`users/${uid}/blockedUsers/${id}`)?.exists || byPath.get(`users/${id}/blockedUsers/${uid}`)?.exists) {
                throw new CoreError("permission-denied", "لا يمكن إضافة عضو بسبب إعدادات الحظر.");
            }
        }
        tx.update(conversationPath, { participants: [...members, ...fresh].sort(), updatedAt: store.serverTimestamp() });
    });
    return { participantCount: members.length + fresh.length };
}
async function cancelFriendRequest(store, uidValue, input) {
    const uid = requireUid(uidValue, "معرّف المستخدم غير صالح.");
    const requestId = requireUid(input.requestId, "معرّف طلب الصداقة غير صالح.", 300);
    return store.runTransaction(async (tx) => {
        const path = `friendRequests/${requestId}`;
        const request = await tx.get(path);
        if (!request.exists)
            throw new CoreError("not-found", "طلب الصداقة غير موجود.");
        if (request.data.fromUid !== uid) {
            throw new CoreError("permission-denied", "يمكن للمرسل فقط إلغاء طلب الصداقة الصادر.");
        }
        if (request.data.status === "cancelled")
            return { status: "cancelled" };
        if (request.data.status !== "pending") {
            throw new CoreError("failed-precondition", "هذا الطلب لم يعد قيد الانتظار.");
        }
        tx.update(path, { status: "cancelled", updatedAt: store.serverTimestamp() });
        return { status: "cancelled" };
    });
}
async function removeGroupParticipant(store, uidValue, input) {
    const uid = requireUid(uidValue, "معرّف المستخدم غير صالح.");
    const conversationId = requireUid(input.conversationId, "معرّف المجموعة غير صالح.");
    const targetUid = input.targetUid === undefined
        ? uid
        : requireUid(input.targetUid, "معرّف عضو المجموعة غير صالح.");
    const conversationPath = `conversations/${conversationId}`;
    return store.runTransaction(async (tx) => {
        const snap = await tx.get(conversationPath);
        if (!snap.exists || snap.data.type !== "group") {
            throw new CoreError("not-found", "المجموعة غير موجودة.");
        }
        const members = Array.isArray(snap.data.participants)
            ? snap.data.participants.filter((m) => typeof m === "string")
            : [];
        const admins = Array.isArray(snap.data.admins)
            ? snap.data.admins.filter((a) => typeof a === "string")
            : [];
        if (!members.includes(uid)) {
            throw new CoreError("permission-denied", "لست عضواً في هذه المجموعة.");
        }
        if (!members.includes(targetUid)) {
            throw new CoreError("not-found", "العضو غير موجود في هذه المجموعة.");
        }
        if (targetUid !== uid && !admins.includes(uid)) {
            throw new CoreError("permission-denied", "مشرفو المجموعة فقط يمكنهم إزالة أعضاء آخرين.");
        }
        const remaining = members.filter(m => m !== targetUid);
        if (remaining.length === 0) {
            tx.delete(conversationPath);
            return { conversationId, participantCount: 0, removedUid: targetUid };
        }
        const remainingAdmins = admins.filter(a => a !== targetUid);
        const nextAdmins = remainingAdmins.length > 0 ? remainingAdmins : [remaining[0]];
        const currentOwner = typeof snap.data.ownerUid === "string" ? snap.data.ownerUid : "";
        const nextOwner = currentOwner && remaining.includes(currentOwner) ? currentOwner : nextAdmins[0];
        tx.update(conversationPath, {
            participants: remaining,
            admins: nextAdmins,
            ownerUid: nextOwner,
            updatedAt: store.serverTimestamp(),
        });
        return { conversationId, participantCount: remaining.length, removedUid: targetUid };
    });
}
