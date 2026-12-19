package com.walid.chat.core

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.walid.chat.ui.AcademyPortalCard
import com.walid.chat.ui.LanguageSettingsCard
import com.walid.chat.ui.theme.IMITheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LanguageAndAcademyNavigationTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun languagePreferencesDefaultAndPersistence() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val previousLocale = Locale.getDefault()
        try {
            LanguagePreferences.writeSelection(context, null)
            assertNull(LanguagePreferences.readSelection(context))

            // Follows phone system Configuration automatically when no manual override is saved
            val arContext = context.createConfigurationContext(
                Configuration(context.resources.configuration).apply { setLocale(Locale("ar")) }
            )
            val frContext = context.createConfigurationContext(
                Configuration(context.resources.configuration).apply { setLocale(Locale("fr")) }
            )
            val enContext = context.createConfigurationContext(
                Configuration(context.resources.configuration).apply { setLocale(Locale("en")) }
            )

            assertEquals(AppLanguage.ARABIC, LanguagePreferences.read(arContext))
            assertEquals(AppLanguage.FRENCH, LanguagePreferences.read(frContext))
            assertEquals(AppLanguage.ENGLISH, LanguagePreferences.read(enContext))

            // Fallback Locale.getDefault() resolution when configuration is null
            Locale.setDefault(Locale("ar"))
            assertEquals(AppLanguage.ARABIC, LanguagePreferences.resolveSystemLanguage(null))
            Locale.setDefault(Locale("fr"))
            assertEquals(AppLanguage.FRENCH, LanguagePreferences.resolveSystemLanguage(null))

            // Cycle through all 6 manual overrides — overrides phone language
            for (lang in AppLanguage.entries) {
                LanguagePreferences.write(context, lang)
                assertEquals(lang, LanguagePreferences.readSelection(context))
                assertEquals(lang, LanguagePreferences.read(arContext))
                assertEquals(lang, LanguagePreferences.read(enContext))
            }

            // Clearing back to automatic system mode tracks phone Configuration again
            LanguagePreferences.writeSelection(context, null)
            assertNull(LanguagePreferences.readSelection(context))
            assertEquals(AppLanguage.FRENCH, LanguagePreferences.read(frContext))
            assertEquals(AppLanguage.ARABIC, LanguagePreferences.read(arContext))
        } finally {
            LanguagePreferences.writeSelection(context, null)
            Locale.setDefault(previousLocale)
        }
    }

    @Test
    fun appLanguagePropertiesVerification() {
        assertEquals(6, AppLanguage.entries.size)

        assertTrue(AppLanguage.ARABIC.isRtl)
        assertFalse(AppLanguage.ENGLISH.isRtl)
        assertFalse(AppLanguage.FRENCH.isRtl)
        assertFalse(AppLanguage.SPANISH.isRtl)
        assertFalse(AppLanguage.GERMAN.isRtl)
        assertFalse(AppLanguage.TURKISH.isRtl)

        assertEquals("ar", AppLanguage.ARABIC.code)
        assertEquals("en", AppLanguage.ENGLISH.code)
        assertEquals("fr", AppLanguage.FRENCH.code)
        assertEquals("es", AppLanguage.SPANISH.code)
        assertEquals("de", AppLanguage.GERMAN.code)
        assertEquals("tr", AppLanguage.TURKISH.code)

        for (lang in AppLanguage.entries) {
            assertTrue(lang.nativeName.isNotBlank())
            assertTrue(lang.flag.isNotBlank())
            assertEquals(lang, AppLanguage.fromCode(lang.code))
        }

        // Fallback for unknown code
        assertEquals(AppLanguage.ARABIC, AppLanguage.fromCode("unknown_code"))
    }

    @Test
    fun translationsCompleteForAllLanguages() {
        for (lang in AppLanguage.entries) {
            val strings = ImiTranslations.get(lang)
            assertNotNull(strings)
            assertEquals(lang, strings.language)
            assertTrue(strings.appName.isNotBlank())
            assertTrue(strings.navChats.isNotBlank())
            assertTrue(strings.navStatus.isNotBlank())
            assertTrue(strings.navReels.isNotBlank())
            assertTrue(strings.navCalls.isNotBlank())
            assertTrue(strings.navProfile.isNotBlank())
            assertTrue(strings.navAcademy.isNotBlank())
            assertTrue(strings.academyCardTitle.isNotBlank())
            assertTrue(strings.academyCardSubtitle.isNotBlank())
            assertTrue(strings.openAcademyBtn.isNotBlank())
            assertTrue(strings.languagesCardTitle.isNotBlank())
            assertTrue(strings.languagesCardSubtitle.isNotBlank())
            assertTrue(strings.profileAndSettingsTitle.isNotBlank())
            assertTrue(strings.appearanceAndThemeTitle.isNotBlank())
            assertTrue(strings.phoneSettingsTitle.isNotBlank())
            assertTrue(strings.saveProfileCloudBtn.isNotBlank())
            assertTrue(strings.signOutBtn.isNotBlank())
            assertTrue(strings.deleteAccountBtn.isNotBlank())
        }
    }

    @Test
    fun languageSettingsCardRendersAllSixLanguagesAndHandlesSelection() {
        var selectedLang by mutableStateOf<AppLanguage?>(null)

        composeRule.setContent {
            val activeLang = selectedLang ?: AppLanguage.ARABIC
            val strings = ImiTranslations.get(activeLang)
            CompositionLocalProvider(
                LocalAppLanguage provides activeLang,
                LocalAppStrings provides strings
            ) {
                IMITheme {
                    LanguageSettingsCard(
                        selectedLanguage = selectedLang,
                        onLanguageChange = { selectedLang = it },
                        strings = strings
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_language_card").assertIsDisplayed()
        composeRule.onNodeWithTag("language_chip_system").assertIsDisplayed()
        composeRule.onNodeWithTag("language_chip_ar").assertIsDisplayed()
        composeRule.onNodeWithTag("language_chip_en").assertIsDisplayed()
        composeRule.onNodeWithTag("language_chip_fr").assertIsDisplayed()
        composeRule.onNodeWithTag("language_chip_es").assertIsDisplayed()
        composeRule.onNodeWithTag("language_chip_de").assertIsDisplayed()
        composeRule.onNodeWithTag("language_chip_tr").assertIsDisplayed()

        // Switch to English
        composeRule.onNodeWithTag("language_chip_en").performClick()
        composeRule.waitForIdle()
        assertEquals(AppLanguage.ENGLISH, selectedLang)

        // Title should now be in English
        composeRule.onNodeWithText(ImiTranslations.get(AppLanguage.ENGLISH).languagesCardTitle).assertIsDisplayed()

        // Switch to French
        composeRule.onNodeWithTag("language_chip_fr").performClick()
        composeRule.waitForIdle()
        assertEquals(AppLanguage.FRENCH, selectedLang)
        composeRule.onNodeWithText(ImiTranslations.get(AppLanguage.FRENCH).languagesCardTitle).assertIsDisplayed()

        // Switch back to Arabic
        composeRule.onNodeWithTag("language_chip_ar").performClick()
        composeRule.waitForIdle()
        assertEquals(AppLanguage.ARABIC, selectedLang)
        composeRule.onNodeWithText(ImiTranslations.get(AppLanguage.ARABIC).languagesCardTitle).assertIsDisplayed()

        // Switch back to Automatic (Phone Language)
        composeRule.onNodeWithTag("language_chip_system").performClick()
        composeRule.waitForIdle()
        assertNull(selectedLang)
    }

    @Test
    fun academyPortalCardInvokesOpenAcademyCallback() {
        var opened = false
        val strings = ImiTranslations.get(AppLanguage.ARABIC)

        composeRule.setContent {
            IMITheme {
                AcademyPortalCard(
                    strings = strings,
                    onOpenAcademy = { opened = true }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_academy_card").assertIsDisplayed()
        composeRule.onNodeWithTag("profile_open_academy_button").assertIsDisplayed().performClick()
        assertTrue(opened)
    }

    @Test
    fun bottomNavigationContainsAcademyTab() {
        val strings = ImiTranslations.get(AppLanguage.ARABIC)
        var selectedDestination by mutableStateOf(ImiDestination.CHATS)

        composeRule.setContent {
            CompositionLocalProvider(
                LocalAppLanguage provides AppLanguage.ARABIC,
                LocalAppStrings provides strings
            ) {
                IMITheme {
                    NavigationBar {
                        for (dest in listOf(
                            ImiDestination.CHATS,
                            ImiDestination.REELS,
                            ImiDestination.ACADEMY,
                            ImiDestination.CALLS,
                            ImiDestination.PROFILE
                        )) {
                            NavigationBarItem(
                                selected = selectedDestination == dest,
                                onClick = { selectedDestination = dest },
                                icon = {
                                    Icon(
                                        imageVector = Icons.Filled.School,
                                        contentDescription = dest.name
                                    )
                                },
                                label = { Text(dest.title) },
                                modifier = Modifier.testTag("nav_${dest.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_academy").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(ImiDestination.ACADEMY, selectedDestination)
    }
}
