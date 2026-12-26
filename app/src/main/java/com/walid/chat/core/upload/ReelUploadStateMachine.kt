package com.walid.chat.core.upload

import com.walid.chat.core.AppLanguage

enum class ReelUploadState {
    SELECTED,
    VALIDATING,
    PREPARING,
    QUEUED,
    UPLOADING,
    PROCESSING,
    VERIFYING,
    PUBLISHING,
    PUBLISHED,
    WAITING_FOR_NETWORK,
    PAUSED,
    RETRYABLE_FAILURE,
    PERMANENT_FAILURE,
    CANCELLED;

    val isTerminal: Boolean
        get() = this == PUBLISHED || this == PERMANENT_FAILURE || this == CANCELLED

    val isRecoverable: Boolean
        get() = this in setOf(
            QUEUED,
            WAITING_FOR_NETWORK,
            PAUSED,
            RETRYABLE_FAILURE,
            PREPARING,
            UPLOADING,
            PROCESSING,
            VERIFYING,
            PUBLISHING
        )
}

object ReelUploadStateMachine {

    private val allowedTransitions: Map<ReelUploadState, Set<ReelUploadState>> = mapOf(
        ReelUploadState.SELECTED to setOf(
            ReelUploadState.VALIDATING,
            ReelUploadState.CANCELLED
        ),
        ReelUploadState.VALIDATING to setOf(
            ReelUploadState.PROCESSING,
            ReelUploadState.PREPARING,
            ReelUploadState.PERMANENT_FAILURE,
            ReelUploadState.CANCELLED
        ),
        ReelUploadState.PROCESSING to setOf(
            ReelUploadState.PREPARING,
            ReelUploadState.QUEUED,
            ReelUploadState.VERIFYING,
            ReelUploadState.PERMANENT_FAILURE,
            ReelUploadState.CANCELLED
        ),
        ReelUploadState.PREPARING to setOf(
            ReelUploadState.QUEUED,
            ReelUploadState.UPLOADING,
            ReelUploadState.WAITING_FOR_NETWORK,
            ReelUploadState.RETRYABLE_FAILURE,
            ReelUploadState.PERMANENT_FAILURE,
            ReelUploadState.CANCELLED
        ),
        ReelUploadState.QUEUED to setOf(
            ReelUploadState.PREPARING,
            ReelUploadState.UPLOADING,
            ReelUploadState.VERIFYING,
            ReelUploadState.WAITING_FOR_NETWORK,
            ReelUploadState.PAUSED,
            ReelUploadState.CANCELLED
        ),
        ReelUploadState.UPLOADING to setOf(
            ReelUploadState.PROCESSING,
            ReelUploadState.VERIFYING,
            ReelUploadState.WAITING_FOR_NETWORK,
            ReelUploadState.PAUSED,
            ReelUploadState.RETRYABLE_FAILURE,
            ReelUploadState.PERMANENT_FAILURE,
            ReelUploadState.CANCELLED
        ),
        ReelUploadState.VERIFYING to setOf(
            ReelUploadState.PUBLISHING,
            ReelUploadState.WAITING_FOR_NETWORK,
            ReelUploadState.RETRYABLE_FAILURE,
            ReelUploadState.PERMANENT_FAILURE,
            ReelUploadState.CANCELLED
        ),
        // PUBLISHED is strictly reachable ONLY from PUBLISHING after confirmed verification & server commit.
        ReelUploadState.PUBLISHING to setOf(
            ReelUploadState.PUBLISHED,
            ReelUploadState.WAITING_FOR_NETWORK,
            ReelUploadState.RETRYABLE_FAILURE,
            ReelUploadState.PERMANENT_FAILURE,
            ReelUploadState.CANCELLED
        ),
        ReelUploadState.WAITING_FOR_NETWORK to setOf(
            ReelUploadState.QUEUED,
            ReelUploadState.PREPARING,
            ReelUploadState.UPLOADING,
            ReelUploadState.VERIFYING,
            ReelUploadState.PUBLISHING,
            ReelUploadState.PAUSED,
            ReelUploadState.CANCELLED
        ),
        ReelUploadState.PAUSED to setOf(
            ReelUploadState.QUEUED,
            ReelUploadState.PREPARING,
            ReelUploadState.UPLOADING,
            ReelUploadState.VERIFYING,
            ReelUploadState.CANCELLED
        ),
        ReelUploadState.RETRYABLE_FAILURE to setOf(
            ReelUploadState.QUEUED,
            ReelUploadState.PREPARING,
            ReelUploadState.UPLOADING,
            ReelUploadState.VERIFYING,
            ReelUploadState.PUBLISHING,
            ReelUploadState.WAITING_FOR_NETWORK,
            ReelUploadState.PAUSED,
            ReelUploadState.PERMANENT_FAILURE,
            ReelUploadState.CANCELLED
        ),
        ReelUploadState.PUBLISHED to emptySet(),
        ReelUploadState.PERMANENT_FAILURE to emptySet(),
        ReelUploadState.CANCELLED to emptySet()
    )

    fun canTransition(from: ReelUploadState, to: ReelUploadState): Boolean =
        from == to || allowedTransitions[from]?.contains(to) == true

    fun requireTransition(from: ReelUploadState, to: ReelUploadState): ReelUploadState {
        require(canTransition(from, to)) {
            "Invalid Reel upload state transition: $from -> $to"
        }
        return to
    }

    /**
     * Parses persisted Room string safely; falls back to RETRYABLE_FAILURE if unknown.
     */
    fun parseState(raw: String?): ReelUploadState =
        ReelUploadState.entries.firstOrNull { it.name == raw } ?: ReelUploadState.RETRYABLE_FAILURE

    /**
     * Computes strictly honest, monotonic progress separated across lifecycle phases:
     * - VALIDATING: 0.02
     * - PROCESSING (compress/transcode): 0.04..0.24
     * - PREPARING: 0.25
     * - QUEUED: 0.26
     * - UPLOADING (real confirmed bytes): 0.27..0.90
     * - VERIFYING: 0.93
     * - PUBLISHING: 0.97
     * - PUBLISHED: 1.00
     */
    fun computeOverallProgress(
        state: ReelUploadState,
        processingFraction: Float = 0f,
        confirmedBytes: Long = 0L,
        totalBytes: Long = 0L
    ): Float = when (state) {
        ReelUploadState.SELECTED -> 0.0f
        ReelUploadState.VALIDATING -> 0.02f
        ReelUploadState.PROCESSING -> 0.04f + 0.20f * processingFraction.coerceIn(0f, 1f)
        ReelUploadState.PREPARING -> 0.25f
        ReelUploadState.QUEUED -> 0.26f
        ReelUploadState.UPLOADING -> {
            val byteRatio = if (totalBytes > 0L) {
                (confirmedBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
            } else {
                0f
            }
            0.27f + 0.63f * byteRatio
        }
        ReelUploadState.VERIFYING -> 0.93f
        ReelUploadState.PUBLISHING -> 0.97f
        ReelUploadState.PUBLISHED -> 1.0f
        ReelUploadState.WAITING_FOR_NETWORK,
        ReelUploadState.PAUSED,
        ReelUploadState.RETRYABLE_FAILURE -> {
            if (totalBytes > 0L && confirmedBytes > 0L) {
                0.27f + 0.63f * (confirmedBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f)
            } else {
                0.26f
            }
        }
        ReelUploadState.PERMANENT_FAILURE,
        ReelUploadState.CANCELLED -> 0f
    }

    fun localizedStateLabel(state: ReelUploadState, language: AppLanguage): String = when (state) {
        ReelUploadState.SELECTED -> when (language) {
            AppLanguage.ARABIC -> "تم اختيار الفيديو"
            AppLanguage.FRENCH -> "Vidéo sélectionnée"
            AppLanguage.SPANISH -> "Vídeo seleccionado"
            AppLanguage.GERMAN -> "Video ausgewählt"
            AppLanguage.TURKISH -> "Video seçildi"
            AppLanguage.ENGLISH -> "Video selected"
        }
        ReelUploadState.VALIDATING -> when (language) {
            AppLanguage.ARABIC -> "جارٍ التحقق من الفيديو..."
            AppLanguage.FRENCH -> "Vérification de la vidéo..."
            AppLanguage.SPANISH -> "Validando vídeo..."
            AppLanguage.GERMAN -> "Video wird geprüft..."
            AppLanguage.TURKISH -> "Video doğrulanıyor..."
            AppLanguage.ENGLISH -> "Validating video..."
        }
        ReelUploadState.PROCESSING -> when (language) {
            AppLanguage.ARABIC -> "جارٍ تجهيز وضغط الفيديو..."
            AppLanguage.FRENCH -> "Traitement et compression..."
            AppLanguage.SPANISH -> "Procesando y comprimiendo..."
            AppLanguage.GERMAN -> "Verarbeitung & Komprimierung..."
            AppLanguage.TURKISH -> "Video işleniyor ve sıkıştırılıyor..."
            AppLanguage.ENGLISH -> "Processing & compressing video..."
        }
        ReelUploadState.PREPARING -> when (language) {
            AppLanguage.ARABIC -> "جارٍ تجهيز جلسة الرفع..."
            AppLanguage.FRENCH -> "Préparation de la session..."
            AppLanguage.SPANISH -> "Preparando sesión de subida..."
            AppLanguage.GERMAN -> "Upload-Sitzung wird vorbereitet..."
            AppLanguage.TURKISH -> "Yükleme oturumu hazırlanıyor..."
            AppLanguage.ENGLISH -> "Preparing upload session..."
        }
        ReelUploadState.QUEUED -> when (language) {
            AppLanguage.ARABIC -> "في قائمة انتظار الرفع..."
            AppLanguage.FRENCH -> "En file d'attente..."
            AppLanguage.SPANISH -> "En cola de subida..."
            AppLanguage.GERMAN -> "In Upload-Warteschlange..."
            AppLanguage.TURKISH -> "Yükleme kuyruğunda..."
            AppLanguage.ENGLISH -> "Queued for upload..."
        }
        ReelUploadState.UPLOADING -> when (language) {
            AppLanguage.ARABIC -> "جارٍ رفع الفيديو..."
            AppLanguage.FRENCH -> "Envoi de la vidéo..."
            AppLanguage.SPANISH -> "Subiendo vídeo..."
            AppLanguage.GERMAN -> "Video wird hochgeladen..."
            AppLanguage.TURKISH -> "Video yükleniyor..."
            AppLanguage.ENGLISH -> "Uploading video..."
        }
        ReelUploadState.VERIFYING -> when (language) {
            AppLanguage.ARABIC -> "جارٍ التحقق من الملف المرفوع..."
            AppLanguage.FRENCH -> "Vérification du fichier..."
            AppLanguage.SPANISH -> "Verificando archivo..."
            AppLanguage.GERMAN -> "Datei wird überprüft..."
            AppLanguage.TURKISH -> "Dosya doğrulanıyor..."
            AppLanguage.ENGLISH -> "Verifying uploaded file..."
        }
        ReelUploadState.PUBLISHING -> when (language) {
            AppLanguage.ARABIC -> "جارٍ نشر المقطع..."
            AppLanguage.FRENCH -> "Publication du Reel..."
            AppLanguage.SPANISH -> "Publicando Reel..."
            AppLanguage.GERMAN -> "Reel wird veröffentlicht..."
            AppLanguage.TURKISH -> "Reel yayınlanıyor..."
            AppLanguage.ENGLISH -> "Publishing Reel..."
        }
        ReelUploadState.PUBLISHED -> when (language) {
            AppLanguage.ARABIC -> "تم النشر بنجاح"
            AppLanguage.FRENCH -> "Publié avec succès"
            AppLanguage.SPANISH -> "Publicado con éxito"
            AppLanguage.GERMAN -> "Erfolgreich veröffentlicht"
            AppLanguage.TURKISH -> "Başarıyla yayınlandı"
            AppLanguage.ENGLISH -> "Published successfully"
        }
        ReelUploadState.WAITING_FOR_NETWORK -> when (language) {
            AppLanguage.ARABIC -> "بانتظار عودة الإنترنت للاستئناف"
            AppLanguage.FRENCH -> "En attente du réseau pour reprendre"
            AppLanguage.SPANISH -> "Esperando red para reanudar"
            AppLanguage.GERMAN -> "Wartet auf Netzwerkverbindung"
            AppLanguage.TURKISH -> "Devam etmek için ağ bekleniyor"
            AppLanguage.ENGLISH -> "Waiting for network to resume"
        }
        ReelUploadState.PAUSED -> when (language) {
            AppLanguage.ARABIC -> "تم إيقاف الرفع مؤقتاً"
            AppLanguage.FRENCH -> "Envoi en pause"
            AppLanguage.SPANISH -> "Subida en pausa"
            AppLanguage.GERMAN -> "Upload pausiert"
            AppLanguage.TURKISH -> "Yükleme duraklatıldı"
            AppLanguage.ENGLISH -> "Upload paused"
        }
        ReelUploadState.RETRYABLE_FAILURE -> when (language) {
            AppLanguage.ARABIC -> "توقف مؤقت؛ يمكنك إعادة المحاولة بأمان"
            AppLanguage.FRENCH -> "Échec temporaire ; réessayer en sécurité"
            AppLanguage.SPANISH -> "Fallo temporal; reintento seguro disponible"
            AppLanguage.GERMAN -> "Vorübergehender Fehler; erneuter Versuch möglich"
            AppLanguage.TURKISH -> "Geçici hata; güvenle tekrar deneyin"
            AppLanguage.ENGLISH -> "Temporary failure; safe to retry"
        }
        ReelUploadState.PERMANENT_FAILURE -> when (language) {
            AppLanguage.ARABIC -> "تعذر إكمال الرفع"
            AppLanguage.FRENCH -> "Échec définitif de l'envoi"
            AppLanguage.SPANISH -> "Error permanente de subida"
            AppLanguage.GERMAN -> "Upload dauerhaft fehlgeschlagen"
            AppLanguage.TURKISH -> "Yükleme kalıcı olarak başarısız"
            AppLanguage.ENGLISH -> "Upload failed permanently"
        }
        ReelUploadState.CANCELLED -> when (language) {
            AppLanguage.ARABIC -> "تم إلغاء الرفع"
            AppLanguage.FRENCH -> "Envoi annulé"
            AppLanguage.SPANISH -> "Subida cancelada"
            AppLanguage.GERMAN -> "Upload abgebrochen"
            AppLanguage.TURKISH -> "Yükleme iptal edildi"
            AppLanguage.ENGLISH -> "Upload cancelled"
        }
    }
}
