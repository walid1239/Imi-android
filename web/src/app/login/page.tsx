'use client';

import { FormEvent, useState, useRef } from 'react';
import { createUserWithEmailAndPassword, sendPasswordResetEmail, signInWithEmailAndPassword } from 'firebase/auth';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { auth, firebaseConfigured } from '@/lib/firebase/client';
import { ThemeQuickToggle } from '@/components/theme-controls';


function getArabicAuthError(error: unknown, action: 'email' | 'reset'): string {
  const code =
    typeof error === 'object' &&
    error !== null &&
    'code' in error &&
    typeof error.code === 'string'
      ? error.code
      : '';
  const errorMessage =
    typeof error === 'object' &&
    error !== null &&
    'message' in error &&
    typeof error.message === 'string'
      ? error.message
      : '';
  if (code === 'auth/configuration-not-found' || errorMessage.includes('CONFIGURATION_NOT_FOUND')) {
    return 'خدمة تسجيل الدخول في Firebase غير مكتملة الإعداد. راجع لوحة Firebase: Authentication ← Sign-in method، وفعّل طريقة الدخول التي تستخدمها، ثم تحقق من إعداد تطبيق الويب ومفتاح API والنطاقات المسموح بها.';
  }
  if (code === 'auth/operation-not-allowed') {
    return 'طريقة تسجيل الدخول هذه غير مفعّلة في Firebase. افتح Authentication ← Sign-in method وفعّلها لهذا المشروع.';
  }
  if (code === 'auth/invalid-api-key' || code === 'auth/app-not-authorized') {
    return 'إعداد تطبيق IMI لا يطابق مشروع Firebase أو أن مفتاح API غير صالح. تحقق من Project settings ← Your apps ومن متغيرات NEXT_PUBLIC_FIREBASE_* دون مشاركة أي مفاتيح خاصة.';
  }
  if (code === 'auth/unauthorized-domain' || errorMessage.includes('auth/unauthorized-domain')) {
    return 'عنوان الموقع غير مسموح له باستخدام Firebase Authentication. أضف نطاق الموقع الفعلي إلى Authentication ← Settings ← Authorized domains.';
  }
  if (code === 'auth/network-request-failed') return 'تعذر الاتصال بخدمة Firebase. تحقق من الإنترنت أو إعدادات الشبكة ثم حاول مجدداً.';
  if (code === 'auth/too-many-requests') return 'تم إيقاف المحاولات مؤقتاً لكثرتها. انتظر قليلاً ثم حاول مجدداً.';
  if (code === 'auth/invalid-credential' || code === 'auth/wrong-password' || code === 'auth/user-not-found') return 'بيانات الدخول غير صحيحة أو لا يوجد حساب بهذه البيانات.';
  if (code === 'auth/email-already-in-use') return 'هذا البريد مرتبط بحساب موجود. جرّب تسجيل الدخول بدلاً من إنشاء حساب جديد.';
  if (code === 'auth/weak-password') return 'كلمة المرور ضعيفة. استخدم ستة أحرف على الأقل.';
  if (action === 'reset') return 'تعذر إرسال رابط استعادة كلمة المرور. تحقق من إعداد Email/Password والبريد ثم حاول مجدداً.';
  return 'تعذر إكمال تسجيل الدخول. تحقق من إعداد Firebase ثم أعد المحاولة.';
}

export default function LoginPage() {
  const router = useRouter();
  const [mode, setMode] = useState<'login' | 'register'>('login');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [message, setMessage] = useState('');
  const [busy, setBusy] = useState(false);

  const emailField = useRef<HTMLInputElement>(null);
  const pending = useRef(false);
  const unavailable = 'خدمة الدخول غير متاحة حالياً. حاول لاحقاً أو تواصل مع إدارة الموقع.';

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (pending.current) return;
    setMessage('');
    if (!firebaseConfigured) { setMessage(unavailable); return; }
    pending.current = true;
    setBusy(true);
    try {
      auth.languageCode = document.documentElement.lang || 'ar';
      if (mode === 'login') await signInWithEmailAndPassword(auth, email.trim(), password);
      else await createUserWithEmailAndPassword(auth, email.trim(), password);
      router.replace('/app');
    } catch (error) {
      setMessage(getArabicAuthError(error, 'email'));
    } finally { pending.current = false; setBusy(false); }
  }

  async function resetPassword() {
    if (pending.current) return;
    if (!email.trim()) { emailField.current?.focus(); setMessage('أدخل بريدك الإلكتروني أولاً.'); return; }
    if (!emailField.current?.reportValidity()) return;
    if (!firebaseConfigured) { setMessage(unavailable); return; }
    pending.current = true;
    setBusy(true);
    const notice = 'إذا كان البريد مسجلاً، فستصلك رسالة إعادة تعيين كلمة المرور.';
    try {
      auth.languageCode = document.documentElement.lang || 'ar';
      await sendPasswordResetEmail(auth, email.trim());
      setMessage(notice);
    } catch (error) {
      setMessage((error as {code?:string})?.code === 'auth/user-not-found' ? notice : getArabicAuthError(error, 'reset'));
    } finally { pending.current = false; setBusy(false); }
  }

  return <main className="grid min-h-screen place-items-center px-5 py-10"><section className="w-full max-w-md rounded-3xl border border-white/10 bg-slate-900/80 p-7 shadow-2xl"><div className="flex items-center justify-between"><Link href="/" className="text-3xl font-black tracking-widest text-blue-400">IMI</Link><ThemeQuickToggle /></div><h1 className="mt-7 text-2xl font-bold">{mode === 'login' ? 'مرحباً بعودتك' : 'إنشاء حساب IMI'}</h1><p className="mt-2 text-sm leading-7 text-slate-400">سجّل الدخول لمتابعة محادثاتك ومحتواك.</p><form onSubmit={submit} className="mt-7 space-y-4"><label className="block text-sm">البريد الإلكتروني<input ref={emailField} name="email" dir="ltr" autoCapitalize="none" spellCheck={false} required type="email" autoComplete="email" value={email} onChange={e => setEmail(e.target.value)} className="mt-2 w-full rounded-xl border border-white/10 bg-slate-950 px-4 py-3 outline-none focus:border-blue-500" /></label><label className="block text-sm">كلمة المرور<input required name="password" dir="ltr" minLength={6} type="password" autoComplete={mode === 'login' ? 'current-password' : 'new-password'} value={password} onChange={e => setPassword(e.target.value)} className="mt-2 w-full rounded-xl border border-white/10 bg-slate-950 px-4 py-3 outline-none focus:border-blue-500" /></label><button disabled={busy} className="w-full rounded-xl bg-blue-600 px-4 py-3 font-bold disabled:opacity-50">{busy ? 'جارٍ التنفيذ…' : mode === 'login' ? 'تسجيل الدخول' : 'إنشاء الحساب'}</button></form><button disabled={busy} onClick={resetPassword} className="mt-4 block w-full text-center text-sm text-blue-300">نسيت كلمة المرور؟</button><button disabled={busy} onClick={() => { setPassword(''); setMode(mode === 'login' ? 'register' : 'login'); setMessage(''); }} className="mt-5 w-full text-sm text-slate-300">{mode === 'login' ? 'ليس لديك حساب؟ إنشاء حساب' : 'لديك حساب بالفعل؟ تسجيل الدخول'}</button>{message && <p role="status" className="mt-4 rounded-xl border border-amber-400/20 bg-amber-400/10 p-3 text-sm leading-6 text-amber-200">{message}</p>}</section></main>;
}
