package com.walid.chat.webrtc

import android.os.SystemClock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicReference

/**
 * Provides server-anchored epoch milliseconds using monotonic [SystemClock.elapsedRealtime]
 * deltas so stale-call checks do not depend on the device wall clock.
 *
 * Primary source: HTTP `Date` header (from `HEAD /api/v1/status` or `firestore.googleapis.com`).
 * Safe fallback when HTTP `Date` fails (302 redirect / offline / timeout): monotonic anchor
 * derived from the latest non-cached Firestore server snapshot `createdAt` timestamp.
 */
class ServerClock(
    private val elapsedRealtimeProvider: () -> Long = { SystemClock.elapsedRealtime() },
    private val fetchRemoteEpochMs: suspend () -> Long?
) {
    private data class Anchor(
        val serverEpochMs: Long,
        val capturedElapsedMs: Long
    )

    private val anchorRef = AtomicReference<Anchor?>(null)
    private val snapshotAnchorRef = AtomicReference<Anchor?>(null)
    private val syncMutex = Mutex()

    fun currentServerTimeMillis(): Long? {
        val anchor = anchorRef.get() ?: return null
        val elapsedDelta = (elapsedRealtimeProvider() - anchor.capturedElapsedMs).coerceAtLeast(0L)
        return anchor.serverEpochMs + elapsedDelta
    }

    fun currentFallbackSnapshotTimeMillis(): Long? {
        val anchor = snapshotAnchorRef.get() ?: return null
        val elapsedDelta = (elapsedRealtimeProvider() - anchor.capturedElapsedMs).coerceAtLeast(0L)
        return anchor.serverEpochMs + elapsedDelta
    }

    fun recordFirestoreSnapshotTime(snapshotEpochMs: Long) {
        if (snapshotEpochMs <= 0L) return
        val nowElapsed = elapsedRealtimeProvider()
        while (true) {
            val current = snapshotAnchorRef.get()
            val extrapolatedCurrent = current?.let {
                it.serverEpochMs + (nowElapsed - it.capturedElapsedMs).coerceAtLeast(0L)
            }
            if (extrapolatedCurrent != null && snapshotEpochMs <= extrapolatedCurrent) {
                return
            }
            val next = Anchor(serverEpochMs = snapshotEpochMs, capturedElapsedMs = nowElapsed)
            if (snapshotAnchorRef.compareAndSet(current, next)) {
                return
            }
        }
    }

    suspend fun ensureSynced(maxAgeMs: Long = DEFAULT_MAX_AGE_MS): Long? {
        val existing = anchorRef.get()
        if (existing != null) {
            val age = (elapsedRealtimeProvider() - existing.capturedElapsedMs).coerceAtLeast(0L)
            if (age < maxAgeMs) {
                return existing.serverEpochMs + age
            }
        }
        return syncMutex.withLock {
            val current = anchorRef.get()
            if (current != null) {
                val age = (elapsedRealtimeProvider() - current.capturedElapsedMs).coerceAtLeast(0L)
                if (age < maxAgeMs) {
                    return@withLock current.serverEpochMs + age
                }
            }
            val fetched = runCatching { fetchRemoteEpochMs() }.getOrNull()
            if (fetched != null && fetched > 0L) {
                anchorRef.set(Anchor(serverEpochMs = fetched, capturedElapsedMs = elapsedRealtimeProvider()))
                fetched
            } else {
                currentServerTimeMillis()
            }
        }
    }

    companion object {
        const val DEFAULT_MAX_AGE_MS = 5 * 60_000L
    }
}
