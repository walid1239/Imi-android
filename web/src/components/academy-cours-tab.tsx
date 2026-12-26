'use client';

import { useMemo, useState } from 'react';
import {
  AcademyCatalog,
  AcademyLesson,
  AcademyPath,
  assignmentsForPath,
  CoursSectionTab,
  exercisesForPath,
  findPath,
  isSafeHttpsUrl,
  lessonsForPath,
  pastExamsForPath,
  referencesForPath,
  subjectsForTrack,
  tracksForLevel,
} from '@/lib/academy/catalog';
import { AcademyUiStrings } from '@/lib/academy/i18n';

interface Props {
  catalog: AcademyCatalog;
  ui: AcademyUiStrings;
  isRtl: boolean;
  selectedLevelId: string;
  selectedTrackId: string;
  selectedSubjectId: string;
  selectedSection: CoursSectionTab;
  exerciseLessonFilterId: string | null;
  onSelectLevel: (id: string) => void;
  onSelectTrack: (id: string) => void;
  onSelectSubject: (id: string) => void;
  onSelectSection: (section: CoursSectionTab) => void;
  onSetExerciseLessonFilter: (lessonId: string | null) => void;
}

export default function AcademyCoursTab({
  catalog,
  ui,
  isRtl,
  selectedLevelId,
  selectedTrackId,
  selectedSubjectId,
  selectedSection,
  exerciseLessonFilterId,
  onSelectLevel,
  onSelectTrack,
  onSelectSubject,
  onSelectSection,
  onSetExerciseLessonFilter,
}: Props) {
  const [openLessonId, setOpenLessonId] = useState<string | null>(null);
  const [shownExerciseIds, setShownExerciseIds] = useState<Record<string, boolean>>({});
  const [shownTaskKeys, setShownTaskKeys] = useState<Record<string, boolean>>({});
  const [linkError, setLinkError] = useState<string | null>(null);

  const tracks = useMemo(() => tracksForLevel(catalog, selectedLevelId), [catalog, selectedLevelId]);
  const selectedTrack = useMemo(
    () => tracks.find(t => t.id === selectedTrackId) ?? tracks[0] ?? null,
    [tracks, selectedTrackId],
  );
  const subjects = useMemo(() => subjectsForTrack(catalog, selectedTrack), [catalog, selectedTrack]);
  const selectedSubject = useMemo(
    () => subjects.find(s => s.id === selectedSubjectId) ?? subjects[0] ?? null,
    [subjects, selectedSubjectId],
  );
  const path: AcademyPath | null = useMemo(
    () => findPath(catalog, selectedLevelId, selectedTrack?.id ?? '', selectedSubject?.id ?? ''),
    [catalog, selectedLevelId, selectedTrack, selectedSubject],
  );

  const lessons = useMemo(() => lessonsForPath(catalog, path), [catalog, path]);
  const exercises = useMemo(() => exercisesForPath(catalog, path), [catalog, path]);
  const assignments = useMemo(() => assignmentsForPath(catalog, path), [catalog, path]);
  const localExams = useMemo(() => pastExamsForPath(catalog, path, 'local'), [catalog, path]);
  const regionalExams = useMemo(() => pastExamsForPath(catalog, path, 'regional'), [catalog, path]);
  const nationalExams = useMemo(() => pastExamsForPath(catalog, path, 'national'), [catalog, path]);
  const references = useMemo(() => referencesForPath(catalog, path), [catalog, path]);

  const activeLesson: AcademyLesson | null = openLessonId ? catalog.lessonsById.get(openLessonId) ?? null : null;

  function openExternal(url: string) {
    if (!isSafeHttpsUrl(url)) {
      setLinkError(ui.openLinkError);
      return;
    }
    setLinkError(null);
    window.open(url, '_blank', 'noopener,noreferrer');
  }

  if (activeLesson) {
    const solved = activeLesson.exerciseIds
      .map(id => catalog.exercisesById.get(id))
      .find(ex => ex?.lessonId === activeLesson.id && ex.question && ex.solution);
    const exampleText = activeLesson.example?.trim() || (solved ? [solved.question, solved.solution].join('\n') : '');
    const idx = lessons.findIndex(l => l.id === activeLesson.id);
    const prev = idx > 0 ? lessons[idx - 1] : null;
    const next = idx >= 0 && idx < lessons.length - 1 ? lessons[idx + 1] : null;

    return (
      <div className="space-y-4" data-testid="cours-lesson-reader">
        <div className="flex items-center gap-3">
          <button
            type="button"
            onClick={() => setOpenLessonId(null)}
            className="min-h-12 rounded-xl border border-white/15 px-4 py-2 text-sm font-semibold text-blue-300 hover:bg-white/5"
            data-testid="cours-lesson-back"
          >
            {ui.backLabel}
          </button>
          <span className="text-xs font-bold text-teal-300">
            {activeLesson.levelId} • {activeLesson.subjectId} • #{activeLesson.order}
          </span>
        </div>

        <article className="space-y-4 rounded-2xl border border-white/10 bg-slate-900/70 p-5 sm:p-6">
          <h2 className="text-xl font-black text-white sm:text-2xl">{activeLesson.title}</h2>

          {activeLesson.objectives && activeLesson.objectives.length > 0 ? (
            <section className="rounded-xl border border-teal-400/25 bg-teal-500/5 p-3.5" data-testid="lesson-objectives">
              <h3 className="mb-1.5 text-xs font-bold text-teal-300">{ui.lessonObjectives}</h3>
              <ul className="list-disc space-y-1 ps-5 text-xs leading-6 text-slate-200">
                {activeLesson.objectives.map((item, i) => (
                  <li key={i}>{item}</li>
                ))}
              </ul>
            </section>
          ) : null}

          {activeLesson.prerequisites && activeLesson.prerequisites.length > 0 ? (
            <section className="rounded-xl border border-white/10 bg-white/[.03] p-3.5" data-testid="lesson-prerequisites">
              <h3 className="mb-1.5 text-xs font-bold text-slate-300">{ui.lessonPrerequisites}</h3>
              <ul className="list-disc space-y-1 ps-5 text-xs leading-6 text-slate-300">
                {activeLesson.prerequisites.map((item, i) => (
                  <li key={i}>{item}</li>
                ))}
              </ul>
            </section>
          ) : null}

          {activeLesson.introduction ? (
            <section className="space-y-1" data-testid="lesson-intro">
              <h3 className="text-xs font-bold text-blue-300">{ui.lessonIntro}</h3>
              <p className="whitespace-pre-wrap text-sm leading-7 text-slate-200">{activeLesson.introduction}</p>
            </section>
          ) : null}

          <section className="space-y-1" data-testid="lesson-explanation">
            <h3 className="text-xs font-bold text-blue-300">{ui.lessonExplanation}</h3>
            <p className="whitespace-pre-wrap text-sm leading-7 text-slate-100">
              {activeLesson.explanation || activeLesson.lesson}
            </p>
          </section>

          {activeLesson.definitionsRules && activeLesson.definitionsRules.length > 0 ? (
            <section className="rounded-xl border border-violet-400/25 bg-violet-500/5 p-3.5" data-testid="lesson-definitions">
              <h3 className="mb-1.5 text-xs font-bold text-violet-300">{ui.lessonDefinitions}</h3>
              <ul className="list-disc space-y-1 ps-5 text-xs leading-6 text-slate-200">
                {activeLesson.definitionsRules.map((item, i) => (
                  <li key={i}>{item}</li>
                ))}
              </ul>
            </section>
          ) : null}

          {activeLesson.workedExamples && activeLesson.workedExamples.length > 0 ? (
            <section className="space-y-2" data-testid="lesson-worked-examples">
              <h3 className="text-xs font-bold text-blue-300">{ui.lessonWorkedExamples}</h3>
              {activeLesson.workedExamples.map((ex, i) => (
                <div key={i} className="space-y-2 rounded-xl border border-blue-400/30 bg-blue-500/10 p-4">
                  <p className="text-xs font-bold text-blue-200">{ex.title}</p>
                  {ex.statement ? <p className="text-xs leading-6 text-slate-200">{ex.statement}</p> : null}
                  {ex.steps && ex.steps.length > 0 ? (
                    <ol className="list-decimal space-y-1 ps-5 text-xs leading-6 text-slate-200">
                      {ex.steps.map((st, sIdx) => (
                        <li key={sIdx}>{st}</li>
                      ))}
                    </ol>
                  ) : null}
                  {ex.answer || ex.solution ? (
                    <p className="rounded-lg bg-emerald-500/10 p-2.5 text-xs leading-6 text-emerald-100">
                      {ex.answer || ex.solution}
                    </p>
                  ) : null}
                </div>
              ))}
            </section>
          ) : exampleText ? (
            <div data-testid="lesson-worked-examples" className="rounded-xl border border-blue-400/30 bg-blue-500/10 p-4">
              <p className="mb-1 text-xs font-bold text-blue-300">{ui.lessonExample}</p>
              <p className="whitespace-pre-wrap text-sm leading-6 text-slate-100">{exampleText}</p>
            </div>
          ) : null}

          {activeLesson.diagramNote ? (
            <section className="rounded-xl border border-amber-400/25 bg-amber-500/5 p-3.5" data-testid="lesson-diagram-note">
              <h3 className="mb-1 text-xs font-bold text-amber-300">{ui.lessonDiagramNote}</h3>
              <p className="whitespace-pre-wrap text-xs leading-6 text-slate-200">{activeLesson.diagramNote}</p>
            </section>
          ) : null}

          {activeLesson.commonMistakes && activeLesson.commonMistakes.length > 0 ? (
            <section className="rounded-xl border border-rose-400/25 bg-rose-500/5 p-3.5" data-testid="lesson-common-mistakes">
              <h3 className="mb-1.5 text-xs font-bold text-rose-300">{ui.lessonCommonMistakes}</h3>
              <ul className="list-disc space-y-1 ps-5 text-xs leading-6 text-slate-200">
                {activeLesson.commonMistakes.map((item, i) => (
                  <li key={i}>{item}</li>
                ))}
              </ul>
            </section>
          ) : null}

          {activeLesson.summary ? (
            <section className="rounded-xl border border-emerald-400/25 bg-emerald-500/5 p-3.5" data-testid="lesson-summary">
              <h3 className="mb-1 text-xs font-bold text-emerald-300">{ui.lessonSummary}</h3>
              <p className="whitespace-pre-wrap text-xs leading-6 text-slate-200">{activeLesson.summary}</p>
            </section>
          ) : null}
        </article>

        <button
          type="button"
          onClick={() => {
            onSetExerciseLessonFilter(activeLesson.id);
            onSelectSection('exercices');
            setOpenLessonId(null);
          }}
          className="min-h-12 w-full rounded-xl bg-blue-600 px-4 py-3 text-sm font-bold text-white hover:bg-blue-500"
          data-testid="cours-lesson-exercises-btn"
        >
          {ui.lessonExercisesBtn} ({activeLesson.exerciseIds.length})
        </button>

        <div className="grid grid-cols-2 gap-3">
          <button
            type="button"
            disabled={!prev}
            onClick={() => prev && setOpenLessonId(prev.id)}
            className="min-h-12 rounded-xl border border-white/15 px-4 py-2 text-sm font-semibold text-slate-200 disabled:opacity-40"
          >
            {ui.previousLesson}
          </button>
          <button
            type="button"
            disabled={!next}
            onClick={() => next && setOpenLessonId(next.id)}
            className="min-h-12 rounded-xl border border-white/15 px-4 py-2 text-sm font-semibold text-slate-200 disabled:opacity-40"
          >
            {ui.nextLesson}
          </button>
        </div>
      </div>
    );
  }

  const filteredExercises = exerciseLessonFilterId
    ? exercises.filter(ex => ex.lessonId === exerciseLessonFilterId)
    : exercises;

  const groupedExercises = new Map<string, typeof exercises>();
  for (const ex of filteredExercises) {
    const arr = groupedExercises.get(ex.lessonId) ?? [];
    arr.push(ex);
    groupedExercises.set(ex.lessonId, arr);
  }

  const hasAnyExam =
    assignments.length > 0 || localExams.length > 0 || regionalExams.length > 0 || nationalExams.length > 0;

  return (
    <div className="space-y-5" data-testid="academy-cours-tab">
      <div className="rounded-xl border border-teal-400/25 bg-teal-500/5 px-4 py-3 text-xs leading-6 text-slate-300">
        {ui.coverageNotice}
      </div>

      {/* Level selector */}
      <div className="space-y-2">
        <p className="text-xs font-bold text-slate-300">{ui.labelLevel}</p>
        <div className="flex flex-wrap gap-2">
          {catalog.levels.map(lvl => (
            <button
              key={lvl.id}
              type="button"
              onClick={() => {
                setOpenLessonId(null);
                onSelectLevel(lvl.id);
              }}
              className={`min-h-11 rounded-xl border px-4 py-2 text-xs font-bold ${
                lvl.id === selectedLevelId
                  ? 'border-blue-400 bg-blue-600/25 text-blue-200'
                  : 'border-white/10 bg-white/5 text-slate-300 hover:border-white/25'
              }`}
              data-testid={`cours-level-${lvl.id}`}
            >
              {lvl.id}
            </button>
          ))}
        </div>
      </div>

      {/* Track selector (auto-selected when 1 track exists) */}
      {tracks.length > 1 ? (
        <div className="space-y-2">
          <p className="text-xs font-bold text-slate-300">{ui.labelTrack}</p>
          <div className="flex flex-wrap gap-2">
            {tracks.map(tr => (
              <button
                key={tr.id}
                type="button"
                onClick={() => {
                  setOpenLessonId(null);
                  onSelectTrack(tr.id);
                }}
                className={`min-h-11 rounded-xl border px-3 py-2 text-xs font-medium ${
                  tr.id === selectedTrack?.id
                    ? 'border-blue-400 bg-blue-600/25 text-blue-200'
                    : 'border-white/10 bg-white/5 text-slate-300 hover:border-white/25'
                }`}
                data-testid={`cours-track-${tr.id}`}
              >
                {(isRtl ? tr.label.ar : tr.label.fr) || tr.id}
                {tr.kind === 'resourceGroup' ? ` • ${ui.partialResourcesBadge}` : ''}
              </button>
            ))}
          </div>
        </div>
      ) : null}

      {/* Subject selector */}
      <div className="space-y-2">
        <p className="text-xs font-bold text-slate-300">{ui.labelSubject}</p>
        <div className="flex flex-wrap gap-2">
          {subjects.map(subj => (
            <button
              key={subj.id}
              type="button"
              onClick={() => {
                setOpenLessonId(null);
                onSelectSubject(subj.id);
              }}
              className={`min-h-11 rounded-xl border px-3 py-2 text-xs font-semibold ${
                subj.id === selectedSubject?.id
                  ? 'border-blue-400 bg-blue-600/25 text-blue-200'
                  : 'border-white/10 bg-white/5 text-slate-300 hover:border-white/25'
              }`}
              data-testid={`cours-subject-${subj.id}`}
            >
              {subj.id} • {isRtl ? subj.label.ar : subj.label.fr}
            </button>
          ))}
        </div>
      </div>

      {/* 3 Sections only: Leçons | Exercices | Examens */}
      <div className="grid grid-cols-3 gap-2" data-testid="cours-sections-bar">
        {(
          [
            ['lecons', ui.sectionLecons, lessons.length],
            ['exercices', ui.sectionExercices, exercises.length],
            [
              'examens',
              ui.sectionExamens,
              assignments.length + localExams.length + regionalExams.length + nationalExams.length,
            ],
          ] as Array<[CoursSectionTab, string, number]>
        ).map(([key, label, count]) => (
          <button
            key={key}
            type="button"
            onClick={() => onSelectSection(key)}
            className={`min-h-12 truncate rounded-xl border px-2 py-2 text-xs font-bold sm:text-sm ${
              selectedSection === key
                ? 'border-blue-400 bg-blue-600/20 text-blue-200'
                : 'border-white/10 bg-white/5 text-slate-300'
            }`}
            data-testid={`cours-section-${key}`}
          >
            {label} ({count})
          </button>
        ))}
      </div>

      {linkError ? (
        <div className="rounded-xl border border-rose-400/40 bg-rose-500/10 p-3 text-xs text-rose-200">{linkError}</div>
      ) : null}

      {selectedSection === 'lecons' ? (
        lessons.length === 0 ? (
          <div className="rounded-2xl border border-white/10 bg-white/[.03] p-6 text-center text-sm text-slate-400">
            {ui.emptyCategory}
          </div>
        ) : (
          <div className="space-y-2">
            {lessons.map(lesson => (
              <button
                key={lesson.id}
                type="button"
                onClick={() => setOpenLessonId(lesson.id)}
                className="flex min-h-16 w-full items-center gap-3 rounded-2xl border border-white/10 bg-slate-900/60 p-4 text-start hover:border-blue-400/50"
                data-testid={`cours-lesson-card-${lesson.id}`}
              >
                <span className="grid h-9 w-9 shrink-0 place-items-center rounded-xl bg-blue-500/20 text-sm font-black text-blue-300">
                  {lesson.order}
                </span>
                <div className="min-w-0 flex-1">
                  <p className="truncate text-sm font-bold text-white">{lesson.title}</p>
                  <p className="text-xs text-teal-300">
                    {lesson.exerciseIds.length} {ui.sectionExercices}
                  </p>
                </div>
              </button>
            ))}
          </div>
        )
      ) : null}

      {selectedSection === 'exercices' ? (
        <div className="space-y-4">
          {exerciseLessonFilterId ? (
            <div className="flex items-center justify-between rounded-xl border border-blue-400/25 bg-blue-500/10 px-4 py-2 text-xs">
              <span className="font-bold text-blue-200">
                {catalog.lessonsById.get(exerciseLessonFilterId)?.title ?? exerciseLessonFilterId}
              </span>
              <button
                type="button"
                onClick={() => onSetExerciseLessonFilter(null)}
                className="font-bold text-teal-300 underline"
              >
                {ui.allLessonsFilter}
              </button>
            </div>
          ) : null}
          {filteredExercises.length === 0 ? (
            <div className="rounded-2xl border border-white/10 bg-white/[.03] p-6 text-center text-sm text-slate-400">
              {ui.emptyCategory}
            </div>
          ) : (
            Array.from(groupedExercises.entries()).map(([lessonId, exList]) => (
              <div key={lessonId} className="space-y-2">
                <h3 className="text-sm font-bold text-violet-300">
                  {catalog.lessonsById.get(lessonId)?.title ?? lessonId}
                </h3>
                {exList.map(ex => {
                  const shown = Boolean(shownExerciseIds[ex.id]);
                  return (
                    <div
                      key={ex.id}
                      className="space-y-2 rounded-2xl border border-white/10 bg-slate-900/60 p-4"
                      data-testid={`cours-exercise-${ex.id}`}
                    >
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <p className="text-xs font-bold text-blue-300">
                          {ui.sectionExercices} {ex.order}
                        </p>
                        <div className="flex flex-wrap gap-1.5 text-[11px]">
                          {typeof ex.difficulty === 'number' ? (
                            <span className="rounded-lg bg-amber-500/15 px-2 py-0.5 font-semibold text-amber-200">
                              {ui.difficultyLabel} {ex.difficulty}/3
                            </span>
                          ) : null}
                          {ex.skillType ? (
                            <span className="rounded-lg bg-violet-500/15 px-2 py-0.5 font-semibold text-violet-200">
                              {ex.skillType}
                            </span>
                          ) : null}
                        </div>
                      </div>
                      <p className="whitespace-pre-wrap text-sm leading-6 text-slate-100">{ex.question}</p>
                      <button
                        type="button"
                        onClick={() => setShownExerciseIds(prev => ({ ...prev, [ex.id]: !shown }))}
                        className="min-h-11 rounded-xl border border-blue-400/35 px-4 py-2 text-xs font-bold text-blue-200 hover:bg-blue-500/10"
                        data-testid={`cours-exercise-toggle-${ex.id}`}
                      >
                        {shown ? ui.hideCorrection : ui.showCorrection}
                      </button>
                      {shown ? (
                        <div className="rounded-xl border border-emerald-400/30 bg-emerald-500/10 p-3 text-sm leading-6 text-slate-100">
                          {ex.solution}
                        </div>
                      ) : null}
                    </div>
                  );
                })}
              </div>
            ))
          )}
        </div>
      ) : null}

      {selectedSection === 'examens' ? (
        <div className="space-y-5">
          {!hasAnyExam ? (
            <div className="rounded-2xl border border-white/10 bg-white/[.03] p-6 text-center text-sm text-slate-400">
              {ui.emptyCategory}
            </div>
          ) : null}

          {assignments.length > 0 ? (
            <section className="space-y-3">
              <h3 className="text-sm font-bold text-blue-300">
                {ui.examDevoirs} ({assignments.length})
              </h3>
              {assignments.map(a => (
                <div key={a.id} className="space-y-3 rounded-2xl border border-white/10 bg-slate-900/60 p-4">
                  <div className="flex items-center justify-between gap-2">
                    <h4 className="text-sm font-bold text-white">{a.title}</h4>
                    <div className="flex items-center gap-1.5">
                      {a.semester === 1 || a.semester === 2 ? (
                        <span className="rounded-full bg-teal-500/20 px-2.5 py-1 text-[11px] font-bold text-teal-200">
                          {ui.semesterPrefix} {a.semester}
                        </span>
                      ) : null}
                      <span className="rounded-full bg-blue-500/20 px-3 py-1 text-xs font-black text-blue-300">
                        /{a.maxPoints}
                      </span>
                    </div>
                  </div>
                  {a.tasks.map(t => {
                    const key = `${a.id}_t${t.order}`;
                    const shown = Boolean(shownTaskKeys[key]);
                    const linkedLessons = (t.lessonIds && t.lessonIds.length > 0 ? t.lessonIds : t.lessonId ? [t.lessonId] : []);
                    return (
                      <div key={key} className="space-y-2 rounded-xl border border-white/10 bg-slate-950/50 p-3">
                        <p className="text-xs font-bold text-teal-300">
                          {t.order}. {t.title} ({t.points} pts)
                        </p>
                        {linkedLessons.length > 0 ? (
                          <div className="flex flex-wrap gap-1">
                            {linkedLessons.map(lid => (
                              <span key={lid} className="rounded-md bg-white/5 px-2 py-0.5 text-[10px] text-slate-300">
                                {lid}
                              </span>
                            ))}
                          </div>
                        ) : null}
                        <p className="whitespace-pre-wrap text-xs leading-6 text-slate-200">{t.question}</p>
                        <button
                          type="button"
                          onClick={() => setShownTaskKeys(prev => ({ ...prev, [key]: !shown }))}
                          className="min-h-10 text-xs font-bold text-blue-300 underline"
                        >
                          {shown ? ui.hideCorrection : ui.showCorrection}
                        </button>
                        {shown ? (
                          <div className="rounded-lg bg-emerald-500/10 p-2.5 text-xs leading-5 text-slate-100">
                            {t.solution}
                          </div>
                        ) : null}
                      </div>
                    );
                  })}
                </div>
              ))}
            </section>
          ) : null}

          {(
            [
              [ui.examLocal, localExams],
              [ui.examRegional, regionalExams],
              [ui.examNational, nationalExams],
            ] as const
          ).map(([heading, list]) =>
            list.length > 0 ? (
              <section key={heading} className="space-y-2">
                <h3 className="text-sm font-bold text-teal-300">
                  {heading} ({list.length})
                </h3>
                {list.map(exam => (
                  <div
                    key={exam.id}
                    className="flex flex-col gap-2 rounded-2xl border border-teal-400/25 bg-slate-900/60 p-4 sm:flex-row sm:items-center sm:justify-between"
                  >
                    <div className="min-w-0 space-y-1">
                      <span className="inline-block rounded-lg bg-teal-500/15 px-2.5 py-0.5 text-[11px] font-bold text-teal-300">
                        {ui.externalPdfBadge} • {exam.year}
                      </span>
                      <p className="text-sm font-bold text-white">{exam.title}</p>
                      {exam.description ? <p className="text-xs text-slate-400">{exam.description}</p> : null}
                    </div>
                    <button
                      type="button"
                      onClick={() => openExternal(exam.url)}
                      className="min-h-11 shrink-0 rounded-xl border border-teal-400/40 px-4 py-2 text-xs font-bold text-teal-200 hover:bg-teal-500/10"
                    >
                      {ui.openPdfBtn}
                    </button>
                  </div>
                ))}
              </section>
            ) : null,
          )}
        </div>
      ) : null}

      {/* Separate References block (never counted as lessons) */}
      {references.length > 0 ? (
        <section className="space-y-2 border-t border-white/10 pt-4">
          <h3 className="text-sm font-bold text-teal-300">
            {ui.referencesTitle} ({references.length})
          </h3>
          <div className="space-y-2">
            {references.map(ref => (
              <button
                key={ref.id}
                type="button"
                onClick={() => openExternal(ref.url)}
                className="flex min-h-12 w-full items-center justify-between gap-2 rounded-xl border border-white/10 bg-white/[.03] px-4 py-2 text-start hover:border-blue-400/40"
              >
                <span className="truncate text-xs font-bold text-blue-300">{ref.source}</span>
                <span className="shrink-0 text-[11px] text-slate-400">{ref.languageTag}</span>
              </button>
            ))}
          </div>
        </section>
      ) : null}
    </div>
  );
}
