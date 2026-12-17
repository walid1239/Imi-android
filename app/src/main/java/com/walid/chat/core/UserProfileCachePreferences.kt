package com.walid.chat.core

import android.content.Context
import com.google.gson.Gson
import com.walid.chat.data.model.UserProfileData

object UserProfileCachePreferences {
    private const val PREFS_NAME = "imi_user_profile_cache"
    private val gson = Gson()

    fun save(context: Context, profile: UserProfileData) {
        if (profile.uid.isBlank()) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString("profile_${profile.uid}", gson.toJson(profile)).apply()
    }

    fun read(context: Context, uid: String): UserProfileData? {
        if (uid.isBlank()) return null
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString("profile_$uid", null) ?: return null
        return runCatching { gson.fromJson(raw, UserProfileData::class.java) }.getOrNull()
    }

    fun clear(context: Context, uid: String) {
        if (uid.isBlank()) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().remove("profile_$uid").apply()
    }
}
