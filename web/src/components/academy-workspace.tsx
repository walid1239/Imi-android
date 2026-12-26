'use client';

import { useCallback, useEffect, useState } from 'react';
import { getIdTokenResult, onAuthStateChanged, User } from 'firebase/auth';
import { collection, limit, onSnapshot, query, where } from 'firebase/firestore';
import { auth, db, firebaseConfigured } from '@/lib/firebase/client';
import {
  AcademyCatalog,
  AcademyMainTab,
  CoursSectionTab,
  LiveSessionRecord,
  loadAcademyCatalog,
  ReplayVideoRecord,
  subjectsForTrack,
  TeacherPageRecord,
  tracksForLevel,
} from '@/lib/academy/catalog';
import { ACADEMY_I18N, AcademyLang } from '@/lib/academy/i18n';
import AcademyCoursTab from './academy-cours-tab';
import AcademyLiveTab from './academy-live-tab';
import AcademyVideoTab from './academy-video-tab';
import AcademyTeacherPage from './academy-teacher-page';

const STORAGE_KEY = 'imi_academy_v2_prefs';

interface Props {
  user?: User | null;
  defaultLang?: AcademyLang;
}

export default function AcademyWorkspace({ user: propUser, defaultLang = 'ar' }: Props) {
  const [lang, setLang] = useState<AcademyLang>(defaultLang);
  const ui = ACADEMY_I18N[lang];
  const isRtl = ui.dir === 'rtl';

  const [authUser, setAuthUser] = useState<User | null>(propUser ?? null);
  const [isTeacherVerified, setIsTeacherVerified] = useState(false);

  const [catalog, setCatalog] = useState<AcademyCatalog | null>(null);
  const [catalogError, setCatalogError] = useState<string | null>(null);

  const [activeTab, setActiveTab] = useState<AcademyMainTab>('cours');
  const [selectedLevelId, setSelectedLevelId] = useState('1AC');
  const [selectedTrackId, setSelectedTrackId] = useState('');
  const [selectedSubjectId, setSelectedSubjectId] = useState('');
  const [selectedSection, setSelectedSection] = useState<CoursSectionTab>('lecons');
  const [exerciseLessonFilterId, setExerciseLessonFilterId] = useState<string | null>(null);
  const [openTeacherUid, setOpenTeacherUid] = useState<string | null>(null);

  const [liveSessions, setLiveSessions] = useState<LiveSessionRecord[]>([]);
  const [pendingConsents, setPendingConsents] = useState<LiveSessionRecord[]>([]);
  const [replays, setReplays] = useState<ReplayVideoRecord[]>([]);
  const [teacherPages, setTeacherPages] = useState<TeacherPageRecord[]>([]);
  const [refreshTick, setRefreshTick] = useState(0);
  const [isOnline, setIsOnline] = useState(true);
  const [cacheReady, setCacheReady] = useState(false);

  useEffect(() => {
    const syncNetwork = () => setIsOnline(navigator.onLine);
    syncNetwork();
    window.addEventListener('online', syncNetwork);
    window.addEventListener('offline', syncNetwork);
    const checkCache = () => {
      if ('caches' in window) {
        caches
          .match('/data/imi-academy-v1.json')
          .then(hit => setCacheReady(Boolean(hit)))
          .catch(() => undefined);
      }
    };
    checkCache();
    if ('serviceWorker' in navigator) {
      navigator.serviceWorker.ready.then(() => checkCache()).catch(() => undefined);
    }
    return () => {
      window.removeEventListener('online', syncNetwork);
      window.removeEventListener('offline', syncNetwork);
    };
  }, []);

  // Restore saved selections
  useEffect(() => {
    try {
      const saved = window.localStorage.getItem(STORAGE_KEY);
      if (!saved) return;
      const parsed = JSON.parse(saved) as Partial<{
        tab: AcademyMainTab;
        levelId: string;
        trackId: string;
        subjectId: string;
        section: CoursSectionTab;
        lang: AcademyLang;
      }>;
      if (parsed.tab === 'cours' || parsed.tab === 'live' || parsed.tab === 'video') setActiveTab(parsed.tab);
      if (parsed.levelId) setSelectedLevelId(parsed.levelId);
      if (parsed.trackId) setSelectedTrackId(parsed.trackId);
      if (parsed.subjectId) setSelectedSubjectId(parsed.subjectId);
      if (parsed.section === 'lecons' || parsed.section === 'exercices' || parsed.section === 'examens') {
        setSelectedSection(parsed.section);
      }
      if (parsed.lang && parsed.lang in ACADEMY_I18N) setLang(parsed.lang);
    } catch {
      // ignore storage errors
    }
  }, []);

  useEffect(() => {
    try {
      window.localStorage.setItem(
        STORAGE_KEY,
        JSON.stringify({
          tab: activeTab,
          levelId: selectedLevelId,
          trackId: selectedTrackId,
          subjectId: selectedSubjectId,
          section: selectedSection,
          lang,
        }),
      );
    } catch {
      // ignore
    }
  }, [activeTab, selectedLevelId, selectedTrackId, selectedSubjectId, selectedSection, lang]);

  useEffect(() => {
    if (propUser !== undefined) {
      setAuthUser(propUser);
      return;
    }
    if (!firebaseConfigured) return;
    return onAuthStateChanged(auth, u => setAuthUser(u));
  }, [propUser]);

  useEffect(() => {
    if (!authUser) {
      setIsTeacherVerified(false);
      return;
    }
    let alive = true;
    getIdTokenResult(authUser, false)
      .then(tok => {
        if (alive) setIsTeacherVerified(tok.claims.teacherVerified === true || tok.claims.admin === true);
      })
      .catch(() => {
        if (alive) setIsTeacherVerified(false);
      });
    return () => {
      alive = false;
    };
  }, [authUser, refreshTick]);

  // Offline-first catalog load
  useEffect(() => {
    let alive = true;
    loadAcademyCatalog()
      .then(c => {
        if (!alive) return;
        setCatalog(c);
        setCatalogError(null);
      })
      .catch(err => {
        if (!alive) return;
        setCatalogError(err instanceof Error ? err.message : 'Failed to load curriculum');
      });
    return () => {
      alive = false;
    };
  }, []);

  // Auto-select valid track & subject
  useEffect(() => {
    if (!catalog) return;
    const tracks = tracksForLevel(catalog, selectedLevelId);
    const validTrack = tracks.find(t => t.id === selectedTrackId) ?? tracks[0] ?? null;
    if (validTrack && validTrack.id !== selectedTrackId) setSelectedTrackId(validTrack.id);
    const subjects = subjectsForTrack(catalog, validTrack);
    if (!subjects.some(s => s.id === selectedSubjectId)) {
      setSelectedSubjectId(subjects[0]?.id ?? '');
    }
  }, [catalog, selectedLevelId, selectedTrackId, selectedSubjectId]);

  // Firestore real-time listeners (read-only, zero mock records)
  useEffect(() => {
    if (!firebaseConfigured) return;
    const unsubLives = onSnapshot(
      query(collection(db, 'teacherLiveSessions'), where('status', '==', 'live'), limit(40)),
      snap => {
        const items: LiveSessionRecord[] = snap.docs
          .map(d => ({
            id: d.id,
            title: String(d.get('title') ?? ''),
            teacherUid: String(d.get('teacherUid') ?? ''),
            teacherName: String(d.get('teacherName') ?? ''),
            teacherPhotoUrl: typeof d.get('teacherPhotoUrl') === 'string' ? d.get('teacherPhotoUrl') : null,
            subjectId: String(d.get('subjectId') ?? d.get('subject') ?? ''),
            levelId: String(d.get('levelId') ?? ''),
            trackId: String(d.get('trackId') ?? ''),
            lessonId: typeof d.get('lessonId') === 'string' ? d.get('lessonId') : null,
            status: String(d.get('status') ?? ''),
            workflowState: String(d.get('workflowState') ?? ''),
            broadcastMode: typeof d.get('broadcastMode') === 'string' ? d.get('broadcastMode') : undefined,
            maxViewers: typeof d.get('maxViewers') === 'number' ? d.get('maxViewers') : null,
            streamUrl: String(d.get('streamUrl') ?? ''),
            viewerCount: typeof d.get('viewerCount') === 'number' ? d.get('viewerCount') : null,
            startedAtMillis: d.get('startedAt')?.toMillis?.() ?? null,
          }))
          .sort((a, b) => (b.startedAtMillis ?? 0) - (a.startedAtMillis ?? 0));
        setLiveSessions(items);
      },
      () => setLiveSessions([]),
    );

    const unsubReplays = onSnapshot(
      query(
        collection(db, 'teacherContent'),
        where('origin', '==', 'live_replay'),
        where('published', '==', true),
        limit(80),
      ),
      snap => {
        const items: ReplayVideoRecord[] = snap.docs.map(d => ({
          id: d.id,
          liveSessionId: String(d.get('liveSessionId') ?? ''),
          ownerUid: String(d.get('ownerUid') ?? ''),
          teacherName: String(d.get('teacherName') ?? ''),
          teacherPhotoUrl: typeof d.get('teacherPhotoUrl') === 'string' ? d.get('teacherPhotoUrl') : null,
          title: String(d.get('title') ?? ''),
          subjectId: String(d.get('subjectId') ?? d.get('subjectNodeId') ?? ''),
          levelId: String(d.get('levelId') ?? ''),
          trackId: String(d.get('trackId') ?? ''),
          lessonId: typeof d.get('lessonId') === 'string' ? d.get('lessonId') : null,
          mediaUrl: String(d.get('mediaUrl') ?? ''),
          thumbnailUrl: typeof d.get('thumbnailUrl') === 'string' ? d.get('thumbnailUrl') : null,
          durationSec: typeof d.get('durationSec') === 'number' ? d.get('durationSec') : 0,
          origin: String(d.get('origin') ?? ''),
          state: String(d.get('state') ?? ''),
          published: d.get('published') === true,
          publishedAtMillis: d.get('publishedAt')?.toMillis?.() ?? d.get('createdAt')?.toMillis?.() ?? 0,
        }));
        setReplays(items);
      },
      () => setReplays([]),
    );

    const unsubPages = authUser
      ? onSnapshot(
          query(collection(db, 'teacherPages'), limit(60)),
          snap => {
            setTeacherPages(
              snap.docs.map(d => ({
                teacherUid: String(d.get('teacherUid') ?? d.id),
                teacherName: String(d.get('teacherName') ?? ''),
                subjectId: String(d.get('subjectId') ?? ''),
                photoUrl: typeof d.get('photoUrl') === 'string' ? d.get('photoUrl') : null,
                verified: d.get('verified') === true,
              })),
            );
          },
          () => setTeacherPages([]),
        )
      : () => undefined;

    return () => {
      unsubLives();
      unsubReplays();
      unsubPages();
    };
  }, [authUser, refreshTick]);

  useEffect(() => {
    if (!firebaseConfigured || !authUser) {
      setPendingConsents([]);
      return;
    }
    return onSnapshot(
      query(collection(db, 'teacherLiveSessions'), where('teacherUid', '==', authUser.uid), limit(30)),
      snap => {
        const pending = snap.docs
          .map(d => ({
            id: d.id,
            title: String(d.get('title') ?? ''),
            teacherUid: String(d.get('teacherUid') ?? ''),
            teacherName: String(d.get('teacherName') ?? ''),
            subjectId: String(d.get('subjectId') ?? ''),
            levelId: String(d.get('levelId') ?? ''),
            trackId: String(d.get('trackId') ?? ''),
            status: String(d.get('status') ?? ''),
            workflowState: String(d.get('workflowState') ?? ''),
            endedAtMillis: d.get('endedAt')?.toMillis?.() ?? null,
          }))
          .filter(s => s.workflowState === 'awaiting_consent' || s.workflowState === 'save_failed')
          .sort((a, b) => (b.endedAtMillis ?? 0) - (a.endedAtMillis ?? 0));
        setPendingConsents(pending);
      },
      () => setPendingConsents([]),
    );
  }, [authUser, refreshTick]);

  const handleRefresh = useCallback(() => setRefreshTick(t => t + 1), []);
  const ownTeacherPage = authUser ? teacherPages.find(p => p.teacherUid === authUser.uid) ?? null : null;

  return (
    <div dir={ui.dir} className="space-y-5 overflow-x-hidden" data-testid="academy-workspace">
      {/* Top 3-tab bar: Cours | Live | Vidéo + compact language selector */}
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="grid flex-1 grid-cols-3 gap-2" data-testid="academy-v2-tabs">
          {(
            [
              ['cours', ui.tabCours],
              ['live', ui.tabLive],
              ['video', ui.tabVideo],
            ] as Array<[AcademyMainTab, string]>
          ).map(([tabKey, label]) => (
            <button
              key={tabKey}
              type="button"
              onClick={() => {
                setOpenTeacherUid(null);
                setActiveTab(tabKey);
              }}
              aria-pressed={activeTab === tabKey && !openTeacherUid}
              className={`min-h-12 truncate rounded-xl border px-3 py-2 text-xs font-black sm:text-sm ${
                activeTab === tabKey && !openTeacherUid
                  ? 'border-blue-400 bg-blue-600/25 text-blue-200'
                  : 'border-white/10 bg-white/5 text-slate-300 hover:border-white/25'
              }`}
              data-testid={`academy-tab-${tabKey}`}
            >
              {label}
            </button>
          ))}
        </div>

        <select
          aria-label="Language"
          value={lang}
          onChange={e => setLang(e.target.value as AcademyLang)}
          className="min-h-12 rounded-xl border border-white/15 bg-slate-950 px-3 text-xs font-bold text-slate-200"
        >
          <option value="ar">العربية</option>
          <option value="fr">Français</option>
          <option value="en">English</option>
          <option value="es">Español</option>
          <option value="de">Deutsch</option>
          <option value="tr">Türkçe</option>
        </select>
      </div>

      {!isOnline || cacheReady ? (
        <div
          className={`inline-flex items-center gap-2 rounded-full border px-3 py-1 text-[11px] font-bold ${
            !isOnline
              ? 'border-amber-400/40 bg-amber-500/15 text-amber-200'
              : 'border-emerald-400/35 bg-emerald-500/10 text-emerald-200'
          }`}
          data-testid="academy-offline-status-pill"
        >
          <span className={`h-2 w-2 rounded-full ${!isOnline ? 'bg-amber-400' : 'bg-emerald-400'}`} />
          <span>{!isOnline ? ui.offlineActiveBadge : ui.offlineReadyBadge}</span>
        </div>
      ) : null}

      {catalogError ? (
        <div className="rounded-xl border border-rose-400/40 bg-rose-500/10 p-4 text-sm text-rose-200">
          {catalogError}
        </div>
      ) : !catalog ? (
        <div className="rounded-2xl border border-white/10 bg-white/[.03] p-8 text-center text-sm text-slate-400">
          …
        </div>
      ) : openTeacherUid ? (
        <AcademyTeacherPage
          teacherUid={openTeacherUid}
          teacherPage={teacherPages.find(p => p.teacherUid === openTeacherUid) ?? null}
          liveSessions={liveSessions}
          allReplays={replays}
          subjects={catalog.subjects}
          user={authUser}
          ui={ui}
          lang={lang}
          onBack={() => setOpenTeacherUid(null)}
          onRefresh={handleRefresh}
        />
      ) : activeTab === 'cours' ? (
        <AcademyCoursTab
          catalog={catalog}
          ui={ui}
          isRtl={isRtl}
          selectedLevelId={selectedLevelId}
          selectedTrackId={selectedTrackId}
          selectedSubjectId={selectedSubjectId}
          selectedSection={selectedSection}
          exerciseLessonFilterId={exerciseLessonFilterId}
          onSelectLevel={id => {
            setSelectedLevelId(id);
            setExerciseLessonFilterId(null);
            const trs = tracksForLevel(catalog, id);
            const firstTr = trs[0] ?? null;
            setSelectedTrackId(firstTr?.id ?? '');
            setSelectedSubjectId(subjectsForTrack(catalog, firstTr)[0]?.id ?? '');
          }}
          onSelectTrack={id => {
            setSelectedTrackId(id);
            setExerciseLessonFilterId(null);
          }}
          onSelectSubject={id => {
            setSelectedSubjectId(id);
            setExerciseLessonFilterId(null);
          }}
          onSelectSection={section => {
            setSelectedSection(section);
            if (section !== 'exercices') setExerciseLessonFilterId(null);
          }}
          onSetExerciseLessonFilter={setExerciseLessonFilterId}
        />
      ) : activeTab === 'live' ? (
        <AcademyLiveTab
          catalog={catalog}
          ui={ui}
          lang={lang}
          user={authUser}
          liveSessions={liveSessions}
          pendingConsents={pendingConsents}
          ownTeacherPage={ownTeacherPage}
          isTeacherVerified={isTeacherVerified}
          onOpenTeacher={uid => setOpenTeacherUid(uid)}
          onRefresh={handleRefresh}
        />
      ) : (
        <AcademyVideoTab
          catalog={catalog}
          ui={ui}
          replays={replays}
          onOpenTeacher={uid => setOpenTeacherUid(uid)}
        />
      )}
    </div>
  );
}
