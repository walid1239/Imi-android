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
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.google.gson.Gson
import com.walid.chat.R
import com.walid.chat.core.ChatOutboxManager
import com.walid.chat.core.DeviceContact
import com.walid.chat.core.InputSanitizer
import com.walid.chat.core.MatchedImiContact
import com.walid.chat.core.OperationType
import com.walid.chat.core.PhoneDirectoryPreferences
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
import com.walid.chat.webrtc.ServerClock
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
import kotlinx.coroutines.withTimeoutOrNull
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
    private val idTokenProvider: (suspend () -> String?)? = null,
    private val statusServerClock: ServerClock = ServerClock {
        apiClient.fetchServerTimeMillis().getOrNull()
    }
) {
    internal val gson = Gson()
    internal val firestoreDb: FirebaseFirestore get() = firestore
    internal val imiApi: ImiApiClient get() = apiClient
    internal val usesSparkReels: Boolean get() = com.walid.chat.BuildConfig.IMI_SPARK_REELS || !apiClient.isConfigured()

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

    internal suspend fun hasTeacherClaim(refresh: Boolean): Boolean {
        val actor = auth.currentUser?.takeUnless { it.isAnonymous } ?: return false
        val claims = actor.getIdToken(refresh).await().claims
        return actor.uid == currentUid() && claims["teacherVerified"] == true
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
            val cachedToken = com.walid.chat.core.PushTokenPreferences.getToken(context.applicationContext).orEmpty().trim()
            if (previousUid.isNotBlank() && cachedToken.isNotBlank() &&
                com.walid.chat.core.FcmTokenDocumentContract.isValidToken(cachedToken)
            ) {
                runCatching {
                    kotlinx.coroutines.withTimeoutOrNull(2_500L) {
                        firestore.collection("users")
                            .document(previousUid)
                            .collection("fcmTokens")
                            .document(cachedToken)
                            .delete()
                            .await()
                    }
                }
            }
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
                com.walid.chat.core.media.ReelsVideoCache.clearCache(context.applicationContext)
                com.walid.chat.core.media.ReelsVideoCache.resetStats()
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

    suspend fun exportAccountDataJson(): Result<String> = safeFirestoreResult(
        op = OperationType.GET,
        path = "users"
    ) {
        val uid = requireUid()
        val user = auth.currentUser
        val userSnap = firestore.collection("users").document(uid).getPreferServerWithCacheFallback()
        val publicSnap = firestore.collection("publicProfiles").document(uid).getPreferServerWithCacheFallback()
        val followingSnap = runCatching {
            firestore.collection("users").document(uid).collection("following").limit(500).get().await()
        }.getOrNull()
        val blockedSnap = runCatching {
            firestore.collection("users").document(uid).collection("blockedUsers").limit(500).get().await()
        }.getOrNull()

        buildAccountExportJson(
            uid = uid,
            email = user?.email.orEmpty(),
            emailVerified = user?.isEmailVerified == true,
            phoneNumber = userSnap?.getString("phoneNumber").orEmpty(),
            profileData = userSnap?.data.orEmpty(),
            publicProfileData = publicSnap?.data.orEmpty(),
            followingIds = followingSnap?.documents?.map { it.id }.orEmpty(),
            blockedIds = blockedSnap?.documents?.map { it.id }.orEmpty()
        )
    }

    internal fun buildAccountExportJson(
        uid: String,
        email: String,
        emailVerified: Boolean,
        phoneNumber: String,
        profileData: Map<String, Any?>,
        publicProfileData: Map<String, Any?>,
        followingIds: List<String>,
        blockedIds: List<String>
    ): String {
        fun sanitizeMap(input: Map<String, Any?>): Map<String, Any?> =
            input.filterKeys { key ->
                val lower = key.lowercase()
                !lower.contains("privatekey") &&
                    !lower.contains("secret") &&
                    !lower.contains("password") &&
                    !lower.startsWith("priv_")
            }.mapValues { (_, value) ->
                when (value) {
                    is com.google.firebase.Timestamp -> value.toDate().toInstant().toString()
                    else -> value
                }
            }

        val payload = linkedMapOf<String, Any?>(
            "exportedAt" to java.time.Instant.now().toString(),
            "app" to "IMI",
            "account" to linkedMapOf(
                "uid" to uid,
                "email" to email,
                "emailVerified" to emailVerified,
                "phoneNumber" to phoneNumber
            ),
            "profile" to sanitizeMap(profileData),
            "publicProfile" to sanitizeMap(publicProfileData),
            "followingIds" to followingIds,
            "blockedUserIds" to blockedIds,
            "securityNote" to "Private E2EE identity keys and group epoch keys remain strictly on-device and are excluded from export."
        )
        return com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(payload)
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
    ).map { }

    internal fun requireVerifiedOwner(uid: String) {
        val user = auth.currentUser
        if (user == null || user.isAnonymous || user.uid != uid) {
            throw ImiApiException("انتهت جلسة الدخول، أعد تسجيل الدخول.", 401, isUnauthorized = true)
        }
        if (!user.isEmailVerified && user.providerData.any { it.providerId == "password" }) {
            throw ImiApiException("يرجى تأكيد بريدك الإلكتروني أولاً.", 403)
        }
    }

    internal suspend fun linkPhone(context: Context, uid: String, phone: String): Result<Unit> =
        safeFirestoreResult(op = OperationType.WRITE, path = "users") {
            val normalized = PhoneDirectoryPreferences.normalizeToE164(phone)
            require(normalized.isNotBlank()) { "صيغة رقم الهاتف غير صالحة" }
            val hash = PhoneDirectoryPreferences.sha256Hex(normalized)
            saveOwnerRecord(
                uid = uid, currentUid = ::currentUid, apiConfigured = apiClient.isConfigured(),
                apiWrite = {
                    val profile = loadUserProfile().getOrThrow()
                    check(profile.uid == uid && currentUid() == uid) { "انتهت جلسة الدخول." }
                    saveProfileWithPrivacy(
                        displayName = profile.displayName, username = profile.username,
                        city = profile.city, bio = profile.bio,
                        languagesText = profile.languages.joinToString(", "),
                        privacy = PrivacyPreferences.read(context, uid),
                        preserveExistingUsernameIfEmpty = true, explicitPhoneE164 = normalized
                    ).getOrThrow()
                    Unit
                },
                firestoreWrite = {
                    requireVerifiedOwner(uid)
                    val discoverable = PrivacyPreferences.read(context, uid).phoneDiscoverable
                    savePhoneOnSpark(uid, hash, discoverable)
                }
            )
        }

    internal suspend fun completeOptionalPhonePrompt(uid: String): Result<Unit> =
        safeFirestoreResult(op = OperationType.WRITE, path = "users") {
            check(uid == requireUid())
            savePhoneOnSpark(uid, hash = null, discoverable = false)
        }

    private suspend fun savePhoneOnSpark(uid: String, hash: String?, discoverable: Boolean) {
        val ref = firestore.collection("users").document(uid)
        firestore.runTransaction { tx ->
            val user = tx.get(ref)
            val oldHash = user.getString("phoneHash").orEmpty().trim()
            check(hash == null || oldHash.isEmpty() || oldHash == hash) {
                "لا يمكن تغيير رقم الهاتف بعد ربطه بالحساب."
            }
            val now = FieldValue.serverTimestamp()
            val fields = mutableMapOf<String, Any>("phonePromptCompleted" to true, "updatedAt" to now)
            if (!user.exists()) {
                fields["displayName"] = "IMI User"
                fields["city"] = ""
            }
            if (hash != null) fields["phoneHash"] = hash
            tx.set(ref, fields, SetOptions.merge())
            if (hash != null) {
                // No third-party reads. getAfter in the rules binds this entry to the
                // private document and rejects both writes if another account owns it.
                tx.set(firestore.collection("phoneDirectory").document(hash), mapOf(
                    "uid" to uid, "phoneHash" to hash,
                    "discoverable" to (user.getBoolean("phoneDiscoverable") ?: discoverable),
                    "verified" to false, "verificationMethod" to "format_only", "updatedAt" to now
                ))
            }
            Unit
        }.await()
    }

    suspend fun saveProfileWithPrivacy(
        displayName: String,
        username: String,
        city: String,
        bio: String,
        languagesText: String,
        privacy: PrivacyAndNotificationSettings,
        preserveExistingUsernameIfEmpty: Boolean = false,
        explicitPhoneE164: String = ""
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
            previousProfile = previous,
            explicitPhoneE164 = explicitPhoneE164
        )
    }

    suspend fun matchRegisteredContacts(
        deviceContacts: List<DeviceContact>,
        query: String = "",
        defaultCountryCode: String = "+212"
    ): Result<Pair<List<MatchedImiContact>, Boolean>> = safeFirestoreResult(
        op = OperationType.LIST,
        path = "contacts/match"
    ) {
        requireUid()
        delegate.matchContactsWithServer(deviceContacts, query, defaultCountryCode)
    }

    suspend fun findUserByPhoneNumber(
        rawPhone: String,
        defaultCountryCode: String = "+212"
    ): Result<PublicProfile?> = delegate.findUserByPhoneNumber(rawPhone, defaultCountryCode)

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
        var closed = false
        var retriedClockSync = false
        fun attachOwnStatusListener(expiryBound: com.google.firebase.Timestamp) {
            if (closed) return
            val reg = firestore.collection("users").document(uid).collection("statuses")
                .whereGreaterThan("expiresAt", expiryBound)
                .addSnapshotListener { snap, err ->
                    if (err != null) {
                        val isPermissionDenied =
                            err.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED
                        if (isPermissionDenied && !retriedClockSync && !closed) {
                            retriedClockSync = true
                            registration?.remove()
                            registration = null
                            launch {
                                val freshServerNow = withTimeoutOrNull(STATUS_CLOCK_SYNC_TIMEOUT_MS) {
                                    statusServerClock.ensureSynced(maxAgeMs = 0L)
                                }
                                if (closed || !isActive) return@launch
                                attachOwnStatusListener(computeStatusMinValidExpiry(freshServerNow))
                            }
                            return@addSnapshotListener
                        }
                        handleFirestoreError(err, OperationType.LIST, "users/$uid/statuses")
                        trySend(Result.failure(err))
                    } else if (snap != null) {
                        val nowMillis = maxOf(
                            statusServerClock.currentServerTimeMillis() ?: 0L,
                            System.currentTimeMillis()
                        )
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
            if (closed) {
                reg.remove()
            } else {
                registration = reg
            }
        }
        val attachJob = launch {
            try {
                val syncedServerNow = withTimeoutOrNull(STATUS_CLOCK_SYNC_TIMEOUT_MS) {
                    statusServerClock.ensureSynced()
                }
                if (closed || !isActive) return@launch
                attachOwnStatusListener(computeStatusMinValidExpiry(syncedServerNow))
            } catch (e: CancellationException) {
                throw e
            } catch (error: Exception) {
                handleFirestoreError(error, OperationType.LIST, "users/$uid/statuses")
                trySend(Result.failure(error))
                close()
            }
        }
        awaitClose {
            closed = true
            attachJob.cancel()
            registration?.remove()
        }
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
        var closed = false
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
                        launch {
                            val syncedServerNow = withTimeoutOrNull(STATUS_CLOCK_SYNC_TIMEOUT_MS) {
                                statusServerClock.ensureSynced()
                            }
                            if (closed || !isActive) return@launch
                            val minValidExpiry = computeStatusMinValidExpiry(syncedServerNow)
                            newFriends.forEach { friendUid ->
                                if (closed || friendUid in statusRegistrations) return@forEach
                                var retriedFriendClock = false
                                fun attachFriendStatusListener(expiryBound: com.google.firebase.Timestamp) {
                                    if (closed) return
                                    val reg = firestore.collection("users").document(friendUid).collection("statuses")
                                        .whereGreaterThan("expiresAt", expiryBound)
                                        .addSnapshotListener { statusSnap, statusErr ->
                                            if (statusErr != null) {
                                                val isPermissionDenied =
                                                    statusErr.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED
                                                if (isPermissionDenied && !retriedFriendClock && !closed) {
                                                    retriedFriendClock = true
                                                    statusRegistrations.remove(friendUid)?.remove()
                                                    launch {
                                                        val freshServerNow = withTimeoutOrNull(STATUS_CLOCK_SYNC_TIMEOUT_MS) {
                                                            statusServerClock.ensureSynced(maxAgeMs = 0L)
                                                        }
                                                        if (closed || !isActive) return@launch
                                                        attachFriendStatusListener(computeStatusMinValidExpiry(freshServerNow))
                                                    }
                                                    return@addSnapshotListener
                                                }
                                                handleFirestoreError(statusErr, OperationType.LIST, "users/$friendUid/statuses")
                                                return@addSnapshotListener
                                            }
                                            if (statusSnap == null) return@addSnapshotListener
                                            launch {
                                                val profile = fetchPublicProfile(friendUid)
                                                val displayName = profile?.displayName ?: friendUid.take(8)
                                                val nowMillis = maxOf(
                                                    statusServerClock.currentServerTimeMillis() ?: 0L,
                                                    System.currentTimeMillis()
                                                )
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
                                    if (closed) {
                                        reg.remove()
                                    } else {
                                        statusRegistrations[friendUid] = reg
                                    }
                                }
                                attachFriendStatusListener(minValidExpiry)
                            }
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
        awaitClose {
            closed = true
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

    suspend fun loadApprovedReels(includePendingForAdmin: Boolean = false): Result<List<ReelItem>> =
        loadApprovedReelsPage(
            cursor = null,
            pageSize = com.walid.chat.core.playback.ReelsFeedEngine.DEFAULT_PAGE_SIZE,
            includePendingForAdmin = includePendingForAdmin
        ).map { it.items }

    suspend fun loadApprovedReelsPage(
        cursor: com.walid.chat.core.playback.ReelsFeedCursor? = null,
        pageSize: Int = com.walid.chat.core.playback.ReelsFeedEngine.DEFAULT_PAGE_SIZE,
        includePendingForAdmin: Boolean = false
    ): Result<com.walid.chat.core.playback.ReelsFeedPage> = safeFirestoreResult(
        op = OperationType.LIST,
        path = "reels"
    ) {
        val uid = requireUid()
        val safePageSize = com.walid.chat.core.playback.ReelsFeedEngine.clampPageSize(pageSize)
        val isInitialPage = cursor == null

        val (approved, mine, pending) = coroutineScope {
            val approvedDeferred = async {
                runCatching {
                    var q: Query = firestore.collection("reels")
                        .whereEqualTo("status", "approved")
                        .orderBy("createdAt", Query.Direction.DESCENDING)
                    if (cursor != null && cursor.createdAtMillis > 0L) {
                        q = q.startAfter(java.util.Date(cursor.createdAtMillis))
                    }
                    q.limit((safePageSize + 1).toLong()).getPreferServerWithCacheFallback()
                }.getOrElse {
                    // Fallback for environments missing composite index or legacy timestamp-less docs.
                    if (cursor != null) {
                        emptyList()
                    } else {
                        firestore.collection("reels")
                            .whereEqualTo("status", "approved")
                            .limit((safePageSize + 1).toLong())
                            .getPreferServerWithCacheFallback()
                    }
                }
            }
            val mineDeferred: Deferred<List<DocumentSnapshot>>? = if (isInitialPage) {
                async {
                    firestore.collection("reels")
                        .whereEqualTo("ownerUid", uid)
                        .limit(10)
                        .getPreferServerWithCacheFallback()
                }
            } else {
                null
            }
            val pendingDeferred: Deferred<List<DocumentSnapshot>>? = if (isInitialPage && includePendingForAdmin) {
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
                mineDeferred?.await().orEmpty(),
                pendingDeferred?.await().orEmpty()
            )
        }

        val hasMore = approved.size > safePageSize
        val pageApprovedDocs = if (hasMore) approved.take(safePageSize) else approved

        val visibleApproved = pageApprovedDocs.filter { doc ->
            com.walid.chat.core.playback.ReelsFeedEngine.isVisibleInPublicFeed(
                status = doc.getString("status"),
                publicationState = doc.getString("publicationState")
            )
        }
        val visibleMine = mine.filter { doc ->
            com.walid.chat.core.playback.ReelsFeedEngine.isVisibleInOwnerOrPendingFeed(
                status = doc.getString("status"),
                publicationState = doc.getString("publicationState")
            )
        }
        val visiblePending = pending.filter { doc ->
            com.walid.chat.core.playback.ReelsFeedEngine.isVisibleInOwnerOrPendingFeed(
                status = doc.getString("status"),
                publicationState = doc.getString("publicationState")
            )
        }
        val docs = (visibleApproved + visibleMine + visiblePending).distinctBy { it.id }
        val items = delegate.enrichReelsWithUserState(uid, docs)
        val lastApproved = pageApprovedDocs.lastOrNull()
        val nextCursor = if (hasMore && lastApproved != null) {
            val ts = lastApproved.getTimestamp("createdAt")?.toDate()?.time ?: 0L
            if (ts > 0L) {
                com.walid.chat.core.playback.ReelsFeedCursor(createdAtMillis = ts, lastDocId = lastApproved.id)
            } else {
                null
            }
        } else {
            null
        }
        com.walid.chat.core.playback.ReelsFeedPage(
            items = items,
            nextCursor = nextCursor,
            hasMore = hasMore && nextCursor != null
        )
    }

    private fun canFallbackToSparkFirestore(error: Throwable): Boolean =
        error is ImiApiException &&
            (error.isServerUnavailable || error.statusCode in setOf(404, 501, 503))

    suspend fun toggleReelLike(
        reelId: String,
        desiredLiked: Boolean? = null
    ): Result<Pair<Boolean, Int>> = safeFirestoreResult(
        op = OperationType.UPDATE,
        path = "reels/$reelId/likes"
    ) {
        val uid = requireUid()
        require(InputSanitizer.isSafeDocumentId(reelId)) { "معرّف المقطع غير صالح." }
        if (apiClient.isConfigured()) {
            try {
                val payload = mutableMapOf<String, Any>("reelId" to reelId)
                if (desiredLiked != null) payload["liked"] = desiredLiked
                val data = apiClient.postWithTokenRefresh(
                    path = "/api/v1/reels/like",
                    payloadJson = gson.toJson(payload),
                    fetchToken = { force -> fetchIdToken(force) }
                )
                val liked = data.get("liked")?.asBoolean == true
                val likesCount = (data.get("likesCount")?.asInt ?: 0).coerceAtLeast(0)
                return@safeFirestoreResult liked to likesCount
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                if (!canFallbackToSparkFirestore(error)) throw error
            }
        }
        val reelRef = firestore.collection("reels").document(reelId)
        val likeRef = reelRef.collection("likes").document(uid)
        firestore.runTransaction { tx ->
            val reelSnap = tx.get(reelRef)
            val likeSnap = tx.get(likeRef)
            val currentCount = (reelSnap.getLong("likesCount") ?: 0L).toInt().coerceAtLeast(0)
            val shouldLike = desiredLiked ?: !likeSnap.exists()
            if (shouldLike == likeSnap.exists()) {
                return@runTransaction likeSnap.exists() to currentCount
            }
            if (!shouldLike) {
                val nextCount = (currentCount - 1).coerceAtLeast(0)
                tx.delete(likeRef)
                tx.update(reelRef, "likesCount", nextCount)
                false to nextCount
            } else {
                val nextCount = currentCount + 1
                tx.set(
                    likeRef,
                    mapOf(
                        "uid" to uid,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
                tx.update(reelRef, "likesCount", nextCount)
                true to nextCount
            }
        }.await()
    }

    suspend fun addReelComment(
        reelId: String,
        text: String,
        clientCommentId: String? = null
    ): Result<Int> = safeFirestoreResult(
        op = OperationType.CREATE,
        path = "reels/$reelId/comments"
    ) {
        val uid = requireUid()
        require(InputSanitizer.isSafeDocumentId(reelId)) { "معرّف المقطع غير صالح." }
        val clean = text.trim()
        require(clean.isNotEmpty() && clean.length <= 400) { "التعليق يجب أن يكون بين حرف واحد و400 حرف." }
        val stableCommentId = clientCommentId?.trim()
            ?.takeIf { it.matches(Regex("^[A-Za-z0-9_-]{8,80}$")) }
            ?: "cmt_${UUID.randomUUID().toString().replace("-", "").take(24)}"
        if (apiClient.isConfigured()) {
            try {
                val data = apiClient.postWithTokenRefresh(
                    path = "/api/v1/reels/comment",
                    payloadJson = gson.toJson(
                        mapOf(
                            "reelId" to reelId,
                            "text" to clean,
                            "clientCommentId" to stableCommentId
                        )
                    ),
                    fetchToken = { force -> fetchIdToken(force) }
                )
                return@safeFirestoreResult (data.get("commentsCount")?.asInt ?: 0).coerceAtLeast(0)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                if (!canFallbackToSparkFirestore(error)) throw error
            }
        }
        val authorName = (auth.currentUser?.displayName?.trim()?.takeIf { it.isNotBlank() }
            ?: runCatching {
                firestore.collection("publicProfiles").document(uid).get().await().getString("displayName")
            }.getOrNull()?.trim()?.takeIf { it.isNotBlank() }
            ?: "IMI User").take(80)
        val reelRef = firestore.collection("reels").document(reelId)
        val commentRef = reelRef.collection("comments").document(stableCommentId)
        firestore.runTransaction { tx ->
            val reelSnap = tx.get(reelRef)
            val existingSnap = tx.get(commentRef)
            val currentComments = (reelSnap.getLong("commentsCount") ?: 0L).toInt().coerceAtLeast(0)
            if (existingSnap.exists()) {
                return@runTransaction currentComments
            }
            val nextComments = currentComments + 1
            tx.set(
                commentRef,
                mapOf(
                    "id" to stableCommentId,
                    "authorUid" to uid,
                    "authorName" to authorName,
                    "text" to clean,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            )
            tx.update(reelRef, "commentsCount", nextComments)
            nextComments
        }.await()
    }

    fun observeReelComments(reelId: String): Flow<List<ReelComment>> = delegate.observeReelComments(reelId)

    suspend fun recordReelView(reelId: String): Result<Int> = safeFirestoreResult(
        op = OperationType.CREATE,
        path = "reels/$reelId/views"
    ) {
        val uid = requireUid()
        require(InputSanitizer.isSafeDocumentId(reelId)) { "معرّف المقطع غير صالح." }
        if (apiClient.isConfigured()) {
            try {
                val data = apiClient.postWithTokenRefresh(
                    path = "/api/v1/reels/view",
                    payloadJson = gson.toJson(mapOf("reelId" to reelId)),
                    fetchToken = { force -> fetchIdToken(force) }
                )
                return@safeFirestoreResult (data.get("viewsCount")?.asInt ?: 0).coerceAtLeast(0)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                if (!canFallbackToSparkFirestore(error)) throw error
            }
        }
        val reelRef = firestore.collection("reels").document(reelId)
        val viewRef = reelRef.collection("views").document(uid)
        firestore.runTransaction { tx ->
            val reelSnap = tx.get(reelRef)
            val viewSnap = tx.get(viewRef)
            val currentViews = (reelSnap.getLong("viewsCount") ?: 0L).toInt().coerceAtLeast(0)
            if (viewSnap.exists()) {
                return@runTransaction currentViews
            }
            val nextViews = currentViews + 1
            tx.set(
                viewRef,
                mapOf(
                    "uid" to uid,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            )
            tx.update(reelRef, "viewsCount", nextViews)
            nextViews
        }.await()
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
        if (apiClient.isConfigured()) {
            try {
                val data = apiClient.postWithTokenRefresh(
                    path = "/api/v1/reels/follow",
                    payloadJson = gson.toJson(mapOf("targetUid" to targetUid)),
                    fetchToken = { force -> fetchIdToken(force) }
                )
                val following = data.get("following")?.asBoolean == true
                val followersCount = (data.get("followersCount")?.asInt ?: 0).coerceAtLeast(0)
                return@safeFirestoreResult following to followersCount
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                if (!canFallbackToSparkFirestore(error)) throw error
            }
        }
        val followingRef = firestore.collection("users").document(uid)
            .collection("following").document(targetUid)
        val publicSnap = runCatching {
            firestore.collection("publicProfiles").document(targetUid).get().await()
        }.getOrNull()
        val followersCount = (publicSnap?.getLong("followersCount") ?: 0L).toInt().coerceAtLeast(0)
        val isFollowingNow = runCatching { followingRef.get().await().exists() }.getOrDefault(false)
        if (isFollowingNow) {
            followingRef.delete().await()
            false to followersCount
        } else {
            followingRef.set(
                mapOf(
                    "uid" to targetUid,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            true to (followersCount + 1)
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

    suspend fun checkReelsUploadAvailability(): Boolean =
        !currentUid().isNullOrBlank() && (usesSparkReels || checkCloudReelStorageAvailable())

    suspend fun checkCloudReelStorageAvailable(): Boolean = runCatching {
        apiClient.isConfigured() && apiClient.fetchReelsUploadAvailable()
    }.getOrDefault(false)

    fun clearCachedReelMedia(context: Context, reel: ReelItem) {
        val rawPath = reel.mediaPath.trim()
        if (InputSanitizer.isAllowedExternalHttpsUrl(rawPath)) {
            com.walid.chat.core.media.ReelsVideoCache.evictKey(context.applicationContext, rawPath)
        }
        val reelId = parseSparkReelId(rawPath) ?: return
        runCatching {
            val cacheDir = java.io.File(context.applicationContext.cacheDir, SPARK_REEL_STREAM_CACHE_DIR)
            java.io.File(cacheDir, "$reelId.mp4").delete()
        }
    }

    suspend fun resolveReelPlayableUri(
        context: Context,
        reel: ReelItem
    ): Result<String> = runCatching {
        val rawPath = reel.mediaPath.trim()
        if (InputSanitizer.isAllowedExternalHttpsUrl(rawPath)) {
            return@runCatching rawPath
        }
        val reelId = parseSparkReelId(rawPath)
            ?: throw UnsupportedOperationException("عرض ملفات التخزين السحابي غير متاح حالياً.")
        val appCtx = context.applicationContext
        val cacheDir = java.io.File(appCtx.cacheDir, SPARK_REEL_STREAM_CACHE_DIR).apply {
            if (!exists()) mkdirs()
        }
        val finalFile = java.io.File(cacheDir, "$reelId.mp4")
        if (finalFile.exists()) {
            if (finalFile.length() >= 32L) {
                return@runCatching Uri.fromFile(finalFile).toString()
            }
            runCatching { finalFile.delete() }
        }
        val reelDocRef = firestore.collection("reels").document(reelId)
        val metadata = kotlinx.coroutines.withTimeout(12_000L) { reelDocRef.get().await() }
        val expectedCount = metadata.getLong("chunkCount") ?: 0L
        val expectedBytes = metadata.getLong("byteSize") ?: 0L
        val chunksSnap = kotlinx.coroutines.withTimeout(25_000L) {
            reelDocRef.collection("chunks")
                .orderBy("index", Query.Direction.ASCENDING)
                .limit(MAX_SPARK_REEL_CHUNKS + 1L)
                .get()
                .await()
        }
        val tmpFile = java.io.File(cacheDir, "$reelId.${UUID.randomUUID()}.tmp")
        withContext(Dispatchers.IO) {
            try {
                tmpFile.outputStream().buffered().use { out ->
                    val chunks = chunksSnap.documents.asSequence().map { doc ->
                        doc.getLong("index") to doc.getString("data")
                    }
                    SparkReelTransfer.decode(expectedBytes, expectedCount, chunks, out)
                }
                // Rename in the same directory so other players never see a partially copied file.
                if (!tmpFile.renameTo(finalFile)) throw IOException("تعذر حفظ الفيديو المؤقت.")
            } finally {
                if (tmpFile.exists()) tmpFile.delete()
            }
        }
        Uri.fromFile(finalFile).toString()
    }

    suspend fun publishReelWithUrl(
        videoUrl: String,
        caption: String,
        ownerHandle: String
    ): Result<String> = safeFirestoreResult(
        op = OperationType.CREATE,
        path = "reels"
    ) {
        val uid = requireUid()
        val cleanUrl = videoUrl.trim()
        require(cleanUrl.startsWith("https://") && cleanUrl.length in 12..1000) {
            "رابط الفيديو يجب أن يبدأ بـ https:// وأن يكون صالحاً."
        }
        val reelDocRef = firestore.collection("reels").document()
        val data = hashMapOf<String, Any>(
            "ownerUid" to uid,
            "caption" to caption.trim().take(300),
            "videoUrl" to cleanUrl,
            "contentType" to "video/mp4",
            "status" to "approved",
            "likesCount" to 0,
            "commentsCount" to 0,
            "viewsCount" to 0,
            "durationSec" to 30,
            "createdAt" to FieldValue.serverTimestamp()
        )
        if (ownerHandle.isNotBlank()) {
            data["ownerHandle"] = ownerHandle.trim().take(40)
        }
        reelDocRef.set(data).await()
        reelDocRef.id
    }

    suspend fun uploadSparkReelFile(
        file: java.io.File,
        contentType: String = "video/mp4",
        caption: String,
        durationSec: Int = 0,
        ownerHandle: String = "",
        onProgress: (Float) -> Unit = {}
    ): Result<String> = safeFirestoreResult(
        op = OperationType.CREATE,
        path = "reels"
    ) {
        val uid = requireUid()
        if (!file.exists() || file.length() <= 0L) {
            throw com.walid.chat.core.ReelUploadDiagnosticException(
                diagnosticCode = com.walid.chat.core.ReelUploadDiagnostics.CODE_INVALID_MEDIA,
                stage = "spark_preflight"
            )
        }
        val byteSize = file.length()
        if (byteSize > MAX_SPARK_REEL_BYTES) {
            throw com.walid.chat.core.ReelUploadDiagnosticException(
                diagnosticCode = com.walid.chat.core.ReelUploadDiagnostics.CODE_UPLOAD_TOO_LARGE,
                stage = "spark_size"
            )
        }
        val chunkCount = ((byteSize + SPARK_REEL_CHUNK_BYTES - 1L) / SPARK_REEL_CHUNK_BYTES)
            .toInt()
            .coerceAtLeast(1)
        if (chunkCount > MAX_SPARK_REEL_CHUNKS) {
            throw com.walid.chat.core.ReelUploadDiagnosticException(
                diagnosticCode = com.walid.chat.core.ReelUploadDiagnostics.CODE_UPLOAD_TOO_LARGE,
                stage = "spark_chunks"
            )
        }
        val context = appContext ?: runCatching { firestore.app.applicationContext }.getOrNull()
        if (context != null && !com.walid.chat.core.NetworkMonitor.isOnline(context)) {
            throw com.walid.chat.core.ReelUploadDiagnosticException(
                diagnosticCode = com.walid.chat.core.ReelUploadDiagnostics.CODE_NETWORK,
                stage = "spark_preflight"
            )
        }

        val cleanMime = when (contentType.lowercase().trim()) {
            "video/webm" -> "video/webm"
            else -> "video/mp4"
        }
        val reelDocRef = firestore.collection("reels").document()
        val reelId = reelDocRef.id
        onProgress(0.03f)

        val draftPayload = hashMapOf<String, Any>(
            "ownerUid" to uid,
            "caption" to caption.trim().take(300),
            "videoUrl" to buildSparkReelUri(reelId),
            "contentType" to cleanMime,
            "status" to "uploading",
            "storageMode" to "firestore_chunks",
            "chunkCount" to chunkCount,
            "byteSize" to byteSize.toInt(),
            "likesCount" to 0,
            "commentsCount" to 0,
            "viewsCount" to 0,
            "durationSec" to durationSec.coerceIn(0, 180),
            "createdAt" to FieldValue.serverTimestamp()
        )
        val cleanHandle = ownerHandle.trim().take(40)
        if (cleanHandle.isNotBlank()) {
            draftPayload["ownerHandle"] = cleanHandle
        }

        fun chunk(index: Int) = reelDocRef.collection("chunks")
            .document("chunk_${index.toString().padStart(2, '0')}")
        SparkReelTransfer.upload(
            file = file, bytes = byteSize, count = chunkCount,
            createDraft = { reelDocRef.set(draftPayload).await() },
            writeChunk = { index, data ->
                chunk(index).set(mapOf("index" to index, "data" to data)).await()
            },
            publish = { reelDocRef.update("status", "approved").await() },
            discard = { attempted ->
                // Known draft IDs allow cleanup to queue offline without a blocking collection query.
                val batch = firestore.batch()
                repeat(attempted) { batch.delete(chunk(it)) }
                batch.delete(reelDocRef)
                batch.commit().await()
            },
            onProgress = onProgress
        )
        reelId
    }

    suspend fun uploadAndSubmitReel(
        videoUri: Uri,
        contentType: String,
        caption: String,
        durationSec: Int = 0,
        ownerHandle: String = "",
        onProgress: (Float) -> Unit = {}
    ): Result<String> = safeFirestoreResult(
        op = OperationType.CREATE,
        path = "reels"
    ) {
        requireUid()
        val context = appContext ?: runCatching { firestore.app.applicationContext }.getOrNull()
            ?: throw com.walid.chat.core.ReelUploadDiagnosticException(
                diagnosticCode = com.walid.chat.core.ReelUploadDiagnostics.CODE_INVALID_MEDIA,
                stage = "context"
            )
        if (!com.walid.chat.core.NetworkMonitor.isOnline(context)) {
            throw com.walid.chat.core.ReelUploadDiagnosticException(
                diagnosticCode = com.walid.chat.core.ReelUploadDiagnostics.CODE_NETWORK,
                stage = "preflight"
            )
        }
        if (usesSparkReels) {
            val tempFile = java.io.File(context.cacheDir, "spark_reel_${UUID.randomUUID()}.mp4")
            return@safeFirestoreResult try {
                withContext(Dispatchers.IO) {
                    val stream = context.contentResolver.openInputStream(videoUri)
                        ?: throw com.walid.chat.core.ReelUploadDiagnosticException(
                            diagnosticCode = com.walid.chat.core.ReelUploadDiagnostics.CODE_INVALID_MEDIA,
                            stage = "spark_read"
                        )
                    stream.use { input ->
                        java.io.FileOutputStream(tempFile).use { out ->
                            val buf = ByteArray(16 * 1024)
                            var total = 0L
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                total += read
                                if (total > MAX_SPARK_REEL_BYTES) {
                                    throw com.walid.chat.core.ReelUploadDiagnosticException(
                                        diagnosticCode = com.walid.chat.core.ReelUploadDiagnostics.CODE_UPLOAD_TOO_LARGE,
                                        stage = "spark_copy"
                                    )
                                }
                                out.write(buf, 0, read)
                            }
                        }
                    }
                }
                uploadSparkReelFile(
                    file = tempFile,
                    contentType = contentType,
                    caption = caption,
                    durationSec = durationSec,
                    ownerHandle = ownerHandle,
                    onProgress = onProgress
                ).getOrThrow()
            } finally {
                runCatching { tempFile.delete() }
            }
        }
        val tokenAvailable = runCatching { fetchIdToken(false) }.getOrNull()?.isNotBlank() == true ||
            runCatching { fetchIdToken(true) }.getOrNull()?.isNotBlank() == true
        if (!tokenAvailable) {
            throw com.walid.chat.core.ReelUploadDiagnosticException(
                diagnosticCode = com.walid.chat.core.ReelUploadDiagnostics.CODE_UNAUTHENTICATED,
                stage = "preflight"
            )
        }
        if (!checkCloudReelStorageAvailable()) {
            throw com.walid.chat.core.ReelUploadDiagnosticException(
                diagnosticCode = com.walid.chat.core.ReelUploadDiagnostics.CODE_CLOUDINARY_UNAVAILABLE,
                stage = "preflight"
            )
        }
        executeReelUploadPipeline(
            context = context,
            videoUri = videoUri,
            contentType = contentType,
            caption = caption,
            fetchToken = { force -> fetchIdToken(force) },
            onProgress = onProgress
        )
    }


    private suspend fun deleteReelChunksAndDoc(reelDocRef: DocumentReference) {
        val chunks = runCatching { reelDocRef.collection("chunks").get().await().documents }.getOrDefault(emptyList())
        chunks.chunked(20).forEach { group ->
            val batch = firestore.batch()
            group.forEach { batch.delete(it.reference) }
            runCatching { batch.commit().await() }
        }
        reelDocRef.delete().await()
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
        val prepareResponse = try {
            apiClient.postWithTokenRefresh(
                path = "/api/v1/reels/prepare",
                payloadJson = preparePayload,
                fetchToken = fetchToken
            )
        } catch (err: Throwable) {
            if (err is CancellationException && err !is kotlinx.coroutines.TimeoutCancellationException) {
                throw err
            }
            val code = if (err is ImiApiException) {
                val mapped = com.walid.chat.core.ReelUploadDiagnostics.classifyHttpStatus(err.statusCode, err.message)
                if (mapped == com.walid.chat.core.ReelUploadDiagnostics.CODE_BASE) {
                    com.walid.chat.core.ReelUploadDiagnostics.CODE_DRAFT_FAILED
                } else {
                    mapped
                }
            } else {
                com.walid.chat.core.ReelUploadDiagnostics.classifyFailureCode(err)
            }
            throw com.walid.chat.core.ReelUploadDiagnosticException(
                diagnosticCode = code,
                stage = "prepare",
                cause = err
            )
        }
        val storagePath = prepareResponse.get("storagePath")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
        val uploadUrl = prepareResponse.get("uploadUrl")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        val uploadParams = prepareResponse.get("uploadParams")?.takeIf { it.isJsonObject }?.asJsonObject

        // 2. Ensure cloud upload target is enabled and HTTPS
        if (uploadUrl.isBlank() || uploadParams == null) {
            throw com.walid.chat.core.ReelUploadDiagnosticException(
                diagnosticCode = com.walid.chat.core.ReelUploadDiagnostics.CODE_CLOUDINARY_UNAVAILABLE,
                stage = "prepare"
            )
        }
        val parsedUploadUrl = uploadUrl.toHttpUrlOrNull()
            ?.takeIf { it.isHttps }
            ?: throw com.walid.chat.core.ReelUploadDiagnosticException(
                diagnosticCode = com.walid.chat.core.ReelUploadDiagnostics.CODE_CLOUDINARY_UNAVAILABLE,
                stage = "prepare"
            )

        val apiKey = uploadParams.get("apiKey")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        val timestamp = uploadParams.get("timestamp")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        val folder = uploadParams.get("folder")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        val publicId = uploadParams.get("publicId")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        val signature = uploadParams.get("signature")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        val signatureExpiresAtSec = (
            prepareResponse.get("signatureExpiresAt")?.takeIf { !it.isJsonNull }?.asLong
                ?: uploadParams.get("signatureExpiresAt")?.takeIf { !it.isJsonNull }?.asLong
                ?: 0L
            )
        if (apiKey.isBlank() || timestamp.isBlank() || folder.isBlank() || publicId.isBlank() || signature.isBlank()) {
            throw com.walid.chat.core.ReelUploadDiagnosticException(
                diagnosticCode = com.walid.chat.core.ReelUploadDiagnostics.CODE_CLOUDINARY_UNAVAILABLE,
                stage = "prepare"
            )
        }
        if (signatureExpiresAtSec > 0L && (System.currentTimeMillis() / 1000L) > signatureExpiresAtSec) {
            throw com.walid.chat.core.ReelUploadDiagnosticException(
                diagnosticCode = com.walid.chat.core.ReelUploadDiagnostics.CODE_SIGNATURE_EXPIRED,
                stage = "prepare"
            )
        }

        // 3. Stream multipart binary upload to Cloudinary with live progress, bounded retries & coroutine cancellation
        val activeCoroutineContext = kotlin.coroutines.coroutineContext
        val fileMediaType = uploadPartMime.toMediaType()
        val client = uploadHttpClient ?: defaultMediaUploadHttpClient

        suspend fun cleanupOrphanedCloudReel() {
            withContext(NonCancellable) {
                runCatching {
                    apiClient.postWithTokenRefresh(
                        path = "/api/v1/reels/delete",
                        payloadJson = gson.toJson(mapOf("reelId" to reelId)),
                        fetchToken = fetchToken
                    )
                }
                runCatching {
                    apiClient.postWithTokenRefresh(
                        path = "/api/v1/reels/cleanup",
                        payloadJson = "{}",
                        fetchToken = fetchToken
                    )
                }
            }
        }

        val maxUploadAttempts = 3
        val uploadBodyText = try {
            var attempt = 0
            var bodyResult: String? = null
            var lastUploadErr: Throwable? = null
            while (attempt < maxUploadAttempts && bodyResult == null) {
                attempt += 1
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

                try {
                    bodyResult = withContext(Dispatchers.IO) {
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
                                            val errDetail = runCatching {
                                                JsonParser.parseString(rawBody).asJsonObject
                                                    .getAsJsonObject("error")
                                                    ?.get("message")
                                                    ?.asString
                                                    ?.trim()
                                            }.getOrNull().orEmpty()
                                            val errMsg = if (errDetail.isNotBlank()) {
                                                "تعذر رفع الفيديو إلى الخادم السحابي: $errDetail"
                                            } else {
                                                "تعذر إكمال رفع الفيديو إلى الخادم (رمز ${res.code})."
                                            }
                                            if (cont.isActive) {
                                                cont.resumeWithException(
                                                    ImiApiException(
                                                        message = errMsg,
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
                } catch (err: Throwable) {
                    if (err is CancellationException && err !is kotlinx.coroutines.TimeoutCancellationException) {
                        throw err
                    }
                    lastUploadErr = err
                    val statusCode = (err as? ImiApiException)?.statusCode
                    val retryable = if (statusCode != null) {
                        com.walid.chat.core.ReelUploadDiagnostics.isRetryableHttpStatus(statusCode)
                    } else {
                        err !is ImiApiException || err.isServerUnavailable
                    }
                    if (attempt >= maxUploadAttempts || !retryable) {
                        throw err
                    }
                    kotlinx.coroutines.delay(
                        com.walid.chat.core.ReelUploadDiagnostics.computeBackoffDelayMs(
                            attempt = attempt,
                            baseDelayMs = 800L,
                            maxDelayMs = 10_000L,
                            jitterRatio = kotlin.random.Random.nextDouble()
                        )
                    )
                }
            }
            bodyResult ?: throw (lastUploadErr ?: IOException("تعذر رفع الفيديو."))
        } catch (t: Throwable) {
            cleanupOrphanedCloudReel()
            if (t is CancellationException && t !is kotlinx.coroutines.TimeoutCancellationException) {
                throw t
            }
            val code = if (t is ImiApiException) {
                if (t.statusCode != null) {
                    com.walid.chat.core.ReelUploadDiagnostics.classifyHttpStatus(t.statusCode, t.message)
                } else {
                    com.walid.chat.core.ReelUploadDiagnostics.CODE_NETWORK
                }
            } else {
                com.walid.chat.core.ReelUploadDiagnostics.classifyFailureCode(t)
            }
            throw com.walid.chat.core.ReelUploadDiagnosticException(
                diagnosticCode = code,
                stage = "upload",
                cause = t
            )
        }

        val uploadJson = runCatching { JsonParser.parseString(uploadBodyText).asJsonObject }.getOrNull()
        val secureUrl = uploadJson?.get("secure_url")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        val parsedSecureUrl = secureUrl.toHttpUrlOrNull()
        if (secureUrl.isBlank() || parsedSecureUrl == null || !parsedSecureUrl.isHttps) {
            cleanupOrphanedCloudReel()
            throw com.walid.chat.core.ReelUploadDiagnosticException(
                diagnosticCode = com.walid.chat.core.ReelUploadDiagnostics.CODE_VERIFICATION_FAILED,
                stage = "upload_response"
            )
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
        try {
            apiClient.postWithTokenRefresh(
                path = "/api/v1/reels/submit",
                payloadJson = submitPayload,
                fetchToken = fetchToken
            )
        } catch (t: Throwable) {
            if (t is CancellationException && t !is kotlinx.coroutines.TimeoutCancellationException) {
                throw t
            }
            val statusCode = (t as? ImiApiException)?.statusCode
            // Only delete draft on definitive client rejection (400/403/404); leave intact on timeout/5xx/network for idempotent retry.
            if (statusCode in setOf(400, 403, 404)) {
                cleanupOrphanedCloudReel()
            }
            val code = if (t is ImiApiException && statusCode != null) {
                com.walid.chat.core.ReelUploadDiagnostics.classifyHttpStatus(statusCode, t.message)
            } else {
                com.walid.chat.core.ReelUploadDiagnostics.CODE_VERIFICATION_FAILED
            }
            throw com.walid.chat.core.ReelUploadDiagnosticException(
                diagnosticCode = code,
                stage = "submit",
                cause = t
            )
        }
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
        val reelRef = firestore.collection("reels").document(reelId)
        val snap = runCatching { reelRef.get().await() }.getOrNull()
        val isSparkChunked = snap?.getString("storageMode") == "firestore_chunks" ||
            parseSparkReelId(snap?.getString("videoUrl").orEmpty()) != null

        var deletedRemotely = false
        if (!isSparkChunked && apiClient.isConfigured()) {
            try {
                apiClient.postWithTokenRefresh(
                    path = "/api/v1/reels/delete",
                    payloadJson = gson.toJson(mapOf("reelId" to reelId)),
                    fetchToken = { force -> fetchIdToken(force) }
                )
                deletedRemotely = true
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                val canFallback = error is ImiApiException &&
                    (error.isServerUnavailable || error.statusCode in setOf(404, 503))
                if (!canFallback) throw error
            }
        }
        if (!deletedRemotely) {
            deleteReelChunksAndDoc(reelRef)
        }
        appContext?.let { ctx ->
            runCatching {
                java.io.File(ctx.applicationContext.cacheDir, "$SPARK_REEL_STREAM_CACHE_DIR/$reelId.mp4").delete()
            }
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
                .whereEqualTo("needsReview", false)
                .whereIn("type", allowedTypes.toList())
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
        private const val STATUS_CLOCK_SYNC_TIMEOUT_MS = 5_000L
        internal const val STATUS_EXPIRY_QUERY_SAFETY_MARGIN_MS = 300_000L
        internal const val MAX_SPARK_REEL_BYTES: Long = 12L * 1024L * 1024L
        internal const val SPARK_REEL_CHUNK_BYTES: Int = 450_000
        internal const val MAX_SPARK_REEL_CHUNKS: Int = 30
        internal const val REEL_DRAFT_TIMEOUT_MS: Long = 20_000L
        internal const val REEL_CHUNK_TIMEOUT_MS: Long = 25_000L
        internal const val REEL_VERIFY_TIMEOUT_MS: Long = 15_000L
        private const val SPARK_REEL_URI_PREFIX = "imi://firestore/reels/"
        private const val SPARK_REEL_STREAM_CACHE_DIR = "imi_reels_stream_v2"

        internal fun buildSparkReelUri(reelId: String): String = "$SPARK_REEL_URI_PREFIX${reelId.trim()}"

        internal fun parseSparkReelId(mediaPath: String): String? {
            val clean = mediaPath.trim()
            if (!clean.startsWith(SPARK_REEL_URI_PREFIX)) return null
            val candidate = clean.removePrefix(SPARK_REEL_URI_PREFIX).trim()
            return candidate.takeIf { InputSanitizer.isSafeDocumentId(it) }
        }

        internal fun splitIntoBase64Chunks(bytes: ByteArray, chunkSize: Int = SPARK_REEL_CHUNK_BYTES): List<String> {
            require(bytes.isNotEmpty()) { "Video payload is empty." }
            require(bytes.size.toLong() <= MAX_SPARK_REEL_BYTES) { "Video payload exceeds Spark limit." }
            require(chunkSize > 0) { "Invalid chunk size." }
            val encoder = java.util.Base64.getEncoder()
            val chunks = ArrayList<String>((bytes.size + chunkSize - 1) / chunkSize)
            var offset = 0
            while (offset < bytes.size) {
                val end = minOf(offset + chunkSize, bytes.size)
                chunks += encoder.encodeToString(bytes.copyOfRange(offset, end))
                offset = end
            }
            return chunks
        }

        internal fun computeStatusMinValidExpiry(
            serverNowMillis: Long?,
            deviceNowMillis: Long = System.currentTimeMillis()
        ): com.google.firebase.Timestamp {
            val anchorMillis = maxOf(serverNowMillis ?: 0L, deviceNowMillis)
            return com.google.firebase.Timestamp(
                java.util.Date(anchorMillis + STATUS_EXPIRY_QUERY_SAFETY_MARGIN_MS)
            )
        }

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
