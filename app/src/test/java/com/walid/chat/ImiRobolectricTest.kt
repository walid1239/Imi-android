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
            "ai-studio-android-901f3ddd-f06d-43e7-b39d-9f445c177c8b",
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
    fun themeDefaultsToLightAndPersistsAcrossWrites() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(AppThemeMode.LIGHT, ThemePreferences.read(context))

        var capturedBg: Color? = null
        var capturedPrimary: Color? = null
        var capturedBodyFont: androidx.compose.ui.text.font.FontFamily? = null
        composeRule.setContent {
            IMITheme(darkTheme = false) {
                capturedBg = MaterialTheme.colorScheme.background
                capturedPrimary = MaterialTheme.colorScheme.primary
                capturedBodyFont = MaterialTheme.typography.bodyMedium.fontFamily
            }
        }
        composeRule.waitForIdle()
        assertEquals(Color(0xFFF7F5FC), capturedBg)
        assertEquals(Color(0xFF3D6BFF), capturedPrimary)
        assertEquals(CairoFontFamily, capturedBodyFont)

        ThemePreferences.write(context, AppThemeMode.DARK)
        assertEquals(AppThemeMode.DARK, ThemePreferences.read(context))

        ThemePreferences.write(context, AppThemeMode.SYSTEM)
        assertEquals(AppThemeMode.SYSTEM, ThemePreferences.read(context))

        ThemePreferences.write(context, AppThemeMode.LIGHT)
        assertEquals(AppThemeMode.LIGHT, ThemePreferences.read(context))
    }

    @Test
    fun authScreenDebugShowsOnlyEmailSignInAndRegisterWithoutPreviewBoxes() {
        composeRule.setContent {
            IMITheme {
                AuthScreen(
                    auth = null,
                    setupError = "تعذّر الاتصال، حاول لاحقاً",
                    isDebugBuild = true
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("auth_sign_in_tab").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_register_tab").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_email_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_password_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_submit_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_google_sign_in_button").assertDoesNotExist()
        composeRule.onNodeWithTag("auth_unconfigured_notice").assertDoesNotExist()
        composeRule.onNodeWithTag("auth_enter_local_preview_button").assertDoesNotExist()
        // BUG-005: setupError must remain visible even when auth is null.
        composeRule.onNodeWithTag("auth_status_message").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("google-services.json", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Firebase", substring = true).assertDoesNotExist()

        composeRule.onNodeWithTag("auth_register_tab").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("auth_display_name_input").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun authScreenReleaseShowsOnlyEmailSignInAndRegisterWithoutGoogleServicesJson() {
        composeRule.setContent {
            IMITheme {
                AuthScreen(
                    auth = null,
                    isDebugBuild = false
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("auth_sign_in_tab").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_register_tab").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_email_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_submit_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_google_sign_in_button").assertDoesNotExist()
        composeRule.onNodeWithTag("auth_unconfigured_notice").assertDoesNotExist()
        composeRule.onNodeWithTag("auth_enter_local_preview_button").assertDoesNotExist()
        composeRule.onNodeWithTag("auth_status_message").assertDoesNotExist()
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
        composeRule.onNodeWithTag("auth_google_sign_in_button").assertDoesNotExist()

        // Invalid email format is rejected on submission
        composeRule.onNodeWithTag("auth_email_input").performTextInput("invalid-email-address")
        composeRule.onNodeWithTag("auth_password_input").performTextInput("secret123")
        composeRule.onNodeWithTag("auth_submit_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(ImiTranslationsAr.strings.authGmailOnlyError).assertIsDisplayed()

        // Switch to Create Account tab shows Display Name + Confirm Password and NO phone input (BUG-001)
        composeRule.onNodeWithTag("auth_register_tab").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("auth_display_name_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_confirm_password_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_register_country_picker_button").assertDoesNotExist()
        composeRule.onNodeWithTag("auth_phone_input").assertDoesNotExist()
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

}
