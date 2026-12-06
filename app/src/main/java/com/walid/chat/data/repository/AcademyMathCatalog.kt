package com.walid.chat.data.repository

import android.content.Context
import com.google.gson.Gson
import com.walid.chat.core.ProfileSearchMatcher
import com.walid.chat.data.model.AcademyLessonCollection
import com.walid.chat.data.model.AcademyLessonContent
import com.walid.chat.data.model.AcademyLevelCollectionSummary
import com.walid.chat.data.model.AcademyUnitGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Loads, deduplicates, orders by educational level, and searches bundled Academy
 * curriculum collections (`level-1ac` through `level-2bac`) from `app/src/main/assets/academy/`.
 */
object AcademyMathCatalog {
    private val gson = Gson()
    private val assetFiles = listOf(
        "academy/level-1ac.json",
        "academy/level-2ac.json",
        "academy/level-3ac.json",
        "academy/level-tc.json",
        "academy/level-1bac.json",
        "academy/level-2bac.json"
    )

    private val subjectOrderMap = mapOf(
        "الرياضيات" to 1,
        "الفيزياء والكيمياء" to 2,
        "علوم الحياة والأرض" to 3,
        "اللغة العربية" to 4,
        "اللغة الفرنسية" to 5,
        "اللغة الإنجليزية" to 6
    )

    @Volatile
    private var cachedCatalog: List<AcademyLevelCollectionSummary>? = null

    suspend fun loadCatalog(context: Context): List<AcademyLevelCollectionSummary> {
        cachedCatalog?.let { return it }
        return withContext(Dispatchers.IO) {
            cachedCatalog?.let { return@withContext it }
            val globalSeenIds = HashSet<String>()
            val globalSeenTopics = HashSet<String>()
            val loaded = assetFiles.mapNotNull { assetPath ->
                runCatching {
                    context.assets.open(assetPath).bufferedReader(Charsets.UTF_8).use { reader ->
                        parseCollectionJson(reader.readText(), globalSeenIds, globalSeenTopics)
                    }
                }.getOrNull()
            }.sortedWith(compareBy<AcademyLevelCollectionSummary> { it.levelOrder }.thenBy { it.collectionId })

            if (loaded.isNotEmpty()) {
                cachedCatalog = loaded
            }
            loaded
        }
    }

    internal fun parseCollectionJson(
        rawJson: String,
        seenIds: MutableSet<String> = HashSet(),
        seenTopics: MutableSet<String> = HashSet()
    ): AcademyLevelCollectionSummary? {
        if (rawJson.isBlank()) return null
        val parsed = runCatching {
            gson.fromJson(rawJson, AcademyLessonCollection::class.java)
        }.getOrNull() ?: return null

        val rawCollectionId = parsed.collection.trim()
        val dedupedLessons = ArrayList<AcademyLessonContent>(parsed.lessons.size)
        for (lesson in parsed.lessons) {
            val cleanId = lesson.id.trim()
            val cleanTitle = lesson.title.trim()
            if (cleanId.isBlank() || cleanTitle.isBlank()) continue
            val normSubject = ProfileSearchMatcher.normalizeForSearch(lesson.subject)
            val normTitle = ProfileSearchMatcher.normalizeForSearch(cleanTitle)
            val topicKey = "${rawCollectionId.lowercase()}|$normSubject|$normTitle"
            if (!seenIds.add(cleanId) || !seenTopics.add(topicKey)) continue
            dedupedLessons.add(lesson.copy(id = cleanId, title = cleanTitle))
        }

        val cleanLessons = dedupedLessons.sortedWith(
            compareBy<AcademyLessonContent> { subjectOrder(it.subject) }
                .thenBy { it.unitOrder }
                .thenBy { it.order }
                .thenBy { it.title }
        )
        if (cleanLessons.isEmpty()) return null

        val first = cleanLessons.first()
        val resolvedLevelName = parsed.level.ifBlank { first.level }
        val resolvedCollectionId = rawCollectionId.ifBlank { resolvedLevelName }
        val resolvedLevelOrder = if (parsed.levelOrder > 0) parsed.levelOrder else inferLevelOrder(resolvedCollectionId, resolvedLevelName)

        val subjectList = if (parsed.subjects.isNotEmpty()) {
            parsed.subjects.filter { s -> cleanLessons.any { it.subject == s } }
                .ifEmpty { cleanLessons.map { it.subject }.distinct() }
        } else {
            cleanLessons.map { it.subject }.distinct()
        }.sortedBy { subjectOrder(it) }

        val unitBuckets = LinkedHashMap<Triple<Int, String, String>, MutableList<AcademyLessonContent>>()
        for (lesson in cleanLessons) {
            val subj = lesson.subject.trim()
            val uName = lesson.unit.trim().ifBlank { lesson.title }
            val key = Triple(subjectOrder(subj), subj, "${lesson.unitOrder}|$uName")
            unitBuckets.getOrPut(key) { ArrayList() }.add(lesson)
        }

        val units = unitBuckets.values.map { unitLessons ->
            val head = unitLessons.first()
            AcademyUnitGroup(
                unitOrder = head.unitOrder,
                unitName = head.unit.trim().ifBlank { head.title },
                lessons = unitLessons,
                subject = head.subject.trim()
            )
        }

        return AcademyLevelCollectionSummary(
            collectionId = resolvedCollectionId,
            levelName = resolvedLevelName,
            subjectName = if (subjectList.size == 1) subjectList.first() else subjectList.joinToString(" • "),
            note = parsed.note,
            units = units,
            orderedLessons = cleanLessons,
            totalLessons = cleanLessons.size,
            levelOrder = resolvedLevelOrder,
            subjects = subjectList
        )
    }

    fun subjectOrder(subject: String): Int = subjectOrderMap[subject.trim()] ?: 99

    private fun inferLevelOrder(collectionId: String, levelName: String): Int {
        val key = "$collectionId $levelName".lowercase()
        return when {
            key.contains("1ac") || key.contains("الأولى إعدادي") -> 1
            key.contains("2ac") || key.contains("الثانية إعدادي") -> 2
            key.contains("3ac") || key.contains("الثالثة إعدادي") -> 3
            key.contains("tc") || key.contains("الجذع المشترك") -> 4
            key.contains("1bac") || key.contains("الأولى بكالوريا") -> 5
            key.contains("2bac") || key.contains("الثانية بكالوريا") -> 6
            else -> 99
        }
    }

    fun findCollection(
        catalog: List<AcademyLevelCollectionSummary>,
        collectionId: String
    ): AcademyLevelCollectionSummary? = catalog.firstOrNull { it.collectionId == collectionId }

    fun findLesson(
        catalog: List<AcademyLevelCollectionSummary>,
        collectionId: String,
        lessonId: String
    ): AcademyLessonContent? =
        findCollection(catalog, collectionId)?.orderedLessons?.firstOrNull { it.id == lessonId }

    fun searchAcrossCatalog(
        catalog: List<AcademyLevelCollectionSummary>,
        query: String
    ): List<Pair<AcademyLevelCollectionSummary, AcademyLessonContent>> {
        val normQuery = ProfileSearchMatcher.normalizeForSearch(query)
        if (normQuery.isBlank()) return emptyList()
        val tokens = normQuery.split(" ").filter { it.isNotBlank() }
        return catalog.flatMap { collection ->
            collection.orderedLessons.mapNotNull { lesson ->
                val frText = lesson.fr?.let { "${it.title} ${it.explanation}" }.orEmpty()
                val haystack = ProfileSearchMatcher.normalizeForSearch(
                    "${collection.levelName} ${lesson.subject} ${lesson.unit} ${lesson.title} ${lesson.explanation} ${lesson.summary} $frText"
                )
                val matches = tokens.all { token -> haystack.contains(token) }
                if (matches) collection to lesson else null
            }
        }
    }

    fun filterUnits(
        collection: AcademyLevelCollectionSummary,
        query: String,
        subjectFilter: String? = null
    ): List<AcademyUnitGroup> {
        val subjectScoped = if (subjectFilter.isNullOrBlank()) {
            collection.units
        } else {
            collection.units.filter { it.subject == subjectFilter }
        }
        val normQuery = ProfileSearchMatcher.normalizeForSearch(query)
        if (normQuery.isBlank()) return subjectScoped
        val tokens = normQuery.split(" ").filter { it.isNotBlank() }
        return subjectScoped.mapNotNull { unit ->
            val unitText = ProfileSearchMatcher.normalizeForSearch("${unit.subject} ${unit.unitName}")
            val unitMatches = tokens.all { unitText.contains(it) }
            if (unitMatches) {
                unit
            } else {
                val filteredLessons = unit.lessons.filter { lesson ->
                    val frText = lesson.fr?.let { "${it.title} ${it.explanation}" }.orEmpty()
                    val haystack = ProfileSearchMatcher.normalizeForSearch(
                        "${unit.subject} ${unit.unitName} ${lesson.title} ${lesson.explanation} ${lesson.summary} $frText"
                    )
                    tokens.all { haystack.contains(it) }
                }
                if (filteredLessons.isNotEmpty()) unit.copy(lessons = filteredLessons) else null
            }
        }
    }
}
