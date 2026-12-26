import { getApp, getApps, initializeApp } from 'firebase/app';
import { initializeAppCheck, ReCaptchaV3Provider } from 'firebase/app-check';
import { getAuth } from 'firebase/auth';
import { getFirestore } from 'firebase/firestore';
import { getStorage, connectStorageEmulator } from 'firebase/storage';
import { connectAuthEmulator } from 'firebase/auth';
import { connectFirestoreEmulator } from 'firebase/firestore';

const requiredEnv = {
  apiKey: process.env.NEXT_PUBLIC_FIREBASE_API_KEY,
  authDomain: process.env.NEXT_PUBLIC_FIREBASE_AUTH_DOMAIN,
  projectId: process.env.NEXT_PUBLIC_FIREBASE_PROJECT_ID,
  storageBucket: process.env.NEXT_PUBLIC_FIREBASE_STORAGE_BUCKET,
  messagingSenderId: process.env.NEXT_PUBLIC_FIREBASE_MESSAGING_SENDER_ID,
  appId: process.env.NEXT_PUBLIC_FIREBASE_APP_ID,
};

export const firebaseConfigured = Object.values(requiredEnv).every(Boolean);

// A complete inert configuration allows Next.js to prerender client components in CI
// when deployment secrets are intentionally absent. Auth actions remain disabled until
// real Firebase environment variables are supplied.
const buildFallback = {
  apiKey: 'build-only-not-a-real-firebase-api-key',
  authDomain: 'demo-imi-build.firebaseapp.com',
  projectId: 'demo-imi-build',
  storageBucket: 'demo-imi-build.firebasestorage.app',
  messagingSenderId: '000000000000',
  appId: '1:000000000000:web:0000000000000000000000',
};

const app = getApps().length
  ? getApp()
  : initializeApp(firebaseConfigured ? requiredEnv : buildFallback);

export const auth = getAuth(app);
const isEmulatorClient = process.env.NEXT_PUBLIC_FIREBASE_EMULATORS === 'true';
const DEFAULT_FIRESTORE_DATABASE_ID = 'ai-studio-android-901f3ddd-f06d-43e7-b39d-9f445c177c8b';
const clientDatabaseId = isEmulatorClient
  ? undefined
  : (process.env.NEXT_PUBLIC_FIREBASE_DATABASE_ID?.trim() || DEFAULT_FIRESTORE_DATABASE_ID);
export const db = clientDatabaseId && clientDatabaseId !== '(default)'
  ? getFirestore(app, clientDatabaseId)
  : getFirestore(app);
export const storage = getStorage(app);
// Emulator endpoints are enabled only in explicit local/CI test mode.
// This flag is public by design and must never be enabled in production builds.
const skipAuthEmulatorForDomainTest =
  process.env.NEXT_PUBLIC_PLAYWRIGHT_E2E === 'true' &&
  typeof window !== 'undefined' &&
  new URLSearchParams(window.location.search).get('e2e-auth-domain-check') === '1';

if (process.env.NEXT_PUBLIC_FIREBASE_EMULATORS === 'true' && typeof window !== 'undefined') {
  // Only the dedicated Playwright auth-domain test bypasses Auth Emulator so the SDK
  // exercises its real authorized-domain validation against a mocked project-config response.
  if (!skipAuthEmulatorForDomainTest) {
    connectAuthEmulator(auth, 'http://127.0.0.1:9099', { disableWarnings: true });
  }
  connectFirestoreEmulator(db, '127.0.0.1', 8080);
  connectStorageEmulator(storage, '127.0.0.1', 9199);
}

const appCheckSiteKey = process.env.NEXT_PUBLIC_FIREBASE_APPCHECK_SITE_KEY?.trim();
if (firebaseConfigured && !isEmulatorClient && typeof window !== 'undefined' && appCheckSiteKey) {
  try {
    initializeAppCheck(app, {
      provider: new ReCaptchaV3Provider(appCheckSiteKey),
      isTokenAutoRefreshEnabled: true,
    });
  } catch {
    // Ignore duplicate App Check initialization across HMR
  }
}
