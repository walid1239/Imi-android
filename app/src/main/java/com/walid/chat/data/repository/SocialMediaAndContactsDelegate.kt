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
        previousProfile: UserProfileData?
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

        val phoneHash = context?.let { ctx ->
            val phone = PhoneDirectoryPreferences.getPhone(ctx, uid)
            if (phone.isNotBlank()) PhoneDirectoryPreferences.sha256Hex(phone) else ""
        }.orEmpty()

        suspend fun writeProfileToSparkFirestore() {
            val now = com.google.firebase.firestore.FieldValue.serverTimestamp()
            val tokens = ProfileSearchMatcher.buildSearchTokens(cleanName, cleanHandle)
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
                firestore.collection("users").document(uid),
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
            if (phoneHash.isNotBlank()) {
                val dirRef = firestore.collection("phoneDirectory").document(phoneHash)
                if (privacy.phoneDiscoverable) {
                    batch.set(
                        dirRef,
                        mapOf(
                            "uid" to uid,
                            "phoneHash" to phoneHash,
                            "discoverable" to true,
                            "updatedAt" to now
                        )
                    )
                } else {
                    val existingDir = runCatching { dirRef.get().await() }.getOrNull()
                    if (existingDir != null && existingDir.exists() && existingDir.getString("uid") == uid) {
                        batch.delete(dirRef)
                    }
                }
            }
            batch.commit().await()
        }

        if (apiClient.isConfigured()) {
            try {
                apiClient.postWithTokenRefresh(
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
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                val canFallback = error is ImiApiException &&
                    (error.isServerUnavailable || error.statusCode in setOf(401, 403, 404, 503))
                if (!canFallback) throw error
                writeProfileToSparkFirestore()
            }
        } else {
            writeProfileToSparkFirestore()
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
                PhoneDirectoryPreferences.markPhoneCloudSynced(ctx, uid, true)
            }
        }
        return updated
    }

    suspend fun matchContactsWithServer(
        deviceContacts: List<DeviceContact>,
        query: String
    ): Pair<List<MatchedImiContact>, Boolean> {
        if (deviceContacts.isEmpty()) return emptyList<MatchedImiContact>() to true
        val byHash = deviceContacts.associateBy { it.phoneHash }
        val hashes = byHash.keys.filter { it.matches(Regex("^[a-f0-9]{64}$")) }.take(200)
        if (hashes.isEmpty()) return emptyList<MatchedImiContact>() to true

        suspend fun matchContactsViaSparkFirestore(): Pair<List<MatchedImiContact>, Boolean> = coroutineScope {
            val myUid = auth.currentUser?.uid.orEmpty()
            val dirEntries = hashes.take(100).chunked(20).flatMap { batch ->
                batch.map { hash ->
                    async {
                        runCatching {
                            firestore.collection("phoneDirectory").document(hash).get().await()
                        }.getOrNull()
                    }
                }.awaitAll()
            }.filterNotNull().filter { doc ->
                doc.exists() && doc.getBoolean("discoverable") != false
            }

            val matched = dirEntries.mapNotNull { dirDoc ->
                val uid = dirDoc.getString("uid")?.trim().orEmpty()
                val phoneHash = dirDoc.getString("phoneHash")?.trim().orEmpty().ifBlank { dirDoc.id }
                if (uid.isBlank() || uid == myUid) return@mapNotNull null
                uid to phoneHash
            }.distinctBy { it.first }.map { (uid, phoneHash) ->
                async {
                    val pubSnap = runCatching {
                        firestore.collection("publicProfiles").document(uid).get().await()
                    }.getOrNull()
                    val localContact = byHash[phoneHash]
                    val remoteName = pubSnap?.getString("displayName")?.trim().orEmpty()
                    val username = pubSnap?.getString("username")?.trim().orEmpty()
                    val photoPath = pubSnap?.getString("photoPath")
                    MatchedImiContact(
                        uid = uid,
                        displayName = remoteName.ifBlank { localContact?.name ?: "IMI User" },
                        localContactName = localContact?.name.orEmpty(),
                        photoPath = photoPath,
                        phoneHash = phoneHash,
                        username = username
                    )
                }
            }.awaitAll()

            val cleanQuery = query.trim()
            val filtered = if (cleanQuery.isBlank()) {
                matched
            } else {
                matched.filter {
                    it.displayName.contains(cleanQuery, ignoreCase = true) ||
                        it.localContactName.contains(cleanQuery, ignoreCase = true) ||
                        it.username.contains(cleanQuery.removePrefix("@"), ignoreCase = true)
                }
            }
            filtered.sortedBy { it.displayName.lowercase(Locale.getDefault()) } to true
        }

        if (!apiClient.isConfigured()) {
            return matchContactsViaSparkFirestore()
        }

        val data = try {
            apiClient.postWithTokenRefresh(
                path = "/api/v1/contacts/match",
                payloadJson = gson.toJson(mapOf("phoneHashes" to hashes)),
                fetchToken = fetchIdToken
            )
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            val canFallback = error is ImiApiException &&
                (error.isServerUnavailable || error.statusCode in setOf(401, 403, 404, 503))
            if (!canFallback) throw error
            return matchContactsViaSparkFirestore()
        }
        val configured = data.get("configured")?.takeIf { !it.isJsonNull }?.asBoolean == true
        val matchesJson = data.getAsJsonArray("matches")
        val matched = mutableListOf<MatchedImiContact>()
        matchesJson?.forEach { elem ->
            val obj = elem.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
            val uid = obj.get("uid")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            val phoneHash = obj.get("phoneHash")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            if (uid.isBlank() || phoneHash.isBlank()) return@forEach
            val localContact = byHash[phoneHash]
            val displayName = obj.get("displayName")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            val username = obj.get("username")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            matched += MatchedImiContact(
                uid = uid,
                displayName = displayName.ifBlank { localContact?.name ?: "IMI User" },
                localContactName = localContact?.name.orEmpty(),
                photoPath = null,
                phoneHash = phoneHash,
                username = username
            )
        }
        if (matched.isEmpty() && !configured) {
            return matchContactsViaSparkFirestore()
        }
        val cleanQuery = query.trim()
        val filtered = if (cleanQuery.isBlank()) {
            matched
        } else {
            matched.filter {
                it.displayName.contains(cleanQuery, ignoreCase = true) ||
                    it.localContactName.contains(cleanQuery, ignoreCase = true) ||
                    it.username.contains(cleanQuery.removePrefix("@"), ignoreCase = true)
            }
        }
        return filtered.sortedBy { it.displayName.lowercase(Locale.getDefault()) } to configured
    }

    suspend fun findUserByPhoneNumber(rawPhone: String): Result<PublicProfile?> = runCatching {
        val candidates = PhoneDirectoryPreferences.generateE164Candidates(rawPhone)
        if (candidates.isEmpty()) return@runCatching null
        val myUid = auth.currentUser?.uid.orEmpty()

        for (e164 in candidates) {
            val phoneHash = PhoneDirectoryPreferences.sha256Hex(e164)
            if (!phoneHash.matches(Regex("^[a-f0-9]{64}$"))) continue
            val dirDoc = runCatching {
                firestore.collection("phoneDirectory").document(phoneHash).get().await()
            }.getOrNull()
            if (dirDoc != null && dirDoc.exists() && dirDoc.getBoolean("discoverable") != false) {
                val matchedUid = dirDoc.getString("uid")?.trim().orEmpty()
                if (matchedUid.isNotBlank() && matchedUid != myUid) {
                    val pubSnap = runCatching {
                        firestore.collection("publicProfiles").document(matchedUid).get().await()
                    }.getOrNull()
                    if (pubSnap != null && pubSnap.exists()) {
                        return@runCatching PublicProfile(
                            uid = matchedUid,
                            displayName = pubSnap.getString("displayName")?.trim().orEmpty().ifBlank { e164 },
                            username = pubSnap.getString("username")?.trim().orEmpty(),
                            photoPath = pubSnap.getString("photoPath"),
                            city = pubSnap.getString("city")?.trim().orEmpty()
                        )
                    }
                }
            }
        }
        null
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
            if (rawStatus == "uploading") return@mapNotNull null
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
