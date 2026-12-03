package com.walid.chat

import android.Manifest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.rule.GrantPermissionRule
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule

/**
 * Device-level smoke test: launches the real Activity and checks the Arabic home screen.
 * Firebase is intentionally not required for this UI-only test; MainActivity must show
 * an explicit cloud-configuration error rather than crashing when config is absent.
 */
class IMILaunchSmokeTest {
    private val permissionRule = GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)
    private val composeRule = createAndroidComposeRule<MainActivity>()

    @get:Rule
    val ruleChain: TestRule = RuleChain.outerRule(permissionRule).around(composeRule)

    @Test
    fun launchesAndShowsArabicHomeScreen() {
        composeRule.onNodeWithText("IMI").assertIsDisplayed()
    }
}
