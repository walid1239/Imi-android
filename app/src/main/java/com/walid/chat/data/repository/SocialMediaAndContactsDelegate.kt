package com.walid.chat.data.repository

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.gson.Gson
import com.walid.chat.core.DeviceContact
import com.walid.chat.core.InputSanitizer
import com.walid.chat.core.MatchedImiContact
import com.walid.chat.core.OperationType
import com.walid.chat.core.PhoneDirectoryPreferences
import com.walid.chat.core.PrivacyAndNotificationSettings
import com.walid.chat.core.PrivacyPreferences
import com.walid.chat.core.ProfileSearchMatcher
import com.walid.chat.core.ReelComment
import com.walid.chat.core.ReelsEngagementPreferences
import com.walid.chat.core.UserProfileCachePreferences
import com.walid.chat.core.handleFirestoreError
import com.walid.chat.data.model.PublicProfile
import com.walid.chat.data.model.ReelItem
import com.walid.chat.data.model.UserProfileData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.util.Locale

internal class SocialMediaAndContactsDelegate(
    private val auth: FirebaseAuth,
    private val firestore: FirebaseFirestore,
    private val apiClient: ImiApiClient,
    private val profileCache: PublicProfileCache,
    private val gson: Gson,
    private val fetchIdToken: suspend (Boolean) -> String?
) {
    suspend fun syncFullProfile(
        context: Context?,
        uid: String,
        displayName: String,
        username: String,
        city: String,
        bio: String,
        languages: List<String>,
        privacy: PrivacyAndNotificationSettings,
        previousProfile: UserProfileData?,
        explicitPhoneE164: String = ""
    ): UserProfileData {
        val cleanName = displayName.trim()
        require(cleanName.length in 2..60) { "الاسم الظاهر يجب أن يكون بين حرفين و60 حرفاً" }
        val cleanHandle = username.trim().removePrefix("@").lowercase(Locale.ROOT)
        if (cleanHandle.isNotEmpty()) {
            require(cleanHandle.matches(Regex("^[a-z0-9_]{3,24}$"))) {
                "اسم المستخدم يجب أن يكون بين 3 و24 حرفاً إنجليزياً أو رقماً أو _"
            }
        }
        val cleanCity = city.trim().take(80)
        val cleanBio = bio.trim().take(300)
        val cleanLangs = languages.distinct().take(10).ifEmpty { listOf("العربية") }

        val phoneHash = PhoneDirectoryPreferences.normalizeToE164(explicitPhoneE164)
            .takeIf { it.isNotBlank() }
            ?.let { PhoneDirectoryPreferences.sha256Hex(it) }
            ?: context?.let { ctx ->
                val phone = PhoneDirectoryPreferences.getPhone(ctx, uid)
                if (phone.isNotBlank()) PhoneDirectoryPreferences.sha256Hex(phone) else ""
            }.orEmpty()

        suspend fun writeProfileToSparkFirestore() {
            val now = com.google.firebase.firestore.FieldValue.serverTimestamp()
            val tokens = ProfileSearchMatcher.buildSearchTokens(cleanName, cleanHandle)
            val userRef = firestore.collection("users").document(uid)
            if (phoneHash.isNotBlank()) {
                val existingUserSnap = runCatching { userRef.get().await() }.getOrNull()
                val existingUserHash = existingUserSnap?.getString("phoneHash")?.trim()?.lowercase(Locale.ROOT).orEmpty()
                if (existingUserHash.isNotBlank() && existingUserHash != phoneHash) {
                    throw IllegalStateException("لا يمكن تغيير رقم الهاتف بعد ربطه بالحساب.")
                }
            }
            val batch = firestore.batch()
            val userPayload = linkedMapOf<String, Any>(
                "displayName" to cleanName,
                "username" to cleanHandle,
                "city" to cleanCity,
                "bio" to cleanBio,
                "languages" to cleanLangs,
                "showOnlineStatus" to privacy.showOnlineStatus,
                "showLastSeen" to privacy.showLastSeen,
                "showReadReceipts" to privacy.showReadReceipts,
                "phoneDiscoverable" to privacy.phoneDiscoverable,
                "pushMessagesEnabled" to privacy.pushMessagesEnabled,
                "pushCallsEnabled" to privacy.pushCallsEnabled,
                "updatedAt" to now
            )
            if (phoneHash.isNotBlank()) {
                userPayload["phoneHash"] = phoneHash
                userPayload["phonePromptCompleted"] = true
            }
            batch.set(
                userRef,
                userPayload,
                com.google.firebase.firestore.SetOptions.merge()
            )
            batch.set(
                firestore.collection("publicProfiles").document(uid),
                mapOf(
                    "uid" to uid,
                    "displayName" to cleanName,
                    "city" to cleanCity,
                    "searchTokens" to tokens,
                    "updatedAt" to now
                ),
                com.google.firebase.firestore.SetOptions.merge()
            )
            batch.commit().await()
        }

        var cloudSyncConfirmed = false
        if (apiClient.isConfigured()) {
            try {
                val reply = apiClient.postWithTokenRefresh(
                    path = "/api/v1/users/profile",
                    payloadJson = gson.toJson(
                        mapOf(
                            "displayName" to cleanName,
                            "username" to cleanHandle,
                            "city" to cleanCity,
                            "bio" to cleanBio,
                            "languages" to cleanLangs,
                            "showOnlineStatus" to privacy.showOnlineStatus,
                            "showLastSeen" to privacy.showLastSeen,
                            "showReadReceipts" to privacy.showReadReceipts,
                            "phoneDiscoverable" to privacy.phoneDiscoverable,
                            "pushMessagesEnabled" to privacy.pushMessagesEnabled,
                            "pushCallsEnabled" to privacy.pushCallsEnabled,
                            "phoneHash" to phoneHash
                        )
                    ),
                    fetchToken = fetchIdToken
                )
                if (explicitPhoneE164.isNotBlank()) {
                    val serverUid = reply.get("uid")?.takeUnless { it.isJsonNull }?.asString
                    val status = reply.get("phoneVerificationStatus")?.takeUnless { it.isJsonNull }?.asString
                    check(serverUid == null || serverUid == uid) { "تعذر تأكيد ربط رقم الهاتف." }
                    if (serverUid == null || status != "PHONE_LINKED") {
                        // Older API versions may only acknowledge a profile update.
                        val saved = firestore.collection("users").document(uid)
                            .get(com.google.firebase.firestore.Source.SERVER).await()
                        check(saved.getString("phoneHash") == phoneHash &&
                            saved.getBoolean("phonePromptCompleted") == true
                        ) { "تعذر تأكيد ربط رقم الهاتف." }
                    }
                }
                cloudSyncConfirmed = true
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                val canFallback = error is ImiApiException &&
                    (error.isServerUnavailable || error.statusCode in setOf(404, 501, 503)) &&
                    explicitPhoneE164.isNullOrBlank()
                if (!canFallback) throw error
                writeProfileToSparkFirestore()
                cloudSyncConfirmed = true
            }
        } else {
            writeProfileToSparkFirestore()
            cloudSyncConfirmed = true
        }

        val updated = UserProfileData(
            uid = uid,
            displayName = cleanName,
            username = cleanHandle,
            city = cleanCity,
            bio = cleanBio,
            languages = cleanLangs,
            photoPath = previousProfile?.photoPath,
            role = previousProfile?.role ?: "student",
            isTeacher = previousProfile?.isTeacher ?: false,
            showOnlineStatus = privacy.showOnlineStatus,
            showLastSeen = privacy.showLastSeen,
            showReadReceipts = privacy.showReadReceipts,
            phoneDiscoverable = privacy.phoneDiscoverable,
            pushMessagesEnabled = privacy.pushMessagesEnabled,
            pushCallsEnabled = privacy.pushCallsEnabled
        )

        profileCache.invalidate(uid)
        profileCache.put(
            uid,
            PublicProfile(
                uid = uid,
                displayName = cleanName,
                photoPath = updated.photoPath,
                city = cleanCity.takeIf { it.isNotBlank() },
                username = cleanHandle.takeIf { it.isNotBlank() }
            )
        )
        context?.let { ctx ->
            PrivacyPreferences.save(ctx, uid, privacy)
            UserProfileCachePreferences.save(ctx, updated)
            if (phoneHash.isNotBlank()) {
                PhoneDirectoryPreferences.markPhonePromptCompleted(ctx, uid)
                PhoneDirectoryPreferences.markPhoneCloudSynced(
                    ctx,
                    uid,
                    cloudSyncConfirmed
                )
            }
        }
        return updated
    }

    suspend fun matchContactsWithServer(
        deviceContacts: List<DeviceContact>,
        query: String,
        defaultCountryCode: String = "+212"
    ): Pair<List<MatchedImiContact>, Boolean> {
        if (deviceContacts.isEmpty()) return emptyList<MatchedImiContact>() to true
        val byHash = deviceContacts.associateBy { it.phoneHash }
        val hashes = byHash.keys.filter { it.matches(Regex("^[a-f0-9]{64}$")) }.distinct()
        if (hashes.isEmpty()) return emptyList<MatchedImiContact>() to true

        fun filterMatchedContacts(matched: List<MatchedImiContact>, rawQuery: String): List<MatchedImiContact> {
            val cleanQuery = rawQuery.trim()
            if (cleanQuery.isBlank()) {
                return matched.sortedBy { it.displayName.lowercase(Locale.getDefault()) }
            }
            val queryHashes = if (cleanQuery.any { it.isDigit() }) {
                PhoneDirectoryPreferences.generateE164Candidates(cleanQuery, defaultCountryCode)
                    .map { PhoneDirectoryPreferences.sha256Hex(it) }
                    .toSet()
            } else {
                emptySet()
            }
            val queryDigits = cleanQuery.mapNotNull { ch ->
                when (ch) {
                    in '0'..'9' -> ch
                    in '\u0660'..'\u0669' -> ('0'.code + (ch.code - '\u0660'.code)).toChar()
                    in '\u06F0'..'\u06F9' -> ('0'.code + (ch.code - '\u06F0'.code)).toChar()
                    else -> null
                }
            }.joinToString("")
            return matched.filter { item ->
                val contact = byHash[item.phoneHash]
                item.displayName.contains(cleanQuery, ignoreCase = true) ||
                    item.localContactName.contains(cleanQuery, ignoreCase = true) ||
                    item.username.contains(cleanQuery.removePrefix("@"), ignoreCase = true) ||
                    item.phoneHash in queryHashes ||
                    (queryDigits.length >= 6 && contact?.normalizedPhone?.filter(Char::isDigit)?.endsWith(queryDigits.takeLast(9)) == true)
            }.sortedBy { it.displayName.lowercase(Locale.getDefault()) }
        }

        // BUG-007: Contact matching and phone lookup must go through the server HMAC API only.
        // Never enumerate phoneDirectory directly from the client.
        if (!apiClient.isConfigured()) {
            return emptyList<MatchedImiContact>() to false
        }

        val allMatched = mutableListOf<MatchedImiContact>()
        var anyConfigured = false
        // 100 fixed-width hashes plus the JSON envelope use 6717 bytes.
        for (hashBatch in hashes.chunked(100)) {
            val data = try {
                apiClient.postWithTokenRefresh(
                    path = "/api/v1/contacts/match",
                    payloadJson = gson.toJson(mapOf("phoneHashes" to hashBatch)),
                    fetchToken = fetchIdToken
                )
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                if (error is ImiApiException && (error.isServerUnavailable || error.statusCode in setOf(404, 501, 503))) {
                    return emptyList<MatchedImiContact>() to false
                }
                throw error
            }
            if (data.get("configured")?.takeIf { !it.isJsonNull }?.asBoolean == true) {
                anyConfigured = true
            }
            val matchesJson = data.getAsJsonArray("matches")
            matchesJson?.forEach { elem ->
                val obj = elem.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
                val uid = obj.get("uid")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                val phoneHash = obj.get("phoneHash")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                if (uid.isBlank() || phoneHash.isBlank()) return@forEach
                val localContact = byHash[phoneHash]
                val displayName = obj.get("displayName")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                val username = obj.get("username")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                allMatched += MatchedImiContact(
                    uid = uid,
                    displayName = displayName.ifBlank { localContact?.name ?: "IMI User" },
                    localContactName = localContact?.name.orEmpty(),
                    photoPath = null,
                    phoneHash = phoneHash,
                    username = username
                )
            }
        }
        val distinctMatched = allMatched.distinctBy { it.uid }
        return filterMatchedContacts(distinctMatched, query) to anyConfigured
    }

    suspend fun findUserByPhoneNumber(
        rawPhone: String,
        defaultCountryCode: String = "+212"
    ): Result<PublicProfile?> = try {
        val candidates = PhoneDirectoryPreferences.generateE164Candidates(rawPhone, defaultCountryCode)
        if (candidates.isEmpty()) {
            Result.success(null)
        } else if (!apiClient.isConfigured()) {
            Result.failure(
                ImiApiException(
                    message = "خدمة البحث برقم الهاتف غير متاحة حالياً.",
                    isServerUnavailable = true
                )
            )
        } else {
            val myUid = auth.currentUser?.uid.orEmpty()
            val candidateHashes = candidates.mapNotNull { e164 ->
                PhoneDirectoryPreferences.sha256Hex(e164).takeIf { it.matches(Regex("^[a-f0-9]{64}$")) }
                    ?.let { e164 to it }
            }
            if (candidateHashes.isEmpty()) {
                Result.success(null)
            } else {
                val data = apiClient.postWithTokenRefresh(
                    path = "/api/v1/contacts/match",
                    payloadJson = gson.toJson(mapOf("phoneHashes" to candidateHashes.map { it.second })),
                    fetchToken = fetchIdToken
                )
                val configured = data.get("configured")?.takeIf { !it.isJsonNull }?.asBoolean == true
                if (!configured) {
                    Result.failure(
                        ImiApiException(
                            message = "خدمة البحث برقم الهاتف غير مهيأة بعد على الخادم.",
                            statusCode = 503,
                            isServerUnavailable = true
                        )
                    )
                } else {
                    val firstMatch = data.getAsJsonArray("matches")
                        ?.firstOrNull { it.isJsonObject }
                        ?.asJsonObject
                    val matchedUid = firstMatch?.get("uid")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                    val foundProfile = if (matchedUid.isNotBlank() && matchedUid != myUid && !isBlockedWithUser(myUid, matchedUid)) {
                        val pubSnap = runCatching {
                            firestore.collection("publicProfiles").document(matchedUid).get().await()
                        }.getOrNull()
                        val displayName = firstMatch?.get("displayName")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                            .ifBlank { pubSnap?.getString("displayName")?.trim().orEmpty() }
                            .ifBlank { candidateHashes.first().first }
                        val username = firstMatch?.get("username")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                            .ifBlank { pubSnap?.getString("username")?.trim().orEmpty() }
                        PublicProfile(
                            uid = matchedUid,
                            displayName = displayName,
                            username = username,
                            photoPath = pubSnap?.getString("photoPath"),
                            city = pubSnap?.getString("city")?.trim().orEmpty()
                        )
                    } else {
                        null
                    }
                    Result.success(foundProfile)
                }
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        val isExpectedUnavailable = e is ImiApiException &&
            (e.isServerUnavailable || e.statusCode in setOf(404, 501, 503))
        if (!isExpectedUnavailable) {
            handleFirestoreError(e, OperationType.GET, "contacts/match")
        }
        Result.failure(e)
    }

    private suspend fun isBlockedWithUser(myUid: String, otherUid: String): Boolean {
        if (myUid.isBlank() || otherUid.isBlank()) return false
        val iBlockedThem = runCatching {
            firestore.collection("users").document(myUid).collection("blockedUsers").document(otherUid).get().await().exists()
        }.getOrDefault(false)
        if (iBlockedThem) return true
        return runCatching {
            firestore.collection("users").document(otherUid).collection("blockedUsers").document(myUid).get().await().exists()
        }.getOrDefault(false)
    }

    suspend fun enrichReelsWithUserState(
        uid: String,
        docs: List<DocumentSnapshot>
    ): List<ReelItem> = coroutineScope {
        val ownerUids = docs.mapNotNull { it.getString("ownerUid")?.takeIf(String::isNotBlank) }.distinct()
        val profilesDeferred = async {
            ownerUids.map { ownerId ->
                async {
                    ownerId to runCatching {
                        firestore.collection("publicProfiles").document(ownerId).get().await()
                    }.getOrNull()
                }
            }.awaitAll().toMap()
        }
        val followingDeferred = async {
            runCatching {
                firestore.collection("users").document(uid).collection("following")
                    .get().await().documents.map { it.id }.toSet()
            }.getOrDefault(emptySet())
        }
        val likesDeferred = docs.associate { doc ->
            doc.id to async {
                runCatching {
                    firestore.collection("reels").document(doc.id)
                        .collection("likes").document(uid).get().await().exists()
                }.getOrDefault(false)
            }
        }
        val profilesByOwner = profilesDeferred.await()
        val followingSet = followingDeferred.await()
        val likesByReel = likesDeferred.mapValues { it.value.await() }

        docs.mapNotNull { doc ->
            val rawStatus = doc.getString("status") ?: "approved"
            if (rawStatus == "uploading" || !com.walid.chat.core.playback.ReelsFeedEngine.isVisibleInOwnerOrPendingFeed(rawStatus, doc.getString("publicationState"))) {
                return@mapNotNull null
            }
            val mediaPath = pickPreferredReelMediaPath(
                videoUrl = doc.getString("videoUrl"),
                storagePath = doc.getString("storagePath"),
                mediaPath = doc.getString("mediaPath")
            ) ?: return@mapNotNull null
            val ownerUid = doc.getString("ownerUid").orEmpty()
            val ownerSnap = profilesByOwner[ownerUid]
            val ownerUsername = ownerSnap?.getString("username")?.takeIf { it.isNotBlank() }
            val ownerName = ownerSnap?.getString("displayName")?.takeIf { it.isNotBlank() }
            val ownerHandle = when {
                !ownerUsername.isNullOrBlank() -> "@$ownerUsername"
                !ownerName.isNullOrBlank() -> ReelsEngagementPreferences.normalizeHandle(ownerName)
                else -> ""
            }
            val creatorFollowers = (ownerSnap?.getLong("followersCount") ?: 0L).toInt().coerceAtLeast(0)
            val createdAtMillis = doc.getTimestamp("createdAt")?.toDate()?.time ?: 0L
            ReelItem(
                id = doc.id,
                ownerUid = ownerUid,
                caption = doc.getString("caption").orEmpty(),
                mediaPath = mediaPath,
                status = doc.getString("status") ?: "approved",
                likesCount = (doc.getLong("likesCount") ?: 0L).toInt().coerceAtLeast(0),
                commentsCount = (doc.getLong("commentsCount") ?: 0L).toInt().coerceAtLeast(0),
                viewsCount = (doc.getLong("viewsCount") ?: 0L).toInt().coerceAtLeast(0),
                durationSec = (doc.getLong("durationSec") ?: 0L).toInt().coerceAtLeast(0),
                ownerHandle = ownerHandle,
                isLiked = likesByReel[doc.id] == true,
                isFollowingCreator = ownerUid in followingSet,
                creatorFollowersCount = creatorFollowers,
                createdAtMillis = createdAtMillis
            )
        }
    }

    fun observeReelComments(reelId: String): Flow<List<ReelComment>> = callbackFlow {
        if (!InputSanitizer.isSafeDocumentId(reelId)) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }
        var reg: ListenerRegistration? = null
        try {
            reg = firestore.collection("reels").document(reelId)
                .collection("comments")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(100)
                .addSnapshotListener { snap, err ->
                    if (err != null) {
                        handleFirestoreError(err, OperationType.LIST, "reels/$reelId/comments")
                        return@addSnapshotListener
                    }
                    if (snap != null) {
                        val list = snap.documents.map { doc ->
                            val ts = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            val rawHandle = doc.getString("authorHandle")?.trim()?.takeIf { it.isNotBlank() }
                                ?: doc.getString("authorName")?.trim()?.takeIf { it.isNotBlank() }
                                ?: "@imi_user"
                            ReelComment(
                                id = doc.id,
                                authorHandle = rawHandle,
                                authorUid = doc.getString("authorUid").orEmpty(),
                                text = doc.getString("text").orEmpty(),
                                timestampMillis = ts?.toDate()?.time ?: System.currentTimeMillis()
                            )
                        }
                        trySend(list)
                    }
                }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            trySend(emptyList())
        }
        awaitClose { reg?.remove() }
    }

    companion object {
        internal fun pickPreferredReelMediaPath(
            videoUrl: String?,
            storagePath: String?,
            mediaPath: String?
        ): String? =
            videoUrl?.trim()?.takeIf { it.isNotBlank() }
                ?: storagePath?.trim()?.takeIf { it.isNotBlank() }
                ?: mediaPath?.trim()?.takeIf { it.isNotBlank() }
    }
}
