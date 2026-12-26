'use client';

import { useEffect } from 'react';

export function PwaRegister() {
  useEffect(() => {
    if (!('serviceWorker' in navigator)) return;

    if (process.env.NODE_ENV !== 'production') {
      // Unregister stale service workers during local dev/preview to prevent old bundles lingering.
      navigator.serviceWorker
        .getRegistrations()
        .then(regs => Promise.all(regs.filter(reg => {
          const worker = reg.active ?? reg.waiting ?? reg.installing;
          if (!worker) return false;
          const path = new URL(worker.scriptURL).pathname;
          return path === '/sw.js' || path === '/firebase-messaging-sw.js';
        }).map(reg => reg.unregister())))
        .catch(() => undefined);
      if ('caches' in window) {
        caches
          .keys()
          .then(keys => Promise.all(keys.filter(k => k.startsWith('imi-app-')).map(k => caches.delete(k))))
          .catch(() => undefined);
      }
      return;
    }

    // The first clients.claim() must not discard credentials or reset an open lesson.
    let hasController = Boolean(navigator.serviceWorker.controller);
    let refreshing = false;
    const onControllerChange = () => {
      if (!hasController) {
        hasController = Boolean(navigator.serviceWorker.controller);
        return;
      }
      // Leave active sessions intact. A later navigation picks up the new worker.
      if (refreshing || /^\/(login|app|academy|teacher|admin)(\/|$)/.test(window.location.pathname)) return;
      refreshing = true;
      window.location.reload();
    };
    navigator.serviceWorker.addEventListener('controllerchange', onControllerChange);

    navigator.serviceWorker
      .register('/sw.js', { updateViaCache: 'none' })
      .then(registration => {
        if (registration.waiting) {
          registration.waiting.postMessage({ type: 'SKIP_WAITING' });
        }
        registration.addEventListener('updatefound', () => {
          const installing = registration.installing;
          if (!installing) return;
          installing.addEventListener('statechange', () => {
            if (installing.state === 'installed' && navigator.serviceWorker.controller) {
              installing.postMessage({ type: 'SKIP_WAITING' });
            }
          });
        });
        registration.update().catch(() => undefined);
      })
      .catch(() => undefined);

    return () => {
      navigator.serviceWorker.removeEventListener('controllerchange', onControllerChange);
    };
  }, []);

  return null;
}
