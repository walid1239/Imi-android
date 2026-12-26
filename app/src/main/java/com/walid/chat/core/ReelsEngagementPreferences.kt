package com.walid.chat.core

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.util.UUID

data class ReelComment(
    val id: String,
    val authorHandle: String,
    val authorUid: String,
    val text: String,
    val timestampMillis: Long
)

object ReelsEngagementPreferences {
    private const val PREFS_NAME = "imi_reels_engagement_prefs"
    private const val KEY_VIEWS_PREFIX = "views_"
    private const val KEY_COMMENTS_PREFIX = "comments_"
    private const val KEY_LIKES_PREFIX = "likes_"
    private const val KEY_NOT_INTERESTED_PREFIX = "not_interested_"

    private val gson = Gson()
    private val commentListType = object : TypeToken<List<ReelComment>>() {}.type

    fun getNotInterestedReelIds(context: Context, uid: String): Set<String> {
        val scopeKey = uid.ifBlank { "guest" }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getStringSet("$KEY_NOT_INTERESTED_PREFIX$scopeKey", emptySet())?.toSet().orEmpty()
    }

    fun markNotInterested(context: Context, uid: String, reelId: String): Set<String> {
        if (reelId.isBlank()) return getNotInterestedReelIds(context, uid)
        val scopeKey = uid.ifBlank { "guest" }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val current = prefs.getStringSet("$KEY_NOT_INTERESTED_PREFIX$scopeKey", emptySet())
            ?.toMutableSet() ?: mutableSetOf()
        current.add(reelId)
        prefs.edit().putStringSet("$KEY_NOT_INTERESTED_PREFIX$scopeKey", current).apply()
        return current.toSet()
    }

    fun getExtraViews(context: Context, reelId: String): Int {
        if (reelId.isBlank()) return 0
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt("$KEY_VIEWS_PREFIX$reelId", 0).coerceAtLeast(0)
    }

    fun recordView(context: Context, reelId: String): Int {
        if (reelId.isBlank()) return 0
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val updated = (prefs.getInt("$KEY_VIEWS_PREFIX$reelId", 0).coerceAtLeast(0)) + 1
        prefs.edit().putInt("$KEY_VIEWS_PREFIX$reelId", updated).apply()
        return updated
    }

    fun getLikedReelIds(context: Context, uid: String): Set<String> {
        val scopeKey = uid.ifBlank { "guest" }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getStringSet("$KEY_LIKES_PREFIX$scopeKey", emptySet())?.toSet().orEmpty()
    }

    fun toggleLike(context: Context, uid: String, reelId: String): Set<String> {
        if (reelId.isBlank()) return getLikedReelIds(context, uid)
        val scopeKey = uid.ifBlank { "guest" }
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val current = prefs.getStringSet("$KEY_LIKES_PREFIX$scopeKey", emptySet())?.toMutableSet() ?: mutableSetOf()
        if (reelId in current) {
            current.remove(reelId)
        } else {
            current.add(reelId)
        }
        prefs.edit().putStringSet("$KEY_LIKES_PREFIX$scopeKey", current).apply()
        return current.toSet()
    }

    fun getComments(context: Context, reelId: String): List<ReelComment> {
        if (reelId.isBlank()) return emptyList()
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString("$KEY_COMMENTS_PREFIX$reelId", null) ?: return emptyList()
        return runCatching {
            gson.fromJson<List<ReelComment>>(raw, commentListType).orEmpty()
        }.getOrDefault(emptyList())
    }

    fun addComment(
        context: Context,
        reelId: String,
        authorHandle: String,
        authorUid: String,
        text: String,
        nowMillis: Long = System.currentTimeMillis()
    ): List<ReelComment> {
        val cleanText = text.trim().take(400)
        if (reelId.isBlank() || cleanText.isBlank()) {
            return getComments(context, reelId)
        }
        val cleanHandle = normalizeHandle(authorHandle).ifBlank { "@imi_user" }
        val existing = getComments(context, reelId)
        val newComment = ReelComment(
            id = UUID.randomUUID().toString(),
            authorHandle = cleanHandle,
            authorUid = authorUid,
            text = cleanText,
            timestampMillis = nowMillis
        )
        val updated = (listOf(newComment) + existing).take(100)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString("$KEY_COMMENTS_PREFIX$reelId", gson.toJson(updated)).apply()
        return updated
    }

    fun normalizeHandle(raw: String): String {
        val stripped = raw.trim().replace(" ", "_").removePrefix("@")
        return if (stripped.isBlank()) "" else "@${stripped.take(36)}"
    }

    fun formatCompactCount(count: Int): String {
        val safe = count.coerceAtLeast(0)
        return when {
            safe >= 1_000_000 -> String.format("%.1fM", safe / 1_000_000f).removeSuffix(".0")
            safe >= 10_000 -> String.format("%.1fK", safe / 1_000f).removeSuffix(".0")
            else -> safe.toString()
        }
    }
}
