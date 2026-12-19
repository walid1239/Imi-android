import { HttpsError } from 'firebase-functions/v2/https';
import { isPasswordSession } from './shared/session';

export function requirePassword(auth?: {
  uid: string;
  token: { firebase?: { sign_in_provider?: string }; email?: string };
}) {
  if (!auth?.uid || !isPasswordSession(auth.token)) {
    throw new HttpsError('unauthenticated', 'سجّل الدخول بالبريد الإلكتروني وكلمة المرور.');
  }
}
