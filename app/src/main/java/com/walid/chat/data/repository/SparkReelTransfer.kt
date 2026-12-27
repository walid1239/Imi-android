package com.walid.chat.data.repository

import com.walid.chat.core.ReelUploadDiagnosticException
import com.walid.chat.core.ReelUploadDiagnostics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.Base64

/** Streams a private draft one chunk at a time. Only an acknowledged publish is a success. */
internal object SparkReelTransfer {
    // A stage deadline is a recoverable failure. Cancellation by the caller still propagates.
    private suspend fun stage(name: String, timeoutMs: Long, action: suspend () -> Unit) {
        withTimeoutOrNull(timeoutMs) { action(); true }
            ?: throw ReelUploadDiagnosticException(ReelUploadDiagnostics.CODE_TIMEOUT, name)
    }

    suspend fun upload(
        file: File,
        bytes: Long,
        count: Int,
        createDraft: suspend () -> Unit,
        writeChunk: suspend (Int, String) -> Unit,
        publish: suspend () -> Unit,
        discard: suspend (Int) -> Unit,
        onProgress: (Float) -> Unit,
        chunkTimeoutMs: Long = SocialAcademyRepository.REEL_CHUNK_TIMEOUT_MS,
        cleanupTimeoutMs: Long = 3_000L
    ) {
        val chunkSize = SocialAcademyRepository.SPARK_REEL_CHUNK_BYTES
        require(bytes in 1L..SocialAcademyRepository.MAX_SPARK_REEL_BYTES)
        require(count.toLong() == (bytes + chunkSize - 1) / chunkSize)
        var attempted = 0
        try {
            stage("spark_draft", SocialAcademyRepository.REEL_DRAFT_TIMEOUT_MS, createDraft)
            onProgress(0.06f)
            val encoder = Base64.getEncoder()
            val buffer = ByteArray(chunkSize)
            val callbackContext = currentCoroutineContext().minusKey(kotlinx.coroutines.Job)
            withContext(Dispatchers.IO) {
                file.inputStream().use { input ->
                    repeat(count) { index ->
                        currentCoroutineContext().ensureActive()
                        val length = minOf(chunkSize.toLong(), bytes - index.toLong() * chunkSize).toInt()
                        var filled = 0
                        while (filled < length) {
                            val n = input.read(buffer, filled, length - filled)
                            if (n <= 0) throw IOException("تعذر قراءة الفيديو كاملاً.")
                            filled += n
                        }
                        if (index == count - 1 && input.read() != -1) {
                            throw IOException("تغيّر حجم الفيديو أثناء الرفع.")
                        }
                        val encoded = encoder.encodeToString(if (length == chunkSize) buffer else buffer.copyOf(length))
                        attempted = index + 1
                        stage("spark_chunk", chunkTimeoutMs) { writeChunk(index, encoded) }
                        withContext(callbackContext) { onProgress(0.06f + 0.84f * attempted / count) }
                    }
                }
            }
            stage("spark_publish", SocialAcademyRepository.REEL_VERIFY_TIMEOUT_MS, publish)
        } catch (failure: Throwable) {
            // Awaiting a pending Firestore write offline used to keep the dialog stuck indefinitely.
            withContext(NonCancellable) {
                try {
                    withTimeoutOrNull(cleanupTimeoutMs) { discard(attempted) }
                } catch (cleanup: Exception) {
                    failure.addSuppressed(cleanup)
                }
            }
            throw failure
        }
        onProgress(1f)
    }

    fun decode(
        expectedBytes: Long,
        expectedCount: Long,
        chunks: Sequence<Pair<Long?, String?>>,
        output: OutputStream
    ) {
        fun incomplete(cause: Throwable? = null): Nothing = throw ReelUploadDiagnosticException(
            ReelUploadDiagnostics.CODE_INCOMPLETE_CHUNKS, "playback_verify", cause
        )
        if (expectedCount !in 1L..SocialAcademyRepository.MAX_SPARK_REEL_CHUNKS.toLong() ||
            expectedBytes !in 1L..SocialAcademyRepository.MAX_SPARK_REEL_BYTES) incomplete()
        val decoder = Base64.getDecoder()
        var count = 0L
        var total = 0L
        for ((index, value) in chunks) {
            if (index != count || count >= expectedCount || value.isNullOrEmpty()) incomplete()
            val bytes = try {
                decoder.decode(value)
            } catch (badData: IllegalArgumentException) {
                incomplete(badData)
            }
            total += bytes.size
            if (total > expectedBytes) incomplete()
            output.write(bytes)
            count++
        }
        if (count != expectedCount || total != expectedBytes) incomplete()
    }
}
