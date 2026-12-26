'use client';

import { useState } from 'react';
import type { User } from 'firebase/auth';
import { postAuthenticated } from '@/lib/api';

type TurnCheckResult = {
  iceServers?: Array<{ urls: string | string[]; username?: string; credential?: string }>;
  relayConfigured?: boolean;
  turnAvailable?: boolean;
};

export default function CallControls({ user }: {
  user: User;
  conversationId?: string;
  calleeUid?: string;
}) {
  const [checking, setChecking] = useState(false);
  const [status, setStatus] = useState('');
  const [error, setError] = useState('');

  async function checkReadiness() {
    setChecking(true);
    setError('');
    setStatus('');
    try {
      const result = await postAuthenticated<TurnCheckResult>(user, '/api/v1/calls/turn-credentials', {});
      const servers = Array.isArray(result.iceServers) ? result.iceServers : [];
      const serverCount = servers.length;
      const hasTurnServer = servers.some(server => {
        const urls = Array.isArray(server.urls) ? server.urls : typeof server.urls === 'string' ? [server.urls] : [];
        return urls.some(u => u.startsWith('turn:') || u.startsWith('turns:')) &&
          Boolean(server.username) && Boolean(server.credential);
      });
      const relayFlag = result.relayConfigured === true || result.turnAvailable === true;
      const relay = relayFlag && hasTurnServer;
      setStatus(
        relay
          ? `خوادم STUN/TURN جاهزة (${serverCount} خادم مع TURN مفعّل).`
          : `تم فحص خوادم STUN فقط (${serverCount} خادم). خادم TURN غير مضبوط بعد على البيئة الحالية.`,
      );
    } catch (reason) {
      setError(reason instanceof Error ? reason.message : 'تعذر فحص جاهزية الاتصال.');
    } finally {
      setChecking(false);
    }
  }

  return (
    <section
      className="border-b border-white/10 px-4 py-3"
      aria-label="حالة المكالمات"
      dir="rtl"
    >
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div>
          <p className="text-sm font-semibold text-slate-200">المكالمات غير جاهزة حالياً</p>
          <p className="mt-1 text-xs leading-6 text-slate-400">
            لا يتم طلب إذن الميكروفون أو الكاميرا في هذه النسخة حتى إكمال ربط WebRTC وخادم TURN.
          </p>
        </div>
        <button
          type="button"
          disabled={checking}
          onClick={() => void checkReadiness()}
          className="rounded-lg border border-blue-400/30 bg-blue-500/10 px-3 py-2 text-xs font-semibold text-blue-200 disabled:opacity-50"
        >
          {checking ? 'جارٍ الفحص…' : 'فحص جاهزية STUN/TURN'}
        </button>
      </div>
      {status && <p role="status" className="mt-2 text-xs text-emerald-300">{status}</p>}
      {error && <p role="alert" className="mt-2 text-xs text-amber-200">{error}</p>}
    </section>
  );
}
