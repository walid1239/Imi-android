package com.walid.chat.data.repository

import android.content.Context
import android.net.Uri
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.gson.Gson
import com.walid.chat.R
import com.walid.chat.core.InputSanitizer
import com.walid.chat.core.OperationType
import com.walid.chat.core.handleFirestoreError
import com.walid.chat.data.model.Chat
import com.walid.chat.data.model.ChatMessage
import com.walid.chat.data.model.ConversationSignals
import com.walid.chat.data.model.PublicProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.text.DateFormat
import java.util.Date

class FirebaseChatRepository(
    private val auth: FirebaseAuth,
    private val firestore: FirebaseFirestore,
    private val apiClient: ImiApiClient = ImiApiClient()
) : ChatRepository {
    private val gson = Gson()

    override suspend fun getChats(): Result<List<Chat>> = runCatching {
        val uid = requireUid()
        val snapshot = firestore.collection("conversations")
            .whereArrayContains("participants", uid)
            .orderBy("lastMessageAt", Query.Direction.DESCENDING)
            .get()
            .await()

        snapshot.documents.map { document ->
            mapChatDocument(document, uid)
        }
    }

    override fun observeChats(): Flow<Result<List<Chat>>> = callbackFlow {
        var registration: ListenerRegistration? = null
        try {
            val uid = requireUid()
            registration = firestore.collection("conversations")
                .whereArrayContains("participants", uid)
                .orderBy("lastMessageAt", Query.Direction.DESCENDING)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        handleFirestoreError(error, OperationType.LIST, "conversations")
                        trySend(Result.failure(error))
                    } else if (snapshot != null) {
                        launch {
                            val chats = snapshot.documents.map { doc ->
                                mapChatDocument(doc, uid)
                            }
                            trySend(Result.success(chats))
                        }
                    }
                }
        } catch (e: CancellationException) {
            throw e
        } catch (error: Exception) {
            trySend(Result.failure(error))
        }
        awaitClose { registration?.remove() }
    }

    private suspend fun mapChatDocument(document: com.google.firebase.firestore.DocumentSnapshot, uid: String): Chat {
        val type = document.getString("type") ?: "direct"
        val members = (document.get("participants") as? List<*>)?.filterIsInstance<String>().orEmpty()
        val admins = (document.get("admins") as? List<*>)?.filterIsInstance<String>().orEmpty()
        val otherUid = if (type == "direct") members.firstOrNull { it != uid } else null
        val profile = otherUid?.let {
            runCatching { firestore.collection("publicProfiles").document(it).get().await() }.getOrNull()
        }
        val lastAt = document.getTimestamp("lastMessageAt")
        val lastAtMillis = lastAt?.toDate()?.time ?: 0L
        val formattedTime = if (lastAtMillis > 0L) {
            DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(lastAtMillis))
        } else {
            ""
        }
        val title = when {
            type == "group" -> (document.getString("name") ?: document.getString("title"))?.takeIf { it.isNotBlank() } ?: "مجموعة"
            else -> profile?.getString("displayName")?.takeIf { it.isNotBlank() }
                ?: document.getString("title")?.takeIf { it.isNotBlank() }
                ?: otherUid?.take(8)?.let { "مستخدم $it" }
                ?: "محادثة"
        }
        return Chat(
            id = document.id,
            title = title,
            lastMessage = document.getString("lastMessage") ?: "",
            timestamp = formattedTime,
            unreadCount = 0,
            type = type,
            participants = members,
            admins = admins,
            otherUid = otherUid,
            otherPhotoPath = profile?.getString("photoPath"),
            lastMessageAtMillis = lastAtMillis
        )
    }

    override fun observeMessages(chatId: String): Flow<Result<List<ChatMessage>>> = callbackFlow {
        if (!InputSanitizer.isSafeDocumentId(chatId)) {
            trySend(Result.failure(IllegalArgumentException("معرّف المحادثة غير صالح")))
            close()
            return@callbackFlow
        }

        var registration: ListenerRegistration? = null
        try {
            requireUid()
            registration = firestore.collection("conversations")
                .document(chatId)
                .collection("messages")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .orderBy(FieldPath.documentId(), Query.Direction.DESCENDING)
                .limit(50)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        handleFirestoreError(error, OperationType.LIST, "conversations/$chatId/messages")
                        trySend(Result.failure(error))
                    } else if (snapshot != null) {
                        val messages = snapshot.documents.map { document ->
                            val createdAt = document.getTimestamp("createdAt")
                            val millis = createdAt?.toDate()?.time
                            val timeLabel = if (millis != null) {
                                DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(millis))
                            } else {
                                ""
                            }
                            ChatMessage(
                                id = document.id,
                                senderUid = document.getString("senderUid") ?: "",
                                type = document.getString("type") ?: "text",
                                text = document.getString("text") ?: "",
                                timestamp = timeLabel,
                                mediaPath = document.getString("mediaPath"),
                                contentType = document.getString("contentType"),
                                fileName = document.getString("fileName"),
                                createdAt = createdAt,
                                status = com.walid.chat.data.model.MessageDeliveryStatus.SENT,
                                clientMessageId = document.getString("clientMessageId"),
                                replyToId = document.getString("replyToId"),
                                replyToText = document.getString("replyToText"),
                                replyToSender = document.getString("replyToSender")
                            )
                        }.reversed()
                        trySend(Result.success(messages))
                    }
                }
        } catch (e: CancellationException) {
            throw e
        } catch (error: Exception) {
            trySend(Result.failure(error))
            close()
        }
        awaitClose { registration?.remove() }
    }

    override fun observeConversationSignals(chatId: String, otherUid: String?): Flow<ConversationSignals> = callbackFlow {
        if (!InputSanitizer.isSafeDocumentId(chatId) || otherUid.isNullOrBlank() || !InputSanitizer.isSafeDocumentId(otherUid)) {
            trySend(ConversationSignals())
            close()
            return@callbackFlow
        }
        var current = ConversationSignals()
        var typingReg: ListenerRegistration? = null
        var deliveryReg: ListenerRegistration? = null
        var readReg: ListenerRegistration? = null
        var presenceReg: ListenerRegistration? = null

        try {
            requireUid()
            val convRef = firestore.collection("conversations").document(chatId)
            typingReg = convRef.collection("typing").document(otherUid)
                .addSnapshotListener { snapshot, _ ->
                    if (snapshot != null && snapshot.exists()) {
                        val updatedMs = snapshot.getTimestamp("updatedAt")?.toDate()?.time ?: 0L
                        val freshTyping = snapshot.getBoolean("isTyping") == true &&
                            (updatedMs == 0L || System.currentTimeMillis() - updatedMs < 15_000L)
                        current = current.copy(otherTyping = freshTyping)
                        trySend(current)
                    }
                }
            deliveryReg = convRef.collection("deliveryReceipts").document(otherUid)
                .addSnapshotListener { snapshot, _ ->
                    if (snapshot != null && snapshot.exists()) {
                        val deliveredMs = snapshot.getTimestamp("lastDeliveredAt")?.toDate()?.time
                        current = current.copy(otherDeliveredAtMillis = deliveredMs)
                        trySend(current)
                    }
                }
            readReg = convRef.collection("readReceipts").document(otherUid)
                .addSnapshotListener { snapshot, _ ->
                    if (snapshot != null && snapshot.exists()) {
                        val readMs = snapshot.getTimestamp("lastReadAt")?.toDate()?.time
                        current = current.copy(otherReadAtMillis = readMs)
                        trySend(current)
                    }
                }
            presenceReg = convRef.collection("presence").document(otherUid)
                .addSnapshotListener { snapshot, _ ->
                    if (snapshot != null && snapshot.exists()) {
                        val online = snapshot.getBoolean("isOnline") == true
                        val lastSeen = snapshot.getTimestamp("lastSeenAt")?.toDate()?.time
                        current = current.copy(
                            otherOnline = online,
                            otherLastSeenMillis = lastSeen
                        )
                        trySend(current)
                    }
                }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            trySend(ConversationSignals())
        }

        awaitClose {
            typingReg?.remove()
            deliveryReg?.remove()
            readReg?.remove()
            presenceReg?.remove()
        }
    }

    override suspend fun loadOlderMessages(chatId: String, before: ChatMessage): Result<List<ChatMessage>> = runCatching {
        requireUid()
        require(InputSanitizer.isSafeDocumentId(chatId)) { "معرّف المحادثة غير صالح" }
        val createdAt = before.createdAt ?: return@runCatching emptyList()
        val snapshot = firestore.collection("conversations")
            .document(chatId)
            .collection("messages")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .orderBy(FieldPath.documentId(), Query.Direction.DESCENDING)
            .startAfter(createdAt, before.id)
            .limit(30)
            .get()
            .await()

        snapshot.documents.map { document ->
            val ts = document.getTimestamp("createdAt")
            val millis = ts?.toDate()?.time
            val timeLabel = if (millis != null) {
                DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(millis))
            } else {
                ""
            }
            ChatMessage(
                id = document.id,
                senderUid = document.getString("senderUid") ?: "",
                type = document.getString("type") ?: "text",
                text = document.getString("text") ?: "",
                timestamp = timeLabel,
                mediaPath = document.getString("mediaPath"),
                contentType = document.getString("contentType"),
                fileName = document.getString("fileName"),
                createdAt = ts,
                status = com.walid.chat.data.model.MessageDeliveryStatus.SENT,
                clientMessageId = document.getString("clientMessageId"),
                replyToId = document.getString("replyToId"),
                replyToText = document.getString("replyToText"),
                replyToSender = document.getString("replyToSender")
            )
        }.reversed()
    }

    override suspend fun sendMessage(chatId: String, text: String): Result<Unit> =
        sendMessageWithClientTracking(
            chatId = chatId,
            text = text,
            clientMessageId = java.util.UUID.randomUUID().toString()
        )

    override suspend fun sendMessageWithClientTracking(
        chatId: String,
        text: String,
        clientMessageId: String,
        replyToId: String?,
        replyToText: String?,
        replyToSender: String?,
        expectedSenderUid: String?
    ): Result<Unit> = runCatching {
        val uid = requireUid()
        require(expectedSenderUid.isNullOrBlank() || expectedSenderUid == uid) {
            "تغير الحساب أثناء مزامنة الرسالة؛ أعد المحاولة من الحساب الأصلي."
        }
        val cleanText = text.trim()
        require(cleanText.isNotBlank()) { "لا يمكن إرسال رسالة فارغة" }
        require(cleanText.length <= 1000) { "الرسالة طويلة جداً (الحد الأقصى 1000 حرف)" }
        require(InputSanitizer.isSafeDocumentId(chatId)) { "معرّف المحادثة غير صالح" }

        val cleanClientMessageId = clientMessageId.trim()
        require(InputSanitizer.isSafeDocumentId(cleanClientMessageId)) { "معرّف الرسالة غير صالح" }
        val conversationRef = firestore.collection("conversations").document(chatId)
        val messageRef = conversationRef.collection("messages").document(cleanClientMessageId)
        val existingMessage = messageRef.get().await()
        if (existingMessage.exists()) {
            require(existingMessage.getString("senderUid") == uid &&
                existingMessage.getString("text") == cleanText &&
                existingMessage.getString("clientMessageId") == cleanClientMessageId
            ) { "معرّف الرسالة مستخدم مسبقاً لمحتوى مختلف" }
            return@runCatching
        }

        val messageData = mapOf<String, Any>(
            "senderUid" to uid,
            "type" to "text",
            "text" to cleanText,
            "clientMessageId" to cleanClientMessageId,
            "createdAt" to FieldValue.serverTimestamp()
        )

        firestore.runBatch { batch ->
            batch.set(messageRef, messageData)
            batch.update(conversationRef, mapOf(
                "lastMessage" to cleanText,
                "lastMessageId" to messageRef.id,
                "lastMessageAt" to FieldValue.serverTimestamp(),
                "lastSenderUid" to uid
            ))
        }.await()

        // Fire-and-forget semantics: a push outage must never turn a stored message into a failed send.
        dispatchChatPush(uid, chatId, cleanClientMessageId)
    }

    private suspend fun dispatchChatPush(uid: String, chatId: String, messageId: String) {
        if (!ImiApiClient.NOTIFICATIONS_DISPATCH_SUPPORTED || !apiClient.isConfigured()) return
        if (auth.currentUser?.uid != uid) return
        try {
            apiClient.postWithTokenRefresh(
                path = "/api/v1/notifications/push",
                payloadJson = gson.toJson(mapOf("chatId" to chatId, "messageId" to messageId))
            ) { forceRefresh ->
                auth.currentUser
                    ?.takeIf { it.uid == uid }
                    ?.getIdToken(forceRefresh)
                    ?.await()
                    ?.token
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // The message is already persisted; push delivery can fail independently.
        }
    }

    override suspend fun sendMediaMessage(
        chatId: String,
        uri: Uri,
        contentType: String,
        fileName: String,
        sizeBytes: Long,
        caption: String
    ): Result<Unit> = Result.failure(
        UnsupportedOperationException("إرسال المرفقات والوسائط عبر التخزين السحابي غير متاح حالياً.")
    )

    override suspend fun updatePresence(chatId: String, online: Boolean): Result<Unit> = runCatching {
        val uid = requireUid()
        if (!InputSanitizer.isSafeDocumentId(chatId)) return@runCatching
        val presenceRef = firestore.collection("conversations")
            .document(chatId)
            .collection("presence")
            .document(uid)
        val existing = runCatching { presenceRef.get().await() }.getOrNull()
        if (existing == null || !existing.exists()) {
            if (!online) return@runCatching
        } else {
            val lastUpdatedMs = existing.getTimestamp("updatedAt")?.toDate()?.time ?: 0L
            if (lastUpdatedMs > 0L && (System.currentTimeMillis() - lastUpdatedMs) < 31_000L) {
                return@runCatching
            }
        }
        val now = FieldValue.serverTimestamp()
        presenceRef.set(
            mapOf(
                "uid" to uid,
                "isOnline" to online,
                "lastSeenAt" to now,
                "updatedAt" to now
            )
        ).await()
    }

    override suspend fun markMessageDelivered(chatId: String, messageId: String): Result<Unit> = runCatching {
        val uid = requireUid()
        if (!InputSanitizer.isSafeDocumentId(chatId) || !InputSanitizer.isSafeDocumentId(messageId)) return@runCatching
        firestore.collection("conversations")
            .document(chatId)
            .collection("deliveryReceipts")
            .document(uid)
            .set(
                mapOf(
                    "uid" to uid,
                    "lastDeliveredAt" to FieldValue.serverTimestamp(),
                    "lastDeliveredMessageId" to messageId
                )
            ).await()
    }

    override suspend fun markConversationRead(chatId: String, messageId: String): Result<Unit> = runCatching {
        val uid = requireUid()
        if (!InputSanitizer.isSafeDocumentId(chatId) || !InputSanitizer.isSafeDocumentId(messageId)) return@runCatching
        firestore.collection("conversations")
            .document(chatId)
            .collection("readReceipts")
            .document(uid)
            .set(
                mapOf(
                    "uid" to uid,
                    "lastReadAt" to FieldValue.serverTimestamp(),
                    "lastReadMessageId" to messageId
                )
            ).await()
    }

    override suspend fun getMediaDownloadUrl(storagePath: String): Result<String> = runCatching {
        val clean = storagePath.trim()
        if (clean.isBlank()) return@runCatching ""
        if (InputSanitizer.isAllowedExternalHttpsUrl(clean)) {
            clean
        } else {
            throw UnsupportedOperationException("عرض مرفقات التخزين السحابي غير متاح حالياً.")
        }
    }

    override suspend fun setTyping(chatId: String, typing: Boolean): Result<Unit> = runCatching {
        val uid = requireUid()
        if (!InputSanitizer.isSafeDocumentId(chatId)) return@runCatching
        firestore.collection("conversations")
            .document(chatId)
            .collection("typing")
            .document(uid)
            .set(
                mapOf(
                    "uid" to uid,
                    "isTyping" to typing,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
    }

    override suspend fun addGroupParticipants(chatId: String, uids: List<String>): Result<Unit> = runCatching {
        requireUid()
        require(InputSanitizer.isSafeDocumentId(chatId)) { "معرّف المحادثة غير صالح" }
        val cleanUids = uids.map { it.trim() }.filter { InputSanitizer.isSafeDocumentId(it) }.distinct()
        require(cleanUids.isNotEmpty()) { "اختر مشاركاً واحداً على الأقل" }
        apiClient.postWithTokenRefresh(
            path = "/api/v1/conversations/groups/members",
            payloadJson = gson.toJson(
                mapOf(
                    "conversationId" to chatId,
                    "participantUids" to cleanUids
                )
            ),
            fetchToken = { force -> fetchIdToken(force) }
        )
        Unit
    }

    override suspend fun createGroupConversation(title: String, participantUids: List<String>): Result<String> = runCatching {
        val uid = requireUid()
        val cleanTitle = title.trim()
        require(cleanTitle.length >= 2) { "اكتب اسم المجموعة (حرفين على الأقل)" }
        val cleanUids = participantUids
            .map { it.trim() }
            .filter { InputSanitizer.isSafeDocumentId(it) && it != uid }
            .distinct()
        require(cleanUids.size >= 2) { "اختر مشاركين اثنين على الأقل لإنشاء المجموعة." }
        val data = apiClient.postWithTokenRefresh(
            path = "/api/v1/conversations/groups",
            payloadJson = gson.toJson(
                mapOf(
                    "name" to cleanTitle,
                    "participantUids" to cleanUids
                )
            ),
            fetchToken = { force -> fetchIdToken(force) }
        )
        data.get("conversationId")?.takeIf { !it.isJsonNull }?.asString
            ?.takeIf { it.isNotBlank() }
            ?: error("لم يُرجع الخادم معرّف المجموعة")
    }

    suspend fun searchPublicProfiles(query: String): Result<List<PublicProfile>> = runCatching {
        val uid = requireUid()
        val term = query.trim()
        require(term.length >= 2) { "اكتب حرفين على الأقل للبحث" }
        firestore.collection("publicProfiles")
            .orderBy("displayName")
            .startAt(term)
            .endAt(term + "\uf8ff")
            .limit(20)
            .get()
            .await()
            .documents
            .filter { it.id != uid }
            .mapNotNull { doc ->
                val name = doc.getString("displayName")?.trim().orEmpty()
                if (name.isBlank()) null else PublicProfile(
                    uid = doc.id,
                    displayName = name,
                    photoPath = doc.getString("photoPath"),
                    city = doc.getString("city")
                )
            }
    }

    suspend fun createDirectConversation(otherUid: String): Result<String> = runCatching {
        val uid = requireUid()
        require(InputSanitizer.isSafeDocumentId(otherUid) && otherUid != uid) { "المستخدم الآخر غير صالح" }

        val data = apiClient.postWithTokenRefresh(
            path = "/api/v1/conversations/direct",
            payloadJson = com.google.gson.Gson().toJson(mapOf("otherUid" to otherUid)),
            fetchToken = { forceRefresh ->
                auth.currentUser?.takeIf { !it.isAnonymous }?.getIdToken(forceRefresh)?.await()?.token
            }
        )
        val conversationId = data.get("conversationId")?.asString.orEmpty()
            .takeIf { it.isNotBlank() }
            ?: error("لم يُرجع الخادم معرّف المحادثة")
        require(conversationId.isNotBlank()) { "معرّف المحادثة فارغ" }
        conversationId
    }

    private suspend fun fetchIdToken(forceRefresh: Boolean): String? {
        requireUid()
        return auth.currentUser?.takeIf { !it.isAnonymous }?.getIdToken(forceRefresh)?.await()?.token
    }

    private fun requireUid(): String {
        val user = auth.currentUser ?: error("الجلسة السحابية غير متاحة؛ أعد تسجيل الدخول")
        if (user.isAnonymous) {
            auth.signOut()
            error("الجلسات المجهولة مرفوضة؛ أعد تسجيل الدخول بالبريد الإلكتروني وكلمة المرور.")
        }
        return user.uid
    }
}

object FirebaseChatRepositoryFactory {
    fun create(context: Context): FirebaseChatRepository {
        val appContext = context.applicationContext
        check(FirebaseApp.getApps(appContext).isNotEmpty()) {
            "Firebase غير مهيأ. أضف google-services.json لتطبيق com.walid.chat."
        }
        return FirebaseChatRepository(
            FirebaseAuth.getInstance(),
            com.walid.chat.core.FirestoreProvider.get(appContext)
        )
    }
}
