package com.walid.chat.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import com.walid.chat.data.model.CurriculumNode
import com.walid.chat.data.repository.PreviewAcademySession
import com.walid.chat.data.repository.PreviewUserMode
import com.walid.chat.ui.theme.IMITheme

private val previewHigh = CurriculumNode(
    id = "high",
    parentId = null,
    type = "level",
    nameAr = "التعليم الثانوي التأهيلي",
    nameFr = "Enseignement qualifiant",
    order = 3,
    status = "published"
)

private val previewTrack = CurriculumNode(
    id = "high-exp",
    parentId = "high",
    type = "track",
    nameAr = "مسلك العلوم التجريبية",
    nameFr = "Sciences expérimentales",
    order = 1,
    status = "published"
)

private val previewSubject = CurriculumNode(
    id = "high-exp-math",
    parentId = "high-exp",
    type = "subject",
    nameAr = "الرياضيات",
    nameFr = "Mathématiques",
    order = 1,
    status = "published"
)

@Preview(name = "1 - المستويات", showBackground = true, locale = "ar")
@Composable
private fun AcademyScreen1LevelsPreview() {
    val session = remember { PreviewAcademySession(PreviewUserMode.WITH_TEACHER_PAGE) }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        IMITheme {
            AcademyScreen(
                repositories = session.repositories(),
                currentUid = PreviewUserMode.WITH_TEACHER_PAGE.uid,
                initialRoute = AcademyRoute.Levels
            )
        }
    }
}

@Preview(name = "2 - التخصصات والمواد", showBackground = true, locale = "ar")
@Composable
private fun AcademyScreen2TracksPreview() {
    val session = remember { PreviewAcademySession(PreviewUserMode.NEW_USER) }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        IMITheme {
            AcademyScreen(
                repositories = session.repositories(),
                currentUid = PreviewUserMode.NEW_USER.uid,
                initialRoute = AcademyRoute.LevelChildren(listOf(previewHigh))
            )
        }
    }
}

@Preview(name = "3 - الدروس وقيد الإعداد", showBackground = true, locale = "ar")
@Composable
private fun AcademyScreen3LessonsPreview() {
    val session = remember { PreviewAcademySession(PreviewUserMode.NEW_USER) }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        IMITheme {
            AcademyScreen(
                repositories = session.repositories(),
                currentUid = PreviewUserMode.NEW_USER.uid,
                initialRoute = AcademyRoute.LessonPreparing(
                    nodePath = listOf(previewHigh, previewTrack, previewSubject),
                    lessonTitle = "النهايات والاتصال"
                )
            )
        }
    }
}

@Preview(name = "4 - استوديو البث المباشر", showBackground = true, locale = "ar")
@Composable
private fun AcademyScreen4LiveStudioPreview() {
    val session = remember { PreviewAcademySession(PreviewUserMode.WITH_TEACHER_PAGE) }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        IMITheme {
            AcademyScreen(
                repositories = session.repositories(),
                currentUid = PreviewUserMode.WITH_TEACHER_PAGE.uid,
                initialRoute = AcademyRoute.TeacherLiveStudio
            )
        }
    }
}

@Preview(name = "5 - صفحة الأستاذ", showBackground = true, locale = "ar")
@Composable
private fun AcademyScreen5TeacherProfilePreview() {
    val session = remember { PreviewAcademySession(PreviewUserMode.NEW_USER) }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        IMITheme {
            AcademyScreen(
                repositories = session.repositories(),
                currentUid = PreviewUserMode.NEW_USER.uid,
                initialRoute = AcademyRoute.TeacherProfile("preview-teacher-1")
            )
        }
    }
}
