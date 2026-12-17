package com.walid.chat.core

import android.content.Context

object ReelsCreatorPreferences {
    private const val PREFS_NAME = "imi_reels_creator_prefs"

    fun hasCreatorPage(context: Context, uid: String): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean("has_page_$uid", false)
    }

    fun getCreatorHandle(context: Context, uid: String): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString("handle_$uid", "").orEmpty()
    }

    fun getCreatorBio(context: Context, uid: String): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString("bio_$uid", "").orEmpty()
    }

    fun saveCreatorPage(context: Context, uid: String, handle: String, bio: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putBoolean("has_page_$uid", true)
            .putString("handle_$uid", handle.take(40))
            .putString("bio_$uid", bio.take(160))
            .apply()
    }
}
