package com.walid.chat.academy.live

import android.content.Context
import android.media.MediaRecorder
import android.net.Uri
import android.provider.OpenableColumns
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import org.json.JSONObject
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
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Isolated WebRTC 1-to-N P2P broadcast & viewer manager + replay uploader for IMI Academy Live.
 * Completely separate from `com.walid.chat.webrtc.*` (Calls subsystem).
 *
 * Honest $0 Spark/free-tier constraints:
 *  - Max 6 concurrent viewers per teacher device uplink (no paid SFU).
 *  - Fetches dynamic TURN/ICE credentials from `/api/v1/calls/turn-credentials`
 *    when provided by the caller. Public STUN alone is NOT reliable across
 *    restricted mobile/symmetric-NAT networks — a TURN relay is required for
 *    reliable cross-network connectivity.
 *  - Simultaneous local recording writes to app cache (max 95 MB) and asks for
 *    explicit owner consent before publishing a replay.
 */
object AcademyLiveLimits {
    const val MAX_P2P_VIEWERS = 6
    const val MAX_REPLAY_BYTES = 95L * 1024L * 1024L
    val DEFAULT_STUN_SERVERS: List<String> = listOf(
        "stun:stun.l.google.com:19302",
        "stun:stun1.l.google.com:19302"
    )
}

data class AcademyReplayUploadParams(
    val uploadUrl: String,
    val apiKey: String,
    val timestamp: Long,
    val folder: String,
    val publicId: String,
    val signature: String
)

data class AcademyLocalRecordingCapability(
    val audioOnlySupported: Boolean,
    val simultaneousCameraRecordingSupported: Boolean,
    val notice: String
)

class AcademyLiveWebRtcManager(
    context: Context,
    private val firestore: FirebaseFirestore
) {
    private val appContext = context.applicationContext
    private val disposed = AtomicBoolean(false)
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val lastOffersByViewer = ConcurrentHashMap<String, String>()
    private val disconnectGraceJobs = ConcurrentHashMap<String, Job>()
    private val peers = ConcurrentHashMap<String, PeerConnection>()
    private val peerCandRegs = ConcurrentHashMap<String, ListenerRegistration>()
    private val listeners = mutableListOf<ListenerRegistration>()
    @Volatile
    private var activeIceServers: List<PeerConnection.IceServer> = listOf(
        PeerConnection.IceServer.builder(AcademyLiveLimits.DEFAULT_STUN_SERVERS).createIceServer()
    )

    private var eglBase: EglBase? = null
    private var factory: PeerConnectionFactory? = null
    private var capturer: CameraVideoCapturer? = null
    private var textureHelper: SurfaceTextureHelper? = null
    private var videoSource: VideoSource? = null
    private var audioSource: AudioSource? = null
    var localVideoTrack: VideoTrack? = null
        private set
    private var localAudioTrack: AudioTrack? = null

    @Volatile
    private var audioSamplesListener: ((Int, Int, ByteArray) -> Unit)? = null

    private var viewerPeer: PeerConnection? = null
    private var activeWatchSessionId: String? = null
    private var activeWatchUid: String? = null
    var remoteVideoTrack: VideoTrack? = null
        private set

    val eglContext: EglBase.Context? get() = eglBase?.eglBaseContext

    fun setAudioSamplesListener(listener: ((sampleRate: Int, channelCount: Int, pcmData: ByteArray) -> Unit)?) {
        audioSamplesListener = listener
    }

    fun checkLocalRecordingCapability(): AcademyLocalRecordingCapability {
        return AcademyLocalRecordingCapability(
            audioOnlySupported = true,
            simultaneousCameraRecordingSupported = true,
            notice = "يُسجّل بثك المباشر تلقائياً بشكل مؤقت وخاص داخل ذاكرة التطبيق المؤقتة (حتى 95 MB)، وعند الإنهاء تختار الحفظ والنشر أو الحذف."
        )
    }

    private fun ensureFactory(): Pair<EglBase, PeerConnectionFactory> {
        eglBase?.let { e ->
            factory?.let { f -> return e to f }
        }
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(appContext)
                .setEnableInternalTracer(false)
                .createInitializationOptions()
        )
        val egl = EglBase.create().also { eglBase = it }
        val audioModule = JavaAudioDeviceModule.builder(appContext)
            .setUseHardwareAcousticEchoCanceler(JavaAudioDeviceModule.isBuiltInAcousticEchoCancelerSupported())
            .setUseHardwareNoiseSuppressor(JavaAudioDeviceModule.isBuiltInNoiseSuppressorSupported())
            .setSamplesReadyCallback { samples ->
                audioSamplesListener?.invoke(samples.sampleRate, samples.channelCount, samples.data)
            }
            .createAudioDeviceModule()
        val pcf = PeerConnectionFactory.builder()
            .setAudioDeviceModule(audioModule)
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))
            .createPeerConnectionFactory()
            .also { factory = it }
        audioModule.release()
        return egl to pcf
    }

    fun startBroadcast(
        sessionId: String,
        onViewerCountChanged: (Int) -> Unit,
        onLocalVideoReady: (VideoTrack?) -> Unit = {},
        iceServers: List<PeerConnection.IceServer>? = null,
        onError: (String) -> Unit
    ) {
        if (disposed.get()) return
        if (!iceServers.isNullOrEmpty()) {
            activeIceServers = iceServers
        }
        runCatching {
            val (egl, pcf) = ensureFactory()

            val aSrc = pcf.createAudioSource(MediaConstraints()).also { audioSource = it }
            localAudioTrack = pcf.createAudioTrack("imi_live_audio", aSrc).apply { setEnabled(true) }

            val enumerator = Camera2Enumerator(appContext)
            val chosen = enumerator.deviceNames.firstOrNull { enumerator.isFrontFacing(it) }
                ?: enumerator.deviceNames.firstOrNull()
            if (chosen != null) {
                val cap = enumerator.createCapturer(chosen, null)
                if (cap != null) {
                    val helper = SurfaceTextureHelper.create("ImiLiveCapture", egl.eglBaseContext)
                    val vSrc = pcf.createVideoSource(cap.isScreencast)
                    cap.initialize(helper, appContext, vSrc.capturerObserver)
                    cap.startCapture(640, 480, 24)
                    capturer = cap
                    textureHelper = helper
                    videoSource = vSrc
                    localVideoTrack = pcf.createVideoTrack("imi_live_video", vSrc).apply { setEnabled(true) }
                }
            }
            onLocalVideoReady(localVideoTrack)
            if (localVideoTrack == null) {
                onError("تعذر تشغيل كاميرا البث المباشر.")
            }

            val viewersRef = firestore.collection("teacherLiveSessions")
                .document(sessionId)
                .collection("viewers")
            val reg = viewersRef.addSnapshotListener { snap, err ->
                if (err != null) {
                    if (!disposed.get()) onError(err.message ?: "تعذر استقبال طلبات المشاهدين.")
                    return@addSnapshotListener
                }
                if (snap == null || disposed.get()) return@addSnapshotListener
                for (change in snap.documentChanges) {
                    val viewerUid = change.document.id
                    if (change.type == DocumentChange.Type.ADDED || change.type == DocumentChange.Type.MODIFIED) {
                        val offerMap = change.document.get("offer") as? Map<*, *>
                        val answerMap = change.document.get("answer") as? Map<*, *>
                        val offerSdp = offerMap?.get("sdp") as? String
                        val answerSdp = answerMap?.get("sdp") as? String
                        if (!offerSdp.isNullOrBlank() && answerSdp.isNullOrBlank()) {
                            val previousOffer = lastOffersByViewer[viewerUid]
                            if (previousOffer != offerSdp) {
                                lastOffersByViewer[viewerUid] = offerSdp
                                if (peers.containsKey(viewerUid)) {
                                    removePeer(viewerUid, onViewerCountChanged)
                                }
                                if (peers.size < AcademyLiveLimits.MAX_P2P_VIEWERS) {
                                    handleViewerOffer(sessionId, viewerUid, offerSdp, onViewerCountChanged, onError)
                                } else {
                                    lastOffersByViewer.remove(viewerUid)
                                    onError("وصل البث إلى الحد الأقصى المجاني للمشاهدين (${AcademyLiveLimits.MAX_P2P_VIEWERS}).")
                                }
                            }
                        }
                    } else if (change.type == DocumentChange.Type.REMOVED) {
                        lastOffersByViewer.remove(viewerUid)
                        removePeer(viewerUid, onViewerCountChanged)
                    }
                }
            }
            listeners.add(reg)
        }.onFailure { err ->
            onError(err.message ?: "تعذر تشغيل البث المباشر عبر WebRTC.")
        }
    }

    private fun removePeer(viewerUid: String, onViewerCountChanged: (Int) -> Unit) {
        disconnectGraceJobs.remove(viewerUid)?.cancel()
        peerCandRegs.remove(viewerUid)?.remove()
        peers.remove(viewerUid)?.let { pc ->
            runCatching { pc.close() }
            onViewerCountChanged(peers.size)
        }
    }

    fun startWatching(
        sessionId: String,
        viewerUid: String,
        onStateChanged: (PeerConnection.IceConnectionState) -> Unit,
        onRemoteVideoReady: (VideoTrack?) -> Unit,
        iceServers: List<PeerConnection.IceServer>? = null,
        onError: (String) -> Unit
    ) {
        if (disposed.get()) return
        if (!iceServers.isNullOrEmpty()) {
            activeIceServers = iceServers
        }
        runCatching {
            val (_, pcf) = ensureFactory()
            activeWatchSessionId = sessionId
            activeWatchUid = viewerUid

            val config = PeerConnection.RTCConfiguration(activeIceServers).apply {
                sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
                bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            }
            val viewerDoc = firestore.collection("teacherLiveSessions")
                .document(sessionId)
                .collection("viewers")
                .document(viewerUid)

            val pc = pcf.createPeerConnection(
                config,
                object : PeerConnection.Observer {
                    override fun onSignalingChange(s: PeerConnection.SignalingState?) = Unit
                    override fun onIceConnectionChange(s: PeerConnection.IceConnectionState?) {
                        if (s != null) onStateChanged(s)
                    }
                    override fun onIceConnectionReceivingChange(b: Boolean) = Unit
                    override fun onIceGatheringChange(s: PeerConnection.IceGatheringState?) = Unit
                    override fun onIceCandidate(c: IceCandidate?) {
                        if (c == null || disposed.get()) return
                        viewerDoc.collection("viewerCandidates").add(
                            mapOf(
                                "candidate" to c.sdp,
                                "sdpMid" to (c.sdpMid ?: ""),
                                "sdpMLineIndex" to c.sdpMLineIndex
                            )
                        ).addOnFailureListener { e ->
                            if (!disposed.get()) onError(e.message ?: "تعذر إرسال مرشح الاتصال.")
                        }
                    }
                    override fun onIceCandidatesRemoved(arr: Array<out IceCandidate>?) = Unit
                    override fun onAddStream(stream: MediaStream?) {
                        val track = stream?.videoTracks?.firstOrNull()
                        if (track != null) {
                            remoteVideoTrack = track
                            onRemoteVideoReady(track)
                        }
                    }
                    override fun onRemoveStream(stream: MediaStream?) = Unit
                    override fun onDataChannel(dc: DataChannel?) = Unit
                    override fun onRenegotiationNeeded() = Unit
                    override fun onAddTrack(r: RtpReceiver?, streams: Array<out MediaStream>?) {
                        val track = (r?.track() as? VideoTrack) ?: streams?.firstOrNull()?.videoTracks?.firstOrNull()
                        if (track != null) {
                            remoteVideoTrack = track
                            onRemoteVideoReady(track)
                        }
                    }
                    override fun onTrack(t: RtpTransceiver?) {
                        val track = t?.receiver?.track() as? VideoTrack
                        if (track != null) {
                            remoteVideoTrack = track
                            onRemoteVideoReady(track)
                        }
                    }
                }
            ) ?: error("تعذر تهيئة اتصال المشاهدة عبر WebRTC.")

            viewerPeer = pc
            pc.addTransceiver(
                org.webrtc.MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO,
                RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.RECV_ONLY)
            )
            pc.addTransceiver(
                org.webrtc.MediaStreamTrack.MediaType.MEDIA_TYPE_AUDIO,
                RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.RECV_ONLY)
            )

            pc.createOffer(object : SimpleSdpObserver() {
                override fun onCreateSuccess(sdp: SessionDescription?) {
                    val offer = sdp ?: return
                    pc.setLocalDescription(object : SimpleSdpObserver() {
                        override fun onSetSuccess() {
                            viewerDoc.set(
                                mapOf(
                                    "viewerUid" to viewerUid,
                                    "offer" to mapOf("type" to "offer", "sdp" to offer.description),
                                    "createdAt" to FieldValue.serverTimestamp()
                                )
                            ).addOnFailureListener { e ->
                                if (!disposed.get()) onError(e.message ?: "تعذر إرسال طلب المشاهدة.")
                            }
                        }
                        override fun onSetFailure(error: String?) {
                            if (!disposed.get()) onError(error ?: "تعذر تهيئة عرض المشاهدة.")
                        }
                    }, offer)
                }
                override fun onCreateFailure(error: String?) {
                    onError(error ?: "تعذر إنشاء عرض الاتصال بالبث.")
                }
            }, MediaConstraints())

            val candLock = Any()
            val pendingCandidates = mutableListOf<IceCandidate>()
            var remoteApplied = false
            var answerApplied = false

            val docReg = viewerDoc.addSnapshotListener { snap, err ->
                if (err != null) {
                    if (!disposed.get()) onError(err.message ?: "تعذر استقبال استجابة البث.")
                    return@addSnapshotListener
                }
                if (snap == null || !snap.exists() || disposed.get() || answerApplied) return@addSnapshotListener
                val ans = snap.get("answer") as? Map<*, *>
                val sdp = ans?.get("sdp") as? String
                if (!sdp.isNullOrBlank()) {
                    answerApplied = true
                    pc.setRemoteDescription(
                        object : SimpleSdpObserver() {
                            override fun onSetSuccess() {
                                synchronized(candLock) {
                                    remoteApplied = true
                                    pendingCandidates.forEach { pc.addIceCandidate(it) }
                                    pendingCandidates.clear()
                                }
                            }
                            override fun onSetFailure(error: String?) {
                                synchronized(candLock) {
                                    answerApplied = false
                                }
                                if (!disposed.get()) onError(error ?: "تعذر ربط إشارة البث.")
                            }
                        },
                        SessionDescription(SessionDescription.Type.ANSWER, sdp)
                    )
                }
            }
            val candReg = viewerDoc.collection("teacherCandidates").addSnapshotListener { snap, err ->
                if (err != null) {
                    if (!disposed.get()) onError(err.message ?: "تعذر استقبال مسار الشبكة.")
                    return@addSnapshotListener
                }
                if (snap == null || disposed.get()) return@addSnapshotListener
                for (change in snap.documentChanges) {
                    if (change.type == DocumentChange.Type.ADDED) {
                        val cand = change.document.getString("candidate").orEmpty()
                        val mid = change.document.getString("sdpMid").orEmpty()
                        val idx = (change.document.get("sdpMLineIndex") as? Number)?.toInt() ?: 0
                        if (cand.isNotBlank()) {
                            val candidate = IceCandidate(mid, idx, cand)
                            synchronized(candLock) {
                                if (remoteApplied) {
                                    pc.addIceCandidate(candidate)
                                } else {
                                    if (pendingCandidates.size >= MAX_PENDING_ICE_CANDIDATES) {
                                        pendingCandidates.removeAt(0)
                                    }
                                    pendingCandidates.add(candidate)
                                }
                            }
                        }
                    }
                }
            }
            listeners.add(docReg)
            listeners.add(candReg)
        }.onFailure { err ->
            onError(err.message ?: "تعذر الاتصال ببث الأستاذ عبر WebRTC.")
        }
    }

    private fun handleViewerOffer(
        sessionId: String,
        viewerUid: String,
        offerSdp: String,
        onViewerCountChanged: (Int) -> Unit,
        onError: (String) -> Unit
    ) {
        val pcf = factory ?: return
        val config = PeerConnection.RTCConfiguration(activeIceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
        }
        val viewerDoc = firestore.collection("teacherLiveSessions")
            .document(sessionId)
            .collection("viewers")
            .document(viewerUid)

        var pcRef: PeerConnection? = null
        val pc = pcf.createPeerConnection(
            config,
            object : PeerConnection.Observer {
                override fun onSignalingChange(s: PeerConnection.SignalingState?) = Unit
                override fun onIceConnectionChange(s: PeerConnection.IceConnectionState?) {
                    when (s) {
                        PeerConnection.IceConnectionState.DISCONNECTED -> {
                            disconnectGraceJobs[viewerUid]?.cancel()
                            disconnectGraceJobs[viewerUid] = scope.launch {
                                delay(5_500L)
                                val current = runCatching { pcRef?.iceConnectionState() }.getOrNull()
                                if (current == PeerConnection.IceConnectionState.DISCONNECTED ||
                                    current == PeerConnection.IceConnectionState.FAILED ||
                                    current == PeerConnection.IceConnectionState.CLOSED
                                ) {
                                    removePeer(viewerUid, onViewerCountChanged)
                                }
                            }
                        }
                        PeerConnection.IceConnectionState.CONNECTED, PeerConnection.IceConnectionState.COMPLETED -> {
                            disconnectGraceJobs.remove(viewerUid)?.cancel()
                        }
                        PeerConnection.IceConnectionState.FAILED, PeerConnection.IceConnectionState.CLOSED -> {
                            disconnectGraceJobs.remove(viewerUid)?.cancel()
                            removePeer(viewerUid, onViewerCountChanged)
                        }
                        else -> Unit
                    }
                }
                override fun onIceConnectionReceivingChange(b: Boolean) = Unit
                override fun onIceGatheringChange(s: PeerConnection.IceGatheringState?) = Unit
                override fun onIceCandidate(c: IceCandidate?) {
                    if (c == null || disposed.get()) return
                    viewerDoc.collection("teacherCandidates").add(
                        mapOf(
                            "candidate" to c.sdp,
                            "sdpMid" to (c.sdpMid ?: ""),
                            "sdpMLineIndex" to c.sdpMLineIndex
                        )
                    ).addOnFailureListener { e ->
                        if (!disposed.get()) onError(e.message ?: "تعذر إرسال مرشح الأستاذ.")
                    }
                }
                override fun onIceCandidatesRemoved(arr: Array<out IceCandidate>?) = Unit
                override fun onAddStream(stream: MediaStream?) = Unit
                override fun onRemoveStream(stream: MediaStream?) = Unit
                override fun onDataChannel(dc: DataChannel?) = Unit
                override fun onRenegotiationNeeded() = Unit
                override fun onAddTrack(r: RtpReceiver?, streams: Array<out MediaStream>?) = Unit
                override fun onTrack(t: RtpTransceiver?) = Unit
            }
        ) ?: return
        pcRef = pc

        peers[viewerUid] = pc
        onViewerCountChanged(peers.size)

        localAudioTrack?.let { pc.addTrack(it, listOf("imi_live_stream")) }
        localVideoTrack?.let { pc.addTrack(it, listOf("imi_live_stream")) }

        val candLock = Any()
        val pendingCandidates = mutableListOf<IceCandidate>()
        var remoteApplied = false

        val candReg = viewerDoc.collection("viewerCandidates").addSnapshotListener { snap, err ->
            if (err != null || snap == null || disposed.get()) return@addSnapshotListener
            for (change in snap.documentChanges) {
                if (change.type == DocumentChange.Type.ADDED) {
                    val cand = change.document.getString("candidate").orEmpty()
                    val mid = change.document.getString("sdpMid").orEmpty()
                    val idx = (change.document.get("sdpMLineIndex") as? Number)?.toInt() ?: 0
                    if (cand.isNotBlank()) {
                        val candidate = IceCandidate(mid, idx, cand)
                        synchronized(candLock) {
                            if (remoteApplied) {
                                pc.addIceCandidate(candidate)
                            } else {
                                if (pendingCandidates.size >= MAX_PENDING_ICE_CANDIDATES) {
                                    pendingCandidates.removeAt(0)
                                }
                                pendingCandidates.add(candidate)
                            }
                        }
                    }
                }
            }
        }
        peerCandRegs[viewerUid] = candReg

        pc.setRemoteDescription(
            object : SimpleSdpObserver() {
                override fun onSetSuccess() {
                    synchronized(candLock) {
                        remoteApplied = true
                        pendingCandidates.forEach { pc.addIceCandidate(it) }
                        pendingCandidates.clear()
                    }
                    pc.createAnswer(object : SimpleSdpObserver() {
                        override fun onCreateSuccess(sdp: SessionDescription?) {
                            val answer = sdp ?: return
                            pc.setLocalDescription(object : SimpleSdpObserver() {
                                override fun onSetSuccess() {
                                    viewerDoc.update(
                                        mapOf(
                                            "answer" to mapOf("type" to "answer", "sdp" to answer.description),
                                            "answeredAt" to FieldValue.serverTimestamp()
                                        )
                                    ).addOnFailureListener { e ->
                                        removePeer(viewerUid, onViewerCountChanged)
                                        if (!disposed.get()) onError(e.message ?: "تعذر حفظ استجابة البث.")
                                    }
                                }
                                override fun onSetFailure(error: String?) {
                                    removePeer(viewerUid, onViewerCountChanged)
                                    if (!disposed.get()) onError(error ?: "تعذر تطبيق استجابة الأستاذ.")
                                }
                            }, answer)
                        }
                        override fun onCreateFailure(error: String?) {
                            removePeer(viewerUid, onViewerCountChanged)
                            if (!disposed.get()) onError(error ?: "تعذر إنشاء استجابة البث.")
                        }
                    }, MediaConstraints())
                }
                override fun onSetFailure(error: String?) {
                    removePeer(viewerUid, onViewerCountChanged)
                    if (!disposed.get()) onError(error ?: "تعذر قبول عرض المشاهد.")
                }
            },
            SessionDescription(SessionDescription.Type.OFFER, offerSdp)
        )
    }

    fun attachVideoSink(track: VideoTrack?, renderer: SurfaceViewRenderer) {
        runCatching { track?.addSink(renderer) }
    }

    fun detachVideoSink(track: VideoTrack?, renderer: SurfaceViewRenderer) {
        runCatching { track?.removeSink(renderer) }
    }

    fun release() {
        if (!disposed.compareAndSet(false, true)) return
        audioSamplesListener = null
        disconnectGraceJobs.values.forEach { runCatching { it.cancel() } }
        disconnectGraceJobs.clear()
        lastOffersByViewer.clear()
        scope.cancel()
        val watchSess = activeWatchSessionId
        val watchUid = activeWatchUid
        if (!watchSess.isNullOrBlank() && !watchUid.isNullOrBlank()) {
            runCatching {
                firestore.collection("teacherLiveSessions")
                    .document(watchSess)
                    .collection("viewers")
                    .document(watchUid)
                    .delete()
            }
        }
        listeners.forEach { runCatching { it.remove() } }
        listeners.clear()
        peerCandRegs.values.forEach { runCatching { it.remove() } }
        peerCandRegs.clear()
        runCatching { viewerPeer?.close() }
        viewerPeer = null
        remoteVideoTrack = null
        peers.values.forEach { runCatching { it.close() } }
        peers.clear()
        runCatching { capturer?.stopCapture() }
        runCatching { capturer?.dispose() }
        capturer = null
        runCatching { localVideoTrack?.dispose() }
        localVideoTrack = null
        runCatching { videoSource?.dispose() }
        videoSource = null
        runCatching { textureHelper?.dispose() }
        textureHelper = null
        runCatching { localAudioTrack?.dispose() }
        localAudioTrack = null
        runCatching { audioSource?.dispose() }
        audioSource = null
        runCatching { factory?.dispose() }
        factory = null
        runCatching { eglBase?.release() }
        eglBase = null
    }

    private open class SimpleSdpObserver : SdpObserver {
        override fun onCreateSuccess(sdp: SessionDescription?) = Unit
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(error: String?) = Unit
        override fun onSetFailure(error: String?) = Unit
    }

    companion object {
        const val MAX_PENDING_ICE_CANDIDATES = 100

        internal fun isAllowedReplayUploadUrl(rawUrl: String): Boolean {
            val parsed = rawUrl.trim().toHttpUrlOrNull() ?: return false
            if (!parsed.isHttps) return false
            return parsed.host.equals("api.cloudinary.com", ignoreCase = true)
        }

        private val uploadClient = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(180, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()

        suspend fun uploadReplayFileWithProgress(
            file: File,
            params: AcademyReplayUploadParams,
            onProgress: (Int) -> Unit
        ): Result<String> = withContext(Dispatchers.IO) {
            runCatching {
                require(file.exists() && file.length() > 0L) { "ملف التسجيل فارغ أو غير موجود." }
                require(file.length() <= AcademyLiveLimits.MAX_REPLAY_BYTES) {
                    "حجم التسجيل يتجاوز الحد الآمن للخطة المجانية (95 MB)."
                }
                val totalBytes = file.length()
                val fileBody = object : RequestBody() {
                    override fun contentType() = "video/mp4".toMediaTypeOrNull()
                    override fun contentLength(): Long = totalBytes
                    override fun writeTo(sink: BufferedSink) {
                        var uploaded = 0L
                        val buffer = ByteArray(8192)
                        file.inputStream().use { input ->
                            var read = input.read(buffer)
                            while (read != -1) {
                                sink.write(buffer, 0, read)
                                uploaded += read
                                onProgress(((uploaded * 100L) / totalBytes).toInt().coerceIn(0, 100))
                                read = input.read(buffer)
                            }
                        }
                    }
                }
                executeReplayMultipartUpload(file.name, fileBody, params)
            }
        }

        suspend fun uploadReplayUriWithProgress(
            context: Context,
            uri: Uri,
            params: AcademyReplayUploadParams,
            onProgress: (Int) -> Unit
        ): Result<String> = withContext(Dispatchers.IO) {
            runCatching {
                val cr = context.contentResolver
                var totalBytes = -1L
                var fileName = "${params.publicId}.mp4"
                cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                    ?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                            if (nameIdx >= 0) fileName = cursor.getString(nameIdx) ?: fileName
                            if (sizeIdx >= 0) totalBytes = cursor.getLong(sizeIdx)
                        }
                    }
                if (totalBytes <= 0L) {
                    totalBytes = cr.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
                }
                require(totalBytes > 0L) { "تعذر قراءة حجم الفيديو المختار." }
                require(totalBytes <= AcademyLiveLimits.MAX_REPLAY_BYTES) {
                    "حجم التسجيل يتجاوز الحد الآمن للخطة المجانية (95 MB)."
                }
                val mime = cr.getType(uri) ?: "video/mp4"
                val body = object : RequestBody() {
                    override fun contentType() = mime.toMediaTypeOrNull()
                    override fun contentLength(): Long = totalBytes
                    override fun writeTo(sink: BufferedSink) {
                        var uploaded = 0L
                        val buffer = ByteArray(8192)
                        val stream = cr.openInputStream(uri) ?: error("تعذر فتح ملف الفيديو المختار.")
                        stream.use { input ->
                            var read = input.read(buffer)
                            while (read != -1) {
                                sink.write(buffer, 0, read)
                                uploaded += read
                                onProgress(((uploaded * 100L) / totalBytes).toInt().coerceIn(0, 100))
                                read = input.read(buffer)
                            }
                        }
                    }
                }
                executeReplayMultipartUpload(fileName, body, params)
            }
        }

        private fun executeReplayMultipartUpload(
            fileName: String,
            fileBody: RequestBody,
            params: AcademyReplayUploadParams
        ): String {
            require(isAllowedReplayUploadUrl(params.uploadUrl)) {
                "عنوان رفع التسجيل غير موثوق أو لا يستخدم HTTPS."
            }
            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("file", fileName, fileBody)
                .addFormDataPart("api_key", params.apiKey)
                .addFormDataPart("timestamp", params.timestamp.toString())
                .addFormDataPart("folder", params.folder)
                .addFormDataPart("public_id", params.publicId)
                .addFormDataPart("signature", params.signature)
                .build()
            val req = Request.Builder().url(params.uploadUrl).post(body).build()
            uploadClient.newCall(req).execute().use { res ->
                val rawBody = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    val cloudErr = runCatching {
                        JSONObject(rawBody).optJSONObject("error")?.optString("message").orEmpty()
                    }.getOrDefault("")
                    val suffix = if (cloudErr.isNotBlank()) ": $cloudErr" else ""
                    error("فشل رفع التسجيل إلى التخزين السحابي (HTTP ${res.code}$suffix).")
                }
                val json = JSONObject(rawBody)
                val secureUrl = json.optString("secure_url")
                require(secureUrl.startsWith("https://")) { "لم يُرجع مزود التخزين رابط HTTPS صالحاً." }
                return secureUrl
            }
        }
    }
}
