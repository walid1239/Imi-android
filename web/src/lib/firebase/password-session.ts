import { getIdTokenResult, onIdTokenChanged, signOut, type User } from 'firebase/auth';
import { auth, firebaseConfigured } from './client';

export type Session = { user: User; admin: boolean; teacher: boolean };

/** Check the actual sign-in method (a linked provider can be different). */
export function observePasswordSession(
  ready: (session: Session | null) => void,
  failed: () => void,
) {
  if (!firebaseConfigured) { ready(null); return () => {}; }
  let generation = 0;
  const stop = onIdTokenChanged(auth, async user => {
    const turn = ++generation;
    if (!user) { ready(null); return; }
    try {
      const token = await getIdTokenResult(user);
      if (turn !== generation || user !== auth.currentUser) return;
      if (user.isAnonymous || !user.email || token.signInProvider !== 'password') {
        await signOut(auth);
        return;
      }
      ready({ user, admin: token.claims.admin === true, teacher: token.claims.teacherVerified === true });
    } catch {
      // A temporary network failure does not invalidate a saved session.
      if (turn === generation) failed();
    }
  }, failed);
  return () => { ++generation; stop(); };
}
