package com.walid.chat.data.repository

import android.content.Context
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.walid.chat.data.model.ImiAcademyAssignment
import com.walid.chat.data.model.ImiAcademyAssignmentTask
import com.walid.chat.data.model.ImiAcademyCatalog
import com.walid.chat.data.model.ImiAcademyExercise
import com.walid.chat.data.model.ImiAcademyLesson
import com.walid.chat.data.model.ImiAcademyLessonExample
import com.walid.chat.data.model.ImiAcademyLevel
import com.walid.chat.data.model.ImiAcademyPath
import com.walid.chat.data.model.ImiAcademyPastExam
import com.walid.chat.data.model.ImiAcademyReference
import com.walid.chat.data.model.ImiAcademySubject
import com.walid.chat.data.model.ImiAcademyTrack
import com.walid.chat.data.model.ImiLocalizedLabel
import com.walid.chat.data.model.ImiReplayVideoRecord
import com.walid.chat.data.model.PastExamCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Offline-first loader and pure query helpers for bundled `assets/academy/imi_academy_v1.json`.
 * Uses Gson (already bundled in APK) so it works identically on Android runtime and JVM/Robolectric tests.
 */
object ImiAcademyCatalogRepository {
    const val ASSET_PATH = "academy/imi_academy_v1.json"

    @Volatile
    private var cachedCatalog: ImiAcademyCatalog? = null

    suspend fun loadCatalog(context: Context): ImiAcademyCatalog {
        cachedCatalog?.let { return it }
        return withContext(Dispatchers.IO) {
            cachedCatalog?.let { return@withContext it }
            val json = context.applicationContext.assets.open(ASSET_PATH).bufferedReader(Charsets.UTF_8).use {
                it.readText()
            }
            val parsed = parseCatalogJson(json)
            cachedCatalog = parsed
            parsed
        }
    }

    internal fun clearCacheForTest() {
        cachedCatalog = null
    }

    fun parseCatalogJson(rawJson: String): ImiAcademyCatalog {
        val root = JsonParser.parseString(rawJson).asJsonObject
        val schemaVersion = root.str("schemaVersion")
        val scope = root.obj("scope")
        val coverage = scope?.str("curriculumCoverage").orEmpty().ifBlank { "partial" }
        val reviewRequired = scope?.bool("reviewRequired") ?: true
        val cours = root.obj("cours") ?: return ImiAcademyCatalog(
            schemaVersion = schemaVersion,
            curriculumCoverage = coverage,
            reviewRequired = reviewRequired,
            levels = emptyList(),
            tracks = emptyList(),
            subjects = emptyList(),
            paths = emptyList(),
            lessonsById = emptyMap(),
            exercisesById = emptyMap(),
            assignmentsById = emptyMap(),
            pastExamsById = emptyMap(),
            referencesById = emptyMap()
        )

        val levels = cours.arr("levels").map { el ->
            val o = el.asJsonObject
            ImiAcademyLevel(
                id = o.str("id"),
                label = o.localizedLabel("label"),
                order = o.intVal("order")
            )
        }.sortedBy { it.order }

        val tracks = cours.arr("tracks").map { el ->
            val o = el.asJsonObject
            ImiAcademyTrack(
                id = o.str("id"),
                label = o.localizedLabel("label"),
                order = o.intVal("order"),
                levelId = o.str("levelId"),
                subjectIds = o.strList("subjectIds"),
                kind = o.str("kind").ifBlank { "track" }
            )
        }.sortedBy { it.order }

        val subjects = cours.arr("subjects").map { el ->
            val o = el.asJsonObject
            ImiAcademySubject(
                id = o.str("id"),
                label = o.localizedLabel("label"),
                order = o.intVal("order")
            )
        }.sortedBy { it.order }

        val paths = cours.arr("paths").map { el ->
            val o = el.asJsonObject
            ImiAcademyPath(
                id = o.str("id"),
                levelId = o.str("levelId"),
                trackId = o.str("trackId"),
                subjectId = o.str("subjectId"),
                lessonIds = o.strList("lessonIds"),
                exerciseIds = o.strList("exerciseIds"),
                assignmentIds = o.strList("assignmentIds"),
                pastExamIds = o.strList("pastExamIds"),
                referenceIds = o.strList("referenceIds")
            )
        }

        val lessonsById = cours.arr("lessons").associate { el ->
            val o = el.asJsonObject
            val worked = o.arr("workedExamples").mapNotNull { wEl ->
                wEl.takeIf { it.isJsonObject }?.asJsonObject?.let { w ->
                    ImiAcademyLessonExample(
                        title = w.str("title"),
                        steps = w.strList("steps"),
                        answer = w.str("answer"),
                        statement = w.str("statement"),
                        solution = w.str("solution")
                    )
                }
            }
            val item = ImiAcademyLesson(
                id = o.str("id"),
                levelId = o.str("levelId"),
                subjectId = o.str("subjectId"),
                trackIds = o.strList("trackIds"),
                order = o.intVal("order"),
                title = o.str("title"),
                lesson = o.str("lesson"),
                example = o.optStr("example"),
                exerciseIds = o.strList("exerciseIds"),
                objectives = o.strList("objectives"),
                prerequisites = o.strList("prerequisites"),
                introduction = o.str("introduction"),
                explanation = o.str("explanation"),
                definitionsRules = o.strList("definitionsRules"),
                workedExamples = worked,
                diagramNote = o.optStr("diagramNote"),
                commonMistakes = o.strList("commonMistakes"),
                summary = o.str("summary")
            )
            item.id to item
        }

        val exercisesById = cours.arr("exercises").associate { el ->
            val o = el.asJsonObject
            val item = ImiAcademyExercise(
                id = o.str("id"),
                lessonId = o.str("lessonId"),
                order = o.intVal("order"),
                question = o.str("question"),
                solution = o.str("solution"),
                difficulty = o.intVal("difficulty", 1).coerceIn(1, 3),
                skillType = o.str("skillType")
            )
            item.id to item
        }

        val assignmentsById = cours.arr("assignments").associate { el ->
            val o = el.asJsonObject
            val tasks = o.arr("tasks").map { tEl ->
                val t = tEl.asJsonObject
                val primaryLessonId = t.optStr("lessonId")
                val extraLessonIds = t.strList("lessonIds").ifEmpty {
                    listOfNotNull(primaryLessonId)
                }
                ImiAcademyAssignmentTask(
                    order = t.intVal("order"),
                    title = t.str("title"),
                    question = t.str("question"),
                    solution = t.str("solution"),
                    points = t.doubleVal("points"),
                    lessonId = primaryLessonId,
                    lessonIds = extraLessonIds
                )
            }.sortedBy { it.order }
            val semesterVal = runCatching {
                o.get("semester")?.takeIf { !it.isJsonNull }?.asInt
            }.getOrNull()
            val item = ImiAcademyAssignment(
                id = o.str("id"),
                levelId = o.str("levelId"),
                subjectId = o.str("subjectId"),
                trackIds = o.strList("trackIds"),
                order = o.intVal("order"),
                title = o.str("title"),
                maxPoints = o.intVal("maxPoints", 20),
                tasks = tasks,
                semester = semesterVal
            )
            item.id to item
        }

        val pastExamsById = cours.arr("pastExams").associate { el ->
            val o = el.asJsonObject
            val item = ImiAcademyPastExam(
                id = o.str("id"),
                levelId = o.str("levelId"),
                subjectId = o.str("subjectId"),
                trackIds = o.strList("trackIds"),
                category = o.str("category"),
                year = o.intVal("year"),
                format = o.str("format"),
                type = o.str("type"),
                title = o.str("title"),
                description = o.str("description"),
                url = o.str("url")
            )
            item.id to item
        }

        val referencesById = cours.arr("references").associate { el ->
            val o = el.asJsonObject
            val item = ImiAcademyReference(
                id = o.str("id"),
                levelId = o.str("levelId"),
                trackId = o.str("trackId"),
                subjectId = o.str("subjectId"),
                languageTag = o.str("languageTag"),
                url = o.str("url"),
                source = o.str("source")
            )
            item.id to item
        }

        return ImiAcademyCatalog(
            schemaVersion = schemaVersion,
            curriculumCoverage = coverage,
            reviewRequired = reviewRequired,
            levels = levels,
            tracks = tracks,
            subjects = subjects,
            paths = paths,
            lessonsById = lessonsById,
            exercisesById = exercisesById,
            assignmentsById = assignmentsById,
            pastExamsById = pastExamsById,
            referencesById = referencesById
        )
    }

    fun tracksForLevel(catalog: ImiAcademyCatalog, levelId: String): List<ImiAcademyTrack> =
        catalog.tracks.filter { it.levelId == levelId }.sortedBy { it.order }

    fun subjectsForTrack(catalog: ImiAcademyCatalog, track: ImiAcademyTrack?): List<ImiAcademySubject> {
        if (track == null) return emptyList()
        val allowed = track.subjectIds.toSet()
        return catalog.subjects.filter { it.id in allowed }.sortedBy { it.order }
    }

    fun findPath(
        catalog: ImiAcademyCatalog,
        levelId: String?,
        trackId: String?,
        subjectId: String?
    ): ImiAcademyPath? {
        if (levelId.isNullOrBlank() || trackId.isNullOrBlank() || subjectId.isNullOrBlank()) return null
        return catalog.paths.firstOrNull {
            it.levelId == levelId && it.trackId == trackId && it.subjectId == subjectId
        }
    }

    fun lessonsForPath(catalog: ImiAcademyCatalog, path: ImiAcademyPath?): List<ImiAcademyLesson> =
        path?.lessonIds?.mapNotNull { catalog.lessonsById[it] }.orEmpty()

    fun exercisesForPath(catalog: ImiAcademyCatalog, path: ImiAcademyPath?): List<ImiAcademyExercise> =
        path?.exerciseIds?.mapNotNull { catalog.exercisesById[it] }.orEmpty()

    fun exercisesForLesson(
        catalog: ImiAcademyCatalog,
        path: ImiAcademyPath?,
        lessonId: String
    ): List<ImiAcademyExercise> = exercisesForPath(catalog, path).filter { it.lessonId == lessonId }

    fun assignmentsForPath(catalog: ImiAcademyCatalog, path: ImiAcademyPath?): List<ImiAcademyAssignment> =
        path?.assignmentIds?.mapNotNull { catalog.assignmentsById[it] }.orEmpty()

    fun pastExamsForPath(
        catalog: ImiAcademyCatalog,
        path: ImiAcademyPath?,
        category: PastExamCategory
    ): List<ImiAcademyPastExam> = path?.pastExamIds
        ?.mapNotNull { catalog.pastExamsById[it] }
        ?.filter { PastExamCategory.fromWire(it.category) == category }
        ?.sortedByDescending { it.year }
        .orEmpty()

    fun referencesForPath(catalog: ImiAcademyCatalog, path: ImiAcademyPath?): List<ImiAcademyReference> =
        path?.referenceIds?.mapNotNull { catalog.referencesById[it] }.orEmpty()

    /**
     * Strict replay filter for the Vidéo tab and Teacher Page published replays.
     * Excludes legacy `origin == "upload"` without deleting them.
     */
    fun filterPublishedLiveReplays(records: List<ImiReplayVideoRecord>): List<ImiReplayVideoRecord> {
        val seenSessions = HashSet<String>()
        return records
            .filter { r ->
                r.origin == "live_replay" &&
                    r.state == "saved" &&
                    r.published &&
                    r.liveSessionId.isNotBlank() &&
                    r.ownerUid.isNotBlank()
            }
            .sortedByDescending { it.publishedAtMillis }
            .filter { r -> seenSessions.add(r.liveSessionId) }
    }

    private fun JsonObject.obj(key: String): JsonObject? =
        get(key)?.takeIf { it.isJsonObject }?.asJsonObject

    private fun JsonObject.arr(key: String): List<JsonElement> =
        get(key)?.takeIf { it.isJsonArray }?.asJsonArray?.toList().orEmpty()

    private fun JsonObject.str(key: String): String =
        get(key)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString.orEmpty()

    private fun JsonObject.optStr(key: String): String? =
        get(key)?.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }

    private fun JsonObject.intVal(key: String, default: Int = 0): Int =
        runCatching { get(key)?.takeIf { !it.isJsonNull }?.asInt }.getOrNull() ?: default

    private fun JsonObject.doubleVal(key: String, default: Double = 0.0): Double =
        runCatching { get(key)?.takeIf { !it.isJsonNull }?.asDouble }.getOrNull() ?: default

    private fun JsonObject.bool(key: String): Boolean? =
        runCatching { get(key)?.takeIf { !it.isJsonNull }?.asBoolean }.getOrNull()

    private fun JsonObject.strList(key: String): List<String> =
        arr(key).mapNotNull { it.takeIf { !it.isJsonNull && it.isJsonPrimitive }?.asString }

    private fun JsonObject.localizedLabel(key: String): ImiLocalizedLabel {
        val labelObj = obj(key) ?: return ImiLocalizedLabel(ar = "", fr = "")
        return ImiLocalizedLabel(ar = labelObj.str("ar"), fr = labelObj.str("fr"))
    }
}
