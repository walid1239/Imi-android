package com.walid.chat

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.walid.chat.core.AppLanguage
import com.walid.chat.core.AppThemeMode
import com.walid.chat.core.ImiTranslationsAr
import com.walid.chat.core.ThemePreferences
import com.walid.chat.ui.AuthScreen
import com.walid.chat.ui.LocalPreviewApp
import com.walid.chat.ui.ThemeSettingsCard
import com.walid.chat.ui.theme.CairoFontFamily
import com.walid.chat.ui.theme.IMITheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ImiRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @org.junit.After
    fun tearDown() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        FirebaseApp.getApps(context)
            .firstOrNull { it.name == "imi-test-auth" }
            ?.let { app -> runCatching { app.delete() } }
    }

    @Test
    fun appNameAndFirebaseDatabaseConfigAreConfigured() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("IMI", context.getString(R.string.app_name))
        assertEquals(
            "(default)",
            context.getString(R.string.firestore_database_id)
        )
        val webClientId = context.getString(R.string.default_web_client_id)
        assertTrue(webClientId.endsWith(".apps.googleusercontent.com"))
        val hasGoogleAppId = context.resources.getIdentifier("google_app_id", "string", context.packageName) != 0
        if (hasGoogleAppId) {
            assertTrue(FirebaseApp.initializeApp(context) != null)
            assertTrue(webClientId != "preview-dummy.apps.googleusercontent.com")
        } else {
            assertEquals(null, FirebaseApp.initializeApp(context))
        }
    }

    @Test
    fun themeDefaultsToDarkAndPersistsAcrossWrites() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(AppThemeMode.DARK, ThemePreferences.read(context))

        var capturedBg: Color? = null
        var capturedPrimary: Color? = null
        var capturedBodyFont: androidx.compose.ui.text.font.FontFamily? = null
        composeRule.setContent {
            IMITheme(darkTheme = true) {
                capturedBg = MaterialTheme.colorScheme.background
                capturedPrimary = MaterialTheme.colorScheme.primary
                capturedBodyFont = MaterialTheme.typography.bodyMedium.fontFamily
            }
        }
        composeRule.waitForIdle()
        assertEquals(Color(0xFF07090F), capturedBg)
        assertEquals(Color(0xFF3D6BFF), capturedPrimary)
        assertEquals(CairoFontFamily, capturedBodyFont)

        ThemePreferences.write(context, AppThemeMode.LIGHT)
        assertEquals(AppThemeMode.LIGHT, ThemePreferences.read(context))

        ThemePreferences.write(context, AppThemeMode.SYSTEM)
        assertEquals(AppThemeMode.SYSTEM, ThemePreferences.read(context))

        ThemePreferences.write(context, AppThemeMode.LIGHT)
        assertEquals(AppThemeMode.LIGHT, ThemePreferences.read(context))
    }

    @Test
    fun authScreenDebugHidesFormAndShowsSingleTechnicalNoticeWhenUnconfigured() {
        composeRule.setContent {
            IMITheme {
                AuthScreen(
                    auth = null,
                    setupError = "رسالة مكررة يفترض ألا تظهر",
                    isDebugBuild = true
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("auth_email_input").assertDoesNotExist()
        composeRule.onNodeWithTag("auth_password_input").assertDoesNotExist()
        composeRule.onNodeWithTag("auth_submit_button").assertDoesNotExist()
        composeRule.onNodeWithTag("auth_google_sign_in_button").assertDoesNotExist()
        composeRule.onNodeWithTag("auth_status_message").assertDoesNotExist()
        composeRule.onNodeWithTag("auth_unconfigured_notice")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText(ImiTranslationsAr.strings.authDebugUnconfiguredNotice).assertIsDisplayed()
        composeRule.onNodeWithText("google-services.json", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Firebase", substring = true).assertDoesNotExist()
    }

    @Test
    fun authScreenReleaseHidesGoogleServicesJsonFilenameAndFormWhenUnconfigured() {
        composeRule.setContent {
            IMITheme {
                AuthScreen(
                    auth = null,
                    isDebugBuild = false
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("auth_email_input").assertDoesNotExist()
        composeRule.onNodeWithTag("auth_submit_button").assertDoesNotExist()
        composeRule.onNodeWithTag("auth_google_sign_in_button").assertDoesNotExist()
        composeRule.onNodeWithTag("auth_status_message").assertDoesNotExist()
        composeRule.onNodeWithTag("auth_unconfigured_notice")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText(ImiTranslationsAr.strings.authReleaseUnconfiguredNotice).assertIsDisplayed()
        composeRule.onNodeWithText("google-services.json", substring = true).assertDoesNotExist()
    }

    @Test
    fun authScreenShowsEmailSignInRegisterAndGoogleWithoutPhoneOtp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val testAppName = "imi-test-auth"
        val app = FirebaseApp.getApps(context).firstOrNull { it.name == testAppName }
            ?: FirebaseApp.initializeApp(
                context,
                FirebaseOptions.Builder()
                    .setProjectId("demo-imi-test")
                    .setApplicationId("1:1234567890:android:abcdef123456")
                    .setApiKey("AIzaSyDummyKeyForRobolectricTestOnly")
                    .build(),
                testAppName
            )
        val firebaseAuth = FirebaseAuth.getInstance(app)

        composeRule.setContent {
            IMITheme {
                AuthScreen(
                    auth = firebaseAuth,
                    isDebugBuild = true
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("auth_brand_balloon").assertIsDisplayed()
        composeRule.onNodeWithText("IMI").assertIsDisplayed()
        composeRule.onNodeWithTag("auth_screen_title").assertIsDisplayed()
        composeRule.onNodeWithTag("auth_unconfigured_notice").assertDoesNotExist()
        composeRule.onNodeWithTag("auth_phone_sign_in_button").assertDoesNotExist()
        composeRule.onNodeWithTag("auth_phone_panel").assertDoesNotExist()
        composeRule.onNodeWithTag("auth_sign_in_tab").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_register_tab").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_email_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_password_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_forgot_password_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_submit_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_google_sign_in_button")
            .performScrollTo()
            .assertIsDisplayed()

        // Non-Gmail email is rejected immediately on submission
        composeRule.onNodeWithTag("auth_email_input").performTextInput("student@yahoo.com")
        composeRule.onNodeWithTag("auth_password_input").performTextInput("secret123")
        composeRule.onNodeWithTag("auth_submit_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(ImiTranslationsAr.strings.authGmailOnlyError).assertIsDisplayed()

        // Switch to Create Account tab shows Display Name input
        composeRule.onNodeWithTag("auth_register_tab").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("auth_display_name_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_forgot_password_button").assertDoesNotExist()
    }

    @Test
    fun mainActivityLaunchesSafelyInBothConfiguredAndUnconfiguredFirebaseBuilds() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val hasGoogleAppId = context.resources.getIdentifier("google_app_id", "string", context.packageName) != 0

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        assertTrue(activity.findViewById<android.view.View>(android.R.id.content) != null)
        if (hasGoogleAppId) {
            assertTrue(FirebaseApp.getApps(context).isNotEmpty())
        } else {
            assertTrue(FirebaseApp.getApps(context).none { it.name == FirebaseApp.DEFAULT_APP_NAME })
        }
        controller.pause().stop().destroy()
    }

    @Test
    fun settingsThemeCardSwitchesBetweenLightDarkAndSystem() {
        var mode by mutableStateOf(AppThemeMode.LIGHT)
        composeRule.setContent {
            IMITheme(darkTheme = mode == AppThemeMode.DARK) {
                ThemeSettingsCard(
                    themeMode = mode,
                    onThemeChange = { mode = it }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("إعدادات المظهر").assertIsDisplayed()
        composeRule.onNodeWithText("الوضع الليلي").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_theme_dark_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(AppThemeMode.DARK, mode)

        composeRule.onNodeWithTag("settings_theme_system_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(AppThemeMode.SYSTEM, mode)

        composeRule.onNodeWithTag("settings_theme_light_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(AppThemeMode.LIGHT, mode)

        composeRule.onNodeWithTag("settings_theme_switch").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(AppThemeMode.DARK, mode)
    }

    @Test
    fun unconfiguredAuthCanOpenAndExitLocalPreviewWithBundledAcademyAndSettings() {
        var inPreview by mutableStateOf(false)
        var mode by mutableStateOf(AppThemeMode.LIGHT)
        var lang by mutableStateOf<AppLanguage?>(null)

        composeRule.setContent {
            IMITheme(darkTheme = mode == AppThemeMode.DARK) {
                if (!inPreview) {
                    AuthScreen(
                        auth = null,
                        isDebugBuild = true,
                        onEnterLocalPreview = { inPreview = true }
                    )
                } else {
                    LocalPreviewApp(
                        themeMode = mode,
                        onThemeChange = { mode = it },
                        selectedLanguage = lang,
                        onLanguageChange = { lang = it },
                        onExit = { inPreview = false }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("auth_enter_local_preview_button")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()
        assertTrue(inPreview)

        composeRule.onNodeWithTag("local_preview_chats_screen").assertIsDisplayed()

        composeRule.onNodeWithTag("local_preview_tab_reels").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("local_preview_reels_screen").assertIsDisplayed()

        composeRule.onNodeWithTag("local_preview_tab_calls").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("local_preview_calls_screen").assertIsDisplayed()

        composeRule.onNodeWithTag("local_preview_tab_academy").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("academy_levels_screen").assertIsDisplayed()

        composeRule.onNodeWithTag("local_preview_tab_settings").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("local_preview_scope_card").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_theme_card").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_language_card").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("local_preview_exit_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertFalse(inPreview)
        composeRule.onNodeWithTag("auth_unconfigured_notice").assertIsDisplayed()
    }
}
