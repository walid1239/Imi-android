'use client';

import { FormEvent, useEffect, useState } from 'react';
import { EmailAuthProvider, User, linkWithCredential } from 'firebase/auth';
import { doc, getDoc, serverTimestamp, writeBatch } from 'firebase/firestore';
import { db } from '@/lib/firebase/client';
import { ThemeSettingsSection } from '@/components/theme-controls';

export default function ProfilePanel({ user }: { user: User }) {
  const [displayName, setDisplayName] = useState(user.displayName || '');
  const [city, setCity] = useState('');
  const [bio, setBio] = useState('');
  const [showOnlineStatus, setShowOnlineStatus] = useState(true);
  const [showLastSeen, setShowLastSeen] = useState(true);
  const [showReadReceipts, setShowReadReceipts] = useState(true);
  const [pushMessagesEnabled, setPushMessagesEnabled] = useState(true);
  const [pushCallsEnabled, setPushCallsEnabled] = useState(true);

  const photoUrl = user.photoURL || '';
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [linkEmail, setLinkEmail] = useState('');
  const [linkPassword, setLinkPassword] = useState('');
  const [accountBusy, setAccountBusy] = useState(false);

  useEffect(() => {
    let active = true;
    Promise.all([
      getDoc(doc(db, 'publicProfiles', user.uid)),
      getDoc(doc(db, 'users', user.uid)),
    ])
      .then(([publicSnap, userSnap]) => {
        if (!active) return;
        const resolvedName =
          (publicSnap.exists() ? publicSnap.get('displayName') : undefined) ||
          (userSnap.exists() ? userSnap.get('displayName') : undefined) ||
          user.displayName ||
          user.email?.split('@')[0] ||
          'مستخدم IMI';
        setDisplayName(String(resolvedName));
        setCity(
          String(
            (publicSnap.exists() ? publicSnap.get('city') : undefined) ??
              (userSnap.exists() ? userSnap.get('city') : undefined) ??
              ''
          )
        );
        if (userSnap.exists()) {
          setBio(typeof userSnap.get('bio') === 'string' ? userSnap.get('bio') : '');
          setShowOnlineStatus(userSnap.get('showOnlineStatus') !== false);
          setShowLastSeen(userSnap.get('showLastSeen') !== false);
          setShowReadReceipts(userSnap.get('showReadReceipts') !== false);
          setPushMessagesEnabled(userSnap.get('pushMessagesEnabled') !== false);
          setPushCallsEnabled(userSnap.get('pushCallsEnabled') !== false);
        }
      })
      .catch(reason => {
        if (active) setError(reason instanceof Error ? reason.message : 'تعذر تحميل الملف الشخصي.');
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [user.uid, user.displayName, user.email]);

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const name = displayName.trim();
    const location = city.trim();
    const cleanBio = bio.trim();
    if (name.length < 2 || name.length > 60) {
      setError('الاسم يجب أن يكون بين حرفين و60 حرفاً.');
      return;
    }
    if (location.length > 80) {
      setError('اسم المدينة طويل جداً.');
      return;
    }
    if (cleanBio.length > 300) {
      setError('النبذة التعريفية يجب ألا تتجاوز 300 حرف.');
      return;
    }

    setSaving(true);
    setError('');
    setNotice('');
    try {
      const batch = writeBatch(db);
      batch.set(
        doc(db, 'users', user.uid),
        {
          displayName: name,
          city: location,
          bio: cleanBio,
          showOnlineStatus,
          showLastSeen,
          showReadReceipts,
          pushMessagesEnabled,
          pushCallsEnabled,
          updatedAt: serverTimestamp(),
        },
        { merge: true }
      );
      batch.set(
        doc(db, 'publicProfiles', user.uid),
        {
          uid: user.uid,
          displayName: name,
          city: location,
          updatedAt: serverTimestamp(),
        },
        { merge: true }
      );
      await batch.commit();

      setNotice('تم حفظ الملف الشخصي وإعدادات الخصوصية والإشعارات بنجاح.');
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'تعذر حفظ الملف الشخصي. تحقق من اتصال Firebase وصلاحياته.');
    } finally {
      setSaving(false);
    }
  }

  async function linkGuestAccount(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!user.isAnonymous) return;
    setAccountBusy(true);
    setError('');
    setNotice('');
    try {
      await linkWithCredential(user, EmailAuthProvider.credential(linkEmail.trim(), linkPassword));
      setLinkPassword('');
      setNotice('تم ربط بريدك بالحساب الحالي مع الاحتفاظ بمعرّفك وبياناتك.');
    } catch (reason) {
      const code = typeof reason === 'object' && reason && 'code' in reason ? String((reason as { code: string }).code) : '';
      setError(
        code === 'auth/credential-already-in-use' || code === 'auth/email-already-in-use'
          ? 'هذا البريد مرتبط بحساب آخر. سجّل الدخول إلى ذلك الحساب بدلاً من ربطه بالضيف.'
          : 'تعذر تحويل حساب الضيف. تحقق من تفعيل Email/Password وكلمة المرور.'
      );
    } finally {
      setAccountBusy(false);
    }
  }

  return (
    <section dir="rtl" className="mx-auto max-w-2xl space-y-5">
      <div className="rounded-2xl border border-white/10 bg-slate-950/60 p-5">
        <div className="flex items-center gap-4">
          {photoUrl ? (
            // eslint-disable-next-line @next/next/no-img-element
            <img src={photoUrl} alt="الصورة الشخصية" className="h-20 w-20 rounded-full border border-white/10 object-cover" />
          ) : (
            <div className="grid h-20 w-20 place-items-center rounded-full bg-blue-600/20 text-2xl font-black text-blue-200">
              {(displayName || 'I').slice(0, 1)}
            </div>
          )}
          <div className="min-w-0">
            <h2 className="text-xl font-bold">{displayName || 'ملفي الشخصي'}</h2>
            <p className="mt-1 truncate text-xs text-slate-400">
              {user.email || 'جلسة ضيف'} · {city || 'لم تحدد المدينة'}
            </p>
            {bio && <p className="mt-1 line-clamp-2 text-xs text-slate-300">{bio}</p>}
          </div>
        </div>
      </div>

      <ThemeSettingsSection />
      <form onSubmit={save} className="space-y-4 rounded-2xl border border-white/10 bg-slate-950/60 p-5">
        <h3 className="font-bold">معلومات الحساب</h3>
        <label className="block text-sm text-slate-300">
          الاسم الظاهر
          <input
            value={displayName}
            onChange={event => setDisplayName(event.target.value)}
            maxLength={60}
            required
            disabled={loading || saving}
            className="mt-2 w-full rounded-xl border border-white/10 bg-slate-900 px-4 py-3 outline-none focus:border-blue-500"
          />
        </label>
        <label className="block text-sm text-slate-300">
          المدينة
          <input
            value={city}
            onChange={event => setCity(event.target.value)}
            maxLength={80}
            disabled={loading || saving}
            placeholder="مثال: الدار البيضاء"
            className="mt-2 w-full rounded-xl border border-white/10 bg-slate-900 px-4 py-3 outline-none focus:border-blue-500"
          />
        </label>
        <label className="block text-sm text-slate-300">
          النبذة التعريفية
          <textarea
            value={bio}
            onChange={event => setBio(event.target.value.slice(0, 300))}
            maxLength={300}
            rows={2}
            disabled={loading || saving}
            placeholder="اكتب نبذة قصيرة عنك…"
            className="mt-2 w-full rounded-xl border border-white/10 bg-slate-900 px-4 py-3 text-sm outline-none focus:border-blue-500"
          />
        </label>

        <fieldset className="space-y-2 rounded-xl border border-white/10 p-3">
          <legend className="px-2 text-xs font-bold text-slate-300">الخصوصية والإشعارات</legend>
          <label className="flex items-center justify-between gap-3 text-xs text-slate-300">
            <span>إظهار حالة الاتصال في المحادثات</span>
            <input type="checkbox" checked={showOnlineStatus} onChange={e => setShowOnlineStatus(e.target.checked)} disabled={loading || saving} />
          </label>
          <label className="flex items-center justify-between gap-3 text-xs text-slate-300">
            <span>إظهار وقت آخر ظهور</span>
            <input type="checkbox" checked={showLastSeen} onChange={e => setShowLastSeen(e.target.checked)} disabled={loading || saving} />
          </label>
          <label className="flex items-center justify-between gap-3 text-xs text-slate-300">
            <span>تفعيل مؤشرات القراءة</span>
            <input type="checkbox" checked={showReadReceipts} onChange={e => setShowReadReceipts(e.target.checked)} disabled={loading || saving} />
          </label>
          <label className="flex items-center justify-between gap-3 text-xs text-slate-300">
            <span>إشعارات الرسائل الجديدة</span>
            <input type="checkbox" checked={pushMessagesEnabled} onChange={e => setPushMessagesEnabled(e.target.checked)} disabled={loading || saving} />
          </label>
          <label className="flex items-center justify-between gap-3 text-xs text-slate-300">
            <span>إشعارات المكالمات الواردة</span>
            <input type="checkbox" checked={pushCallsEnabled} onChange={e => setPushCallsEnabled(e.target.checked)} disabled={loading || saving} />
          </label>
        </fieldset>

        <div className="rounded-xl border border-white/10 p-3 text-xs leading-6 text-slate-400">
          رفع الصور الشخصية إلى السحابة متوقف في خطة Firebase Spark؛ لن نطلب ترقية مدفوعة. يمكنك استخدام صورة حساب Google إن كانت متاحة.
        </div>
        {error && <p role="alert" className="rounded-xl border border-amber-500/20 bg-amber-500/10 p-3 text-xs leading-6 text-amber-200">{error}</p>}
        {notice && <p role="status" className="rounded-xl border border-emerald-500/20 bg-emerald-500/10 p-3 text-xs leading-6 text-emerald-200">{notice}</p>}
        <button disabled={loading || saving} className="w-full rounded-xl bg-blue-600 px-5 py-3 text-sm font-bold disabled:opacity-40">
          {loading ? 'جارٍ تحميل الحساب…' : saving ? 'جارٍ الحفظ…' : 'حفظ الملف الشخصي'}
        </button>
        <p className="text-xs leading-6 text-slate-500">
          الاسم والمدينة ومسار الصورة فقط تظهر في دليل المستخدمين للمسجلين. رقم الهاتف والبريد لا يُنشران في الملف العام.
        </p>
      </form>

      <section className="space-y-4 rounded-2xl border border-white/10 bg-slate-950/60 p-5">
        <h3 className="font-bold">أمان الحساب والبيانات</h3>
        {user.isAnonymous ? (
          <form onSubmit={linkGuestAccount} className="space-y-3 rounded-xl border border-blue-400/15 p-4">
            <p className="text-sm font-semibold text-blue-200">تحويل حساب الضيف إلى حساب دائم</p>
            <p className="text-xs leading-6 text-slate-500">يربط البريد بالحساب الحالي ويحافظ على UID والبيانات، ولا ينشئ حساباً منفصلاً.</p>
            <label className="block text-sm">
              البريد الإلكتروني
              <input required type="email" value={linkEmail} onChange={e => setLinkEmail(e.target.value)} className="mt-2 w-full rounded-xl bg-slate-900 p-3" />
            </label>
            <label className="block text-sm">
              كلمة المرور
              <input required minLength={6} type="password" value={linkPassword} onChange={e => setLinkPassword(e.target.value)} className="mt-2 w-full rounded-xl bg-slate-900 p-3" />
            </label>
            <button disabled={accountBusy} className="rounded-xl bg-blue-600 px-4 py-3 text-sm font-bold disabled:opacity-50">
              ربط البريد بالحساب الحالي
            </button>
          </form>
        ) : (
          <p className="text-xs leading-6 text-slate-500">
            حسابك مرتبط بطريقة دخول دائمة. استخدم «نسيت كلمة المرور؟» من شاشة الدخول لاستعادتها.
          </p>
        )}
        <div className="space-y-3 rounded-xl border border-red-400/20 p-4">
          <p className="text-sm font-bold text-red-200">حذف الحساب والبيانات</p>
          <p className="text-xs leading-6 text-amber-200">
            الحذف معطّل مؤقتاً. لن نعرض زر تنفيذ حتى يثبت اختبار المحاكي إزالة كل البيانات والملفات والمراجع التابعة للحساب دون ترك بيانات يتيمة.
          </p>
          <button type="button" disabled className="cursor-not-allowed rounded-xl border border-white/10 px-4 py-3 text-sm font-bold text-slate-500 opacity-60">
            حذف الحساب غير متاح حالياً
          </button>
        </div>
      </section>
    </section>
  );
}
