'use client';

import { useEffect, useMemo, useState } from 'react';
import { collection, onSnapshot, query, where } from 'firebase/firestore';
import { db, firebaseConfigured } from '@/lib/firebase/client';

type N = {
  id: string;
  parentId: string | null;
  type: string;
  nameAr: string;
  nameFr: string;
  language: string;
  order: number;
  needsReview: boolean;
};

type Content = {
  id: string;
  title: string;
  body: string;
  kind: string;
  mediaPath: string | null;
  fileName: string | null;
  sourceUrl: string | null;
};

function youtubeEmbedUrl(value: string | null): string {
  if (!value) return '';
  try {
    const url = new URL(value);
    const id =
      url.hostname === 'youtu.be'
        ? url.pathname.slice(1)
        : url.searchParams.get('v') || url.pathname.split('/embed/')[1] || '';
    return /^[A-Za-z0-9_-]{11}$/.test(id) ? `https://www.youtube-nocookie.com/embed/${id}` : '';
  } catch {
    return '';
  }
}

function isSafeHttpsUrl(value: string | null): boolean {
  if (!value) return false;
  try {
    const url = new URL(value);
    return url.protocol === 'https:' && Boolean(url.hostname) && !url.username && !url.password;
  } catch {
    return false;
  }
}

const icons: Record<string, string> = {
  'اللغة العربية': '📖',
  'اللغة الفرنسية': '🇫🇷',
  'اللغة الإنجليزية': '🌍',
  الرياضيات: '📐',
  'الفيزياء والكيمياء': '⚗️',
  'علوم الحياة والأرض': '🧬',
  'التربية الإسلامية': '☪️',
  'التاريخ والجغرافيا': '🗺️',
  الفلسفة: '💭',
  المعلوميات: '💻',
};

const LOAD_TIMEOUT_MS = 12_000;

export default function CurriculumBrowser() {
  const [nodes, setNodes] = useState<N[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [retryToken, setRetryToken] = useState(0);
  const [level, setLevel] = useState('');
  const [track, setTrack] = useState('');
  const [subject, setSubject] = useState('');
  const [notice, setNotice] = useState('');
  const [publishedContent, setPublishedContent] = useState<Content[]>([]);
  const [contentLoading, setContentLoading] = useState(false);

  useEffect(() => {
    setLoading(true);
    setError('');
    if (!firebaseConfigured) {
      setError('إعداد اتصال Firebase غير مكتمل. تحقق من متغيرات البيئة في بيئة النشر لتصفح الأكاديمية.');
      setLoading(false);
      return;
    }

    let settled = false;
    const timer = setTimeout(() => {
      if (!settled) {
        settled = true;
        setError('استغرق تحميل فهرس المناهج وقتاً أطول من المعتاد. تحقق من الاتصال ثم اضغط إعادة المحاولة.');
        setLoading(false);
      }
    }, LOAD_TIMEOUT_MS);

    const unsubscribe = onSnapshot(
      query(
        collection(db, 'curriculumNodes'),
        where('status', '==', 'published'),
        where('needsReview', '==', false),
        where('type', 'in', ['level', 'track', 'subject', 'unit'])
      ),
      snap => {
        settled = true;
        clearTimeout(timer);
        const a = snap.docs.map(x => ({
          id: x.id,
          parentId: x.get('parentId') ?? null,
          type: String(x.get('type')),
          nameAr: String(x.get('nameAr') ?? ''),
          nameFr: String(x.get('nameFr') ?? ''),
          language: String(x.get('language') ?? 'unknown'),
          order: Number(x.get('order') ?? 0),
          needsReview: x.get('needsReview') === true,
        }));
        a.sort((x, y) => x.order - y.order || x.nameAr.localeCompare(y.nameAr, 'ar'));
        setNodes(a);
        setError('');
        setLoading(false);
        try {
          const p = JSON.parse(localStorage.getItem('imi-curriculum-choice') || '{}') as {
            level?: string;
            track?: string;
            subject?: string;
          };
          const l =
            a.find(x => x.type === 'level' && x.id === p.level) ||
            a.find(x => x.type === 'level' && x.parentId === null);
          const t =
            a.find(x => x.type === 'track' && x.parentId === l?.id && x.id === p.track) ||
            a.find(x => x.type === 'track' && x.parentId === l?.id);
          setLevel(l?.id || '');
          setTrack(t?.id || '');
          setSubject(a.some(x => x.id === p.subject && x.parentId === t?.id) ? p.subject || '' : '');
        } catch {
          // Ignore unavailable localStorage.
        }
      },
      e => {
        settled = true;
        clearTimeout(timer);
        setError(
          e.code === 'permission-denied'
            ? 'قواعد الوصول لا تسمح بقراءة فهرس المناهج المنشور حالياً.'
            : 'تعذر تحميل فهرس المناهج حالياً. تحقق من الشبكة وأعد المحاولة.'
        );
        setLoading(false);
      }
    );

    return () => {
      clearTimeout(timer);
      unsubscribe();
    };
  }, [retryToken]);

  useEffect(() => {
    if (!subject || !firebaseConfigured) {
      setPublishedContent([]);
      setContentLoading(false);
      return;
    }
    setContentLoading(true);
    return onSnapshot(
      query(
        collection(db, 'teacherContent'),
        where('published', '==', true),
        where('subjectId', '==', subject)
      ),
      snap => {
        const rows = snap.docs.map(d => ({
          id: d.id,
          title: String(d.get('title') || ''),
          body: String(d.get('body') || ''),
          kind: String(d.get('kind') || 'text'),
          mediaPath: (d.get('mediaPath') as string | null) || null,
          fileName: (d.get('fileName') as string | null) || null,
          sourceUrl: (d.get('sourceUrl') as string | null) || null,
        }));
        setPublishedContent(rows);
        setContentLoading(false);
      },
      () => {
        setPublishedContent([]);
        setContentLoading(false);
      }
    );
  }, [subject]);

  const levels = useMemo(() => nodes.filter(x => x.type === 'level' && x.parentId === null), [nodes]);
  const tracks = useMemo(() => nodes.filter(x => x.type === 'track' && x.parentId === level), [nodes, level]);
  const subjects = useMemo(() => nodes.filter(x => x.type === 'subject' && x.parentId === track), [nodes, track]);
  const units = useMemo(() => nodes.filter(x => x.type === 'unit' && x.parentId === subject), [nodes, subject]);
  const selected = subjects.find(x => x.id === subject);

  function save(l: string, t: string, s: string) {
    setLevel(l);
    setTrack(t);
    setSubject(s);
    try {
      localStorage.setItem('imi-curriculum-choice', JSON.stringify({ level: l, track: t, subject: s }));
    } catch {
      setNotice('تعذر حفظ اختيارك محلياً.');
    }
  }

  function notify() {
    try {
      const k = 'imi-academy-interest';
      const v = JSON.parse(localStorage.getItem(k) || '[]') as string[];
      localStorage.setItem(k, JSON.stringify(Array.from(new Set(v.concat(subject)))));
      setNotice('حُفظ اهتمامك محلياً. الإشعارات الفعلية لم تُفعّل بعد.');
    } catch {
      setNotice('تعذر حفظ الاهتمام محلياً.');
    }
  }

  return (
    <section dir="rtl" className="space-y-5">
      <header className="rounded-3xl border border-blue-400/15 bg-gradient-to-br from-blue-500/10 via-slate-950 to-violet-500/10 p-6">
        <span className="text-xs font-bold text-blue-200">مسارك الدراسي · فهرس أولي</span>
        <h2 className="mt-3 text-2xl font-black">ابدأ من مستواك، وتقدّم خطوة بخطوة</h2>
        <p className="mt-2 text-sm leading-7 text-slate-400">
          اختر المستوى والمسار والمادة والوحدة. هذا هيكل أولي لا يمثل اعتماداً رسمياً قبل المراجعة.
        </p>
      </header>

      {loading ? (
        <div className="rounded-2xl border border-white/10 p-6 text-center text-slate-400">
          <p>جارٍ تحميل فهرس المناهج…</p>
        </div>
      ) : error ? (
        <div role="alert" className="space-y-3 rounded-2xl border border-amber-400/20 bg-amber-400/5 p-5 text-sm text-amber-100">
          <p>{error}</p>
          <button
            type="button"
            onClick={() => setRetryToken(current => current + 1)}
            className="rounded-xl border border-amber-300/40 px-4 py-2 text-xs font-bold text-amber-100"
          >
            إعادة المحاولة
          </button>
        </div>
      ) : !nodes.length ? (
        <div className="space-y-3 rounded-2xl border border-dashed border-white/15 p-7 text-center">
          <div className="text-4xl">📚</div>
          <h3 className="font-bold">فهرس المستويات غير منشور بعد</h3>
          <p className="text-sm text-slate-400">
            لا توجد عقد منشورة في قاعدة البيانات حالياً. اضغط إعادة المحاولة بعد نشر الفهرس.
          </p>
          <button
            type="button"
            onClick={() => setRetryToken(current => current + 1)}
            className="rounded-xl border border-blue-400/30 px-4 py-2 text-xs font-bold text-blue-200"
          >
            إعادة المحاولة
          </button>
        </div>
      ) : (
        <>
          <div className="grid gap-3 rounded-2xl border border-white/10 bg-slate-950/50 p-4 sm:grid-cols-2">
            <label className="space-y-2 text-sm">
              المستوى
              <select
                value={level}
                onChange={e => {
                  const l = e.target.value;
                  const t = nodes.find(x => x.type === 'track' && x.parentId === l)?.id || '';
                  save(l, t, '');
                }}
                className="w-full rounded-xl bg-slate-900 p-3 text-white"
              >
                <option value="">اختر المستوى</option>
                {levels.map(x => (
                  <option key={x.id} value={x.id}>
                    {x.nameAr}
                  </option>
                ))}
              </select>
            </label>
            <label className="space-y-2 text-sm">
              الشعبة أو المسلك
              <select
                value={track}
                onChange={e => save(level, e.target.value, '')}
                className="w-full rounded-xl bg-slate-900 p-3 text-white"
              >
                <option value="">اختر الشعبة</option>
                {tracks.map(x => (
                  <option key={x.id} value={x.id}>
                    {x.nameAr}
                  </option>
                ))}
              </select>
            </label>
            <p className="text-xs text-amber-200 sm:col-span-2">
              الهيكل الأولي (مستويات ومسارات ومواد ووحدات) معروض للتنظيم فقط؛ جميع العناصر غير المصادق عليها موسومة بوضوح. اختيارك محفوظ محلياً.
            </p>
          </div>

          <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
            {subjects.map(x => (
              <button
                key={x.id}
                onClick={() => save(level, track, x.id)}
                className={
                  'rounded-2xl border p-4 text-right ' +
                  (subject === x.id ? 'border-blue-400 bg-blue-500/10' : 'border-white/10 bg-slate-950/50')
                }
              >
                <span className="text-2xl">{icons[x.nameAr] || '📘'}</span>
                <span className="mt-2 block font-bold">{x.nameAr}</span>
                <span className="mt-1 block text-xs text-slate-400">
                  {x.language === 'fr'
                    ? 'لغة التدريس: الفرنسية'
                    : x.language === 'ar'
                    ? 'لغة التدريس: العربية'
                    : 'لغة التدريس قيد التحقق'}
                </span>
                {x.needsReview && <span className="mt-2 block text-xs text-amber-200">قيد المطابقة الرسمية</span>}
              </button>
            ))}
          </div>

          {selected && (
            <div className="rounded-3xl border border-blue-400/20 bg-blue-500/5 p-5">
              <h3 className="text-xl font-black">{selected.nameAr}</h3>
              {selected.needsReview && (
                <p className="mt-2 text-xs text-amber-200">هذه المادة قيد المطابقة الرسمية ولم تُعتمد للنشر بعد.</p>
              )}
              <div className="mt-4 rounded-2xl border border-white/10 bg-slate-950/40 p-4">
                <h4 className="font-bold">الوحدات</h4>
                {units.length ? (
                  <ul className="mt-3 space-y-2">
                    {units.map(unit => (
                      <li
                        key={unit.id}
                        className="flex items-center justify-between gap-3 rounded-xl border border-white/10 px-3 py-2 text-sm"
                      >
                        <span>{unit.nameAr}</span>
                        {unit.needsReview && <span className="text-xs text-amber-200">قيد التوثيق</span>}
                      </li>
                    ))}
                  </ul>
                ) : (
                  <p className="mt-2 text-sm text-slate-400">لا وحدات بعد.</p>
                )}
              </div>

              {contentLoading ? (
                <p className="mt-4 text-center text-sm text-slate-400">جارٍ تحميل الدروس المنشورة…</p>
              ) : publishedContent.length === 0 ? (
                <div className="mt-4 rounded-2xl border border-dashed border-white/15 bg-slate-950/40 p-6 text-center">
                  <div className="text-3xl">📝</div>
                  <p className="mt-3 font-bold">لا دروس بعد. سيضيفها أساتذتنا قريباً</p>
                  <p className="mt-2 text-sm text-slate-400">ستظهر الدروس بعد توثيقها ومراجعتها من أستاذ مختص.</p>
                  <button
                    onClick={notify}
                    className="mt-4 rounded-xl border border-blue-400/30 px-4 py-2 text-sm text-blue-200"
                  >
                    أخبرني عند إضافة دروس
                  </button>
                  <p className="mt-2 text-xs text-slate-500">الاهتمام محفوظ محلياً فقط؛ التنبيهات لم تُفعّل بعد.</p>
                </div>
              ) : (
                <div className="mt-4 space-y-3">
                  {publishedContent.map(item => (
                    <article key={item.id} className="rounded-2xl border border-white/10 bg-slate-950/60 p-4">
                      <h4 className="font-bold">{item.title}</h4>
                      {item.kind === 'text' && (
                        <p className="mt-2 whitespace-pre-wrap text-sm leading-7 text-slate-300">{item.body}</p>
                      )}
                      {item.kind === 'video' && isSafeHttpsUrl(item.sourceUrl) && (
                        <video src={item.sourceUrl!} controls playsInline className="mt-3 max-h-80 w-full rounded-xl" />
                      )}
                      {item.kind === 'image' && isSafeHttpsUrl(item.sourceUrl) && (
                        // eslint-disable-next-line @next/next/no-img-element
                        <img src={item.sourceUrl!} alt={item.title} className="mt-3 max-h-80 rounded-xl object-contain" />
                      )}
                      {item.kind === 'pdf' && isSafeHttpsUrl(item.sourceUrl) && (
                        <a
                          href={item.sourceUrl!}
                          target="_blank"
                          rel="noreferrer"
                          className="mt-3 inline-block rounded-lg border border-blue-400/30 px-3 py-2 text-sm text-blue-200"
                        >
                          فتح ملف PDF
                        </a>
                      )}
                      {item.kind === 'embed' && youtubeEmbedUrl(item.sourceUrl) && (
                        <iframe
                          src={youtubeEmbedUrl(item.sourceUrl)}
                          title={item.title}
                          loading="lazy"
                          allow="accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; web-share"
                          referrerPolicy="strict-origin-when-cross-origin"
                          allowFullScreen
                          sandbox="allow-scripts allow-same-origin allow-presentation"
                          className="mt-3 aspect-video w-full rounded-xl"
                        />
                      )}
                      {item.kind !== 'text' &&
                        item.kind !== 'embed' &&
                        !isSafeHttpsUrl(item.sourceUrl) &&
                        item.mediaPath && (
                          <p className="mt-2 text-xs text-amber-200">
                            الوسائط المرفوعة للتخزين السحابي غير متاحة في الخطة المجانية (Firebase Spark).
                          </p>
                        )}
                    </article>
                  ))}
                </div>
              )}
            </div>
          )}
        </>
      )}

      {notice && (
        <p role="status" className="text-sm text-emerald-200">
          {notice}
        </p>
      )}
      <p className="rounded-2xl border border-white/10 p-4 text-sm leading-7 text-slate-400">
        <b className="text-slate-200">اسأل أستاذاً:</b> ستُفعّل الأسئلة بعد توثيق الأساتذة وإكمال الإشراف وحماية القاصرين. لا توجد رسائل خاصة حالياً.
      </p>
    </section>
  );
}
