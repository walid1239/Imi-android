package com.walid.chat.webrtc

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Low-level WebRTC [PeerConnection] & hardware media lifecycle wrapper.
 *
 * Uses DTLS-SRTP (enforced natively by WebRTC Unified Plan), hardware AEC/NS audio,
 * Perfect Negotiation rollback support, queued ICE candidate buffering until remote SDP
 * is applied, local-only `getStats` candidate type telemetry, and deterministic release.
 */
interface PeerMediaSession {
    val eglContext: EglBase.Context?
    val localVideoTrack: VideoTrack?
    fun isSignalingStable(): Boolean
    suspend fun rollbackLocalDescription()
    suspend fun createOffer(iceRestart: Boolean = false): String
    suspend fun createAnswer(): String
    suspend fun setRemoteSdp(type: SessionDescription.Type, sdp: String)
    fun addRemoteIceCandidate(payload: IceCandidatePayload)
    fun setMicEnabled(enabled: Boolean)
    fun setCameraEnabled(enabled: Boolean)
    fun switchCamera()
    fun setSpeakerphone(enabled: Boolean)
    fun setAudioRoute(route: AudioRoute)
    fun isBluetoothHeadsetAvailable(): Boolean = false
    suspend fun readConnectionMetrics(): ConnectionMetrics
    fun dispose()
}

internal class WebRtcPeerSession(
    context: Context,
    iceServers: List<IceServerConfig>,
    private val isVideoCall: Boolean,
    private val initialAudioRoute: AudioRoute = if (isVideoCall) AudioRoute.SPEAKER else AudioRoute.EARPIECE,
    private val lowDataMode: Boolean = false,
    private val onLocalIceCandidate: (IceCandidatePayload) -> Unit,
    private val onIceConnectionChange: (PeerConnection.IceConnectionState) -> Unit,
    private val onRemoteVideoTrack: (VideoTrack?) -> Unit
) : PeerMediaSession {
    private val appContext = context.applicationContext
    private val disposed = AtomicBoolean(false)
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val previousAudioMode = audioManager?.mode ?: AudioManager.MODE_NORMAL
    @Suppress("DEPRECATION")
    private val previousSpeakerOn = audioManager?.isSpeakerphoneOn ?: false

    val eglBase: EglBase = EglBase.create()
    override val eglContext: EglBase.Context
        get() = eglBase.eglBaseContext
    private val factory: PeerConnectionFactory
    private val peerConnection: PeerConnection
    private val audioSource: AudioSource
    private val localAudioTrack: AudioTrack
    private var videoCapturer: CameraVideoCapturer? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null
    private var videoSource: VideoSource? = null
    override var localVideoTrack: VideoTrack? = null
        private set

    private val pendingRemoteCandidates = mutableListOf<IceCandidatePayload>()
    private var remoteDescriptionReady = false

    init {
        ensureFactoryInitialized(appContext)

        val audioModule = JavaAudioDeviceModule.builder(appContext)
            .setUseHardwareAcousticEchoCanceler(JavaAudioDeviceModule.isBuiltInAcousticEchoCancelerSupported())
            .setUseHardwareNoiseSuppressor(JavaAudioDeviceModule.isBuiltInNoiseSuppressorSupported())
            .createAudioDeviceModule()

        val encoderFactory = DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true)
        val decoderFactory = DefaultVideoDecoderFactory(eglBase.eglBaseContext)

        factory = PeerConnectionFactory.builder()
            .setAudioDeviceModule(audioModule)
            .setVideoEncoderFactory(encoderFactory)
            .setVideoDecoderFactory(decoderFactory)
            .createPeerConnectionFactory()
        audioModule.release()

        val rtcIceServers = iceServers.map { cfg ->
            val builder = PeerConnection.IceServer.builder(cfg.urls)
            if (!cfg.username.isNullOrBlank() && !cfg.credential.isNullOrBlank()) {
                builder.setUsername(cfg.username).setPassword(cfg.credential)
            }
            builder.createIceServer()
        }

        val rtcConfig = PeerConnection.RTCConfiguration(rtcIceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
        }

        peerConnection = factory.createPeerConnection(
            rtcConfig,
            object : PeerConnection.Observer {
                override fun onSignalingChange(newState: PeerConnection.SignalingState?) = Unit
                override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState?) {
                    if (newState != null && !disposed.get()) {
                        onIceConnectionChange(newState)
                    }
                }
                override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
                override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState?) = Unit
                override fun onIceCandidate(candidate: IceCandidate?) {
                    if (candidate == null || disposed.get()) return
                    val sdpMid = candidate.sdpMid ?: ""
                    if (WebRtcSecurityValidator.isValidIceCandidate(
                            candidate.sdp,
                            sdpMid,
                            candidate.sdpMLineIndex
                        )
                    ) {
                        onLocalIceCandidate(
                            IceCandidatePayload(
                                candidate = candidate.sdp,
                                sdpMid = sdpMid,
                                sdpMLineIndex = candidate.sdpMLineIndex
                            )
                        )
                    }
                }
                override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit
                override fun onAddStream(stream: MediaStream?) = Unit
                override fun onRemoveStream(stream: MediaStream?) = Unit
                override fun onDataChannel(channel: DataChannel?) = Unit
                override fun onRenegotiationNeeded() = Unit
                override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                    val track = receiver?.track() as? VideoTrack ?: return
                    if (!disposed.get()) {
                        onRemoteVideoTrack(track)
                    }
                }
                override fun onTrack(transceiver: RtpTransceiver?) {
                    val track = transceiver?.receiver?.track() as? VideoTrack ?: return
                    if (!disposed.get()) {
                        onRemoteVideoTrack(track)
                    }
                }
            }
        ) ?: error("تعذر تهيئة قناة المكالمة.")

        configureCommunicationAudio(initialAudioRoute)

        val audioConstraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
        }
        audioSource = factory.createAudioSource(audioConstraints)
        localAudioTrack = factory.createAudioTrack("imi_audio_0", audioSource).apply {
            setEnabled(true)
        }
        peerConnection.addTrack(localAudioTrack, listOf("imi_stream_0"))

        if (isVideoCall) {
            setupVideoCapture()
        }
    }

    private fun setupVideoCapture() {
        val enumerator = Camera2Enumerator(appContext)
        val deviceNames = enumerator.deviceNames
        val chosen = deviceNames.firstOrNull { enumerator.isFrontFacing(it) }
            ?: deviceNames.firstOrNull()
            ?: return

        val capturer = enumerator.createCapturer(chosen, null) ?: return
        val helper = SurfaceTextureHelper.create("ImiCaptureThread", eglBase.eglBaseContext)
        val source = factory.createVideoSource(capturer.isScreencast)
        try {
            capturer.initialize(helper, appContext, source.capturerObserver)
            val width = if (lowDataMode) 480 else 720
            val height = if (lowDataMode) 640 else 1280
            val fps = if (lowDataMode) 20 else 30
            capturer.startCapture(width, height, fps)
            val track = factory.createVideoTrack("imi_video_0", source).apply {
                setEnabled(true)
            }
            peerConnection.addTrack(track, listOf("imi_stream_0"))

            videoCapturer = capturer
            surfaceTextureHelper = helper
            videoSource = source
            localVideoTrack = track
        } catch (_: Throwable) {
            runCatching { capturer.stopCapture() }
            runCatching { capturer.dispose() }
            runCatching { helper.dispose() }
            runCatching { source.dispose() }
        }
    }

    override fun isSignalingStable(): Boolean =
        !disposed.get() && peerConnection.signalingState() == PeerConnection.SignalingState.STABLE

    override suspend fun rollbackLocalDescription() {
        if (disposed.get()) return
        if (peerConnection.signalingState() != PeerConnection.SignalingState.HAVE_LOCAL_OFFER) return
        runCatching {
            setLocalSdpSuspend(SessionDescription(SessionDescription.Type.ROLLBACK, ""))
        }
    }

    override suspend fun createOffer(iceRestart: Boolean): String {
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (isVideoCall) "true" else "false"))
            if (iceRestart) {
                mandatory.add(MediaConstraints.KeyValuePair("IceRestart", "true"))
            }
        }
        val sdp = createSdpSuspend { observer -> peerConnection.createOffer(observer, constraints) }
        setLocalSdpSuspend(sdp)
        return sdp.description
    }

    override suspend fun createAnswer(): String {
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (isVideoCall) "true" else "false"))
        }
        val sdp = createSdpSuspend { observer -> peerConnection.createAnswer(observer, constraints) }
        setLocalSdpSuspend(sdp)
        return sdp.description
    }

    override suspend fun setRemoteSdp(type: SessionDescription.Type, sdp: String) {
        val sessionDescription = SessionDescription(type, sdp)
        suspendCancellableCoroutine<Unit> { cont ->
            peerConnection.setRemoteDescription(
                object : SimpleSdpObserver() {
                    override fun onSetSuccess() {
                        if (cont.isActive) cont.resume(Unit)
                    }
                    override fun onSetFailure(error: String?) {
                        if (cont.isActive) {
                            cont.resumeWithException(IllegalStateException(error ?: "تعذر تطبيق جلسة SDP البعيدة."))
                        }
                    }
                },
                sessionDescription
            )
        }
        remoteDescriptionReady = true
        drainPendingCandidates()
    }

    override fun addRemoteIceCandidate(payload: IceCandidatePayload) {
        if (disposed.get()) return
        if (!remoteDescriptionReady) {
            synchronized(pendingRemoteCandidates) {
                pendingRemoteCandidates.add(payload)
            }
            return
        }
        peerConnection.addIceCandidate(
            IceCandidate(payload.sdpMid, payload.sdpMLineIndex, payload.candidate)
        )
    }

    private fun drainPendingCandidates() {
        val snapshot = synchronized(pendingRemoteCandidates) {
            val copy = pendingRemoteCandidates.toList()
            pendingRemoteCandidates.clear()
            copy
        }
        snapshot.forEach { payload ->
            peerConnection.addIceCandidate(
                IceCandidate(payload.sdpMid, payload.sdpMLineIndex, payload.candidate)
            )
        }
    }

    override fun setMicEnabled(enabled: Boolean) {
        if (!disposed.get()) {
            localAudioTrack.setEnabled(enabled)
        }
    }

    override fun setCameraEnabled(enabled: Boolean) {
        if (!disposed.get()) {
            localVideoTrack?.setEnabled(enabled)
        }
    }

    override fun switchCamera() {
        if (!disposed.get()) {
            runCatching { videoCapturer?.switchCamera(null) }
        }
    }

    override fun setSpeakerphone(enabled: Boolean) {
        setAudioRoute(if (enabled) AudioRoute.SPEAKER else AudioRoute.EARPIECE)
    }

    override fun setAudioRoute(route: AudioRoute) {
        configureCommunicationAudio(route)
    }

    override fun isBluetoothHeadsetAvailable(): Boolean {
        val am = audioManager ?: return false
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (!hasBluetoothConnectPermission()) return@runCatching false
                am.availableCommunicationDevices.any {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
                }
            } else {
                am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                } || am.isBluetoothScoAvailableOffCall
            }
        }.getOrDefault(false)
    }

    private fun hasBluetoothConnectPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return runCatching {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    private fun configureCommunicationAudio(route: AudioRoute) {
        val am = audioManager ?: return
        runCatching {
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val devices = am.availableCommunicationDevices
                val targetDevice = when (route) {
                    AudioRoute.BLUETOOTH -> {
                        if (hasBluetoothConnectPermission()) {
                            devices.firstOrNull {
                                it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                                    it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                            }
                        } else null
                    }
                    AudioRoute.SPEAKER -> devices.firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                    }
                    AudioRoute.EARPIECE -> devices.firstOrNull {
                        it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                    }
                }
                if (targetDevice != null) {
                    am.setCommunicationDevice(targetDevice)
                } else if (route == AudioRoute.SPEAKER) {
                    @Suppress("DEPRECATION")
                    am.isSpeakerphoneOn = true
                } else {
                    am.clearCommunicationDevice()
                }
            } else {
                when (route) {
                    AudioRoute.BLUETOOTH -> {
                        @Suppress("DEPRECATION")
                        am.isSpeakerphoneOn = false
                        @Suppress("DEPRECATION")
                        am.startBluetoothSco()
                        @Suppress("DEPRECATION")
                        am.isBluetoothScoOn = true
                    }
                    AudioRoute.SPEAKER -> {
                        @Suppress("DEPRECATION")
                        if (am.isBluetoothScoOn) {
                            am.isBluetoothScoOn = false
                            am.stopBluetoothSco()
                        }
                        @Suppress("DEPRECATION")
                        am.isSpeakerphoneOn = true
                    }
                    AudioRoute.EARPIECE -> {
                        @Suppress("DEPRECATION")
                        if (am.isBluetoothScoOn) {
                            am.isBluetoothScoOn = false
                            am.stopBluetoothSco()
                        }
                        @Suppress("DEPRECATION")
                        am.isSpeakerphoneOn = false
                    }
                }
            }
        }
    }

    override suspend fun readConnectionMetrics(): ConnectionMetrics {
        if (disposed.get()) return ConnectionMetrics()
        val deferred = CompletableDeferred<ConnectionMetrics>()
        peerConnection.getStats { report ->
            var rttMs: Long? = null
            var localType: String? = null
            var remoteType: String? = null
            val statsMap = report.statsMap
            val selectedPair = statsMap.values.firstOrNull { stats ->
                stats.type == "candidate-pair" &&
                    (stats.members["selected"] == true || stats.members["nominated"] == true) &&
                    stats.members["state"] == "succeeded"
            }
            if (selectedPair != null) {
                val rttSeconds = (selectedPair.members["currentRoundTripTime"] as? Number)?.toDouble()
                if (rttSeconds != null && rttSeconds >= 0.0) {
                    rttMs = (rttSeconds * 1000.0).toLong()
                }
                val localCandId = selectedPair.members["localCandidateId"] as? String
                val remoteCandId = selectedPair.members["remoteCandidateId"] as? String
                localType = (localCandId?.let { statsMap[it]?.members?.get("candidateType") } as? String)
                remoteType = (remoteCandId?.let { statsMap[it]?.members?.get("candidateType") } as? String)
            }
            val isRelay = localType == "relay" || remoteType == "relay"
            if (localType != null || remoteType != null) {
                // Local-only candidate type telemetry (no call content, SDP, or user PII).
                Log.i(
                    STATS_TAG,
                    "candidate_pair local=${localType ?: "unknown"} remote=${remoteType ?: "unknown"} rttMs=${rttMs ?: -1}"
                )
            }
            deferred.complete(
                ConnectionMetrics(
                    rttMs = rttMs,
                    localCandidateType = localType,
                    remoteCandidateType = remoteType,
                    isUsingRelay = isRelay
                )
            )
        }
        return deferred.await()
    }

    override fun dispose() {
        if (!disposed.compareAndSet(false, true)) return
        runCatching { videoCapturer?.stopCapture() }
        runCatching { videoCapturer?.dispose() }
        videoCapturer = null
        runCatching { localVideoTrack?.dispose() }
        localVideoTrack = null
        runCatching { videoSource?.dispose() }
        videoSource = null
        runCatching { surfaceTextureHelper?.dispose() }
        surfaceTextureHelper = null
        runCatching { localAudioTrack.dispose() }
        runCatching { audioSource.dispose() }
        runCatching { peerConnection.close() }
        runCatching { peerConnection.dispose() }
        runCatching { factory.dispose() }
        runCatching { eglBase.release() }
        runCatching {
            audioManager?.let { am ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    am.clearCommunicationDevice()
                } else {
                    @Suppress("DEPRECATION")
                    if (am.isBluetoothScoOn) {
                        am.isBluetoothScoOn = false
                        am.stopBluetoothSco()
                    }
                    @Suppress("DEPRECATION")
                    am.isSpeakerphoneOn = previousSpeakerOn
                }
                am.mode = previousAudioMode
            }
        }
    }

    private suspend fun createSdpSuspend(
        block: (SdpObserver) -> Unit
    ): SessionDescription = suspendCancellableCoroutine { cont ->
        if (disposed.get()) {
            cont.resumeWithException(IllegalStateException("تم إغلاق جلسة الاتصال."))
            return@suspendCancellableCoroutine
        }
        block(object : SimpleSdpObserver() {
            override fun onCreateSuccess(sdp: SessionDescription?) {
                if (sdp != null && cont.isActive) cont.resume(sdp)
                else if (cont.isActive) cont.resumeWithException(IllegalStateException("فشل إنشاء SDP."))
            }
            override fun onCreateFailure(error: String?) {
                if (cont.isActive) cont.resumeWithException(IllegalStateException(error ?: "فشل إنشاء SDP."))
            }
        })
    }

    private suspend fun setLocalSdpSuspend(sdp: SessionDescription) = suspendCancellableCoroutine<Unit> { cont ->
        if (disposed.get()) {
            cont.resumeWithException(IllegalStateException("تم إغلاق جلسة الاتصال."))
            return@suspendCancellableCoroutine
        }
        peerConnection.setLocalDescription(
            object : SimpleSdpObserver() {
                override fun onSetSuccess() {
                    if (cont.isActive) cont.resume(Unit)
                }
                override fun onSetFailure(error: String?) {
                    if (cont.isActive) cont.resumeWithException(IllegalStateException(error ?: "فشل تطبيق SDP المحلي."))
                }
            },
            sdp
        )
    }

    private open class SimpleSdpObserver : SdpObserver {
        override fun onCreateSuccess(sdp: SessionDescription?) = Unit
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(error: String?) = Unit
        override fun onSetFailure(error: String?) = Unit
    }

    companion object {
        private const val STATS_TAG = "WebRtcStats"
        private val factoryInitialized = AtomicBoolean(false)

        fun ensureFactoryInitialized(context: Context) {
            if (factoryInitialized.compareAndSet(false, true)) {
                PeerConnectionFactory.initialize(
                    PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                        .setEnableInternalTracer(false)
                        .createInitializationOptions()
                )
            }
        }
    }
}
