export type AcademyMainTab = 'cours' | 'live' | 'video';
export type CoursSectionTab = 'lecons' | 'exercices' | 'examens';
export type PastExamCategory = 'local' | 'regional' | 'national';

export interface LocalizedLabel {
  ar: string;
  fr: string;
}

const SUBJECT_TRANSLATIONS: Record<string, Record<'en' | 'es' | 'de' | 'tr', string>> = {
  MATH: { en: 'Mathematics', es: 'Matemáticas', de: 'Mathematik', tr: 'Matematik' },
  PC: { en: 'Physics & Chemistry', es: 'Física y Química', de: 'Physik & Chemie', tr: 'Fizik ve Kimya' },
  SVT: { en: 'Life & Earth Sciences', es: 'Ciencias de la Vida y la Tierra', de: 'Biologie & Geologie', tr: 'Biyoloji ve Yer Bilimleri' },
  FR: { en: 'French', es: 'Francés', de: 'Französisch', tr: 'Fransızca' },
  AR: { en: 'Arabic', es: 'Árabe', de: 'Arabisch', tr: 'Arapça' },
  EN: { en: 'English', es: 'Inglés', de: 'Englisch', tr: 'İngilizce' },
  HG: { en: 'History & Geography', es: 'Historia y Geografía', de: 'Geschichte & Geografie', tr: 'Tarih ve Coğrafya' },
  PHILO: { en: 'Philosophy', es: 'Filosofía', de: 'Philosophie', tr: 'Felsefe' },
  EI: { en: 'Islamic Education', es: 'Educación Islámica', de: 'Islamischer Religionsunterricht', tr: 'Din Kültürü' },
  INF: { en: 'Computer Science', es: 'Informática', de: 'Informatik', tr: 'Bilişim' },
  ECO: { en: 'Economics', es: 'Economía', de: 'Wirtschaft', tr: 'Ekonomi' },
  COMPTA: { en: 'Accounting', es: 'Contabilidad', de: 'Rechnungswesen', tr: 'Muhasebe' },
  EOAE: { en: 'Business Organization', es: 'Organización Empresarial', de: 'Betriebsorganisation', tr: 'İşletme Organizasyonu' },
  SI: { en: 'Engineering Sciences', es: 'Ciencias de la Ingeniería', de: 'Ingenieurwissenschaften', tr: 'Mühendislik Bilimleri' },
};

export function formatLocalizedLabel(
  label: LocalizedLabel | null | undefined,
  lang: 'ar' | 'fr' | 'en' | 'es' | 'de' | 'tr',
  fallbackId: string,
): string {
  if (lang === 'ar') return label?.ar?.trim() || label?.fr?.trim() || fallbackId;
  if (lang === 'fr') return label?.fr?.trim() || label?.ar?.trim() || fallbackId;
  const mapped = SUBJECT_TRANSLATIONS[fallbackId.trim().toUpperCase()]?.[lang];
  if (mapped) return mapped;
  return label?.fr?.trim() || fallbackId;
}

export interface AcademyLevel {
  id: string;
  label: LocalizedLabel;
  order: number;
}

export interface AcademyTrack {
  id: string;
  label: LocalizedLabel;
  order: number;
  levelId: string;
  subjectIds: string[];
  kind?: string;
}

export interface AcademySubject {
  id: string;
  label: LocalizedLabel;
  order: number;
}

export interface AcademyPath {
  id: string;
  levelId: string;
  trackId: string;
  subjectId: string;
  lessonIds: string[];
  exerciseIds: string[];
  assignmentIds: string[];
  pastExamIds: string[];
  referenceIds: string[];
}

export interface AcademyLessonExample {
  title: string;
  steps?: string[];
  answer?: string;
  statement?: string;
  solution?: string;
}

export interface AcademyLesson {
  id: string;
  levelId: string;
  subjectId: string;
  trackIds: string[];
  order: number;
  title: string;
  objectives?: string[];
  prerequisites?: string[];
  introduction?: string;
  explanation?: string;
  definitionsRules?: string[];
  workedExamples?: AcademyLessonExample[];
  diagramNote?: string | null;
  commonMistakes?: string[];
  summary?: string;
  lesson: string;
  example?: string | null;
  exerciseIds: string[];
}

export interface AcademyExercise {
  id: string;
  lessonId: string;
  order: number;
  difficulty?: number;
  skillType?: string;
  question: string;
  solution: string;
}

export interface AcademyAssignmentTask {
  order: number;
  title: string;
  question: string;
  solution: string;
  points: number;
  lessonId: string | null;
  lessonIds?: string[];
}

export interface AcademyAssignment {
  id: string;
  levelId: string;
  subjectId: string;
  trackIds: string[];
  order: number;
  semester?: number | null;
  title: string;
  maxPoints: number;
  tasks: AcademyAssignmentTask[];
}

export interface AcademyPastExam {
  id: string;
  levelId: string;
  subjectId: string;
  trackIds: string[];
  category: PastExamCategory | string;
  year: number;
  format: string;
  type: string;
  title: string;
  description: string;
  url: string;
}

export interface AcademyReference {
  id: string;
  levelId: string;
  trackId: string;
  subjectId: string;
  languageTag: string;
  url: string;
  source: string;
}

export interface AcademyCatalogRaw {
  schemaVersion: string;
  scope?: { curriculumCoverage?: string; reviewRequired?: boolean };
  cours: {
    levels: AcademyLevel[];
    tracks: AcademyTrack[];
    subjects: AcademySubject[];
    paths: AcademyPath[];
    lessons: AcademyLesson[];
    exercises: AcademyExercise[];
    assignments: AcademyAssignment[];
    pastExams: AcademyPastExam[];
    references: AcademyReference[];
  };
}

export interface AcademyCatalog {
  schemaVersion: string;
  curriculumCoverage: string;
  reviewRequired: boolean;
  levels: AcademyLevel[];
  tracks: AcademyTrack[];
  subjects: AcademySubject[];
  paths: AcademyPath[];
  lessonsById: Map<string, AcademyLesson>;
  exercisesById: Map<string, AcademyExercise>;
  assignmentsById: Map<string, AcademyAssignment>;
  pastExamsById: Map<string, AcademyPastExam>;
  referencesById: Map<string, AcademyReference>;
}

export interface TeacherPageRecord {
  teacherUid: string;
  teacherName: string;
  subjectId: string;
  photoUrl?: string | null;
  verified?: boolean;
}

export interface LiveSessionRecord {
  id: string;
  title: string;
  teacherUid: string;
  teacherName: string;
  teacherPhotoUrl?: string | null;
  subjectId: string;
  levelId: string;
  trackId: string;
  lessonId?: string | null;
  status: string;
  workflowState?: string;
  broadcastMode?: string;
  maxViewers?: number | null;
  consentState?: string;
  consentExpiresAtMillis?: number | null;
  recordingAvailable?: boolean;
  recordingUploadConfigured?: boolean;
  streamUrl?: string;
  viewerCount?: number | null;
  startedAtMillis?: number | null;
  endedAtMillis?: number | null;
}

export interface ReplayVideoRecord {
  id: string;
  liveSessionId: string;
  ownerUid: string;
  teacherName: string;
  teacherPhotoUrl?: string | null;
  title: string;
  subjectId: string;
  levelId: string;
  trackId: string;
  lessonId?: string | null;
  mediaUrl: string;
  thumbnailUrl?: string | null;
  durationSec?: number;
  origin: string;
  state: string;
  published: boolean;
  publishedAtMillis: number;
}

let cachedCatalogPromise: Promise<AcademyCatalog> | null = null;

export function parseCatalog(raw: AcademyCatalogRaw): AcademyCatalog {
  const cours = raw.cours;
  return {
    schemaVersion: raw.schemaVersion || 'IMI.Academy.1.0',
    curriculumCoverage: raw.scope?.curriculumCoverage || 'partial',
    reviewRequired: raw.scope?.reviewRequired ?? true,
    levels: [...(cours.levels || [])].sort((a, b) => a.order - b.order),
    tracks: [...(cours.tracks || [])].sort((a, b) => a.order - b.order),
    subjects: [...(cours.subjects || [])].sort((a, b) => a.order - b.order),
    paths: cours.paths || [],
    lessonsById: new Map((cours.lessons || []).map(x => [x.id, x])),
    exercisesById: new Map((cours.exercises || []).map(x => [x.id, x])),
    assignmentsById: new Map((cours.assignments || []).map(x => [x.id, x])),
    pastExamsById: new Map((cours.pastExams || []).map(x => [x.id, x])),
    referencesById: new Map((cours.references || []).map(x => [x.id, x])),
  };
}

export function loadAcademyCatalog(): Promise<AcademyCatalog> {
  if (!cachedCatalogPromise) {
    cachedCatalogPromise = fetch('/data/imi-academy-v1.json', { cache: 'force-cache' })
      .then(res => {
        if (!res.ok) throw new Error(`HTTP ${res.status}`);
        return res.json() as Promise<AcademyCatalogRaw>;
      })
      .then(parseCatalog)
      .catch(err => {
        cachedCatalogPromise = null;
        throw err;
      });
  }
  return cachedCatalogPromise;
}

export function tracksForLevel(catalog: AcademyCatalog, levelId: string): AcademyTrack[] {
  return catalog.tracks.filter(t => t.levelId === levelId).sort((a, b) => a.order - b.order);
}

export function subjectsForTrack(catalog: AcademyCatalog, track: AcademyTrack | null): AcademySubject[] {
  if (!track) return [];
  const allowed = new Set(track.subjectIds);
  return catalog.subjects.filter(s => allowed.has(s.id)).sort((a, b) => a.order - b.order);
}

export function findPath(
  catalog: AcademyCatalog,
  levelId: string,
  trackId: string,
  subjectId: string,
): AcademyPath | null {
  if (!levelId || !trackId || !subjectId) return null;
  return catalog.paths.find(p => p.levelId === levelId && p.trackId === trackId && p.subjectId === subjectId) ?? null;
}

export function lessonsForPath(catalog: AcademyCatalog, path: AcademyPath | null): AcademyLesson[] {
  if (!path) return [];
  return path.lessonIds.map(id => catalog.lessonsById.get(id)).filter((x): x is AcademyLesson => Boolean(x));
}

export function exercisesForPath(catalog: AcademyCatalog, path: AcademyPath | null): AcademyExercise[] {
  if (!path) return [];
  return path.exerciseIds.map(id => catalog.exercisesById.get(id)).filter((x): x is AcademyExercise => Boolean(x));
}

export function assignmentsForPath(catalog: AcademyCatalog, path: AcademyPath | null): AcademyAssignment[] {
  if (!path) return [];
  return path.assignmentIds.map(id => catalog.assignmentsById.get(id)).filter((x): x is AcademyAssignment => Boolean(x));
}

export function pastExamsForPath(
  catalog: AcademyCatalog,
  path: AcademyPath | null,
  category: PastExamCategory,
): AcademyPastExam[] {
  if (!path) return [];
  return path.pastExamIds
    .map(id => catalog.pastExamsById.get(id))
    .filter((x): x is AcademyPastExam => Boolean(x) && String(x?.category).toLowerCase() === category)
    .sort((a, b) => b.year - a.year);
}

export function referencesForPath(catalog: AcademyCatalog, path: AcademyPath | null): AcademyReference[] {
  if (!path) return [];
  return path.referenceIds.map(id => catalog.referencesById.get(id)).filter((x): x is AcademyReference => Boolean(x));
}

export function isSafeHttpsUrl(raw: string | null | undefined): boolean {
  if (!raw) return false;
  try {
    const u = new URL(raw.trim());
    return u.protocol === 'https:';
  } catch {
    return false;
  }
}

export function isPlayableMediaUrl(raw: string | null | undefined): boolean {
  if (!isSafeHttpsUrl(raw)) return false;
  try {
    const path = new URL((raw || '').trim()).pathname.toLowerCase();
    return path.endsWith('.mp4') || path.endsWith('.webm') || path.endsWith('.m3u8');
  } catch {
    return false;
  }
}

/**
 * Strict replay filter for Vidéo tab & Teacher Page:
 * Excludes legacy `origin === "upload"` without deleting them.
 */
export function filterPublishedLiveReplays(records: ReplayVideoRecord[]): ReplayVideoRecord[] {
  const seenSessions = new Set<string>();
  return [...records]
    .filter(
      r =>
        r.origin === 'live_replay' &&
        r.state === 'saved' &&
        r.published === true &&
        Boolean(r.liveSessionId) &&
        Boolean(r.ownerUid),
    )
    .sort((a, b) => (b.publishedAtMillis || 0) - (a.publishedAtMillis || 0))
    .filter(r => {
      if (seenSessions.has(r.liveSessionId)) return false;
      seenSessions.add(r.liveSessionId);
      return true;
    });
}
