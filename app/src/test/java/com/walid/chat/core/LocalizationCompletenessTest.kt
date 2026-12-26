package com.walid.chat.core

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.firestore.FirebaseFirestoreException
import com.walid.chat.data.repository.ImiApiException
import com.walid.chat.ui.AuthScreen
import com.walid.chat.ui.CallsScreenContent
import com.walid.chat.ui.theme.IMITheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LocalizationCompletenessTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val arabicCharRegex = Regex("[\\u0600-\\u06FF]")

    @Test
    fun allStringPropertiesAreNonBlankAndNonArabicHasZeroArabicCharacters() {
        val coreFields = ImiCoreStrings::class.java.declaredFields
            .filter { it.type == String::class.java }
            .onEach { it.isAccessible = true }
        val featureFields = ImiFeatureStrings::class.java.declaredFields
            .filter { it.type == String::class.java }
            .onEach { it.isAccessible = true }
        val masterFields = ImiMasterStrings::class.java.declaredFields
            .filter { it.type == String::class.java }
            .onEach { it.isAccessible = true }
        val stringFields = ImiStrings::class.java.declaredFields
            .filter { it.type == String::class.java }
            .onEach { it.isAccessible = true }

        assertEquals(coreFields.size + featureFields.size + masterFields.size, stringFields.size)
        assertTrue("Expected at least 350 total ImiStrings fields", stringFields.size >= 350)

        for (language in AppLanguage.entries) {
            val bundle = ImiTranslations.get(language)
            for (field in stringFields) {
                val value = field.get(bundle) as? String ?: ""
                assertTrue(
                    "Blank string field '${field.name}' in ${language.name}",
                    value.isNotBlank()
                )
                if (language != AppLanguage.ARABIC) {
                    assertFalse(
                        "Found leaked Arabic character in '${field.name}' for ${language.name}: $value",
                        arabicCharRegex.containsMatchIn(value)
                    )
                }
            }
        }

        val ar = ImiTranslations.get(AppLanguage.ARABIC)
        val en = ImiTranslations.get(AppLanguage.ENGLISH)
        val fr = ImiTranslations.get(AppLanguage.FRENCH)
        val es = ImiTranslations.get(AppLanguage.SPANISH)
        val de = ImiTranslations.get(AppLanguage.GERMAN)
        val tr = ImiTranslations.get(AppLanguage.TURKISH)
        assertNotEquals(ar.navChats, en.navChats)
        assertNotEquals(fr.navChats, en.navChats)
        assertNotEquals(ar.authForgotPassword, en.authForgotPassword)
        assertNotEquals(fr.authForgotPassword, en.authForgotPassword)
        assertNotEquals(ar.webrtcNetworkError, en.webrtcNetworkError)
        assertNotEquals(fr.webrtcNetworkError, en.webrtcNetworkError)

        for (langBundle in listOf(fr, es, de, tr)) {
            assertNotEquals(en.callsHeader, langBundle.callsHeader)
            assertNotEquals(en.profileAndSettingsTitle, langBundle.profileAndSettingsTitle)
            assertNotEquals(en.statusTextOnlySparkNote, langBundle.statusTextOnlySparkNote)
            assertNotEquals(en.reelsSparkUploadNote, langBundle.reelsSparkUploadNote)
            assertNotEquals(en.chatsSearchHintWithUid, langBundle.chatsSearchHintWithUid)
            assertNotEquals(en.profileRoleStudent, langBundle.profileRoleStudent)
            assertNotEquals(en.academyContentAgreementLabel, langBundle.academyContentAgreementLabel)
        }
    }

    @Test
    fun serverErrorMapperNeverLeaksArabicInEnglishOrFrench() {
        val rawArabicException = ImiApiException(
            "خدمة المكالمات غير متوفرة مؤقتاً",
            statusCode = 503,
            isServerUnavailable = true
        )
        val firestoreDenied = FirebaseFirestoreException(
            "Permission denied",
            FirebaseFirestoreException.Code.PERMISSION_DENIED
        )
        val networkErr = FirebaseNetworkException("Offline")

        for (lang in listOf(AppLanguage.ENGLISH, AppLanguage.FRENCH)) {
            val mappedApi = ServerErrorMapper.toLocalizedMessage(rawArabicException, lang)
            val mappedFirestore = ServerErrorMapper.toLocalizedMessage(firestoreDenied, lang)
            val mappedNet = ServerErrorMapper.toLocalizedMessage(networkErr, lang)
            val mappedFallback = ServerErrorMapper.toLocalizedMessage(
                error = null,
                language = lang,
                fallback = "نص عربي افتراضي"
            )

            assertFalse(arabicCharRegex.containsMatchIn(mappedApi))
            assertFalse(arabicCharRegex.containsMatchIn(mappedFirestore))
            assertFalse(arabicCharRegex.containsMatchIn(mappedNet))
            assertFalse(arabicCharRegex.containsMatchIn(mappedFallback))
            assertTrue(mappedApi.isNotBlank())
        }
    }

    @Test
    fun liveLanguageSwitchUpdatesDirectionAndScreensWithoutRestart() {
        var currentLanguage by mutableStateOf(AppLanguage.ARABIC)
        var observedDirection by mutableStateOf(LayoutDirection.Rtl)

        composeRule.setContent {
            val strings = ImiTranslations.get(currentLanguage)
            val direction = if (currentLanguage.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
            CompositionLocalProvider(
                LocalLayoutDirection provides direction,
                LocalAppLanguage provides currentLanguage,
                LocalAppStrings provides strings
            ) {
                observedDirection = LocalLayoutDirection.current
                IMITheme {
                    CallsScreenContent(
                        calls = emptyList(),
                        callsError = null,
                        friends = emptyList(),
                        contactsState = ContactsMatchState.PermissionRequired,
                        searchQuery = "",
                        onSearchQueryChange = {},
                        permissionDeniedNote = null,
                        onRequestContactsPermission = {},
                        onStartWebRtcFriendCall = null
                    )
                }
            }
        }
        composeRule.waitForIdle()

        assertEquals(LayoutDirection.Rtl, observedDirection)
        val arStrings = ImiTranslations.get(AppLanguage.ARABIC)
        composeRule.onNodeWithText(arStrings.callsHeader).assertIsDisplayed()
        composeRule.onNodeWithText(arStrings.showContactsPermissionBtn).performScrollTo().assertIsDisplayed()

        // Live switch to French (LTR)
        currentLanguage = AppLanguage.FRENCH
        composeRule.waitForIdle()
        assertEquals(LayoutDirection.Ltr, observedDirection)
        val frStrings = ImiTranslations.get(AppLanguage.FRENCH)
        composeRule.onNodeWithText(frStrings.callsHeader).assertIsDisplayed()
        composeRule.onNodeWithText(frStrings.showContactsPermissionBtn).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(arStrings.callsHeader).assertDoesNotExist()

        // Live switch to English (LTR)
        currentLanguage = AppLanguage.ENGLISH
        composeRule.waitForIdle()
        assertEquals(LayoutDirection.Ltr, observedDirection)
        val enStrings = ImiTranslations.get(AppLanguage.ENGLISH)
        composeRule.onNodeWithText(enStrings.callsHeader).assertIsDisplayed()
        composeRule.onNodeWithText(enStrings.showContactsPermissionBtn).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(frStrings.callsHeader).assertDoesNotExist()
    }

    @Test
    fun authScreenUnconfiguredNoticeFollowsSelectedLanguage() {
        var currentLanguage by mutableStateOf(AppLanguage.FRENCH)

        composeRule.setContent {
            val strings = ImiTranslations.get(currentLanguage)
            CompositionLocalProvider(
                LocalAppLanguage provides currentLanguage,
                LocalAppStrings provides strings
            ) {
                IMITheme {
                    AuthScreen(auth = null, isDebugBuild = false)
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("auth_lang_chip_ar").assertDoesNotExist()
        composeRule.onNodeWithTag("auth_lang_chip_fr").assertDoesNotExist()
        composeRule.onNodeWithTag("auth_lang_chip_en").assertDoesNotExist()
        composeRule.onNodeWithTag("auth_unconfigured_notice").assertDoesNotExist()
        composeRule.onNodeWithTag("auth_enter_local_preview_button").assertDoesNotExist()
        composeRule.onNodeWithTag("auth_sign_in_tab").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_screen_title").assertTextEquals("Bon retour")
        composeRule.onNodeWithTag("auth_google_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_facebook_button").assertDoesNotExist()
        composeRule.onNodeWithText(ImiTranslations.get(AppLanguage.FRENCH).authRememberEmail)
            .performScrollTo()
            .assertIsDisplayed()

        currentLanguage = AppLanguage.ENGLISH
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("auth_screen_title").assertTextEquals("Welcome Back")
        composeRule.onNodeWithText(ImiTranslations.get(AppLanguage.ENGLISH).authRememberEmail)
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun automaticSystemLocaleFollowsDeviceConfigurationForRtlAndLtr() {
        val base = ApplicationProvider.getApplicationContext<Context>()
        LanguagePreferences.writeSelection(base, null)

        val arConfig = Configuration(base.resources.configuration).apply { setLocale(Locale.forLanguageTag("ar")) }
        val frConfig = Configuration(base.resources.configuration).apply { setLocale(Locale.forLanguageTag("fr")) }
        val enConfig = Configuration(base.resources.configuration).apply { setLocale(Locale.forLanguageTag("en")) }

        val arLang = LanguagePreferences.read(base.createConfigurationContext(arConfig))
        val frLang = LanguagePreferences.read(base.createConfigurationContext(frConfig))
        val enLang = LanguagePreferences.read(base.createConfigurationContext(enConfig))

        assertEquals(AppLanguage.ARABIC, arLang)
        assertTrue(arLang.isRtl)
        assertEquals(AppLanguage.FRENCH, frLang)
        assertFalse(frLang.isRtl)
        assertEquals(AppLanguage.ENGLISH, enLang)
        assertFalse(enLang.isRtl)
    }

    @Test
    fun allUiStringsContainZeroThirdPartyOrCompetitorJargon() {
        val stringFields = ImiStrings::class.java.declaredFields
            .filter { it.type == String::class.java }
            .onEach { it.isAccessible = true }

        val forbiddenPatterns = listOf(
            Regex("\\bFirebase\\b", RegexOption.IGNORE_CASE),
            Regex("\\bSpark\\b", RegexOption.IGNORE_CASE),
            Regex("google-services\\.json", RegexOption.IGNORE_CASE),
            Regex("\\bFCM\\b"),
            Regex("Next\\.js", RegexOption.IGNORE_CASE),
            Regex("\\bWebRTC\\b", RegexOption.IGNORE_CASE),
            Regex("\\bSTUN\\b"),
            Regex("\\bTURN\\b"),
            Regex("HMAC-SHA256", RegexOption.IGNORE_CASE),
            Regex("SHA-256", RegexOption.IGNORE_CASE),
            Regex("SHA-1", RegexOption.IGNORE_CASE),
            Regex("E\\.164", RegexOption.IGNORE_CASE),
            Regex("/api/v1", RegexOption.IGNORE_CASE),
            Regex("Cloudflare", RegexOption.IGNORE_CASE),
            Regex("Cloudinary", RegexOption.IGNORE_CASE),
            Regex("GitHub", RegexOption.IGNORE_CASE),
            Regex("Google Play", RegexOption.IGNORE_CASE),
            Regex("Vercel", RegexOption.IGNORE_CASE),
            Regex("FFmpeg", RegexOption.IGNORE_CASE),
            Regex("Signal Protocol", RegexOption.IGNORE_CASE),
            Regex("\\bWhatsApp\\b", RegexOption.IGNORE_CASE),
            Regex("\\bTelegram\\b", RegexOption.IGNORE_CASE),
            Regex("\\bTikTok\\b", RegexOption.IGNORE_CASE),
            Regex("\\bMeta\\b", RegexOption.IGNORE_CASE)
        )

        for (language in AppLanguage.entries) {
            val bundle = ImiTranslations.get(language)
            for (field in stringFields) {
                val value = field.get(bundle) as? String ?: ""
                for (pattern in forbiddenPatterns) {
                    assertFalse(
                        "Forbidden term matched (${pattern.pattern}) in ${language.name}.${field.name}: $value",
                        pattern.containsMatchIn(value)
                    )
                }
            }
        }
    }
}
