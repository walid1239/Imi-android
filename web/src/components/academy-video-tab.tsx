'use client';

import { useMemo, useState } from 'react';
import {
  AcademyCatalog,
  filterPublishedLiveReplays,
  isPlayableMediaUrl,
  isSafeHttpsUrl,
  ReplayVideoRecord,
  tracksForLevel,
} from '@/lib/academy/catalog';
import { AcademyUiStrings } from '@/lib/academy/i18n';

interface Props {
  catalog: AcademyCatalog;
  ui: AcademyUiStrings;
  replays: ReplayVideoRecord[];
  onOpenTeacher: (uid: string) => void;
}

/**
 * Vidéo tab displays exclusively owner-approved `live_replay` records.
 * NO upload button and NO manual URL input are permitted inside this tab.
 */
export default function AcademyVideoTab({ catalog, ui, replays, onOpenTeacher }: Props) {
  const [query, setQuery] = useState('');
  const [subjectId, setSubjectId] = useState('');
  const [levelId, setLevelId] = useState('');
  const [trackId, setTrackId] = useState('');
  const [ownerUid, setOwnerUid] = useState('');
  const [playing, setPlaying] = useState<ReplayVideoRecord | null>(null);

  const eligible = useMemo(() => filterPublishedLiveReplays(replays), [replays]);
  const tracks = useMemo(() => (levelId ? tracksForLevel(catalog, levelId) : []), [catalog, levelId]);

  const teachers = useMemo(() => {
    const map = new Map<string, string>();
    for (const r of eligible) {
      if (!map.has(r.ownerUid)) map.set(r.ownerUid, r.teacherName || r.ownerUid);
    }
    return Array.from(map.entries());
  }, [eligible]);

  const filtered = useMemo(() => {
    const q = query.trim().toLowerCase();
    return eligible.filter(r => {
      if (subjectId && r.subjectId.toUpperCase() !== subjectId) return false;
      if (levelId && r.levelId.toUpperCase() !== levelId) return false;
      if (trackId && r.trackId.toUpperCase() !== trackId) return false;
      if (ownerUid && r.ownerUid !== ownerUid) return false;
      if (!q) return true;
      return (
        r.title.toLowerCase().includes(q) ||
        r.teacherName.toLowerCase().includes(q) ||
        r.subjectId.toLowerCase().includes(q) ||
        r.levelId.toLowerCase().includes(q)
      );
    });
  }, [eligible, query, subjectId, levelId, trackId, ownerUid]);

  return (
    <div className="space-y-4" data-testid="academy-video-tab">
      <div className="rounded-xl border border-blue-400/25 bg-blue-500/5 px-4 py-3 text-xs text-slate-300">
        {ui.videoNoUploadNote}
      </div>

      <div className="grid gap-2 sm:grid-cols-2 lg:grid-cols-4">
        <input
          value={query}
          onChange={e => setQuery(e.target.value)}
          placeholder={ui.videoSearchHint}
          className="min-h-11 rounded-xl border border-white/15 bg-slate-950 px-3 text-sm text-slate-100"
          data-testid="video-search-input"
        />
        <select
          value={subjectId}
          onChange={e => setSubjectId(e.target.value)}
          className="min-h-11 rounded-xl border border-white/15 bg-slate-950 px-3 text-sm text-slate-100"
        >
          <option value="">{ui.labelSubject}: {ui.videoFilterAll}</option>
          {catalog.subjects.map(s => (
            <option key={s.id} value={s.id}>{s.id}</option>
          ))}
        </select>
        <select
          value={levelId}
          onChange={e => {
            setLevelId(e.target.value);
            setTrackId('');
          }}
          className="min-h-11 rounded-xl border border-white/15 bg-slate-950 px-3 text-sm text-slate-100"
        >
          <option value="">{ui.labelLevel}: {ui.videoFilterAll}</option>
          {catalog.levels.map(l => (
            <option key={l.id} value={l.id}>{l.id}</option>
          ))}
        </select>
        {teachers.length > 1 ? (
          <select
            value={ownerUid}
            onChange={e => setOwnerUid(e.target.value)}
            className="min-h-11 rounded-xl border border-white/15 bg-slate-950 px-3 text-sm text-slate-100"
          >
            <option value="">{ui.videoFilterAll}</option>
            {teachers.map(([uid, name]) => (
              <option key={uid} value={uid}>{name}</option>
            ))}
          </select>
        ) : null}
      </div>

      {tracks.length > 1 ? (
        <div className="flex flex-wrap gap-2">
          <button
            type="button"
            onClick={() => setTrackId('')}
            className={`min-h-10 rounded-xl border px-3 text-xs ${!trackId ? 'border-blue-400 bg-blue-600/20 text-blue-200' : 'border-white/10 text-slate-300'}`}
          >
            {ui.videoFilterAll}
          </button>
          {tracks.map(tr => (
            <button
              key={tr.id}
              type="button"
              onClick={() => setTrackId(tr.id)}
              className={`min-h-10 rounded-xl border px-3 text-xs ${trackId === tr.id ? 'border-blue-400 bg-blue-600/20 text-blue-200' : 'border-white/10 text-slate-300'}`}
            >
              {tr.id}
            </button>
          ))}
        </div>
      ) : null}

      {filtered.length === 0 ? (
        <div
          className="rounded-2xl border border-white/10 bg-white/[.03] p-8 text-center"
          data-testid="academy-video-empty"
        >
          <p className="text-base font-bold text-slate-100">{ui.videoEmpty}</p>
          <p className="mt-2 text-xs text-slate-400">{ui.videoNoUploadNote}</p>
        </div>
      ) : (
        <div className="grid gap-3 sm:grid-cols-2">
          {filtered.map(r => (
            <article
              key={r.id}
              className="flex gap-3 rounded-2xl border border-white/10 bg-slate-900/70 p-3"
              data-testid={`video-card-${r.id}`}
            >
              <button
                type="button"
                onClick={() => setPlaying(r)}
                className="grid h-20 w-24 shrink-0 place-items-center overflow-hidden rounded-xl bg-blue-500/15 text-blue-300"
              >
                {r.thumbnailUrl && isSafeHttpsUrl(r.thumbnailUrl) ? (
                  // eslint-disable-next-line @next/next/no-img-element
                  <img src={r.thumbnailUrl} alt={r.title} className="h-full w-full object-cover" />
                ) : (
                  '▶'
                )}
              </button>
              <div className="min-w-0 flex-1 space-y-1">
                <p className="line-clamp-2 text-sm font-bold text-slate-100">{r.title}</p>
                <button
                  type="button"
                  onClick={() => onOpenTeacher(r.ownerUid)}
                  className="text-xs font-semibold text-blue-300 hover:underline"
                >
                  {r.teacherName || r.ownerUid}
                </button>
                <p className="truncate text-[11px] text-slate-400">
                  {[r.subjectId, r.levelId, r.trackId, r.durationSec ? `${r.durationSec}s` : '']
                    .filter(Boolean)
                    .join(' • ')}
                </p>
                <button
                  type="button"
                  onClick={() => setPlaying(r)}
                  className="min-h-10 rounded-xl bg-teal-600 px-3 py-1 text-xs font-bold text-white"
                >
                  {ui.videoPlayBtn}
                </button>
              </div>
            </article>
          ))}
        </div>
      )}

      {playing ? (
        <div className="fixed inset-0 z-50 grid place-items-center bg-black/80 p-4">
          <div className="w-full max-w-2xl space-y-4 rounded-2xl border border-white/15 bg-slate-900 p-5">
            <div className="flex items-start justify-between gap-2">
              <div>
                <h3 className="text-base font-black text-slate-100">{playing.title}</h3>
                <p className="text-xs text-teal-300">
                  {[playing.teacherName, playing.subjectId, playing.levelId, playing.trackId].filter(Boolean).join(' • ')}
                </p>
              </div>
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
            ) : (
              <div className="rounded-xl bg-slate-950 p-6 text-center text-xs text-slate-300">
                {isSafeHttpsUrl(playing.mediaUrl) ? (
                  <a
                    href={playing.mediaUrl}
                    target="_blank"
                    rel="noopener noreferrer"
                    className="inline-block rounded-xl bg-teal-600 px-4 py-2 font-bold text-white"
                  >
                    {ui.videoPlayBtn}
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
