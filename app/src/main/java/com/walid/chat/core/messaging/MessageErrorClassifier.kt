package com.walid.chat.core.messaging

/**
 * Classifies messaging and outbox errors into permanent vs retryable categories,
 * properly handles HTTP 408 / 429 / 5xx and Retry-After hints, and calculates
 * exponential backoff retry delays with jitter.
 */
object MessageErrorClassifier {
    enum class ErrorCategory {
        PERMANENT,
        RETRYABLE
    }

    data class ClassifiedError(
        val category: ErrorCategory,
        val shouldRetry: Boolean,
        val isRetryable: Boolean = shouldRetry,
        val code: Int = 500,
        val userHintAr: String = "حدث خطأ في الاتصال، يرجى المحاولة لاحقاً",
        val reason: String,
        val retryAfterMs: Long? = null
    )

    private val retryAfterSecondsRegex = Regex("""retry[-_ ]?after[:=\s]+(\d+)""", RegexOption.IGNORE_CASE)

    fun extractRetryAfterMs(message: String?): Long? {
        val raw = message ?: return null
        val match = retryAfterSecondsRegex.find(raw) ?: return null
        val seconds = match.groupValues.getOrNull(1)?.toLongOrNull() ?: return null
        return (seconds.coerceIn(1L, 300L)) * 1000L
    }

    fun classify(throwable: Throwable): ClassifiedError {
        val msg = throwable.message?.lowercase().orEmpty()
        val retryAfterMs = extractRetryAfterMs(throwable.message)

        // HTTP 408 (Request Timeout) and HTTP 429 (Too Many Requests) are ALWAYS retryable.
        val isTimeoutOrRateLimit = msg.contains("408") ||
            msg.contains("429") ||
            msg.contains("timeout") ||
            msg.contains("deadline_exceeded") ||
            msg.contains("deadline exceeded") ||
            msg.contains("resource_exhausted") ||
            msg.contains("resource exhausted") ||
            msg.contains("too many requests") ||
            msg.contains("rate limit")

        val isPermanent = !isTimeoutOrRateLimit && (
            msg.contains("400") ||
                msg.contains("401") ||
                msg.contains("403") ||
                msg.contains("404") ||
                msg.contains("unauthorized") ||
                msg.contains("forbidden") ||
                msg.contains("bad request") ||
                msg.contains("permission_denied") ||
                msg.contains("decryption") ||
                msg.contains("invalid key") ||
                msg.contains("malformed")
            )

        val code = when {
            msg.contains("408") || msg.contains("deadline") -> 408
            msg.contains("429") || msg.contains("resource_exhausted") || msg.contains("rate limit") -> 429
            msg.contains("400") -> 400
            msg.contains("401") -> 401
            msg.contains("403") || msg.contains("permission_denied") -> 403
            msg.contains("404") -> 404
            msg.contains("500") -> 500
            msg.contains("502") -> 502
            msg.contains("503") -> 503
            msg.contains("504") -> 504
            else -> if (isPermanent) 400 else 503
        }

        return if (isPermanent) {
            ClassifiedError(
                category = ErrorCategory.PERMANENT,
                shouldRetry = false,
                isRetryable = false,
                code = code,
                userHintAr = "طلب غير مقبول أو غير مصرح به",
                reason = throwable.localizedMessage ?: "Permanent error"
            )
        } else {
            val hint = when (code) {
                429 -> "الخادم مزدحم مؤقتاً، سيتم إعادة المحاولة تلقائياً"
                408 -> "انتهت مهلة الاتصال، جارٍ إعادة المحاولة"
                else -> "تعذر الاتصال بالشبكة، جاري إعادة المحاولة"
            }
            ClassifiedError(
                category = ErrorCategory.RETRYABLE,
                shouldRetry = true,
                isRetryable = true,
                code = code,
                userHintAr = hint,
                reason = throwable.localizedMessage ?: "Retryable network error",
                retryAfterMs = retryAfterMs
            )
        }
    }

    fun fromWire(code: Int, message: String?): ClassifiedError {
        val retryAfterMs = extractRetryAfterMs(message)
        // 408 (Request Timeout) and 429 (Too Many Requests) are explicitly retryable per HTTP spec.
        val isRetryableStatus = code == 408 || code == 429 || code in 500..599
        val isPermanent = code in 400..499 && !isRetryableStatus
        return ClassifiedError(
            category = if (isPermanent) ErrorCategory.PERMANENT else ErrorCategory.RETRYABLE,
            shouldRetry = !isPermanent,
            isRetryable = !isPermanent,
            code = code,
            userHintAr = when {
                code == 429 -> "تجاوز حد الطلبات مؤقتاً، سيتم الانتظار وإعادة المحاولة"
                code == 408 -> "انتهت مهلة الطلب، سيتم إعادة المحاولة"
                isPermanent -> "خطأ في الطلب"
                else -> "خطأ مؤقت في الاتصال"
            },
            reason = message ?: "Wire error $code",
            retryAfterMs = retryAfterMs
        )
    }

    fun toUiDeliveryStatus(state: MessageSendLifecycleState): String {
        return when (state) {
            MessageSendLifecycleState.QUEUED, MessageSendLifecycleState.WAITING_FOR_NETWORK -> "sending"
            MessageSendLifecycleState.ENCRYPTING, MessageSendLifecycleState.SENDING, MessageSendLifecycleState.SENDING_NETWORK -> "sending"
            MessageSendLifecycleState.ACKNOWLEDGED -> "sent"
            MessageSendLifecycleState.DELIVERED -> "delivered"
            MessageSendLifecycleState.READ -> "read"
            MessageSendLifecycleState.PERMANENT_FAILED,
            MessageSendLifecycleState.PERMANENT_FAILURE,
            MessageSendLifecycleState.RETRYABLE_FAILED,
            MessageSendLifecycleState.RETRYABLE_FAILURE -> "failed"
        }
    }

    fun computeRetryDelayMs(
        retryCount: Int,
        jitter: Double = Math.random(),
        retryAfterMs: Long? = null
    ): Long {
        val baseDelay = 2000L // 2 seconds
        val maxDelay = 60_000L // 60 seconds
        val exponential = baseDelay * (1 shl (retryCount - 1).coerceIn(0, 5))
        val clampedJitter = jitter.coerceIn(0.0, 1.0)
        val withJitter = exponential + (clampedJitter * 1000).toLong()
        val computed = withJitter.coerceIn(baseDelay, maxDelay)
        return if (retryAfterMs != null && retryAfterMs > 0L) {
            maxOf(computed, retryAfterMs.coerceAtMost(5L * 60L * 1000L))
        } else {
            computed
        }
    }
}
