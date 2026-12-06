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
import com.walid.chat.core.AppThemeMode
import com.walid.chat.core.ThemePreferences
import com.walid.chat.ui.AuthScreen
import com.walid.chat.ui.ThemeSettingsCard
import com.walid.chat.ui.theme.IMITheme
import org.junit.Assert.assertEquals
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
            "ai-studio-android-imi-cae6251c-74ed-4bce-ad1c-ce40e6cc3825",
            context.getString(R.string.firestore_database_id)
        )
        val webClientIdResource = context.resources.getIdentifier(
            "default_web_client_id",
            "string",
            context.packageName
        )
        val hasGoogleAppId = context.resources.getIdentifier("google_app_id", "string", context.packageName) != 0
        if (hasGoogleAppId) {
            assertTrue(FirebaseApp.initializeApp(context) != null)
            if (webClientIdResource != 0) {
                val webClientId = context.getString(webClientIdResource)
                assertTrue(webClientId.endsWith(".apps.googleusercontent.com"))
                assertTrue(webClientId != "preview-dummy.apps.googleusercontent.com")
            }
        } else {
            assertEquals(null, FirebaseApp.initializeApp(context))
        }
    }

    @Test
    fun themeDefaultsToWhiteAndPersistsAcrossWrites() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(AppThemeMode.LIGHT, ThemePreferences.read(context))

        var capturedBg: Color? = null
        composeRule.setContent {
            IMITheme {
                capturedBg = MaterialTheme.colorScheme.background
            }
        }
        composeRule.waitForIdle()
        assertEquals(Color(0xFFFFFFFF), capturedBg)

        ThemePreferences.write(context, AppThemeMode.DARK)
        assertEquals(AppThemeMode.DARK, ThemePreferences.read(context))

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
        composeRule.onNodeWithText(
            "تسجيل الدخول بالبريد الإلكتروني غير متاح في هذه المعاينة لأن ملف إعداد Firebase (google-services.json) لم يصل إلى التطبيق. لن يتم إنشاء حساب محلي وهمي."
        ).assertIsDisplayed()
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
        composeRule.onNodeWithText("تعذّر الاتصال، حاول لاحقاً").assertIsDisplayed()
        composeRule.onNodeWithText("google-services.json", substring = true).assertDoesNotExist()
    }

    @Test
    fun authScreenShowsGoogleSignInAndEmailLoginWhenFirebaseConfigured() {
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
        composeRule.onNodeWithText("مساحتك للتواصل والتعلّم").assertDoesNotExist()
        composeRule.onNodeWithTag("auth_unconfigured_notice").assertDoesNotExist()
        composeRule.onNodeWithTag("auth_google_sign_in_button")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("auth_settings_button").assertDoesNotExist()
        composeRule.onNodeWithTag("auth_email_input")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("auth_password_input")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithTag("auth_submit_button")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun authScreenRejectsMalformedEmailBeforeNetworkCall() {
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
        composeRule.onNodeWithTag("auth_email_input").performScrollTo().performTextInput("invalid@nodomain")
        composeRule.onNodeWithTag("auth_password_input").performScrollTo().performTextInput("123456")
        composeRule.onNodeWithTag("auth_submit_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("auth_status_message")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("أدخل بريداً صحيحاً وكلمة مرور من 6 أحرف على الأقل.")
            .assertIsDisplayed()
    }

    @Test
    fun authScreenRejectsNonGmailAddressBeforeNetworkCall() {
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
        composeRule.onNodeWithTag("auth_email_input").performScrollTo().performTextInput("testuser@yahoo.com")
        composeRule.onNodeWithTag("auth_password_input").performScrollTo().performTextInput("123456")
        composeRule.onNodeWithTag("auth_submit_button").performScrollTo().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("auth_status_message")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("يُسمح فقط باستخدام بريد Gmail (@gmail.com). لا يمكن التسجيل ببريد آخر.")
            .assertIsDisplayed()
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
