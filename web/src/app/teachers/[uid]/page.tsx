'use client';

import { useEffect, useState } from 'react';
import Image from 'next/image';
import Link from 'next/link';
import { useParams } from 'next/navigation';
import { collection, doc, getDoc, getDocs, limit, query, where } from 'firebase/firestore';
import { db, firebaseConfigured } from '@/lib/firebase/client';
import {
  filterPublishedLiveReplays,
  isPlayableMediaUrl,
  isSafeHttpsUrl,
  LiveSessionRecord,
  ReplayVideoRecord,
} from '@/lib/academy/catalog';

type TeacherViewProfile = {
  displayName: string;
  bio: string;
  photoUrl: string;
  subjectIds: string[];
  levelIds: string[];
  verified: boolean;
};

export default function PublicTeacherPage() {
  const params = useParams<{ uid: string }>();
  const uid = params.uid;
  const [profile, setProfile] = useState<TeacherViewProfile | null>(null);
  const [activeLive, setActiveLive] = useState<LiveSessionRecord | null>(null);
  const [replays, setReplays] = useState<ReplayVideoRecord[]>([]);
  const [playing, setPlaying] = useState<ReplayVideoRecord | null>(null);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    if (!firebaseConfigured || !uid) {
      setLoading(false);
      return;
    }
    let alive = true;
    (async () => {
      try {
        // Read teacherPages first, fallback to published teacherProfiles
        const [pageSnap, legacySnap, liveSnap, replaySnap] = await Promise.all([
          getDoc(doc(db, 'teacherPages', uid)).catch(() => null),
          getDoc(doc(db, 'teacherProfiles', uid)).catch(() => null),
          getDocs(
            query(
              collection(db, 'teacherLiveSessions'),
              where('teacherUid', '==', uid),
              where('status', '==', 'live'),
              limit(1),
            ),
          ).catch(() => null),
          getDocs(
            query(
              collection(db, 'teacherContent'),
              where('ownerUid', '==', uid),
              where('origin', '==', 'live_replay'),
              where('published', '==', true),
              limit(40),
            ),
          ).catch(() => null),
        ]);

        if (!alive) return;

        if (pageSnap?.exists()) {
          const photo = pageSnap.get('photoUrl');
          const subj = String(pageSnap.get('subjectId') ?? '');
          setProfile({
            displayName: String(pageSnap.get('teacherName') ?? ''),
            bio: legacySnap?.exists() ? String(legacySnap.get('bio') ?? '') : '',
            photoUrl: typeof photo === 'string' && isSafeHttpsUrl(photo) ? photo : '',
            subjectIds: subj ? [subj] : [],
            levelIds: Array.isArray(legacySnap?.get('levelIds')) ? (legacySnap.get('levelIds') as string[]) : [],
            verified: pageSnap.get('verified') === true || legacySnap?.get('verified') === true,
          });
        } else if (legacySnap?.exists() && legacySnap.get('published') === true) {
          const photo = legacySnap.get('photoPath');
          setProfile({
            displayName: String(legacySnap.get('displayName') ?? ''),
            bio: String(legacySnap.get('bio') ?? ''),
            photoUrl: typeof photo === 'string' && isSafeHttpsUrl(photo) ? photo : '',
            subjectIds: Array.isArray(legacySnap.get('subjectIds')) ? (legacySnap.get('subjectIds') as string[]) : [],
            levelIds: Array.isArray(legacySnap.get('levelIds')) ? (legacySnap.get('levelIds') as string[]) : [],
            verified: legacySnap.get('verified') === true,
          });
        } else {
          setProfile(null);
        }

        const firstLive = liveSnap?.docs?.[0];
        setActiveLive(
          firstLive
            ? {
                id: firstLive.id,
                title: String(firstLive.get('title') ?? ''),
                teacherUid: uid,
                teacherName: String(firstLive.get('teacherName') ?? ''),
                subjectId: String(firstLive.get('subjectId') ?? ''),
                levelId: String(firstLive.get('levelId') ?? ''),
                trackId: String(firstLive.get('trackId') ?? ''),
                status: 'live',
              }
            : null,
        );

        const rawReplays: ReplayVideoRecord[] = (replaySnap?.docs ?? []).map(d => ({
          id: d.id,
          liveSessionId: String(d.get('liveSessionId') ?? ''),
          ownerUid: String(d.get('ownerUid') ?? ''),
          teacherName: String(d.get('teacherName') ?? ''),
          title: String(d.get('title') ?? ''),
          subjectId: String(d.get('subjectId') ?? d.get('subjectNodeId') ?? ''),
          levelId: String(d.get('levelId') ?? ''),
          trackId: String(d.get('trackId') ?? ''),
          mediaUrl: String(d.get('mediaUrl') ?? ''),
          thumbnailUrl: typeof d.get('thumbnailUrl') === 'string' ? d.get('thumbnailUrl') : null,
          durationSec: typeof d.get('durationSec') === 'number' ? d.get('durationSec') : 0,
          origin: String(d.get('origin') ?? ''),
          state: String(d.get('state') ?? ''),
          published: d.get('published') === true,
          publishedAtMillis: d.get('publishedAt')?.toMillis?.() ?? d.get('createdAt')?.toMillis?.() ?? 0,
        }));
        setReplays(filterPublishedLiveReplays(rawReplays));
      } finally {
        if (alive) setLoading(false);
      }
    })();
    return () => {
      alive = false;
    };
  }, [uid]);

  return (
    <main dir="rtl" className="mx-auto min-h-screen max-w-3xl px-4 py-8 text-slate-100">
      <div className="mb-4">
        <Link href="/academy" className="text-sm font-bold text-blue-300 hover:underline">
          ← العودة إلى الأكاديمية
        </Link>
      </div>
      {loading ? (
        <p className="p-8 text-center text-slate-400">جارٍ تحميل صفحة الأستاذ…</p>
      ) : !profile ? (
        <div className="rounded-2xl border border-white/10 p-8 text-center">
          <h1 className="font-bold">صفحة الأستاذ غير متاحة</h1>
          <p className="mt-2 text-sm text-slate-400">قد تكون الصفحة غير منشورة أو لم يكتمل توثيقها.</p>
        </div>
      ) : (
        <article className="space-y-6 overflow-hidden rounded-3xl border border-white/10 bg-slate-950/60 pb-7">
          <div className="h-28 bg-gradient-to-l from-violet-600/30 to-blue-600/20" />
          <div className="-mt-12 px-6">
            <div className="relative grid h-24 w-24 place-items-center overflow-hidden rounded-3xl border-4 border-slate-950 bg-slate-900 text-3xl">
              {profile.photoUrl ? (
                <Image src={profile.photoUrl} alt="صورة الأستاذ" fill unoptimized className="object-cover" />
              ) : (
                (profile.displayName || 'P').slice(0, 2)
              )}
            </div>
            <div className="mt-4 flex flex-wrap items-center gap-2">
              <h1 className="text-2xl font-black">{profile.displayName || 'أستاذ IMI'}</h1>
              {profile.verified ? (
                <span className="rounded-full bg-emerald-500/10 px-3 py-1 text-xs font-bold text-emerald-300">
                  ✓ أستاذ موثّق
                </span>
              ) : null}
            </div>
            {profile.bio ? (
              <p className="mt-3 whitespace-pre-wrap text-sm leading-8 text-slate-300">{profile.bio}</p>
            ) : null}
            {profile.subjectIds.length > 0 ? (
              <p className="mt-3 text-sm text-teal-300">{profile.subjectIds.join(' · ')}</p>
            ) : null}
            {profile.levelIds.length > 0 ? (
              <p className="mt-1 text-xs text-slate-400">{profile.levelIds.join(' · ')}</p>
            ) : null}
          </div>

          <section className="space-y-2 px-6">
            <h2 className="text-sm font-bold text-white">البث المباشر الحالي</h2>
            {activeLive ? (
              <div className="rounded-2xl border border-rose-400/35 bg-rose-500/10 p-4">
                <span className="rounded bg-rose-600 px-2 py-0.5 text-[10px] font-black text-white">LIVE</span>
                <p className="mt-2 text-sm font-bold text-white">{activeLive.title}</p>
              </div>
            ) : (
              <p className="text-xs text-slate-400">لا يوجد بث مباشر حالياً لهذا الأستاذ.</p>
            )}
          </section>

          <section className="space-y-3 px-6">
            <h2 className="text-sm font-bold text-white">التسجيلات المنشورة ({replays.length})</h2>
            {replays.length === 0 ? (
              <p className="text-xs text-slate-400">لم يُنشر أي تسجيل بعد.</p>
            ) : (
              <div className="grid gap-3 sm:grid-cols-2">
                {replays.map(r => (
                  <div key={r.id} className="space-y-2 rounded-2xl border border-white/10 bg-slate-900/70 p-4">
                    <p className="text-sm font-bold text-white">{r.title}</p>
                    <p className="text-[11px] text-slate-400">
                      {[r.subjectId, r.levelId, r.trackId].filter(Boolean).join(' • ')}
                    </p>
                    <button
                      type="button"
                      onClick={() => setPlaying(r)}
                      className="min-h-10 rounded-xl bg-teal-600 px-3 text-xs font-bold text-white"
                    >
                      تشغيل الإعادة
                    </button>
                  </div>
                ))}
              </div>
            )}
          </section>
        </article>
      )}

      {playing ? (
        <div className="fixed inset-0 z-50 grid place-items-center bg-black/80 p-4">
          <div className="w-full max-w-2xl space-y-4 rounded-2xl border border-white/15 bg-slate-900 p-5">
            <div className="flex items-start justify-between gap-2">
              <h3 className="text-base font-black text-white">{playing.title}</h3>
              <button
                type="button"
                onClick={() => setPlaying(null)}
                className="min-h-10 rounded-xl border border-white/15 px-3 text-xs text-slate-200"
              >
                إغلاق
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
                تشغيل الإعادة
              </a>
            ) : (
              <p className="text-xs text-slate-400">تعذر تشغيل الرابط.</p>
            )}
          </div>
        </div>
      ) : null}
    </main>
  );
}
