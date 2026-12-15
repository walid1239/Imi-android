package com.walid.chat.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeveloperPreviewHelperTest {

    @Test
    fun previewHelperProvidesValidGitHubUrls() {
        val info = DeveloperPreviewHelper.getLatestPreviewInfo()

        assertNotNull(info)
        assertTrue(info.downloadUrl.startsWith("https://github.com/"))
        assertTrue(info.downloadUrl.endsWith(".apk"))
        assertTrue(info.releasePageUrl.contains("/releases/tag/"))
        assertTrue(info.actionsRunsUrl.endsWith("/actions"))

        assertEquals(DeveloperPreviewHelper.GITHUB_APK_DIRECT_DOWNLOAD_URL, DeveloperPreviewHelper.getPreviewDownloadUrl())
    }

    @Test
    fun previewHelperContainsClearDeveloperDisclaimer() {
        val info = DeveloperPreviewHelper.getLatestPreviewInfo()

        assertTrue(info.disclaimerAr.contains("نسخة مطوّرين تجريبية"))
        assertTrue(info.disclaimerAr.contains("GitHub Actions"))
        assertTrue(info.disclaimerAr.contains("Google Play"))
    }
}
