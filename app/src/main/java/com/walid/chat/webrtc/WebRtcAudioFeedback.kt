package com.walid.chat.webrtc

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Provides WhatsApp-like call audio feedback:
 * - Outgoing soft ringback tone
 * - Incoming system ringtone + vibration respecting ringer mode
 * - Subtle end-call tone
 * - Proximity sensor screen-off WakeLock when holding phone to ear
 */
internal class WebRtcAudioFeedback(context: Context) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager

    private var ringbackJob: Job? = null
    private var toneGenerator: ToneGenerator? = null
    private var ringtonePlayer: MediaPlayer? = null
    private var proximityWakeLock: PowerManager.WakeLock? = null

    fun startOutgoingRingback(scope: CoroutineScope) {
        stopRingingAndRingback()
        ringbackJob = scope.launch(Dispatchers.Default) {
            val tg = runCatching { ToneGenerator(AudioManager.STREAM_VOICE_CALL, 65) }.getOrNull()
                ?: return@launch
            toneGenerator = tg
            try {
                while (isActive) {
                    runCatching { tg.startTone(ToneGenerator.TONE_SUP_RINGTONE, 1_100) }
                    delay(3_400L)
                }
            } finally {
                runCatching { tg.stopTone() }
                runCatching { tg.release() }
                if (toneGenerator === tg) {
                    toneGenerator = null
                }
            }
        }
    }

    fun startIncomingRingtone(vibrateEnabled: Boolean = true) {
        stopRingingAndRingback()
        val ringerMode = audioManager?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
        if (ringerMode == AudioManager.RINGER_MODE_SILENT) return

        if (ringerMode == AudioManager.RINGER_MODE_NORMAL) {
            runCatching {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                if (uri != null) {
                    val mp = MediaPlayer().apply {
                        setAudioAttributes(
                            AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build()
                        )
                        setDataSource(appContext, uri)
                        isLooping = true
                        prepare()
                        start()
                    }
                    ringtonePlayer = mp
                }
            }
        }

        if (vibrateEnabled) {
            startVibrationPattern()
        }
    }

    fun stopRingingAndRingback() {
        ringbackJob?.cancel()
        ringbackJob = null

        runCatching { toneGenerator?.stopTone() }
        runCatching { toneGenerator?.release() }
        toneGenerator = null

        runCatching {
            ringtonePlayer?.let {
                if (it.isPlaying) it.stop()
                it.release()
            }
        }
        ringtonePlayer = null

        stopVibration()
    }

    fun playCallEndedTone(scope: CoroutineScope) {
        stopRingingAndRingback()
        scope.launch(Dispatchers.Default) {
            runCatching {
                val tg = ToneGenerator(AudioManager.STREAM_VOICE_CALL, 60)
                tg.startTone(ToneGenerator.TONE_PROP_PROMPT, 240)
                delay(280L)
                tg.release()
            }
        }
    }

    fun updateProximityScreenOff(shouldLock: Boolean) {
        val pm = powerManager ?: return
        if (!shouldLock) {
            releaseProximityWakeLock()
            return
        }
        if (proximityWakeLock?.isHeld == true) return
        runCatching {
            if (pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
                val wl = pm.newWakeLock(
                    PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK,
                    "imi:webrtc_proximity_call"
                ).apply {
                    setReferenceCounted(false)
                    acquire(2L * 60L * 60L * 1000L)
                }
                proximityWakeLock = wl
            }
        }
    }

    fun stopAll() {
        stopRingingAndRingback()
        releaseProximityWakeLock()
    }

    private fun releaseProximityWakeLock() {
        runCatching {
            proximityWakeLock?.let {
                if (it.isHeld) it.release()
            }
        }
        proximityWakeLock = null
    }

    private fun startVibrationPattern() {
        val pattern = longArrayOf(0L, 700L, 500L, 700L, 1_200L)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                @Suppress("DEPRECATION")
                val vibrator = appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                vibrator?.vibrate(VibrationEffect.createWaveform(pattern, 0))
            }
        }
    }

    private fun stopVibration() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator?.cancel()
            } else {
                @Suppress("DEPRECATION")
                val vibrator = appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                vibrator?.cancel()
            }
        }
    }
}

interface CallAudioFocusController {
    fun requestCallFocus(): Boolean
    fun abandonCallFocus()
}

class AndroidCallAudioFocusController(
    context: Context
) : CallAudioFocusController {
    private val audioManager =
        context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val focusLock = Any()
    private var activeFocusRequest: AudioFocusRequest? = null

    override fun requestCallFocus(): Boolean {
        val am = audioManager ?: return false
        synchronized(focusLock) {
            if (activeFocusRequest != null) return true
            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attributes)
                .setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener { /* Handled cleanly without interrupting media pipeline */ }
                .build()
            val granted = runCatching {
                am.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            }.getOrDefault(false)
            if (granted) {
                activeFocusRequest = request
            }
            return granted
        }
    }

    override fun abandonCallFocus() {
        val am = audioManager ?: return
        synchronized(focusLock) {
            val req = activeFocusRequest ?: return
            activeFocusRequest = null
            runCatching { am.abandonAudioFocusRequest(req) }
        }
    }
}
