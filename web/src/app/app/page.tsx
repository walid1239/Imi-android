'use client';

import { getIdTokenResult, onAuthStateChanged, signOut, User } from 'firebase/auth';
import { doc, getDoc, getDocFromServer } from 'firebase/firestore';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { FormEvent, useEffect, useState } from 'react';
import { auth, db, firebaseConfigured } from '@/lib/firebase/client';
import { postAuthenticated } from '@/lib/api';
import {
  COUNTRIES_DIAL_CODES,
  combinePhoneWithDialCode,
  evaluateWebSessionUser,
  sha256Hex,
} from '@/lib/auth/session-policy.mjs';
import { clearWebOfflineStateForUser } from '@/lib/messaging/web-offline-store';
import FirebaseConfigRequired from '@/components/firebase-config-required';
import ChatPanel from '@/components/chat-panel';
import ReelsPanel from '@/components/reels-panel';
import StatusPanel from '@/components/status-panel';
import ProfilePanel from '@/components/profile-panel';
import FriendsPanel from '@/components/friends-panel';
import AcademyWorkspace from '@/components/academy-workspace';
import AcademyAdminPanel from '@/components/academy-admin-panel';
import NotificationsPanel from '@/components/notifications-panel';
import { ThemeQuickToggle } from '@/components/theme-controls';

const tabs = [
  { label: 'المحادثات', icon: '💬', description: 'محادثاتك المتزامنة مع تطبيق IMI.' },
  { label: 'الحالات', icon: '◉', description: 'تابع حالات أصدقائك وشارك تحديثاتك.' },
  { label: 'Reels', icon: '▶', description: 'شاهد مقاطع الفيديو القصيرة.' },
  { label: 'الأكاديمية', icon: '▤', description: 'تابع الدروس وتقدمك التعليمي.' },
  { label: 'ملفي', icon: '●', description: 'أدر معلومات ملفك الشخصي.' },
  { label: 'الأصدقاء', icon: '♧', description: 'ابحث عن أصدقاء وأدر طلبات الصداقة.' },
];

export default function AppHomePage() {
  const router = useRouter();
  const [user, setUser] = useState<User | null>(null);
  const [ready, setReady] = useState(false);
  const [active, setActive] = useState(0);
  const [target, setTarget] = useState<{id:string; peer:string; owner:string}>();
  const [phoneCheckedFor, setPhoneCheckedFor] = useState('');
  const [lookupFailed, setLookupFailed] = useState(false);
  const [retry, setRetry] = useState(0);
  function selectTab(index: number) {
    if (index !== 0) setTarget(undefined);
    setActive(index);
  }
  const [isAdmin, setIsAdmin] = useState(false);
  const [showPhonePrompt, setShowPhonePrompt] = useState(false);
  const [dialCode, setDialCode] = useState('+212');
  const [phoneInput, setPhoneInput] = useState('');
  const [confirmPhoneInput, setConfirmPhoneInput] = useState('');
  const [phoneError, setPhoneError] = useState('');
  const [phoneBusy, setPhoneBusy] = useState(false);

  useEffect(() => {
    if (!firebaseConfigured) { setReady(true); return; }
    return onAuthStateChanged(auth, current => {
      setPhoneCheckedFor('');
      setPhoneInput('');
      setConfirmPhoneInput('');
      setPhoneError('');
      setLookupFailed(false);
      setShowPhonePrompt(false);
      setTarget(undefined);
      const check = evaluateWebSessionUser(current);
      if (current && check.status !== 'valid') {
        setUser(null);
        setReady(true);
        void signOut(auth);
        router.replace('/login');
        return;
      }
      setUser(current);
      setReady(true);
      if (!current) router.replace('/login');
    });
  }, [router]);

  useEffect(() => {
    if (!firebaseConfigured || !user) {
      setIsAdmin(false);
      setShowPhonePrompt(false);
      return;
    }
    let current = true;
    getIdTokenResult(user, true).then(token => { if (current) setIsAdmin(token.claims.admin === true); })
      .catch(() => { if (current) setIsAdmin(false); });
    getDoc(doc(db, 'users', user.uid))
      .then(snap => {
        if (!current) return;
        const value = snap.exists() ? snap.get('phoneHash') : null;
        const linked = typeof value === 'string' && /^[0-9a-f]{64}$/i.test(value);
        if (!linked && snap.metadata.fromCache) {
          setLookupFailed(true);
          return;
        }
        setShowPhonePrompt(!linked);
        setPhoneCheckedFor(user.uid);
      })
      .catch(() => { if (current) setLookupFailed(true); });
    return () => { current = false; };
  }, [user, retry]);

  const visibleTabs = isAdmin ? [...tabs, { label: 'إدارة الأكاديمية', icon: '⚙', description: 'إنشاء الدورات والدروس ونشرها.' }] : tabs;

  async function saveOnboardingPhone(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!user || phoneBusy) return;
    const e164 = combinePhoneWithDialCode(phoneInput, dialCode);
    if (!e164) {
      setPhoneError('أدخل رقم هاتف صالحاً مع رمز الدولة.');
      return;
    }
    const e164Confirm = combinePhoneWithDialCode(confirmPhoneInput, dialCode);
    if (e164Confirm !== e164) {
      setPhoneError('رقما الهاتف غير متطابقين.');
      return;
    }
    setPhoneBusy(true);
    setPhoneError('');
    try {
      const phoneHash = await sha256Hex(e164);
      const snap = await getDocFromServer(doc(db, 'users', user.uid));
      if (auth.currentUser?.uid !== user.uid) return;
      const fallbackName = (snap?.exists() ? String(snap.get('displayName') || '') : '') ||
        user.displayName || user.email?.split('@')[0] || 'مستخدم IMI';
      const saved = await postAuthenticated<{uid:string; phoneVerificationStatus:string}>(
        user, '/api/v1/users/profile', {
        displayName: fallbackName.slice(0, 60),
        username: snap?.exists() ? (snap.get('username') || '') : '',
        city: snap?.exists() ? (snap.get('city') || '') : '',
        bio: snap?.exists() ? (snap.get('bio') || '') : '',
        languages: snap?.exists() && Array.isArray(snap.get('languages')) ? snap.get('languages') : ['العربية'],
        showOnlineStatus: snap?.exists() ? snap.get('showOnlineStatus') !== false : true,
        showLastSeen: snap?.exists() ? snap.get('showLastSeen') !== false : true,
        showReadReceipts: snap?.exists() ? snap.get('showReadReceipts') !== false : true,
        phoneDiscoverable: snap?.exists() ? snap.get('phoneDiscoverable') !== false : true,
        pushMessagesEnabled: snap?.exists() ? snap.get('pushMessagesEnabled') !== false : true,
        pushCallsEnabled: snap?.exists() ? snap.get('pushCallsEnabled') !== false : true,
        phoneHash,
      });
      if (auth.currentUser?.uid !== user.uid) return;
      if (saved.uid !== user.uid || saved.phoneVerificationStatus !== 'PHONE_LINKED') {
        throw new Error('تعذّر تأكيد ربط الرقم. أعد المحاولة.');
      }
      setPhoneInput('');
      setConfirmPhoneInput('');
      setShowPhonePrompt(false);
    } catch (reason) {
      if (auth.currentUser?.uid !== user.uid) return;
      setPhoneError(reason instanceof Error ? reason.message : 'تعذر ربط رقم الهاتف حالياً.');
    } finally {
      setPhoneBusy(false);
    }
  }


  async function logout() {
    if (user?.uid) {
      await clearWebOfflineStateForUser(user.uid);
    }
    await signOut(auth);
    router.replace('/login');
  }

  if (!firebaseConfigured) return <FirebaseConfigRequired />;
  if (!ready || !user) return <main className="grid min-h-screen place-items-center text-slate-400">جارٍ التحقق من الجلسة…</main>;

  if (phoneCheckedFor !== user.uid) {
    return <main dir="rtl" className="grid min-h-screen place-content-center gap-4">
      <p role="status">{lookupFailed ? 'تعذّر التأكد من ربط الهاتف.' : 'جارٍ التحقق من الحساب…'}</p>
      {lookupFailed && <button onClick={() => {
        setLookupFailed(false); setRetry(n => n + 1);
      }}>إعادة المحاولة</button>}
      <button onClick={logout}>تسجيل الخروج</button>
    </main>;
  }
  return <main dir="rtl" className="mx-auto min-h-screen max-w-6xl px-4 pb-24 pt-6 sm:px-8">
    <header className="flex items-center justify-between border-b border-white/10 pb-5">
      <Link href="/" className="text-3xl font-black tracking-widest text-blue-400">IMI</Link>
      <div className="flex items-center gap-3"><span className="hidden max-w-48 truncate text-sm text-slate-400 sm:inline">{user.email ?? user.uid}</span><ThemeQuickToggle /><NotificationsPanel user={user} /><button onClick={logout} className="rounded-xl border border-white/15 px-4 py-2 text-sm">خروج</button></div>
    </header>
    {showPhonePrompt && (
      <div role="dialog" aria-modal="true" aria-labelledby="phone-onboarding-title" className="fixed inset-0 z-50 grid place-items-center bg-slate-950/80 p-4 backdrop-blur-sm">
        <form onSubmit={saveOnboardingPhone} className="w-full max-w-md space-y-4 rounded-3xl border border-white/15 bg-slate-900 p-6 shadow-2xl">
          <div>
            <h2 id="phone-onboarding-title" className="text-lg font-bold text-white">ربط رقم الهاتف بالحساب</h2>
            <p className="mt-1 text-xs leading-6 text-slate-300">يساعدك ربط رقم الهاتف على تمكين أصدقائك من العثور عليك في IMI. يتم التحقق من صيغة الرقم فقط دون إرسال SMS مكلّف (خطة Spark المجانية).</p>
          </div>
          <label className="block text-xs text-slate-300">
            الدولة ورمز الاتصال
            <select value={dialCode} onChange={e => setDialCode(e.target.value)} className="mt-1 w-full rounded-xl border border-white/10 bg-slate-950 px-3 py-2.5 text-sm text-white outline-none focus:border-blue-500">
              {COUNTRIES_DIAL_CODES.map(c => (
                <option key={c.regionCode} value={c.dialCode}>{c.flag} {c.nameAr} ({c.dialCode})</option>
              ))}
            </select>
          </label>
          <label className="block text-xs text-slate-300">
            رقم الهاتف
            <input dir="ltr" type="tel" value={phoneInput} onChange={e => { setPhoneInput(e.target.value); setPhoneError(''); }} placeholder="612345678" required className="mt-1 w-full rounded-xl border border-white/10 bg-slate-950 px-3 py-2.5 text-sm text-white outline-none focus:border-blue-500" />
          </label>
          <label className="block text-xs text-slate-300">
            تأكيد رقم الهاتف
            <input dir="ltr" type="tel" value={confirmPhoneInput} onChange={e => { setConfirmPhoneInput(e.target.value); setPhoneError(''); }} placeholder="612345678" required className="mt-1 w-full rounded-xl border border-white/10 bg-slate-950 px-3 py-2.5 text-sm text-white outline-none focus:border-blue-500" />
          </label>
          {phoneError && <p role="alert" className="rounded-xl border border-amber-500/25 bg-amber-500/10 p-2.5 text-xs text-amber-200">{phoneError}</p>}
          <div className="flex flex-wrap justify-end gap-2 pt-1">
            <button type="button" onClick={logout} disabled={phoneBusy} className="rounded-xl border border-white/15 px-4 py-2.5 text-xs font-semibold text-slate-300 disabled:opacity-40">تسجيل الخروج</button>
            <button type="submit" disabled={phoneBusy} className="rounded-xl bg-blue-600 px-5 py-2.5 text-xs font-bold text-white disabled:opacity-40">{phoneBusy ? 'جارٍ الربط…' : 'حفظ وربط الرقم'}</button>
          </div>
        </form>
      </div>
    )}
    {!showPhonePrompt && <>
    <section className="py-8"><p className="text-sm text-blue-300">مساحتك الشخصية</p><h1 className="mt-2 text-3xl font-black">أهلاً بك في IMI</h1><p className="mt-2 text-sm text-slate-400">بيانات المحادثات تُقرأ وتُحدّث مباشرة من مشروع Firebase نفسه.</p></section>
    <section className="rounded-3xl border border-white/10 bg-slate-900/70 p-4 sm:p-5">
      <div className="flex flex-wrap gap-2">{visibleTabs.map((tab, index) => <button key={tab.label} onClick={() => selectTab(index)} aria-pressed={active === index} className={`rounded-xl px-4 py-3 text-sm font-semibold ${active === index ? 'bg-blue-600 text-white' : 'bg-white/5 text-slate-300'}`}>{tab.icon} {tab.label}</button>)}</div>
      <div className="mt-5">
        {active === 0 ? <ChatPanel key={user.uid}
          user={user} target={target?.owner === user.uid ? target : undefined} /> : active === 1 ? <StatusPanel user={user} /> : active === 2 ? <ReelsPanel key={user.uid} user={user} /> : active === 4 ? <ProfilePanel user={user} /> : active === 5 ? <FriendsPanel user={user} onOpenChatTab={(id, peer) => {
          if (auth.currentUser?.uid !== user.uid) return;
          setTarget({id, peer, owner:user.uid});
          setActive(0);
        }} /> : active === 3 ? <AcademyWorkspace user={user} /> : active === 6 && isAdmin ? <AcademyAdminPanel user={user} /> : <div className="min-h-48 rounded-2xl bg-white/[.035] p-6"><h2 className="text-xl font-bold">{visibleTabs[active]?.label ?? tabs[0].label}</h2><p className="mt-3 leading-7 text-slate-400">{visibleTabs[active]?.description ?? tabs[0].description}</p><p className="mt-4 text-xs text-slate-500">هذا القسم لم يُربط ببيانات Firebase بعد؛ لا نعرض محتوى تجريبياً على أنه حقيقي.</p></div>}
      </div>
    </section>
    <nav aria-label="التنقل الرئيسي" className="fixed inset-x-0 bottom-0 z-10 border-t border-white/10 bg-slate-950/95 px-2 py-3 backdrop-blur sm:hidden"><div className="mx-auto flex max-w-lg justify-around">{visibleTabs.map((tab, index) => <button key={tab.label} onClick={() => selectTab(index)} aria-pressed={active === index} className={`flex flex-col items-center gap-1 text-xs ${active === index ? 'text-blue-300' : 'text-slate-400'}`}><span className="text-lg">{tab.icon}</span>{tab.label}</button>)}</div></nav>
    </>}
  </main>;
}

