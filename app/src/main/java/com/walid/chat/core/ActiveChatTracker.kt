package com.walid.chat.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Tracks the conversation ID currently open in foreground to suppress system notifications
 * for the conversation the user is actively reading.
 */
object ActiveChatTracker {
    private val _activeChatId = MutableStateFlow<String?>(null)
    val activeChatId: StateFlow<String?> = _activeChatId.asStateFlow()

    fun setActiveChat(chatId: String?) {
        _activeChatId.value = chatId?.takeIf { it.isNotBlank() }
    }

    fun isChatActive(chatId: String): Boolean {
        if (chatId.isBlank()) return false
        return _activeChatId.value == chatId
    }
}
