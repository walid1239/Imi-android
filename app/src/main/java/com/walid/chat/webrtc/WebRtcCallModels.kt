package com.walid.chat.webrtc

import android.content.Context
import org.webrtc.EglBase
import org.webrtc.VideoTrack

enum class CallKind(val wireValue: String) {
    AUDIO("audio"),
    VIDEO("video");

    companion object {
        fun fromWire(value: String?): CallKind =
            if (value == "video") VIDEO else AUDIO
    }
}

enum class CallSignalingState(val wireValue: String) {
    RINGING("ringing"),
    CONNECTING("connecting"),
    CONNECTED("connected"),
    ENDED("ended"),
    DECLINED("declined"),
    MISSED("missed"),
    FAILED("failed");

    val isTerminal: Boolean
        get() = this == ENDED || this == DECLINED || this == MISSED || this == FAILED

    companion object {
        fun fromWire(value: String?): CallSignalingState = when (value?.trim()?.lowercase()) {
            "ringing" -> RINGING
            "connecting", "accepted" -> CONNECTING
            "connected" -> CONNECTED
            "declined", "rejected" -> DECLINED
            "missed" -> MISSED
            "failed" -> FAILED
            "ended" -> ENDED
            else -> ENDED
        }
    }
}

enum class CallPhase {
    IDLE,
    CREATING,
    RINGING_OUTGOING,
    RINGING_INCOMING,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    ENDED,
    ERROR;

    val isActiveSession: Boolean
        get() = this != IDLE

    val isOngoingCall: Boolean
        get() = this == CREATING ||
            this == RINGING_OUTGOING ||
            this == RINGING_INCOMING ||
            this == CONNECTING ||
            this == CONNECTED ||
            this == RECONNECTING
}

data class IceServerConfig(
    val urls: List<String>,
    val username: String? = null,
    val credential: String? = null
)

data class IceFetchResult(
    val iceServers: List<IceServerConfig>,
    val turnAvailable: Boolean,
    val warningMessage: String? = null
)

data class SdpPayload(
    val type: String,
    val sdp: String,
    val from: String = "",
    val revision: Int = 0
)

data class CallSessionDocument(
    val callId: String,
    val callerUid: String,
    val calleeUid: String,
    val type: CallKind,
    val state: CallSignalingState,
    val offer: SdpPayload? = null,
    val answer: SdpPayload? = null,
    val createdAtMillis: Long = 0L,
    val conversationId: String = ""
)

data class IceCandidatePayload(
    val from: String = "",
    val candidate: String,
    val sdpMid: String,
    val sdpMLineIndex: Int,
    val revision: Int = 0
)

internal fun isCurrentIceCandidateRevision(candidateRevision: Int, activeRevision: Int): Boolean =
    candidateRevision > 0 && candidateRevision == activeRevision

data class ConnectionMetrics(
    val rttMs: Long? = null,
    val localCandidateType: String? = null,
    val remoteCandidateType: String? = null,
    val isUsingRelay: Boolean = false
) {
    val selectedCandidateLabel: String?
        get() = localCandidateType ?: remoteCandidateType
}

data class CallUiState(
    val callId: String? = null,
    val conversationId: String? = null,
    val peerUid: String = "",
    val peerName: String = "",
    val kind: CallKind = CallKind.AUDIO,
    val isOutgoing: Boolean = true,
    val phase: CallPhase = CallPhase.IDLE,
    val isMicMuted: Boolean = false,
    val isCameraEnabled: Boolean = true,
    val isSpeakerOn: Boolean = false,
    val isMinimized: Boolean = false,
    val isControlsVisible: Boolean = true,
    val isUsingRelay: Boolean = false,
    val selectedCandidateType: String? = null,
    val turnConfigured: Boolean = false,
    val rttMs: Long? = null,
    val durationSeconds: Long = 0L,
    val warningMessage: String? = null,
    val errorMessage: String? = null,
    val localVideoTrack: VideoTrack? = null,
    val remoteVideoTrack: VideoTrack? = null,
    val eglContext: EglBase.Context? = null
)

/**
 * Security & contract validators for Spark-free WebRTC signaling payloads.
 */
object WebRtcSecurityValidator {
    const val MAX_SDP_LENGTH = 200_000
    const val MAX_CANDIDATE_LENGTH = 4_096
    const val MAX_SDP_MID_LENGTH = 256
    const val MAX_SDP_MLINE_INDEX = 65_535

    private val allowedIceUrlRegex = Regex(
        pattern = "^(?:stuns?|turns?):[a-zA-Z0-9.\\-\\[\\]:]+(?::\\d+)?(?:\\?transport=(?:udp|tcp))?$",
        option = RegexOption.IGNORE_CASE
    )

    val DEFAULT_PUBLIC_STUN = listOf(
        IceServerConfig(
            urls = listOf(
                "stun:stun.l.google.com:19302",
                "stun:stun1.l.google.com:19302"
            )
        )
    )

    fun isValidSdp(sdp: String?): Boolean =
        !sdp.isNullOrBlank() && sdp.length <= MAX_SDP_LENGTH

    fun isValidIceCandidate(
        candidate: String?,
        sdpMid: String?,
        sdpMLineIndex: Int
    ): Boolean {
        if (candidate.isNullOrBlank() || candidate.length > MAX_CANDIDATE_LENGTH) return false
        if (sdpMid != null && sdpMid.length > MAX_SDP_MID_LENGTH) return false
        return sdpMLineIndex in 0..MAX_SDP_MLINE_INDEX
    }

    fun isAllowedIceUrl(url: String?): Boolean {
        val trimmed = url?.trim().orEmpty()
        return trimmed.isNotEmpty() && allowedIceUrlRegex.matches(trimmed)
    }

    fun parseIceServersPayload(raw: Any?): List<IceServerConfig> {
        val rawList = raw as? List<*> ?: return emptyList()
        return rawList.mapNotNull { entry ->
            val map = entry as? Map<*, *> ?: return@mapNotNull null
            val urlsRaw = map["urls"]
            val urls = when (urlsRaw) {
                is String -> listOf(urlsRaw)
                is List<*> -> urlsRaw.filterIsInstance<String>()
                else -> emptyList()
            }.map { it.trim() }.filter { isAllowedIceUrl(it) }
            if (urls.isEmpty()) return@mapNotNull null
            val username = (map["username"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
            val credential = (map["credential"] as? String)?.takeIf { it.isNotEmpty() }
            IceServerConfig(
                urls = urls,
                username = username,
                credential = credential
            )
        }
    }
}

object CallDisclosurePreferences {
    private const val PREFS_NAME = "imi_call_disclosure_prefs"
    private const val KEY_ACK_PREFIX = "first_call_notice_ack_"

    fun hasAcknowledgedFirstCallNotice(context: Context, uid: String): Boolean {
        if (uid.isBlank()) return false
        return context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean("$KEY_ACK_PREFIX$uid", false)
    }

    fun markFirstCallNoticeAcknowledged(context: Context, uid: String) {
        if (uid.isBlank()) return
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean("$KEY_ACK_PREFIX$uid", true)
            .apply()
    }
}
