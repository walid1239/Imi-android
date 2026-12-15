package com.walid.chat.data.repository

import android.content.Context
import android.net.Uri
import android.util.Log
import java.util.UUID
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.exceptions.ClearCredentialException
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import com.google.gson.Gson
import com.walid.chat.R
import com.walid.chat.core.ChatOutboxManager
import com.walid.chat.core.DeviceContact
import com.walid.chat.core.InputSanitizer
import com.walid.chat.core.MatchedImiContact
import com.walid.chat.core.OperationType
import com.walid.chat.core.PrivacyAndNotificationSettings
import com.walid.chat.core.PrivacyPreferences
import com.walid.chat.core.ProfileSearchMatcher
import com.walid.chat.core.ReelComment
import com.walid.chat.core.UserProfileCachePreferences
import com.walid.chat.core.handleFirestoreError
import com.walid.chat.core.isOfflineFirestoreException
import com.walid.chat.data.local.ImiChatDatabase
import com.walid.chat.data.model.CallItem
import com.walid.chat.data.model.CourseItem
import com.walid.chat.data.model.CurriculumNode
import com.walid.chat.data.model.CurriculumPublishPreview
import com.walid.chat.data.model.EnrollmentItem
import com.walid.chat.data.model.FriendItem
import com.walid.chat.data.model.FriendRequestItem
import com.walid.chat.data.model.LessonItem
import com.walid.chat.data.model.LiveSessionItem
import com.walid.chat.data.model.NotificationItem
import com.walid.chat.data.model.PublicProfile
import com.walid.chat.data.model.ReelItem
import com.walid.chat.data.model.StatusItem
import com.walid.chat.data.model.TeacherApplicationItem
import com.walid.chat.data.model.TeacherContentItem
import com.walid.chat.data.model.TeacherProfileItem
import com.walid.chat.data.model.UserProfileData
import com.google.gson.JsonParser
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class SocialAcademyRepository(
    private val auth: FirebaseAuth,
    private val firestore: FirebaseFirestore,
    private val apiClient: ImiApiClient = ImiApiClient(),
    private val profileCache: PublicProfileCache = SharedPublicProfileCache.instance,
    private val appContext: Context? = null,
    private val uploadHttpClient: OkHttpClient? = null,
    private val currentUidProvider: (() -> String?)? = null,
    private val idTokenProvider: (suspend () -> String?)? = null
) {
    internal val gson = Gson()
    internal val firestoreDb: FirebaseFirestore get() = firestore
    internal val imiApi: ImiApiClient get() = apiClient

    private val delegate by lazy {
        SocialMediaAndContactsDelegate(
            auth = auth,
            firestore = firestore,
            apiClient = apiClient,
            profileCache = profileCache,
            gson = gson,
            fetchIdToken = { force -> fetchIdToken(force) }
        )
    }

    fun currentUid(): String? =
        currentUidProvider?.invoke()?.takeIf { it.isNotBlank() }
            ?: auth.currentUser?.takeIf { !it.isAnonymous }?.uid
    fun currentEmail(): String? = auth.currentUser?.takeIf { !it.isAnonymous }?.email
    fun isCurrentEmailVerified(): Boolean = auth.currentUser?.takeIf { !it.isAnonymous }?.isEmailVerified == true
    fun hasPasswordProvider(): Boolean =
        auth.currentUser?.takeIf { !it.isAnonymous }?.providerData?.any { it.providerId == "password" } == true

    suspend fun sendPasswordResetForCurrentEmail(): Result<String> = safeFirestoreResult(
        op = OperationType.UPDATE,
        path = "auth/passwordReset"
    ) {
        val email = currentEmail()?.takeIf { it.isNotBlank() }
            ?: error("البريد الإلكتروني غير متاح لهذا الحساب.")
        auth.sendPasswordResetEmail(email).await()
        email
    }

    internal suspend fun fetchIdToken(forceRefresh: Boolean): String? {
        requireUid()
        if (!forceRefresh) {
            idTokenProvider?.invoke()?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return auth.currentUser?.takeIf { !it.isAnonymous }?.getIdToken(forceRefresh)?.await()?.token
            ?: idTokenProvider?.invoke()?.takeIf { it.isNotBlank() }
    }

    suspend fun signOut(context: Context) {
        withContext(NonCancellable) {
            val previousUid = currentUid().orEmpty()
            try {
                CredentialManager.create(context.applicationContext)
                    .clearCredentialState(ClearCredentialStateRequest())
            } catch (e: ClearCredentialException) {
                Log.w("Auth", "Credential clear failed", e)
            } finally {
                com.walid.chat.core.ActiveChatTracker.setActiveChat(null)
                profileCache.clear()
                if (previousUid.isNotBlank()) {
                    UserProfileCachePreferences.clear(context.applicationContext, previousUid)
                }
                PrivacyPreferences.clearAll(context.applicationContext)
                com.walid.chat.core.PushTokenPreferences.markRegistered(context.applicationContext, false)
                ChatOutboxManager.getInstance(context.applicationContext).clearAll()
                ImiChatDatabase.clearAllTablesSafely(context.applicationContext)
                auth.signOut()
            }
        }
    }

    suspend fun deleteMyAccount(context: Context, confirmation: String): Result<Unit> = safeFirestoreResult(
        op = OperationType.DELETE,
        path = "users"
    ) {
        require(confirmation.trim() == "DELETE") { "اكتب DELETE بالحروف الكبيرة لتأكيد حذف الحساب." }
        requireUid()
        val user = auth.currentUser ?: error("الجلسة غير متاحة")
        val lastSignIn = user.metadata?.lastSignInTimestamp ?: 0L
        val isRecentSession = lastSignIn > 0L && (System.currentTimeMillis() - lastSignIn) <= 5L * 60L * 1000L
        if (!isRecentSession) {
            throw IllegalStateException(
                "لأسباب أمنية، يرجى تسجيل الخروج ثم إعادة تسجيل الدخول حديثاً قبل حذف الحساب."
            )
        }
        withContext(NonCancellable) {
            apiClient.postWithTokenRefresh(
                path = "/api/v1/account/delete",
                payloadJson = gson.toJson(mapOf("confirmation" to "DELETE")),
                fetchToken = { force -> fetchIdToken(force) }
            )
            signOut(context)
        }
    }

    // region Profile

    suspend fun loadUserProfile(): Result<UserProfileData> = safeFirestoreResult(
        op = OperationType.GET,
        path = "users"
    ) {
        val uid = requireUid()
        val appContext = runCatching { firestore.app.applicationContext }.getOrNull()
        val fallbackName = auth.currentUser?.displayName?.takeIf { it.isNotBlank() }
            ?: auth.currentUser?.email?.substringBefore("@")
            ?: uid.take(8)
        val snap = firestore.collection("users").document(uid).getPreferServerWithCacheFallback()
        if (snap == null) {
            val cached = appContext?.let { UserProfileCachePreferences.read(it, uid) }
            if (cached != null) return@safeFirestoreResult cached
            return@safeFirestoreResult UserProfileData(
                uid = uid,
                displayName = fallbackName,
                languages = listOf("العربية"),
                role = "student",
                isTeacher = false
            )
        }
        val claims = runCatching { auth.currentUser?.getIdToken(false)?.await()?.claims }.getOrNull()
        val isAdminClaim = claims?.get("admin") == true
        val isTeacherFlag = snap.getBoolean("isTeacher") == true || snap.getString("role") == "teacher"
        val resolvedRole = when {
            isAdminClaim -> "admin"
            isTeacherFlag -> "teacher"
            else -> "student"
        }
        val languages = (snap.get("languages") as? List<*>)
            ?.filterIsInstance<String>()
            ?.takeIf { it.isNotEmpty() }
            ?: listOf("العربية")
        val resolvedName = snap.getString("displayName")?.takeIf { it.isNotBlank() } ?: fallbackName
        val resolvedUsername = snap.getString("username").orEmpty()
        val resolvedCity = snap.getString("city").orEmpty()
        val privacy = PrivacyAndNotificationSettings(
            showOnlineStatus = snap.getBoolean("showOnlineStatus") ?: true,
            showLastSeen = snap.getBoolean("showLastSeen") ?: true,
            showReadReceipts = snap.getBoolean("showReadReceipts") ?: true,
            phoneDiscoverable = snap.getBoolean("phoneDiscoverable") ?: true,
            pushMessagesEnabled = snap.getBoolean("pushMessagesEnabled") ?: true,
            pushCallsEnabled = snap.getBoolean("pushCallsEnabled") ?: true
        )
        val profile = UserProfileData(
            uid = uid,
            displayName = resolvedName,
            username = resolvedUsername,
            city = resolvedCity,
            bio = snap.getString("bio").orEmpty(),
            languages = languages,
            photoPath = snap.getString("photoPath"),
            role = resolvedRole,
            isTeacher = isTeacherFlag,
            showOnlineStatus = privacy.showOnlineStatus,
            showLastSeen = privacy.showLastSeen,
            showReadReceipts = privacy.showReadReceipts,
            phoneDiscoverable = privacy.phoneDiscoverable,
            pushMessagesEnabled = privacy.pushMessagesEnabled,
            pushCallsEnabled = privacy.pushCallsEnabled
        )
        profileCache.put(
            uid,
            PublicProfile(
                uid = uid,
                displayName = resolvedName,
                photoPath = profile.photoPath,
                city = resolvedCity.takeIf { it.isNotBlank() },
                username = resolvedUsername.takeIf { it.isNotBlank() }
            )
        )
        ensurePublicProfileExists(uid = uid, displayName = resolvedName, city = resolvedCity)
        appContext?.let {
            PrivacyPreferences.save(it, uid, privacy)
            UserProfileCachePreferences.save(it, profile)
        }
        profile
    }

    suspend fun saveProfile(
        displayName: String,
        city: String,
        bio: String,
        languagesText: String,
        photoPath: String?
    ): Result<Unit> = saveProfileWithPrivacy(
        displayName = displayName,
        username = "",
        city = city,
        bio = bio,
        languagesText = languagesText,
        privacy = runCatching {
            val uid = currentUid().orEmpty()
            val ctx = firestore.app.applicationContext
            PrivacyPreferences.read(ctx, uid)
        }.getOrDefault(PrivacyAndNotificationSettings()),
        preserveExistingUsernameIfEmpty = true
    ).map { Unit }

    suspend fun saveProfileWithPrivacy(
        displayName: String,
        username: String,
        city: String,
        bio: String,
        languagesText: String,
        privacy: PrivacyAndNotificationSettings,
        preserveExistingUsernameIfEmpty: Boolean = false
    ): Result<UserProfileData> = safeFirestoreResult(
        op = OperationType.WRITE,
        path = "users"
    ) {
        val uid = requireUid()
        val appContext = runCatching { firestore.app.applicationContext }.getOrNull()
        val previous = appContext?.let { UserProfileCachePreferences.read(it, uid) }
        val resolvedUsername = if (preserveExistingUsernameIfEmpty && username.isBlank()) {
            previous?.username.orEmpty()
        } else {
            username
        }
        val languagesList = languagesText.split(",", "،")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(10)
            .ifEmpty { listOf("العربية") }
        delegate.syncFullProfile(
            context = appContext,
            uid = uid,
            displayName = displayName,
            username = resolvedUsername,
            city = city,
            bio = bio,
            languages = languagesList,
            privacy = privacy,
            previousProfile = previous
        )
    }

    suspend fun matchRegisteredContacts(
        deviceContacts: List<DeviceContact>,
        query: String = ""
    ): Result<Pair<List<MatchedImiContact>, Boolean>> = safeFirestoreResult(
        op = OperationType.LIST,
        path = "contacts/match"
    ) {
        requireUid()
        delegate.matchContactsWithServer(deviceContacts, query)
    }

    suspend fun uploadAvatar(uri: Uri, contentType: String = "image/jpeg"): Result<String> =
        Result.failure(UnsupportedOperationException("رفع الصورة الشخصية غير متاح حالياً — تُعرض الأحرف الأولى للاسم."))

    suspend fun getStorageDownloadUrl(path: String): Result<String> = runCatching {
        val clean = path.trim()
        if (InputSanitizer.isAllowedExternalHttpsUrl(clean)) {
            clean
        } else {
            throw UnsupportedOperationException("عرض ملفات التخزين السحابي غير متاح حالياً.")
        }
    }

    // endregion

    // region Friends & Blocking

    fun observeFriends(): Flow<Result<List<FriendItem>>> = callbackFlow {
        val uid = currentUid()
        if (uid.isNullOrBlank()) {
            trySend(Result.success(emptyList()))
            awaitClose { }
            return@callbackFlow
        }
        var registration: ListenerRegistration? = null
        try {
            registration = firestore.collection("users").document(uid).collection("friends")
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        handleFirestoreError(error, OperationType.LIST, "users/$uid/friends")
                        trySend(Result.failure(error))
                    } else if (snapshot != null) {
                        val acceptedIds = snapshot.documents
                            .filter { it.getString("status") == "accepted" }
                            .map { it.id }
                        launch {
                            val profilesByUid = profileCache.getMany(acceptedIds) { friendUid ->
                                fetchPublicProfileFromStore(friendUid)
                            }
                            val items = acceptedIds.map { friendUid ->
                                val profile = profilesByUid[friendUid]
                                    ?: PublicProfile(uid = friendUid, displayName = friendUid.take(8))
                                FriendItem(uid = friendUid, profile = profile)
                            }
                            trySend(Result.success(items))
                        }
                    }
                }
        } catch (e: CancellationException) {
            throw e
        } catch (error: Exception) {
            handleFirestoreError(error, OperationType.LIST, "users/$uid/friends")
            trySend(Result.failure(error))
            close()
        }
        awaitClose { registration?.remove() }
    }

    fun observeFriendRequests(): Flow<Result<List<FriendRequestItem>>> = callbackFlow {
        val uid = currentUid()
        if (uid.isNullOrBlank()) {
            trySend(Result.success(emptyList()))
            awaitClose { }
            return@callbackFlow
        }
        val listeners = mutableListOf<ListenerRegistration>()
        try {
            var incoming = emptyList<FriendRequestItem>()
            var outgoing = emptyList<FriendRequestItem>()

            fun emitCombined() {
                trySend(Result.success((incoming + outgoing).distinctBy { it.id }))
            }

            listeners += firestore.collection("friendRequests")
                .whereEqualTo("toUid", uid)
                .addSnapshotListener { snap, err ->
                    if (err != null) {
                        handleFirestoreError(err, OperationType.LIST, "friendRequests")
                        trySend(Result.failure(err))
                    } else if (snap != null) {
                        launch {
                            val pendingDocs = snap.documents.filter { it.getString("status") == "pending" }
                            val fromUids = pendingDocs.mapNotNull { it.getString("fromUid")?.takeIf(String::isNotBlank) }.distinct()
                            val profilesByUid = profileCache.getMany(fromUids) { fetchPublicProfileFromStore(it) }
                            incoming = pendingDocs.map { doc ->
                                val fromUid = doc.getString("fromUid").orEmpty()
                                FriendRequestItem(
                                    id = doc.id,
                                    fromUid = fromUid,
                                    toUid = uid,
                                    status = "pending",
                                    otherProfile = profilesByUid[fromUid]
                                )
                            }
                            emitCombined()
                        }
                    }
                }

            listeners += firestore.collection("friendRequests")
                .whereEqualTo("fromUid", uid)
                .addSnapshotListener { snap, err ->
                    if (err != null) {
                        handleFirestoreError(err, OperationType.LIST, "friendRequests")
                        trySend(Result.failure(err))
                    } else if (snap != null) {
                        launch {
                            val pendingDocs = snap.documents.filter { it.getString("status") == "pending" }
                            val toUids = pendingDocs.mapNotNull { it.getString("toUid")?.takeIf(String::isNotBlank) }.distinct()
                            val profilesByUid = profileCache.getMany(toUids) { fetchPublicProfileFromStore(it) }
                            outgoing = pendingDocs.map { doc ->
                                val toUid = doc.getString("toUid").orEmpty()
                                FriendRequestItem(
                                    id = doc.id,
                                    fromUid = uid,
                                    toUid = toUid,
                                    status = "pending",
                                    otherProfile = profilesByUid[toUid]
                                )
                            }
                            emitCombined()
                        }
                    }
                }
        } catch (e: CancellationException) {
            throw e
        } catch (error: Exception) {
            handleFirestoreError(error, OperationType.LIST, "friendRequests")
            trySend(Result.failure(error))
            close()
        }
        awaitClose { listeners.forEach { it.remove() } }
    }

    fun observeBlockedUsers(): Flow<Result<List<PublicProfile>>> = callbackFlow {
        val uid = currentUid()
        if (uid.isNullOrBlank()) {
            trySend(Result.success(emptyList()))
            awaitClose { }
            return@callbackFlow
        }
        var registration: ListenerRegistration? = null
        try {
            registration = firestore.collection("users").document(uid).collection("blockedUsers")
                .addSnapshotListener { snap, err ->
                    if (err != null) {
                        handleFirestoreError(err, OperationType.LIST, "users/$uid/blockedUsers")
                        trySend(Result.failure(err))
                    } else if (snap != null) {
                        launch {
                            val blockedIds = snap.documents.map { it.id }
                            val profilesByUid = profileCache.getMany(blockedIds) { fetchPublicProfileFromStore(it) }
                            val list = blockedIds.map { blockedUid ->
                                profilesByUid[blockedUid]
                                    ?: PublicProfile(uid = blockedUid, displayName = blockedUid.take(8))
                            }
                            trySend(Result.success(list))
                        }
                    }
                }
        } catch (e: CancellationException) {
            throw e
        } catch (error: Exception) {
            handleFirestoreError(error, OperationType.LIST, "blockedUsers")
            trySend(Result.failure(error))
            close()
        }
        awaitClose { registration?.remove() }
    }

    suspend fun sendFriendRequest(toUid: String): Result<Unit> = safeFirestoreResult(
        op = OperationType.CREATE,
        path = "friendRequests"
    ) {
        val uid = requireUid()
        val target = toUid.trim()
        require(InputSanitizer.isSafeDocumentId(target) && target != uid) { "المستخدم المستهدف غير صالح" }
        apiClient.postWithTokenRefresh(
            path = "/api/v1/friends/requests",
            payloadJson = gson.toJson(mapOf("toUid" to target)),
            fetchToken = { force -> fetchIdToken(force) }
        )
    }

    suspend fun acceptFriendRequest(requestId: String): Result<Unit> = safeFirestoreResult(
        op = OperationType.UPDATE,
        path = "friendRequests/$requestId"
    ) {
        requireUid()
        require(InputSanitizer.isSafeDocumentId(requestId)) { "معرّف الطلب غير صالح" }
        apiClient.postWithTokenRefresh(
            path = "/api/v1/friends/requests/accept",
            payloadJson = gson.toJson(mapOf("requestId" to requestId)),
            fetchToken = { force -> fetchIdToken(force) }
        )
    }

    suspend fun rejectFriendRequest(requestId: String): Result<Unit> = safeFirestoreResult(
        op = OperationType.UPDATE,
        path = "friendRequests/$requestId"
    ) {
        requireUid()
        require(InputSanitizer.isSafeDocumentId(requestId)) { "معرّف الطلب غير صالح" }
        apiClient.postWithTokenRefresh(
            path = "/api/v1/friends/requests/reject",
            payloadJson = gson.toJson(mapOf("requestId" to requestId)),
            fetchToken = { force -> fetchIdToken(force) }
        )
    }

    suspend fun cancelFriendRequest(requestId: String): Result<Unit> = safeFirestoreResult(
        op = OperationType.UPDATE,
        path = "friendRequests/$requestId"
    ) {
        requireUid()
        require(InputSanitizer.isSafeDocumentId(requestId)) { "معرّف الطلب غير صالح" }
        apiClient.postWithTokenRefresh(
            path = "/api/v1/friends/requests/cancel",
            payloadJson = gson.toJson(mapOf("requestId" to requestId)),
            fetchToken = { force -> fetchIdToken(force) }
        )
    }

    suspend fun removeFriend(friendUid: String): Result<Unit> = safeFirestoreResult(
        op = OperationType.DELETE,
        path = "users/friends/$friendUid"
    ) {
        val uid = requireUid()
        val target = friendUid.trim()
        require(InputSanitizer.isSafeDocumentId(target) && target != uid) { "معرّف الصديق غير صالح" }
        apiClient.postWithTokenRefresh(
            path = "/api/v1/friends/remove",
            payloadJson = gson.toJson(mapOf("friendUid" to target)),
            fetchToken = { force -> fetchIdToken(force) }
        )
    }

    suspend fun blockUser(targetUid: String): Result<Unit> = safeFirestoreResult(
        op = OperationType.WRITE,
        path = "users/blockedUsers/$targetUid"
    ) {
        val uid = requireUid()
        val target = targetUid.trim()
        require(InputSanitizer.isSafeDocumentId(target) && target != uid) { "معرّف المستخدم غير صالح" }
        apiClient.postWithTokenRefresh(
            path = "/api/v1/users/block",
            payloadJson = gson.toJson(mapOf("targetUid" to target)),
            fetchToken = { force -> fetchIdToken(force) }
        )
    }

    suspend fun unblockUser(targetUid: String): Result<Unit> = safeFirestoreResult(
        op = OperationType.DELETE,
        path = "users/blockedUsers/$targetUid"
    ) {
        requireUid()
        val target = targetUid.trim()
        require(InputSanitizer.isSafeDocumentId(target)) { "معرّف المستخدم غير صالح" }
        apiClient.postWithTokenRefresh(
            path = "/api/v1/users/unblock",
            payloadJson = gson.toJson(mapOf("targetUid" to target)),
            fetchToken = { force -> fetchIdToken(force) }
        )
    }

    // endregion

    // region Statuses (28h expiry)

    fun observeOwnStatuses(): Flow<Result<List<StatusItem>>> = callbackFlow {
        val uid = currentUid()
        if (uid.isNullOrBlank()) {
            trySend(Result.success(emptyList()))
            awaitClose { }
            return@callbackFlow
        }
        var registration: ListenerRegistration? = null
        try {
            val minValidExpiry = com.google.firebase.Timestamp(
                java.util.Date(System.currentTimeMillis() + 60_000L)
            )
            registration = firestore.collection("users").document(uid).collection("statuses")
                .whereGreaterThan("expiresAt", minValidExpiry)
                .addSnapshotListener { snap, err ->
                    if (err != null) {
                        handleFirestoreError(err, OperationType.LIST, "users/$uid/statuses")
                        trySend(Result.failure(err))
                    } else if (snap != null) {
                        val nowMillis = System.currentTimeMillis()
                        val items = snap.documents.map { doc ->
                            val createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            StatusItem(
                                id = doc.id,
                                ownerUid = uid,
                                displayName = "",
                                text = doc.getString("text").orEmpty(),
                                mediaPath = doc.getString("mediaPath"),
                                expiresAtMillis = doc.getTimestamp("expiresAt")?.toDate()?.time ?: 0L,
                                createdAtMillis = createdAt?.toDate()?.time ?: 0L
                            )
                        }.filter { it.expiresAtMillis > nowMillis }
                            .sortedByDescending { it.expiresAtMillis }
                        trySend(Result.success(items))
                    }
                }
        } catch (e: CancellationException) {
            throw e
        } catch (error: Exception) {
            handleFirestoreError(error, OperationType.LIST, "users/$uid/statuses")
            trySend(Result.failure(error))
            close()
        }
        awaitClose { registration?.remove() }
    }

    fun observeFriendStatuses(): Flow<Result<List<StatusItem>>> = callbackFlow {
        val uid = currentUid()
        if (uid.isNullOrBlank()) {
            trySend(Result.success(emptyList()))
            awaitClose { }
            return@callbackFlow
        }
        val statusRegistrations = mutableMapOf<String, ListenerRegistration>()
        var friendsReg: ListenerRegistration? = null
        val byFriend = mutableMapOf<String, List<StatusItem>>()

        try {
            friendsReg = firestore.collection("users").document(uid).collection("friends")
                .addSnapshotListener { snap, err ->
                    if (err != null) {
                        handleFirestoreError(err, OperationType.LIST, "users/$uid/friends")
                        trySend(Result.failure(err))
                        return@addSnapshotListener
                    }

                    val friendIds = snap?.documents
                        ?.filter { it.getString("status") == "accepted" }
                        ?.map { it.id }
                        ?.distinct()
                        .orEmpty()
                    val friendSet = friendIds.toSet()

                    // Remove listeners only for removed friends
                    val removedFriends = statusRegistrations.keys.filter { it !in friendSet }
                    removedFriends.forEach { removedUid ->
                        statusRegistrations.remove(removedUid)?.remove()
                        byFriend.remove(removedUid)
                    }

                    if (friendIds.isEmpty()) {
                        trySend(Result.success(emptyList()))
                        return@addSnapshotListener
                    }

                    val newFriends = friendIds.filter { it !in statusRegistrations }
                    if (newFriends.isNotEmpty()) {
                        launch {
                            profileCache.getMany(newFriends) { fetchPublicProfileFromStore(it) }
                        }
                    }

                    newFriends.forEach { friendUid ->
                        val minValidExpiry = com.google.firebase.Timestamp(
                            java.util.Date(System.currentTimeMillis() + 60_000L)
                        )
                        val reg = firestore.collection("users").document(friendUid).collection("statuses")
                            .whereGreaterThan("expiresAt", minValidExpiry)
                            .addSnapshotListener { statusSnap, statusErr ->
                                if (statusErr != null) {
                                    handleFirestoreError(statusErr, OperationType.LIST, "users/$friendUid/statuses")
                                    return@addSnapshotListener
                                }
                                if (statusSnap == null) return@addSnapshotListener
                                launch {
                                    val profile = fetchPublicProfile(friendUid)
                                    val displayName = profile?.displayName ?: friendUid.take(8)
                                    val nowMillis = System.currentTimeMillis()
                                    byFriend[friendUid] = statusSnap.documents.map { doc ->
                                        val createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                                        StatusItem(
                                            id = doc.id,
                                            ownerUid = friendUid,
                                            displayName = displayName,
                                            text = doc.getString("text").orEmpty(),
                                            mediaPath = doc.getString("mediaPath"),
                                            expiresAtMillis = doc.getTimestamp("expiresAt")?.toDate()?.time ?: 0L,
                                            createdAtMillis = createdAt?.toDate()?.time ?: 0L
                                        )
                                    }
                                    val merged = byFriend.values.flatten()
                                        .filter { it.expiresAtMillis > nowMillis }
                                        .sortedByDescending { it.expiresAtMillis }
                                    trySend(Result.success(merged))
                                }
                            }
                        statusRegistrations[friendUid] = reg
                    }
                }
        } catch (e: CancellationException) {
            throw e
        } catch (error: Exception) {
            handleFirestoreError(error, OperationType.LIST, "users/$uid/friends")
            trySend(Result.failure(error))
            close()
        }
        awaitClose {
            friendsReg?.remove()
            statusRegistrations.values.forEach { it.remove() }
        }
    }

    suspend fun publishTextStatus(text: String): Result<StatusItem> = safeFirestoreResult(
        op = OperationType.CREATE,
        path = "statuses"
    ) {
        val uid = requireUid()
        val clean = text.trim()
        require(clean.isNotEmpty() && clean.length <= 500) { "نص الحالة يجب أن يكون بين حرف و500 حرف" }
        val data = apiClient.postWithTokenRefresh(
            path = "/api/v1/status",
            payloadJson = gson.toJson(mapOf("text" to clean)),
            fetchToken = { force -> fetchIdToken(force) }
        )
        val nowMillis = System.currentTimeMillis()
        val statusId = data.get("statusId")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
        val expiresAtMillis = data.get("expiresAtMillis")?.takeIf { !it.isJsonNull }?.asLong
            ?: (nowMillis + 28L * 60L * 60L * 1000L)
        StatusItem(
            id = statusId,
            ownerUid = uid,
            displayName = "",
            text = clean,
            expiresAtMillis = expiresAtMillis,
            createdAtMillis = nowMillis
        )
    }

    suspend fun deleteOwnStatus(statusId: String): Result<Unit> = safeFirestoreResult(
        op = OperationType.DELETE,
        path = "statuses/$statusId"
    ) {
        val uid = requireUid()
        require(InputSanitizer.isSafeDocumentId(statusId)) { "معرّف الحالة غير صالح" }
        firestore.collection("users").document(uid).collection("statuses").document(statusId).delete().await()
    }

    // endregion

    // region Notifications

    fun observeNotifications(): Flow<Result<List<NotificationItem>>> = callbackFlow {
        val uid = currentUid()
        if (uid.isNullOrBlank()) {
            trySend(Result.success(emptyList()))
            awaitClose { }
            return@callbackFlow
        }
        var registration: ListenerRegistration? = null
        try {
            registration = firestore.collection("users").document(uid).collection("notifications")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(40)
                .addSnapshotListener { snap, err ->
                    if (err != null) {
                        handleFirestoreError(err, OperationType.LIST, "users/$uid/notifications")
                        trySend(Result.failure(err))
                    } else if (snap != null) {
                        val list = snap.documents.map { doc ->
                            val createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            NotificationItem(
                                id = doc.id,
                                title = doc.getString("title")?.takeIf { it.isNotBlank() } ?: "IMI",
                                body = doc.getString("body") ?: "",
                                type = doc.getString("type") ?: "info",
                                read = doc.getTimestamp("readAt") != null,
                                createdAtMillis = createdAt?.toDate()?.time ?: 0L
                            )
                        }
                        trySend(Result.success(list))
                    }
                }
        } catch (e: CancellationException) {
            throw e
        } catch (error: Exception) {
            handleFirestoreError(error, OperationType.LIST, "users/$uid/notifications")
            trySend(Result.failure(error))
            close()
        }
        awaitClose { registration?.remove() }
    }

    suspend fun markNotificationRead(notificationId: String): Result<Unit> = safeFirestoreResult(
        op = OperationType.UPDATE,
        path = "notifications/$notificationId"
    ) {
        val uid = requireUid()
        require(InputSanitizer.isSafeDocumentId(notificationId)) { "معرّف الإشعار غير صالح" }
        firestore.collection("users").document(uid)
            .collection("notifications").document(notificationId)
            .update("readAt", FieldValue.serverTimestamp())
            .await()
    }

    // endregion

    // region Reels, Academy & Calls

    suspend fun loadApprovedReels(includePendingForAdmin: Boolean = false): Result<List<ReelItem>> = safeFirestoreResult(
        op = OperationType.LIST,
        path = "reels"
    ) {
        val uid = requireUid()
        val (approved, mine, pending) = coroutineScope {
            val approvedDeferred = async {
                firestore.collection("reels")
                    .whereEqualTo("status", "approved")
                    .limit(20)
                    .getPreferServerWithCacheFallback()
            }
            val mineDeferred = async {
                firestore.collection("reels")
                    .whereEqualTo("ownerUid", uid)
                    .limit(10)
                    .getPreferServerWithCacheFallback()
            }
            val pendingDeferred: Deferred<List<DocumentSnapshot>>? = if (includePendingForAdmin) {
                async {
                    runCatching {
                        firestore.collection("reels")
                            .whereEqualTo("status", "pending")
                            .limit(20)
                            .getPreferServerWithCacheFallback()
                    }.getOrDefault(emptyList())
                }
            } else {
                null
            }
            Triple(
                approvedDeferred.await(),
                mineDeferred.await(),
                pendingDeferred?.await().orEmpty()
            )
        }
        val docs = (approved + mine + pending).distinctBy { it.id }
        delegate.enrichReelsWithUserState(uid, docs)
    }

    suspend fun toggleReelLike(reelId: String): Result<Pair<Boolean, Int>> = safeFirestoreResult(
        op = OperationType.UPDATE,
        path = "reels/$reelId/likes"
    ) {
        requireUid()
        require(InputSanitizer.isSafeDocumentId(reelId)) { "معرّف المقطع غير صالح." }
        val data = apiClient.postWithTokenRefresh(
            path = "/api/v1/reels/like",
            payloadJson = gson.toJson(mapOf("reelId" to reelId)),
            fetchToken = { force -> fetchIdToken(force) }
        )
        val liked = data.get("liked")?.asBoolean == true
        val likesCount = (data.get("likesCount")?.asInt ?: 0).coerceAtLeast(0)
        liked to likesCount
    }

    suspend fun addReelComment(reelId: String, text: String): Result<Int> = safeFirestoreResult(
        op = OperationType.CREATE,
        path = "reels/$reelId/comments"
    ) {
        requireUid()
        require(InputSanitizer.isSafeDocumentId(reelId)) { "معرّف المقطع غير صالح." }
        val clean = text.trim()
        require(clean.isNotEmpty() && clean.length <= 400) { "التعليق يجب أن يكون بين حرف واحد و400 حرف." }
        val data = apiClient.postWithTokenRefresh(
            path = "/api/v1/reels/comment",
            payloadJson = gson.toJson(mapOf("reelId" to reelId, "text" to clean)),
            fetchToken = { force -> fetchIdToken(force) }
        )
        (data.get("commentsCount")?.asInt ?: 0).coerceAtLeast(0)
    }

    fun observeReelComments(reelId: String): Flow<List<ReelComment>> = delegate.observeReelComments(reelId)

    suspend fun recordReelView(reelId: String): Result<Int> = safeFirestoreResult(
        op = OperationType.CREATE,
        path = "reels/$reelId/views"
    ) {
        requireUid()
        require(InputSanitizer.isSafeDocumentId(reelId)) { "معرّف المقطع غير صالح." }
        val data = apiClient.postWithTokenRefresh(
            path = "/api/v1/reels/view",
            payloadJson = gson.toJson(mapOf("reelId" to reelId)),
            fetchToken = { force -> fetchIdToken(force) }
        )
        (data.get("viewsCount")?.asInt ?: 0).coerceAtLeast(0)
    }

    suspend fun reportReel(reelId: String, reason: String): Result<Unit> = safeFirestoreResult(
        op = OperationType.CREATE,
        path = "contentReports"
    ) {
        requireUid()
        require(InputSanitizer.isSafeDocumentId(reelId)) { "معرّف المقطع غير صالح." }
        val clean = reason.trim()
        require(clean.length in 3..400) { "سبب البلاغ يجب أن يكون بين 3 و400 حرف." }
        apiClient.postWithTokenRefresh(
            path = "/api/v1/reels/report",
            payloadJson = gson.toJson(mapOf("reelId" to reelId, "reason" to clean)),
            fetchToken = { force -> fetchIdToken(force) }
        )
    }

    suspend fun toggleFollowCreator(targetUid: String): Result<Pair<Boolean, Int>> = safeFirestoreResult(
        op = OperationType.UPDATE,
        path = "users/following/$targetUid"
    ) {
        val uid = requireUid()
        require(InputSanitizer.isSafeDocumentId(targetUid) && targetUid != uid) { "معرّف المبدع غير صالح." }
        val data = apiClient.postWithTokenRefresh(
            path = "/api/v1/reels/follow",
            payloadJson = gson.toJson(mapOf("targetUid" to targetUid)),
            fetchToken = { force -> fetchIdToken(force) }
        )
        val following = data.get("following")?.asBoolean == true
        val followersCount = (data.get("followersCount")?.asInt ?: 0).coerceAtLeast(0)
        following to followersCount
    }

    suspend fun reviewReel(reelId: String, approved: Boolean, note: String = ""): Result<Unit> = safeFirestoreResult(
        op = OperationType.UPDATE,
        path = "reels/$reelId"
    ) {
        require(InputSanitizer.isSafeDocumentId(reelId)) { "معرّف المقطع غير صالح." }
        requireUid()
        apiClient.postWithTokenRefresh(
            path = "/api/v1/reels/review",
            payloadJson = gson.toJson(
                mapOf(
                    "reelId" to reelId,
                    "decision" to if (approved) "approved" else "rejected",
                    "note" to note.trim().take(500)
                )
            ),
            fetchToken = { force -> fetchIdToken(force) }
        )
    }

    suspend fun checkReelsUploadAvailability(): Boolean = apiClient.fetchReelsUploadAvailable()

    suspend fun uploadAndSubmitReel(
        videoUri: Uri,
        contentType: String,
        caption: String,
        onProgress: (Float) -> Unit = {}
    ): Result<String> = safeFirestoreResult(
        op = OperationType.CREATE,
        path = "reels"
    ) {
        if (!apiClient.isConfigured()) {
            throw UnsupportedOperationException("رفع مقاطع Reels عبر التخزين السحابي غير متاح حالياً.")
        }
        requireUid()
        val context = appContext ?: runCatching { firestore.app.applicationContext }.getOrNull()
            ?: throw IOException("تعذر الوصول إلى سياق الجهاز لقراءة ملف الفيديو.")
        executeReelUploadPipeline(
            context = context,
            videoUri = videoUri,
            contentType = contentType,
            caption = caption,
            fetchToken = { force -> fetchIdToken(force) },
            onProgress = onProgress
        )
    }

    internal suspend fun executeReelUploadPipeline(
        context: Context,
        videoUri: Uri,
        contentType: String,
        caption: String,
        fetchToken: suspend (Boolean) -> String?,
        onProgress: (Float) -> Unit = {}
    ): String {
        val cleanCaption = caption.trim().take(300)
        val rawMime = contentType.lowercase().trim()
        val serverContentType = when (rawMime) {
            "video/webm" -> "video/webm"
            else -> "video/mp4"
        }
        val uploadPartMime = when (rawMime) {
            "video/webm", "video/mp4", "video/quicktime", "video/3gpp" -> rawMime
            else -> serverContentType
        }

        val source = withContext(Dispatchers.IO) {
            inspectReelSource(context, videoUri, serverContentType)
        }
        val reelId = UUID.randomUUID().toString().replace("-", "")
        onProgress(0.02f)

        // 1. Register upload intent & obtain signed upload parameters from Next.js server
        val preparePayload = gson.toJson(
            mapOf(
                "reelId" to reelId,
                "caption" to cleanCaption,
                "contentType" to serverContentType
            )
        )
        val prepareResponse = apiClient.postWithTokenRefresh(
            path = "/api/v1/reels/prepare",
            payloadJson = preparePayload,
            fetchToken = fetchToken
        )
        val storagePath = prepareResponse.get("storagePath")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
        val uploadUrl = prepareResponse.get("uploadUrl")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        val uploadParams = prepareResponse.get("uploadParams")?.takeIf { it.isJsonObject }?.asJsonObject

        // 2. Ensure cloud upload target is enabled and HTTPS
        if (uploadUrl.isBlank() || uploadParams == null) {
            throw ImiApiException(
                message = "خدمة تخزين الفيديو السحابية غير مفعلة حالياً على الخادم.",
                statusCode = 409
            )
        }
        val parsedUploadUrl = uploadUrl.toHttpUrlOrNull()
            ?.takeIf { it.isHttps }
            ?: throw ImiApiException("عنوان الرفع السحابي غير صالح.", statusCode = 409)

        val apiKey = uploadParams.get("apiKey")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        val timestamp = uploadParams.get("timestamp")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        val folder = uploadParams.get("folder")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        val publicId = uploadParams.get("publicId")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        val signature = uploadParams.get("signature")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        if (apiKey.isBlank() || timestamp.isBlank() || folder.isBlank() || publicId.isBlank() || signature.isBlank()) {
            throw ImiApiException("بيانات التوقيع السحابي لرفع الفيديو غير مكتملة.", statusCode = 409)
        }

        // 3. Stream multipart binary upload to Cloudinary with live progress & coroutine cancellation
        val activeCoroutineContext = kotlin.coroutines.coroutineContext
        val fileMediaType = uploadPartMime.toMediaType()
        val streamingFileBody = object : RequestBody() {
            override fun contentType(): MediaType = fileMediaType
            override fun contentLength(): Long = source.sizeBytes
            override fun isOneShot(): Boolean = true

            override fun writeTo(sink: BufferedSink) {
                val input = context.contentResolver.openInputStream(videoUri)
                    ?: throw IOException("تعذر فتح ملف الفيديو للقراءة من الجهاز.")
                input.use { stream ->
                    val buffer = ByteArray(DEFAULT_UPLOAD_CHUNK_BYTES)
                    var totalSent = 0L
                    var lastEmitted = 0.02f
                    val expectedTotal = source.sizeBytes.coerceAtLeast(1L)
                    while (true) {
                        if (!activeCoroutineContext.isActive || Thread.currentThread().isInterrupted) {
                            throw CancellationException("تم إلغاء رفع الفيديو.")
                        }
                        val read = stream.read(buffer)
                        if (read <= 0) break
                        sink.write(buffer, 0, read)
                        totalSent += read
                        val fraction = (totalSent.toFloat() / expectedTotal.toFloat()).coerceIn(0f, 1f)
                        val mapped = 0.05f + 0.90f * fraction
                        if (mapped - lastEmitted >= 0.01f || totalSent >= expectedTotal) {
                            lastEmitted = mapped
                            onProgress(mapped)
                        }
                    }
                    if (totalSent <= 0L) {
                        throw IOException("ملف الفيديو فارغ أو غير صالح للرفع.")
                    }
                }
            }
        }

        val multipartBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("api_key", apiKey)
            .addFormDataPart("timestamp", timestamp)
            .addFormDataPart("folder", folder)
            .addFormDataPart("public_id", publicId)
            .addFormDataPart("signature", signature)
            .addFormDataPart("file", source.fileName, streamingFileBody)
            .build()

        val uploadRequest = Request.Builder()
            .url(parsedUploadUrl)
            .post(multipartBody)
            .build()

        val client = uploadHttpClient ?: defaultMediaUploadHttpClient
        val uploadBodyText = withContext(Dispatchers.IO) {
            suspendCancellableCoroutine<String> { cont ->
                val call = client.newCall(uploadRequest)
                cont.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (cont.isActive) {
                            cont.resumeWithException(
                                ImiApiException(
                                    message = "تعذر رفع الفيديو؛ تحقق من الاتصال ثم أعد المحاولة.",
                                    isServerUnavailable = true,
                                    cause = e
                                )
                            )
                        }
                    }

                    override fun onResponse(call: Call, response: Response) {
                        response.use { res ->
                            val rawBody = res.body?.string().orEmpty()
                            if (!res.isSuccessful) {
                                if (cont.isActive) {
                                    cont.resumeWithException(
                                        ImiApiException(
                                            message = "تعذر إكمال رفع الفيديو إلى الخادم (رمز ${res.code}).",
                                            statusCode = res.code,
                                            isServerUnavailable = res.code >= 500
                                        )
                                    )
                                }
                            } else if (cont.isActive) {
                                cont.resume(rawBody)
                            }
                        }
                    }
                })
            }
        }

        val uploadJson = runCatching { JsonParser.parseString(uploadBodyText).asJsonObject }.getOrNull()
        val secureUrl = uploadJson?.get("secure_url")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        val parsedSecureUrl = secureUrl.toHttpUrlOrNull()
        if (secureUrl.isBlank() || parsedSecureUrl == null || !parsedSecureUrl.isHttps) {
            throw ImiApiException("لم يُرجع مزود التخزين رابط فيديو HTTPS صالحاً.", statusCode = 502)
        }

        onProgress(0.97f)

        // 4. Finalize submission on Next.js server with the verified Cloudinary secure_url
        val submitPayload = gson.toJson(
            mapOf(
                "reelId" to reelId,
                "caption" to cleanCaption,
                "contentType" to serverContentType,
                "storagePath" to storagePath,
                "videoUrl" to secureUrl
            )
        )
        apiClient.postWithTokenRefresh(
            path = "/api/v1/reels/submit",
            payloadJson = submitPayload,
            fetchToken = fetchToken
        )
        onProgress(1.0f)
        return reelId
    }

    private data class ReelUploadSource(
        val fileName: String,
        val sizeBytes: Long
    )

    private fun inspectReelSource(context: Context, uri: Uri, defaultMime: String): ReelUploadSource {
        val resolver = context.contentResolver
        var fileName = uri.lastPathSegment?.substringAfterLast('/')?.trim().orEmpty()
        var sizeBytes = -1L

        runCatching {
            resolver.query(
                uri,
                arrayOf(
                    android.provider.OpenableColumns.DISPLAY_NAME,
                    android.provider.OpenableColumns.SIZE
                ),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                    if (nameIdx >= 0) {
                        cursor.getString(nameIdx)?.trim()?.takeIf { it.isNotEmpty() }?.let { fileName = it }
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        sizeBytes = cursor.getLong(sizeIdx)
                    }
                }
            }
        }

        if (sizeBytes <= 0L) {
            runCatching {
                resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    if (afd.length > 0L) sizeBytes = afd.length
                }
            }
        }

        val maxBytes = com.walid.chat.core.MediaUploadManager.MAX_VIDEO_BYTES
        if (sizeBytes <= 0L) {
            val stream = resolver.openInputStream(uri)
                ?: throw IOException("تعذر قراءة ملف الفيديو من الجهاز.")
            stream.use { input ->
                val buf = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > maxBytes) {
                        throw IllegalArgumentException("حجم الفيديو يتجاوز الحد الأقصى المسموح (100 ميغابايت).")
                    }
                }
                sizeBytes = total
            }
        }

        if (sizeBytes <= 0L) {
            throw IOException("تعذر قراءة ملف الفيديو أو أن حجمه فارغ.")
        }
        if (sizeBytes > maxBytes) {
            throw IllegalArgumentException("حجم الفيديو يتجاوز الحد الأقصى المسموح (100 ميغابايت).")
        }

        val fallbackName = if (defaultMime == "video/webm") "reel.webm" else "reel.mp4"
        return ReelUploadSource(
            fileName = fileName.ifBlank { fallbackName },
            sizeBytes = sizeBytes
        )
    }

    suspend fun deleteOwnReel(reelId: String): Result<Unit> = safeFirestoreResult(
        op = OperationType.DELETE,
        path = "reels/$reelId"
    ) {
        requireUid()
        require(InputSanitizer.isSafeDocumentId(reelId)) { "معرّف المقطع غير صالح." }
        if (apiClient.isConfigured()) {
            apiClient.postWithTokenRefresh(
                path = "/api/v1/reels/delete",
                payloadJson = gson.toJson(mapOf("reelId" to reelId)),
                fetchToken = { force -> fetchIdToken(force) }
            )
        } else {
            firestore.collection("reels").document(reelId).delete().await()
        }
    }

    fun observeOwnTeacherApplication(): Flow<Result<TeacherApplicationItem?>> = callbackFlow {
        val uid = currentUid()
        if (uid.isNullOrBlank()) {
            trySend(Result.success(null))
            awaitClose { }
            return@callbackFlow
        }
        var registration: ListenerRegistration? = null
        try {
            registration = firestore.collection("teacherApplications").document(uid)
                .addSnapshotListener { snap, err ->
                    if (err != null) {
                        handleFirestoreError(err, OperationType.GET, "teacherApplications/$uid")
                        trySend(Result.failure(err))
                    } else if (snap == null || !snap.exists()) {
                        trySend(Result.success(null))
                    } else {
                        trySend(
                            Result.success(
                                TeacherApplicationItem(
                                    uid = uid,
                                    fullName = snap.getString("fullName").orEmpty(),
                                    status = snap.getString("status") ?: "pending",
                                    proofUrl = snap.getString("proofUrl").orEmpty(),
                                    reviewNote = snap.getString("reviewNote").orEmpty()
                                )
                            )
                        )
                    }
                }
        } catch (e: CancellationException) {
            throw e
        } catch (error: Exception) {
            handleFirestoreError(error, OperationType.GET, "teacherApplications/$uid")
            trySend(Result.failure(error))
            close()
        }
        awaitClose { registration?.remove() }
    }

    suspend fun submitTeacherApplication(
        fullName: String,
        proofUrl: String,
        subjectIds: List<String>,
        levelIds: List<String>
    ): Result<Unit> = safeFirestoreResult(
        op = OperationType.WRITE,
        path = "teacherApplications"
    ) {
        requireUid()
        val cleanName = fullName.trim()
        val cleanUrl = proofUrl.trim()
        require(cleanName.length in 3..80) { "الاسم الكامل يجب أن يكون بين 3 و80 حرفاً" }
        require(InputSanitizer.isAllowedExternalHttpsUrl(cleanUrl) && cleanUrl.length <= 500) {
            "يجب إدخال رابط إثبات بصيغة https:// صحيح"
        }
        require(subjectIds.isNotEmpty() && levelIds.isNotEmpty()) {
            "اختر مستوى دراسياً ومادة واحدة على الأقل"
        }
        apiClient.postWithTokenRefresh(
            path = "/api/v1/teachers/applications",
            payloadJson = gson.toJson(
                mapOf(
                    "fullName" to cleanName,
                    "proofUrl" to cleanUrl,
                    "subjectIds" to subjectIds.take(20),
                    "levelIds" to levelIds.take(20)
                )
            ),
            fetchToken = { force -> fetchIdToken(force) }
        )
    }

    suspend fun saveTeacherProfile(
        bio: String,
        subjectIds: List<String>,
        levelIds: List<String>,
        contentAgreement: Boolean,
        childSafetyAgreement: Boolean
    ): Result<Unit> = safeFirestoreResult(
        op = OperationType.WRITE,
        path = "teacherProfiles"
    ) {
        requireUid()
        val cleanBio = bio.trim()
        require(cleanBio.length in 30..1200) { "النبذة المهنية يجب أن تكون بين 30 و1200 حرف" }
        require(subjectIds.isNotEmpty() && levelIds.isNotEmpty()) {
            "اختر مستوى ومادة واحدة على الأقل"
        }
        require(contentAgreement && childSafetyAgreement) {
            "يجب الموافقة على اتفاقية المحتوى وحماية القاصرين"
        }
        apiClient.postWithTokenRefresh(
            path = "/api/v1/teachers/profile",
            payloadJson = gson.toJson(
                mapOf(
                    "bio" to cleanBio,
                    "photoPath" to "",
                    "subjectIds" to subjectIds.take(20),
                    "levelIds" to levelIds.take(20),
                    "contentAgreement" to contentAgreement,
                    "childSafetyAgreement" to childSafetyAgreement
                )
            ),
            fetchToken = { force -> fetchIdToken(force) }
        )
    }

    fun observeEnrollments(): Flow<Result<Map<String, EnrollmentItem>>> = callbackFlow {
        val uid = currentUid()
        if (uid.isNullOrBlank()) {
            trySend(Result.success(emptyMap()))
            awaitClose { }
            return@callbackFlow
        }
        var registration: ListenerRegistration? = null
        try {
            registration = firestore.collection("users").document(uid).collection("enrollments")
                .addSnapshotListener { snap, err ->
                    if (err != null) {
                        handleFirestoreError(err, OperationType.LIST, "users/$uid/enrollments")
                        trySend(Result.failure(err))
                    } else if (snap != null) {
                        val map = snap.documents.associate { doc ->
                            doc.id to EnrollmentItem(
                                courseId = doc.id,
                                progressPercent = (doc.getLong("progressPercent") ?: 0L).toInt(),
                                completedLessons = (doc.getLong("completedLessons") ?: 0L).toInt()
                            )
                        }
                        trySend(Result.success(map))
                    }
                }
        } catch (e: CancellationException) {
            throw e
        } catch (error: Exception) {
            handleFirestoreError(error, OperationType.LIST, "users/$uid/enrollments")
            trySend(Result.failure(error))
            close()
        }
        awaitClose { registration?.remove() }
    }

    fun observePendingTeacherApplications(): Flow<Result<List<TeacherApplicationItem>>> = callbackFlow {
        val uid = currentUid()
        if (uid.isNullOrBlank()) {
            trySend(Result.success(emptyList()))
            awaitClose { }
            return@callbackFlow
        }
        var registration: ListenerRegistration? = null
        try {
            registration = firestore.collection("teacherApplications")
                .whereEqualTo("status", "pending")
                .limit(50)
                .addSnapshotListener { snap, err ->
                    if (err != null) {
                        handleFirestoreError(err, OperationType.LIST, "teacherApplications")
                        trySend(Result.failure(err))
                    } else if (snap != null) {
                        val list = snap.documents.map { doc ->
                            TeacherApplicationItem(
                                uid = doc.getString("uid") ?: doc.id,
                                fullName = doc.getString("fullName").orEmpty(),
                                status = doc.getString("status") ?: "pending",
                                proofUrl = doc.getString("proofUrl").orEmpty(),
                                reviewNote = doc.getString("reviewNote").orEmpty()
                            )
                        }
                        trySend(Result.success(list))
                    }
                }
        } catch (e: CancellationException) {
            throw e
        } catch (error: Exception) {
            handleFirestoreError(error, OperationType.LIST, "teacherApplications")
            trySend(Result.failure(error))
            close()
        }
        awaitClose { registration?.remove() }
    }

    suspend fun reviewTeacherApplication(
        targetUid: String,
        approved: Boolean,
        note: String = ""
    ): Result<Unit> = safeFirestoreResult(
        op = OperationType.UPDATE,
        path = "teacherApplications/$targetUid"
    ) {
        requireUid()
        require(InputSanitizer.isSafeDocumentId(targetUid)) { "معرّف الحساب غير صالح." }
        apiClient.postWithTokenRefresh(
            path = "/api/v1/admin/teachers/review",
            payloadJson = gson.toJson(
                mapOf(
                    "uid" to targetUid,
                    "approved" to approved,
                    "note" to note.trim().take(500)
                )
            ),
            fetchToken = { force -> fetchIdToken(force) }
        )
    }

    suspend fun publishCurriculum(
        scopeId: String,
        dryRun: Boolean,
        confirmation: String = ""
    ): Result<CurriculumPublishPreview> = safeFirestoreResult(
        op = OperationType.LIST,
        path = "curriculumNodes"
    ) {
        require(scopeId.isNotBlank()) { "اختر مستوى دراسياً للنشر." }
        if (!dryRun) {
            require(confirmation.trim() == "PUBLISH") { "اكتب PUBLISH بالحروف الكبيرة للتأكيد." }
        }
        val data = apiClient.postWithTokenRefresh(
            path = "/api/v1/admin/curriculum/publish",
            payloadJson = gson.toJson(
                mapOf(
                    "scopeId" to scopeId.trim(),
                    "dryRun" to dryRun,
                    "confirmation" to confirmation.trim()
                )
            ),
            fetchToken = { forceRefresh ->
                requireUid()
                auth.currentUser?.takeIf { !it.isAnonymous }?.getIdToken(forceRefresh)?.await()?.token
            }
        )
        val byTypeJson = data.getAsJsonObject("byType")
        val byTypeMap = byTypeJson?.entrySet()?.associate { (k, v) -> k to v.asInt }.orEmpty()
        CurriculumPublishPreview(
            dryRun = data.get("dryRun")?.asBoolean ?: dryRun,
            scopeId = data.get("scopeId")?.asString ?: scopeId,
            count = data.get("count")?.asInt ?: 0,
            byType = byTypeMap
        )
    }

    fun observeCurriculumNodes(includeHiddenForAdmin: Boolean = false): Flow<Result<List<CurriculumNode>>> = callbackFlow {
        val allowedTypes = setOf("level", "track", "subject", "unit")
        val baseQuery = if (includeHiddenForAdmin) {
            firestore.collection("curriculumNodes")
                .whereIn("type", allowedTypes.toList())
        } else {
            firestore.collection("curriculumNodes")
                .whereEqualTo("status", "published")
        }
        val reg = baseQuery.addSnapshotListener { snap, err ->
            if (err != null) {
                handleFirestoreError(err, OperationType.LIST, "curriculumNodes")
                trySend(Result.failure(err))
            } else if (snap != null) {
                val nodes = snap.documents
                    .filter { doc ->
                        val type = doc.getString("type").orEmpty()
                        val needsReview = doc.getBoolean("needsReview") == true
                        type in allowedTypes && (includeHiddenForAdmin || !needsReview)
                    }
                    .map { doc ->
                        CurriculumNode(
                            id = doc.id,
                            parentId = doc.getString("parentId"),
                            type = doc.getString("type").orEmpty(),
                            nameAr = doc.getString("nameAr").orEmpty(),
                            nameFr = doc.getString("nameFr").orEmpty(),
                            language = doc.getString("language") ?: "ar",
                            order = (doc.getLong("order") ?: 0L).toInt(),
                            status = doc.getString("status") ?: "published"
                        )
                    }.sortedWith(compareBy<CurriculumNode> { it.order }.thenBy { it.nameAr })
                trySend(Result.success(nodes))
            }
        }
        awaitClose { reg.remove() }
    }

    fun observePublishedCourses(): Flow<Result<List<CourseItem>>> = callbackFlow {
        val reg = firestore.collection("courses")
            .whereEqualTo("published", true)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    handleFirestoreError(err, OperationType.LIST, "courses")
                    trySend(Result.failure(err))
                } else if (snap != null) {
                    val courses = snap.documents.map { doc ->
                        CourseItem(
                            id = doc.id,
                            title = doc.getString("title").orEmpty(),
                            description = doc.getString("description").orEmpty(),
                            subject = doc.getString("subject").orEmpty(),
                            level = doc.getString("level").orEmpty(),
                            lessonsCount = (doc.getLong("lessonsCount") ?: 0L).toInt()
                        )
                    }
                    trySend(Result.success(courses))
                }
            }
        awaitClose { reg.remove() }
    }

    suspend fun loadCourseLessons(courseId: String): Result<List<LessonItem>> = safeFirestoreResult(
        op = OperationType.LIST,
        path = "courses/$courseId/lessons"
    ) {
        require(InputSanitizer.isSafeDocumentId(courseId)) { "معرّف الدورة غير صالح" }
        firestore.collection("courses").document(courseId)
            .collection("lessons")
            .whereEqualTo("published", true)
            .get()
            .await()
            .documents
            .map { doc ->
                LessonItem(
                    id = doc.id,
                    title = doc.getString("title").orEmpty(),
                    summary = doc.getString("summary")?.takeIf { it.isNotBlank() }
                        ?: doc.getString("content").orEmpty(),
                    videoUrl = doc.getString("videoUrl"),
                    documentUrl = doc.getString("documentUrl"),
                    order = (doc.getLong("order") ?: 0L).toInt()
                )
            }
            .sortedBy { it.order }
    }

    fun observeTeacherContent(): Flow<Result<List<TeacherContentItem>>> = callbackFlow {
        val reg = firestore.collection("teacherContent")
            .whereEqualTo("published", true)
            .limit(40)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    handleFirestoreError(err, OperationType.LIST, "teacherContent")
                    trySend(Result.failure(err))
                } else if (snap != null) {
                    val list = snap.documents.map { doc ->
                        TeacherContentItem(
                            id = doc.id,
                            title = doc.getString("title").orEmpty(),
                            summary = doc.getString("summary").orEmpty(),
                            teacherUid = doc.getString("ownerUid").orEmpty(),
                            subjectNodeId = doc.getString("subjectNodeId"),
                            mediaUrl = doc.getString("mediaUrl"),
                            kind = doc.getString("kind") ?: "lesson"
                        )
                    }
                    trySend(Result.success(list))
                }
            }
        awaitClose { reg.remove() }
    }

    fun observePublishedTeachers(): Flow<Result<List<TeacherProfileItem>>> = callbackFlow {
        val reg = firestore.collection("teacherProfiles")
            .whereEqualTo("published", true)
            .limit(30)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    handleFirestoreError(err, OperationType.LIST, "teacherProfiles")
                    trySend(Result.failure(err))
                } else if (snap != null) {
                    val list = snap.documents.map { doc ->
                        val subjects = ((doc.get("subjects") as? List<*>) ?: (doc.get("subjectIds") as? List<*>))
                            ?.filterIsInstance<String>()
                            .orEmpty()
                        TeacherProfileItem(
                            uid = doc.id,
                            displayName = doc.getString("displayName") ?: "أستاذ IMI",
                            headline = doc.getString("headline")?.takeIf { it.isNotBlank() }
                                ?: doc.getString("badge").orEmpty(),
                            subjects = subjects,
                            bio = doc.getString("bio").orEmpty(),
                            photoUrl = doc.getString("photoUrl"),
                            coverUrl = doc.getString("coverUrl"),
                            published = doc.getBoolean("published") ?: true
                        )
                    }
                    trySend(Result.success(list))
                }
            }
        awaitClose { reg.remove() }
    }

    fun observeLiveSessions(): Flow<Result<List<LiveSessionItem>>> = callbackFlow {
        val reg = firestore.collection("teacherLiveSessions")
            .whereIn("status", listOf("scheduled", "live"))
            .limit(20)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    handleFirestoreError(err, OperationType.LIST, "teacherLiveSessions")
                    trySend(Result.failure(err))
                } else if (snap != null) {
                    val list = snap.documents.map { doc ->
                        LiveSessionItem(
                            id = doc.id,
                            title = doc.getString("title") ?: "بث مباشر تعليمي",
                            teacherUid = doc.getString("teacherUid").orEmpty(),
                            status = doc.getString("status") ?: "scheduled",
                            subject = doc.getString("subject").orEmpty()
                        )
                    }
                    trySend(Result.success(list))
                }
            }
        awaitClose { reg.remove() }
    }

    fun observeCalls(): Flow<Result<List<CallItem>>> = callbackFlow {
        val uid = currentUid()
        if (uid.isNullOrBlank()) {
            trySend(Result.success(emptyList()))
            awaitClose { }
            return@callbackFlow
        }
        val listeners = mutableListOf<ListenerRegistration>()
        try {
            var outgoing = emptyList<CallItem>()
            var incoming = emptyList<CallItem>()
            fun emitAll() {
                val all = (outgoing + incoming).distinctBy { it.id }.sortedByDescending { it.createdAtMillis }
                trySend(Result.success(all))
            }
            listeners += firestore.collection("calls").whereEqualTo("callerUid", uid)
                .limit(20)
                .addSnapshotListener { snap, err ->
                    if (err != null) {
                        handleFirestoreError(err, OperationType.LIST, "calls")
                        trySend(Result.failure(err))
                    } else if (snap != null) {
                        outgoing = snap.documents.map { doc ->
                            val createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            CallItem(
                                id = doc.id,
                                callerUid = uid,
                                calleeUid = doc.getString("calleeUid").orEmpty(),
                                mode = doc.getString("type") ?: doc.getString("kind") ?: doc.getString("mode") ?: "audio",
                                status = doc.getString("state") ?: doc.getString("status") ?: "ended",
                                createdAtMillis = createdAt?.toDate()?.time ?: 0L
                            )
                        }
                        emitAll()
                    }
                }
            listeners += firestore.collection("calls").whereEqualTo("calleeUid", uid)
                .limit(20)
                .addSnapshotListener { snap, err ->
                    if (err != null) {
                        handleFirestoreError(err, OperationType.LIST, "calls")
                        trySend(Result.failure(err))
                    } else if (snap != null) {
                        incoming = snap.documents.map { doc ->
                            val createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            CallItem(
                                id = doc.id,
                                callerUid = doc.getString("callerUid").orEmpty(),
                                calleeUid = uid,
                                mode = doc.getString("type") ?: doc.getString("kind") ?: doc.getString("mode") ?: "audio",
                                status = doc.getString("state") ?: doc.getString("status") ?: "ended",
                                createdAtMillis = createdAt?.toDate()?.time ?: 0L
                            )
                        }
                        emitAll()
                    }
                }
        } catch (e: CancellationException) {
            throw e
        } catch (error: Exception) {
            handleFirestoreError(error, OperationType.LIST, "calls")
            trySend(Result.failure(error))
            close()
        }
        awaitClose { listeners.forEach { it.remove() } }
    }

    // endregion

    private suspend fun ensurePublicProfileExists(uid: String, displayName: String, city: String) {
        runCatching {
            val cleanName = displayName.trim().take(60)
            if (cleanName.length < 2) return
            val publicRef = firestore.collection("publicProfiles").document(uid)
            val existing = publicRef.getPreferServerWithCacheFallback()
            if (existing == null || !existing.exists() || existing.getString("displayName").isNullOrBlank()) {
                val payload = mapOf(
                    "uid" to uid,
                    "displayName" to cleanName,
                    "city" to city.trim().take(80),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                publicRef.set(payload).await()
            }
        }
    }

    suspend fun fetchPublicProfile(uid: String): PublicProfile? {
        if (uid.isBlank()) return null
        when (val cached = profileCache.getIfFresh(uid)) {
            is PublicProfileCache.LookupResult.Hit -> return cached.profile
            PublicProfileCache.LookupResult.Miss -> Unit
        }
        return fetchPublicProfileFromStore(uid).also { profileCache.put(uid, it) }
    }

    private suspend fun fetchPublicProfileFromStore(uid: String): PublicProfile? {
        if (uid.isBlank()) return null
        return try {
            val snap = firestore.collection("publicProfiles")
                .document(uid)
                .getPreferServerWithCacheFallback()
                ?: return null
            val name = snap.getString("displayName")?.trim().orEmpty()
            if (name.isBlank()) null
            else PublicProfile(
                uid = uid,
                displayName = name,
                photoPath = snap.getString("photoPath"),
                city = snap.getString("city"),
                username = snap.getString("username")?.takeIf { it.isNotBlank() },
                followersCount = (snap.getLong("followersCount") ?: 0L).toInt().coerceAtLeast(0)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, "publicProfiles/$uid")
            null
        }
    }

    private suspend fun DocumentReference.getPreferServerWithCacheFallback(): DocumentSnapshot? {
        return try {
            get().await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isOfflineFirestoreException(e)) {
                runCatching { get(Source.CACHE).await() }.getOrNull()
            } else {
                throw e
            }
        }
    }

    private suspend fun Query.getPreferServerWithCacheFallback(): List<DocumentSnapshot> {
        return try {
            get().await().documents
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isOfflineFirestoreException(e)) {
                runCatching { get(Source.CACHE).await().documents }.getOrElse { throw e }
            } else {
                throw e
            }
        }
    }

    private suspend fun requireIdToken(): String {
        requireUid()
        idTokenProvider?.invoke()?.takeIf { it.isNotBlank() }?.let { return it }
        return auth.currentUser?.getIdToken(false)?.await()?.token
            ?: error("تعذر التحقق من جلسة الحساب الحالية؛ أعد تسجيل الدخول.")
    }

    private suspend inline fun <T> safeFirestoreResult(
        op: OperationType,
        path: String,
        block: () -> T
    ): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        handleFirestoreError(e, op, path)
        Result.failure(e)
    }

    private fun requireUid(): String {
        currentUidProvider?.invoke()?.takeIf { it.isNotBlank() }?.let { return it }
        val user = auth.currentUser
        if (user == null) error("الجلسة السحابية غير متاحة؛ أعد تسجيل الدخول")
        if (user.isAnonymous) {
            auth.signOut()
            error("الجلسات المجهولة مرفوضة؛ أعد تسجيل الدخول بالبريد الإلكتروني وكلمة المرور.")
        }
        return user.uid
    }

    companion object {
        private const val DEFAULT_UPLOAD_CHUNK_BYTES = 32 * 1024

        private val defaultMediaUploadHttpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(180, TimeUnit.SECONDS)
                .readTimeout(120, TimeUnit.SECONDS)
                .build()
        }

        fun create(context: Context): SocialAcademyRepository {
            val appContext = context.applicationContext
            check(FirebaseApp.getApps(appContext).isNotEmpty()) {
                "Firebase غير مهيأ. أضف google-services.json لتطبيق com.walid.chat."
            }
            return SocialAcademyRepository(
                auth = FirebaseAuth.getInstance(),
                firestore = com.walid.chat.core.FirestoreProvider.get(appContext),
                appContext = appContext
            )
        }
    }
}
