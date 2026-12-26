/**
 * Pure JavaScript messaging lifecycle, validation, causal merge, and error
 * classification core shared by the IMI Web client and Node unit tests.
 * Semantics match Android's MessageLifecycleEngine.kt & MessageErrorClassifier.kt.
 */

const TEXT_ENCODER = new TextEncoder();

export const MAX_OUTBOUND_TEXT_CHARS = 1000;
export const MAX_E2EE_UTF8_BYTES = 640;
export const MAX_REPLY_TEXT_CHARS = 500;
export const MAX_REPLY_SENDER_CHARS = 80;
export const DEFAULT_TYPING_THROTTLE_MS = 3500;
export const DEFAULT_PRESENCE_TTL_MS = 95_000;

const DELIVERY_RANK = Object.freeze({
  failed: 0,
  queued: 1,
  sending: 2,
  sent: 3,
  delivered: 4,
  read: 5,
});

let fallbackCounter = 0;

function randomSuffix() {
  if (typeof globalThis.crypto?.getRandomValues === 'function') {
    const bytes = new Uint8Array(6);
    globalThis.crypto.getRandomValues(bytes);
    return Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('');
  }
  fallbackCounter = (fallbackCounter + 1) % 0xfffff;
  return `${Math.floor(Math.random() * 0xfffff).toString(16)}${fallbackCounter.toString(16)}`;
}

export function createClientMessageId(prefix = 'web') {
  const cleanPrefix = sanitizeIdSegment(prefix, 'web');
  return `${cleanPrefix}_${Date.now().toString(36)}_${randomSuffix()}`;
}

function sanitizeIdSegment(raw, fallback = 'id') {
  const cleaned = String(raw ?? '')
    .trim()
    .replace(/[^A-Za-z0-9_-]+/g, '_')
    .replace(/_+/g, '_')
    .replace(/^_+|_+$/g, '')
    .slice(0, 80);
  return cleaned || fallback;
}

export function sanitizeClientMessageId(raw, fallbackPrefix = 'web') {
  const cleaned = String(raw ?? '')
    .trim()
    .replace(/[^A-Za-z0-9_-]+/g, '_')
    .replace(/_+/g, '_')
    .replace(/^_+|_+$/g, '')
    .slice(0, 120);
  return cleaned || createClientMessageId(fallbackPrefix);
}

export function buildKeyAnnouncementMessageId(uid, chatId) {
  return `e2ee_key_${sanitizeIdSegment(uid, 'user')}_${sanitizeIdSegment(chatId, 'chat')}`;
}

export function validateOutboundText(rawText, isEncrypted = false) {
  const text = String(rawText ?? '').trim();
  if (!text) {
    const reason = 'Message cannot be empty.';
    return { ok: false, code: 'EMPTY_MESSAGE', reason, message: reason };
  }
  if (text.length > MAX_OUTBOUND_TEXT_CHARS) {
    const reason = `Message exceeds ${MAX_OUTBOUND_TEXT_CHARS} characters.`;
    return { ok: false, code: 'TEXT_TOO_LONG', reason, message: reason };
  }
  const utf8Bytes = TEXT_ENCODER.encode(text).byteLength;
  if (isEncrypted && utf8Bytes > MAX_E2EE_UTF8_BYTES) {
    const reason = `Encrypted message chunk exceeds ${MAX_E2EE_UTF8_BYTES} UTF-8 bytes.`;
    return { ok: false, code: 'E2EE_PAYLOAD_TOO_LARGE', reason, message: reason };
  }
  return { ok: true, text, utf8Bytes };
}

export function sanitizeReplyPayload(reply) {
  if (!reply || typeof reply !== 'object') {
    return {};
  }
  const out = {};
  if (typeof reply.replyToId === 'string' && reply.replyToId.trim()) {
    out.replyToId = reply.replyToId.trim().slice(0, 120);
  }
  if (typeof reply.replyToText === 'string') {
    out.replyToText = reply.replyToText.slice(0, MAX_REPLY_TEXT_CHARS);
  }
  if (typeof reply.replyToSender === 'string') {
    out.replyToSender = reply.replyToSender.slice(0, MAX_REPLY_SENDER_CHARS);
  }
  return out;
}

export function maxDeliveryStatus(statusA, statusB) {
  const a = typeof statusA === 'string' ? statusA.toLowerCase() : 'sending';
  const b = typeof statusB === 'string' ? statusB.toLowerCase() : 'sending';
  const rankA = DELIVERY_RANK[a] ?? -1;
  const rankB = DELIVERY_RANK[b] ?? -1;
  if (rankA < 0 && rankB < 0) return 'sent';
  return rankB > rankA ? b : a;
}

export function shouldAdvanceCursor(previousMessageId, nextMessageId) {
  const next = typeof nextMessageId === 'string' ? nextMessageId.trim() : '';
  if (!next) return false;
  const prev = typeof previousMessageId === 'string' ? previousMessageId.trim() : '';
  return next !== prev;
}

export function shouldEmitTyping(
  nowMs,
  lastEmittedMs,
  draftText,
  throttleMs = DEFAULT_TYPING_THROTTLE_MS
) {
  if (typeof draftText !== 'string' || !draftText.trim()) return false;
  if (!Number.isFinite(nowMs)) return false;
  const last = Number.isFinite(lastEmittedMs) ? lastEmittedMs : 0;
  return (nowMs - last) >= Math.max(0, throttleMs);
}

export function isPresenceActive(
  isOnline,
  lastSeenMs,
  nowMs,
  ttlMs = DEFAULT_PRESENCE_TTL_MS
) {
  if (!isOnline) return false;
  if (!Number.isFinite(lastSeenMs) || lastSeenMs <= 0) return false;
  if (!Number.isFinite(nowMs)) return false;
  return (nowMs - lastSeenMs) <= Math.max(0, ttlMs);
}

export function computeMessageDeliveryState({
  isMine,
  status,
  createdAtMillis,
  otherDeliveredAtMillis,
  otherReadAtMillis,
}) {
  const normalized = typeof status === 'string' ? status.toLowerCase() : 'sent';
  if (!isMine) return normalized;
  if (normalized === 'failed') return 'failed';
  if (normalized === 'queued') return 'queued';
  if (normalized === 'sending' || !(createdAtMillis > 0)) return 'sending';
  if (Number.isFinite(otherReadAtMillis) && otherReadAtMillis >= createdAtMillis) {
    return 'read';
  }
  if (Number.isFinite(otherDeliveredAtMillis) && otherDeliveredAtMillis >= createdAtMillis) {
    return 'delivered';
  }
  return maxDeliveryStatus(normalized, 'sent');
}

export function createDoubleTapGuard(windowMs = 350) {
  const lastAccepted = new Map();
  const safeWindow = Math.max(0, Number.isFinite(windowMs) ? windowMs : 350);

  return {
    shouldAccept(conversationId, text, nowMs = Date.now()) {
      const key = `${String(conversationId ?? '').trim()}::${String(text ?? '').trim()}`;
      const prev = lastAccepted.get(key);
      if (typeof prev === 'number' && (nowMs - prev) < safeWindow) {
        return false;
      }
      lastAccepted.set(key, nowMs);
      if (lastAccepted.size > 200) {
        const oldestKey = lastAccepted.keys().next().value;
        if (oldestKey !== undefined) lastAccepted.delete(oldestKey);
      }
      return true;
    },
    clear() {
      lastAccepted.clear();
    },
  };
}

function messageCanonicalKey(msg) {
  const cid = typeof msg?.clientMessageId === 'string' ? msg.clientMessageId.trim() : '';
  const id = typeof msg?.id === 'string' ? msg.id.trim() : '';
  return cid || id;
}

function messageSortTimestamp(msg, fallbackNowMs) {
  if (typeof msg?.createdAt === 'number' && msg.createdAt > 0) return msg.createdAt;
  if (typeof msg?.createdAtMillis === 'number' && msg.createdAtMillis > 0) return msg.createdAtMillis;
  if (typeof msg?.clientCreatedAtMillis === 'number' && msg.clientCreatedAtMillis > 0) {
    return msg.clientCreatedAtMillis;
  }
  return fallbackNowMs;
}

function isServerCommitted(msg) {
  if (!msg) return false;
  if (msg.hasPendingWrites === true) return false;
  return (typeof msg.createdAt === 'number' && msg.createdAt > 0) ||
    (typeof msg.createdAtMillis === 'number' && msg.createdAtMillis > 0);
}

export function mergeAndOrderMessages(
  pendingLocal = [],
  serverCommitted = [],
  outboxItems = [],
  nowMs = Date.now()
) {
  const byKey = new Map();

  const upsert = (candidate, sourceIsServer) => {
    if (!candidate || typeof candidate !== 'object') return;
    const key = messageCanonicalKey(candidate);
    if (!key) return;
    const existing = byKey.get(key);
    if (!existing) {
      byKey.set(key, { ...candidate });
      return;
    }
    const existingCommitted = isServerCommitted(existing);
    const candidateCommitted = sourceIsServer || isServerCommitted(candidate);
    const preferCandidate = candidateCommitted && !existingCommitted
      ? true
      : (!candidateCommitted && existingCommitted
        ? false
        : (Number(candidate.editedAt ?? 0) >= Number(existing.editedAt ?? 0)));

    const mergedStatus = maxDeliveryStatus(
      existing.status,
      candidateCommitted ? (candidate.status ?? 'sent') : candidate.status
    );

    byKey.set(key, {
      ...(preferCandidate ? existing : candidate),
      ...(preferCandidate ? candidate : existing),
      id: (sourceIsServer && candidate.id) ? candidate.id : (existing.id || candidate.id),
      clientMessageId: candidate.clientMessageId || existing.clientMessageId || key,
      createdAt: (typeof candidate.createdAt === 'number' && candidate.createdAt > 0)
        ? candidate.createdAt
        : (existing.createdAt ?? null),
      clientCreatedAtMillis: existing.clientCreatedAtMillis ?? candidate.clientCreatedAtMillis ?? null,
      status: mergedStatus,
      hasPendingWrites: existingCommitted || candidateCommitted ? false : Boolean(candidate.hasPendingWrites ?? existing.hasPendingWrites),
    });
  };

  for (const item of outboxItems) upsert(item, false);
  for (const item of pendingLocal) upsert(item, false);
  for (const item of serverCommitted) upsert(item, true);

  return Array.from(byKey.values()).sort((a, b) => {
    const ta = messageSortTimestamp(a, nowMs);
    const tb = messageSortTimestamp(b, nowMs);
    if (ta !== tb) return ta - tb;
    const ka = messageCanonicalKey(a);
    const kb = messageCanonicalKey(b);
    return ka.localeCompare(kb);
  });
}

export function extractTimestampMillis(value) {
  if (typeof value === 'number' && Number.isFinite(value) && value > 0) {
    return value;
  }
  if (value && typeof value === 'object') {
    if (typeof value.toMillis === 'function') {
      const ms = value.toMillis();
      return Number.isFinite(ms) && ms > 0 ? ms : 0;
    }
    if (typeof value.seconds === 'number' && Number.isFinite(value.seconds)) {
      const ns = typeof value.nanoseconds === 'number' && Number.isFinite(value.nanoseconds)
        ? value.nanoseconds
        : 0;
      return Math.max(0, Math.round(value.seconds * 1000 + ns / 1_000_000));
    }
  }
  if (typeof value === 'string') {
    const parsed = Date.parse(value);
    return Number.isFinite(parsed) && parsed > 0 ? parsed : 0;
  }
  return 0;
}

export function normalizeMessageRecord(id, data = {}) {
  const safe = data && typeof data === 'object' ? data : {};
  const createdMs = extractTimestampMillis(safe.createdAt ?? safe.createdAtMillis);
  const editedMs = extractTimestampMillis(safe.editedAt ?? safe.editedAtMillis);
  const clientCreatedMs = extractTimestampMillis(safe.clientCreatedAtMillis);
  const status = typeof safe.status === 'string' && safe.status.trim()
    ? safe.status.trim().toLowerCase()
    : (safe.hasPendingWrites ? 'sending' : 'sent');
  return {
    id: String(id ?? safe.id ?? ''),
    senderUid: String(safe.senderUid ?? ''),
    type: String(safe.type ?? 'text'),
    text: String(safe.text ?? ''),
    mediaPath: typeof safe.mediaPath === 'string' ? safe.mediaPath : undefined,
    contentType: typeof safe.contentType === 'string' ? safe.contentType : undefined,
    fileName: typeof safe.fileName === 'string' ? safe.fileName : undefined,
    createdAt: safe.createdAt ?? null,
    createdAtMillis: createdMs,
    editedAt: safe.editedAt ?? null,
    editedAtMillis: editedMs,
    clientCreatedAtMillis: clientCreatedMs || undefined,
    clientMessageId: typeof safe.clientMessageId === 'string' ? safe.clientMessageId : undefined,
    replyToId: typeof safe.replyToId === 'string' ? safe.replyToId : undefined,
    replyToText: typeof safe.replyToText === 'string' ? safe.replyToText : undefined,
    replyToSender: typeof safe.replyToSender === 'string' ? safe.replyToSender : undefined,
    hasPendingWrites: Boolean(safe.hasPendingWrites),
    isFromCache: Boolean(safe.isFromCache),
    isDeleted: Boolean(safe.isDeleted),
    errorCode: typeof safe.errorCode === 'string' ? safe.errorCode : undefined,
    errorMessage: typeof safe.errorMessage === 'string' ? safe.errorMessage : undefined,
    retryable: typeof safe.retryable === 'boolean' ? safe.retryable : undefined,
    status,
  };
}

export function classifyMessagingError(error) {
  const rawCode = String(error?.code ?? '').trim().toLowerCase();
  const rawMsg = String(error?.message ?? '').trim();
  const lowerMsg = rawMsg.toLowerCase();

  if (
    rawCode.includes('permission-denied') ||
    rawCode.includes('permission_denied') ||
    lowerMsg.includes('permission denied')
  ) {
    return {
      code: 'PERMISSION_DENIED',
      retryable: false,
      message: rawMsg || 'Permission denied.',
      userHintAr: 'ليست لديك صلاحية لإرسال هذه الرسالة في هذه المحادثة.',
    };
  }
  if (rawCode.includes('unauthenticated') || lowerMsg.includes('unauthenticated')) {
    return {
      code: 'UNAUTHENTICATED',
      retryable: false,
      message: rawMsg || 'Authentication required.',
      userHintAr: 'انتهت الجلسة؛ يرجى إعادة تسجيل الدخول.',
    };
  }
  if (rawCode.includes('invalid-argument') || rawCode.includes('failed-precondition')) {
    return {
      code: 'INVALID_ARGUMENT',
      retryable: false,
      message: rawMsg || 'Invalid message payload.',
      userHintAr: 'بيانات الرسالة غير صالحة أو تتجاوز الحد المسموح.',
    };
  }
  if (rawCode.includes('not-found')) {
    return {
      code: 'NOT_FOUND',
      retryable: false,
      message: rawMsg || 'Conversation not found.',
      userHintAr: 'تعذر العثور على هذه المحادثة.',
    };
  }
  if (
    rawCode.includes('unavailable') ||
    rawCode.includes('deadline-exceeded') ||
    rawCode.includes('network') ||
    rawCode.includes('timeout') ||
    lowerMsg.includes('offline') ||
    lowerMsg.includes('network') ||
    lowerMsg.includes('timeout')
  ) {
    return {
      code: 'NETWORK_ERROR',
      retryable: true,
      message: rawMsg || 'Network unavailable.',
      userHintAr: 'انقطع الاتصال مؤقتاً؛ ستُعاد المحاولة تلقائياً عند عودة الشبكة.',
    };
  }
  if (rawCode.includes('resource-exhausted') || rawCode.includes('aborted')) {
    return {
      code: 'RATE_LIMITED',
      retryable: true,
      message: rawMsg || 'Temporary server limit.',
      userHintAr: 'تم الوصول لحد مؤقت للطلبات؛ ستُعاد المحاولة بعد لحظات.',
    };
  }
  return {
    code: 'UNKNOWN_ERROR',
    retryable: true,
    message: rawMsg || 'Temporary send error.',
    userHintAr: 'حدث خطأ مؤقت أثناء الإرسال؛ يمكنك إعادة المحاولة.',
  };
}

