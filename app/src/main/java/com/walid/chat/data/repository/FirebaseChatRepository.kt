package com.walid.chat.data.repository

import android.content.Context
import android.net.Uri
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.walid.chat.core.InputSanitizer
import com.walid.chat.core.OperationType
import com.walid.chat.core.PhoneDirectoryPreferences
import com.walid.chat.core.PrivacyPreferences
import com.walid.chat.core.ProfileSearchMatcher
import com.walid.chat.core.crypto.ImiE2eeEngine
import com.walid.chat.core.handleFirestoreError
import com.walid.chat.core.isOfflineFirestoreException
import com.walid.chat.data.local.CachedChatEntity
import com.walid.chat.data.local.CachedMessageEntity
import com.walid.chat.data.local.CachedProfileEntity
import com.walid.chat.data.local.ChatDao
import com.walid.chat.data.local.ImiChatDatabase
import com.walid.chat.data.model.Chat
import com.walid.chat.data.model.ChatMessage
import com.walid.chat.data.model.ConversationSignals
import com.walid.chat.data.model.GroupKeyEnvelope
import com.walid.chat.data.model.MessageDeliveryStatus
import com.walid.chat.data.model.PublicProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.IOException
import java.text.DateFormat
import java.util.Date

class FirebaseChatRepository(
    private val auth: FirebaseAuth,
    private val firestore: FirebaseFirestore,
    private val apiClient: ImiApiClient = ImiApiClient(),
    private val profileCache: PublicProfileCache = SharedPublicProfileCache.instance,
    private val chatDao: ChatDao? = null,
    private val appContext: Context? = runCatching { firestore.app.applicationContext }.getOrNull(),
    private val uploadHttpClient: OkHttpClient = OkHttpClient(),
    private val currentUidProvider: () -> String? = { auth.currentUser?.takeIf { !it.isAnonymous }?.uid },
    private val idTokenProvider: suspend () -> String? = {
        auth.currentUser?.takeIf { !it.isAnonymous }?.getIdToken(false)?.await()?.token
    }
) : ChatRepository {
    private val gson = Gson()
    private val autoDeliveredMessageIds = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())

    override suspend fun getChats(): Result<List<Chat>> = runCatching {
        val uid = requireUid()
        val snapshot = firestore.collection("conversations")
            .whereArrayContains("participants", uid)
            .orderBy("lastMessageAt", Query.Direction.DESCENDING)
            .get()
            .await()

        mapChatDocuments(snapshot.documents, uid).also { chats ->
            chatDao?.let { dao -> runCatching { dao.replaceChats(chats.map(CachedChatEntity::fromDomain)) } }
        }
    }

    override fun observeChats(): Flow<Result<List<Chat>>> = callbackFlow {
        val uid = auth.currentUser?.takeIf { !it.isAnonymous }?.uid
        if (uid.isNullOrBlank()) {
            val cached = chatDao?.let { dao ->
                runCatching { dao.getChats().map(CachedChatEntity::toDomain) }.getOrDefault(emptyList())
            }.orEmpty()
            trySend(Result.success(cached))
            awaitClose { }
            return@callbackFlow
        }
        var registration: ListenerRegistration? = null
        try {
            chatDao?.let { dao ->
                launch {
                    val cached = runCatching { dao.getChats().map(CachedChatEntity::toDomain) }.getOrDefault(emptyList())
                    if (cached.isNotEmpty()) {
                        trySend(Result.success(cached))
                    }
                }
            }
            registration = firestore.collection("conversations")
                .whereArrayContains("participants", uid)
                .orderBy("lastMessageAt", Query.Direction.DESCENDING)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        handleFirestoreError(error, OperationType.LIST, "conversations")
                        launch {
                            val cached = chatDao?.let { dao ->
                                runCatching { dao.getChats().map(CachedChatEntity::toDomain) }.getOrDefault(emptyList())
                            }.orEmpty()
                            if (cached.isNotEmpty()) {
                                trySend(Result.success(cached))
                            } else {
                                trySend(Result.failure(error))
                            }
                        }
                    } else if (snapshot != null) {
                        launch {
                            val chats = mapChatDocuments(snapshot.documents, uid)
                            chatDao?.let { dao ->
                                runCatching { dao.replaceChats(chats.map(CachedChatEntity::fromDomain)) }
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

    private suspend fun mapChatDocuments(
        documents: List<com.google.firebase.firestore.DocumentSnapshot>,
        uid: String
    ): List<Chat> {
        if (documents.isEmpty()) return emptyList()
        val directPeerUids = documents.mapNotNull { doc ->
            val type = doc.getString("type") ?: "direct"
            if (type == "direct") {
                val members = (doc.get("participants") as? List<*>)?.filterIsInstance<String>().orEmpty()
                members.firstOrNull { it != uid }
            } else {
                null
            }
        }.distinct()

        val profilesByUid = profileCache.getMany(directPeerUids) { peerUid ->
            fetchPublicProfileFromStore(peerUid)
        }
        chatDao?.let { dao ->
            if (profilesByUid.isNotEmpty()) {
                runCatching {
                    dao.upsertProfiles(profilesByUid.values.map { CachedProfileEntity.fromDomain(it) })
                }
            }
        }

        val lastReadByChat = coroutineScope {
            documents.associate { doc ->
                doc.id to async {
                    runCatching {
                        val snap = firestore.collection("conversations").document(doc.id)
                            .collection("readReceipts").document(uid)
                            .get().await()
                        snap.getTimestamp("lastReadAt")?.toDate()?.time ?: 0L
                    }.getOrDefault(0L)
                }
            }.mapValues { it.value.await() }
        }

        return documents.map { document ->
            val type = document.getString("type") ?: "direct"
            val members = (document.get("participants") as? List<*>)?.filterIsInstance<String>().orEmpty()
            val admins = (document.get("admins") as? List<*>)?.filterIsInstance<String>().orEmpty()
            val otherUid = if (type == "direct") members.firstOrNull { it != uid } else null
            val profile = otherUid?.let { profilesByUid[it] }
            val lastAt = document.getTimestamp("lastMessageAt")
            val lastAtMillis = lastAt?.toDate()?.time ?: 0L
            val lastSenderUid = document.getString("lastSenderUid").orEmpty()
            val lastMessageId = document.getString("lastMessageId").orEmpty()
            val lastReadMillis = lastReadByChat[document.id] ?: 0L
            val hasUnread = lastSenderUid.isNotBlank() && lastSenderUid != uid && lastAtMillis > lastReadMillis
            if (hasUnread && lastMessageId.isNotBlank() && autoDeliveredMessageIds.add("${document.id}:$lastMessageId")) {
                val targetChatId = document.id
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO).launch {
                    runCatching { markMessageDelivered(targetChatId, lastMessageId) }
                }
            }
            val unreadCount = if (!hasUnread) {
                0
            } else {
                val cachedUnread = chatDao?.let { dao ->
                    runCatching {
                        dao.getMessages(document.id).count { msg ->
                            val msgMs = msg.createdAtMillis
                            msg.senderUid != uid && msgMs > lastReadMillis
                        }
                    }.getOrDefault(0)
                } ?: 0
                cachedUnread.coerceAtLeast(1)
            }
            val formattedTime = if (lastAtMillis > 0L) {
                DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(lastAtMillis))
            } else {
                ""
            }
            val title = when {
                type == "group" -> (document.getString("name") ?: document.getString("title"))
                    ?.takeIf { it.isNotBlank() }.orEmpty()
                else -> profile?.displayName?.takeIf { it.isNotBlank() }
                    ?: document.getString("title")?.takeIf { it.isNotBlank() }
                    ?: otherUid?.take(8)
                    ?: ""
            }
            Chat(
                id = document.id,
                title = title,
                lastMessage = document.getString("lastMessage") ?: "",
                timestamp = formattedTime,
                unreadCount = unreadCount,
                type = type,
                participants = members,
                admins = admins,
                otherUid = otherUid,
                otherPhotoPath = profile?.photoPath,
                lastMessageAtMillis = lastAtMillis,
                keyEpoch = (document.getLong("keyEpoch")?.toInt() ?: 1).coerceAtLeast(1)
            )
        }
    }

    private suspend fun fetchPublicProfileFromStore(targetUid: String): PublicProfile? {
        if (targetUid.isBlank()) return null
        val ref = firestore.collection("publicProfiles").document(targetUid)
        val snap = try {
            ref.get().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isOfflineFirestoreException(e)) {
                runCatching { ref.get(Source.CACHE).await() }.getOrNull()
            } else {
                null
            }
        }
        if (snap == null || !snap.exists()) {
            return chatDao?.let { dao -> runCatching { dao.getProfile(targetUid)?.toDomain() }.getOrNull() }
        }

        val name = snap.getString("displayName")?.trim().orEmpty()
        return if (name.isBlank()) {
            null
        } else {
            PublicProfile(
                uid = targetUid,
                displayName = name,
                photoPath = snap.getString("photoPath"),
                city = snap.getString("city"),
                username = snap.getString("username")?.takeIf { it.isNotBlank() },
                followersCount = (snap.getLong("followersCount") ?: 0L).toInt().coerceAtLeast(0)
            )
        }
    }

    override fun observeMessages(chatId: String): Flow<Result<List<ChatMessage>>> = callbackFlow {
        if (!InputSanitizer.isSafeDocumentId(chatId)) {
            trySend(Result.failure(IllegalArgumentException("معرّف المحادثة غير صالح")))
            close()
            return@callbackFlow
        }

        val uid = auth.currentUser?.takeIf { !it.isAnonymous }?.uid
        if (uid.isNullOrBlank()) {
            val cached = chatDao?.let { dao ->
                runCatching { dao.getMessages(chatId).map(CachedMessageEntity::toDomain) }.getOrDefault(emptyList())
            }.orEmpty()
            trySend(Result.success(cached))
            awaitClose { }
            return@callbackFlow
        }

        var registration: ListenerRegistration? = null
        try {
            chatDao?.let { dao ->
                launch {
                    val cached = runCatching { dao.getMessages(chatId).map(CachedMessageEntity::toDomain) }
                        .getOrDefault(emptyList())
                    if (cached.isNotEmpty()) {
                        trySend(Result.success(cached))
                    }
                }
            }
            registration = firestore.collection("conversations")
                .document(chatId)
                .collection("messages")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .orderBy(FieldPath.documentId(), Query.Direction.DESCENDING)
                .limit(50)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        handleFirestoreError(error, OperationType.LIST, "conversations/$chatId/messages")
                        launch {
                            val cached = chatDao?.let { dao ->
                                runCatching { dao.getMessages(chatId).map(CachedMessageEntity::toDomain) }
                                    .getOrDefault(emptyList())
                            }.orEmpty()
                            if (cached.isNotEmpty()) {
                                trySend(Result.success(cached))
                            } else {
                                trySend(Result.failure(error))
                            }
                        }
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
                                mediaPath = document.getString("mediaPath")
                                    ?: document.getString("audioUrl")
                                    ?: document.getString("mediaUrl"),
                                contentType = document.getString("contentType"),
                                fileName = document.getString("fileName"),
                                createdAt = createdAt,
                                status = MessageDeliveryStatus.SENT,
                                clientMessageId = document.getString("clientMessageId"),
                                replyToId = document.getString("replyToId"),
                                replyToText = document.getString("replyToText"),
                                replyToSender = document.getString("replyToSender"),
                                editedAt = document.getTimestamp("editedAt")
                            )
                        }.reversed()
                        chatDao?.let { dao ->
                            launch {
                                runCatching {
                                    dao.upsertMessages(messages.map { CachedMessageEntity.fromDomain(chatId, it) })
                                }
                            }
                        }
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

    override fun pagedMessages(chatId: String): Flow<PagingData<ChatMessage>> {
        val dao = chatDao ?: return emptyFlow()
        if (!InputSanitizer.isSafeDocumentId(chatId)) return emptyFlow()
        return Pager(
            config = PagingConfig(
                pageSize = 30,
                initialLoadSize = 60,
                prefetchDistance = 10,
                enablePlaceholders = false
            ),
            pagingSourceFactory = { dao.pagingMessages(chatId) }
        ).flow.map { pagingData ->
            pagingData.map(CachedMessageEntity::toDomain)
        }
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

        val loaded = snapshot.documents.map { document ->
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
                mediaPath = document.getString("mediaPath")
                    ?: document.getString("audioUrl")
                    ?: document.getString("mediaUrl"),
                contentType = document.getString("contentType"),
                fileName = document.getString("fileName"),
                createdAt = ts,
                status = com.walid.chat.data.model.MessageDeliveryStatus.SENT,
                clientMessageId = document.getString("clientMessageId"),
                replyToId = document.getString("replyToId"),
                replyToText = document.getString("replyToText"),
                replyToSender = document.getString("replyToSender"),
                editedAt = document.getTimestamp("editedAt")
            )
        }.reversed()
        chatDao?.let { dao ->
            if (loaded.isNotEmpty()) {
                runCatching { dao.upsertMessages(loaded.map { CachedMessageEntity.fromDomain(chatId, it) }) }
            }
        }
        loaded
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
        replyToSender: String?
    ): Result<Unit> = runCatching {
        val uid = requireUid()
        val cleanText = text.trim()
        require(cleanText.isNotBlank()) { "لا يمكن إرسال رسالة فارغة" }
        require(cleanText.length <= 1000) { "الرسالة طويلة جداً (الحد الأقصى 1000 حرف)" }
        require(InputSanitizer.isSafeDocumentId(chatId)) { "معرّف المحادثة غير صالح" }

        val safeDocId = Regex("[^A-Za-z0-9_-]")
            .replace(clientMessageId.trim(), "_")
            .take(120)
            .ifBlank { java.util.UUID.randomUUID().toString() }

        val conversationRef = firestore.collection("conversations").document(chatId)
        val messageRef = conversationRef.collection("messages").document(safeDocId)

        val existingDoc = runCatching { messageRef.get(Source.SERVER).await() }.getOrNull()
        if (existingDoc != null && existingDoc.exists() && existingDoc.getString("senderUid") == uid) {
            return@runCatching
        }

        val messageData = mutableMapOf<String, Any>(
            "senderUid" to uid,
            "type" to "text",
            "text" to cleanText,
            "createdAt" to FieldValue.serverTimestamp(),
            "clientMessageId" to safeDocId
        )
        replyToId?.trim()?.takeIf { it.isNotBlank() }?.let { messageData["replyToId"] = it.take(128) }
        replyToText?.trim()?.takeIf { it.isNotBlank() }?.let { messageData["replyToText"] = it.take(500) }
        replyToSender?.trim()?.takeIf { it.isNotBlank() }?.let { messageData["replyToSender"] = it.take(80) }

        try {
            firestore.runBatch { batch ->
                batch.set(messageRef, messageData)
                batch.update(conversationRef, mapOf(
                    "lastMessage" to cleanText,
                    "lastMessageId" to messageRef.id,
                    "lastMessageAt" to FieldValue.serverTimestamp(),
                    "lastSenderUid" to uid
                ))
            }.await()
        } catch (err: Exception) {
            // Confirm idempotency if first commit already reached server before a retry.
            val checkAgain = runCatching { messageRef.get(Source.SERVER).await() }.getOrNull()
            if (checkAgain == null || !checkAgain.exists() || checkAgain.getString("senderUid") != uid) {
                throw err
            }
        }

        chatDao?.let { dao ->
            val nowMs = System.currentTimeMillis()
            val timeLabel = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(nowMs))
            runCatching {
                dao.upsertMessages(
                    listOf(
                        CachedMessageEntity(
                            id = safeDocId,
                            chatId = chatId,
                            senderUid = uid,
                            type = "text",
                            text = cleanText,
                            timestamp = timeLabel,
                            mediaPath = null,
                            contentType = null,
                            fileName = null,
                            createdAtMillis = nowMs,
                            statusName = MessageDeliveryStatus.SENT.name,
                            clientMessageId = safeDocId,
                            replyToId = replyToId,
                            replyToText = replyToText,
                            replyToSender = replyToSender
                        )
                    )
                )
            }
        }

        if (apiClient.isConfigured()) {
            runCatching {
                apiClient.postWithTokenRefresh(
                    path = "/api/v1/conversations/notify",
                    payloadJson = gson.toJson(
                        mapOf(
                            "conversationId" to chatId,
                            "messageId" to safeDocId
                        )
                    ),
                    fetchToken = { force -> fetchIdToken(force) }
                )
            }
        }
        Unit
    }

    override suspend fun sendMediaMessage(
        chatId: String,
        uri: Uri,
        contentType: String,
        fileName: String,
        sizeBytes: Long,
        caption: String
    ): Result<Unit> = Result.failure(
        UnsupportedOperationException("إرسال المرفقات والوسائط عبر التخزين السحابي غير متاح حالياً على خطة Firebase Spark.")
    )

    override suspend fun sendVoiceNote(
        chatId: String,
        file: java.io.File,
        durationSeconds: Int,
        clientMessageId: String
    ): Result<Unit> = runCatching {
        val uid = requireUid()
        require(InputSanitizer.isSafeDocumentId(chatId)) { "معرّف المحادثة غير صالح" }
        require(file.exists() && file.length() > 0L) { "ملف التسجيل الصوتي غير موجود أو فارغ." }
        if (!apiClient.isConfigured() || !apiClient.hasExplicitExternalMediaServer) {
            throw UnsupportedOperationException(
                "إرسال الرسائل الصوتية يتطلب خادم تخزين وسائط خارجياً وغير متاح حالياً على خطة Firebase Spark."
            )
        }

        val voiceId = Regex("[^A-Za-z0-9_-]")
            .replace(clientMessageId.trim(), "_")
            .take(120)
            .ifBlank { java.util.UUID.randomUUID().toString().replace("-", "") }
        val safeDuration = durationSeconds.coerceIn(1, 600)

        val prepareRes = apiClient.postWithTokenRefresh(
            path = "/api/v1/conversations/voice/prepare",
            payloadJson = gson.toJson(
                mapOf(
                    "conversationId" to chatId,
                    "voiceId" to voiceId,
                    "contentType" to "audio/mp4"
                )
            ),
            fetchToken = { force -> fetchIdToken(force) }
        )

        val uploadUrl = prepareRes.get("uploadUrl")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        val uploadParams = prepareRes.get("uploadParams")?.takeIf { it.isJsonObject }?.asJsonObject
            ?: throw ImiApiException("بيانات التوقيع السحابي للرسالة الصوتية غير متاحة.", statusCode = 409)
        val parsedUploadUrl = uploadUrl.toHttpUrlOrNull()?.takeIf { it.isHttps }
            ?: throw ImiApiException("عنوان الرفع السحابي للرسالة الصوتية غير صالح.", statusCode = 409)

        val apiKey = uploadParams.get("apiKey")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        val timestamp = uploadParams.get("timestamp")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        val folder = uploadParams.get("folder")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        val publicId = uploadParams.get("publicId")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        val signature = uploadParams.get("signature")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        if (apiKey.isBlank() || timestamp.isBlank() || folder.isBlank() || publicId.isBlank() || signature.isBlank()) {
            throw ImiApiException("بيانات التوقيع السحابي للرسالة الصوتية غير مكتملة.", statusCode = 409)
        }

        val requestBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("api_key", apiKey)
            .addFormDataPart("timestamp", timestamp)
            .addFormDataPart("folder", folder)
            .addFormDataPart("public_id", publicId)
            .addFormDataPart("signature", signature)
            .addFormDataPart("resource_type", "video")
            .addFormDataPart("file", "${voiceId}.m4a", file.asRequestBody("audio/mp4".toMediaType()))
            .build()

        val uploadRequest = Request.Builder()
            .url(parsedUploadUrl)
            .post(requestBody)
            .build()

        val secureUrl = withContext(Dispatchers.IO) {
            uploadHttpClient.newCall(uploadRequest).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw ImiApiException(
                        message = "تعذر رفع الرسالة الصوتية إلى الخادم (HTTP ${response.code}).",
                        statusCode = response.code,
                        isServerUnavailable = response.code >= 500
                    )
                }
                val parsed = JsonParser.parseString(raw).asJsonObject
                val url = parsed.get("secure_url")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                if (!InputSanitizer.isAllowedExternalHttpsUrl(url)) {
                    throw ImiApiException("رابط الرسالة الصوتية العائد من التخزين غير صالح.", statusCode = 502)
                }
                url
            }
        }

        val submitRes = apiClient.postWithTokenRefresh(
            path = "/api/v1/conversations/voice/submit",
            payloadJson = gson.toJson(
                mapOf(
                    "conversationId" to chatId,
                    "voiceId" to voiceId,
                    "clientMessageId" to voiceId,
                    "voiceUrl" to secureUrl,
                    "contentType" to "audio/mp4",
                    "durationSeconds" to safeDuration
                )
            ),
            fetchToken = { force -> fetchIdToken(force) }
        )
        val savedAudioUrl = submitRes.get("audioUrl")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            .ifBlank { secureUrl }

        chatDao?.let { dao ->
            val nowMs = System.currentTimeMillis()
            val timeLabel = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(nowMs))
            runCatching {
                dao.upsertMessages(
                    listOf(
                        CachedMessageEntity(
                            id = voiceId,
                            chatId = chatId,
                            senderUid = uid,
                            type = "audio",
                            text = "🎤 رسالة صوتية",
                            timestamp = timeLabel,
                            mediaPath = savedAudioUrl,
                            contentType = "audio/mp4",
                            fileName = "${voiceId}.m4a",
                            createdAtMillis = nowMs,
                            statusName = MessageDeliveryStatus.SENT.name,
                            clientMessageId = voiceId,
                            replyToId = null,
                            replyToText = null,
                            replyToSender = null
                        )
                    )
                )
            }
        }
        Unit
    }

    override suspend fun updatePresence(chatId: String, online: Boolean): Result<Unit> = runCatching {
        val uid = requireUid()
        if (!InputSanitizer.isSafeDocumentId(chatId)) return@runCatching
        val privacy = appContext?.let { PrivacyPreferences.read(it, uid) }
        if (privacy != null && !privacy.showOnlineStatus && !privacy.showLastSeen) {
            return@runCatching
        }
        val effectiveOnline = online && (privacy?.showOnlineStatus != false)
        val presenceRef = firestore.collection("conversations")
            .document(chatId)
            .collection("presence")
            .document(uid)
        val existing = runCatching { presenceRef.get().await() }.getOrNull()
        if (existing == null || !existing.exists()) {
            if (!effectiveOnline) return@runCatching
        } else {
            val existingOnline = existing.getBoolean("isOnline") == true
            val lastUpdatedMs = existing.getTimestamp("updatedAt")?.toDate()?.time ?: 0L
            if (existingOnline == effectiveOnline &&
                lastUpdatedMs > 0L &&
                (System.currentTimeMillis() - lastUpdatedMs) < 31_000L
            ) {
                return@runCatching
            }
        }
        val now = FieldValue.serverTimestamp()
        presenceRef.set(
            mapOf(
                "uid" to uid,
                "isOnline" to effectiveOnline,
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
        val privacy = appContext?.let { PrivacyPreferences.read(it, uid) }
        if (privacy != null && !privacy.showReadReceipts) {
            return@runCatching
        }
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

    override suspend fun removeGroupParticipant(chatId: String, targetUid: String?): Result<Unit> = runCatching {
        val uid = requireUid()
        require(InputSanitizer.isSafeDocumentId(chatId)) { "معرّف المحادثة غير صالح" }
        val resolvedTarget = targetUid?.trim()?.takeIf { it.isNotBlank() } ?: uid
        require(InputSanitizer.isSafeDocumentId(resolvedTarget)) { "معرّف العضو غير صالح" }
        apiClient.postWithTokenRefresh(
            path = "/api/v1/conversations/groups/members/remove",
            payloadJson = gson.toJson(
                mapOf(
                    "conversationId" to chatId,
                    "targetUid" to resolvedTarget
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

    override suspend fun publishE2eePublicKey(publicKeyB64: String): Result<Unit> = runCatching {
        val uid = requireUid()
        val cleanPub = publicKeyB64.trim()
        val decoded = runCatching { ImiE2eeEngine.decodeBase64Url(cleanPub) }.getOrNull()
        require(decoded != null && decoded.size == 32) { "مفتاح التشفير غير صالح." }
        val publicRef = firestore.collection("publicProfiles").document(uid)
        val snap = runCatching { publicRef.get().await() }.getOrNull()
        val existingPub = snap?.getString("e2eePublicKey")?.trim().orEmpty()
        if (existingPub == cleanPub) return@runCatching
        val fallbackName = snap?.getString("displayName")?.takeIf { it.isNotBlank() }
            ?: auth.currentUser?.displayName?.trim()?.takeIf { it.isNotBlank() }
            ?: auth.currentUser?.email?.substringBefore("@")?.takeIf { it.isNotBlank() }
            ?: "IMI User"
        val now = FieldValue.serverTimestamp()
        if (snap != null && snap.exists()) {
            publicRef.update(
                mapOf(
                    "uid" to uid,
                    "displayName" to fallbackName.take(60),
                    "e2eePublicKey" to cleanPub,
                    "updatedAt" to now
                )
            ).await()
        } else {
            publicRef.set(
                mapOf(
                    "uid" to uid,
                    "displayName" to fallbackName.take(60),
                    "city" to "",
                    "e2eePublicKey" to cleanPub,
                    "updatedAt" to now
                )
            ).await()
        }
        Unit
    }

    override fun observeGroupKeyEnvelopes(chatId: String): Flow<List<GroupKeyEnvelope>> = callbackFlow {
        val uid = currentUidProvider()?.takeIf { it.isNotBlank() }
        if (uid.isNullOrBlank() || !InputSanitizer.isSafeDocumentId(chatId)) {
            trySend(emptyList())
            awaitClose { }
            return@callbackFlow
        }
        var registration: ListenerRegistration? = null
        try {
            registration = firestore.collection("conversations")
                .document(chatId)
                .collection("groupKeyEnvelopes")
                .whereEqualTo("recipientUid", uid)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        handleFirestoreError(error, OperationType.LIST, "conversations/$chatId/groupKeyEnvelopes")
                        return@addSnapshotListener
                    }
                    if (snapshot != null) {
                        val list = snapshot.documents.mapNotNull { doc ->
                            val epoch = (doc.getLong("epoch")?.toInt() ?: 0)
                            val recipientUid = doc.getString("recipientUid").orEmpty()
                            val senderUid = doc.getString("senderUid").orEmpty()
                            val senderPubKey = doc.getString("senderPubKey").orEmpty()
                            val wrappedKey = doc.getString("wrappedKey").orEmpty()
                            if (epoch >= 1 && recipientUid == uid && senderPubKey.isNotBlank() && wrappedKey.isNotBlank()) {
                                GroupKeyEnvelope(
                                    id = doc.id,
                                    epoch = epoch,
                                    recipientUid = recipientUid,
                                    senderUid = senderUid,
                                    senderPubKey = senderPubKey,
                                    wrappedKey = wrappedKey
                                )
                            } else {
                                null
                            }
                        }
                        trySend(list)
                    }
                }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            trySend(emptyList())
        }
        awaitClose { registration?.remove() }
    }

    override suspend fun ensureGroupEpochKey(
        context: Context,
        chatId: String,
        participants: List<String>,
        epoch: Int
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            val uid = requireUid()
            require(InputSanitizer.isSafeDocumentId(chatId)) { "معرّف المجموعة غير صالح" }
            val safeEpoch = epoch.coerceAtLeast(1)
            val appCtx = context.applicationContext ?: context
            val myPair = ImiE2eeEngine.getOrCreateIdentityKeyPair(appCtx, uid)
            val myPubB64 = ImiE2eeEngine.encodeBase64Url(myPair.publicKey)
            runCatching { publishE2eePublicKey(myPubB64) }

            val colRef = firestore.collection("conversations")
                .document(chatId)
                .collection("groupKeyEnvelopes")

            // 1. Check server first for an existing envelope for this user & epoch
            val existingSnap = runCatching {
                colRef
                    .whereEqualTo("recipientUid", uid)
                    .whereEqualTo("epoch", safeEpoch)
                    .get()
                    .await()
            }.getOrNull()

            var resolvedKey: ByteArray? = null
            existingSnap?.documents?.forEach { doc ->
                val senderPub = doc.getString("senderPubKey").orEmpty()
                val wrapped = doc.getString("wrappedKey").orEmpty()
                if (senderPub.isNotBlank() && wrapped.isNotBlank()) {
                    val unwrapped = ImiE2eeEngine.unwrapGroupKeyFromMember(
                        myPrivateKey = myPair.privateKey,
                        senderPubBase64 = senderPub,
                        envelope = wrapped,
                        chatId = chatId
                    )
                    if (unwrapped != null && unwrapped.first == safeEpoch) {
                        resolvedKey = unwrapped.second
                        ImiE2eeEngine.saveGroupKey(appCtx, uid, chatId, safeEpoch, unwrapped.second)
                    }
                }
            }

            if (resolvedKey == null) {
                resolvedKey = ImiE2eeEngine.getGroupKey(appCtx, uid, chatId, safeEpoch)
            }

            val isFreshGeneration = resolvedKey == null
            val activeKey = resolvedKey ?: ImiE2eeEngine.generateGroupKey().also { created ->
                ImiE2eeEngine.saveGroupKey(appCtx, uid, chatId, safeEpoch, created)
            }

            // 2. Wrap & distribute epoch key to any member whose public key is available
            val memberUids = (participants + uid).map { it.trim() }.filter { it.isNotBlank() }.distinct()
            val memberPubs = coroutineScope {
                memberUids.map { memberUid ->
                    async {
                        if (memberUid == uid) {
                            memberUid to myPubB64
                        } else {
                            val pub = runCatching {
                                firestore.collection("publicProfiles").document(memberUid).get().await()
                                    .getString("e2eePublicKey")?.trim()
                            }.getOrNull()
                            memberUid to pub
                        }
                    }
                }.mapNotNull { def ->
                    val (memberUid, pub) = def.await()
                    val decoded = pub?.let { runCatching { ImiE2eeEngine.decodeBase64Url(it) }.getOrNull() }
                    if (!pub.isNullOrBlank() && decoded != null && decoded.size == 32) memberUid to pub else null
                }.toMap()
            }

            val distPrefs = appCtx.getSharedPreferences("imi_group_e2ee_dist", Context.MODE_PRIVATE)
            val rosterFingerprint = memberPubs.entries.sortedBy { it.key }.joinToString(",") { "${it.key}:${it.value}" }
            val distKey = "dist_${uid}_${chatId}_$safeEpoch"
            val alreadyDistributed = distPrefs.getString(distKey, null) == rosterFingerprint
            if ((isFreshGeneration || !alreadyDistributed) && memberPubs.isNotEmpty()) {
                val batch = firestore.batch()
                val now = FieldValue.serverTimestamp()
                memberPubs.forEach { (recipientUid, recipientPub) ->
                    val wrapped = ImiE2eeEngine.wrapGroupKeyForMember(
                        senderPrivateKey = myPair.privateKey,
                        memberPubBase64 = recipientPub,
                        groupKey = activeKey,
                        chatId = chatId,
                        epoch = safeEpoch
                    )
                    val envelopeDoc = colRef.document("${safeEpoch}_$recipientUid")
                    batch.set(
                        envelopeDoc,
                        mapOf(
                            "epoch" to safeEpoch,
                            "recipientUid" to recipientUid,
                            "senderUid" to uid,
                            "senderPubKey" to myPubB64,
                            "wrappedKey" to wrapped,
                            "createdAt" to now
                        )
                    )
                }
                batch.commit().await()
                distPrefs.edit().putString(distKey, rosterFingerprint).apply()
            }

            activeKey
        }
    }

    suspend fun searchPublicProfiles(query: String): Result<List<PublicProfile>> = runCatching {
        val uid = requireUid()
        val term = query.trim()

        if (term.isBlank()) {
            val directory = loadPublicProfileDirectory()
            return@runCatching ProfileSearchMatcher.searchAndRank(
                profiles = directory,
                query = "",
                excludeUid = uid
            ).take(35)
        }

        val handleCandidate = term.removePrefix("@").trim().lowercase()
        val normSearchToken = ProfileSearchMatcher.normalizeForSearch(handleCandidate)
            .split(' ')
            .firstOrNull { it.length >= 2 }
            ?.take(12)
            .orEmpty()

        val searchOutcome = coroutineScope {
            val cachedDirectory = profileCache.getDirectoryIfFresh()
            val directoryDeferred: Deferred<List<PublicProfile>>? = if (cachedDirectory == null) {
                async { runCatching { loadPublicProfileDirectory() }.getOrDefault(emptyList()) }
            } else {
                null
            }

            val exactUidDeferred: Deferred<PublicProfile?>? = if (InputSanitizer.isSafeDocumentId(term) && term != uid && term.length >= 6) {
                async {
                    when (val cached = profileCache.getIfFresh(term)) {
                        is PublicProfileCache.LookupResult.Hit -> cached.profile
                        PublicProfileCache.LookupResult.Miss -> fetchPublicProfileFromStore(term)?.also {
                            profileCache.put(term, it)
                        }
                    }
                }
            } else {
                null
            }

            val exactHandleDeferred: Deferred<PublicProfile?>? = if (handleCandidate.matches(Regex("^[a-z0-9_]{3,24}$"))) {
                async {
                    runCatching {
                        val handleDoc = firestore.collection("usernames").document(handleCandidate).get().await()
                        val mappedUid = handleDoc.getString("uid")?.takeIf { it.isNotBlank() && it != uid }
                        if (mappedUid != null) fetchPublicProfileFromStore(mappedUid) else null
                    }.getOrNull()
                }
            } else {
                null
            }

            // BUG-007: Direct phoneDirectory lookups are blocked for privacy; phone search runs
            // exclusively via SocialAcademyRepository.findUserByPhoneNumber (server HMAC API).
            val phoneDeferred: Deferred<PublicProfile?>? = null

            val tokenDeferred: Deferred<List<PublicProfile>>? = if (normSearchToken.length >= 2) {
                async {
                    runCatching {
                        firestore.collection("publicProfiles")
                            .whereArrayContains("searchTokens", normSearchToken)
                            .limit(25)
                            .get().await().documents
                            .mapNotNull { doc -> docToPublicProfile(doc) }
                    }.getOrDefault(emptyList())
                }
            } else {
                null
            }

            val prefixDeferred = async {
                runCatching {
                    val q = firestore.collection("publicProfiles")
                        .orderBy("displayName")
                        .startAt(term)
                        .endAt(term + "\uf8ff")
                        .limit(25)
                    val docs = try {
                        q.get().await().documents
                    } catch (e: Exception) {
                        if (isOfflineFirestoreException(e)) {
                            runCatching { q.get(Source.CACHE).await().documents }.getOrDefault(emptyList())
                        } else {
                            emptyList()
                        }
                    }
                    docs.mapNotNull { doc -> docToPublicProfile(doc) }
                }.getOrDefault(emptyList())
            }

            val directoryList = cachedDirectory ?: directoryDeferred?.await().orEmpty()
            val prefixList = prefixDeferred.await()
            val tokenList = tokenDeferred?.await().orEmpty()
            val phoneProfile = phoneDeferred?.await()
            val exactUidProfile = exactUidDeferred?.await()
            val exactHandleProfile = exactHandleDeferred?.await()
            val directMatches = buildList {
                if (phoneProfile != null && phoneProfile.uid != uid) add(phoneProfile)
                if (exactUidProfile != null && exactUidProfile.uid != uid) add(exactUidProfile)
                if (exactHandleProfile != null && exactHandleProfile.uid != uid) add(exactHandleProfile)
            }
            val mergedCandidates = buildList {
                addAll(directMatches)
                addAll(tokenList)
                addAll(prefixList)
                addAll(directoryList)
            }
            directMatches to mergedCandidates
        }

        val (directMatches, candidates) = searchOutcome
        profileCache.putAll(candidates)
        chatDao?.let { dao ->
            if (candidates.isNotEmpty()) {
                runCatching { dao.upsertProfiles(candidates.distinctBy { it.uid }.map { CachedProfileEntity.fromDomain(it) }) }
            }
        }
        val ranked = ProfileSearchMatcher.searchAndRank(
            profiles = candidates,
            query = term,
            excludeUid = uid
        )
        // Preserve direct phone/UID/handle matches that name-only token scoring would otherwise discard.
        (directMatches + ranked).distinctBy { it.uid }.take(30)
    }

    private suspend fun loadPublicProfileDirectory(): List<PublicProfile> {
        profileCache.getDirectoryIfFresh()?.let { return it }
        val q = firestore.collection("publicProfiles").limit(80)
        val docs = try {
            q.get().await().documents
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isOfflineFirestoreException(e)) {
                runCatching { q.get(Source.CACHE).await().documents }.getOrElse { throw e }
            } else {
                throw e
            }
        }
        val profiles = docs.mapNotNull { doc -> docToPublicProfile(doc) }
        profileCache.putDirectory(profiles)
        return profiles
    }

    private fun docToPublicProfile(doc: com.google.firebase.firestore.DocumentSnapshot): PublicProfile? {
        val name = doc.getString("displayName")?.trim().orEmpty()
        return if (name.isBlank()) {
            null
        } else {
            PublicProfile(
                uid = doc.id,
                displayName = name,
                photoPath = doc.getString("photoPath"),
                city = doc.getString("city"),
                username = doc.getString("username")?.takeIf { it.isNotBlank() },
                followersCount = (doc.getLong("followersCount") ?: 0L).toInt().coerceAtLeast(0)
            )
        }
    }

    suspend fun createDirectConversation(otherUid: String): Result<String> = runCatching {
        val uid = requireUid()
        require(InputSanitizer.isSafeDocumentId(otherUid) && otherUid != uid) { "المستخدم الآخر غير صالح" }

        if (apiClient.isConfigured()) {
            try {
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
                return@runCatching conversationId
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                val canFallback = error is ImiApiException &&
                    (error.isServerUnavailable || error.statusCode in setOf(404, 501, 503))
                if (!canFallback) throw error
            }
        }

        val conversationId = DirectConversationId.forUsers(uid, otherUid)
        val convRef = firestore.collection("conversations").document(conversationId)
        val existing = runCatching { convRef.get().await() }.getOrNull()
        if (existing != null && existing.exists()) {
            return@runCatching conversationId
        }

        val myPublicRef = firestore.collection("publicProfiles").document(uid)
        val myPublicSnap = runCatching { myPublicRef.get().await() }.getOrNull()
        if (myPublicSnap == null || !myPublicSnap.exists()) {
            val fallbackName = auth.currentUser?.displayName?.trim()?.takeIf { it.length >= 2 } ?: "IMI User"
            runCatching {
                myPublicRef.set(
                    mapOf(
                        "uid" to uid,
                        "displayName" to fallbackName.take(60),
                        "city" to "",
                        "updatedAt" to FieldValue.serverTimestamp()
                    ),
                    com.google.firebase.firestore.SetOptions.merge()
                ).await()
            }
        }

        val participants = listOf(uid, otherUid).sorted()
        val now = FieldValue.serverTimestamp()
        convRef.set(
            mapOf(
                "type" to "direct",
                "participants" to participants,
                "createdBy" to uid,
                "lastMessage" to "",
                "createdAt" to now,
                "lastMessageAt" to now
            )
        ).await()
        conversationId
    }

    override suspend fun editMessage(
        chatId: String,
        messageId: String,
        newText: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val uid = requireUid()
            require(InputSanitizer.isSafeDocumentId(chatId)) { "معرف المحادثة غير صالح" }
            require(InputSanitizer.isSafeDocumentId(messageId)) { "معرف الرسالة غير صالح" }
            val cleanText = newText.trim()
            require(cleanText.isNotEmpty() && cleanText.length <= 1000) { "الرسالة طويلة جداً (الحد الأقصى 1000 حرف)" }

            val chatDocRef = firestore.collection("conversations").document(chatId)
            val msgDocRef = chatDocRef.collection("messages").document(messageId)

            val chatSnap = chatDocRef.get().await()
            val isLastMessage = chatSnap.getString("lastMessageId") == messageId &&
                chatSnap.getString("lastSenderUid") == uid

            val batch = firestore.batch()
            batch.update(
                msgDocRef,
                mapOf(
                    "text" to cleanText,
                    "editedAt" to FieldValue.serverTimestamp()
                )
            )
            if (isLastMessage) {
                batch.update(
                    chatDocRef,
                    mapOf(
                        "lastMessage" to cleanText
                    )
                )
            }
            batch.commit().await()
            chatDao?.let { dao ->
                val nowMs = System.currentTimeMillis()
                runCatching {
                    dao.updateMessageText(chatId, messageId, cleanText, nowMs)
                    if (isLastMessage) {
                        dao.updateChatLastMessage(chatId, cleanText)
                    }
                }
            }
            Unit
        }
    }

    private suspend fun fetchIdToken(forceRefresh: Boolean): String? {
        requireUid()
        if (!forceRefresh) {
            idTokenProvider()?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return auth.currentUser?.takeIf { !it.isAnonymous }?.getIdToken(forceRefresh)?.await()?.token
            ?: idTokenProvider()?.takeIf { it.isNotBlank() }
    }

    private fun requireUid(): String {
        val provided = currentUidProvider()?.takeIf { it.isNotBlank() }
        if (provided != null) return provided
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
            auth = FirebaseAuth.getInstance(),
            firestore = com.walid.chat.core.FirestoreProvider.get(appContext),
            chatDao = ImiChatDatabase.getInstance(appContext).chatDao(),
            appContext = appContext
        )
    }
}
