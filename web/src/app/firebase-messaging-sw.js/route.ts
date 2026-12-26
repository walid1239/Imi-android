export const dynamic = 'force-dynamic';

export async function GET() {
  const config = {
    apiKey: process.env.NEXT_PUBLIC_FIREBASE_API_KEY,
    authDomain: process.env.NEXT_PUBLIC_FIREBASE_AUTH_DOMAIN,
    projectId: process.env.NEXT_PUBLIC_FIREBASE_PROJECT_ID,
    storageBucket: process.env.NEXT_PUBLIC_FIREBASE_STORAGE_BUCKET,
    messagingSenderId: process.env.NEXT_PUBLIC_FIREBASE_MESSAGING_SENDER_ID,
    appId: process.env.NEXT_PUBLIC_FIREBASE_APP_ID,
  };
  if (Object.values(config).some(value => !value)) {
    return new Response('// Firebase web messaging is not configured.', {
      status: 503,
      headers: { 'Content-Type': 'application/javascript; charset=utf-8', 'Cache-Control': 'no-store' },
    });
  }

  const source = `
importScripts('https://www.gstatic.com/firebasejs/12.0.0/firebase-app-compat.js');
importScripts('https://www.gstatic.com/firebasejs/12.0.0/firebase-messaging-compat.js');
firebase.initializeApp(${JSON.stringify(config)});
const messaging = firebase.messaging();
messaging.onBackgroundMessage((payload) => {
  const data = payload.data || {};
  const type = String(data.type || 'message');
  const status = String(data.status || data.callStatus || '').toLowerCase();
  const callId = String(data.callId || data.call_id || '');
  if (type === 'call_ended' || (type === 'call' && ['ended', 'cancelled', 'canceled', 'missed', 'declined', 'rejected'].includes(status))) {
    if (callId && self.registration.getNotifications) {
      self.registration.getNotifications({ tag: 'call_' + callId }).then((items) => items.forEach((n) => n.close()));
    }
    return;
  }
  const title = payload.notification?.title || 'رسالة جديدة في IMI';
  const rawBody = String(data.text || data.body || payload.notification?.body || '');
  const isEncrypted = rawBody.startsWith('imi:e2ee:');
  const body = isEncrypted ? 'رسالة مشفرة جديدة' : (rawBody || 'لديك إشعار جديد.');
  const tag = type === 'call' && callId ? ('call_' + callId) : (data.messageId || 'imi-message');
  const options = {
    body,
    icon: '/icons/imi.svg',
    badge: '/icons/imi.svg',
    data,
    tag,
    renotify: false,
  };
  self.registration.showNotification(title, options);
});
self.addEventListener('notificationclick', (event) => {
  event.notification.close();
  const target = '/app';
  event.waitUntil((async () => {
    const windows = await self.clients.matchAll({ type: 'window', includeUncontrolled: true });
    for (const client of windows) {
      if ('focus' in client) {
        await client.focus();
        if ('navigate' in client) await client.navigate(target);
        return;
      }
    }
    await self.clients.openWindow(target);
  })());
});
`;
  return new Response(source, {
    headers: {
      'Content-Type': 'application/javascript; charset=utf-8',
      'Cache-Control': 'no-store',
      'Service-Worker-Allowed': '/',
    },
  });
}
