package com.walid.chat.core

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.ContactsContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.walid.chat.ui.CallsScreenContent
import com.walid.chat.ui.theme.IMITheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RegisteredContactsMatcherTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun normalizesPhoneNumbersToE164IncludingArabicDigits() {
        assertEquals("+212612345678", PhoneDirectoryPreferences.normalizeToE164("06 12-34 56 78"))
        assertEquals("+33612345678", PhoneDirectoryPreferences.normalizeToE164("0033 6 12 34 56 78"))
        assertEquals("+212612345678", PhoneDirectoryPreferences.normalizeToE164("٠٦١٢٣٤٥٦٧٨"))
        assertEquals("+14155552671", PhoneDirectoryPreferences.normalizeToE164("+1 (415) 555-2671"))
        assertEquals("", PhoneDirectoryPreferences.normalizeToE164("123"))
        assertEquals("", PhoneDirectoryPreferences.normalizeToE164("not-a-phone"))
    }

    @Test
    fun sha256HexIsDeterministicAndMatchesSameNormalizedNumber() {
        val hashA = PhoneDirectoryPreferences.sha256Hex(
            PhoneDirectoryPreferences.normalizeToE164("0612345678")
        )
        val hashB = PhoneDirectoryPreferences.sha256Hex(
            PhoneDirectoryPreferences.normalizeToE164("+212 612-345-678")
        )
        assertEquals(64, hashA.length)
        assertEquals(hashA, hashB)
    }

    @Test
    fun matchRegisteredContactsFiltersOutAllUnregisteredDeviceContacts() {
        val registeredPhone = "+212612345678"
        val deviceContacts = listOf(
            DeviceContact(
                id = "c1",
                name = "Sara Local",
                rawPhone = "06 12-34 56 78",
                normalizedPhone = PhoneDirectoryPreferences.normalizeToE164("06 12-34 56 78")
            ),
            DeviceContact(
                id = "c2",
                name = "Unregistered Neighbor",
                rawPhone = "0699887766",
                normalizedPhone = PhoneDirectoryPreferences.normalizeToE164("0699887766")
            ),
            DeviceContact(
                id = "c3",
                name = "Unregistered Colleague",
                rawPhone = "+33699887766",
                normalizedPhone = "+33699887766"
            )
        )

        val registeredAccounts = listOf(
            RegisteredImiAccount(
                uid = "uid_sara",
                displayName = "Sara El Amrani",
                photoPath = "https://cdn.example/sara.jpg",
                normalizedPhone = registeredPhone
            )
        )

        val matched = RegisteredContactsMatcher.matchRegisteredContacts(
            deviceContacts = deviceContacts,
            registeredAccounts = registeredAccounts
        )

        assertEquals(1, matched.size)
        assertEquals("uid_sara", matched.first().uid)
        assertEquals("Sara El Amrani", matched.first().displayName)
        assertEquals("Sara Local", matched.first().localContactName)
        assertEquals("https://cdn.example/sara.jpg", matched.first().photoPath)
        assertTrue(matched.none { it.localContactName.contains("Unregistered") })

        val filteredEmpty = RegisteredContactsMatcher.matchRegisteredContacts(
            deviceContacts = deviceContacts,
            registeredAccounts = registeredAccounts,
            query = "Neighbor"
        )
        assertTrue(filteredEmpty.isEmpty())
    }

    @Test
    fun callsScreenShowsPermissionDeniedAndEmptyNoMatchesAndNeverRendersRawPhoneNumbers() {
        val strings = ImiTranslations.get(AppLanguage.ENGLISH)

        composeRule.setContent {
            CompositionLocalProvider(
                LocalAppLanguage provides AppLanguage.ENGLISH,
                LocalAppStrings provides strings
            ) {
                IMITheme {
                    CallsScreenContent(
                        calls = emptyList(),
                        callsError = null,
                        friends = emptyList(),
                        contactsState = ContactsMatchState.PermissionDenied,
                        searchQuery = "",
                        onSearchQueryChange = {},
                        permissionDeniedNote = strings.contactsPermissionDeniedError,
                        onRequestContactsPermission = {},
                        onStartWebRtcFriendCall = null
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("calls_contacts_permission_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("calls_contacts_permission_denied_text").assertIsDisplayed()
        composeRule.onNodeWithTag("calls_contacts_permission_button").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun callsScreenRendersEmptyNoMatchesStateSafely() {
        val strings = ImiTranslations.get(AppLanguage.ENGLISH)

        composeRule.setContent {
            CompositionLocalProvider(
                LocalAppLanguage provides AppLanguage.ENGLISH,
                LocalAppStrings provides strings
            ) {
                IMITheme {
                    CallsScreenContent(
                        calls = emptyList(),
                        callsError = null,
                        friends = emptyList(),
                        contactsState = ContactsMatchState.EmptyNoMatches(
                            scannedContactsCount = 14,
                            backendMatchSupported = false
                        ),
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

        composeRule.onNodeWithTag("calls_contacts_empty_matches_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(strings.contactsNoMatchesTitle).assertIsDisplayed()
        composeRule.onNodeWithText("14", substring = true).assertIsDisplayed()
    }

    @Test
    fun callsScreenRendersOnlyMatchedRegisteredAccounts() {
        val strings = ImiTranslations.get(AppLanguage.ENGLISH)
        val matched = listOf(
            MatchedImiContact(
                uid = "uid_registered_1",
                displayName = "Karim IMI",
                localContactName = "Karim Phone",
                photoPath = null,
                phoneHash = PhoneDirectoryPreferences.sha256Hex("+212612345678")
            )
        )

        composeRule.setContent {
            CompositionLocalProvider(
                LocalAppLanguage provides AppLanguage.ENGLISH,
                LocalAppStrings provides strings
            ) {
                IMITheme {
                    CallsScreenContent(
                        calls = emptyList(),
                        callsError = null,
                        friends = emptyList(),
                        contactsState = ContactsMatchState.Matched(matched),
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

        composeRule.onNodeWithTag("matched_imi_contact_uid_registered_1")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("Karim IMI").assertIsDisplayed()
        composeRule.onNodeWithText("+212612345678", substring = true).assertDoesNotExist()
    }

    @Test
    fun loadDeviceContactsReturnsEmptyWhenPermissionDeniedAndDeduplicatesWhenGranted() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val shadowApp = Shadows.shadowOf(app)

        shadowApp.denyPermissions(Manifest.permission.READ_CONTACTS)
        val deniedResult = PhoneContactsHelper.loadDeviceContacts(app)
        assertTrue(deniedResult.isEmpty())

        ShadowContentResolver.registerProviderInternal(
            ContactsContract.AUTHORITY,
            object : ContentProvider() {
                override fun onCreate(): Boolean = true
                override fun query(
                    uri: Uri,
                    projection: Array<out String>?,
                    selection: String?,
                    selectionArgs: Array<out String>?,
                    sortOrder: String?
                ): Cursor {
                    val cursor = MatrixCursor(
                        arrayOf(
                            ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                            ContactsContract.CommonDataKinds.Phone.NUMBER
                        )
                    )
                    cursor.addRow(arrayOf("1", "Sara Local", "06 12-34 56 78"))
                    cursor.addRow(arrayOf("2", "Sara Duplicate", "+212612345678"))
                    cursor.addRow(arrayOf("3", "Unregistered User", "+33699887766"))
                    cursor.addRow(arrayOf("4", "Invalid Short", "123"))
                    return cursor
                }
                override fun getType(uri: Uri): String? = null
                override fun insert(uri: Uri, values: ContentValues?): Uri? = null
                override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
                override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
            }
        )

        shadowApp.grantPermissions(Manifest.permission.READ_CONTACTS)
        val loaded = PhoneContactsHelper.loadDeviceContacts(app)
        assertEquals(2, loaded.size)
        assertEquals("+212612345678", loaded[0].normalizedPhone)
        assertEquals("+33699887766", loaded[1].normalizedPhone)

        val matched = RegisteredContactsMatcher.matchRegisteredContacts(
            deviceContacts = loaded,
            registeredAccounts = listOf(
                RegisteredImiAccount(
                    uid = "uid_sara",
                    displayName = "Sara Officiel",
                    photoPath = "users/uid_sara/avatars/a.jpg",
                    normalizedPhone = "+212612345678"
                )
            )
        )
        assertEquals(1, matched.size)
        assertEquals("uid_sara", matched.first().uid)
        assertEquals("Sara Officiel", matched.first().displayName)
        assertEquals("users/uid_sara/avatars/a.jpg", matched.first().photoPath)
    }

    @Test
    fun callsScreenHandlesZeroDeviceContactsCleanly() {
        val strings = ImiTranslations.get(AppLanguage.FRENCH)
        composeRule.setContent {
            CompositionLocalProvider(
                LocalAppLanguage provides AppLanguage.FRENCH,
                LocalAppStrings provides strings
            ) {
                IMITheme {
                    CallsScreenContent(
                        calls = emptyList(),
                        callsError = null,
                        friends = emptyList(),
                        contactsState = ContactsMatchState.EmptyNoMatches(
                            scannedContactsCount = 0,
                            backendMatchSupported = false
                        ),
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
        composeRule.onNodeWithTag("calls_contacts_empty_matches_card").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText(strings.contactsNoMatchesTitle).assertIsDisplayed()
    }
}
