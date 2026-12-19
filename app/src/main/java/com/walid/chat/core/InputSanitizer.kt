package com.walid.chat.core

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

object InputSanitizer {
    const val MAX_CHAT_MEDIA_BYTES: Long = 50L * 1024L * 1024L

    private val emailRegex = Regex(
        "^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$"
    )
    private val unsafeFileChars = Regex("[^A-Za-z0-9._-]")
    private val multiUnderscore = Regex("_+")

    fun isValidEmail(email: String): Boolean {
        val clean = email.trim()
        if (clean.length !in 5..254 || clean.any { it.isWhitespace() } || clean.contains("..")) {
            return false
        }
        val atIndex = clean.indexOf('@')
        if (atIndex <= 0 || atIndex != clean.lastIndexOf('@')) return false
        val local = clean.substring(0, atIndex)
        val domain = clean.substring(atIndex + 1)
        if (local.startsWith('.') || local.endsWith('.')) return false
        if (domain.startsWith('.') || domain.endsWith('.')) return false
        if (domain.split('.').any { it.isEmpty() || it.startsWith('-') || it.endsWith('-') }) return false
        return emailRegex.matches(clean)
    }

    fun isGmailAddress(email: String): Boolean {
        val clean = email.trim().lowercase()
        if (!isValidEmail(clean)) return false
        val domain = clean.substringAfter('@')
        return domain == "gmail.com" || domain == "googlemail.com"
    }

    fun isSafeDocumentId(id: String): Boolean {
        val clean = id.trim()
        if (clean.isEmpty() || clean.length > 128) return false
        if (clean == "." || clean == "..") return false
        return !clean.contains('/') && !clean.contains('\\')
    }

    fun isSafeStoragePath(path: String): Boolean {
        val clean = path.trim()
        if (clean.isEmpty() || clean.startsWith("/") || clean.contains('\\')) return false
        return clean.split('/').none { segment -> segment.isEmpty() || segment == "." || segment == ".." }
    }

    fun sanitizeStorageFileName(rawName: String): String {
        val base = rawName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .trim()
        val replaced = unsafeFileChars.replace(base, "_")
            .let { multiUnderscore.replace(it, "_") }
            .trimStart('.', '_')
            .take(80)
        return replaced.ifBlank { "media_file" }
    }

    fun isAllowedExternalHttpsUrl(rawUrl: String): Boolean {
        val clean = rawUrl.trim()
        if (clean.isEmpty() || clean.length > 2048) return false
        val parsed = clean.toHttpUrlOrNull() ?: return false
        return parsed.isHttps &&
            parsed.host.isNotBlank() &&
            parsed.username.isEmpty() &&
            parsed.password.isEmpty()
    }

    fun sanitizePhoneForDialer(rawPhone: String): String? {
        val trimmed = rawPhone.trim()
        val hasPlus = trimmed.startsWith("+")
        val digits = trimmed.filter { it.isDigit() }
        if (digits.length < 6 || digits.length > 18) return null
        return if (hasPlus) "+$digits" else digits
    }
}
