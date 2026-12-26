package com.walid.chat.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class VideoQualityPreset(val maxHeightPx: Int, val label: String) {
    P480(480, "480p"),
    P720(720, "720p"),
    P1080(1080, "1080p")
}

data class VideoSettings(
    val qualityPreset: VideoQualityPreset = VideoQualityPreset.P720,
    val autoplayMute: Boolean = true,
    val wifiOnlyPreload: Boolean = false
)

object VideoPreferences {
    private const val PREFS_NAME = "imi_video_preferences"
    private const val KEY_QUALITY = "quality_preset"
    private const val KEY_AUTOPLAY_MUTE = "autoplay_mute"
    private const val KEY_WIFI_ONLY_PRELOAD = "wifi_only_preload"

    private val _state = MutableStateFlow(VideoSettings())
    val state: StateFlow<VideoSettings> = _state.asStateFlow()

    fun read(context: Context): VideoSettings {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val qName = prefs.getString(KEY_QUALITY, VideoQualityPreset.P720.name)
        val preset = VideoQualityPreset.entries.firstOrNull { it.name == qName }
            ?: VideoQualityPreset.P720
        return VideoSettings(
            qualityPreset = preset,
            autoplayMute = prefs.getBoolean(KEY_AUTOPLAY_MUTE, true),
            wifiOnlyPreload = prefs.getBoolean(KEY_WIFI_ONLY_PRELOAD, false)
        ).also { _state.value = it }
    }

    fun save(context: Context, settings: VideoSettings) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_QUALITY, settings.qualityPreset.name)
            .putBoolean(KEY_AUTOPLAY_MUTE, settings.autoplayMute)
            .putBoolean(KEY_WIFI_ONLY_PRELOAD, settings.wifiOnlyPreload)
            .apply()
        _state.value = settings
    }
}
