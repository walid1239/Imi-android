package com.walid.chat.core.audio

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/**
 * Local AAC/M4A voice note recorder & preview player for chat rooms.
 */
class VoiceNoteRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var player: MediaPlayer? = null
    private var currentFile: File? = null
    private var startMs: Long = 0L

    var isRecording: Boolean = false
        private set

    var isPlayingPreview: Boolean = false
        private set

    val recordedFile: File?
        get() = currentFile?.takeIf { it.exists() && it.length() > 0L }

    fun elapsedSeconds(): Int {
        if (!isRecording || startMs <= 0L) return 0
        return ((System.currentTimeMillis() - startMs) / 1000L).toInt().coerceAtLeast(0)
    }

    fun startRecording(): Result<File> = runCatching {
        stopPreview()
        discardRecording()

        val dir = File(context.cacheDir, "imi_voice_notes").apply { mkdirs() }
        val file = File(dir, "voice_${System.currentTimeMillis()}.m4a")
        val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context.applicationContext)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        rec.apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioEncodingBitRate(64_000)
            setAudioSamplingRate(44_100)
            setMaxDuration(120_000)
            setOutputFile(file.absolutePath)
            prepare()
            start()
        }
        recorder = rec
        currentFile = file
        startMs = System.currentTimeMillis()
        isRecording = true
        file
    }.onFailure {
        runCatching { recorder?.release() }
        recorder = null
        isRecording = false
    }

    fun stopRecording(): File? {
        if (!isRecording) return recordedFile
        isRecording = false
        val rec = recorder
        recorder = null
        val elapsedMs = if (startMs > 0L) System.currentTimeMillis() - startMs else 0L
        val stoppedCleanly = if (elapsedMs < 350L) {
            runCatching { rec?.reset() }
            false
        } else {
            runCatching { rec?.stop() }.isSuccess
        }
        runCatching { rec?.release() }
        if (!stoppedCleanly) {
            currentFile?.let { runCatching { it.delete() } }
            currentFile = null
            startMs = 0L
            return null
        }
        return recordedFile
    }

    /**
     * Hands off ownership of the recorded file to the persistent outbox/uploader
     * so subsequent [discardRecording] or [release] calls never delete a file mid-send.
     */
    fun detachRecordedFile(): File? {
        stopPreview()
        val file = stopRecording() ?: return null
        currentFile = null
        startMs = 0L
        return file
    }

    fun togglePreviewPlayback(onCompletion: () -> Unit): Result<Boolean> = runCatching {
        if (isPlayingPreview) {
            stopPreview()
            return@runCatching false
        }
        val file = recordedFile ?: error("No voice note file available.")
        stopPreview()
        val mp = MediaPlayer().apply {
            setDataSource(file.absolutePath)
            setOnCompletionListener {
                isPlayingPreview = false
                runCatching { it.release() }
                player = null
                onCompletion()
            }
            prepare()
            start()
        }
        player = mp
        isPlayingPreview = true
        true
    }.onFailure {
        stopPreview()
    }

    fun stopPreview() {
        isPlayingPreview = false
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
    }

    fun discardRecording() {
        stopPreview()
        if (isRecording) {
            isRecording = false
            val rec = recorder
            recorder = null
            val elapsedMs = if (startMs > 0L) System.currentTimeMillis() - startMs else 0L
            if (elapsedMs < 350L) {
                runCatching { rec?.reset() }
            } else {
                runCatching { rec?.stop() }
            }
            runCatching { rec?.release() }
        }
        currentFile?.let { runCatching { it.delete() } }
        currentFile = null
        startMs = 0L
    }

    fun release() {
        discardRecording()
    }
}
