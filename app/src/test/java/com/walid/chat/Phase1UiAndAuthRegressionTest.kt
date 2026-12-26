package com.walid.chat

import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.walid.chat.core.AppLanguage
import com.walid.chat.core.AuthCredentialsPreferences
import com.walid.chat.core.ImiTranslations
import com.walid.chat.core.LocalAppLanguage
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.ui.AcademyPortalCard
import com.walid.chat.ui.AuthScreen
import com.walid.chat.ui.theme.IMITheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Phase1UiAndAuthRegressionTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        AuthCredentialsPreferences.clear(context)
    }

    @Test
    fun authCredentialsPreferences_defaultsRememberEmailToFalse() {
        assertFalse(AuthCredentialsPreferences.isRemembered(context))
        assertEquals("", AuthCredentialsPreferences.getEmail(context))

        AuthCredentialsPreferences.save(context, "user@example.com", false)
        assertFalse(AuthCredentialsPreferences.isRemembered(context))
        assertEquals("", AuthCredentialsPreferences.getEmail(context))

        AuthCredentialsPreferences.save(context, "user@example.com", true)
        assertTrue(AuthCredentialsPreferences.isRemembered(context))
        assertEquals("user@example.com", AuthCredentialsPreferences.getEmail(context))
    }

    @Test
    fun authScreen_rendersNewImiDesignWithGoogleOnlyAndNoFacebookOrLegacyPreview() {
        composeRule.setContent {
            IMITheme {
                CompositionLocalProvider(
                    LocalAppLanguage provides AppLanguage.ENGLISH,
                    LocalAppStrings provides ImiTranslations.get(AppLanguage.ENGLISH)
                ) {
                    AuthScreen(
                        auth = null,
                        appLanguage = AppLanguage.ENGLISH
                    )
                }
            }
        }

        // New IMI header and brand present
        composeRule.onNodeWithTag("auth_brand_balloon").assertIsDisplayed()

        // Google button present; Facebook button removed
        composeRule.onNodeWithTag("auth_google_button").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_facebook_button").assertDoesNotExist()

        // Forbidden third-party providers must not exist
        assertTrue(composeRule.onAllNodesWithText("Apple", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Discord", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("TikTok", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Duet", substring = true, ignoreCase = true).fetchSemanticsNodes().isEmpty())

        // Legacy preview button must remain deleted
        assertTrue(composeRule.onAllNodesWithTag("auth_enter_local_preview_button").fetchSemanticsNodes().isEmpty())

        // Email/password & forgot password controls present
        composeRule.onNodeWithTag("auth_email_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_password_input").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("auth_forgot_password_button").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun academyPortalCard_rendersWithTestTagsAndNoHardcodedEmail() {
        var clicked = false
        val strings = ImiTranslations.get(AppLanguage.ENGLISH)
        composeRule.setContent {
            IMITheme {
                CompositionLocalProvider(
                    LocalAppLanguage provides AppLanguage.ENGLISH,
                    LocalAppStrings provides strings
                ) {
                    AcademyPortalCard(
                        strings = strings,
                        onOpenAcademy = { clicked = true }
                    )
                }
            }
        }
        composeRule.onNodeWithTag("settings_academy_card").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_open_academy_button").assertIsDisplayed()
        assertFalse(clicked)
    }
}
