package com.walid.chat.data.model

import com.google.firebase.Timestamp

data class Chat(
    val id: String,
    val title: String,
    val lastMessage: String,
    val timestamp: String,
    val unreadCount: Int = 0,
    val type: String = "direct",
    val participants: List<String> = emptyList(),
    val admins: List<String> = emptyList(),
    val otherUid: String? = null,
    val otherPhotoPath: String? = null,
    val lastMessageAtMillis: Long = 0L,
    val keyEpoch: Int = 1
)

data class GroupKeyEnvelope(
    val id: String,
    val epoch: Int,
    val recipientUid: String,
    val senderUid: String,
    val senderPubKey: String,
    val wrappedKey: String
)

enum class MessageDeliveryStatus(val labelAr: String) {
    SENDING("قيد الإرسال"),
    SENT("أُرسلت"),
    DELIVERED("وصلت"),
    READ("قُرئت"),
    FAILED("فشل الإرسال")
}

/**
 * A message stored in a conversation's Firestore messages subcollection.
 * Media paths are Storage object paths, never device-local file paths.
 */
data class ChatMessage(
    val id: String,
    val senderUid: String,
    val type: String,
    val text: String = "",
    val timestamp: String = "",
    val mediaPath: String? = null,
    val contentType: String? = null,
    val fileName: String? = null,
    val createdAt: Timestamp? = null,
    val status: MessageDeliveryStatus = MessageDeliveryStatus.SENT,
    val clientMessageId: String? = null,
    val replyToId: String? = null,
    val replyToText: String? = null,
    val replyToSender: String? = null,
    val editedAt: Timestamp? = null
)

data class PublicProfile(
    val uid: String,
    val displayName: String,
    val photoPath: String? = null,
    val city: String? = null,
    val username: String? = null,
    val followersCount: Int = 0,
    val isFollowing: Boolean = false
)

data class UserProfileData(
    val uid: String,
    val displayName: String = "",
    val username: String = "",
    val city: String = "",
    val bio: String = "",
    val languages: List<String> = listOf("العربية"),
    val photoPath: String? = null,
    val role: String = "student",
    val isTeacher: Boolean = false,
    val showOnlineStatus: Boolean = true,
    val showLastSeen: Boolean = true,
    val showReadReceipts: Boolean = true,
    val phoneDiscoverable: Boolean = true,
    val pushMessagesEnabled: Boolean = true,
    val pushCallsEnabled: Boolean = true
)

data class FriendRequestItem(
    val id: String,
    val fromUid: String,
    val toUid: String,
    val status: String,
    val otherProfile: PublicProfile? = null
)

data class FriendItem(
    val uid: String,
    val profile: PublicProfile
)

data class StatusItem(
    val id: String,
    val ownerUid: String,
    val displayName: String,
    val text: String,
    val mediaPath: String? = null,
    val expiresAtMillis: Long,
    val createdAtMillis: Long = 0L
)

data class NotificationItem(
    val id: String,
    val title: String,
    val body: String,
    val type: String = "info",
    val read: Boolean = false,
    val createdAtMillis: Long = 0L
)

data class ReelItem(
    val id: String,
    val ownerUid: String,
    val caption: String,
    val mediaPath: String,
    val status: String = "approved",
    val likesCount: Int = 0,
    val commentsCount: Int = 0,
    val viewsCount: Int = 0,
    val durationSec: Int = 0,
    val ownerHandle: String = "",
    val isLiked: Boolean = false,
    val isFollowingCreator: Boolean = false,
    val creatorFollowersCount: Int = 0,
    val createdAtMillis: Long = 0L
)

data class TeacherApplicationItem(
    val uid: String,
    val fullName: String,
    val status: String,
    val proofUrl: String = "",
    val reviewNote: String = ""
)

data class EnrollmentItem(
    val courseId: String,
    val progressPercent: Int = 0,
    val completedLessons: Int = 0
)

data class CurriculumNode(
    val id: String,
    val parentId: String?,
    val type: String,
    val nameAr: String,
    val nameFr: String = "",
    val language: String = "ar",
    val order: Int = 0,
    val status: String = "published",
    val needsReview: Boolean = false
)

data class CurriculumPublishPreview(
    val dryRun: Boolean,
    val scopeId: String,
    val count: Int,
    val byType: Map<String, Int> = emptyMap()
)

data class CourseItem(
    val id: String,
    val title: String,
    val description: String = "",
    val subject: String = "",
    val level: String = "",
    val lessonsCount: Int = 0
)

data class LessonItem(
    val id: String,
    val title: String,
    val summary: String = "",
    val videoUrl: String? = null,
    val documentUrl: String? = null,
    val order: Int = 0
)

data class TeacherContentItem(
    val id: String,
    val title: String,
    val summary: String = "",
    val teacherUid: String = "",
    val subjectNodeId: String? = null,
    val mediaUrl: String? = null,
    val kind: String = "lesson"
)

data class TeacherProfileItem(
    val uid: String,
    val displayName: String,
    val headline: String = "",
    val subjects: List<String> = emptyList(),
    val bio: String = "",
    val photoUrl: String? = null,
    val coverUrl: String? = null,
    val published: Boolean = true
)

enum class LiveSessionStatus(val wireValue: String, val labelAr: String) {
    SCHEDULED("scheduled", "قادم"),
    LIVE("live", "مباشر الآن"),
    ENDED("ended", "منتهٍ");

    companion object {
        fun fromWire(value: String?): LiveSessionStatus =
            entries.firstOrNull { it.wireValue == value } ?: SCHEDULED
    }
}

data class LiveSessionItem(
    val id: String,
    val title: String,
    val teacherUid: String,
    val status: String,
    val subject: String = "",
    val levelId: String = "",
    val subjectId: String = "",
    val streamUrl: String = "",
    val startsAtMillis: Long? = null,
    val teacherName: String = ""
)

enum class TeacherVideoOrigin(val wireValue: String, val labelAr: String) {
    LIVE("live", "تسجيل بث مباشر"),
    UPLOAD("upload", "فيديو مسجل");

    companion object {
        fun fromWire(value: String?): TeacherVideoOrigin =
            entries.firstOrNull { it.wireValue == value } ?: UPLOAD
    }
}

enum class TeacherVideoState(val wireValue: String, val labelAr: String) {
    PENDING_DECISION("pendingDecision", "بانتظار قرارك"),
    SAVED("saved", "محفوظ في الصفحة"),
    REMOVED("removed", "مُزال");

    companion object {
        fun fromWire(value: String?): TeacherVideoState =
            entries.firstOrNull { it.wireValue == value } ?: PENDING_DECISION
    }
}

data class TeacherVideoItem(
    val id: String,
    val teacherUid: String,
    val title: String,
    val description: String = "",
    val sourceUrl: String,
    val origin: String = TeacherVideoOrigin.UPLOAD.wireValue,
    val state: String = TeacherVideoState.SAVED.wireValue,
    val liveSessionId: String? = null,
    val levelId: String = "",
    val subjectId: String = "",
    val createdAtMillis: Long = 0L
)

enum class ReactionType(val wireValue: String, val labelAr: String) {
    LIKE("like", "إعجاب"),
    HEART("heart", "قلب"),
    USEFUL("useful", "مفيد"),
    QUESTION("question", "سؤال");

    companion object {
        fun fromWire(value: String?): ReactionType? =
            entries.firstOrNull { it.wireValue == value }
    }
}

data class ReactionSummary(
    val targetId: String,
    val counts: Map<ReactionType, Int> = emptyMap(),
    val userReaction: ReactionType? = null
)

data class CallItem(
    val id: String,
    val callerUid: String,
    val calleeUid: String,
    val mode: String = "audio",
    val status: String = "ended",
    val createdAtMillis: Long = 0L
)

data class ConversationSignals(
    val otherOnline: Boolean = false,
    val otherLastSeenMillis: Long? = null,
    val otherTyping: Boolean = false,
    val otherDeliveredAtMillis: Long? = null,
    val otherReadAtMillis: Long? = null
)

data class AcademyExerciseItem(
    val question: String = "",
    val answer: String = ""
)

data class AcademyLessonTranslation(
    val title: String = "",
    val explanation: String = "",
    val examples: List<String> = emptyList(),
    val exercises: List<AcademyExerciseItem> = emptyList(),
    val aiNotice: String = ""
)

data class AcademyLessonContent(
    val id: String = "",
    val level: String = "",
    val subject: String = "",
    val unit: String = "",
    val unitOrder: Int = 0,
    val order: Int = 0,
    val title: String = "",
    val objectives: List<String> = emptyList(),
    val explanation: String = "",
    val examples: List<String> = emptyList(),
    val exercises: List<AcademyExerciseItem> = emptyList(),
    val summary: String = "",
    val status: String = "draft",
    val visible: Boolean = false,
    val reviewed: Boolean = false,
    val source: String = "",
    val aiNotice: String = "",
    val reviewNotice: String = "",
    val languages: List<String> = emptyList(),
    val fr: AcademyLessonTranslation? = null
)

data class AcademyLessonCollection(
    val collection: String = "",
    val level: String = "",
    val levelOrder: Int = 0,
    val subjects: List<String> = emptyList(),
    val count: Int = 0,
    val note: String = "",
    val lessons: List<AcademyLessonContent> = emptyList(),
    val sourceOutline: String = ""
)

data class AcademyUnitGroup(
    val unitOrder: Int,
    val unitName: String,
    val lessons: List<AcademyLessonContent>,
    val subject: String = ""
)

data class AcademyLevelCollectionSummary(
    val collectionId: String,
    val levelName: String,
    val subjectName: String,
    val note: String,
    val units: List<AcademyUnitGroup>,
    val orderedLessons: List<AcademyLessonContent>,
    val totalLessons: Int,
    val levelOrder: Int = 0,
    val subjects: List<String> = emptyList()
)

