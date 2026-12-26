package com.walid.chat.core.playback

import com.walid.chat.data.model.ReelItem

/**
 * Logical Feed Engine helpers for IMI Reels (Phase 2.4).
 *
 * Handles cursor pagination metadata, stable ordering, deduplication, and
 * privacy/lifecycle filtering. Does NOT implement recommendation scoring
 * (reserved for Phase 2.5).
 */
data class ReelsFeedCursor(
    val createdAtMillis: Long,
    val lastDocId: String
)

data class ReelsFeedPage(
    val items: List<ReelItem>,
    val nextCursor: ReelsFeedCursor?,
    val hasMore: Boolean
)

object ReelsFeedEngine {
    const val DEFAULT_PAGE_SIZE = 12
    const val MIN_PAGE_SIZE = 10
    const val MAX_PAGE_SIZE = 20

    val HIDDEN_PUBLICATION_STATES: Set<String> = setOf(
        "DRAFT", "UPLOADING", "UPLOADED", "PROCESSING", "VERIFYING",
        "READY_TO_PUBLISH", "PUBLISH_FAILED", "CANCELLED", "DELETING",
        "DELETE_FAILED", "DELETED"
    )

    val DELETED_PUBLICATION_STATES: Set<String> = setOf(
        "CANCELLED", "DELETING", "DELETE_FAILED", "DELETED"
    )

    fun clampPageSize(requested: Int): Int =
        requested.coerceIn(MIN_PAGE_SIZE, MAX_PAGE_SIZE)

    /**
     * Merges a newly fetched page into the existing list without duplicates or
     * losing current scroll positions.
     */
    fun mergeUniquePages(
        existing: List<ReelItem>,
        incoming: List<ReelItem>
    ): List<ReelItem> {
        if (existing.isEmpty()) return incoming.distinctBy { it.id }
        if (incoming.isEmpty()) return existing
        val seen = existing.mapTo(HashSet(existing.size + incoming.size)) { it.id }
        val result = ArrayList<ReelItem>(existing.size + incoming.size)
        result.addAll(existing)
        for (item in incoming) {
            if (seen.add(item.id)) {
                result.add(item)
            }
        }
        return result
    }

    /**
     * Returns true when the feed pager should proactively request the next cursor page.
     */
    fun shouldLoadMore(
        currentIndex: Int,
        totalLoaded: Int,
        hasMore: Boolean,
        isLoadingMore: Boolean,
        prefetchThreshold: Int = 3
    ): Boolean {
        if (!hasMore || isLoadingMore || totalLoaded <= 0) return false
        return currentIndex >= (totalLoaded - prefetchThreshold).coerceAtLeast(0)
    }

    /**
     * Deterministic check for whether a Firestore reel document may appear in the public feed.
     */
    fun isVisibleInPublicFeed(
        status: String?,
        publicationState: String?,
        visibility: String? = "public"
    ): Boolean {
        val st = status?.trim()?.lowercase().orEmpty()
        if (st != "approved") return false
        val pub = publicationState?.trim()?.uppercase().orEmpty()
        if (pub.isNotEmpty() && pub in HIDDEN_PUBLICATION_STATES) return false
        val vis = visibility?.trim()?.lowercase().orEmpty()
        if (vis.isNotEmpty() && vis == "private") return false
        return true
    }

    /**
     * Deterministic check for whether a Firestore reel document may appear in owner/pending lists.
     */
    fun isVisibleInOwnerOrPendingFeed(status: String?, publicationState: String?): Boolean {
        val st = status?.trim()?.lowercase().orEmpty()
        if (st == "deleted" || st == "cancelled") return false
        val pub = publicationState?.trim()?.uppercase().orEmpty()
        return pub !in DELETED_PUBLICATION_STATES
    }
}
