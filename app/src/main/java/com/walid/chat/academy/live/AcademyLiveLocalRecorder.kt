package com.walid.chat.academy.live

import android.content.Context
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import androidx.annotation.OptIn
import androidx.media3.common.util.MediaFormatUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.muxer.Mp4Muxer
import androidx.media3.muxer.Muxer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import org.webrtc.VideoTrack
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

enum class LiveDurationPreset(val minutes: Int?) {
    AUTO(null),
    MIN_15(15),
    MIN_30(30),
    MIN_45(45),
    MIN_60(60);

    fun adaptiveVideoBitrateBps(): Int = when (this) {
        MIN_15 -> 720_000
        MIN_30 -> 350_000
        MIN_45 -> 220_000
        MIN_60 -> 170_000
        AUTO -> 550_000
    }

    fun audioBitrateBps(): Int = when (this) {
        MIN_15, AUTO -> 64_000
        MIN_30 -> 48_000
        MIN_45 -> 40_000
        MIN_60 -> 32_000
    }
}

data class LocalRecordingMeter(
    val isRecording: Boolean = false,
    val elapsedSec: Int = 0,
    val bytesWritten: Long = 0L,
    val overBudget: Boolean = false,
    val supported: Boolean = true,
    val errorMessage: String? = null
)

data class LocalReplayArtifact(
    val sessionId: String,
    val file: File,
    val durationSec: Int,
    val sizeBytes: Long
)

/**
 * Automatic private local recorder for Academy Live broadcasts.
 *
 * Captures frames directly from WebRTC [VideoTrack] via [VideoSink] and microphone
 * PCM samples from WebRTC's [org.webrtc.audio.JavaAudioDeviceModule] callback so Camera2
 * and AudioRecord are NEVER opened a second time on Android 8+ devices.
 *
 * Uses Media3 [Mp4Muxer] (pure Java MP4 container writer without native MPEG4Writer) and
 * stores output in app-private `cacheDir/live_replays/<sessionId>.mp4` targeting <= 95 MB.
 */
@OptIn(UnstableApi::class)
class AcademyLiveLocalRecorder(
    context: Context
) : VideoSink {

    private val replayCacheDir = File(context.applicationContext.cacheDir, "live_replays").apply {
        mkdirs()
    }

    private val lock = Any()
    private val active = AtomicBoolean(false)
    private val stopping = AtomicBoolean(false)

    private var sessionId: String = ""
    private var outputFile: File? = null
    private var outputStream: FileOutputStream? = null
    private var preset: LiveDurationPreset = LiveDurationPreset.AUTO
    private var attachedTrack: VideoTrack? = null

    private var videoCodec: MediaCodec? = null
    private var audioCodec: MediaCodec? = null
    private var muxer: Mp4Muxer? = null

    private var videoTrackToken: Muxer.TrackToken? = null
    private var audioTrackToken: Muxer.TrackToken? = null
    private var audioEnabled = false
    private var muxerStarted = false
    private var pendingVideoFormat: MediaFormat? = null
    private var pendingAudioFormat: MediaFormat? = null
    private var videoSamplesWritten = 0
    private var audioSamplesWritten = 0

    private var encoderWidth = 0
    private var encoderHeight = 0
    private var chosenColorFormat = MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
    private var startTimeNs = 0L
    private var lastVideoPtsUs = 0L
    private var firstAudioPtsNs = -1L
    private var lastAudioPtsUs = 0L
    private var audioSamplesFed = 0L
    private var audioSampleRate = 48_000
    private var audioChannels = 1

    private val pendingVideoSamples = ArrayDeque<Pair<ByteArray, MediaCodec.BufferInfo>>()
    private val pendingAudioSamples = ArrayDeque<Pair<ByteArray, MediaCodec.BufferInfo>>()

    private val _meter = MutableStateFlow(LocalRecordingMeter())
    val meter: StateFlow<LocalRecordingMeter> = _meter.asStateFlow()

    init {
        cleanupStaleCacheFiles(emptySet())
    }

    fun start(
        sessionId: String,
        videoTrack: VideoTrack?,
        durationPreset: LiveDurationPreset
    ): Boolean {
        synchronized(lock) {
            if (active.get()) return false
            if (videoTrack == null) {
                _meter.value = LocalRecordingMeter(
                    isRecording = false,
                    supported = false,
                    errorMessage = "Video track unavailable for local recording."
                )
                return false
            }

            this.sessionId = sessionId
            this.preset = durationPreset
            val file = File(replayCacheDir, "replay_${sessionId}.mp4")
            if (file.exists()) file.delete()
            this.outputFile = file
            this.outputStream = null
            this.muxer = null

            this.videoTrackToken = null
            this.audioTrackToken = null
            this.audioEnabled = false
            this.muxerStarted = false
            this.pendingVideoFormat = null
            this.pendingAudioFormat = null
            this.videoSamplesWritten = 0
            this.audioSamplesWritten = 0
            this.encoderWidth = 0
            this.encoderHeight = 0
            this.startTimeNs = System.nanoTime()
            this.lastVideoPtsUs = 0L
            this.firstAudioPtsNs = -1L
            this.lastAudioPtsUs = 0L
            this.audioSamplesFed = 0L
            this.pendingVideoSamples.clear()
            this.pendingAudioSamples.clear()

            attachedTrack = videoTrack
            active.set(true)
            stopping.set(false)
            runCatching { videoTrack.addSink(this) }.onFailure { err ->
                active.set(false)
                file.delete()
                outputFile = null
                _meter.value = LocalRecordingMeter(
                    isRecording = false,
                    supported = false,
                    errorMessage = err.message
                )
                return false
            }
            _meter.value = LocalRecordingMeter(
                isRecording = true,
                elapsedSec = 0,
                bytesWritten = 0L,
                overBudget = false,
                supported = true
            )
            return true
        }
    }

    override fun onFrame(frame: VideoFrame) {
        if (!active.get() || stopping.get()) return
        val i420Raw = runCatching { frame.buffer.toI420() }.getOrNull() ?: return
        try {
            synchronized(lock) {
                if (!active.get() || stopping.get()) return
                val targetW = (i420Raw.width.coerceAtMost(640) / 2) * 2
                val targetH = (i420Raw.height.coerceAtMost(480) / 2) * 2
                if (targetW <= 0 || targetH <= 0) return

                if (videoCodec == null) {
                    if (!initVideoEncoder(targetW, targetH)) {
                        disableSafely("Video encoder initialization failed.")
                        return
                    }
                }

                val codec = videoCodec ?: return
                val scaledBuf = if (i420Raw.width != encoderWidth || i420Raw.height != encoderHeight) {
                    i420Raw.cropAndScale(0, 0, i420Raw.width, i420Raw.height, encoderWidth, encoderHeight)
                } else {
                    null
                }
                val scaledI420 = try {
                    scaledBuf?.toI420()
                } finally {
                    scaledBuf?.release()
                }
                val source = scaledI420 ?: i420Raw
                try {
                    val inputIdx = codec.dequeueInputBuffer(0L)
                    if (inputIdx >= 0) {
                        val ptsUs = maxOf(lastVideoPtsUs + 1L, ((System.nanoTime() - startTimeNs) / 1000L).coerceAtLeast(0L))
                        lastVideoPtsUs = ptsUs
                        val bytesFed = feedVideoBuffer(codec, inputIdx, source)
                        codec.queueInputBuffer(inputIdx, 0, bytesFed, ptsUs, 0)
                    }
                    drainVideoEncoder(endOfStream = false)
                    updateMeterLocked()
                } finally {
                    scaledI420?.release()
                }
            }
        } catch (err: Throwable) {
            synchronized(lock) {
                disableSafely(err.message)
            }
        } finally {
            i420Raw.release()
        }
    }

    fun onAudioSamples(sampleRate: Int, channelCount: Int, pcmData: ByteArray) {
        if (!active.get() || stopping.get() || pcmData.isEmpty()) return
        synchronized(lock) {
            if (!active.get() || stopping.get() || videoCodec == null) return
            if (audioCodec == null && !audioEnabled && !muxerStarted) {
                initAudioEncoder(sampleRate, channelCount)
            }
            val codec = audioCodec ?: return
            try {
                var offset = 0
                while (offset < pcmData.size) {
                    val inputIdx = codec.dequeueInputBuffer(0L)
                    if (inputIdx < 0) break
                    val inputBuf = codec.getInputBuffer(inputIdx) ?: break
                    inputBuf.clear()
                    val toCopy = minOf(inputBuf.remaining(), pcmData.size - offset)
                    inputBuf.put(pcmData, offset, toCopy)
                    val ptsUs = if (firstAudioPtsNs < 0L) {
                        firstAudioPtsNs = System.nanoTime()
                        ((firstAudioPtsNs - startTimeNs) / 1000L).coerceAtLeast(0L)
                    } else {
                        val samplesInChunk = toCopy / (2 * audioChannels.coerceAtLeast(1))
                        audioSamplesFed += samplesInChunk
                        ((firstAudioPtsNs - startTimeNs) / 1000L) +
                            (audioSamplesFed * 1_000_000L) / audioSampleRate.coerceAtLeast(8000)
                    }
                    lastAudioPtsUs = maxOf(lastAudioPtsUs + 1L, ptsUs)
                    codec.queueInputBuffer(inputIdx, 0, toCopy, lastAudioPtsUs, 0)
                    offset += toCopy
                }
                drainAudioEncoder(endOfStream = false)
                updateMeterLocked()
            } catch (_: Throwable) {
                // Keep video recording unaffected if audio encoder fails mid-stream
                runCatching { audioCodec?.stop() }
                runCatching { audioCodec?.release() }
                audioCodec = null
                audioEnabled = false
                maybeStartMuxerLocked()
            }
        }
    }

    fun stop(): LocalReplayArtifact? {
        synchronized(lock) {
            if (!active.getAndSet(false)) {
                return null
            }
            stopping.set(true)
            runCatching { attachedTrack?.removeSink(this) }
            attachedTrack = null

            val elapsedSec = (((System.nanoTime() - startTimeNs) / 1_000_000_000L).toInt()).coerceAtLeast(1)

            // Signal EOS and drain video & audio encoders without deadlocking if EOS could not be queued
            videoCodec?.let { vc ->
                runCatching {
                    val idx = vc.dequeueInputBuffer(50_000L)
                    var eosQueued = false
                    if (idx >= 0) {
                        val ptsUs = maxOf(lastVideoPtsUs + 1L, ((System.nanoTime() - startTimeNs) / 1000L).coerceAtLeast(0L))
                        lastVideoPtsUs = ptsUs
                        vc.queueInputBuffer(idx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        eosQueued = true
                    }
                    drainVideoEncoder(endOfStream = eosQueued)
                }
            }
            audioCodec?.let { ac ->
                runCatching {
                    val idx = ac.dequeueInputBuffer(50_000L)
                    var eosQueued = false
                    if (idx >= 0) {
                        ac.queueInputBuffer(idx, 0, 0, lastAudioPtsUs + 1000L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        eosQueued = true
                    }
                    drainAudioEncoder(endOfStream = eosQueued)
                }
            }

            if (!muxerStarted && pendingVideoFormat != null && pendingVideoSamples.isNotEmpty()) {
                audioEnabled = pendingAudioFormat != null && pendingAudioSamples.isNotEmpty()
                maybeStartMuxerLocked(forceStart = true)
            }

            runCatching { videoCodec?.stop() }
            runCatching { videoCodec?.release() }
            videoCodec = null

            runCatching { audioCodec?.stop() }
            runCatching { audioCodec?.release() }
            audioCodec = null

            var muxCloseSucceeded = false
            val hasValidAudio = audioTrackToken == null || audioSamplesWritten > 0
            if (muxerStarted && videoSamplesWritten > 0 && hasValidAudio) {
                muxCloseSucceeded = runCatching { muxer?.close() }.isSuccess
            } else {
                runCatching { muxer?.close() }
            }
            runCatching { outputStream?.close() }
            outputStream = null
            muxer = null
            muxerStarted = false
            videoTrackToken = null
            audioTrackToken = null
            pendingVideoFormat = null
            pendingAudioFormat = null
            videoSamplesWritten = 0
            audioSamplesWritten = 0

            pendingVideoSamples.clear()
            pendingAudioSamples.clear()
            _meter.value = LocalRecordingMeter(isRecording = false, elapsedSec = elapsedSec)

            val file = outputFile
            outputFile = null
            val sid = sessionId
            sessionId = ""
            stopping.set(false)

            if (!muxCloseSucceeded || file == null || !file.exists() || file.length() <= 1024L || file.length() > AcademyLiveLimits.MAX_REPLAY_BYTES) {
                file?.delete()
                return null
            }
            return LocalReplayArtifact(
                sessionId = sid,
                file = file,
                durationSec = elapsedSec,
                sizeBytes = file.length()
            )
        }
    }

    fun discard(fileToDelete: File? = null) {
        stop()?.file?.delete()
        fileToDelete?.let { if (it.exists()) it.delete() }
    }

    private fun initVideoEncoder(width: Int, height: Int): Boolean {
        val codecInfo = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            .codecInfos
            .firstOrNull { info ->
                info.isEncoder && info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, ignoreCase = true) }
            } ?: return false

        val caps = codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val colorFormat = selectSupportedVideoColorFormat(caps.colorFormats) ?: return false

        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, colorFormat)
            setInteger(MediaFormat.KEY_BIT_RATE, preset.adaptiveVideoBitrateBps())
            setInteger(MediaFormat.KEY_FRAME_RATE, 24)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
        }

        return runCatching {
            val codec = MediaCodec.createByCodecName(codecInfo.name)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            videoCodec = codec
            encoderWidth = width
            encoderHeight = height
            chosenColorFormat = colorFormat
            true
        }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    private fun selectSupportedVideoColorFormat(supportedFormats: IntArray): Int? = listOf(
        MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible,
        MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar,
        MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
    ).firstOrNull { supportedFormats.contains(it) }

    @Suppress("DEPRECATION")
    private fun isSemiPlanarColorFormat(colorFormat: Int): Boolean =
        colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar

    private fun initAudioEncoder(sampleRate: Int, channelCount: Int) {
        val safeRate = if (sampleRate in 8000..48000) sampleRate else 48_000
        val safeChannels = channelCount.coerceIn(1, 2)
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, safeRate, safeChannels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, preset.audioBitrateBps())
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 32 * 1024)
        }
        runCatching {
            val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            audioCodec = codec
            audioEnabled = true
            audioSampleRate = safeRate
            audioChannels = safeChannels
        }.onFailure {
            audioCodec = null
            audioEnabled = false
        }
    }

    private fun feedVideoBuffer(
        codec: MediaCodec,
        inputIndex: Int,
        i420: VideoFrame.I420Buffer
    ): Int {
        val width = encoderWidth
        val height = encoderHeight
        val image = runCatching { codec.getInputImage(inputIndex) }.getOrNull()
        if (image != null && image.planes.size >= 3) {
            writeI420ToImage(i420, image, width, height)
            return (width * height * 3) / 2
        }
        val buf = codec.getInputBuffer(inputIndex) ?: return 0
        buf.clear()
        return writeI420ToByteBuffer(
            i420 = i420,
            dest = buf,
            width = width,
            height = height,
            semiPlanar = isSemiPlanarColorFormat(chosenColorFormat)
        )
    }

    private fun writeI420ToImage(i420: VideoFrame.I420Buffer, image: Image, width: Int, height: Int) {
        copyPlane(i420.dataY, i420.strideY, width, height, image.planes[0])
        copyPlane(i420.dataU, i420.strideU, width / 2, height / 2, image.planes[1])
        copyPlane(i420.dataV, i420.strideV, width / 2, height / 2, image.planes[2])
    }

    private fun copyPlane(
        src: ByteBuffer,
        srcStride: Int,
        planeW: Int,
        planeH: Int,
        destPlane: Image.Plane
    ) {
        val dst = destPlane.buffer
        val dstRowStride = destPlane.rowStride
        val dstPixelStride = destPlane.pixelStride
        val srcDup = src.duplicate()
        val rowBytes = ByteArray(planeW)
        for (row in 0 until planeH) {
            srcDup.position(row * srcStride)
            srcDup.get(rowBytes, 0, planeW)
            val dstRowStart = row * dstRowStride
            if (dstPixelStride == 1) {
                dst.position(dstRowStart)
                dst.put(rowBytes)
            } else {
                for (col in 0 until planeW) {
                    dst.put(dstRowStart + col * dstPixelStride, rowBytes[col])
                }
            }
        }
    }

    private fun writeI420ToByteBuffer(
        i420: VideoFrame.I420Buffer,
        dest: ByteBuffer,
        width: Int,
        height: Int,
        semiPlanar: Boolean
    ): Int {
        val yDup = i420.dataY.duplicate()
        val yRow = ByteArray(width)
        for (r in 0 until height) {
            yDup.position(r * i420.strideY)
            yDup.get(yRow, 0, width)
            dest.put(yRow)
        }
        val chromaW = width / 2
        val chromaH = height / 2
        val uDup = i420.dataU.duplicate()
        val vDup = i420.dataV.duplicate()
        val uRow = ByteArray(chromaW)
        val vRow = ByteArray(chromaW)
        if (semiPlanar) {
            val uvInterleaved = ByteArray(chromaW * 2)
            for (r in 0 until chromaH) {
                uDup.position(r * i420.strideU)
                vDup.position(r * i420.strideV)
                uDup.get(uRow, 0, chromaW)
                vDup.get(vRow, 0, chromaW)
                for (c in 0 until chromaW) {
                    uvInterleaved[c * 2] = uRow[c]
                    uvInterleaved[c * 2 + 1] = vRow[c]
                }
                dest.put(uvInterleaved)
            }
        } else {
            for (r in 0 until chromaH) {
                uDup.position(r * i420.strideU)
                uDup.get(uRow, 0, chromaW)
                dest.put(uRow)
            }
            for (r in 0 until chromaH) {
                vDup.position(r * i420.strideV)
                vDup.get(vRow, 0, chromaW)
                dest.put(vRow)
            }
        }
        return (width * height * 3) / 2
    }

    private fun drainVideoEncoder(endOfStream: Boolean) {
        val codec = videoCodec ?: return
        val info = MediaCodec.BufferInfo()
        var eosTryAgain = 0
        while (true) {
            val outIdx = codec.dequeueOutputBuffer(info, if (endOfStream) 10_000L else 0L)
            when {
                outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream || ++eosTryAgain >= 12) return
                }
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    eosTryAgain = 0
                    if (!muxerStarted && pendingVideoFormat == null) {
                        pendingVideoFormat = codec.outputFormat
                        maybeStartMuxerLocked()
                    }
                }
                outIdx >= 0 -> {
                    eosTryAgain = 0
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val activeVideoToken = videoTrackToken
                        if (muxerStarted && activeVideoToken != null) {
                            muxer?.writeSampleData(activeVideoToken, outBuf, info)
                            videoSamplesWritten++
                        } else if (!muxerStarted) {
                            val copy = ByteArray(info.size)
                            outBuf.get(copy)
                            val clonedInfo = MediaCodec.BufferInfo().apply {
                                set(0, info.size, info.presentationTimeUs, info.flags)
                            }
                            pendingVideoSamples.addLast(copy to clonedInfo)
                            maybeStartMuxerLocked()
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return
                }
                else -> if (!endOfStream) return
            }
        }
    }

    private fun drainAudioEncoder(endOfStream: Boolean) {
        val codec = audioCodec ?: return
        val info = MediaCodec.BufferInfo()
        var eosTryAgain = 0
        while (true) {
            val outIdx = codec.dequeueOutputBuffer(info, if (endOfStream) 10_000L else 0L)
            when {
                outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream || ++eosTryAgain >= 12) return
                }
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    eosTryAgain = 0
                    if (!muxerStarted && pendingAudioFormat == null) {
                        pendingAudioFormat = codec.outputFormat
                        maybeStartMuxerLocked()
                    }
                }
                outIdx >= 0 -> {
                    eosTryAgain = 0
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && info.size > 0) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val activeAudioToken = audioTrackToken
                        if (muxerStarted && activeAudioToken != null) {
                            muxer?.writeSampleData(activeAudioToken, outBuf, info)
                            audioSamplesWritten++
                        } else if (!muxerStarted) {
                            val copy = ByteArray(info.size)
                            outBuf.get(copy)
                            val clonedInfo = MediaCodec.BufferInfo().apply {
                                set(0, info.size, info.presentationTimeUs, info.flags)
                            }
                            pendingAudioSamples.addLast(copy to clonedInfo)
                            maybeStartMuxerLocked()
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return
                }
                else -> if (!endOfStream) return
            }
        }
    }

    private fun maybeStartMuxerLocked(forceStart: Boolean = false) {
        val file = outputFile ?: return
        val videoFormat = pendingVideoFormat ?: return
        if (muxerStarted || pendingVideoSamples.isEmpty()) return

        while (pendingVideoSamples.size > 1 &&
            (pendingVideoSamples.first().second.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) == 0
        ) {
            pendingVideoSamples.removeFirst()
        }

        val elapsedWaitNs = System.nanoTime() - startTimeNs
        val audioReady = pendingAudioFormat != null && pendingAudioSamples.isNotEmpty()
        if (!forceStart && !audioReady && elapsedWaitNs < 1_500_000_000L) {
            return
        }

        val includeAudio = audioReady && audioEnabled
        if (!includeAudio) {
            audioEnabled = false
            pendingAudioSamples.clear()
        }

        var fos: FileOutputStream? = null
        var mux: Mp4Muxer? = null
        try {
            fos = FileOutputStream(file)
            mux = Mp4Muxer.Builder(fos)
                .setSampleCopyEnabled(true)
                .build()
            val vToken = mux.addTrack(MediaFormatUtil.createFormatFromMediaFormat(videoFormat))
            val aToken = if (includeAudio) {
                mux.addTrack(MediaFormatUtil.createFormatFromMediaFormat(pendingAudioFormat!!))
            } else {
                null
            }

            outputStream = fos
            muxer = mux
            videoTrackToken = vToken
            audioTrackToken = aToken
            muxerStarted = true

            while (pendingVideoSamples.isNotEmpty()) {
                val (bytes, info) = pendingVideoSamples.removeFirst()
                mux.writeSampleData(vToken, ByteBuffer.wrap(bytes), info)
                videoSamplesWritten++
            }
            if (aToken != null) {
                while (pendingAudioSamples.isNotEmpty()) {
                    val (bytes, info) = pendingAudioSamples.removeFirst()
                    mux.writeSampleData(aToken, ByteBuffer.wrap(bytes), info)
                    audioSamplesWritten++
                }
            }
        } catch (err: Throwable) {
            runCatching { mux?.close() }
            runCatching { fos?.close() }
            outputStream = null
            muxer = null
            videoTrackToken = null
            audioTrackToken = null
            muxerStarted = false
            disableSafely(err.message ?: "MP4 muxer initialization failed.")
        }
    }

    private fun updateMeterLocked() {
        val elapsedSec = ((System.nanoTime() - startTimeNs) / 1_000_000_000L).toInt().coerceAtLeast(0)
        val bytes = outputFile?.length() ?: 0L
        _meter.value = LocalRecordingMeter(
            isRecording = active.get(),
            elapsedSec = elapsedSec,
            bytesWritten = bytes,
            overBudget = bytes > AcademyLiveLimits.MAX_REPLAY_BYTES,
            supported = true
        )
    }

    private fun disableSafely(reason: String?) {
        active.set(false)
        runCatching { attachedTrack?.removeSink(this) }
        attachedTrack = null
        runCatching { videoCodec?.release() }
        videoCodec = null
        runCatching { audioCodec?.release() }
        audioCodec = null
        runCatching { muxer?.close() }
        runCatching { outputStream?.close() }
        outputStream = null
        muxer = null
        muxerStarted = false
        videoTrackToken = null
        audioTrackToken = null
        pendingVideoFormat = null
        pendingAudioFormat = null
        videoSamplesWritten = 0
        audioSamplesWritten = 0
        pendingVideoSamples.clear()
        pendingAudioSamples.clear()
        outputFile?.delete()
        outputFile = null
        _meter.value = LocalRecordingMeter(
            isRecording = false,
            supported = false,
            errorMessage = reason
        )
    }

    /**
     * Removes unreferenced temporary replay cache files older than [maxAgeMs] (default 7 days).
     * Never deletes files belonging to [protectedSessionIds] (e.g., pending `awaiting_consent` or
     * `save_failed` recordings saved locally for later review).
     */
    fun cleanupStaleCacheFiles(
        protectedSessionIds: Set<String> = emptySet(),
        maxAgeMs: Long = STALE_REPLAY_MAX_AGE_MS
    ) {
        val cutoff = System.currentTimeMillis() - maxAgeMs
        replayCacheDir.listFiles()?.forEach { f ->
            if (!f.isFile || f.lastModified() >= cutoff) return@forEach
            val isProtected = protectedSessionIds.any { id ->
                id.isNotBlank() && f.name == "replay_${id}.mp4"
            }
            if (!isProtected) {
                f.delete()
            }
        }
    }

    companion object {
        const val STALE_REPLAY_MAX_AGE_MS = 7L * 24L * 60L * 60L * 1000L
    }
}
