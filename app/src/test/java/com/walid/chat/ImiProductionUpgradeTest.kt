package com.walid.chat

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.firebase.Timestamp
import com.walid.chat.core.AppLanguage
import com.walid.chat.core.ImiTranslations
import com.walid.chat.core.MediaKind
import com.walid.chat.core.MediaUploadManager
import com.walid.chat.core.MediaUploadUiState
import com.walid.chat.core.PhoneDirectoryPreferences
import com.walid.chat.core.PickedMediaMetadata
import com.walid.chat.core.PrivacyAndNotificationSettings
import com.walid.chat.core.PrivacyPreferences
import com.walid.chat.core.ProfileSearchMatcher
import com.walid.chat.core.RegisteredContactsMatcher
import com.walid.chat.core.media.MediaStorageTarget
import com.walid.chat.core.media.MediaStorageUploadRequest
import com.walid.chat.core.media.MediaStorageUploadResult
import com.walid.chat.core.media.SparkBlockedMediaStorageProvider
import com.walid.chat.data.local.CachedChatEntity
import com.walid.chat.data.local.CachedMessageEntity
import com.walid.chat.data.local.CachedProfileEntity
import com.walid.chat.data.local.ImiChatDatabase
import com.walid.chat.data.model.Chat
import com.walid.chat.data.model.ChatMessage
import com.walid.chat.data.model.MessageDeliveryStatus
import com.walid.chat.data.model.PublicProfile
import com.walid.chat.data.repository.ImiApiHttp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Date

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ImiProductionUpgradeTest {

    private lateinit var context: Context
    private lateinit var db: ImiChatDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, ImiChatDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
        PrivacyPreferences.clearAll(context)
    }

    @Test
    fun roomChatCachePersistsMessagesChatsProfilesAndClearsCleanly() = runBlocking {
        val dao = db.chatDao()
        val chat = Chat(
            id = "direct_u1_u2",
            title = "سارة",
            lastMessage = "مرحباً",
            timestamp = "12:00",
            unreadCount = 2,
            type = "direct",
            participants = listOf("u1", "u2"),
            admins = emptyList(),
            otherUid = "u2",
            otherPhotoPath = "https://cdn.example/sara.jpg",
            lastMessageAtMillis = 1_750_000_000_000L
        )
        dao.replaceChats(listOf(CachedChatEntity.fromDomain(chat)))
        val cachedChats = dao.observeChats().first()
        assertEquals(1, cachedChats.size)
        assertEquals("direct_u1_u2", cachedChats.first().toDomain().id)
        assertEquals(listOf("u1", "u2"), cachedChats.first().toDomain().participants)

        val message = ChatMessage(
            id = "msg_101",
            senderUid = "u1",
            type = "text",
            text = "السلام عليكم",
            timestamp = "12:01",
            createdAt = Timestamp(Date(1_750_000_010_000L)),
            editedAt = Timestamp(Date(1_750_000_020_000L)),
            status = MessageDeliveryStatus.READ,
            clientMessageId = "client_uuid_101",
            replyToId = "msg_100",
            replyToText = "أهلاً",
            replyToSender = "سارة"
        )
        dao.upsertMessages(listOf(CachedMessageEntity.fromDomain("direct_u1_u2", message)))
        dao.updateMessageText("direct_u1_u2", "msg_101", "السلام عليكم ورحمة الله", 1_750_000_030_000L)
        val cachedMsgs = dao.observeMessages("direct_u1_u2").first()
        assertEquals(1, cachedMsgs.size)
        val restoredMsg = cachedMsgs.first().toDomain()
        assertEquals(MessageDeliveryStatus.READ, restoredMsg.status)
        assertEquals("السلام عليكم ورحمة الله", restoredMsg.text)
        assertEquals(1_750_000_030_000L, restoredMsg.editedAt?.toDate()?.time)
        assertEquals("client_uuid_101", restoredMsg.clientMessageId)
        assertEquals("msg_100", restoredMsg.replyToId)

        val profile = PublicProfile(
            uid = "u2",
            displayName = "سارة العلمي",
            username = "sara_imi",
            city = "الرباط",
            followersCount = 12
        )
        dao.upsertProfile(CachedProfileEntity.fromDomain(profile, nowMillis = 1_750_000_000_000L))
        assertEquals("sara_imi", dao.getProfile("u2")?.toDomain()?.username)
        assertEquals(12, dao.getProfile("u2")?.toDomain()?.followersCount)

        dao.clearAll()
        assertTrue(dao.getChats().isEmpty())
        assertTrue(dao.getMessages("direct_u1_u2").isEmpty())
        assertNull(dao.getProfile("u2"))
    }

    @Test
    fun libphonenumberNormalizesInternationalAndArabicNumeralsAndRejectsJunk() {
        assertEquals("+212612345678", PhoneDirectoryPreferences.normalizeToE164("06 12-34 56 78"))
        assertEquals("+212612345678", PhoneDirectoryPreferences.normalizeToE164("٠٦١٢٣٤٥٦٧٨"))
        assertEquals("+33612345678", PhoneDirectoryPreferences.normalizeToE164("0033 6 12 34 56 78"))
        assertEquals("+14155552671", PhoneDirectoryPreferences.normalizeToE164("+1 (415) 555-2671"))
        assertEquals("+966501234567", PhoneDirectoryPreferences.normalizeToE164("+966 50 123 4567"))
        assertEquals("", PhoneDirectoryPreferences.normalizeToE164("12345"))
        assertEquals("", PhoneDirectoryPreferences.normalizeToE164("abc-xyz"))
        assertTrue(RegisteredContactsMatcher.CONTACTS_MATCH_BACKEND_SUPPORTED)
    }

    @Test
    fun profileSearchMatcherBuildsTokensAndPrioritizesUsernameHandle() {
        val tokens = ProfileSearchMatcher.buildSearchTokens("أحمد العلمي", "@Ahmed_99")
        assertTrue(tokens.contains("احمد"))
        assertTrue(tokens.contains("العلمي"))
        assertTrue(tokens.contains("ahmed_99"))
        assertTrue(tokens.contains("@ahmed_99"))

        val byName = PublicProfile(uid = "u_name", displayName = "عمر", username = "omar_other")
        val byUsername = PublicProfile(uid = "u_handle", displayName = "يوسف", username = "walid_pro")
        val ranked = ProfileSearchMatcher.searchAndRank(
            profiles = listOf(byName, byUsername),
            query = "@walid_pro"
        )
        assertEquals(1, ranked.size)
        assertEquals("u_handle", ranked.first().uid)
    }

    @Test
    fun sparkMediaProviderHonestlyBlocksBinaryUploadsWithoutFakingUrls() = runBlocking {
        val strings = ImiTranslations.get(AppLanguage.ARABIC)
        val provider = SparkBlockedMediaStorageProvider(strings)
        assertFalse(provider.isBinaryUploadSupported)
        assertEquals("firebase_spark_blocked", provider.providerId)

        val meta = PickedMediaMetadata(
            uriString = "content://media/external/video/99",
            displayName = "lesson.mp4",
            mimeType = "video/mp4",
            sizeBytes = 2_000_000L,
            durationMillis = 15_000L,
            kind = MediaKind.VIDEO
        )
        val uploadResult = provider.upload(
            MediaStorageUploadRequest(
                target = MediaStorageTarget.REELS_VIDEO,
                ownerUid = "u1",
                metadata = meta
            ),
            onProgress = {}
        )
        assertTrue(uploadResult is MediaStorageUploadResult.Blocked)

        val states = mutableListOf<MediaUploadUiState>()
        MediaUploadManager.attemptSparkSafeUpload(
            metadata = meta,
            isOnline = true,
            strings = strings,
            storageProvider = provider
        ) { states += it }
        assertEquals(1, states.size)
        assertTrue(states.single() is MediaUploadUiState.BlockedBySpark)
    }

    @Test
    fun privacyPreferencesPersistPerUidAndClearCleanly() {
        val s1 = PrivacyAndNotificationSettings(
            showOnlineStatus = false,
            showLastSeen = true,
            showReadReceipts = false,
            phoneDiscoverable = false,
            pushMessagesEnabled = true,
            pushCallsEnabled = false
        )
        PrivacyPreferences.save(context, "uid_1", s1)
        val loaded1 = PrivacyPreferences.read(context, "uid_1")
        val loadedOther = PrivacyPreferences.read(context, "uid_2")

        assertEquals(s1, loaded1)
        assertEquals(PrivacyAndNotificationSettings(), loadedOther)

        PrivacyPreferences.clearAll(context)
        assertEquals(PrivacyAndNotificationSettings(), PrivacyPreferences.read(context, "uid_1"))
    }

    @Test
    fun apiAllowlistIncludesAllNewSocialCallsNotificationsAndReelsRoutes() {
        val newRoutes = listOf(
            "/api/v1/friends/requests/cancel",
            "/api/v1/conversations/groups/members/remove",
            "/api/v1/conversations/notify",
            "/api/v1/calls/create",
            "/api/v1/calls/respond",
            "/api/v1/calls/turn-credentials",
            "/api/v1/users/profile",
            "/api/v1/contacts/match",
            "/api/v1/reels/like",
            "/api/v1/reels/comment",
            "/api/v1/reels/view",
            "/api/v1/reels/report",
            "/api/v1/reels/delete",
            "/api/v1/reels/follow"
        )
        newRoutes.forEach { path ->
            val req = ImiApiHttp.buildRequest("https://imi-api-preview.vercel.app", path, "jwt_token", "{}")
            assertEquals("https://imi-api-preview.vercel.app$path", req.url.toString())
        }
    }
}
