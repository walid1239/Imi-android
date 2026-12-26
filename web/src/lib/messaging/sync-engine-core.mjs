/**
 * Pure JavaScript offline-first delta sync, gap detection, conflict resolution,
 * tombstone pruning, and retry backoff core shared by IMI Web and Node unit tests.
 * Semantics match Android's DeltaSyncEngine.kt, ConflictResolutionEngine.kt, and SelfHealingSyncEngine.kt.
 */

import { maxDeliveryStatus } from './chat-engine-core.mjs';

export const DEFAULT_LOOKBACK_WINDOW_MS = 300_000;
export const DEFAULT_RETRY_BASE_MS = 2_000;
export const DEFAULT_RETRY_MAX_MS = 60_000;

function readNumericTs(value) {
  return typeof value === 'number' && Number.isFinite(value) && value > 0 ? value : 0;
}

function canonicalId(msg) {
  const cid = typeof msg?.clientMessageId === 'string' ? msg.clientMessageId.trim() : '';
  const id = typeof msg?.id === 'string' ? msg.id.trim() : '';
  return id || cid;
}

export function buildDeltaSyncWindow(lastCursorMs = 0, lookbackMs = DEFAULT_LOOKBACK_WINDOW_MS) {
  const cursor = readNumericTs(lastCursorMs);
  if (cursor <= 0) {
    return { mode: 'initial', sinceMillis: 0 };
  }
  const safeLookback = Math.max(0, Number.isFinite(lookbackMs) ? lookbackMs : DEFAULT_LOOKBACK_WINDOW_MS);
  return {
    mode: 'delta',
    sinceMillis: Math.max(1, cursor - safeLookback),
  };
}

export const MAX_FUTURE_SKEW_MS = 300_000;

export function computeDeltaCursor(messages = [], previousCursorMs = 0, nowMs = Date.now()) {
  const safeNow = Number.isFinite(nowMs) && nowMs > 0 ? nowMs : Date.now();
  const maxAllowedMs = safeNow + MAX_FUTURE_SKEW_MS;
  let cursor = Math.min(readNumericTs(previousCursorMs), maxAllowedMs);
  for (const msg of messages) {
    if (!msg || msg.hasPendingWrites === true) continue;
    const created = readNumericTs(msg.createdAt ?? msg.createdAtMillis);
    const edited = readNumericTs(msg.editedAt ?? msg.editedAtMillis);
    const highWater = Math.max(created, edited);
    if (highWater > maxAllowedMs) continue;
    if (highWater > cursor) {
      cursor = highWater;
    }
  }
  return cursor;
}

export function detectSequenceGap(existingMessages = [], incomingMessages = [], pageLimit = 50) {
  if (!Array.isArray(existingMessages) || existingMessages.length === 0) return false;
  if (!Array.isArray(incomingMessages) || incomingMessages.length === 0) return false;
  const safeLimit = Number.isFinite(pageLimit) ? Math.max(1, pageLimit) : 50;
  if (incomingMessages.length < safeLimit) return false;

  const existingIds = new Set(existingMessages.map(canonicalId).filter(Boolean));
  for (const item of incomingMessages) {
    const id = canonicalId(item);
    if (id && existingIds.has(id)) {
      return false;
    }
  }

  let maxExistingTs = 0;
  for (const item of existingMessages) {
    const ts = readNumericTs(item?.createdAt ?? item?.createdAtMillis);
    if (ts > maxExistingTs) maxExistingTs = ts;
  }
  let minIncomingTs = Number.POSITIVE_INFINITY;
  for (const item of incomingMessages) {
    const ts = readNumericTs(item?.createdAt ?? item?.createdAtMillis);
    if (ts > 0 && ts < minIncomingTs) minIncomingTs = ts;
  }

  return maxExistingTs > 0 && Number.isFinite(minIncomingTs) && minIncomingTs > maxExistingTs;
}

export function resolveConflictMessage(localMsg, remoteMsg, tombstoneIds = new Set()) {
  const id = canonicalId(remoteMsg) || canonicalId(localMsg);
  if (id && tombstoneIds?.has?.(id)) {
    return null;
  }
  if (localMsg?.isDeleted === true || remoteMsg?.isDeleted === true) {
    return null;
  }
  if (!localMsg) return remoteMsg ? { ...remoteMsg } : null;
  if (!remoteMsg) return { ...localMsg };

  const localPending = localMsg.hasPendingWrites === true;
  const remotePending = remoteMsg.hasPendingWrites === true;
  const localEdited = readNumericTs(localMsg.editedAt ?? localMsg.editedAtMillis);
  const remoteEdited = readNumericTs(remoteMsg.editedAt ?? remoteMsg.editedAtMillis);

  let preferRemoteContent;
  if (!remotePending && localPending) {
    preferRemoteContent = true;
  } else if (remoteEdited > localEdited) {
    preferRemoteContent = true;
  } else if (localEdited > remoteEdited) {
    preferRemoteContent = false;
  } else {
    preferRemoteContent = !remotePending;
  }

  const mergedStatus = !remotePending && localPending
    ? maxDeliveryStatus('sent', remoteMsg.status)
    : maxDeliveryStatus(localMsg.status, remoteMsg.status);

  const mergedCreatedAt = (!remotePending && readNumericTs(remoteMsg.createdAt) > 0)
    ? remoteMsg.createdAt
    : (readNumericTs(localMsg.createdAt) > 0 ? localMsg.createdAt : remoteMsg.createdAt ?? null);

  return {
    ...localMsg,
    ...remoteMsg,
    id: remoteMsg.id || localMsg.id,
    clientMessageId: remoteMsg.clientMessageId || localMsg.clientMessageId || id,
    text: preferRemoteContent ? remoteMsg.text : localMsg.text,
    editedAt: Math.max(localEdited, remoteEdited) || undefined,
    createdAt: mergedCreatedAt,
    hasPendingWrites: localPending && remotePending,
    status: mergedStatus,
  };
}

export function applyDeltaSyncBatch({
  existingMessages = [],
  incomingMessages = [],
  tombstoneIds = new Set(),
  previousCursorMs = 0,
  pageLimit = 50,
} = {}) {
  const map = new Map();
  const safeTombstones = tombstoneIds instanceof Set ? tombstoneIds : new Set(tombstoneIds ?? []);

  for (const item of existingMessages) {
    const id = canonicalId(item);
    if (!id || safeTombstones.has(id) || item?.isDeleted === true) continue;
    map.set(id, { ...item });
  }

  for (const incoming of incomingMessages) {
    const id = canonicalId(incoming);
    if (!id) continue;
    if (safeTombstones.has(id) || incoming?.isDeleted === true) {
      map.delete(id);
      continue;
    }
    const resolved = resolveConflictMessage(map.get(id), incoming, safeTombstones);
    if (resolved) {
      map.set(id, resolved);
    } else {
      map.delete(id);
    }
  }

  const messages = Array.from(map.values()).sort((a, b) => {
    const ta = readNumericTs(a?.createdAt ?? a?.createdAtMillis ?? a?.clientCreatedAtMillis);
    const tb = readNumericTs(b?.createdAt ?? b?.createdAtMillis ?? b?.clientCreatedAtMillis);
    if (ta !== tb) return ta - tb;
    return canonicalId(a).localeCompare(canonicalId(b));
  });

  const nextCursorMs = computeDeltaCursor(incomingMessages, previousCursorMs);
  const gapDetected = detectSequenceGap(existingMessages, incomingMessages, pageLimit);

  return {
    messages,
    nextCursorMs,
    gapDetected,
  };
}

export function computeRetryBackoffMs(
  attempt = 1,
  jitterRatio = 0,
  baseDelayMs = DEFAULT_RETRY_BASE_MS,
  maxDelayMs = DEFAULT_RETRY_MAX_MS
) {
  const safeAttempt = Math.max(1, Math.floor(Number.isFinite(attempt) ? attempt : 1));
  const safeBase = Math.max(100, Number.isFinite(baseDelayMs) ? baseDelayMs : DEFAULT_RETRY_BASE_MS);
  const safeMax = Math.max(safeBase, Number.isFinite(maxDelayMs) ? maxDelayMs : DEFAULT_RETRY_MAX_MS);
  const exp = Math.min(safeMax, safeBase * (2 ** (safeAttempt - 1)));
  const clampedJitter = Math.max(0, Math.min(1, Number.isFinite(jitterRatio) ? jitterRatio : 0));
  if (clampedJitter === 0) return Math.round(exp);
  const spread = exp * 0.2 * clampedJitter;
  return Math.min(safeMax, Math.round(exp + spread));
}

export function pruneExpiredTombstones(entries = [], nowMs = Date.now()) {
  if (!Array.isArray(entries)) return [];
  const safeNow = Number.isFinite(nowMs) ? nowMs : Date.now();
  return entries.filter((entry) => {
    const exp = readNumericTs(entry?.expiresAtMillis);
    return exp > safeNow;
  });
}

export function summarizeOfflineSyncState({
  isOnline,
  queuedOutboxCount = 0,
  failedOutboxCount = 0,
  hasGap = false,
  isFromCache = false,
  hasPendingWrites = false,
} = {}) {
  const count = Math.max(0, Math.floor(Number.isFinite(queuedOutboxCount) ? queuedOutboxCount : 0));
  const failed = Math.max(0, Math.floor(Number.isFinite(failedOutboxCount) ? failedOutboxCount : 0));
  const gap = Boolean(hasGap);
  if (!isOnline) {
    return {
      bannerTone: 'offline',
      canFlushOutbox: false,
      queuedOutboxCount: count,
      failedOutboxCount: failed,
      hasGap: gap,
      labelAr: count > 0
        ? `غير متصل — ${count} رسالة بانتظار الإرسال.`
        : failed > 0
          ? `غير متصل — ${failed} رسالة تعذّر إرسالها.`
          : 'غير متصل بالإنترنت — يتم عرض النسخة المحفوظة محلياً.',
    };
  }
  if (gap) {
    return {
      bannerTone: 'warning',
      canFlushOutbox: count > 0,
      queuedOutboxCount: count,
      failedOutboxCount: failed,
      hasGap: true,
      labelAr: 'تم اكتشاف فجوة في تسلسل الرسائل — جارٍ الترميم التلقائي.',
    };
  }
  if (failed > 0 && count === 0) {
    return {
      bannerTone: 'warning',
      canFlushOutbox: false,
      queuedOutboxCount: 0,
      failedOutboxCount: failed,
      hasGap: false,
      labelAr: `تعذّر إرسال ${failed} رسالة — يرجى المراجعة أو إعادة المحاولة.`,
    };
  }
  if (count > 0 || hasPendingWrites) {
    return {
      bannerTone: 'syncing',
      canFlushOutbox: count > 0,
      queuedOutboxCount: count,
      failedOutboxCount: failed,
      hasGap: false,
      labelAr: count > 0
        ? `جارٍ مزامنة ${count} رسالة في طابور الإرسال...`
        : 'جارٍ حفظ التعديلات على الخادم...',
    };
  }
  if (isFromCache) {
    return {
      bannerTone: 'warning',
      canFlushOutbox: false,
      queuedOutboxCount: 0,
      failedOutboxCount: failed,
      hasGap: false,
      labelAr: 'بيانات مؤقتة من الذاكرة المحلية — جارٍ التحديث.',
    };
  }
  return {
    bannerTone: 'online',
    canFlushOutbox: false,
    queuedOutboxCount: 0,
    failedOutboxCount: 0,
    hasGap: false,
    labelAr: 'متصل ومزامَن.',
  };
}
