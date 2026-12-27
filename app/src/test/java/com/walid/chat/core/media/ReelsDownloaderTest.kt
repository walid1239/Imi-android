package com.walid.chat.core.media

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReelsDownloaderTest {
    private class Gallery : ContentProvider() {
        val uri: Uri = Uri.withAppendedPath(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "55")
        var denyInsert = false
        var acceptUpdate = true
        var pending: Int? = null
        var removed = false
        override fun onCreate() = true
        override fun getType(uri: Uri) = "video/mp4"
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
            selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri {
            if (denyInsert) throw SecurityException("No gallery access")
            pending = values?.getAsInteger(MediaStore.Video.Media.IS_PENDING)
            return this.uri
        }
        override fun update(uri: Uri, values: ContentValues?, selection: String?,
            selectionArgs: Array<out String>?): Int {
            if (!acceptUpdate) return 0
            pending = values?.getAsInteger(MediaStore.Video.Media.IS_PENDING)
            return 1
        }
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
            removed = true
            return 1
        }
    }

    private fun withGallery(test: (Gallery, Result<Uri>, ByteArray, ByteArray) -> Unit,
        setup: Gallery.() -> Unit = {}) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val gallery = Gallery().apply(setup)
        ShadowContentResolver.registerProviderInternal("media", gallery)
        val output = ByteArrayOutputStream()
        shadowOf(context.contentResolver).registerOutputStream(gallery.uri, output)
        val source = File.createTempFile("reel-", ".mp4", context.cacheDir)
        try {
            val bytes = System.getenv("IMI_TEST_MP4")?.let { File(it).readBytes() }
                ?: ByteArray(33007) { (it % 251).toByte() }
            source.writeBytes(bytes)
            val result = runBlocking {
                ReelsDownloader.downloadReelToGallery(context, Uri.fromFile(source).toString(), "reel")
            }
            test(gallery, result, bytes, output.toByteArray())
        } finally {
            source.delete()
        }
    }

    @Test fun completeFileIsVisibleInGallery() {
        withGallery({ store, result, bytes, copy ->
            assertEquals(store.uri, result.getOrThrow())
            assertArrayEquals(bytes, copy)
            assertEquals(0, store.pending)
            assertFalse(store.removed)
        })
    }

    @Test fun galleryPermissionRefusalReturnsFailure() {
        withGallery({ _, result, _, _ -> assertTrue(result.exceptionOrNull() is SecurityException) },
            { denyInsert = true })
    }

    @Test fun failedPublicationRemovesPendingFile() {
        withGallery({ store, result, _, _ ->
            assertTrue(result.isFailure)
            assertTrue(store.removed)
        }, { acceptUpdate = false })
    }
}
