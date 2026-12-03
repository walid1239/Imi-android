package com.walid.chat.data.repository

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.exceptions.ClearCredentialException
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import com.google.gson.Gson
import com.walid.chat.R
import com.walid.chat.core.InputSanitizer
import com.walid.chat.core.OperationType
import com.walid.chat.core.PushTokenPreferences
import com.walid.chat.core.UserProfileCachePreferences
import com.walid.chat.core.handleFirestoreError
import com.walid.chat.core.isOfflineFirestoreException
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

class SocialAcademyRepository(
    private val auth: FirebaseAuth,
    private val firestore: FirebaseFirestore,
    private val apiClient: ImiApiClient = ImiApiClient()
) {
    internal val gson = Gson()
    internal val firestoreDb: FirebaseFirestore get() = firestore
    internal val imiApi: ImiApiClient get() = apiClient

    fun currentUid(): String? = auth.currentUser?.takeIf { !it.isAnonymous }?.uid
    fun currentEmail(): String? = auth.currentUser?.takeIf { !it.isAnonymous }?.email

    internal suspend fun fetchIdToken(forceRefresh: Boolean): String? {
        requireUid()
        return auth.currentUser?.takeIf { !it.isAnonymous }?.getIdToken(forceRefresh)?.await()?.token
    }

    suspend fun signOut(context: Context) {
        withContext(NonCancellable) {
            val uid = auth.currentUser?.uid
            val token = PushTokenPreferences.getToken(context)
            if (uid.isNullOrBlank() || token.isNullOrBlank()) {
                if (token.isNullOrBlank()) PushTokenPreferences.markRegistered(context, false)
            } else {
                val removedFromAccount = runCatching {
                    firestore.collection("users").document(uid)
                        .collection("fcmTokens").document(token).delete().await()
                }.isSuccess
                if (removedFromAccount) {
                    PushTokenPreferences.markRegistered(context, false)
                } else {
                    val revoked = runCatching {
                        FirebaseMessaging.getInstance().deleteToken().await()
                    }.isSuccess
                    if (revoked) PushTokenPreferences.clearToken(context)
                    else Log.w("Auth", "Unable to unregister the device push token before sign-out; preserving its previous UID for safe cleanup on the next sign-in.")
                }
            }
            try {
                CredentialManager.create(context.applicationContext)
                    .clearCredentialState(ClearCredentialStateRequest())
            } catch (e: ClearCredentialException) {
                Log.w("Auth", "Credential clear failed", e)
            } finally {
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
            ?: "مستخدم"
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
        val profile = UserProfileData(
            uid = uid,
            displayName = snap.getString("displayName")?.takeIf { it.isNotBlank() } ?: fallbackName,
            city = snap.getString("city").orEmpty(),
            bio = snap.getString("bio").orEmpty(),
            languages = languages,
            photoPath = snap.getString("photoPath"),
            role = resolvedRole,
            isTeacher = isTeacherFlag
        )
        appContext?.let { UserProfileCachePreferences.save(it, profile) }
        profile
    }

    suspend fun saveProfile(
        displayName: String,
        city: String,
        bio: String,
        languagesText: String,
        photoPath: String?
    ): Result<Unit> = safeFirestoreResult(
        op = OperationType.WRITE,
        path = "users"
    ) {
        val uid = requireUid()
        val cleanName = displayName.trim()
        require(cleanName.length in 2..60) { "الاسم الظاهر يجب أن يكون بين حرفين و60 حرفاً" }
        val cleanCity = city.trim().take(80)
        val cleanBio = bio.trim().take(300)
        val languagesList = languagesText.split(",", "،")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(10)
            .ifEmpty { listOf("العربية") }

        val userRef = firestore.collection("users").document(uid)
        val publicRef = firestore.collection("publicProfiles").document(uid)
        val userExists = userRef.getPreferServerWithCacheFallback()?.exists() == true
        val now = FieldValue.serverTimestamp()
        val validPhotoPath = photoPath?.trim()
            ?.takeIf { it.startsWith("users/$uid/avatars/") && it.length > "users/$uid/avatars/".length }

        val batch = firestore.batch()
        val userData = mutableMapOf<String, Any>(
            "displayName" to cleanName,
            "city" to cleanCity,
            "bio" to cleanBio,
            "languages" to languagesList,
            "updatedAt" to now
        )
        if (validPhotoPath != null) userData["photoPath"] = validPhotoPath
        if (userExists) {
            batch.update(userRef, userData)
        } else {
            batch.set(userRef, userData)
        }

        val publicData = mutableMapOf<String, Any>(
            "uid" to uid,
            "displayName" to cleanName,
            "city" to cleanCity,
            "updatedAt" to now
        )
        if (validPhotoPath != null) publicData["photoPath"] = validPhotoPath
        batch.set(publicRef, publicData)
        batch.commit().await()
        runCatching {
            val appContext = firestore.app.applicationContext
            val prev = UserProfileCachePreferences.read(appContext, uid)
            UserProfileCachePreferences.save(
                appContext,
                UserProfileData(
                    uid = uid,
                    displayName = cleanName,
                    city = cleanCity,
                    bio = cleanBio,
                    languages = languagesList,
                    photoPath = validPhotoPath ?: prev?.photoPath,
                    role = prev?.role ?: "student",
                    isTeacher = prev?.isTeacher ?: false
                )
            )
        }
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
        var registration: ListenerRegistration? = null
        try {
            val uid = requireUid()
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
                            val items = acceptedIds.map { friendUid ->
                                val profile = fetchPublicProfile(friendUid)
                                    ?: PublicProfile(uid = friendUid, displayName = "مستخدم ${friendUid.take(6)}")
                                FriendItem(uid = friendUid, profile = profile)
                            }
                            trySend(Result.success(items))
                        }
                    }
                }
        } catch (e: CancellationException) {
            throw e
        } catch (error: Exception) {
            handleFirestoreError(error, OperationType.LIST, "friends")
            trySend(Result.failure(error))
            close()
        }
        awaitClose { registration?.remove() }
    }

    fun observeFriendRequests(): Flow<Result<List<FriendRequestItem>>> = callbackFlow {
        val listeners = mutableListOf<ListenerRegistration>()
        try {
            val uid = requireUid()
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
                            incoming = snap.documents
                                .filter { it.getString("status") == "pending" }
                                .map { doc ->
                                    val fromUid = doc.getString("fromUid").orEmpty()
                                    FriendRequestItem(
                                        id = doc.id,
                                        fromUid = fromUid,
                                        toUid = uid,
                                        status = "pending",
                                        otherProfile = fetchPublicProfile(fromUid)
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
                            outgoing = snap.documents
                                .filter { it.getString("status") == "pending" }
                                .map { doc ->
                                    val toUid = doc.getString("toUid").orEmpty()
                                    FriendRequestItem(
                                        id = doc.id,
                                        fromUid = uid,
                                        toUid = toUid,
                                        status = "pending",
                                        otherProfile = fetchPublicProfile(toUid)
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
        var registration: ListenerRegistration? = null
        try {
            val uid = requireUid()
            registration = firestore.collection("users").document(uid).collection("blockedUsers")
                .addSnapshotListener { snap, err ->
                    if (err != null) {
                        handleFirestoreError(err, OperationType.LIST, "users/$uid/blockedUsers")
                        trySend(Result.failure(err))
                    } else if (snap != null) {
                        launch {
                            val list = snap.documents.map { doc ->
                                fetchPublicProfile(doc.id)
                                    ?: PublicProfile(uid = doc.id, displayName = "مستخدم ${doc.id.take(6)}")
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
        var registration: ListenerRegistration? = null
        try {
            val uid = requireUid()
            registration = firestore.collection("users").document(uid).collection("statuses")
                .whereEqualTo("ownerUid", uid)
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
                                displayName = "حالتي",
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
            handleFirestoreError(error, OperationType.LIST, "statuses")
            trySend(Result.failure(error))
            close()
        }
        awaitClose { registration?.remove() }
    }

    fun observeFriendStatuses(): Flow<Result<List<StatusItem>>> = callbackFlow {
        val statusRegistrations = mutableListOf<ListenerRegistration>()
        var friendsReg: ListenerRegistration? = null
        val byFriend = mutableMapOf<String, List<StatusItem>>()

        try {
            val uid = requireUid()
            friendsReg = firestore.collection("users").document(uid).collection("friends")
                .addSnapshotListener { snap, err ->
                    if (err != null) {
                        handleFirestoreError(err, OperationType.LIST, "users/$uid/friends")
                        trySend(Result.failure(err))
                        return@addSnapshotListener
                    }
                    statusRegistrations.forEach { it.remove() }
                    statusRegistrations.clear()
                    byFriend.clear()

                    val friendIds = snap?.documents
                        ?.filter { it.getString("status") == "accepted" }
                        ?.map { it.id }
                        .orEmpty()

                    if (friendIds.isEmpty()) {
                        trySend(Result.success(emptyList()))
                        return@addSnapshotListener
                    }

                    friendIds.forEach { friendUid ->
                        val reg = firestore.collection("users").document(friendUid).collection("statuses")
                            .whereArrayContains("viewerUids", uid)
                            .addSnapshotListener { statusSnap, statusErr ->
                                if (statusErr != null) {
                                    handleFirestoreError(statusErr, OperationType.LIST, "users/$friendUid/statuses")
                                    return@addSnapshotListener
                                }
                                if (statusSnap == null) return@addSnapshotListener
                                launch {
                                    val profile = fetchPublicProfile(friendUid)
                                    val displayName = profile?.displayName ?: "صديق"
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
                        statusRegistrations += reg
                    }
                }
        } catch (e: CancellationException) {
            throw e
        } catch (error: Exception) {
            handleFirestoreError(error, OperationType.LIST, "statuses")
            trySend(Result.failure(error))
            close()
        }
        awaitClose {
            friendsReg?.remove()
            statusRegistrations.forEach { it.remove() }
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
            displayName = "حالتي",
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
        var registration: ListenerRegistration? = null
        try {
            val uid = requireUid()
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
                                title = doc.getString("title") ?: "إشعار IMI",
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
            handleFirestoreError(error, OperationType.LIST, "notifications")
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
        val approved = firestore.collection("reels")
            .whereEqualTo("status", "approved")
            .limit(20)
            .getPreferServerWithCacheFallback()
        val mine = firestore.collection("reels")
            .whereEqualTo("ownerUid", uid)
            .limit(10)
            .getPreferServerWithCacheFallback()
        val pending = if (includePendingForAdmin) {
            runCatching {
                firestore.collection("reels")
                    .whereEqualTo("status", "pending")
                    .limit(20)
                    .getPreferServerWithCacheFallback()
            }.getOrDefault(emptyList())
        } else emptyList()
        (approved + mine + pending)
            .distinctBy { it.id }
            .mapNotNull { doc ->
                val mediaPath = (doc.getString("storagePath") ?: doc.getString("mediaPath"))
                    ?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                ReelItem(
                    id = doc.id,
                    ownerUid = doc.getString("ownerUid").orEmpty(),
                    caption = doc.getString("caption").orEmpty(),
                    mediaPath = mediaPath,
                    status = doc.getString("status") ?: "approved",
                    likesCount = (doc.getLong("likesCount") ?: 0L).toInt(),
                    commentsCount = (doc.getLong("commentsCount") ?: 0L).toInt(),
                    viewsCount = (doc.getLong("viewsCount") ?: 0L).toInt(),
                    durationSec = (doc.getLong("durationSec") ?: 0L).toInt()
                )
            }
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

    suspend fun uploadAndSubmitReel(
        videoUri: Uri,
        contentType: String,
        caption: String
    ): Result<String> = Result.failure(
        UnsupportedOperationException("رفع مقاطع Reels عبر التخزين السحابي غير متاح حالياً.")
    )

    suspend fun deleteOwnReel(reelId: String): Result<Unit> = safeFirestoreResult(
        op = OperationType.DELETE,
        path = "reels/$reelId"
    ) {
        requireUid()
        require(InputSanitizer.isSafeDocumentId(reelId)) { "معرّف المقطع غير صالح." }
        firestore.collection("reels").document(reelId).delete().await()
    }

    fun observeOwnTeacherApplication(): Flow<Result<TeacherApplicationItem?>> = callbackFlow {
        var registration: ListenerRegistration? = null
        try {
            val uid = requireUid()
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
            handleFirestoreError(error, OperationType.GET, "teacherApplications")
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
        var registration: ListenerRegistration? = null
        try {
            val uid = requireUid()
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
            handleFirestoreError(error, OperationType.LIST, "enrollments")
            trySend(Result.failure(error))
            close()
        }
        awaitClose { registration?.remove() }
    }

    fun observePendingTeacherApplications(): Flow<Result<List<TeacherApplicationItem>>> = callbackFlow {
        var registration: ListenerRegistration? = null
        try {
            requireUid()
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
        val listeners = mutableListOf<ListenerRegistration>()
        try {
            val uid = requireUid()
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

    private suspend fun fetchPublicProfile(uid: String): PublicProfile? {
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
                city = snap.getString("city")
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
        return auth.currentUser?.getIdToken(false)?.await()?.token
            ?: error("جلسة Firebase غير صالحة؛ أعد تسجيل الدخول.")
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
        val user = auth.currentUser
        if (user == null) error("الجلسة السحابية غير متاحة؛ أعد تسجيل الدخول")
        if (user.isAnonymous) {
            auth.signOut()
            error("الجلسات المجهولة مرفوضة؛ أعد تسجيل الدخول بالبريد الإلكتروني وكلمة المرور.")
        }
        return user.uid
    }

    companion object {
        fun create(context: Context): SocialAcademyRepository {
            val appContext = context.applicationContext
            check(FirebaseApp.getApps(appContext).isNotEmpty()) {
                "Firebase غير مهيأ. أضف google-services.json لتطبيق com.walid.chat."
            }
            return SocialAcademyRepository(
                FirebaseAuth.getInstance(),
                com.walid.chat.core.FirestoreProvider.get(appContext)
            )
        }
    }
}
