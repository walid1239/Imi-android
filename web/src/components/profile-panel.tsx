'use client';

import { FormEvent, useEffect, useState } from 'react';
import { sendPasswordResetEmail, User } from 'firebase/auth';
import { doc, getDoc, serverTimestamp, writeBatch } from 'firebase/firestore';
import { auth, db } from '@/lib/firebase/client';
import { ThemeSettingsSection } from '@/components/theme-controls';

export default function ProfilePanel({ user }: { user: User }) {
  const [displayName, setDisplayName] = useState(user.displayName || '');
  const [city, setCity] = useState('');
  const [bio, setBio] = useState('');
  const [showOnlineStatus, setShowOnlineStatus] = useState(true);
  const [showLastSeen, setShowLastSeen] = useState(true);
  const [showReadReceipts, setShowReadReceipts] = useState(true);
  const [phoneDiscoverable, setPhoneDiscoverable] = useState(true);
  const [pushMessagesEnabled, setPushMessagesEnabled] = useState(true);
  const [pushCallsEnabled, setPushCallsEnabled] = useState(true);
  const [hasLinkedPhone, setHasLinkedPhone] = useState(false);

  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [securityBusy, setSecurityBusy] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');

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
          setPhoneDiscoverable(userSnap.get('phoneDiscoverable') !== false);
          setPushMessagesEnabled(userSnap.get('pushMessagesEnabled') !== false);
          setPushCallsEnabled(userSnap.get('pushCallsEnabled') !== false);
          const storedPhoneHash = userSnap.get('phoneHash');
          setHasLinkedPhone(typeof storedPhoneHash === 'string' && storedPhoneHash.length === 64);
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
          phoneDiscoverable,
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

  async function sendPasswordReset() {
    if (!user.email) {
      setError('لا يوجد بريد إلكتروني مرتبط بهذا الحساب.');
      return;
    }
    setSecurityBusy(true);
    setError('');
    setNotice('');
    try {
      await sendPasswordResetEmail(auth, user.email);
      setNotice('تم إرسال رابط تغيير كلمة المرور إلى بريدك الإلكتروني.');
    } catch {
      setError('تعذر إرسال رابط تغيير كلمة المرور حالياً. حاول لاحقاً.');
    } finally {
      setSecurityBusy(false);
    }
  }

  async function exportMyData() {
    setSecurityBusy(true);
    setError('');
    setNotice('');
    try {
      const { collection, getDocs } = await import('firebase/firestore');
      const [userRes, publicRes, followingRes, blockedRes] = await Promise.allSettled([
        getDoc(doc(db, 'users', user.uid)),
        getDoc(doc(db, 'publicProfiles', user.uid)),
        getDocs(collection(db, 'users', user.uid, 'following')),
        getDocs(collection(db, 'users', user.uid, 'blockedUsers')),
      ]);
      const userSnap = userRes.status === 'fulfilled' ? userRes.value : null;
      const publicSnap = publicRes.status === 'fulfilled' ? publicRes.value : null;
      const payload = {
        exportedAt: new Date().toISOString(),
        uid: user.uid,
        email: user.email,
        emailVerified: user.emailVerified,
        profile: userSnap?.exists() ? userSnap.data() : null,
        publicProfile: publicSnap?.exists() ? publicSnap.data() : null,
        followingIds: followingRes.status === 'fulfilled' ? followingRes.value.docs.map(d => d.id) : [],
        blockedIds: blockedRes.status === 'fulfilled' ? blockedRes.value.docs.map(d => d.id) : [],
        securityNote: 'يُستثنى المفتاح الخاص للتشفير (E2EE) عمداً من التصدير لحماية سرية رسائلك.',
      };
      const blob = new Blob([JSON.stringify(payload, null, 2)], { type: 'application/json' });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = 'imi-account-data.json';
      a.click();
      URL.revokeObjectURL(url);
      setNotice('تم تنزيل نسخة من بيانات حسابك (دون المفاتيح الخاصة للتشفير).');
    } catch {
      setError('تعذر تصدير بيانات الحساب حالياً.');
    } finally {
      setSecurityBusy(false);
    }
  }

  return (
    <section dir="rtl" className="mx-auto max-w-2xl space-y-5">
      <div className="rounded-2xl border border-white/10 bg-slate-950/60 p-5">
        <div className="flex items-center gap-4">
          <div className="grid h-20 w-20 place-items-center rounded-full bg-blue-600/20 text-2xl font-black text-blue-200">
            {(displayName || 'I').slice(0, 1)}
          </div>
          <div className="min-w-0">
            <h2 className="text-xl font-bold">{displayName || 'ملفي الشخصي'}</h2>
            <p className="mt-1 truncate text-xs text-slate-400">
              {user.email || user.uid} · {city || 'لم تحدد المدينة'}
            </p>
            <p className="mt-1 text-xs text-slate-400">
              {hasLinkedPhone
                ? 'رقم الهاتف مرتبط بالحساب ومقفل (مدقق بالصيغة فقط دون إثبات ملكية عبر SMS).'
                : 'لم يتم ربط رقم هاتف بالحساب بعد.'}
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
            <span>السماح للأصدقاء بالعثور عليّ برقم الهاتف</span>
            <input type="checkbox" checked={phoneDiscoverable} onChange={e => setPhoneDiscoverable(e.target.checked)} disabled={loading || saving} />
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
          رفع الصور الشخصية إلى التخزين السحابي غير مفعّل ضمن الخطة المجانية (Firebase Spark) لتجنب أي رسوم.
        </div>
        {error && <p role="alert" className="rounded-xl border border-amber-500/20 bg-amber-500/10 p-3 text-xs leading-6 text-amber-200">{error}</p>}
        {notice && <p role="status" className="rounded-xl border border-emerald-500/20 bg-emerald-500/10 p-3 text-xs leading-6 text-emerald-200">{notice}</p>}
        <button disabled={loading || saving} className="w-full rounded-xl bg-blue-600 px-5 py-3 text-sm font-bold text-white disabled:opacity-40">
          {loading ? 'جارٍ تحميل الحساب…' : saving ? 'جارٍ الحفظ…' : 'حفظ الملف الشخصي'}
        </button>
        <p className="text-xs leading-6 text-slate-500">
          الاسم والمدينة فقط يظهران في دليل المستخدمين للمسجلين. رقم الهاتف والبريد الإلكتروني لا يُنشران أبداً في الملف العام.
        </p>
      </form>

      <section className="space-y-4 rounded-2xl border border-white/10 bg-slate-950/60 p-5">
        <h3 className="font-bold">أمان الحساب والبيانات</h3>
        <p className="text-xs leading-6 text-slate-400">
          {user.providerData.some(p => p.providerId === 'google.com' || p.providerId === 'facebook.com')
            ? `حسابك موثّق عبر ${user.providerData.map(p => p.providerId === 'google.com' ? 'Google' : p.providerId === 'facebook.com' ? 'Facebook' : 'البريد وكلمة المرور').join(' و ')}.`
            : 'حسابك محمي بتسجيل الدخول بالبريد الإلكتروني المؤكّد وكلمة المرور.'}
        </p>
        <div className="flex flex-wrap gap-3">
          {user.providerData.some(p => p.providerId === 'password') && (
            <button
              type="button"
              disabled={securityBusy || !user.email}
              onClick={sendPasswordReset}
              className="rounded-xl border border-blue-400/30 px-4 py-2.5 text-sm text-blue-200 disabled:opacity-50"
            >
              تغيير كلمة المرور عبر البريد
            </button>
          )}
          <button
            type="button"
            disabled={securityBusy}
            onClick={exportMyData}
            className="rounded-xl border border-white/15 px-4 py-2.5 text-sm text-slate-200 disabled:opacity-50"
          >
            تنزيل بيانات حسابي (JSON)
          </button>
        </div>
        <div className="space-y-3 rounded-xl border border-red-400/20 p-4">
          <p className="text-sm font-bold text-red-200">حذف الحساب والبيانات</p>
          <p className="text-xs leading-6 text-amber-200">
            الحذف معطّل افتراضياً حتى يكتمل التحقق على محاكي Firebase من حذف جميع المراجع دون ترك بيانات يتيمة.
          </p>
          <button type="button" disabled className="cursor-not-allowed rounded-xl border border-white/10 px-4 py-3 text-sm font-bold text-slate-500 opacity-60">
            حذف الحساب غير متاح حالياً
          </button>
        </div>
      </section>
    </section>
  );
}
