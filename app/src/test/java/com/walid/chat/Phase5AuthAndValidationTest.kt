package com.walid.chat

import androidx.test.core.app.ApplicationProvider
import com.walid.chat.core.AppLanguage
import com.walid.chat.core.AuthLinkingHelper
import com.walid.chat.core.PendingAccountLink
import com.walid.chat.core.SessionCheckResult
import com.walid.chat.core.SessionGuard
import com.walid.chat.core.crypto.ImiE2eeEngine
import com.walid.chat.core.media.ReelsTranscodeWatchdog
import com.walid.chat.core.media.ReelsVideoProcessor
import com.walid.chat.data.local.ImiChatDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase5AuthAndValidationTest {

    @Test
    fun collisionErrorCodesAndTokenValidationWork() {
        assertTrue(AuthLinkingHelper.isCollisionErrorCode("ERROR_ACCOUNT_EXISTS_WITH_DIFFERENT_CREDENTIAL"))
        assertTrue(AuthLinkingHelper.isCollisionErrorCode("ERROR_EMAIL_ALREADY_IN_USE"))
        assertTrue(AuthLinkingHelper.isCollisionErrorCode("ERROR_CREDENTIAL_ALREADY_IN_USE"))
        assertFalse(AuthLinkingHelper.isCollisionErrorCode("ERROR_INVALID_CREDENTIAL"))
        assertFalse(AuthLinkingHelper.isCollisionErrorCode(null))

        assertFalse(AuthLinkingHelper.isValidFacebookAccessToken(""))
        assertFalse(AuthLinkingHelper.isValidFacebookAccessToken("short_tok"))
        assertFalse(AuthLinkingHelper.isValidFacebookAccessToken("token with spaces 123456"))
        assertTrue(AuthLinkingHelper.isValidFacebookAccessToken("EAAGm0PX4ZCpsBA1234567890"))
    }

    @Test
    fun safeLinkingChecksMatchingEmailAndDuplicateProvider() {
        assertTrue(
            AuthLinkingHelper.canSafelyLink(
                signedInEmail = "User@Example.com",
                pendingEmail = "user@example.com",
                signedInProviderIds = listOf("password"),
                pendingProviderId = AuthLinkingHelper.PROVIDER_GOOGLE
            )
        )
        // Missing email from Facebook should still be allowed after verified re-auth
        assertTrue(
            AuthLinkingHelper.canSafelyLink(
                signedInEmail = "user@example.com",
                pendingEmail = null,
                signedInProviderIds = listOf("password"),
                pendingProviderId = AuthLinkingHelper.PROVIDER_FACEBOOK
            )
        )
        // Conflicting emails must never be linked
        assertFalse(
            AuthLinkingHelper.canSafelyLink(
                signedInEmail = "alice@example.com",
                pendingEmail = "bob@example.com",
                signedInProviderIds = listOf("password"),
                pendingProviderId = AuthLinkingHelper.PROVIDER_GOOGLE
            )
        )
        // Already-linked provider must be skipped
        assertFalse(
            AuthLinkingHelper.canSafelyLink(
                signedInEmail = "user@example.com",
                pendingEmail = "user@example.com",
                signedInProviderIds = listOf("password", "google.com"),
                pendingProviderId = AuthLinkingHelper.PROVIDER_GOOGLE
            )
        )
    }

    @Test
    fun facebookSessionWithoutEmailIsValidAndPromptsHonestNotice() {
        val result = SessionGuard.evaluateProviderSession(
            uid = "fb_uid_123",
            isAnonymous = false,
            email = null,
            providerIds = listOf("facebook.com"),
            isEmailVerified = false
        )
        assertTrue(result is SessionCheckResult.Valid)

        val noticeAr = AuthLinkingHelper.facebookNoEmailNotice(AppLanguage.ARABIC)
        val noticeEn = AuthLinkingHelper.facebookNoEmailNotice(AppLanguage.ENGLISH)
        assertTrue(noticeAr.contains("Facebook"))
        assertTrue(noticeEn.contains("Facebook"))

        val prompt = AuthLinkingHelper.linkPromptMessage(
            AppLanguage.ARABIC,
            PendingAccountLink(
                providerId = AuthLinkingHelper.PROVIDER_GOOGLE,
                providerDisplayName = "Google",
                email = "test@example.com"
            )
        )
        assertTrue(prompt.contains("Google"))
        assertTrue(prompt.contains("test@example.com"))
    }

    @Test
    fun outerDeadlineAllowsWatchdogToDecideFirst() {
        val cap = ReelsVideoProcessor.MAX_TRANSCODE_MS
        assertTrue(ReelsVideoProcessor.ATTEMPT_TIMEOUT_MS > cap)
        val monitor = ReelsTranscodeWatchdog(startedAtMs = 0L)
        for (ms in 0L until cap step 30_000L) {
            assertFalse(monitor.evaluateAndCheckTimeout(ms, 10, ms + 1L))
        }
        assertTrue(monitor.evaluateAndCheckTimeout(cap, 10, cap + 1L))
    }

    @Test
    fun reelsWatchdogAllowsSlowByteGrowthAndAbortsTrueStall() {
        val start = 1_000L
        val watchdog = ReelsTranscodeWatchdog(
            startedAtMs = start,
            startupStallLimitMs = 60_000L,
            activeStallLimitMs = 75_000L,
            maxWallClockMs = 360_000L
        )
        // Stuck at 6% progress, BUT output bytes keep growing slowly -> must NOT timeout
        assertFalse(watchdog.evaluateAndCheckTimeout(nowMs = start + 10_000L, reportedProgress = 6, outputBytes = 100_000L))
        assertFalse(watchdog.evaluateAndCheckTimeout(nowMs = start + 50_000L, reportedProgress = 6, outputBytes = 240_000L))
        assertFalse(watchdog.evaluateAndCheckTimeout(nowMs = start + 95_000L, reportedProgress = 6, outputBytes = 520_000L))
        assertFalse(watchdog.evaluateAndCheckTimeout(nowMs = start + 140_000L, reportedProgress = 6, outputBytes = 890_000L))

        // Now freeze BOTH progress and output bytes for 60s -> MUST timeout
        assertFalse(watchdog.evaluateAndCheckTimeout(nowMs = start + 185_000L, reportedProgress = 6, outputBytes = 890_000L))
        assertTrue(watchdog.evaluateAndCheckTimeout(nowMs = start + 201_000L, reportedProgress = 6, outputBytes = 890_000L))
    }

    @Test
    fun reelsWatchdogEnforcesHardWallClockCap() {
        val start = 10_000L
        val watchdog = ReelsTranscodeWatchdog(
            startedAtMs = start,
            startupStallLimitMs = 60_000L,
            activeStallLimitMs = 75_000L,
            maxWallClockMs = 360_000L
        )
        assertFalse(watchdog.evaluateAndCheckTimeout(nowMs = start + 359_000L, reportedProgress = 90, outputBytes = 5_000_000L))
        assertTrue(watchdog.evaluateAndCheckTimeout(nowMs = start + 360_000L, reportedProgress = 99, outputBytes = 6_000_000L))
    }

    @Test
    fun roomDatabaseDefinesContiguousMigrationsUpToVersion7() {
        val migrations = ImiChatDatabase.ALL_MIGRATIONS.sortedBy { it.startVersion }
        assertEquals(6, migrations.size)
        for (i in migrations.indices) {
            assertEquals(i + 1, migrations[i].startVersion)
            assertEquals(i + 2, migrations[i].endVersion)
        }
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertNotNull(ImiChatDatabase.getInstance(context))
    }

    @Test
    fun groupE2eeRotationIsolatesEpochsAndRejectsCrossChatOrWrongEpoch() {
        val keyEpoch1 = ImiE2eeEngine.generateGroupKey()
        val keyEpoch2 = ImiE2eeEngine.generateGroupKey()
        val cipherEpoch1 = ImiE2eeEngine.encryptGroupMessage(
            groupKey = keyEpoch1,
            chatId = "grp_alpha",
            epoch = 1,
            plaintext = "secret message epoch 1"
        )
        assertEquals(
            "secret message epoch 1",
            ImiE2eeEngine.decryptGroupMessage(keyEpoch1, "grp_alpha", 1, cipherEpoch1)
        )
        // Rotated key for epoch 2 cannot decrypt epoch 1 ciphertext
        assertNull(ImiE2eeEngine.decryptGroupMessage(keyEpoch2, "grp_alpha", 2, cipherEpoch1))
        // Wrong expected epoch rejected
        assertNull(ImiE2eeEngine.decryptGroupMessage(keyEpoch1, "grp_alpha", 2, cipherEpoch1))
        // Wrong chatId rejected via AAD binding
        assertNull(ImiE2eeEngine.decryptGroupMessage(keyEpoch1, "grp_beta", 1, cipherEpoch1))
    }

    @Test
    fun fallbackProfileSyncStateToleratesTransientErrorsForCompletedUsers() {
        assertEquals(
            com.walid.chat.ui.CloudProfileSyncState.COMPLETED,
            com.walid.chat.ui.resolveFallbackProfileSyncState(
                localPromptCompleted = true,
                hasVerifiedPhone = false,
                cachedDocHasCompletedState = false
            )
        )
        assertEquals(
            com.walid.chat.ui.CloudProfileSyncState.COMPLETED,
            com.walid.chat.ui.resolveFallbackProfileSyncState(
                localPromptCompleted = false,
                hasVerifiedPhone = true,
                cachedDocHasCompletedState = false
            )
        )
        assertEquals(
            com.walid.chat.ui.CloudProfileSyncState.COMPLETED,
            com.walid.chat.ui.resolveFallbackProfileSyncState(
                localPromptCompleted = false,
                hasVerifiedPhone = false,
                cachedDocHasCompletedState = true
            )
        )
        assertEquals(
            com.walid.chat.ui.CloudProfileSyncState.UNAVAILABLE,
            com.walid.chat.ui.resolveFallbackProfileSyncState(
                localPromptCompleted = false,
                hasVerifiedPhone = false,
                cachedDocHasCompletedState = false
            )
        )
    }

    @Test
    fun firestoreRestClientParsesResponsesAndBuildsRequestTimeCommit() {
        val okBody = """
            {
              "fields": {
                "phonePromptCompleted": {"booleanValue": true},
                "phoneHash": {"stringValue": "${"a".repeat(64)}"},
                "displayName": {"stringValue": "Walid"},
                "city": {"stringValue": "Casablanca"}
              }
            }
        """.trimIndent()
        val parsed = com.walid.chat.core.FirestoreRestAccountClient.parseUserDocumentResponse(200, okBody)
        assertTrue(parsed is com.walid.chat.core.RestUserDocResult.Exists)
        val exists = parsed as com.walid.chat.core.RestUserDocResult.Exists
        assertTrue(exists.phonePromptCompleted)
        assertEquals("Walid", exists.displayName)
        assertEquals("Casablanca", exists.city)
        assertEquals("a".repeat(64), exists.phoneHash)

        assertTrue(
            com.walid.chat.core.FirestoreRestAccountClient.parseUserDocumentResponse(404, """{"error":{"message":"Document not found"}}""")
                is com.walid.chat.core.RestUserDocResult.NotFound
        )
        val dbMissing = com.walid.chat.core.FirestoreRestAccountClient.parseUserDocumentResponse(
            404,
            """{"error":{"message":"The database (default) does not exist for project imi-indroid"}}"""
        ) as com.walid.chat.core.RestUserDocResult.Failed
        assertEquals("DB_NOT_FOUND", dbMissing.diagnosticCode)

        val denied = com.walid.chat.core.FirestoreRestAccountClient.parseUserDocumentResponse(403, "")
            as com.walid.chat.core.RestUserDocResult.Failed
        assertEquals("PERMISSION_DENIED", denied.diagnosticCode)

        val commitJson = com.walid.chat.core.FirestoreRestAccountClient.buildCommitBodyJson(
            documentName = "projects/imi-indroid/databases/(default)/documents/users/u123",
            stringFields = mapOf("displayName" to "Walid", "city" to ""),
            boolFields = mapOf("phonePromptCompleted" to true)
        )
        assertTrue(commitJson.contains("\"updateTransforms\""))
        assertTrue(commitJson.contains("\"setToServerValue\":\"REQUEST_TIME\""))
        assertTrue(commitJson.contains("\"fieldPath\":\"updatedAt\""))
        assertTrue(commitJson.contains("\"phonePromptCompleted\":{\"booleanValue\":true}"))

        val url = com.walid.chat.core.FirestoreRestAccountClient.buildUserDocumentUrl(
            projectId = "imi-indroid",
            dbId = "(default)",
            uid = "u123"
        )
        assertEquals(
            "https://firestore.googleapis.com/v1/projects/imi-indroid/databases/(default)/documents/users/u123",
            url
        )
    }
}
