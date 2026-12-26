package com.walid.chat.core.recommendations

import com.walid.chat.data.local.ChatDao
import com.walid.chat.data.local.ReelBehaviorEntity
import com.walid.chat.data.model.ReelItem
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.ln

/**
 * Multi-stage on-device Reels recommendation engine:
 * 1. Privacy & Integrity Filtering (blocked creators, user-hidden "Not interested" reels, muted creators)
 * 2. Candidate Retrieval (followed creators, behavioral topic/author matches, trending, fresh content)
 * 3. Early Ranking (fast lightweight scoring pass)
 * 4. Late Ranking (fine-grained personalized scoring + engagement rate + creator authority + recency)
 * 5. Diversity (creator spacing to avoid repetitive back-to-back reels from the same creator)
 * 6. Feedback Loop (on-device watch completion, skips, likes/comments/shares/bookmarks, "Not interested")
 */
object ReelsBehavioralEngine {
    private val hashtagRegex = Regex("#([\\p{L}\\p{N}_]{2,30})")
    private const val EARLY_STAGE_CAP = 120
    private const val FRESH_WINDOW_MILLIS = 7L * 24L * 3_600_000L
    private val behaviorMutex = Mutex()

    private fun safeUnitFloat(value: Float): Float =
        if (value.isFinite()) value.coerceIn(0f, 1f) else 0f

    private fun safeFiniteScore(value: Float): Float =
        if (value.isFinite()) value else 0f

    private fun safePopularitySum(reel: ReelItem): Long {
        val likes = reel.likesCount.coerceAtLeast(0).toLong()
        val comments = reel.commentsCount.coerceAtLeast(0).toLong()
        val views = reel.viewsCount.coerceAtLeast(0).toLong()
        return (likes * 2L + comments * 3L + views).coerceIn(0L, Long.MAX_VALUE / 2L)
    }

    fun extractHashtags(caption: String): List<String> {
        return hashtagRegex.findAll(caption.lowercase())
            .map { it.groupValues[1] }
            .distinct()
            .take(10)
            .toList()
    }

    /**
     * Stage 1: Privacy & Integrity Filtering.
     * Excludes reels from blocked/muted creators or explicitly dismissed ("Not interested") reels.
     */
    fun filterPrivacyAndIntegrity(
        reels: List<ReelItem>,
        blockedCreatorUids: Set<String> = emptySet(),
        notInterestedReelIds: Set<String> = emptySet(),
        mutedCreatorUids: Set<String> = emptySet()
    ): List<ReelItem> {
        if (reels.isEmpty()) return emptyList()
        val seenIds = HashSet<String>(reels.size)
        return reels.filter { reel ->
            reel.id.isNotBlank() &&
                seenIds.add(reel.id) &&
                reel.id !in notInterestedReelIds &&
                reel.ownerUid !in blockedCreatorUids &&
                reel.ownerUid !in mutedCreatorUids
        }
    }

    /**
     * Stage 2: Candidate Retrieval.
     * Ensures coverage across followed creators, affinity topics, recent uploads, and high-engagement reels.
     */
    fun retrieveCandidates(
        eligibleReels: List<ReelItem>,
        behaviors: List<ReelBehaviorEntity>,
        followedCreatorUids: Set<String>,
        nowMillis: Long = System.currentTimeMillis()
    ): List<ReelItem> {
        if (eligibleReels.size <= 30) return eligibleReels

        val preferredAuthors = behaviors.asSequence()
            .filter { computeBehaviorSignal(it) > 0.5f && it.authorUid.isNotBlank() }
            .map { it.authorUid }
            .toSet()
        val preferredTags = behaviors.asSequence()
            .filter { computeBehaviorSignal(it) > 0.5f }
            .flatMap { it.tagsCsv.split(",").asSequence().map(String::trim).filter(String::isNotEmpty) }
            .toSet()

        val selectedIds = LinkedHashSet<String>()
        val candidates = mutableListOf<ReelItem>()

        fun addCandidate(reel: ReelItem) {
            if (selectedIds.add(reel.id)) {
                candidates += reel
            }
        }

        // Followed & affinity-matched creators/tags
        eligibleReels.forEach { reel ->
            val tags = extractHashtags(reel.caption)
            val isFollowed = reel.ownerUid in followedCreatorUids || reel.isFollowingCreator
            val isAuthorMatch = reel.ownerUid in preferredAuthors
            val isTagMatch = tags.any { it in preferredTags }
            val isFresh = reel.createdAtMillis in 1L..nowMillis &&
                (nowMillis - reel.createdAtMillis) <= FRESH_WINDOW_MILLIS
            if (isFollowed || isAuthorMatch || isTagMatch || isFresh) {
                addCandidate(reel)
            }
        }

        // Trending / popular fallback pool
        eligibleReels
            .sortedByDescending { safePopularitySum(it) }
            .take(50)
            .forEach(::addCandidate)

        // Include any remaining eligible reels so catalog discovery stays complete
        eligibleReels.forEach(::addCandidate)
        return candidates
    }

    /**
     * Stage 3: Early Ranking (lightweight pass prioritizing followed, recent, and popular candidates).
     */
    fun earlyRank(
        candidates: List<ReelItem>,
        followedCreatorUids: Set<String>,
        nowMillis: Long = System.currentTimeMillis(),
        limit: Int = EARLY_STAGE_CAP
    ): List<ReelItem> {
        if (candidates.size <= 1) return candidates
        return candidates
            .mapIndexed { idx, reel ->
                var early = 0f
                if (reel.ownerUid in followedCreatorUids || reel.isFollowingCreator) early += 3.0f
                early += ln((1L + safePopularitySum(reel)).toDouble()).toFloat() * 0.6f
                if (reel.createdAtMillis in 1L..nowMillis) {
                    val ageHours = (nowMillis - reel.createdAtMillis).toFloat() / 3_600_000f
                    early += (1.2f * (1f - (ageHours / 168f).coerceIn(0f, 1f)))
                }
                Triple(reel, safeFiniteScore(early), idx)
            }
            .sortedWith(
                compareByDescending<Triple<ReelItem, Float, Int>> { it.second }
                    .thenBy { it.third }
            )
            .take(limit)
            .map { it.first }
    }

    /**
     * Stage 4: Late Ranking (deep behavioral affinity + cross-user quality + freshness).
     */
    fun lateRank(
        earlyCandidates: List<ReelItem>,
        behaviors: List<ReelBehaviorEntity>,
        followedCreatorUids: Set<String>,
        nowMillis: Long = System.currentTimeMillis()
    ): List<ReelItem> {
        if (earlyCandidates.size <= 1) return earlyCandidates

        val behaviorsById = behaviors.associateBy { it.reelId }
        val authorAffinity = mutableMapOf<String, Float>()
        val tagAffinity = mutableMapOf<String, Float>()

        behaviors.forEach { entry ->
            val signalScore = computeBehaviorSignal(entry)
            if (entry.authorUid.isNotBlank()) {
                authorAffinity[entry.authorUid] = (authorAffinity[entry.authorUid] ?: 0f) + signalScore
            }
            entry.tagsCsv.split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .forEach { tag ->
                    tagAffinity[tag] = (tagAffinity[tag] ?: 0f) + signalScore
                }
        }

        return earlyCandidates
            .mapIndexed { originalIndex, reel ->
                val score = computeReelScore(
                    reel = reel,
                    behaviorsById = behaviorsById,
                    authorAffinity = authorAffinity,
                    tagAffinity = tagAffinity,
                    followedCreatorUids = followedCreatorUids,
                    nowMillis = nowMillis
                )
                Triple(reel, score, originalIndex)
            }
            .sortedWith(
                compareByDescending<Triple<ReelItem, Float, Int>> { it.second }
                    .thenBy { it.third }
            )
            .map { it.first }
    }

    /**
     * Stage 5: Creator Diversity.
     * Prevents consecutive back-to-back reels from the exact same creator when other creators exist nearby.
     */
    fun applyCreatorDiversity(rankedReels: List<ReelItem>): List<ReelItem> {
        if (rankedReels.size <= 2) return rankedReels
        val remaining = rankedReels.toMutableList()
        val diversified = mutableListOf<ReelItem>()

        while (remaining.isNotEmpty()) {
            val lastCreator = diversified.lastOrNull()?.ownerUid
            val nextIdx = if (lastCreator.isNullOrBlank()) {
                0
            } else {
                val differentIdx = remaining.indexOfFirst {
                    it.ownerUid != lastCreator && it.ownerUid.isNotBlank()
                }
                if (differentIdx in 1..4) differentIdx else if (differentIdx == 0) 0 else 0
            }
            diversified += remaining.removeAt(nextIdx)
        }
        return diversified
    }

    /**
     * Runs the complete multi-stage For You recommendation pipeline.
     */
    fun rankForYouReels(
        reels: List<ReelItem>,
        behaviors: List<ReelBehaviorEntity>,
        followedCreatorUids: Set<String>,
        nowMillis: Long = System.currentTimeMillis(),
        blockedCreatorUids: Set<String> = emptySet(),
        notInterestedReelIds: Set<String> = emptySet(),
        mutedCreatorUids: Set<String> = emptySet()
    ): List<ReelItem> {
        val eligible = filterPrivacyAndIntegrity(
            reels = reels,
            blockedCreatorUids = blockedCreatorUids,
            notInterestedReelIds = notInterestedReelIds,
            mutedCreatorUids = mutedCreatorUids
        )
        if (eligible.size <= 1) return eligible

        val candidates = retrieveCandidates(
            eligibleReels = eligible,
            behaviors = behaviors,
            followedCreatorUids = followedCreatorUids,
            nowMillis = nowMillis
        )
        val early = earlyRank(
            candidates = candidates,
            followedCreatorUids = followedCreatorUids,
            nowMillis = nowMillis
        )
        val ranked = lateRank(
            earlyCandidates = early,
            behaviors = behaviors,
            followedCreatorUids = followedCreatorUids,
            nowMillis = nowMillis
        )
        return applyCreatorDiversity(ranked)
    }

    internal fun computeBehaviorSignal(entry: ReelBehaviorEntity): Float {
        val completion = safeUnitFloat(entry.maxCompletionRatio)
        var score = completion * 2.0f
        if (entry.liked) score += 2.5f
        if (entry.commented) score += 3.0f
        if (entry.shared) score += 3.5f
        if (entry.bookmarked) score += 3.2f
        if (entry.skipCount > 0 && completion < 0.25f) {
            score -= (entry.skipCount.coerceAtMost(4) * 1.4f)
        }
        return safeFiniteScore(score)
    }

    /**
     * Smoothed engagement rate using Bayesian prior smoothing.
     * Prevents single-view/single-like anomalies from dominating high-volume quality content.
     */
    fun computeBayesianEngagementRate(
        reel: ReelItem,
        priorWeight: Float = 25f,
        priorRate: Float = 0.04f
    ): Float {
        val safeWeight = if (priorWeight.isFinite()) priorWeight.coerceAtLeast(1f) else 25f
        val safePriorRate = safeUnitFloat(priorRate)
        val weightedEngagement = (reel.likesCount.coerceAtLeast(0).toFloat() * 1.5f +
            reel.commentsCount.coerceAtLeast(0).toFloat() * 2.5f).coerceAtLeast(0f)
        val views = reel.viewsCount.coerceAtLeast(0).toFloat()
        return safeFiniteScore((weightedEngagement + (safeWeight * safePriorRate)) / (views + safeWeight))
    }

    internal fun computeReelScore(
        reel: ReelItem,
        behaviorsById: Map<String, ReelBehaviorEntity>,
        authorAffinity: Map<String, Float>,
        tagAffinity: Map<String, Float>,
        followedCreatorUids: Set<String>,
        nowMillis: Long = System.currentTimeMillis()
    ): Float {
        var score = 0f

        if (reel.ownerUid in followedCreatorUids || reel.isFollowingCreator) {
            score += 2.5f
        }
        score += (authorAffinity[reel.ownerUid] ?: 0f).coerceIn(-6f, 12f) * 1.4f

        val tags = extractHashtags(reel.caption)
        tags.forEach { tag ->
            score += (tagAffinity[tag] ?: 0f).coerceIn(-4f, 8f)
        }

        // Cross-user signals: log popularity + Bayesian engagement rate + creator followers + recency
        val engagementScore = ln((1L + safePopularitySum(reel)).toDouble()).toFloat()
        score += safeFiniteScore(engagementScore) * 0.7f

        val bayesianRate = computeBayesianEngagementRate(reel)
        score += (bayesianRate * 3.5f).coerceIn(0f, 3.5f)

        if (reel.creatorFollowersCount > 0) {
            score += safeFiniteScore(ln((1L + reel.creatorFollowersCount.toLong()).toDouble()).toFloat()) * 0.45f
        }

        if (reel.createdAtMillis in 1L..nowMillis) {
            val ageHours = (nowMillis - reel.createdAtMillis).toFloat() / 3_600_000f
            val recencyBonus = (1.5f * (1f - (ageHours / 168f).coerceIn(0f, 1f)))
            score += recencyBonus
        }

        val existingBehavior = behaviorsById[reel.id]
        if (existingBehavior == null) {
            score += 1.6f
        } else {
            val safeCompletion = safeUnitFloat(existingBehavior.maxCompletionRatio)
            if (existingBehavior.skipCount > 0 && safeCompletion < 0.25f) {
                score -= existingBehavior.skipCount.coerceAtMost(10) * 1.2f
            }
            if (safeCompletion >= 0.85f && !existingBehavior.liked) {
                score -= 0.6f
            }
        }
        return safeFiniteScore(score)
    }

    suspend fun recordWatchEvent(
        dao: ChatDao,
        reel: ReelItem,
        watchedMs: Long,
        durationMs: Long,
        skippedEarly: Boolean
    ) {
        if (reel.id.isBlank() || watchedMs < 150L) return
        behaviorMutex.withLock {
            val existing = dao.getBehavior(reel.id)
            val safeDuration = durationMs.coerceAtLeast(1L)
            val completion = safeUnitFloat(watchedMs.toFloat() / safeDuration.toFloat())
            val prevCompletion = existing?.maxCompletionRatio?.let(::safeUnitFloat) ?: 0f
            val tagsCsv = extractHashtags(reel.caption).joinToString(",")
            val next = ReelBehaviorEntity(
                reelId = reel.id,
                authorUid = reel.ownerUid,
                tagsCsv = tagsCsv.ifBlank { existing?.tagsCsv.orEmpty() },
                totalWatchMs = ((existing?.totalWatchMs ?: 0L).coerceAtLeast(0L) + watchedMs).coerceAtLeast(0L),
                maxCompletionRatio = maxOf(prevCompletion, completion),
                skipCount = ((existing?.skipCount ?: 0).coerceAtLeast(0) + if (skippedEarly) 1 else 0).coerceAtMost(100),
                liked = existing?.liked ?: reel.isLiked,
                commented = existing?.commented ?: false,
                shared = existing?.shared ?: false,
                bookmarked = existing?.bookmarked ?: false,
                lastInteractedAtMillis = System.currentTimeMillis()
            )
            dao.upsertBehavior(next)
        }
    }

    suspend fun recordEngagementAction(
        dao: ChatDao,
        reel: ReelItem,
        liked: Boolean? = null,
        commented: Boolean? = null,
        shared: Boolean? = null,
        bookmarked: Boolean? = null
    ) {
        if (reel.id.isBlank()) return
        behaviorMutex.withLock {
            val existing = dao.getBehavior(reel.id)
            val tagsCsv = extractHashtags(reel.caption).joinToString(",")
            val next = ReelBehaviorEntity(
                reelId = reel.id,
                authorUid = reel.ownerUid,
                tagsCsv = tagsCsv.ifBlank { existing?.tagsCsv.orEmpty() },
                totalWatchMs = (existing?.totalWatchMs ?: 0L).coerceAtLeast(0L),
                maxCompletionRatio = existing?.maxCompletionRatio?.let(::safeUnitFloat) ?: 0f,
                skipCount = (existing?.skipCount ?: 0).coerceAtLeast(0),
                liked = liked ?: existing?.liked ?: reel.isLiked,
                commented = commented ?: existing?.commented ?: false,
                shared = shared ?: existing?.shared ?: false,
                bookmarked = bookmarked ?: existing?.bookmarked ?: false,
                lastInteractedAtMillis = System.currentTimeMillis()
            )
            dao.upsertBehavior(next)
        }
    }

    suspend fun recordNotInterested(
        dao: ChatDao,
        reel: ReelItem
    ) {
        if (reel.id.isBlank()) return
        behaviorMutex.withLock {
            val existing = dao.getBehavior(reel.id)
            val tagsCsv = extractHashtags(reel.caption).joinToString(",")
            val next = ReelBehaviorEntity(
                reelId = reel.id,
                authorUid = reel.ownerUid,
                tagsCsv = tagsCsv.ifBlank { existing?.tagsCsv.orEmpty() },
                totalWatchMs = (existing?.totalWatchMs ?: 0L).coerceAtLeast(0L),
                maxCompletionRatio = minOf(existing?.maxCompletionRatio?.let(::safeUnitFloat) ?: 0f, 0.1f),
                skipCount = ((existing?.skipCount ?: 0).coerceAtLeast(0) + 3).coerceAtMost(100),
                liked = existing?.liked ?: false,
                commented = existing?.commented ?: false,
                shared = existing?.shared ?: false,
                bookmarked = existing?.bookmarked ?: false,
                lastInteractedAtMillis = System.currentTimeMillis()
            )
            dao.upsertBehavior(next)
        }
    }
}
