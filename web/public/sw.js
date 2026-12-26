const CACHE_NAME = 'imi-app-v5';
const APP_SHELL = ['/academy', '/data/imi-academy-v1.json'];
const NO_CACHE_PREFIXES = ['/api', '/login', '/app', '/admin', '/teacher'];

function shouldBypassCache(pathname) {
  return NO_CACHE_PREFIXES.some(prefix => pathname === prefix || pathname.startsWith(prefix + '/'));
}

self.addEventListener('install', event => {
  event.waitUntil(
    caches.open(CACHE_NAME).then(async cache => {
      await Promise.allSettled(APP_SHELL.map(url => cache.add(url)));
    }),
  );
  self.skipWaiting();
});

self.addEventListener('activate', event => {
  event.waitUntil(
    caches
      .keys()
      .then(keys => Promise.all(keys.filter(key => key.startsWith('imi-app-') && key !== CACHE_NAME).map(key => caches.delete(key)))),
  );
  self.clients.claim();
});

self.addEventListener('message', event => {
  if (event.data && event.data.type === 'SKIP_WAITING') {
    self.skipWaiting();
  }
});

self.addEventListener('fetch', event => {
  const request = event.request;
  if (request.method !== 'GET') return;
  const url = new URL(request.url);
  if (url.origin !== self.location.origin) return;
  if (url.pathname === '/sw.js' || shouldBypassCache(url.pathname)) return;

  // Stale-while-revalidate for bundled Academy catalog JSON
  if (url.pathname === '/data/imi-academy-v1.json') {
    event.respondWith(
      caches.open(CACHE_NAME).then(async cache => {
        const cached = await cache.match('/data/imi-academy-v1.json');
        const networkPromise = fetch(request)
          .then(res => {
            if (res && res.ok) cache.put('/data/imi-academy-v1.json', res.clone());
            return res;
          })
          .catch(() => null);
        if (cached) {
          event.waitUntil(networkPromise);
          return cached;
        }
        return (await networkPromise) || new Response('{"error":"offline"}', { status: 503 });
      }),
    );
    return;
  }

  // Network-first for immutable Next.js static chunks so stale bundles never linger across previews
  if (url.pathname.startsWith('/_next/static/') || url.pathname.endsWith('.woff2')) {
    event.respondWith(
      caches.open(CACHE_NAME).then(async cache => {
        try {
          const res = await fetch(request);
          if (res && res.ok) {
            cache.put(request, res.clone());
          }
          return res;
        } catch {
          return (await cache.match(request)) || Response.error();
        }
      }),
    );
    return;
  }

  // Network-first with offline cache fallback only for non-auth public pages (/academy, /)
  if (request.mode === 'navigate') {
    if (shouldBypassCache(url.pathname)) {
      return;
    }
    event.respondWith(
      caches.open(CACHE_NAME).then(async cache => {
        try {
          const res = await fetch(request, { cache: 'no-store' });
          if (res && res.ok && url.pathname.startsWith('/academy')) {
            cache.put(url.pathname, res.clone());
          }
          return res;
        } catch {
          return (
            (await cache.match(request)) ||
            (await cache.match(url.pathname)) ||
            (url.pathname.startsWith('/academy') ? await cache.match('/academy') : null) ||
            Response.error()
          );
        }
      }),
    );
  }
});
