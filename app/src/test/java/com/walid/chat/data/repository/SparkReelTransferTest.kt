package com.walid.chat.data.repository

import com.walid.chat.core.ReelUploadDiagnosticException
import com.walid.chat.core.ReelUploadDiagnostics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

class SparkReelTransferTest {
    private fun fixture(bytes: ByteArray, test: suspend (File) -> Unit) {
        val file = File.createTempFile("imi-test-", ".mp4")
        try {
            file.writeBytes(bytes)
            runBlocking { test(file) }
        } finally {
            file.delete()
        }
    }

    @Test fun streamUploadAndPlaybackPreserveEveryByte() {
        val bytes = System.getenv("IMI_TEST_MP4")?.let { File(it).readBytes() }
            ?: ByteArray(SocialAcademyRepository.SPARK_REEL_CHUNK_BYTES * 2 + 13) { (it % 251).toByte() }
        val count = (bytes.size - 1) / SocialAcademyRepository.SPARK_REEL_CHUNK_BYTES + 1
        fixture(bytes) { file ->
            val parts = mutableListOf<Pair<Long, String>>()
            val progress = mutableListOf<Float>()
            var draft = false
            var published = false
            SparkReelTransfer.upload(file, file.length(), count,
                createDraft = { draft = true },
                writeChunk = { index, payload ->
                    assertTrue(draft && !published)
                    assertEquals(parts.size, index)
                    parts.add(index.toLong() to payload)
                },
                publish = { assertEquals(count, parts.size); published = true },
                discard = { fail("Unexpected cleanup") },
                onProgress = { progress.add(it) })
            assertTrue(published)
            assertTrue(progress.zipWithNext().all { (a, b) -> b > a })
            assertEquals(1f, progress.last(), 0f)
            val output = ByteArrayOutputStream()
            SparkReelTransfer.decode(bytes.size.toLong(), count.toLong(), parts.asSequence(), output)
            assertArrayEquals(bytes, output.toByteArray())
        }
    }

    @Test(timeout = 5000L) fun stalledChunkAndOfflineCleanupReturnRetryableError() {
        fixture(byteArrayOf(1, 2, 3)) { file ->
            var discarded = -1
            var published = false
            var lastProgress = 0f
            val error = runCatching {
                SparkReelTransfer.upload(file, 3L, 1,
                    createDraft = {}, writeChunk = { _, _ -> awaitCancellation() },
                    publish = { published = true },
                    discard = { discarded = it; awaitCancellation() },
                    onProgress = { lastProgress = it }, chunkTimeoutMs = 50, cleanupTimeoutMs = 50)
            }.exceptionOrNull()
            assertTrue(error is ReelUploadDiagnosticException)
            assertEquals(ReelUploadDiagnostics.CODE_TIMEOUT, ReelUploadDiagnostics.classifyFailureCode(error))
            assertEquals(1, discarded)
            assertFalse(published)
            assertEquals(0.06f, lastProgress, 0f)
            var retryPublished = false
            SparkReelTransfer.upload(file, 3L, 1, {}, { _, _ -> }, { retryPublished = true }, {}, {})
            assertTrue(retryPublished)
        }
    }

    @Test fun userCancellationStillCancelsAndCleansUp() {
        fixture(byteArrayOf(1)) { file ->
            var attempted = 0
            val error = runCatching {
                SparkReelTransfer.upload(file, 1L, 1, {}, { _, _ -> throw CancellationException("stop") },
                    { fail("Published cancelled draft") }, { attempted = it }, {})
            }.exceptionOrNull()
            assertTrue(error is CancellationException)
            assertEquals(1, attempted)
        }
    }

    @Test fun changedSourceIsNotPublished() {
        fixture(byteArrayOf(1, 2)) { file ->
            for (size in listOf(1L, 3L)) {
                val error = runCatching {
                    SparkReelTransfer.upload(file, size, 1, {}, { _, _ -> }, { fail("Unexpected publish") }, {}, {})
                }.exceptionOrNull()
                assertTrue(error is IOException)
            }
        }
    }

    @Test fun invalidOrIncompleteVideoIsNotAcceptedForPlayback() {
        val first = 0L to "AQI="
        val last = 1L to "AwQ="
        for (parts in listOf(listOf(first), listOf(first, first), listOf(last, first),
            listOf(first, 1L to "Aw=="), listOf(first, 1L to "broken!"), listOf(first, last, last))) {
            val error = runCatching {
                SparkReelTransfer.decode(4L, 2L, parts.asSequence(), ByteArrayOutputStream())
            }.exceptionOrNull()
            assertEquals(ReelUploadDiagnostics.CODE_INCOMPLETE_CHUNKS, ReelUploadDiagnostics.classifyFailureCode(error))
        }
    }
}
