package com.walid.chat.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.walid.chat.data.model.ImiTeacherPageRecord
import com.walid.chat.data.repository.ImiAcademyCatalogRepository
import com.walid.chat.data.repository.ImiAcademyLiveRepository
import com.walid.chat.data.repository.OfflineImiAcademyLiveRepository
import kotlinx.coroutines.runBlocking
import com.walid.chat.core.AppLanguage
import com.walid.chat.core.ImiTranslations
import com.walid.chat.core.LocalAppLanguage
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.data.repository.ImiApiException
import com.walid.chat.ui.theme.IMITheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OwnerSaveDialogTest {
    @get:Rule val compose = createComposeRule()

    @Test fun frenchDialogRetainsMoroccanNumberForRetryAndShowsActualConflict() {
        val calls = mutableListOf<String>()
        compose.setContent {
            IMITheme {
                CompositionLocalProvider(
                    LocalAppLanguage provides AppLanguage.FRENCH,
                    LocalAppStrings provides ImiTranslations.get(AppLanguage.FRENCH)
                ) {
                    PhoneOnboardingDialog(userEmail = "example@example.invalid", onSavePhone = { number ->
                        calls += number
                        if (calls.size == 1) Result.failure(
                            ImiApiException("لا يمكن تغيير رقم الهاتف بعد ربطه بالحساب.", 409)
                        ) else Result.success(Unit)
                    })
                }
            }
        }
        compose.onNodeWithTag("phone_onboarding_input").performTextInput("0600000000")
        compose.onNodeWithTag("phone_onboarding_confirm_input").performTextInput("0600000000")
        val save = compose.onNodeWithTag("phone_onboarding_save_button")
        save.performClick()
        compose.onNodeWithText("ne peut pas être modifié", substring = true).assertExists()
        compose.onNodeWithText("IMI HTTP 409", substring = true).assertExists()
        save.performClick()
        compose.waitForIdle()
        compose.onNodeWithText("IMI HTTP 409", substring = true).assertDoesNotExist()
        assertEquals(listOf("+212600000000", "+212600000000"), calls)
    }

    @Test fun frenchTeacherDialogRetainsLevelAndSubjectOnRetry() {
        val original = ImiTeacherPageRecord("owner", "Initial", "MATH")
        val writes = mutableListOf<ImiTeacherPageRecord>()
        val catalog = runBlocking {
            ImiAcademyCatalogRepository.loadCatalog(ApplicationProvider.getApplicationContext())
        }
        val repo = object : ImiAcademyLiveRepository by OfflineImiAcademyLiveRepository {
            override suspend fun upsertTeacherPage(
                teacherName: String, subjectId: String, photoUrl: String?
            ): Result<ImiTeacherPageRecord> {
                val page = original.copy(teacherName = teacherName, subjectId = subjectId, photoUrl = photoUrl)
                writes += page
                return if (writes.size == 1) Result.failure(
                    ImiApiException("الخادم غير متاح", 503, isServerUnavailable = true)
                ) else Result.success(page)
            }
        }
        compose.setContent {
            IMITheme {
                CompositionLocalProvider(
                    LocalAppLanguage provides AppLanguage.FRENCH,
                    LocalAppStrings provides ImiTranslations.get(AppLanguage.FRENCH)
                ) {
                    AcademyLiveTabContent(
                        catalog = catalog, liveSessions = emptyList(), pendingConsentSessions = emptyList(),
                        ownTeacherPage = original, isTeacherVerified = false, currentUid = "owner",
                        isOnline = true, liveRepo = repo, errorMessage = null,
                        onOpenTeacherPage = {}, onWatchSession = {}
                    )
                }
            }
        }
        compose.onNodeWithTag("academy_live_change_page_btn").performClick()
        compose.onNodeWithTag("teacher_page_name_input").performTextReplacement("Demo Prof")
        compose.onNodeWithTag("teacher_page_level_1AC").performScrollTo().assertIsDisplayed().performClick()
        val french = compose.onNodeWithText("FR")
        french.performScrollTo().assertIsDisplayed().performClick()
        french.assertIsSelected()
        val save = compose.onNodeWithTag("teacher_page_save_btn")
        save.performClick()
        compose.onNodeWithText("IMI HTTP 503", substring = true).assertExists()
        compose.onNodeWithTag("teacher_page_level_1AC").assertIsSelected()
        save.performClick()
        compose.onNodeWithTag("teacher_page_save_btn").assertDoesNotExist()
        val expected = original.copy(teacherName = "Demo Prof", subjectId = "FR")
        assertEquals(listOf(expected, expected), writes)
    }
}
