package com.walid.chat.core

import android.content.Context

data class DeveloperPreviewInfo(
    val downloadUrl: String,
    val releasePageUrl: String,
    val actionsRunsUrl: String,
    val titleAr: String,
    val disclaimerAr: String,
    val buttonLabelAr: String
)

/**
 * Provides access to the latest developer preview APK build artifacts from GitHub Actions.
 */
object DeveloperPreviewHelper {
    const val GITHUB_REPO_OWNER = "walid1239"
    const val GITHUB_REPO_NAME = "Imi-android"
    const val GITHUB_PREVIEW_RELEASE_TAG = "imi-preview"

    /**
     * Direct link to the latest preview release page on GitHub
     */
    const val GITHUB_PREVIEW_RELEASE_URL =
        "https://github.com/$GITHUB_REPO_OWNER/$GITHUB_REPO_NAME/releases/tag/$GITHUB_PREVIEW_RELEASE_TAG"

    /**
     * Direct APK asset download URL built by GitHub Actions workflow
     */
    const val GITHUB_APK_DIRECT_DOWNLOAD_URL =
        "https://github.com/$GITHUB_REPO_OWNER/$GITHUB_REPO_NAME/releases/download/$GITHUB_PREVIEW_RELEASE_TAG/app-debug.apk"

    /**
     * GitHub Actions workflows and build artifacts URL
     */
    const val GITHUB_ACTIONS_RUNS_URL =
        "https://github.com/$GITHUB_REPO_OWNER/$GITHUB_REPO_NAME/actions"

    /**
     * Clear notice that this build is an automated developer preview, not a Google Play store release.
     */
    const val PREVIEW_DISCLAIMER_AR =
        "تنويه: هذه نسخة مطوّرين تجريبية (Preview APK) مبنية آلياً عبر GitHub Actions لأغراض الفحص والمعاينة، وليست نسخة رسمية منشورة على متجر Google Play."

    /**
     * Returns the structured preview info with verified URLs and disclaimer texts.
     */
    fun getLatestPreviewInfo(): DeveloperPreviewInfo {
        return DeveloperPreviewInfo(
            downloadUrl = GITHUB_APK_DIRECT_DOWNLOAD_URL,
            releasePageUrl = GITHUB_PREVIEW_RELEASE_URL,
            actionsRunsUrl = GITHUB_ACTIONS_RUNS_URL,
            titleAr = "النسخة التجريبية للمطوّرين (Developer Preview)",
            disclaimerAr = PREVIEW_DISCLAIMER_AR,
            buttonLabelAr = "تحميل أحدث نسخة (APK)"
        )
    }

    /**
     * Returns the primary URL to download the preview APK.
     */
    fun getPreviewDownloadUrl(): String = GITHUB_APK_DIRECT_DOWNLOAD_URL

    /**
     * Safely opens the direct APK download or release page in browser/download manager.
     */
    fun openPreviewDownload(context: Context): Boolean {
        return SafeIntentHelper.openExternalHttpsUrl(context, GITHUB_APK_DIRECT_DOWNLOAD_URL) ||
            SafeIntentHelper.openExternalHttpsUrl(context, GITHUB_PREVIEW_RELEASE_URL)
    }

    /**
     * Safely opens the GitHub Actions runs and artifacts page.
     */
    fun openActionsPage(context: Context): Boolean {
        return SafeIntentHelper.openExternalHttpsUrl(context, GITHUB_ACTIONS_RUNS_URL)
    }
}
