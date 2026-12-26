package com.walid.chat.core.sync

import com.walid.chat.data.local.CachedMessageEntity
import com.walid.chat.data.local.SyncStateEntity

data class DeltaFetchPlan(
    val isInitialSync: Boolean,
    val sinceServerAtMillis: Long,
    val queryLimit: Int
)

data class ReadSavingsReport(
    val beforeReads: Int,
    val afterReads: Int,
    val savedReads: Int,
    val reductionPercent: Int
)

/**
 * Telegram `getDifference`-inspired incremental delta sync planner.
 * Computes lookback-safe watermarks, avoids advancing cursors past uncommitted writes,
 * and detects possible sequence gaps when a conversation receives more than [DEFAULT_DELTA_LIMIT]
 * messages while the device was offline.
 */
object DeltaSyncEngine {
    const val LOOKBACK_WINDOW_MS: Long = 5 * 60 * 1000L
    const val MAX_FUTURE_SKEW_MS: Long = 5 * 60 * 1000L
    const val DEFAULT_INITIAL_PAGE_LIMIT: Int = 50
    const val DEFAULT_DELTA_LIMIT: Int = 80

    fun planFetch(
        syncState: SyncStateEntity?,
        initialLimit: Int = DEFAULT_INITIAL_PAGE_LIMIT,
        deltaLimit: Int = DEFAULT_DELTA_LIMIT
    ): DeltaFetchPlan {
        val cursor = syncState?.lastSyncedServerAtMillis ?: 0L
        if (syncState == null || cursor <= 0L) {
            return DeltaFetchPlan(
                isInitialSync = true,
                sinceServerAtMillis = 0L,
                queryLimit = initialLimit.coerceAtLeast(1)
            )
        }
        val lookbackStart = (cursor - LOOKBACK_WINDOW_MS).coerceAtLeast(1L)
        return DeltaFetchPlan(
            isInitialSync = false,
            sinceServerAtMillis = lookbackStart,
            queryLimit = deltaLimit.coerceAtLeast(1)
        )
    }

    /**
     * Advances cursor only using server-committed (`!hasPendingWrites`) messages so latency-compensated
     * local writes never mask missing server events on reconnect.
     */
    fun computeNextCursor(
        messages: List<CachedMessageEntity>,
        previousCursorMs: Long,
        previousMessageId: String?,
        nowMillis: Long = System.currentTimeMillis()
    ): Pair<Long, String?> {
        val maxAllowedMs = nowMillis + MAX_FUTURE_SKEW_MS
        var bestMs = previousCursorMs.coerceIn(0L, maxAllowedMs)
        var bestId = previousMessageId

        for (msg in messages) {
            if (msg.hasPendingWrites || msg.createdAtMillis <= 0L) continue
            if (msg.createdAtMillis > maxAllowedMs) continue
            if (msg.createdAtMillis > bestMs ||
                (msg.createdAtMillis == bestMs && msg.id != bestId && msg.id > (bestId ?: ""))
            ) {
                bestMs = msg.createdAtMillis
                bestId = msg.id
            }
        }
        return bestMs to bestId
    }

    /**
     * Flags a potential message gap when a bounded delta fetch returns [queryLimit] committed rows
     * whose oldest item is strictly newer than the previous checkpoint.
     */
    fun detectSequenceGap(
        previousCursorMs: Long,
        fetchedMessages: List<CachedMessageEntity>,
        queryLimit: Int
    ): Boolean {
        if (previousCursorMs <= 0L || queryLimit <= 0) return false
        val committed = fetchedMessages.filter { !it.hasPendingWrites && it.createdAtMillis > 0L }
        if (committed.size < queryLimit) return false
        val oldestFetchedMs = committed.minOfOrNull { it.createdAtMillis } ?: return false
        return oldestFetchedMs > previousCursorMs
    }

    fun buildNextSyncState(
        ownerUid: String,
        conversationId: String,
        existingState: SyncStateEntity?,
        fetchedMessages: List<CachedMessageEntity>,
        queryLimit: Int,
        nowMillis: Long = System.currentTimeMillis()
    ): SyncStateEntity {
        val prevCursor = existingState?.lastSyncedServerAtMillis ?: 0L
        val (nextCursorMs, nextMsgId) = computeNextCursor(
            messages = fetchedMessages,
            previousCursorMs = prevCursor,
            previousMessageId = existingState?.lastSyncedMessageId,
            nowMillis = nowMillis
        )
        val oldestIncomingMs = fetchedMessages
            .filter { !it.hasPendingWrites && it.createdAtMillis > 0L }
            .minOfOrNull { it.createdAtMillis } ?: 0L
        val prevOldest = existingState?.oldestLoadedAtMillis ?: 0L
        val nextOldest = when {
            prevOldest <= 0L -> oldestIncomingMs
            oldestIncomingMs <= 0L -> prevOldest
            else -> minOf(prevOldest, oldestIncomingMs)
        }
        val gap = detectSequenceGap(prevCursor, fetchedMessages, queryLimit) ||
            (existingState?.gapDetected == true && fetchedMessages.isEmpty())

        return SyncStateEntity(
            ownerUid = ownerUid,
            conversationId = conversationId,
            lastSyncedServerAtMillis = nextCursorMs,
            lastSyncedMessageId = nextMsgId,
            oldestLoadedAtMillis = nextOldest,
            gapDetected = gap,
            consecutiveErrors = 0,
            updatedAtMillis = nowMillis
        )
    }

    fun estimateReadSavings(
        windowSizePerOpen: Int,
        reconnectOpens: Int,
        deltaMessagesReceived: Int
    ): ReadSavingsReport {
        val safeBefore = (windowSizePerOpen.coerceAtLeast(0) * reconnectOpens.coerceAtLeast(0))
        val safeAfter = (windowSizePerOpen.coerceAtLeast(0) + deltaMessagesReceived.coerceAtLeast(0))
            .coerceAtMost(safeBefore.coerceAtLeast(deltaMessagesReceived))
        val saved = (safeBefore - safeAfter).coerceAtLeast(0)
        val pct = if (safeBefore > 0) ((saved * 100.0) / safeBefore).toInt().coerceIn(0, 100) else 0
        return ReadSavingsReport(
            beforeReads = safeBefore,
            afterReads = safeAfter,
            savedReads = saved,
            reductionPercent = pct
        )
    }
}
