'use client';

import { useEffect, useState } from 'react';
import type { User } from 'firebase/auth';
import { collection, query, where, limit, orderBy, onSnapshot } from 'firebase/firestore';
import { db } from '@/lib/firebase/client';
import { postAuthenticated } from '@/lib/api';

type Session = {
  id: string; title: string; teacher: string; starts: number;
  link: string; live: boolean;
};

function streamLink(value: unknown) {
  try {
    const url = new URL(String(value));
    return url.protocol === 'https:' && !url.username && !url.password ? url.href : '';
  } catch { return ''; }
}

export default function LiveSessions({ user, subjectId }: { user: User; subjectId?: string }) {
  const [sessions, setSessions] = useState<Session[]>([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  useEffect(() => {
    setSessions([]);
    setError('');
    const filter = subjectId ? where('subjectId', '==', subjectId) : where('teacherUid', '==', user.uid);
    const q = query(collection(db, 'teacherLiveSessions'), filter,
      where('status', 'in', ['scheduled', 'live']), orderBy('startsAt'), limit(50));
    return onSnapshot(q, snap => {
      setSessions(snap.docs.map(d => ({
        id: d.id, title: String(d.get('title')), teacher: String(d.get('teacherName')),
        starts: d.get('startsAt')?.toMillis?.() ?? Number(d.get('startsAt')),
        link: streamLink(d.get('streamUrl')), live: d.get('status') === 'live',
      })));
    }, () => { setSessions([]); setError('تعذّر تحميل مواعيد البث.'); });
  }, [user.uid, subjectId]);

  async function update(sessionId: string, nextStatus: 'live' | 'ended') {
    if (busy || (nextStatus === 'ended' && !window.confirm('هل تريد إنهاء هذا الموعد وإزالته من القائمة؟'))) return;
    setBusy(true);
    setError('');
    try {
      await postAuthenticated(user, '/api/v1/academy/live-sessions/status', { sessionId, nextStatus });
    } catch (e) { setError(e instanceof Error ? e.message : 'تعذّر تحديث الحصة.'); }
    finally { setBusy(false); }
  }

  if (!sessions.length && !error) return null;
  return <section className="my-4 space-y-3 rounded-2xl border border-violet-400/30 p-4">
    <h3 className="font-bold">الحصص المباشرة</h3>
    {error && <p role="alert">{error}</p>}
    {sessions.map(s => <article key={s.id} className="space-y-2 rounded-xl bg-slate-900 p-3">
      <h4 className="font-bold">{s.title}</h4>
      <p className="text-sm">{s.teacher} · {new Date(s.starts).toLocaleString('ar')} بالتوقيت المحلي</p>
      <div className="flex flex-wrap gap-4 text-sm">
        <span>{s.live ? 'مباشر الآن' : 'مجدولة'}</span>
        {s.link && (s.live || !subjectId) && <a className="text-blue-200 underline" href={s.link} target="_blank" rel="noopener noreferrer">فتح البث الخارجي</a>}
        {!subjectId && <>
          {!s.live && <button disabled={busy} onClick={() => update(s.id, 'live')}>إعلان بدء البث</button>}
          <button disabled={busy} onClick={() => update(s.id, 'ended')}>{s.live ? 'إنهاء الحصة' : 'إلغاء الموعد'}</button>
        </>}
      </div>
    </article>)}
  </section>;
}
