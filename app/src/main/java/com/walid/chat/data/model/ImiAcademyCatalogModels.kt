package com.walid.chat.data.model

enum class AcademyMainTab(val testTag: String) {
    COURS("academy_tab_cours"),
    LIVE("academy_tab_live"),
    VIDEO("academy_tab_video")
}

enum class CoursSectionTab(val testTag: String) {
    LECONS("cours_section_lecons"),
    EXERCICES("cours_section_exercices"),
    EXAMENS("cours_section_examens")
}

enum class PastExamCategory(val wireValue: String) {
    LOCAL("local"),
    REGIONAL("regional"),
    NATIONAL("national");

    companion object {
        fun fromWire(value: String?): PastExamCategory? =
            entries.firstOrNull { it.wireValue.equals(value?.trim(), ignoreCase = true) }
    }
}

enum class ImiLiveFlowState {
    IDLE,
    CHECK_PAGE,
    CREATE_PAGE,
    CHECK_TEACHER,
    WAITING,
    PREPARE,
    CONNECTING,
    LIVE,
    FINALIZING,
    AWAITING_CONSENT,
    SAVING,
    SAVE_FAILED,
    DISCARDING,
    ENDED,
    PUBLISHED
}

data class ImiLocalizedLabel(
    val ar: String,
    val fr: String
) {
    fun resolve(isRtl: Boolean): String = if (isRtl && ar.isNotBlank()) ar else fr.ifBlank { ar }
}

data class ImiAcademyLevel(
    val id: String,
    val label: ImiLocalizedLabel,
    val order: Int
)

data class ImiAcademyTrack(
    val id: String,
    val label: ImiLocalizedLabel,
    val order: Int,
    val levelId: String,
    val subjectIds: List<String>,
    val kind: String = "track"
) {
    val isResourceGroup: Boolean get() = kind == "resourceGroup"
}

data class ImiAcademySubject(
    val id: String,
    val label: ImiLocalizedLabel,
    val order: Int
)

data class ImiAcademyPath(
    val id: String,
    val levelId: String,
    val trackId: String,
    val subjectId: String,
    val lessonIds: List<String>,
    val exerciseIds: List<String>,
    val assignmentIds: List<String>,
    val pastExamIds: List<String>,
    val referenceIds: List<String>
)

data class ImiAcademyLessonExample(
    val title: String,
    val steps: List<String> = emptyList(),
    val answer: String = "",
    val statement: String = "",
    val solution: String = ""
)

data class ImiAcademyLesson(
    val id: String,
    val levelId: String,
    val subjectId: String,
    val trackIds: List<String>,
    val order: Int,
    val title: String,
    val lesson: String,
    val example: String?,
    val exerciseIds: List<String>,
    val objectives: List<String> = emptyList(),
    val prerequisites: List<String> = emptyList(),
    val introduction: String = "",
    val explanation: String = "",
    val definitionsRules: List<String> = emptyList(),
    val workedExamples: List<ImiAcademyLessonExample> = emptyList(),
    val diagramNote: String? = null,
    val commonMistakes: List<String> = emptyList(),
    val summary: String = ""
)

data class ImiAcademyExercise(
    val id: String,
    val lessonId: String,
    val order: Int,
    val question: String,
    val solution: String,
    val difficulty: Int = 1,
    val skillType: String = ""
)

data class ImiAcademyAssignmentTask(
    val order: Int,
    val title: String,
    val question: String,
    val solution: String,
    val points: Double,
    val lessonId: String?,
    val lessonIds: List<String> = emptyList()
)

data class ImiAcademyAssignment(
    val id: String,
    val levelId: String,
    val subjectId: String,
    val trackIds: List<String>,
    val order: Int,
    val title: String,
    val maxPoints: Int,
    val tasks: List<ImiAcademyAssignmentTask>,
    val semester: Int? = null
)

data class ImiAcademyPastExam(
    val id: String,
    val levelId: String,
    val subjectId: String,
    val trackIds: List<String>,
    val category: String,
    val year: Int,
    val format: String,
    val type: String,
    val title: String,
    val description: String,
    val url: String
)

data class ImiAcademyReference(
    val id: String,
    val levelId: String,
    val trackId: String,
    val subjectId: String,
    val languageTag: String,
    val url: String,
    val source: String
)

data class ImiAcademyCatalog(
    val schemaVersion: String,
    val curriculumCoverage: String,
    val reviewRequired: Boolean,
    val levels: List<ImiAcademyLevel>,
    val tracks: List<ImiAcademyTrack>,
    val subjects: List<ImiAcademySubject>,
    val paths: List<ImiAcademyPath>,
    val lessonsById: Map<String, ImiAcademyLesson>,
    val exercisesById: Map<String, ImiAcademyExercise>,
    val assignmentsById: Map<String, ImiAcademyAssignment>,
    val pastExamsById: Map<String, ImiAcademyPastExam>,
    val referencesById: Map<String, ImiAcademyReference>
) {
    val isEmpty: Boolean get() = levels.isEmpty() || paths.isEmpty()
}

data class ImiTeacherPageRecord(
    val teacherUid: String,
    val teacherName: String,
    val subjectId: String,
    val photoUrl: String? = null,
    val verified: Boolean = false
)

data class ImiLiveSessionRecord(
    val id: String,
    val title: String,
    val teacherUid: String,
    val teacherName: String,
    val teacherPhotoUrl: String? = null,
    val subjectId: String,
    val levelId: String,
    val trackId: String,
    val lessonId: String? = null,
    val status: String,
    val workflowState: String = "",
    val broadcastMode: String = "",
    val maxViewers: Int? = null,
    val consentState: String = "none",
    val consentExpiresAtMillis: Long? = null,
    val recordingAvailable: Boolean = false,
    val streamUrl: String = "",
    val viewerCount: Int? = null,
    val startedAtMillis: Long? = null,
    val endedAtMillis: Long? = null
)

data class ImiReplayVideoRecord(
    val id: String,
    val liveSessionId: String,
    val ownerUid: String,
    val teacherName: String,
    val teacherPhotoUrl: String? = null,
    val title: String,
    val subjectId: String,
    val levelId: String,
    val trackId: String,
    val lessonId: String? = null,
    val mediaUrl: String,
    val thumbnailUrl: String? = null,
    val durationSec: Int = 0,
    val origin: String,
    val state: String,
    val published: Boolean,
    val publishedAtMillis: Long = 0L,
    val viewsCount: Int = 0
)
