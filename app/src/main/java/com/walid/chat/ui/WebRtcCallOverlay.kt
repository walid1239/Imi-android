package com.walid.chat.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.LayoutInflater
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.walid.chat.BuildConfig
import com.walid.chat.R
import com.walid.chat.core.ImiStrings
import com.walid.chat.core.LocalAppStrings
import com.walid.chat.ui.theme.Blue
import com.walid.chat.ui.theme.ErrorColor
import com.walid.chat.ui.theme.Purple
import com.walid.chat.ui.theme.Teal
import com.walid.chat.webrtc.AudioRoute
import com.walid.chat.webrtc.CallKind
import com.walid.chat.webrtc.CallPhase
import com.walid.chat.webrtc.CallUiState
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

private val ImiCallDark = Color(0xFF07090F)
private val ImiCallMid = Color(0xFF0E1529)
private val ImiCallIndigo = Color(0xFF14112E)
private val ImiCallPrimary = Blue
private val ImiCallAccent = Teal
private val ImiCallDock = Color(0xD9111626)

@Composable
internal fun MinimizedCallBanner(
    state: CallUiState,
    onExpand: () -> Unit,
    onToggleMic: () -> Unit,
    onEndCall: () -> Unit
) {
    val strings = LocalAppStrings.current
    Surface(
        color = ImiCallPrimary,
        shadowElevation = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onExpand)
            .testTag("webrtc_minimized_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (state.kind == CallKind.VIDEO) Icons.Filled.Videocam else Icons.Filled.Call,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${strings.webrtcReturnToCallPrefix} • ${state.peerName.ifBlank { strings.notifDefaultSenderName }}",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = formatCallPhaseLabel(state, strings),
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 11.sp
                )
            }
            IconButton(
                onClick = onToggleMic,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = if (state.isMicMuted) Icons.Filled.MicOff else Icons.Filled.Mic,
                    contentDescription = strings.webrtcMuteMic,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
            Surface(
                color = ErrorColor,
                shape = CircleShape,
                modifier = Modifier.size(48.dp)
            ) {
                IconButton(onClick = onEndCall, modifier = Modifier.fillMaxSize()) {
                    Icon(
                        imageVector = Icons.Filled.CallEnd,
                        contentDescription = strings.webrtcEndCallBtn,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun WebRtcCallOverlay(
    state: CallUiState,
    onAcceptIncoming: () -> Unit,
    onRejectIncoming: () -> Unit,
    onToggleMic: () -> Unit,
    onToggleCamera: () -> Unit,
    onSwitchCamera: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onCycleAudioRoute: () -> Unit = onToggleSpeaker,
    onMinimize: () -> Unit = {},
    onToggleControls: () -> Unit = {},
    onCallAgain: () -> Unit = {},
    onEndCall: () -> Unit,
    onDismissEnded: () -> Unit
) {
    if (state.phase == CallPhase.IDLE || state.isMinimized) return
    val strings = LocalAppStrings.current

    BackHandler(enabled = true) {
        when (state.phase) {
            CallPhase.ENDED, CallPhase.ERROR -> onDismissEnded()
            CallPhase.RINGING_INCOMING -> onRejectIncoming()
            else -> onMinimize()
        }
    }

    val context = LocalContext.current
    var permissionError by remember(state.callId) { mutableStateOf<String?>(null) }

    val acceptPermissionsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val micGranted = grants[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val camGranted = state.kind != CallKind.VIDEO ||
            grants[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

        if (micGranted && camGranted) {
            permissionError = null
            onAcceptIncoming()
        } else {
            permissionError = strings.webrtcPermissionNeeded
        }
    }

    val bluetoothPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            permissionError = null
        } else {
            permissionError = strings.callsBluetoothPermissionNeeded
        }
        onCycleAudioRoute()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(ImiCallDark, ImiCallMid, ImiCallIndigo)
                )
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onToggleControls
            )
            .safeDrawingPadding()
            .testTag("webrtc_call_overlay")
    ) {
        if (state.kind == CallKind.VIDEO && state.remoteVideoTrack != null && state.eglContext != null) {
            WebRtcVideoRenderer(
                videoTrack = state.remoteVideoTrack,
                eglContext = state.eglContext,
                mirror = false,
                zOrderMediaOverlay = false,
                modifier = Modifier.fillMaxSize()
            )
        }

        if (state.kind == CallKind.VIDEO &&
            state.isCameraEnabled &&
            state.localVideoTrack != null &&
            state.eglContext != null
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.45f)),
                shadowElevation = 10.dp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 68.dp, end = 16.dp)
                    .size(width = 112.dp, height = 158.dp)
                    .clickable(onClick = onSwitchCamera)
            ) {
                WebRtcVideoRenderer(
                    videoTrack = state.localVideoTrack,
                    eglContext = state.eglContext,
                    mirror = true,
                    zOrderMediaOverlay = true,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            AnimatedVisibility(
                visible = state.isControlsVisible || state.phase != CallPhase.CONNECTED || state.kind != CallKind.VIDEO,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        if (state.phase in listOf(
                                CallPhase.CREATING,
                                CallPhase.RINGING_OUTGOING,
                                CallPhase.CONNECTING,
                                CallPhase.CONNECTED,
                                CallPhase.RECONNECTING
                            )
                        ) {
                            IconButton(
                                onClick = onMinimize,
                                modifier = Modifier
                                    .align(Alignment.CenterStart)
                                    .size(48.dp)
                                    .testTag("webrtc_minimize_call_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.KeyboardArrowDown,
                                    contentDescription = strings.back,
                                    tint = Color.White,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                        Surface(
                            color = Color.White.copy(alpha = 0.1f),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.align(Alignment.Center)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Lock,
                                    contentDescription = null,
                                    tint = ImiCallAccent,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = strings.callsSecureWebRtcLabel,
                                    color = Color.White.copy(alpha = 0.92f),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }

                    val warningOrError = permissionError ?: state.errorMessage ?: state.warningMessage
                    if (!warningOrError.isNullOrBlank()) {
                        Surface(
                            color = if (state.errorMessage != null || permissionError != null) {
                                ErrorColor.copy(alpha = 0.26f)
                            } else {
                                Color(0xFFF59E0B).copy(alpha = 0.24f)
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = warningOrError,
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    textAlign = TextAlign.Center
                                )
                                if (permissionError != null) {
                                    OutlinedButton(
                                        onClick = {
                                            runCatching {
                                                val intent = Intent(
                                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                    Uri.fromParts("package", context.packageName, null)
                                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                context.startActivity(intent)
                                            }
                                        },
                                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.5f)),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Text(strings.profileAndSettingsTitle, color = Color.White, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (state.remoteVideoTrack == null || state.kind == CallKind.AUDIO) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    PulsingCallerAvatar(
                        initial = state.peerName.take(1).uppercase().ifBlank { "I" },
                        isRinging = state.phase == CallPhase.RINGING_INCOMING || state.phase == CallPhase.RINGING_OUTGOING
                    )
                    Text(
                        text = state.peerName.ifBlank { strings.notifDefaultSenderName },
                        color = Color.White,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = formatCallPhaseLabel(state, strings),
                        color = Color.White.copy(alpha = 0.84f),
                        fontSize = 14.sp
                    )
                }
            } else if (state.isControlsVisible) {
                Surface(
                    color = Color.Black.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = state.peerName.ifBlank { strings.notifDefaultSenderName },
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = formatCallPhaseLabel(state, strings),
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 12.sp
                        )
                    }
                }
            } else {
                Spacer(Modifier.height(1.dp))
            }

            AnimatedVisibility(
                visible = state.isControlsVisible || state.phase != CallPhase.CONNECTED || state.kind != CallKind.VIDEO,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (BuildConfig.DEBUG && state.phase == CallPhase.CONNECTED && state.rttMs != null) {
                        val candidateTag = state.selectedCandidateType
                            ?: if (state.isUsingRelay) "relay" else "host/srflx"
                        val pathText = if (state.isUsingRelay) "Relay ($candidateTag)" else "Direct ($candidateTag)"
                        Text(
                            text = "$pathText • RTT ${state.rttMs}ms",
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 11.sp
                        )
                    }

                    when (state.phase) {
                        CallPhase.RINGING_INCOMING -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 12.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CallRoundActionButton(
                                    icon = Icons.Filled.CallEnd,
                                    label = strings.webrtcDeclineBtn,
                                    containerColor = ErrorColor,
                                    onClick = onRejectIncoming,
                                    tag = "webrtc_reject_call_button"
                                )
                                CallRoundActionButton(
                                    icon = if (state.kind == CallKind.VIDEO) Icons.Filled.Videocam else Icons.Filled.Call,
                                    label = strings.webrtcAnswerBtn,
                                    containerColor = ImiCallAccent,
                                    onClick = {
                                        val needed = if (state.kind == CallKind.VIDEO) {
                                            arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
                                        } else {
                                            arrayOf(Manifest.permission.RECORD_AUDIO)
                                        }
                                        val allGranted = needed.all { perm ->
                                            ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
                                        }
                                        if (allGranted) onAcceptIncoming()
                                        else acceptPermissionsLauncher.launch(needed)
                                    },
                                    tag = "webrtc_accept_call_button"
                                )
                            }
                        }

                        CallPhase.ENDED, CallPhase.ERROR -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onDismissEnded,
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.45f)),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("webrtc_dismiss_call_button")
                                ) {
                                    Text(strings.close, color = Color.White, fontWeight = FontWeight.Bold)
                                }
                                if (state.peerUid.isNotBlank()) {
                                    Button(
                                        onClick = onCallAgain,
                                        colors = ButtonDefaults.buttonColors(containerColor = ImiCallPrimary),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("webrtc_call_again_button")
                                    ) {
                                        Icon(
                                            imageVector = if (state.kind == CallKind.VIDEO) Icons.Filled.Videocam else Icons.Filled.Call,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.size(6.dp))
                                        Text(
                                            text = strings.retryBtn,
                                            color = Color.White,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }

                        else -> {
                            Surface(
                                color = ImiCallDock,
                                border = BorderStroke(1.dp, Purple.copy(alpha = 0.25f)),
                                shape = RoundedCornerShape(28.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 14.dp),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    CallRoundActionButton(
                                        icon = if (state.isMicMuted) Icons.Filled.MicOff else Icons.Filled.Mic,
                                        label = if (state.isMicMuted) strings.muteLabel else strings.webrtcMuteMic,
                                        containerColor = if (state.isMicMuted) Color.White.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.14f),
                                        onClick = onToggleMic,
                                        tag = "webrtc_toggle_mic_button"
                                    )
                                    val routeIcon = when (state.audioRoute) {
                                        AudioRoute.BLUETOOTH -> Icons.Filled.BluetoothAudio
                                        AudioRoute.SPEAKER -> Icons.AutoMirrored.Filled.VolumeUp
                                        AudioRoute.EARPIECE -> Icons.AutoMirrored.Filled.VolumeOff
                                    }
                                    val routeLabel = when (state.audioRoute) {
                                        AudioRoute.BLUETOOTH -> strings.callsRouteBluetooth
                                        AudioRoute.SPEAKER -> strings.callsRouteSpeaker
                                        AudioRoute.EARPIECE -> strings.webrtcSpeakerLabel
                                    }
                                    CallRoundActionButton(
                                        icon = routeIcon,
                                        label = routeLabel,
                                        containerColor = if (state.audioRoute != AudioRoute.EARPIECE || state.isSpeakerOn) {
                                            ImiCallAccent.copy(alpha = 0.85f)
                                        } else {
                                            Color.White.copy(alpha = 0.14f)
                                        },
                                        onClick = {
                                            if (state.audioRoute == AudioRoute.SPEAKER &&
                                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                                                ContextCompat.checkSelfPermission(
                                                    context,
                                                    Manifest.permission.BLUETOOTH_CONNECT
                                                ) != PackageManager.PERMISSION_GRANTED
                                            ) {
                                                bluetoothPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                                            } else {
                                                onCycleAudioRoute()
                                            }
                                        },
                                        tag = "webrtc_toggle_speaker_button"
                                    )
                                    if (state.kind == CallKind.VIDEO) {
                                        CallRoundActionButton(
                                            icon = if (state.isCameraEnabled) Icons.Filled.Videocam else Icons.Filled.VideocamOff,
                                            label = strings.webrtcCameraLabel,
                                            containerColor = if (state.isCameraEnabled) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.28f),
                                            onClick = onToggleCamera,
                                            tag = "webrtc_toggle_camera_button"
                                        )
                                        CallRoundActionButton(
                                            icon = Icons.Filled.Cameraswitch,
                                            label = strings.webrtcCameraLabel,
                                            containerColor = Color.White.copy(alpha = 0.14f),
                                            onClick = onSwitchCamera,
                                            tag = "webrtc_switch_camera_button"
                                        )
                                    }
                                    CallRoundActionButton(
                                        icon = Icons.Filled.CallEnd,
                                        label = strings.webrtcEndCallBtn,
                                        containerColor = ErrorColor,
                                        onClick = onEndCall,
                                        tag = "webrtc_end_call_button"
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PulsingCallerAvatar(
    initial: String,
    isRinging: Boolean
) {
    val transition = rememberInfiniteTransition(label = "call_pulse")
    val scale by transition.animateFloat(
        initialValue = 1f,
        targetValue = if (isRinging) 1.24f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(950),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )
    Box(contentAlignment = Alignment.Center) {
        if (isRinging) {
            Box(
                modifier = Modifier
                    .size(116.dp)
                    .scale(scale)
                    .background(ImiCallPrimary.copy(alpha = 0.22f), CircleShape)
            )
        }
        Surface(
            color = ImiCallPrimary.copy(alpha = 0.28f),
            shape = CircleShape,
            border = BorderStroke(2.dp, ImiCallAccent.copy(alpha = 0.85f)),
            modifier = Modifier.size(106.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = initial,
                    color = Color.White,
                    fontSize = 40.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }
    }
}

@Composable
private fun CallRoundActionButton(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    onClick: () -> Unit,
    tag: String
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Surface(
            color = containerColor,
            shape = CircleShape,
            modifier = Modifier.size(56.dp)
        ) {
            IconButton(
                onClick = onClick,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag(tag)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = Color.White,
                    modifier = Modifier.size(25.dp)
                )
            }
        }
        Text(text = label, color = Color.White.copy(alpha = 0.88f), fontSize = 11.sp)
    }
}

@Composable
private fun WebRtcVideoRenderer(
    videoTrack: VideoTrack,
    eglContext: EglBase.Context,
    mirror: Boolean,
    zOrderMediaOverlay: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val renderer = remember(eglContext, zOrderMediaOverlay) {
        val view = runCatching {
            LayoutInflater.from(context).inflate(
                R.layout.view_webrtc_surface_renderer,
                null,
                false
            ) as SurfaceViewRenderer
        }.getOrElse { SurfaceViewRenderer(context) }
        view.apply {
            init(eglContext, null)
            setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
            setMirror(mirror)
            setEnableHardwareScaler(true)
            if (zOrderMediaOverlay) {
                setZOrderMediaOverlay(true)
            }
        }
    }

    DisposableEffect(renderer, videoTrack) {
        videoTrack.addSink(renderer)
        onDispose {
            runCatching { videoTrack.removeSink(renderer) }
        }
    }

    DisposableEffect(renderer) {
        onDispose {
            runCatching { renderer.release() }
        }
    }

    AndroidView(
        factory = { renderer },
        update = { it.setMirror(mirror) },
        modifier = modifier.clip(RoundedCornerShape(4.dp))
    )
}

private fun formatCallPhaseLabel(state: CallUiState, strings: ImiStrings): String = when (state.phase) {
    CallPhase.CREATING, CallPhase.CONNECTING -> strings.webrtcConnecting
    CallPhase.RINGING_OUTGOING -> strings.webrtcCalling
    CallPhase.RINGING_INCOMING -> if (state.kind == CallKind.VIDEO) strings.webrtcIncomingVideo else strings.webrtcIncomingAudio
    CallPhase.CONNECTED -> {
        val mins = state.durationSeconds / 60
        val secs = state.durationSeconds % 60
        val duration = "%02d:%02d".format(mins, secs)
        val rttSuffix = state.rttMs?.let { " • ${it}ms" }.orEmpty()
        "$duration$rttSuffix"
    }
    CallPhase.RECONNECTING -> strings.webrtcConnecting
    CallPhase.ENDED -> strings.callsStatusEnded
    CallPhase.ERROR -> strings.callsStatusFailed
    CallPhase.IDLE -> ""
}

@Composable
internal fun FirstCallDisclosureDialog(
    onConfirmContinue: () -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalAppStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("webrtc_first_call_disclosure_dialog"),
        title = {
            Text(
                text = strings.webrtcFirstCallTitle,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Text(text = strings.webrtcFirstCallBody)
        },
        confirmButton = {
            Button(
                onClick = onConfirmContinue,
                modifier = Modifier.testTag("webrtc_first_call_acknowledge_button")
            ) {
                Text(strings.continueBtn)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("webrtc_first_call_cancel_button")
            ) {
                Text(strings.cancel)
            }
        }
    )
}
