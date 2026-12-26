package com.walid.chat.core.media

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.walid.chat.core.InputSanitizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

object ReelsDownloader {
    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .build()
    }

    /**
     * Confines local file URI references to app-internal cache or files directories.
     * Prevents path traversal and unauthorized access to arbitrary device files.
     */
    fun isSafeLocalAppFileUri(context: Context, uriString: String): java.io.File? {
        if (!uriString.startsWith("file://")) return null
        val path = Uri.parse(uriString).path ?: return null
        return try {
            val file = java.io.File(path).canonicalFile
            val allowedRoots = listOf(
                context.cacheDir.canonicalFile,
                context.filesDir.canonicalFile,
                context.externalCacheDir?.canonicalFile
            ).filterNotNull()
            val isContained = allowedRoots.any { root ->
                file.path == root.path || file.path.startsWith(root.path + java.io.File.separator)
            }
            if (isContained && file.exists() && file.isFile) file else null
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun downloadReelToGallery(
        context: Context,
        sourceUrlOrFileUri: String,
        fileNameHint: String
    ): Result<Uri> = withContext(Dispatchers.IO) {
        val cleanSource = sourceUrlOrFileUri.trim()
        val localFile = if (cleanSource.startsWith("file://")) {
            isSafeLocalAppFileUri(context, cleanSource)?.takeIf { it.length() > 0L }
                ?: return@withContext Result.failure(IOException("Cached video file is unavailable or forbidden."))
        } else {
            if (!InputSanitizer.isAllowedExternalHttpsUrl(cleanSource)) {
                return@withContext Result.failure(IllegalArgumentException("Unsupported download URL."))
            }
            null
        }
        val appContext = context.applicationContext
        val resolver = appContext.contentResolver
        val safeName = fileNameHint
            .replace(Regex("[^a-zA-Z0-9_-]"), "_")
            .take(40)
            .ifBlank { "imi_reel_${System.currentTimeMillis()}" }
        val displayName = "${safeName}_${System.currentTimeMillis()}.mp4"

        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/IMI")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }

        val itemUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: return@withContext Result.failure(IOException("Unable to allocate MediaStore output."))

        try {
            if (localFile != null) {
                localFile.inputStream().use { input ->
                    resolver.openOutputStream(itemUri)?.use { output ->
                        input.copyTo(output, bufferSize = 16 * 1024)
                    } ?: throw IOException("Unable to open gallery output stream.")
                }
            } else {
                val request = Request.Builder().url(cleanSource).get().build()
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("HTTP ${response.code}")
                    }
                    val body = response.body ?: throw IOException("Empty video response")
                    resolver.openOutputStream(itemUri)?.use { output ->
                        body.byteStream().copyTo(output, bufferSize = 16 * 1024)
                    } ?: throw IOException("Unable to open gallery output stream.")
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val doneValues = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                resolver.update(itemUri, doneValues, null, null)
            }
            Result.success(itemUri)
        } catch (err: Throwable) {
            runCatching { resolver.delete(itemUri, null, null) }
            Result.failure(err)
        }
    }
}
