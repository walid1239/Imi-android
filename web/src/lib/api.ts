import type { User } from 'firebase/auth';

type ApiEnvelope<T> = { ok?: boolean; data?: T; error?: string };

export async function postAuthenticated<T>(
  user: Pick<User, 'getIdToken'>,
  path: string,
  body: unknown,
  signal?: AbortSignal,
): Promise<T> {
  const token = await user.getIdToken();
  if (signal?.aborted) throw new DOMException('Cancelled', 'AbortError');
  if (!signal) return sendAuthenticated<T>(token, path, body);
  const request = new AbortController();
  const stop = () => request.abort();
  signal.addEventListener('abort', stop, { once: true });
  const timer = setTimeout(stop, 45_000);
  try {
    return await sendAuthenticated<T>(token, path, body, request.signal);
  } catch (err) {
    if (!signal.aborted && request.signal.aborted) {
      throw new Error('انتهت مهلة استجابة الخادم. تحقّق من حالة المقطع.');
    }
    throw err;
  } finally {
    clearTimeout(timer);
    signal.removeEventListener('abort', stop);
  }
}

async function sendAuthenticated<T>(
  token: string, path: string, body: unknown, signal?: AbortSignal,
): Promise<T> {
  const response = await fetch(path, {
    method: 'POST',
    signal,
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${token}`,
    },
    body: JSON.stringify(body),
    cache: 'no-store',
    credentials: 'same-origin',
  });

  let payload: ApiEnvelope<T>;
  try {
    payload = await response.json() as ApiEnvelope<T>;
  } catch {
    throw new Error('تعذّر قراءة استجابة الخادم.');
  }

  if (!response.ok) {
    throw new Error(typeof payload.error === 'string' ? payload.error : 'تعذّر تنفيذ الطلب.');
  }
  if (payload.ok !== true || payload.data === undefined) {
    throw new Error('استجابة الخادم غير مكتملة.');
  }
  return payload.data;
}
