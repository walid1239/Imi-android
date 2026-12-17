package com.walid.chat.webrtc

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel

/**
 * Owns [WebRtcCallController] across configuration changes (screen rotation) so active
 * [org.webrtc.PeerConnection] instances are preserved without leaks and deterministically
 * released on sign-out or when the activity finishes via [onCleared].
 */
class WebRtcCallViewModel(
    application: Application,
    private val controllerFactory: (Context) -> WebRtcCallController
) : AndroidViewModel(application) {

    @Suppress("unused")
    constructor(application: Application) : this(
        application = application,
        controllerFactory = { ctx -> WebRtcCallController(ctx) }
    )

    private var activeUid: String? = null
    private var _controller: WebRtcCallController? = null

    fun getOrCreateController(currentUid: String): WebRtcCallController {
        val existing = _controller
        if (existing != null && activeUid == currentUid) {
            return existing
        }
        existing?.release()
        val created = controllerFactory(getApplication())
        _controller = created
        activeUid = currentUid
        return created
    }

    fun clearSession() {
        _controller?.release()
        _controller = null
        activeUid = null
    }

    public override fun onCleared() {
        clearSession()
        super.onCleared()
    }
}
