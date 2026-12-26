'use client';

import { useState } from 'react';
import { User } from 'firebase/auth';
import {
  AcademySubject,
  filterPublishedLiveReplays,
  formatLocalizedLabel,
  isPlayableMediaUrl,
  isSafeHttpsUrl,
  LiveSessionRecord,
  ReplayVideoRecord,
  TeacherPageRecord,
} from '@/lib/academy/catalog';
import { AcademyLang, AcademyUiStrings } from '@/lib/academy/i18n';

interface Props {
  teacherUid: string;
  teacherPage: TeacherPageRecord | null;
  liveSessions: LiveSessionRecord[];
  allReplays: ReplayVideoRecord[];
  subjects?: AcademySubject[];
  user: User | null;
  ui: AcademyUiStrings;
  lang: AcademyLang;
  onBack: () => void;
  onRefresh: () => void;
}

export default function AcademyTeacherPage({
  teacherUid,
  teacherPage,
  liveSessions,
  allReplays,
  subjects,
  user,
  ui,
  lang,
  onBack,
  onRefresh,
}: Props) {
  const [playing, setPlaying] = useState<ReplayVideoRecord | null>(null);
  const [errMsg, setErrMsg] = useState<string | null>(null);
  const [busyId, setBusyId] = useState<string | null>(null);
  const [editOpen, setEditOpen] = useState(false);
  const [editSaving, setEditSaving] = useState(false);
  const [editName, setEditName] = useState(teacherPage?.teacherName ?? '');
  const [editSubjectId, setEditSubjectId] = useState(teacherPage?.subjectId || 'MATH');
  const [editPhotoUrl, setEditPhotoUrl] = useState(teacherPage?.photoUrl ?? '');

  const isOwner = Boolean(user && user.uid === teacherUid);
  const activeLive = liveSessions.find(s => s.teacherUid === teacherUid && s.status === 'live') ?? null;
  const teacherReplays = filterPublishedLiveReplays(allReplays).filter(r => r.ownerUid === teacherUid);
  const displayName =
    teacherPage?.teacherName || activeLive?.teacherName || teacherReplays[0]?.teacherName || teacherUid;
  const subjectId =
    teacherPage?.subjectId || activeLive?.subjectId || teacherReplays[0]?.subjectId || '';
  const localizedSubject = subjectId
    ? formatLocalizedLabel(subjects?.find(s => s.id === subjectId)?.label, lang, subjectId)
    : '';

  async function saveProfileEdits() {
    if (!user) return;
    setEditSaving(true);
    setErrMsg(null);
    try {
      const token = await user.getIdToken();
      const res = await fetch('/api/v1/academy/teacher-page', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
        body: JSON.stringify({
          teacherName: editName.trim(),
          subjectId: editSubjectId,
          photoUrl: editPhotoUrl.trim(),
        }),
      });
      const json = (await res.json().catch(() => ({}))) as {
        ok?: boolean;
        error?: string | { message?: string };
      };
      if (!res.ok || json.ok === false) {
        const msg = typeof json.error === 'string' ? json.error : json.error?.message || `HTTP ${res.status}`;
        throw new Error(msg);
      }
      setEditOpen(false);
      onRefresh();
    } catch (err) {
      setErrMsg(err instanceof Error ? err.message : ui.openLinkError);
    } finally {
      setEditSaving(false);
    }
  }

  async function deleteReplay(replayId: string) {
    if (!user) return;
    setBusyId(replayId);
    setErrMsg(null);
    try {
      const token = await user.getIdToken();
      const res = await fetch('/api/v1/academy/replays/delete', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
        body: JSON.stringify({ replayId }),
      });
      const json = (await res.json().catch(() => ({}))) as {
        ok?: boolean;
        error?: string | { message?: string };
      };
      if (!res.ok || json.ok === false) {
        const msg = typeof json.error === 'string' ? json.error : json.error?.message || `HTTP ${res.status}`;
        throw new Error(msg);
      }
      onRefresh();
    } catch (err) {
      setErrMsg(err instanceof Error ? err.message : ui.openLinkError);
    } finally {
      setBusyId(null);
    }
  }

  return (
    <div className="space-y-5" data-testid="academy-teacher-page">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <button
          type="button"
          onClick={onBack}
          className="min-h-11 rounded-xl border border-white/15 px-4 text-xs font-bold text-blue-300"
        >
          {ui.backLabel}
        </button>
        {isOwner ? (
          <button
            type="button"
            onClick={() => {
              setEditName(teacherPage?.teacherName || displayName);
              setEditSubjectId(subjectId || 'MATH');
              setEditPhotoUrl(teacherPage?.photoUrl ?? '');
              setEditOpen(true);
            }}
            className="min-h-11 rounded-xl border border-blue-400/40 px-4 text-xs font-bold text-blue-200"
            data-testid="teacher-page-edit-btn"
          >
            {ui.teacherPageEditBtn}
          </button>
        ) : null}
      </div>

      <div className="flex items-center gap-4 rounded-2xl border border-white/10 bg-slate-900/70 p-5">
        <div className="grid h-16 w-16 shrink-0 place-items-center overflow-hidden rounded-2xl bg-blue-500/20 text-xl font-black text-blue-200">
          {teacherPage?.photoUrl && isSafeHttpsUrl(teacherPage.photoUrl) ? (
            // eslint-disable-next-line @next/next/no-img-element
            <img src={teacherPage.photoUrl} alt={displayName} className="h-full w-full object-cover" />
          ) : (
            displayName.slice(0, 2).toUpperCase()
          )}
        </div>
        <div className="min-w-0 flex-1">
          <h2 className="text-xl font-black text-slate-100">{displayName}</h2>
          {localizedSubject ? <p className="text-sm font-semibold text-teal-300">{localizedSubject}</p> : null}
        </div>
      </div>

      {errMsg ? (
        <div className="rounded-xl border border-rose-400/40 bg-rose-500/10 p-3 text-xs text-rose-200">{errMsg}</div>
      ) : null}

      <section className="space-y-2">
        <h3 className="text-sm font-bold text-slate-100">{ui.teacherCurrentLive}</h3>
        {!activeLive ? (
          <p className="text-xs text-slate-400">{ui.teacherNoCurrentLive}</p>
        ) : (
          <div className="rounded-2xl border border-rose-400/35 bg-rose-500/10 p-4">
            <span className="rounded bg-rose-600 px-2 py-0.5 text-[10px] font-black text-white">{ui.liveBadge}</span>
            <p className="mt-2 text-sm font-bold text-slate-100">{activeLive.title}</p>
          </div>
        )}
      </section>

      <section className="space-y-3">
        <h3 className="text-sm font-bold text-slate-100">
          {ui.teacherPublishedReplays} ({teacherReplays.length})
        </h3>
        {teacherReplays.length === 0 ? (
          <div className="rounded-2xl border border-white/10 bg-white/[.03] p-6 text-center text-xs text-slate-400">
            {ui.videoEmpty}
          </div>
        ) : (
          <div className="grid gap-3 sm:grid-cols-2">
            {teacherReplays.map(r => (
              <article key={r.id} className="space-y-2 rounded-2xl border border-white/10 bg-slate-900/60 p-4">
                <p className="text-sm font-bold text-slate-100">{r.title}</p>
                <p className="text-[11px] text-slate-400">
                  {[r.subjectId, r.levelId, r.trackId].filter(Boolean).join(' • ')}
                </p>
                <div className="flex flex-wrap gap-2">
                  <button
                    type="button"
                    onClick={() => setPlaying(r)}
                    className="min-h-10 rounded-xl bg-teal-600 px-3 text-xs font-bold text-white"
                  >
                    {ui.videoPlayBtn}
                  </button>
                  {isOwner ? (
                    <button
                      type="button"
                      disabled={busyId === r.id}
                      onClick={() => void deleteReplay(r.id)}
                      className="min-h-10 rounded-xl border border-rose-400/40 px-3 text-xs font-bold text-rose-200"
                    >
                      {ui.teacherDeleteReplayBtn}
                    </button>
                  ) : null}
                </div>
              </article>
            ))}
          </div>
        )}
      </section>

      {editOpen && isOwner ? (
        <div className="fixed inset-0 z-50 grid place-items-center bg-black/75 p-4">
          <div className="w-full max-w-md space-y-4 rounded-2xl border border-white/15 bg-slate-900 p-5">
            <h3 className="text-base font-black text-slate-100">{ui.teacherPageEditTitle}</h3>
            <input
              value={editName}
              onChange={e => setEditName(e.target.value)}
              placeholder={ui.teacherPageNameLabel}
              className="min-h-11 w-full rounded-xl border border-white/15 bg-slate-950 px-3 text-sm text-slate-100"
              data-testid="teacher-page-edit-name-input"
            />
            <select
              value={editSubjectId}
              onChange={e => setEditSubjectId(e.target.value)}
              className="min-h-11 w-full rounded-xl border border-white/15 bg-slate-950 px-3 text-sm text-slate-100"
            >
              {(subjects && subjects.length > 0
                ? subjects.map(s => ({ id: s.id, label: formatLocalizedLabel(s.label, lang, s.id) }))
                : ['MATH', 'FR', 'EN', 'PC', 'SVT'].map(sid => ({ id: sid, label: formatLocalizedLabel(null, lang, sid) }))
              ).map(opt => (
                <option key={opt.id} value={opt.id}>
                  {opt.label}
                </option>
              ))}
            </select>
            <input
              value={editPhotoUrl}
              onChange={e => setEditPhotoUrl(e.target.value)}
              placeholder={ui.teacherPagePhotoOptional}
              className="min-h-11 w-full rounded-xl border border-white/15 bg-slate-950 px-3 text-sm text-slate-100"
            />
            <div className="flex justify-end gap-2">
              <button
                type="button"
                disabled={editSaving}
                onClick={() => setEditOpen(false)}
                className="min-h-11 rounded-xl border border-white/15 px-4 text-xs text-slate-300"
              >
                {ui.cancelLabel}
              </button>
              <button
                type="button"
                disabled={editSaving}
                onClick={() => void saveProfileEdits()}
                className="min-h-11 rounded-xl bg-blue-600 px-4 text-xs font-bold text-white"
                data-testid="teacher-page-edit-save-btn"
              >
                {ui.teacherPageSaveBtn}
              </button>
            </div>
          </div>
        </div>
      ) : null}

      {playing ? (
        <div className="fixed inset-0 z-50 grid place-items-center bg-black/80 p-4">
          <div className="w-full max-w-2xl space-y-4 rounded-2xl border border-white/15 bg-slate-900 p-5">
            <div className="flex items-start justify-between gap-2">
              <h3 className="text-base font-black text-slate-100">{playing.title}</h3>
              <button
                type="button"
                onClick={() => setPlaying(null)}
                className="min-h-10 rounded-xl border border-white/15 px-3 text-xs text-slate-200"
              >
                {ui.closeLabel}
              </button>
            </div>
            {isPlayableMediaUrl(playing.mediaUrl) ? (
              <video controls autoPlay src={playing.mediaUrl} className="max-h-96 w-full rounded-xl bg-black" />
            ) : isSafeHttpsUrl(playing.mediaUrl) ? (
              <a
                href={playing.mediaUrl}
                target="_blank"
                rel="noopener noreferrer"
                className="inline-block rounded-xl bg-teal-600 px-4 py-2 text-xs font-bold text-white"
              >
                {ui.videoPlayBtn}
              </a>
            ) : (
              <p className="text-xs text-slate-400">{ui.openLinkError}</p>
            )}
          </div>
        </div>
      ) : null}
    </div>
  );
}
