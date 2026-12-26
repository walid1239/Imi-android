'use client';

import { FormEvent, useEffect, useState } from 'react';
import {
  AuthCredential,
  EmailAuthProvider,
  FacebookAuthProvider,
  GoogleAuthProvider,
  User,
  createUserWithEmailAndPassword,
  getRedirectResult,
  linkWithCredential,
  onAuthStateChanged,
  reload,
  sendEmailVerification,
  sendPasswordResetEmail,
  signInWithEmailAndPassword,
  signInWithPopup,
  signInWithRedirect,
  signOut,
  updateProfile,
} from 'firebase/auth';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { auth, firebaseConfigured } from '@/lib/firebase/client';
import { evaluateWebSessionUser } from '@/lib/auth/session-policy.mjs';
import { ThemeQuickToggle } from '@/components/theme-controls';

const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/;
const SAVED_EMAIL_KEY = 'imi_saved_email';
const PENDING_OAUTH_KEY = 'imi_pending_oauth_provider';

type AuthLang = 'ar' | 'fr' | 'en';

interface LoginCopy {
  dir: 'rtl' | 'ltr';
  homeLabel: string;
  tagline: string;
  activeSession: string;
  fallbackAccount: string;
  continueToApp: string;
  switchAccount: string;
  modeAria: string;
  tabLogin: string;
  tabRegister: string;
  loginTitle: string;
  registerTitle: string;
  loginSubtitle: string;
  registerSubtitle: string;
  connecting: string;
  orEmail: string;
  fullName: string;
  email: string;
  password: string;
  confirmPassword: string;
  showPassword: string;
  hidePassword: string;
  passwordStrong: string;
  passwordWeak: string;
  passwordsMatch: string;
  passwordsMismatch: string;
  rememberEmail: string;
  forgotPassword: string;
  working: string;
  submitLogin: string;
  submitRegister: string;
  switchToRegisterPrompt: string;
  switchToRegisterLink: string;
  switchToLoginPrompt: string;
  switchToLoginLink: string;
  resendVerification: string;
  backToLogin: string;
  agreePrefix: string;
  terms: string;
  andWord: string;
  privacy: string;
  errNeedName: string;
  errInvalidEmail: string;
  errWeakPassword: string;
  errMismatch: string;
  errShortPassword: string;
  errFirebaseUnconfigured: string;
  errVerifyRequired: string;
  infoRegisteredVerify: string;
  errResendNeedPassword: string;
  infoVerificationResent: string;
  infoResetSent: string;
  errSessionExpired: string;
  errRedirectFailed: string;
}

const LOGIN_COPY: Record<AuthLang, LoginCopy> = {
  ar: {
    dir: 'rtl',
    homeLabel: 'الرئيسية · IMI',
    tagline: 'تواصل · حالات · أكاديمية IMI',
    activeSession: 'جلسة نشطة',
    fallbackAccount: 'حسابك الحالي في IMI',
    continueToApp: 'متابعة إلى IMI',
    switchAccount: 'تبديل الحساب',
    modeAria: 'وضع الحساب',
    tabLogin: 'تسجيل الدخول',
    tabRegister: 'إنشاء حساب جديد',
    loginTitle: 'مرحباً بعودتك',
    registerTitle: 'انضم إلى IMI',
    loginSubtitle: 'سجّل الدخول للمتابعة إلى محادثاتك والأكاديمية',
    registerSubtitle: 'أنشئ حسابك بالبريد أو ادخل بنقرة واحدة',
    connecting: 'جارٍ الاتصال…',
    orEmail: 'أو عبر البريد الإلكتروني',
    fullName: 'الاسم الكامل',
    email: 'البريد الإلكتروني',
    password: 'كلمة المرور',
    confirmPassword: 'تأكيد كلمة المرور',
    showPassword: 'إظهار',
    hidePassword: 'إخفاء',
    passwordStrong: '✓ كلمة مرور قوية ومناسبة',
    passwordWeak: 'استخدم 8 أحرف على الأقل تتضمن حرفاً ورقماً',
    passwordsMatch: '✓ كلمتا المرور متطابقتان',
    passwordsMismatch: 'كلمتا المرور غير متطابقتين',
    rememberEmail: 'تذكر البريد',
    forgotPassword: 'نسيت كلمة المرور؟',
    working: 'جارٍ التنفيذ…',
    submitLogin: 'تسجيل الدخول',
    submitRegister: 'إنشاء حساب',
    switchToRegisterPrompt: 'ليس لديك حساب؟',
    switchToRegisterLink: 'إنشاء حساب جديد',
    switchToLoginPrompt: 'لديك حساب بالفعل؟',
    switchToLoginLink: 'تسجيل الدخول',
    resendVerification: 'إعادة إرسال رابط التفعيل',
    backToLogin: 'العودة لتسجيل الدخول',
    agreePrefix: 'بالمتابعة فإنك توافق على',
    terms: 'شروط الاستخدام',
    andWord: 'و',
    privacy: 'سياسة الخصوصية',
    errNeedName: 'يرجى إدخال الاسم الكامل (حرفان على الأقل).',
    errInvalidEmail: 'يرجى إدخال بريد إلكتروني صحيح.',
    errWeakPassword: 'استخدم كلمة مرور من 8 أحرف على الأقل تتضمن حرفاً ورقماً.',
    errMismatch: 'كلمتا المرور غير متطابقتين.',
    errShortPassword: 'كلمة المرور يجب أن تكون 6 أحرف على الأقل.',
    errFirebaseUnconfigured: 'إعداد Firebase غير مكتمل. يجب ضبط متغيرات البيئة قبل تسجيل الدخول.',
    errVerifyRequired: 'يجب تأكيد بريدك الإلكتروني عبر رابط التفعيل قبل الدخول إلى التطبيق.',
    infoRegisteredVerify: 'تم إنشاء الحساب وإرسال رابط التفعيل إلى بريدك الإلكتروني. فعّل بريدك ثم سجّل الدخول.',
    errResendNeedPassword: 'أدخل كلمة المرور لإعادة إرسال رابط التفعيل.',
    infoVerificationResent: 'تم إرسال رابط التفعيل مجدداً إلى بريدك الإلكتروني.',
    infoResetSent: 'إذا كان البريد مسجلاً، فستصلك رسالة إعادة تعيين كلمة المرور.',
    errSessionExpired: 'تعذر التحقق من الجلسة الحالية. يرجى إعادة تسجيل الدخول.',
    errRedirectFailed: 'تعذر فتح نافذة تسجيل الدخول. اسمح بالنوافذ المنبثقة ثم حاول مجدداً.',
  },
  fr: {
    dir: 'ltr',
    homeLabel: 'Accueil · IMI',
    tagline: 'Messagerie · Statuts · Académie IMI',
    activeSession: 'Session active',
    fallbackAccount: 'Votre compte IMI actuel',
    continueToApp: 'Continuer vers IMI',
    switchAccount: 'Changer de compte',
    modeAria: 'Mode du compte',
    tabLogin: 'Connexion',
    tabRegister: 'Créer un compte',
    loginTitle: 'Bon retour',
    registerTitle: 'Rejoindre IMI',
    loginSubtitle: 'Connectez-vous pour accéder à vos discussions et à l’académie',
    registerSubtitle: 'Créez un compte par e-mail ou en un clic',
    connecting: 'Connexion…',
    orEmail: 'Ou par e-mail',
    fullName: 'Nom complet',
    email: 'Adresse e-mail',
    password: 'Mot de passe',
    confirmPassword: 'Confirmer le mot de passe',
    showPassword: 'Afficher',
    hidePassword: 'Masquer',
    passwordStrong: '✓ Mot de passe robuste',
    passwordWeak: 'Au moins 8 caractères incluant une lettre et un chiffre',
    passwordsMatch: '✓ Les mots de passe correspondent',
    passwordsMismatch: 'Les mots de passe ne correspondent pas',
    rememberEmail: 'Mémoriser l’e-mail',
    forgotPassword: 'Mot de passe oublié ?',
    working: 'Traitement…',
    submitLogin: 'Se connecter',
    submitRegister: 'Créer un compte',
    switchToRegisterPrompt: 'Pas encore de compte ?',
    switchToRegisterLink: 'Créer un compte',
    switchToLoginPrompt: 'Déjà un compte ?',
    switchToLoginLink: 'Se connecter',
    resendVerification: 'Renvoyer le lien de vérification',
    backToLogin: 'Retour à la connexion',
    agreePrefix: 'En continuant, vous acceptez les',
    terms: 'Conditions d’utilisation',
    andWord: 'et la',
    privacy: 'Politique de confidentialité',
    errNeedName: 'Veuillez saisir votre nom complet (au moins 2 caractères).',
    errInvalidEmail: 'Veuillez saisir une adresse e-mail valide.',
    errWeakPassword: 'Utilisez au moins 8 caractères avec une lettre et un chiffre.',
    errMismatch: 'Les mots de passe ne correspondent pas.',
    errShortPassword: 'Le mot de passe doit contenir au moins 6 caractères.',
    errFirebaseUnconfigured: 'Configuration Firebase incomplète. Définissez les variables d’environnement.',
    errVerifyRequired: 'Veuillez confirmer votre e-mail via le lien reçu avant de continuer.',
    infoRegisteredVerify: 'Compte créé. Un lien de vérification a été envoyé à votre adresse e-mail.',
    errResendNeedPassword: 'Saisissez votre mot de passe pour renvoyer le lien de vérification.',
    infoVerificationResent: 'Un nouveau lien de vérification a été envoyé à votre e-mail.',
    infoResetSent: 'Si cet e-mail est enregistré, un lien de réinitialisation vous sera envoyé.',
    errSessionExpired: 'Session invalide ou expirée. Veuillez vous reconnecter.',
    errRedirectFailed: 'Impossible d’ouvrir la fenêtre de connexion. Autorisez les pop-ups puis réessayez.',
  },
  en: {
    dir: 'ltr',
    homeLabel: 'Home · IMI',
    tagline: 'Chat · Statuses · IMI Academy',
    activeSession: 'Active session',
    fallbackAccount: 'Your current IMI account',
    continueToApp: 'Continue to IMI',
    switchAccount: 'Switch account',
    modeAria: 'Account mode',
    tabLogin: 'Sign in',
    tabRegister: 'Create account',
    loginTitle: 'Welcome back',
    registerTitle: 'Join IMI',
    loginSubtitle: 'Sign in to continue to your chats and academy',
    registerSubtitle: 'Create your account with email or one tap',
    connecting: 'Connecting…',
    orEmail: 'Or continue with email',
    fullName: 'Full name',
    email: 'Email address',
    password: 'Password',
    confirmPassword: 'Confirm password',
    showPassword: 'Show',
    hidePassword: 'Hide',
    passwordStrong: '✓ Strong password',
    passwordWeak: 'Use at least 8 characters with a letter and a number',
    passwordsMatch: '✓ Passwords match',
    passwordsMismatch: 'Passwords do not match',
    rememberEmail: 'Remember email',
    forgotPassword: 'Forgot password?',
    working: 'Please wait…',
    submitLogin: 'Sign in',
    submitRegister: 'Create account',
    switchToRegisterPrompt: 'New to IMI?',
    switchToRegisterLink: 'Create account',
    switchToLoginPrompt: 'Already have an account?',
    switchToLoginLink: 'Sign in',
    resendVerification: 'Resend verification link',
    backToLogin: 'Back to sign in',
    agreePrefix: 'By continuing, you agree to the',
    terms: 'Terms of Use',
    andWord: 'and',
    privacy: 'Privacy Policy',
    errNeedName: 'Please enter your full name (at least 2 characters).',
    errInvalidEmail: 'Please enter a valid email address.',
    errWeakPassword: 'Use at least 8 characters including a letter and a number.',
    errMismatch: 'Passwords do not match.',
    errShortPassword: 'Password must be at least 6 characters long.',
    errFirebaseUnconfigured: 'Firebase configuration is incomplete. Configure environment variables first.',
    errVerifyRequired: 'Please verify your email address using the link sent to your inbox first.',
    infoRegisteredVerify: 'Account created and verification link sent. Verify your email, then sign in.',
    errResendNeedPassword: 'Enter your password to resend the verification link.',
    infoVerificationResent: 'A fresh verification link has been sent to your email.',
    infoResetSent: 'If that email is registered, a password reset link has been sent.',
    errSessionExpired: 'Could not verify your session. Please sign in again.',
    errRedirectFailed: 'Could not open the sign-in window. Allow pop-ups and try again.',
  },
};

function isStrongSignupPassword(value: string): boolean {
  return value.length >= 8 && /[a-zA-Z]/.test(value) && /\d/.test(value);
}

function getLocalizedAuthError(
  error: unknown,
  action: 'email' | 'reset' | 'google' | 'facebook',
  lang: AuthLang,
): string {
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
  if (code === 'auth/popup-closed-by-user' || code === 'auth/cancelled-popup-request') {
    return '';
  }

  // Keep Arabic messages exact for E2E regression tests & clarity.
  if (lang === 'ar') {
    if (code === 'auth/account-exists-with-different-credential') {
      return 'هذا البريد الإلكتروني مرتبط بطريقة دخول أخرى. سجّل الدخول بنفس الطريقة السابقة ثم اربط حساباتك من الإعدادات.';
    }
    if (code === 'auth/configuration-not-found' || errorMessage.includes('CONFIGURATION_NOT_FOUND')) {
      if (action === 'email' || action === 'reset') {
        return 'خدمة تسجيل الدخول بالبريد الإلكتروني غير مكتملة الإعداد في Firebase. تحقق من Authentication ← Sign-in method.';
      }
      return 'خدمة تسجيل الدخول غير مكتملة الإعداد في Firebase. تحقق من Authentication ← Sign-in method.';
    }
    if (code === 'auth/operation-not-allowed') {
      if (action === 'facebook') {
        return 'تسجيل الدخول عبر Facebook غير مفعّل بعد في وحدة التحكم أو بوابة فيسبوك للمطورين.';
      }
      if (action === 'google') {
        return 'تسجيل الدخول عبر Google غير مفعّل بعد في Firebase Console.';
      }
      return 'تسجيل الدخول بالبريد الإلكتروني وكلمة المرور غير مفعّل في Firebase.';
    }
    if (code === 'auth/invalid-api-key' || code === 'auth/app-not-authorized') {
      return 'إعداد تطبيق الويب لا يطابق مشروع Firebase الحالي. تحقق من متغيرات NEXT_PUBLIC_FIREBASE_* في بيئة النشر.';
    }
    if (code === 'auth/unauthorized-domain' || errorMessage.includes('auth/unauthorized-domain')) {
      return 'نطاق الموقع غير مسموح به في Firebase Authentication. أضف النطاق إلى Authorized domains.';
    }
    if (code === 'auth/network-request-failed') {
      return 'تعذر الاتصال بالخادم. تحقق من الاتصال بالإنترنت ثم حاول مجدداً.';
    }
    if (code === 'auth/too-many-requests') {
      return 'تم إيقاف المحاولات مؤقتاً لحماية حسابك. انتظر قليلاً ثم أعد المحاولة.';
    }
    if (code === 'auth/invalid-email') {
      return 'صيغة البريد الإلكتروني غير صحيحة.';
    }
    if (code === 'auth/invalid-credential' || code === 'auth/wrong-password' || code === 'auth/user-not-found') {
      return 'البريد الإلكتروني أو كلمة المرور غير صحيحة.';
    }
    if (code === 'auth/email-already-in-use') {
      return 'هذا البريد الإلكتروني مرتبط بحساب موجود بالفعل. جرّب تسجيل الدخول.';
    }
    if (code === 'auth/weak-password') {
      return 'كلمة المرور ضعيفة. استخدم 8 أحرف على الأقل تتضمن حرفاً ورقماً.';
    }
    if (action === 'reset') {
      return 'تعذر إرسال رابط استعادة كلمة المرور. تحقق من البريد الإلكتروني ثم حاول مجدداً.';
    }
    return 'تعذر إكمال العملية حالياً. تحقق من الاتصال بالإعدادات ثم أعد المحاولة.';
  }

  if (lang === 'fr') {
    if (code === 'auth/account-exists-with-different-credential') {
      return 'Cet e-mail est déjà associé à une autre méthode de connexion. Connectez-vous avec cette méthode.';
    }
    if (code === 'auth/operation-not-allowed') {
      if (action === 'facebook') return 'La connexion Facebook n’est pas encore activée dans Firebase / Meta Developers.';
      if (action === 'google') return 'La connexion Google n’est pas encore activée dans Firebase Console.';
      return 'La connexion par e-mail n’est pas activée dans Firebase.';
    }
    if (code === 'auth/unauthorized-domain' || errorMessage.includes('auth/unauthorized-domain')) {
      return 'Ce domaine n’est pas autorisé dans Firebase Authentication (Authorized domains).';
    }
    if (code === 'auth/network-request-failed') return 'Erreur réseau. Vérifiez votre connexion Internet.';
    if (code === 'auth/too-many-requests') return 'Trop de tentatives. Veuillez patienter avant de réessayer.';
    if (code === 'auth/invalid-email') return 'Format d’adresse e-mail invalide.';
    if (code === 'auth/invalid-credential' || code === 'auth/wrong-password' || code === 'auth/user-not-found') {
      return 'Adresse e-mail ou mot de passe incorrect.';
    }
    if (code === 'auth/email-already-in-use') return 'Cet e-mail est déjà utilisé. Essayez de vous connecter.';
    if (code === 'auth/weak-password') return 'Mot de passe trop faible (8 caractères, lettre + chiffre).';
    return 'Impossible de terminer l’opération pour le moment. Réessayez.';
  }

  if (code === 'auth/account-exists-with-different-credential') {
    return 'This email is already linked to another sign-in method. Sign in with that method instead.';
  }
  if (code === 'auth/operation-not-allowed') {
    if (action === 'facebook') return 'Facebook sign-in is not yet enabled in Firebase Console or Meta Developers.';
    if (action === 'google') return 'Google sign-in is not yet enabled in Firebase Console.';
    return 'Email/password sign-in is not enabled in Firebase.';
  }
  if (code === 'auth/unauthorized-domain' || errorMessage.includes('auth/unauthorized-domain')) {
    return 'This domain is not authorized in Firebase Authentication (Authorized domains).';
  }
  if (code === 'auth/network-request-failed') return 'Network error. Check your internet connection and retry.';
  if (code === 'auth/too-many-requests') return 'Too many attempts. Please wait a moment before trying again.';
  if (code === 'auth/invalid-email') return 'Invalid email address format.';
  if (code === 'auth/invalid-credential' || code === 'auth/wrong-password' || code === 'auth/user-not-found') {
    return 'Incorrect email or password.';
  }
  if (code === 'auth/email-already-in-use') return 'This email is already registered. Try signing in.';
  if (code === 'auth/weak-password') return 'Password is too weak (use at least 8 characters with a letter and number).';
  return 'Could not complete the request right now. Please try again.';
}

function AuroraHero({
  lang,
  onLangChange,
  copy,
}: {
  lang: AuthLang;
  onLangChange: (next: AuthLang) => void;
  copy: LoginCopy;
}) {
  return (
    <div
      className="relative h-60 w-full overflow-hidden"
      style={{
        background: 'linear-gradient(155deg, #07112e 0%, #132a6b 52%, #34227a 100%)',
      }}
    >
      {/* Layered aurora waves (blue, purple, cyan, pink) */}
      <svg
        viewBox="0 0 1440 320"
        preserveAspectRatio="none"
        className="pointer-events-none absolute inset-x-0 bottom-0 h-36 w-full"
        aria-hidden="true"
      >
        <defs>
          <linearGradient id="imi-wave-cyan" x1="0%" y1="0%" x2="100%" y2="0%">
            <stop offset="0%" stopColor="#06b6d4" stopOpacity="0.55" />
            <stop offset="50%" stopColor="#3d6bff" stopOpacity="0.45" />
            <stop offset="100%" stopColor="#8b5cf6" stopOpacity="0.55" />
          </linearGradient>
          <linearGradient id="imi-wave-pink" x1="0%" y1="0%" x2="100%" y2="0%">
            <stop offset="0%" stopColor="#6c3dff" stopOpacity="0.6" />
            <stop offset="50%" stopColor="#ec4899" stopOpacity="0.42" />
            <stop offset="100%" stopColor="#22d3ee" stopOpacity="0.48" />
          </linearGradient>
        </defs>
        <path
          fill="url(#imi-wave-cyan)"
          d="M0,128L60,149.3C120,171,240,213,360,197.3C480,181,600,107,720,101.3C840,96,960,160,1080,181.3C1200,203,1320,181,1380,170.7L1440,160L1440,320L0,320Z"
        />
        <path
          fill="url(#imi-wave-pink)"
          d="M0,192L80,176C160,160,320,128,480,144C640,160,800,224,960,224C1120,224,1280,160,1360,128L1440,96L1440,320L0,320Z"
        />
        <path
          fill="var(--background)"
          d="M0,256L80,245.3C160,235,320,213,480,218.7C640,224,800,256,960,261.3C1120,267,1280,245,1360,234.7L1440,224L1440,320L0,320Z"
        />
      </svg>

      <div className="pointer-events-none absolute -top-10 left-6 h-44 w-44 rounded-full bg-cyan-400/25 blur-3xl" />
      <div className="pointer-events-none absolute -top-6 right-6 h-44 w-44 rounded-full bg-pink-500/25 blur-3xl" />

      <div className="relative z-10 flex items-center justify-between gap-2 px-4 pt-4">
        <Link
          href="/"
          className="inline-flex min-h-10 items-center rounded-full border border-white/20 bg-white/10 px-3.5 text-xs font-bold tracking-wide text-white backdrop-blur-sm transition hover:bg-white/20"
        >
          {copy.homeLabel}
        </Link>
        <div className="flex items-center gap-1.5">
          <div
            role="group"
            aria-label="Language"
            className="flex items-center rounded-full border border-white/20 bg-white/10 p-0.5 backdrop-blur-sm"
          >
            {(['ar', 'fr', 'en'] as AuthLang[]).map(item => (
              <button
                key={item}
                type="button"
                onClick={() => onLangChange(item)}
                className={`min-h-8 min-w-9 rounded-full px-2 text-[11px] font-bold uppercase transition ${
                  lang === item ? 'bg-white text-[#132a6b] shadow-sm' : 'text-white/85 hover:text-white'
                }`}
              >
                {item}
              </button>
            ))}
          </div>
          <ThemeQuickToggle />
        </div>
      </div>

      <div className="relative z-10 mt-3 flex flex-col items-center justify-center gap-2 text-center">
        <div className="grid h-14 w-14 place-items-center rounded-2xl bg-gradient-to-br from-cyan-400 via-blue-500 to-purple-600 shadow-lg ring-2 ring-white/40">
          <span className="text-xl font-black tracking-wider text-white">IMI</span>
        </div>
        <span className="text-xl font-black tracking-[0.18em] text-white drop-shadow-sm">IMI</span>
      </div>
    </div>
  );
}

function GoogleIcon() {
  return (
    <svg viewBox="0 0 24 24" className="h-5 w-5 shrink-0" aria-hidden="true">
      <path
        fill="#EA4335"
        d="M12 5.04c1.68 0 3.19.58 4.38 1.71l3.27-3.27C17.68 1.64 15.09.6 12 .6 7.56.6 3.71 3.15 1.84 6.86l3.82 2.96C6.57 7.1 9.06 5.04 12 5.04z"
      />
      <path
        fill="#4285F4"
        d="M23.4 12.27c0-.79-.07-1.55-.2-2.27H12v4.3h6.41a5.48 5.48 0 0 1-2.38 3.6l3.68 2.86c2.15-1.98 3.69-4.91 3.69-8.49z"
      />
      <path
        fill="#FBBC05"
        d="M5.66 14.18A7.01 7.01 0 0 1 5.29 12c0-.76.13-1.49.37-2.18L1.84 6.86A11.38 11.38 0 0 0 .6 12c0 1.84.44 3.57 1.24 5.14l3.82-2.96z"
      />
      <path
        fill="#34A853"
        d="M12 23.4c3.09 0 5.68-1.02 7.57-2.77l-3.68-2.86c-1.02.69-2.33 1.11-3.89 1.11-2.94 0-5.43-2.06-6.34-4.82L1.84 17.14C3.71 20.85 7.56 23.4 12 23.4z"
      />
    </svg>
  );
}

function FacebookIcon() {
  return (
    <span
      className="grid h-5 w-5 shrink-0 place-items-center rounded-full bg-[#1877F2] text-sm font-black leading-none text-white"
      aria-hidden="true"
    >
      f
    </span>
  );
}

export default function LoginPage() {
  const router = useRouter();
  const [lang, setLang] = useState<AuthLang>('ar');
  const [mode, setMode] = useState<'login' | 'register'>('login');
  const [fullName, setFullName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  // Do NOT force remembering email by default.
  const [rememberEmail, setRememberEmail] = useState(false);
  const [showPassword, setShowPassword] = useState(false);
  const [message, setMessage] = useState('');
  const [messageKind, setMessageKind] = useState<'error' | 'info'>('error');
  const [formReady, setFormReady] = useState(false);
  const [busy, setBusy] = useState(false);
  const [socialBusy, setSocialBusy] = useState<'google' | 'facebook' | null>(null);
  const [needVerification, setNeedVerification] = useState(false);
  const [existingUser, setExistingUser] = useState<User | null>(null);
  // Security: Pending account-link credential is kept strictly in memory (never localStorage/sessionStorage).
  const [pendingLink, setPendingLink] = useState<{
    credential: AuthCredential;
    providerId: 'google.com' | 'facebook.com' | 'password';
    providerLabel: string;
    email: string;
  } | null>(null);

  const copy = LOGIN_COPY[lang];

  function getPendingLinkPrompt(providerLabel: string, linkEmail: string): string {
    const emailHint = linkEmail ? ` (${linkEmail})` : '';
    if (lang === 'fr') {
      return `Ce compte${emailHint} utilise déjà une autre méthode. Connectez-vous avec votre méthode précédente pour lier ${providerLabel} en toute sécurité.`;
    }
    if (lang === 'en') {
      return `This account${emailHint} already uses another sign-in method. Sign in with your existing method first to securely link ${providerLabel}.`;
    }
    return `هذا الحساب${emailHint} مسجّل بطريقة دخول أخرى. سجّل الدخول أولاً بطريقتك السابقة لإعادة التحقق، ثم سيتم ربط ${providerLabel} تلقائياً وبأمان.`;
  }

  function getFacebookNoEmailNotice(): string {
    if (lang === 'fr') {
      return 'Connecté via Facebook sans adresse e-mail partagée. Vous pouvez associer Google dans les paramètres.';
    }
    if (lang === 'en') {
      return 'Signed in with Facebook without a shared email address. You can link Google later in Settings.';
    }
    return 'تم الدخول عبر Facebook بدون مشاركة البريد الإلكتروني. يمكنك إضافة بريد إلكتروني أو ربط Google من الإعدادات.';
  }

  async function finalizeWithOptionalLink(signedInUser: User, viaFacebook: boolean) {
    if (pendingLink) {
      const pending = pendingLink;
      setPendingLink(null);
      const userProviders = signedInUser.providerData.map(p => p.providerId);
      const signedInEmail = (signedInUser.email ?? '').trim().toLowerCase();
      const pendingEmail = pending.email.trim().toLowerCase();
      const emailCompatible = !signedInEmail || !pendingEmail || signedInEmail === pendingEmail;
      if (!userProviders.includes(pending.providerId) && emailCompatible) {
        try {
          await linkWithCredential(signedInUser, pending.credential);
        } catch {
          // Keep the verified signed-in session active even if linking could not complete.
        }
      }
      return;
    }
    if (viaFacebook && !signedInUser.email) {
      setMessageKind('info');
      setMessage(getFacebookNoEmailNotice());
    }
  }

  // Restore remembered email only if the user explicitly saved it previously.
  useEffect(() => {
    try {
      const saved = window.localStorage.getItem(SAVED_EMAIL_KEY);
      if (saved && saved.trim()) {
        setEmail(saved.trim());
        setRememberEmail(true);
      }
    } catch {
      // Ignore storage access errors in restricted browsers.
    } finally {
      setFormReady(true);
    }
  }, []);

  // Track active valid session & OAuth redirect completion with accurate provider attribution.
  useEffect(() => {
    if (!firebaseConfigured) return;
    let active = true;

    const unsubscribe = onAuthStateChanged(auth, current => {
      if (!active) return;
      const check = evaluateWebSessionUser(current);
      if (current && check.status === 'valid') {
        setExistingUser(current);
      } else {
        setExistingUser(null);
      }
    });

    const pendingProviderRaw = (() => {
      try {
        return window.sessionStorage.getItem(PENDING_OAUTH_KEY);
      } catch {
        return null;
      }
    })();
    const pendingProvider: 'google' | 'facebook' =
      pendingProviderRaw === 'facebook' ? 'facebook' : 'google';

    getRedirectResult(auth)
      .then(async result => {
        try {
          window.sessionStorage.removeItem(PENDING_OAUTH_KEY);
        } catch {
          // Ignore storage errors.
        }
        if (!active || !result?.user) return;
        const check = evaluateWebSessionUser(result.user);
        if (check.status === 'valid') {
          try {
            await result.user.getIdToken(true);
          } catch {
            // Proceeding with current valid session token.
          }
          router.replace('/app');
        } else {
          await signOut(auth);
          setMessageKind('error');
          setMessage(LOGIN_COPY[lang].errSessionExpired);
        }
      })
      .catch(error => {
        try {
          window.sessionStorage.removeItem(PENDING_OAUTH_KEY);
        } catch {
          // Ignore storage errors.
        }
        if (!active) return;
        const msg = getLocalizedAuthError(error, pendingProvider, lang);
        if (msg) {
          setMessageKind('error');
          setMessage(msg);
        }
      });

    return () => {
      active = false;
      unsubscribe();
    };
  }, [router, lang]);

  function switchMode(nextMode: 'login' | 'register') {
    setMode(nextMode);
    setNeedVerification(false);
    setConfirmPassword('');
    setMessage('');
  }

  async function switchAccount() {
    if (busy || !firebaseConfigured) return;
    setBusy(true);
    try {
      await signOut(auth);
      setExistingUser(null);
      setMessage('');
    } finally {
      setBusy(false);
    }
  }

  function persistRememberedEmail(cleanEmail: string) {
    try {
      if (rememberEmail && cleanEmail) {
        window.localStorage.setItem(SAVED_EMAIL_KEY, cleanEmail);
      } else {
        window.localStorage.removeItem(SAVED_EMAIL_KEY);
      }
    } catch {
      // Ignore storage errors.
    }
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!formReady || busy) return;
    setMessage('');
    setMessageKind('error');
    setNeedVerification(false);
    const cleanEmail = email.trim().toLowerCase();
    const cleanName = fullName.trim();
    if (mode === 'register' && cleanName.length < 2) {
      setMessage(copy.errNeedName);
      return;
    }
    if (!EMAIL_PATTERN.test(cleanEmail)) {
      setMessage(copy.errInvalidEmail);
      return;
    }
    if (mode === 'register') {
      if (!isStrongSignupPassword(password)) {
        setMessage(copy.errWeakPassword);
        return;
      }
      if (password !== confirmPassword) {
        setMessage(copy.errMismatch);
        return;
      }
    } else if (password.length < 6) {
      setMessage(copy.errShortPassword);
      return;
    }
    if (!firebaseConfigured) {
      setMessage(copy.errFirebaseUnconfigured);
      return;
    }
    persistRememberedEmail(cleanEmail);
    setBusy(true);
    try {
      if (mode === 'login') {
        const cred = await signInWithEmailAndPassword(auth, cleanEmail, password);
        try {
          await reload(cred.user);
        } catch {
          // Proceed with cached flag if reload hits transient timeout.
        }
        const refreshed = auth.currentUser ?? cred.user;
        if (!refreshed.emailVerified) {
          await signOut(auth);
          setNeedVerification(true);
          setMessageKind('error');
          setMessage(copy.errVerifyRequired);
          return;
        }
        await finalizeWithOptionalLink(refreshed, false);
        try {
          await refreshed.getIdToken(true);
        } catch {
          // Keep session moving on transient refresh delay.
        }
        router.replace('/app');
      } else {
        const cred = await createUserWithEmailAndPassword(auth, cleanEmail, password);
        try {
          await updateProfile(cred.user, { displayName: cleanName.slice(0, 60) });
        } catch {
          // Continue even if profile displayName update lags.
        }
        await sendEmailVerification(cred.user);
        await signOut(auth);
        setMode('login');
        setConfirmPassword('');
        setNeedVerification(true);
        setMessageKind('info');
        setMessage(copy.infoRegisteredVerify);
      }
    } catch (error) {
      const code =
        typeof error === 'object' && error !== null && 'code' in error && typeof error.code === 'string'
          ? error.code
          : '';
      if (mode === 'register' && code === 'auth/email-already-in-use' && EMAIL_PATTERN.test(cleanEmail) && password.length >= 6) {
        setPendingLink({
          credential: EmailAuthProvider.credential(cleanEmail, password),
          providerId: 'password',
          providerLabel: 'Email',
          email: cleanEmail,
        });
        setMessageKind('info');
        setMessage(getPendingLinkPrompt('Email', cleanEmail));
      } else {
        setMessage(getLocalizedAuthError(error, 'email', lang));
      }
    } finally {
      setBusy(false);
    }
  }

  async function signInWithProvider(kind: 'google' | 'facebook') {
    if (busy) return;
    setMessage('');
    setMessageKind('error');
    setNeedVerification(false);
    if (!firebaseConfigured) {
      setMessage(copy.errFirebaseUnconfigured);
      return;
    }
    const provider =
      kind === 'google'
        ? new GoogleAuthProvider()
        : (() => {
            const p = new FacebookAuthProvider();
            p.addScope('email');
            p.addScope('public_profile');
            return p;
          })();
    setBusy(true);
    setSocialBusy(kind);
    try {
      const cred = await signInWithPopup(auth, provider);
      const check = evaluateWebSessionUser(cred.user);
      if (check.status !== 'valid') {
        await signOut(auth);
        setMessageKind('error');
        setMessage(copy.errSessionExpired);
        return;
      }
      await finalizeWithOptionalLink(cred.user, kind === 'facebook');
      try {
        await cred.user.getIdToken(true);
      } catch {
        // Proceed with valid popup credential.
      }
      router.replace('/app');
    } catch (error) {
      const code =
        typeof error === 'object' && error !== null && 'code' in error && typeof error.code === 'string'
          ? error.code
          : '';
      if (code === 'auth/account-exists-with-different-credential') {
        const collisionCred =
          kind === 'google'
            ? GoogleAuthProvider.credentialFromError(error as Parameters<typeof GoogleAuthProvider.credentialFromError>[0])
            : FacebookAuthProvider.credentialFromError(error as Parameters<typeof FacebookAuthProvider.credentialFromError>[0]);
        const collisionEmail =
          typeof error === 'object' &&
          error !== null &&
          'customData' in error &&
          typeof (error as { customData?: { email?: unknown } }).customData?.email === 'string'
            ? ((error as { customData?: { email?: string } }).customData?.email ?? '').trim().toLowerCase()
            : '';
        if (collisionCred) {
          const providerLabel = kind === 'google' ? 'Google' : 'Facebook';
          setPendingLink({
            credential: collisionCred,
            providerId: kind === 'google' ? 'google.com' : 'facebook.com',
            providerLabel,
            email: collisionEmail,
          });
          if (collisionEmail && !email) {
            setEmail(collisionEmail);
          }
          setMessageKind('info');
          setMessage(getPendingLinkPrompt(providerLabel, collisionEmail));
          return;
        }
      }
      if (code === 'auth/popup-blocked') {
        try {
          window.sessionStorage.setItem(PENDING_OAUTH_KEY, kind);
          await signInWithRedirect(auth, provider);
          return;
        } catch (redirectError) {
          try {
            window.sessionStorage.removeItem(PENDING_OAUTH_KEY);
          } catch {
            // Ignore storage errors.
          }
          const msg = getLocalizedAuthError(redirectError, kind, lang) || copy.errRedirectFailed;
          setMessageKind('error');
          setMessage(msg);
          return;
        }
      }
      const msg = getLocalizedAuthError(error, kind, lang);
      if (msg) {
        setMessageKind('error');
        setMessage(msg);
      }
    } finally {
      setSocialBusy(null);
      setBusy(false);
    }
  }

  async function resendVerification() {
    const cleanEmail = email.trim().toLowerCase();
    if (!EMAIL_PATTERN.test(cleanEmail)) {
      setMessageKind('error');
      setMessage(copy.errInvalidEmail);
      return;
    }
    if (password.length < 6) {
      setMessageKind('error');
      setMessage(copy.errResendNeedPassword);
      return;
    }
    if (!firebaseConfigured) {
      setMessageKind('error');
      setMessage(copy.errFirebaseUnconfigured);
      return;
    }
    setBusy(true);
    setMessage('');
    try {
      const cred = await signInWithEmailAndPassword(auth, cleanEmail, password);
      try {
        await reload(cred.user);
      } catch {
        // Ignore transient reload failures.
      }
      const refreshed = auth.currentUser ?? cred.user;
      if (refreshed.emailVerified) {
        router.replace('/app');
        return;
      }
      await sendEmailVerification(refreshed);
      await signOut(auth);
      setMessageKind('info');
      setMessage(copy.infoVerificationResent);
    } catch (error) {
      try {
        await signOut(auth);
      } catch {
        // Ignore cleanup errors.
      }
      setMessageKind('error');
      setMessage(getLocalizedAuthError(error, 'email', lang));
    } finally {
      setBusy(false);
    }
  }

  async function resetPassword() {
    const cleanEmail = email.trim().toLowerCase();
    if (!EMAIL_PATTERN.test(cleanEmail)) {
      setMessageKind('error');
      setMessage(copy.errInvalidEmail);
      return;
    }
    if (!firebaseConfigured) {
      setMessageKind('error');
      setMessage(copy.errFirebaseUnconfigured);
      return;
    }
    setBusy(true);
    try {
      await sendPasswordResetEmail(auth, cleanEmail);
      setMessageKind('info');
      setMessage(copy.infoResetSent);
    } catch (error) {
      setMessageKind('error');
      setMessage(getLocalizedAuthError(error, 'reset', lang));
    } finally {
      setBusy(false);
    }
  }

  const passwordStrong = isStrongSignupPassword(password);
  const passwordsMatch = confirmPassword.length > 0 && confirmPassword === password;

  return (
    <main dir={copy.dir} className="min-h-screen w-full pb-12" style={{ backgroundColor: 'var(--background)' }}>
      <AuroraHero lang={lang} onLangChange={setLang} copy={copy} />

      <div className="relative z-10 mx-auto -mt-8 w-full max-w-md px-4">
        {existingUser && (
          <div
            className="mb-4 rounded-3xl border p-4 shadow-lg"
            style={{
              backgroundColor: 'var(--surface)',
              borderColor: 'var(--border)',
            }}
          >
            <p className="text-xs font-semibold text-blue-600">{copy.activeSession}</p>
            <p className="mt-1 text-sm font-bold" style={{ color: 'var(--text)' }}>
              {existingUser.displayName || existingUser.email || copy.fallbackAccount}
            </p>
            <div className="mt-3 flex flex-wrap gap-2">
              <button
                type="button"
                disabled={busy}
                onClick={() => router.replace('/app')}
                className="flex-1 rounded-2xl bg-blue-600 px-4 py-2.5 text-xs font-bold text-white transition hover:bg-blue-500 disabled:opacity-50"
              >
                {copy.continueToApp}
              </button>
              <button
                type="button"
                disabled={busy}
                onClick={switchAccount}
                className="rounded-2xl border px-4 py-2.5 text-xs font-semibold transition hover:opacity-80 disabled:opacity-50"
                style={{
                  borderColor: 'var(--border)',
                  color: 'var(--text)',
                }}
              >
                {copy.switchAccount}
              </button>
            </div>
          </div>
        )}

        <section
          className="rounded-[28px] border bg-white p-6 shadow-xl sm:p-7"
          style={{
            borderColor: 'var(--border)',
          }}
        >
          {/* Mode switcher (ARIA tablist keeps submit button unambiguous) */}
          <div
            role="tablist"
            aria-label={copy.modeAria}
            className="grid grid-cols-2 gap-1 rounded-2xl border p-1"
            style={{
              backgroundColor: 'var(--surface-raised)',
              borderColor: 'var(--border)',
            }}
          >
            <button
              type="button"
              role="tab"
              aria-selected={mode === 'login'}
              disabled={busy}
              onClick={() => switchMode('login')}
              className={`min-h-11 rounded-xl text-sm font-bold transition ${
                mode === 'login' ? 'bg-white shadow-sm' : 'opacity-75 hover:opacity-100'
              }`}
              style={
                mode === 'login'
                  ? { color: 'var(--primary)' }
                  : { color: 'var(--muted)' }
              }
            >
              {copy.tabLogin}
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={mode === 'register'}
              disabled={busy}
              onClick={() => switchMode('register')}
              className={`min-h-11 rounded-xl text-sm font-bold transition ${
                mode === 'register' ? 'bg-white shadow-sm' : 'opacity-75 hover:opacity-100'
              }`}
              style={
                mode === 'register'
                  ? { color: 'var(--primary)' }
                  : { color: 'var(--muted)' }
              }
            >
              {copy.tabRegister}
            </button>
          </div>

          <div className="mt-5 text-center">
            <h1 className="text-2xl font-extrabold text-slate-900">
              {mode === 'login' ? copy.loginTitle : copy.registerTitle}
            </h1>
            <p className="mt-1 text-xs leading-5 text-slate-500">
              {mode === 'login' ? copy.loginSubtitle : copy.registerSubtitle}
            </p>
          </div>

          {/* Google and Facebook ONLY (no Apple / Discord / TikTok) */}
          <div className="mt-5 grid grid-cols-2 gap-3">
            <button
              type="button"
              disabled={busy}
              onClick={() => signInWithProvider('google')}
              className="flex min-h-12 items-center justify-center gap-2 rounded-2xl border border-slate-200 bg-slate-50 px-3 text-sm font-semibold text-slate-800 transition hover:bg-slate-100 disabled:opacity-60"
            >
              {socialBusy === 'google' ? (
                <span className="text-xs">{copy.connecting}</span>
              ) : (
                <>
                  <GoogleIcon />
                  <span>Google</span>
                </>
              )}
            </button>

            <button
              type="button"
              disabled={busy}
              onClick={() => signInWithProvider('facebook')}
              className="flex min-h-12 items-center justify-center gap-2 rounded-2xl border border-[#1877F2]/35 bg-[#1877F2]/5 px-3 text-sm font-semibold text-slate-800 transition hover:bg-[#1877F2]/10 disabled:opacity-60"
            >
              {socialBusy === 'facebook' ? (
                <span className="text-xs">{copy.connecting}</span>
              ) : (
                <>
                  <FacebookIcon />
                  <span>Facebook</span>
                </>
              )}
            </button>
          </div>

          <div className="my-5 flex items-center gap-3">
            <span className="h-px flex-1 bg-slate-200" />
            <span className="text-xs font-medium text-slate-500">{copy.orEmail}</span>
            <span className="h-px flex-1 bg-slate-200" />
          </div>

          <form onSubmit={submit} className="space-y-3.5" noValidate>
            {mode === 'register' && (
              <label className="block text-sm font-medium text-slate-800">
                {copy.fullName}
                <input
                  required
                  type="text"
                  autoComplete="name"
                  disabled={!formReady} value={fullName}
                  onChange={e => setFullName(e.target.value)}
                  placeholder={copy.fullName}
                  className="mt-1.5 w-full rounded-2xl border border-slate-200 bg-slate-50 px-4 py-3 text-slate-900 outline-none transition focus:border-blue-500 focus:bg-white"
                />
              </label>
            )}

            <label className="block text-sm font-medium text-slate-800">
              {copy.email}
              <input
                required
                type="email"
                autoComplete="email"
                disabled={!formReady} value={email}
                onChange={e => setEmail(e.target.value)}
                placeholder="name@example.com"
                className="mt-1.5 w-full rounded-2xl border border-slate-200 bg-slate-50 px-4 py-3 text-slate-900 outline-none transition focus:border-blue-500 focus:bg-white"
              />
            </label>

            <div className="block text-sm font-medium text-slate-800">
              <label htmlFor="login-password">{copy.password}</label>
              <div className="relative mt-1.5">
                <input
                  id="login-password"
                  required
                  minLength={6}
                  type={showPassword ? 'text' : 'password'}
                  autoComplete={mode === 'login' ? 'current-password' : 'new-password'}
                  disabled={!formReady} value={password}
                  onChange={e => setPassword(e.target.value)}
                  className={`w-full rounded-2xl border border-slate-200 bg-slate-50 py-3 text-slate-900 outline-none transition focus:border-blue-500 focus:bg-white ${
                    copy.dir === 'rtl' ? 'pl-16 pr-4' : 'pl-4 pr-16'
                  }`}
                />
                <button
                  type="button"
                  onClick={() => setShowPassword(current => !current)}
                  aria-label={showPassword ? copy.hidePassword : copy.showPassword}
                  className={`absolute inset-y-0 my-auto h-9 rounded-lg px-2 text-xs font-semibold text-slate-500 ${
                    copy.dir === 'rtl' ? 'left-2' : 'right-2'
                  }`}
                >
                  {showPassword ? copy.hidePassword : copy.showPassword}
                </button>
              </div>
              {mode === 'register' && password.length > 0 && (
                <p
                  className={`mt-1.5 text-xs font-medium ${
                    passwordStrong ? 'text-emerald-600' : 'text-amber-600'
                  }`}
                >
                  {passwordStrong ? copy.passwordStrong : copy.passwordWeak}
                </p>
              )}
            </div>

            {mode === 'register' && (
              <label className="block text-sm font-medium text-slate-800">
                {copy.confirmPassword}
                <input
                  required
                  minLength={8}
                  type={showPassword ? 'text' : 'password'}
                  autoComplete="new-password"
                  disabled={!formReady} value={confirmPassword}
                  onChange={e => setConfirmPassword(e.target.value)}
                  className="mt-1.5 w-full rounded-2xl border border-slate-200 bg-slate-50 px-4 py-3 text-slate-900 outline-none transition focus:border-blue-500 focus:bg-white"
                />
                {confirmPassword.length > 0 && (
                  <p
                    className={`mt-1 text-xs font-medium ${
                      passwordsMatch ? 'text-emerald-600' : 'text-rose-600'
                    }`}
                  >
                    {passwordsMatch ? copy.passwordsMatch : copy.passwordsMismatch}
                  </p>
                )}
              </label>
            )}

            <div className="flex items-center justify-between pt-0.5">
              <label className="inline-flex cursor-pointer items-center gap-2 text-xs font-medium text-slate-500">
                <input
                  type="checkbox"
                  checked={rememberEmail}
                  onChange={e => setRememberEmail(e.target.checked)}
                  className="h-4 w-4 rounded accent-blue-600"
                />
                <span>{copy.rememberEmail}</span>
              </label>

              {mode === 'login' && (
                <button
                  type="button"
                  disabled={busy}
                  onClick={resetPassword}
                  className="min-h-9 text-xs font-semibold text-blue-600 hover:underline disabled:opacity-50"
                >
                  {copy.forgotPassword}
                </button>
              )}
            </div>

            <button
              type="submit"
              disabled={busy}
              className="min-h-13 w-full rounded-2xl px-4 py-3.5 text-base font-bold text-white shadow-md transition hover:opacity-95 disabled:opacity-60"
              style={{
                background: 'linear-gradient(90deg, #3d6bff 0%, #6c3dff 52%, #9333ea 100%)',
              }}
            >
              {busy && !socialBusy
                ? copy.working
                : mode === 'login'
                  ? copy.submitLogin
                  : copy.submitRegister}
            </button>
          </form>

          <p className="mt-4 text-center text-xs text-slate-500">
            {mode === 'login' ? copy.switchToRegisterPrompt : copy.switchToLoginPrompt}{' '}
            <button
              type="button"
              disabled={busy}
              onClick={() => switchMode(mode === 'login' ? 'register' : 'login')}
              className="font-bold text-[#6c3dff] hover:underline disabled:opacity-50"
            >
              {mode === 'login' ? copy.switchToRegisterLink : copy.switchToLoginLink}
            </button>
          </p>

          {message && (
            <div className="mt-4 space-y-2.5">
              <p
                role={messageKind === 'error' ? 'alert' : 'status'}
                className={
                  messageKind === 'info'
                    ? 'rounded-2xl border border-emerald-400/30 bg-emerald-500/10 p-3 text-center text-sm leading-6 text-emerald-700'
                    : 'rounded-2xl border border-amber-400/30 bg-amber-500/10 p-3 text-center text-sm leading-6 text-amber-800'
                }
              >
                {message}
              </p>
              {pendingLink && (
                <button
                  type="button"
                  disabled={busy}
                  onClick={() => {
                    setPendingLink(null);
                    setMessage('');
                  }}
                  className="w-full rounded-2xl border border-slate-200 px-4 py-2 text-xs font-semibold text-slate-700 transition hover:bg-slate-50 disabled:opacity-50"
                >
                  {lang === 'fr' ? 'Annuler la liaison' : lang === 'en' ? 'Cancel account linking' : 'إلغاء ربط الحساب'}
                </button>
              )}
              {needVerification && (
                <div className="flex flex-col gap-2 sm:flex-row">
                  <button
                    type="button"
                    disabled={busy}
                    onClick={resendVerification}
                    className="flex-1 rounded-2xl border border-blue-500/35 px-4 py-2.5 text-xs font-semibold text-blue-600 disabled:opacity-50"
                  >
                    {copy.resendVerification}
                  </button>
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() => switchMode('login')}
                    className="rounded-2xl border border-slate-200 px-4 py-2.5 text-xs font-semibold text-slate-700 disabled:opacity-50"
                  >
                    {copy.backToLogin}
                  </button>
                </div>
              )}
            </div>
          )}
        </section>

        <p className="mt-5 text-center text-xs" style={{ color: 'var(--muted)' }}>
          {copy.agreePrefix}{' '}
          <Link href="/terms" className="font-semibold text-blue-600 hover:underline">
            {copy.terms}
          </Link>{' '}
          {copy.andWord}{' '}
          <Link href="/privacy" className="font-semibold text-blue-600 hover:underline">
            {copy.privacy}
          </Link>
        </p>
      </div>
    </main>
  );
}
