package com.walid.chat.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AudioRoutePreference {
    EARPIECE,
    SPEAKER,
    BLUETOOTH
}

data class CallSettings(
    val defaultRoute: AudioRoutePreference = AudioRoutePreference.EARPIECE,
    val vibrateOnIncoming: Boolean = true,
    val lowDataMode: Boolean = false
)

object CallPreferences {
    private const val PREFS_NAME = "imi_call_preferences"
    private const val KEY_ROUTE = "default_route"
    private const val KEY_VIBRATE = "vibrate_incoming"
    private const val KEY_LOW_DATA = "low_data_mode"

    private val _state = MutableStateFlow(CallSettings())
    val state: StateFlow<CallSettings> = _state.asStateFlow()

    fun read(context: Context): CallSettings {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val routeName = prefs.getString(KEY_ROUTE, AudioRoutePreference.EARPIECE.name)
        val route = AudioRoutePreference.entries.firstOrNull { it.name == routeName }
            ?: AudioRoutePreference.EARPIECE
        return CallSettings(
            defaultRoute = route,
            vibrateOnIncoming = prefs.getBoolean(KEY_VIBRATE, true),
            lowDataMode = prefs.getBoolean(KEY_LOW_DATA, false)
        ).also { _state.value = it }
    }

    fun save(context: Context, settings: CallSettings) {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ROUTE, settings.defaultRoute.name)
            .putBoolean(KEY_VIBRATE, settings.vibrateOnIncoming)
            .putBoolean(KEY_LOW_DATA, settings.lowDataMode)
            .apply()
        _state.value = settings
    }
}
