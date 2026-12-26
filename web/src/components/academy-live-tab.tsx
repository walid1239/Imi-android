'use client';

import { useEffect, useMemo, useRef, useState } from 'react';
import { User } from 'firebase/auth';
import { deleteDoc, doc, onSnapshot } from 'firebase/firestore';
import { db, firebaseConfigured } from '@/lib/firebase/client';
import {
  AcademyCatalog,
  findPath,
  formatLocalizedLabel,
  isPlayableMediaUrl,
  isSafeHttpsUrl,
  lessonsForPath,
  LiveSessionRecord,
  TeacherPageRecord,
  tracksForLevel,
} from '@/lib/academy/catalog';
import { AcademyLang, AcademyUiStrings } from '@/lib/academy/i18n';
import {
  AcademyWebRtcBroadcaster,
  AcademyWebRtcViewer,
  clearSessionTempRecording,
  detectLocalRecordingSupport,
  fetchAcademyIceServers,
  LocalTemporaryRecorder,
  MAX_LOCAL_RECORDING_BYTES,
  MAX_P2P_VIEWERS,
  RecordingDurationTarget,
  RecordingMeterStats,
  SignedUploadParams,
  uploadBlobWithProgress,
} from '@/lib/academy/webrtc-live';

interface Props {
  catalog: AcademyCatalog;
  ui: AcademyUiStrings;
  lang: AcademyLang;
  user: User | null;
  liveSessions: LiveSessionRecord[];
  pendingConsents: LiveSessionRecord[];
  ownTeacherPage: TeacherPageRecord | null;
  isTeacherVerified: boolean;
  onOpenTeacher: (uid: string) => void;
  onRefresh: () => void;
}

type ModalMode = 'none' | 'create_page' | 'waiting' | 'prepare' | 'connecting';

interface PendingLocalRecording {
  session: LiveSessionRecord;
  blob: Blob;
  durationSec: number;
  uploadedUrl?: string | null;
}

const DURATION_PRESETS: RecordingDurationTarget[] = ['auto', 15, 30, 45, 60];

async function postAuthed(user: User, url: string, body: Record<string, unknown>) {
  const token = await user.getIdToken();
  const res = await fetch(url, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${token}`,
    },
    body: JSON.stringify(body),
  });
  const json = (await res.json().catch(() => ({}))) as {
    ok?: boolean;
    error?: string | { message?: string };
    data?: Record<string, unknown>;
  };
  if (!res.ok || json.ok === false) {
    const errMessage =
      typeof json.error === 'string'
        ? json.error
        : json.error?.message || `HTTP ${res.status}`;
    throw new Error(errMessage);
  }
  return json.data ?? {};
}

export default function AcademyLiveTab({
  catalog,
  ui,
  lang,
  user,
  liveSessions,
  pendingConsents,
  ownTeacherPage,
  isTeacherVerified,
  onOpenTeacher,
  onRefresh,
}: Props) {
  const [modal, setModal] = useState<ModalMode>('none');
  const [busy, setBusy] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [noticeMsg, setNoticeMsg] = useState<string | null>(null);

  const [watching, setWatching] = useState<LiveSessionRecord | null>(null);
  const [consentSession, setConsentSession] = useState<LiveSessionRecord | null>(null);

  const [pageName, setPageName] = useState(ownTeacherPage?.teacherName ?? '');
  const [pageSubjectId, setPageSubjectId] = useState(ownTeacherPage?.subjectId ?? 'MATH');
  const [pagePhotoUrl, setPagePhotoUrl] = useState(ownTeacherPage?.photoUrl ?? '');

  const [title, setTitle] = useState('');
  const [levelId, setLevelId] = useState(catalog.levels[0]?.id ?? '1AC');
  const [trackId, setTrackId] = useState('');
  const [lessonId, setLessonId] = useState('');
  const [streamUrl, setStreamUrl] = useState('');
  const [durationTarget, setDurationTarget] = useState<RecordingDurationTarget>('auto');

  // WebRTC P2P Broadcaster & Private Local Recorder state
  const [activeBroadcastSessionId, setActiveBroadcastSessionId] = useState<string | null>(null);
  const [activeBroadcastTitle, setActiveBroadcastTitle] = useState<string>('');
  const [activeBroadcastStream, setActiveBroadcastStream] = useState<MediaStream | null>(null);
  const [connectedPeers, setConnectedPeers] = useState(0);
  const [localRecordingActive, setLocalRecordingActive] = useState(false);
  const [recordingStats, setRecordingStats] = useState<RecordingMeterStats>({
    bytes: 0,
    elapsedSec: 0,
    overBudget: false,
  });
  const [pendingLocalRecording, setPendingLocalRecording] = useState<PendingLocalRecording | null>(null);
  const [consentDialogOpen, setConsentDialogOpen] = useState(false);
  const [uploadPercent, setUploadPercent] = useState<number | null>(null);
  const [uploadError, setUploadError] = useState<string | null>(null);

  // WebRTC P2P Viewer state
  const [remoteStream, setRemoteStream] = useState<MediaStream | null>(null);
  const [viewerState, setViewerState] = useState<string>('idle');
  const [viewerError, setViewerError] = useState<string | null>(null);
  const [broadcasterTurnUnavailable, setBroadcasterTurnUnavailable] = useState(false);
  const [viewerTurnUnavailable, setViewerTurnUnavailable] = useState(false);

  const broadcasterRef = useRef<AcademyWebRtcBroadcaster | null>(null);
  const recorderRef = useRef<LocalTemporaryRecorder | null>(null);
  const localStreamRef = useRef<MediaStream | null>(null);
  const previewVideoRef = useRef<HTMLVideoElement | null>(null);
  const remoteVideoRef = useRef<HTMLVideoElement | null>(null);

  const recordingSupport = useMemo(() => detectLocalRecordingSupport(), []);

  const tracks = useMemo(() => tracksForLevel(catalog, levelId), [catalog, levelId]);
  const selectedTrack = tracks.find(t => t.id === trackId) ?? tracks[0] ?? null;
  const teacherSubjectId = ownTeacherPage?.subjectId || pageSubjectId;
  const path = useMemo(
    () => findPath(catalog, levelId, selectedTrack?.id ?? '', teacherSubjectId),
    [catalog, levelId, selectedTrack, teacherSubjectId],
  );
  const pathLessons = useMemo(() => lessonsForPath(catalog, path), [catalog, path]);

  useEffect(() => {
    const el = previewVideoRef.current;
    if (!el) return;
    el.srcObject = activeBroadcastStream;
    if (activeBroadcastStream) {
      void el.play().catch(() => undefined);
    }
  }, [activeBroadcastStream]);

  useEffect(() => {
    const el = remoteVideoRef.current;
    if (!el) return;
    el.srcObject = remoteStream;
    if (remoteStream) {
      void el.play().catch(() => undefined);
    }
  }, [remoteStream]);

  // Clean up WebRTC broadcaster/tracks on unmount
  useEffect(() => {
    return () => {
      broadcasterRef.current?.stop();
      broadcasterRef.current = null;
      recorderRef.current?.discard();
      recorderRef.current = null;
      localStreamRef.current?.getTracks().forEach(t => t.stop());
      localStreamRef.current = null;
    };
  }, []);

  // Viewer WebRTC lifecycle when watching a webrtc_p2p live session
  useEffect(() => {
    if (!watching) {
      setRemoteStream(null);
      setViewerState('idle');
      setViewerError(null);
      setViewerTurnUnavailable(false);
      return;
    }
    const isP2p = watching.broadcastMode === 'webrtc_p2p' || !watching.streamUrl;
    if (!isP2p) return;

    if (!firebaseConfigured || !user) {
      setViewerError(ui.authRequiredNotice);
      return;
    }

    let active = true;
    let activeViewer: AcademyWebRtcViewer | null = null;
    setViewerState('connecting');
    setViewerError(null);
    const sessionId = watching.id;
    const viewerUid = user.uid;

    (async () => {
      try {
        const token = await user.getIdToken();
        const { iceServers, turnAvailable } = await fetchAcademyIceServers(token);
        if (!active) return;
        setViewerTurnUnavailable(!turnAvailable);
        const viewer = new AcademyWebRtcViewer(
          db,
          sessionId,
          viewerUid,
          stream => {
            if (active) setRemoteStream(stream);
          },
          state => {
            if (active) setViewerState(state);
          },
          iceServers,
        );
        activeViewer = viewer;
        await viewer.join();
      } catch (err) {
        if (active) {
          setViewerState('failed');
          setViewerError(err instanceof Error ? err.message : ui.liveConnectionFailedError);
        }
      }
    })();

    const unsubSession = onSnapshot(doc(db, 'teacherLiveSessions', sessionId), snap => {
      if (!active) return;
      if (!snap.exists() || snap.data()?.status === 'ended') {
        setViewerState('failed');
        setViewerError(ui.liveEmpty || 'انتهى هذا البث المباشر.');
      }
    });

    return () => {
      active = false;
      unsubSession();
      activeViewer?.leave();
      deleteDoc(doc(db, 'teacherLiveSessions', sessionId, 'viewers', viewerUid)).catch(() => undefined);
    };
  }, [watching, user, ui.authRequiredNotice, ui.liveConnectionFailedError, ui.liveEmpty]);

  function stopLocalMediaResources() {
    broadcasterRef.current?.stop();
    broadcasterRef.current = null;
    localStreamRef.current?.getTracks().forEach(t => t.stop());
    localStreamRef.current = null;
    setActiveBroadcastStream(null);
    setActiveBroadcastSessionId(null);
    setActiveBroadcastTitle('');
    setConnectedPeers(0);
    setLocalRecordingActive(false);
    setBroadcasterTurnUnavailable(false);
  }

  function openStartPlus() {
    setErrorMsg(null);
    setNoticeMsg(null);
    if (!user) {
      setErrorMsg(ui.authRequiredNotice);
      return;
    }
    if (!ownTeacherPage || !ownTeacherPage.teacherName) {
      setPageName('');
      setModal('create_page');
    } else if (!isTeacherVerified && !ownTeacherPage.verified) {
      setModal('waiting');
    } else {
      setModal('prepare');
    }
  }

  async function saveTeacherPage() {
    if (!user) return;
    setBusy(true);
    setErrorMsg(null);
    try {
      const saved = await postAuthed(user, '/api/v1/academy/teacher-page', {
        teacherName: pageName.trim(),
        subjectId: pageSubjectId,
        photoUrl: pagePhotoUrl.trim() || undefined,
      });
      onRefresh();
      setModal(saved.verified === true || isTeacherVerified ? 'prepare' : 'waiting');
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : ui.liveConnectionFailedError);
    } finally {
      setBusy(false);
    }
  }

  async function startLiveSession() {
    if (!user) return;
    const cleanTitle = title.trim();
    if (cleanTitle.length < 3 || cleanTitle.length > 120) {
      setErrorMsg(ui.liveFormTitle);
      return;
    }
    const cleanUrl = streamUrl.trim();
    if (cleanUrl && !isSafeHttpsUrl(cleanUrl)) {
      setErrorMsg(ui.openLinkError);
      return;
    }

    // Request camera/microphone permissions ONLY when starting WebRTC P2P live
    let acquiredMedia: MediaStream | null = null;
    if (!cleanUrl && typeof navigator !== 'undefined' && navigator.mediaDevices?.getUserMedia) {
      try {
        acquiredMedia = await navigator.mediaDevices.getUserMedia({ video: true, audio: true });
      } catch {
        setErrorMsg(ui.livePermissionDeniedError);
        return;
      }
    }

    setBusy(true);
    setErrorMsg(null);
    setModal('connecting');
    let createdSessionId = '';
    try {
      const prep = await postAuthed(user, '/api/v1/academy/live-lifecycle', {
        action: 'prepare_start',
        title: cleanTitle,
        levelId,
        trackId: selectedTrack?.id ?? '',
        lessonId: lessonId || undefined,
        streamUrl: cleanUrl || undefined,
      });
      createdSessionId = String(prep.id ?? '');
      if (typeof prep.notice === 'string') setNoticeMsg(prep.notice);

      await postAuthed(user, '/api/v1/academy/live-lifecycle', {
        action: 'mark_connected',
        sessionId: createdSessionId,
        streamUrl: cleanUrl || undefined,
      });

      if (!cleanUrl && acquiredMedia && firebaseConfigured) {
        localStreamRef.current = acquiredMedia;
        setActiveBroadcastStream(acquiredMedia);
        setActiveBroadcastSessionId(createdSessionId);
        setActiveBroadcastTitle(cleanTitle);
        setConnectedPeers(0);
        setRecordingStats({ bytes: 0, elapsedSec: 0, overBudget: false });

        const token = await user.getIdToken();
        const { iceServers, turnAvailable } = await fetchAcademyIceServers(token);
        setBroadcasterTurnUnavailable(!turnAvailable);
        const broadcaster = new AcademyWebRtcBroadcaster(
          db,
          createdSessionId,
          acquiredMedia,
          count => setConnectedPeers(count),
          iceServers,
        );
        broadcaster.start();
        broadcasterRef.current = broadcaster;

        if (recordingSupport.supported) {
          const rec = new LocalTemporaryRecorder();
          const startRes = rec.start(acquiredMedia, {
            sessionId: createdSessionId,
            durationTarget,
            onChunkStats: stats => setRecordingStats(stats),
          });
          if (startRes.supported) {
            recorderRef.current = rec;
            setLocalRecordingActive(true);
          }
        }
      } else {
        acquiredMedia?.getTracks().forEach(t => t.stop());
      }

      setModal('none');
      setTitle('');
      setLessonId('');
      setStreamUrl('');
      onRefresh();
    } catch (err) {
      acquiredMedia?.getTracks().forEach(t => t.stop());
      if (createdSessionId) {
        await postAuthed(user, '/api/v1/academy/live-lifecycle', {
          action: 'connection_failed',
          sessionId: createdSessionId,
        }).catch(() => undefined);
      }
      setModal('prepare');
      setErrorMsg(err instanceof Error ? err.message : ui.liveConnectionFailedError);
    } finally {
      setBusy(false);
    }
  }

  async function endLive(session: LiveSessionRecord) {
    if (!user) return;
    setBusy(true);
    setErrorMsg(null);
    setUploadError(null);
    setUploadPercent(null);

    let capturedRecording: { blob: Blob; durationSec: number } | null = null;
    try {
      const rec = recorderRef.current;
      recorderRef.current = null;
      if (rec) {
        const stopped = await rec.stop();
        if (stopped && stopped.blob.size > 0) {
          capturedRecording = { blob: stopped.blob, durationSec: stopped.durationSec };
        }
      }
      if (activeBroadcastSessionId === session.id || !activeBroadcastSessionId) {
        stopLocalMediaResources();
      }

      const res = await postAuthed(user, '/api/v1/academy/live-lifecycle', {
        action: 'end',
        sessionId: session.id,
      });

      const endedSession: LiveSessionRecord = {
        ...session,
        status: 'ended',
        workflowState: String(res.workflowState ?? 'ended'),
      };

      if (capturedRecording) {
        // Hold privately in client memory + IndexedDB until owner explicitly clicks Save & Publish or Delete.
        setPendingLocalRecording({
          session: endedSession,
          blob: capturedRecording.blob,
          durationSec: capturedRecording.durationSec,
          uploadedUrl: null,
        });
        setConsentDialogOpen(true);
      } else if (res.workflowState === 'awaiting_consent') {
        setConsentSession({ ...endedSession, workflowState: 'awaiting_consent' });
      }
      onRefresh();
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : ui.liveConnectionFailedError);
    } finally {
      setBusy(false);
    }
  }

  async function saveAndPublishLocalRecording() {
    if (!user || !pendingLocalRecording) return;
    const { session, blob, durationSec, uploadedUrl } = pendingLocalRecording;
    if (blob.size <= 0 || blob.size > MAX_LOCAL_RECORDING_BYTES) {
      setUploadError(ui.liveUploadFailedMsg);
      return;
    }

    setBusy(true);
    setUploadError(null);
    try {
      let secureUrl = uploadedUrl || '';
      if (!secureUrl) {
        setUploadPercent(0);
        const prep = await postAuthed(user, '/api/v1/academy/replays/prepare-upload', {
          sessionId: session.id,
        });
        const params = prep.uploadParams as SignedUploadParams | undefined;
        if (!params || !params.uploadUrl || !params.signature) {
          throw new Error(ui.liveUploadFailedMsg);
        }
        const uploaded = await uploadBlobWithProgress(blob, params, pct => setUploadPercent(pct));
        secureUrl = uploaded.secureUrl;
        setPendingLocalRecording(prev => (prev ? { ...prev, uploadedUrl: secureUrl } : prev));
      }

      await postAuthed(user, '/api/v1/academy/replays/confirm-upload', {
        sessionId: session.id,
        videoUrl: secureUrl,
        durationSec,
      });

      await postAuthed(user, '/api/v1/academy/live-lifecycle', {
        action: 'consent_approve',
        sessionId: session.id,
      });

      await clearSessionTempRecording(session.id);
      setPendingLocalRecording(null);
      setConsentDialogOpen(false);
      setUploadPercent(null);
      onRefresh();
    } catch (err) {
      setUploadPercent(null);
      setUploadError(err instanceof Error ? err.message : ui.liveUploadFailedMsg);
    } finally {
      setBusy(false);
    }
  }

  function discardLocalRecording() {
    const sid = pendingLocalRecording?.session.id;
    recorderRef.current?.discard();
    recorderRef.current = null;
    if (sid) {
      void clearSessionTempRecording(sid);
    }
    setPendingLocalRecording(null);
    setConsentDialogOpen(false);
    setUploadPercent(null);
    setUploadError(null);
  }

  async function submitConsent(
    session: LiveSessionRecord,
    action: 'consent_approve' | 'consent_decline' | 'consent_dismiss' | 'consent_retry' | 'consent_cancel',
  ) {
    if (!user) return;
    setBusy(true);
    setErrorMsg(null);
    try {
      await postAuthed(user, '/api/v1/academy/live-lifecycle', {
        action,
        sessionId: session.id,
      });
      setConsentSession(null);
      onRefresh();
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : ui.consentSaveFailedMsg);
    } finally {
      setBusy(false);
    }
  }

  const activeSessionRecord: LiveSessionRecord | null = activeBroadcastSessionId
    ? (liveSessions.find(s => s.id === activeBroadcastSessionId) ?? {
        id: activeBroadcastSessionId,
        title: activeBroadcastTitle || ui.liveBroadcasterActiveTitle,
        teacherUid: user?.uid ?? '',
        teacherName: ownTeacherPage?.teacherName ?? '',
        teacherPhotoUrl: ownTeacherPage?.photoUrl ?? null,
        subjectId: teacherSubjectId,
        levelId,
        trackId: selectedTrack?.id ?? '',
        status: 'live',
        workflowState: 'live',
        broadcastMode: 'webrtc_p2p',
        streamUrl: '',
      })
    : null;

  const recordedMb = (recordingStats.bytes / (1024 * 1024)).toFixed(2);

  return (
    <div className="space-y-4" data-testid="academy-live-tab">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h2 className="text-lg font-black text-slate-100">
          {ui.tabLive} ({liveSessions.length})
        </h2>
        <button
          type="button"
          onClick={openStartPlus}
          className="min-h-12 rounded-xl bg-rose-600 px-4 py-2 text-xs font-bold text-white hover:bg-rose-500"
          data-testid="academy-live-plus-btn"
        >
          + {ui.liveStartPlus}
        </button>
      </div>

      {errorMsg && modal === 'none' ? (
        <div className="rounded-xl border border-rose-400/40 bg-rose-500/10 p-3 text-xs text-rose-200">{errorMsg}</div>
      ) : null}
      {noticeMsg && modal === 'none' ? (
        <div className="rounded-xl border border-teal-400/35 bg-teal-500/10 p-3 text-xs text-teal-100">{noticeMsg}</div>
      ) : null}

      {/* Broadcaster live camera preview + P2P connected peer counter + private recording meter */}
      {activeBroadcastStream && activeBroadcastSessionId ? (
        <div
          className="space-y-3 rounded-2xl border border-rose-400/45 bg-slate-900/90 p-4"
          data-testid="academy-live-broadcaster-panel"
        >
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="space-y-1">
              <p className="text-sm font-black text-slate-100">{ui.liveBroadcasterActiveTitle}</p>
              <p className="text-xs text-teal-300" data-testid="live-connected-peers">
                {ui.liveConnectedPeersLabel}: {connectedPeers} / {MAX_P2P_VIEWERS}
              </p>
              <p
                className={`text-xs font-semibold ${
                  recordingStats.overBudget ? 'text-amber-200' : 'text-emerald-200'
                }`}
                data-testid="live-recording-meter"
              >
                {localRecordingActive
                  ? `REC • ${recordingStats.elapsedSec}s • ${recordedMb} / 95 MB`
                  : ui.liveRecordingUnsupportedNotice}
              </p>
              {broadcasterTurnUnavailable ? (
                <p
                  className="rounded-lg border border-amber-400/40 bg-amber-500/10 px-2.5 py-1.5 text-[11px] font-medium text-amber-200"
                  data-testid="live-broadcaster-turn-warning"
                >
                  {ui.liveTurnUnavailableWarning}
                </p>
              ) : null}
            </div>
            {activeSessionRecord ? (
              <button
                type="button"
                disabled={busy}
                onClick={() => void endLive(activeSessionRecord)}
                className="min-h-12 rounded-xl bg-rose-600 px-4 text-xs font-bold text-white"
                data-testid="live-end-btn"
              >
                {ui.liveEndBtn}
              </button>
            ) : null}
          </div>
          <video
            ref={previewVideoRef}
            autoPlay
            muted
            playsInline
            className="max-h-60 w-full rounded-xl bg-black object-cover"
          />
        </div>
      ) : null}

      {/* Pending private local recording banner if teacher chose "Later (keep private)" */}
      {pendingLocalRecording && !consentDialogOpen ? (
        <div
          className="flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-violet-400/40 bg-violet-500/10 p-4"
          data-testid="pending-local-recording-banner"
        >
          <div>
            <p className="text-xs font-bold text-slate-100">{ui.consentPromptTitle}</p>
            <p className="mt-1 text-xs text-violet-200">{pendingLocalRecording.session.title}</p>
          </div>
          <button
            type="button"
            onClick={() => setConsentDialogOpen(true)}
            className="min-h-11 rounded-xl bg-emerald-600 px-4 text-xs font-bold text-white"
          >
            {ui.consentApproveBtn}
          </button>
        </div>
      ) : null}

      {pendingConsents.map(p => (
        <button
          key={p.id}
          type="button"
          onClick={() => setConsentSession(p)}
          className="w-full rounded-2xl border border-violet-400/40 bg-violet-500/10 p-4 text-start"
          data-testid={`pending-consent-${p.id}`}
        >
          <p className="text-xs font-bold text-slate-100">
            {p.workflowState === 'save_failed' ? ui.consentSaveFailedMsg : ui.consentPromptTitle}
          </p>
          <p className="mt-1 text-xs text-violet-200">{p.title}</p>
        </button>
      ))}

      {liveSessions.length === 0 ? (
        <div
          className="rounded-2xl border border-white/10 bg-white/[.03] p-8 text-center"
          data-testid="academy-live-empty"
        >
          <p className="text-base font-bold text-slate-100">{ui.liveEmpty}</p>
          <p className="mt-2 text-xs text-slate-400">{ui.liveNoReplayNotice}</p>
        </div>
      ) : (
        <div className="grid gap-3 sm:grid-cols-2">
          {liveSessions.map(s => {
            const isOwner = Boolean(user && s.teacherUid === user.uid);
            const initials = (s.teacherName || 'P').slice(0, 2).toUpperCase();
            return (
              <article
                key={s.id}
                className="space-y-3 rounded-2xl border border-rose-400/35 bg-slate-900/70 p-4"
                data-testid={`live-card-${s.id}`}
              >
                <div className="flex items-center gap-3">
                  <button
                    type="button"
                    onClick={() => onOpenTeacher(s.teacherUid)}
                    className="grid h-11 w-11 shrink-0 place-items-center overflow-hidden rounded-full bg-blue-500/20 text-sm font-black text-blue-200"
                  >
                    {s.teacherPhotoUrl && isSafeHttpsUrl(s.teacherPhotoUrl) ? (
                      // eslint-disable-next-line @next/next/no-img-element
                      <img src={s.teacherPhotoUrl} alt={s.teacherName} className="h-full w-full object-cover" />
                    ) : (
                      initials
                    )}
                  </button>
                  <div className="min-w-0 flex-1">
                    <button
                      type="button"
                      onClick={() => onOpenTeacher(s.teacherUid)}
                      className="truncate text-sm font-bold text-blue-300 hover:underline"
                    >
                      {s.teacherName || ui.teacherWaitingTitle}
                    </button>
                    <p className="text-[11px] text-teal-300">
                      {[s.subjectId, s.levelId, s.trackId].filter(Boolean).join(' • ')}
                    </p>
                  </div>
                  <span className="rounded-lg bg-rose-600 px-2 py-1 text-[10px] font-black text-white">
                    {ui.liveBadge}
                  </span>
                </div>
                <p className="text-sm font-bold text-slate-100">{s.title}</p>
                <div className="flex flex-wrap items-center justify-between gap-2">
                  {typeof s.viewerCount === 'number' && s.viewerCount >= 0 ? (
                    <span className="text-xs text-slate-400">
                      {s.viewerCount} {ui.liveViewersSuffix}
                    </span>
                  ) : (
                    <span className="text-[11px] text-slate-400">
                      {s.broadcastMode === 'webrtc_p2p' || !s.streamUrl ? `WebRTC P2P (${MAX_P2P_VIEWERS} max)` : 'HTTPS'}
                    </span>
                  )}
                  <div className="flex gap-2">
                    {isOwner ? (
                      <button
                        type="button"
                        disabled={busy}
                        onClick={() => void endLive(s)}
                        className="min-h-11 rounded-xl border border-rose-400/40 px-3 py-1.5 text-xs font-bold text-rose-200"
                      >
                        {ui.liveEndBtn}
                      </button>
                    ) : null}
                    <button
                      type="button"
                      onClick={() => setWatching(s)}
                      className="min-h-11 rounded-xl bg-blue-600 px-4 py-1.5 text-xs font-bold text-white"
                      data-testid={`live-watch-btn-${s.id}`}
                    >
                      {ui.liveWatchBtn}
                    </button>
                  </div>
                </div>
              </article>
            );
          })}
        </div>
      )}

      {/* Create Teacher Page modal */}
      {modal === 'create_page' ? (
        <div className="fixed inset-0 z-50 grid place-items-center bg-black/75 p-4">
          <div className="w-full max-w-md space-y-4 rounded-2xl border border-white/15 bg-slate-900 p-5">
            <h3 className="text-base font-black text-slate-100">{ui.teacherPageCreateTitle}</h3>
            <input
              value={pageName}
              onChange={e => setPageName(e.target.value)}
              placeholder={ui.teacherPageNameLabel}
              className="min-h-11 w-full rounded-xl border border-white/15 bg-slate-950 px-3 text-sm text-slate-100"
              data-testid="teacher-page-name-input"
            />
            <select
              value={pageSubjectId}
              onChange={e => setPageSubjectId(e.target.value)}
              className="min-h-11 w-full rounded-xl border border-white/15 bg-slate-950 px-3 text-sm text-slate-100"
            >
              {catalog.subjects.map(s => (
                <option key={s.id} value={s.id}>
                  {s.id} — {formatLocalizedLabel(s.label, lang, s.id)}
                </option>
              ))}
            </select>
            <input
              value={pagePhotoUrl}
              onChange={e => setPagePhotoUrl(e.target.value)}
              placeholder={ui.teacherPagePhotoOptional}
              className="min-h-11 w-full rounded-xl border border-white/15 bg-slate-950 px-3 text-sm text-slate-100"
            />
            {errorMsg ? <p className="text-xs text-rose-300">{errorMsg}</p> : null}
            <div className="flex justify-end gap-2">
              <button
                type="button"
                onClick={() => setModal('none')}
                className="min-h-11 rounded-xl border border-white/15 px-4 text-xs text-slate-300"
              >
                {ui.cancelLabel}
              </button>
              <button
                type="button"
                disabled={busy}
                onClick={() => void saveTeacherPage()}
                className="min-h-11 rounded-xl bg-blue-600 px-4 text-xs font-bold text-white"
                data-testid="teacher-page-save-btn"
              >
                {ui.teacherPageSaveBtn}
              </button>
            </div>
          </div>
        </div>
      ) : null}

      {/* Waiting verification modal */}
      {modal === 'waiting' ? (
        <div className="fixed inset-0 z-50 grid place-items-center bg-black/75 p-4">
          <div className="w-full max-w-md space-y-4 rounded-2xl border border-white/15 bg-slate-900 p-5">
            <h3 className="text-base font-black text-slate-100">{ui.teacherWaitingTitle}</h3>
            <p className="text-sm leading-6 text-slate-300">{ui.teacherWaitingBody}</p>
            <div className="flex justify-end gap-2">
              <a
                href="/teacher/apply"
                className="grid min-h-11 place-items-center rounded-xl bg-blue-600 px-4 text-xs font-bold text-white"
              >
                {ui.teacherPageSaveBtn}
              </a>
              <button
                type="button"
                onClick={() => setModal('none')}
                className="min-h-11 rounded-xl border border-white/15 px-4 text-xs text-slate-300"
              >
                {ui.closeLabel}
              </button>
            </div>
          </div>
        </div>
      ) : null}

      {/* Prepare / Connecting modal */}
      {modal === 'prepare' || modal === 'connecting' ? (
        <div className="fixed inset-0 z-50 grid place-items-center bg-black/75 p-4">
          <div className="max-h-[90vh] w-full max-w-md space-y-3 overflow-y-auto rounded-2xl border border-white/15 bg-slate-900 p-5">
            <h3 className="text-base font-black text-slate-100">{ui.liveStartPlus}</h3>
            <div className="space-y-1.5 rounded-xl border border-teal-400/30 bg-teal-500/10 p-3 text-xs text-teal-100">
              <p>{ui.liveP2pNotice}</p>
              <p className={recordingSupport.supported ? 'text-emerald-200' : 'text-amber-200'}>
                {recordingSupport.supported ? ui.liveRecordingReadyNotice : ui.liveRecordingUnsupportedNotice}
              </p>
            </div>
            <input
              value={title}
              onChange={e => setTitle(e.target.value)}
              placeholder={ui.liveFormTitle}
              className="min-h-11 w-full rounded-xl border border-white/15 bg-slate-950 px-3 text-sm text-slate-100"
              data-testid="live-title-input"
            />
            <select
              value={levelId}
              onChange={e => {
                setLevelId(e.target.value);
                setTrackId('');
                setLessonId('');
              }}
              className="min-h-11 w-full rounded-xl border border-white/15 bg-slate-950 px-3 text-sm text-slate-100"
            >
              {catalog.levels.map(l => (
                <option key={l.id} value={l.id}>
                  {l.id}
                </option>
              ))}
            </select>
            {tracks.length > 1 ? (
              <select
                value={selectedTrack?.id ?? ''}
                onChange={e => {
                  setTrackId(e.target.value);
                  setLessonId('');
                }}
                className="min-h-11 w-full rounded-xl border border-white/15 bg-slate-950 px-3 text-sm text-slate-100"
              >
                {tracks.map(t => (
                  <option key={t.id} value={t.id}>
                    {t.id} — {formatLocalizedLabel(t.label, lang, t.id)}
                  </option>
                ))}
              </select>
            ) : null}
            {pathLessons.length > 0 ? (
              <select
                value={lessonId}
                onChange={e => setLessonId(e.target.value)}
                className="min-h-11 w-full rounded-xl border border-white/15 bg-slate-950 px-3 text-sm text-slate-100"
              >
                <option value="">{ui.liveFormNoLesson}</option>
                {pathLessons.map(l => (
                  <option key={l.id} value={l.id}>
                    {l.order}. {l.title}
                  </option>
                ))}
              </select>
            ) : null}

            {/* Adaptive bitrate duration presets keeping replay <= 95 MB */}
            <div className="flex flex-wrap gap-2">
              {DURATION_PRESETS.map(preset => (
                <button
                  key={String(preset)}
                  type="button"
                  onClick={() => setDurationTarget(preset)}
                  className={`min-h-10 rounded-xl border px-3 text-xs font-bold ${
                    durationTarget === preset
                      ? 'border-blue-400 bg-blue-600 text-white'
                      : 'border-white/15 text-slate-300'
                  }`}
                  data-testid={`live-duration-preset-${String(preset)}`}
                >
                  {preset === 'auto' ? 'Auto' : `${preset} min`}
                </button>
              ))}
            </div>

            <input
              value={streamUrl}
              onChange={e => setStreamUrl(e.target.value)}
              placeholder={ui.liveFormStreamUrlOptional}
              className="min-h-11 w-full rounded-xl border border-white/15 bg-slate-950 px-3 text-sm text-slate-100"
            />
            {modal === 'connecting' ? <p className="text-xs text-teal-300">{ui.liveConnectingLabel}</p> : null}
            {errorMsg ? <p className="text-xs text-rose-300">{errorMsg}</p> : null}
            <div className="flex justify-end gap-2">
              <button
                type="button"
                disabled={busy}
                onClick={() => setModal('none')}
                className="min-h-11 rounded-xl border border-white/15 px-4 text-xs text-slate-300"
              >
                {ui.cancelLabel}
              </button>
              <button
                type="button"
                disabled={busy}
                onClick={() => void startLiveSession()}
                className="min-h-11 rounded-xl bg-rose-600 px-4 text-xs font-bold text-white"
                data-testid="live-start-submit-btn"
              >
                {ui.liveStartButton}
              </button>
            </div>
          </div>
        </div>
      ) : null}

      {/* Owner-only post-end local recording consent + progress modal */}
      {consentDialogOpen && pendingLocalRecording ? (
        <div className="fixed inset-0 z-50 grid place-items-center bg-black/75 p-4" data-testid="local-replay-consent-modal">
          <div className="w-full max-w-md space-y-4 rounded-2xl border border-white/15 bg-slate-900 p-5">
            <h3 className="text-base font-black text-slate-100">{pendingLocalRecording.session.title}</h3>
            <p className="text-sm text-slate-200">{ui.consentPromptTitle}</p>
            <p className="text-xs text-slate-400">
              {(pendingLocalRecording.blob.size / (1024 * 1024)).toFixed(2)} MB • {pendingLocalRecording.durationSec}s
            </p>
            {uploadPercent !== null ? (
              <div className="space-y-1.5">
                <div className="flex justify-between text-xs text-teal-300">
                  <span>{ui.liveUploadingLabel}</span>
                  <span>{uploadPercent}%</span>
                </div>
                <div className="h-2 overflow-hidden rounded-full bg-slate-800">
                  <div className="h-full bg-emerald-500 transition-all" style={{ width: `${uploadPercent}%` }} />
                </div>
              </div>
            ) : null}
            {uploadError ? <p className="text-xs text-rose-300">{uploadError}</p> : null}
            <div className="flex flex-wrap justify-end gap-2">
              <button
                type="button"
                disabled={busy}
                onClick={() => setConsentDialogOpen(false)}
                className="min-h-11 rounded-xl border border-white/15 px-3 text-xs text-slate-300"
              >
                {ui.consentDismissBtn}
              </button>
              <button
                type="button"
                disabled={busy}
                onClick={discardLocalRecording}
                className="min-h-11 rounded-xl border border-rose-400/40 px-3 text-xs font-bold text-rose-200"
                data-testid="live-consent-decline-btn"
              >
                {ui.consentDeclineBtn}
              </button>
              <button
                type="button"
                disabled={busy}
                onClick={() => void saveAndPublishLocalRecording()}
                className="min-h-11 rounded-xl bg-emerald-600 px-4 text-xs font-bold text-white"
                data-testid="live-consent-approve-btn"
              >
                {uploadError ? ui.consentRetryBtn : ui.consentApproveBtn}
              </button>
            </div>
          </div>
        </div>
      ) : null}

      {/* Owner-only server-side pending consent modal */}
      {consentSession ? (
        <div className="fixed inset-0 z-50 grid place-items-center bg-black/75 p-4">
          <div className="w-full max-w-md space-y-4 rounded-2xl border border-white/15 bg-slate-900 p-5">
            <h3 className="text-base font-black text-slate-100">{consentSession.title}</h3>
            <p className="text-sm text-slate-200">
              {consentSession.workflowState === 'save_failed' ? ui.consentSaveFailedMsg : ui.consentPromptTitle}
            </p>
            {errorMsg ? <p className="text-xs text-rose-300">{errorMsg}</p> : null}
            <div className="flex flex-wrap justify-end gap-2">
              {consentSession.workflowState !== 'save_failed' ? (
                <button
                  type="button"
                  disabled={busy}
                  onClick={() => void submitConsent(consentSession, 'consent_dismiss')}
                  className="min-h-11 rounded-xl border border-white/15 px-3 text-xs text-slate-300"
                >
                  {ui.consentDismissBtn}
                </button>
              ) : null}
              <button
                type="button"
                disabled={busy}
                onClick={() =>
                  void submitConsent(
                    consentSession,
                    consentSession.workflowState === 'save_failed' ? 'consent_cancel' : 'consent_decline',
                  )
                }
                className="min-h-11 rounded-xl border border-rose-400/40 px-3 text-xs font-bold text-rose-200"
              >
                {consentSession.workflowState === 'save_failed' ? ui.cancelLabel : ui.consentDeclineBtn}
              </button>
              <button
                type="button"
                disabled={busy}
                onClick={() =>
                  void submitConsent(
                    consentSession,
                    consentSession.workflowState === 'save_failed' ? 'consent_retry' : 'consent_approve',
                  )
                }
                className="min-h-11 rounded-xl bg-emerald-600 px-4 text-xs font-bold text-white"
              >
                {consentSession.workflowState === 'save_failed' ? ui.consentRetryBtn : ui.consentApproveBtn}
              </button>
            </div>
          </div>
        </div>
      ) : null}

      {/* Watch live modal (WebRTC P2P or external HTTPS stream) */}
      {watching ? (
        <div className="fixed inset-0 z-50 grid place-items-center bg-black/80 p-4" data-testid="live-watch-modal">
          <div className="w-full max-w-2xl space-y-4 rounded-2xl border border-white/15 bg-slate-900 p-5">
            <div className="flex items-start justify-between gap-2">
              <div>
                <h3 className="text-base font-black text-slate-100">{watching.title}</h3>
                <p className="text-xs text-teal-300">
                  {[watching.teacherName, watching.subjectId, watching.levelId, watching.trackId].filter(Boolean).join(' • ')}
                </p>
              </div>
              <button
                type="button"
                onClick={() => setWatching(null)}
                className="min-h-11 rounded-xl border border-white/15 px-3 text-xs text-slate-200"
                data-testid="live-watch-close-btn"
              >
                {ui.closeLabel}
              </button>
            </div>
            {watching.broadcastMode === 'webrtc_p2p' || !watching.streamUrl ? (
              <div className="space-y-3">
                <video
                  ref={remoteVideoRef}
                  autoPlay
                  playsInline
                  controls
                  className="max-h-96 w-full rounded-xl bg-black"
                  data-testid="live-remote-video"
                />
                {!remoteStream && !viewerError ? (
                  <p className="text-center text-xs text-teal-200">
                    {viewerState === 'connected' ? ui.liveViewerWaitHost : ui.liveViewerConnecting}
                  </p>
                ) : null}
                {viewerTurnUnavailable ? (
                  <p
                    className="rounded-xl border border-amber-400/40 bg-amber-500/10 p-2.5 text-center text-[11px] font-medium text-amber-200"
                    data-testid="live-viewer-turn-warning"
                  >
                    {ui.liveTurnUnavailableWarning}
                  </p>
                ) : null}
                {viewerError ? (
                  <p className="rounded-xl border border-rose-400/40 bg-rose-500/10 p-3 text-center text-xs text-rose-200">
                    {viewerError}
                  </p>
                ) : null}
              </div>
            ) : isPlayableMediaUrl(watching.streamUrl) ? (
              <video controls autoPlay src={watching.streamUrl} className="max-h-96 w-full rounded-xl bg-black" />
            ) : (
              <div className="rounded-xl bg-slate-950 p-6 text-center text-xs text-slate-300">
                {watching.streamUrl && isSafeHttpsUrl(watching.streamUrl) ? (
                  <a
                    href={watching.streamUrl}
                    target="_blank"
                    rel="noopener noreferrer"
                    className="inline-block rounded-xl bg-blue-600 px-4 py-2 font-bold text-white"
                  >
                    {ui.liveWatchBtn}
                  </a>
                ) : (
                  ui.openLinkError
                )}
              </div>
            )}
          </div>
        </div>
      ) : null}
    </div>
  );
}
