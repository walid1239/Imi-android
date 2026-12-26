/**
 * Browser-local offline persistence for IMI Web chat outbox, sync cursors, and tombstones.
 * Uses localStorage with per-owner namespacing and BroadcastChannel cross-tab sync notifications.
 */

import { computeRetryBackoffMs } from './sync-engine-core.mjs';

export type WebOutboxState =
  | 'QUEUED'
  | 'WAITING_FOR_NETWORK'
  | 'SENDING'
  | 'RETRYABLE_FAILURE'
  | 'PERMANENT_FAILURE';

export interface WebOutboxEntry {
  key: string;
  ownerUid: string;
  conversationId: string;
  clientMessageId: string;
  text: string;
  replyToId?: string;
  replyToText?: string;
  replyToSender?: string;
  state: WebOutboxState;
  retryCount: number;
  nextRetryAtMillis: number;
  lastErrorCode?: string;
  lastErrorMessage?: string;
  createdAtMillis: number;
  updatedAtMillis: number;
}

export interface SyncBroadcastEvent {
  type: 'outbox' | 'cursor' | 'tombstone' | 'session_cleared';
  ownerUid: string;
  conversationId?: string;
  atMillis: number;
}

const OUTBOX_PREFIX = 'imi_web_outbox_v1_';
const CURSOR_PREFIX = 'imi_web_cursor_v1_';
const TOMBSTONE_PREFIX = 'imi_web_tombstones_v1_';
const CHANNEL_NAME = 'imi_web_sync_channel_v1';
const TOMBSTONE_TTL_MS = 30 * 24 * 60 * 60 * 1000;

function hasStorage(): boolean {
  return typeof window !== 'undefined' && typeof window.localStorage !== 'undefined';
}

function readJson<T>(storageKey: string, fallback: T): T {
  if (!hasStorage()) return fallback;
  try {
    const raw = window.localStorage.getItem(storageKey);
    if (!raw) return fallback;
    return JSON.parse(raw) as T;
  } catch {
    return fallback;
  }
}

function writeJson(storageKey: string, value: unknown): void {
  if (!hasStorage()) return;
  try {
    window.localStorage.setItem(storageKey, JSON.stringify(value));
  } catch {
    // Ignore storage quota failures gracefully in browser private mode
  }
}

function emitBroadcast(event: SyncBroadcastEvent): void {
  if (typeof BroadcastChannel === 'undefined') return;
  try {
    const ch = new BroadcastChannel(CHANNEL_NAME);
    ch.postMessage(event);
    ch.close();
  } catch {
    // Ignore unsupported BroadcastChannel contexts
  }
}

export function subscribeSyncBroadcast(handler: (event: SyncBroadcastEvent) => void): () => void {
  if (typeof BroadcastChannel === 'undefined') return () => undefined;
  try {
    const ch = new BroadcastChannel(CHANNEL_NAME);
    ch.onmessage = (msg: MessageEvent<SyncBroadcastEvent>) => {
      if (msg.data && typeof msg.data === 'object') {
        handler(msg.data);
      }
    };
    return () => {
      ch.close();
    };
  } catch {
    return () => undefined;
  }
}

export async function listWebOutbox(ownerUid: string, conversationId?: string): Promise<WebOutboxEntry[]> {
  if (!ownerUid) return [];
  const all = readJson<WebOutboxEntry[]>(`${OUTBOX_PREFIX}${ownerUid}`, []);
  const filtered = conversationId
    ? all.filter((item) => item.conversationId === conversationId)
    : all;
  return filtered.sort((a, b) => a.createdAtMillis - b.createdAtMillis);
}

export async function enqueueWebOutbox(
  entry: Omit<WebOutboxEntry, 'key' | 'updatedAtMillis'>
): Promise<WebOutboxEntry> {
  const now = Date.now();
  const key = `${entry.ownerUid}:${entry.clientMessageId}`;
  const saved: WebOutboxEntry = { ...entry, key, updatedAtMillis: now };
  const all = readJson<WebOutboxEntry[]>(`${OUTBOX_PREFIX}${entry.ownerUid}`, []);
  const next = all.filter((item) => item.clientMessageId !== entry.clientMessageId);
  next.push(saved);
  writeJson(`${OUTBOX_PREFIX}${entry.ownerUid}`, next);
  emitBroadcast({
    type: 'outbox',
    ownerUid: entry.ownerUid,
    conversationId: entry.conversationId,
    atMillis: now,
  });
  return saved;
}

export async function markWebOutboxSending(ownerUid: string, clientMessageId: string): Promise<void> {
  const now = Date.now();
  const all = readJson<WebOutboxEntry[]>(`${OUTBOX_PREFIX}${ownerUid}`, []);
  const next = all.map((item) =>
    item.clientMessageId === clientMessageId
      ? { ...item, state: 'SENDING' as WebOutboxState, updatedAtMillis: now }
      : item
  );
  writeJson(`${OUTBOX_PREFIX}${ownerUid}`, next);
}

export async function updateWebOutboxFailure(
  ownerUid: string,
  clientMessageId: string,
  errorCode: string,
  errorMessage: string,
  retryable: boolean
): Promise<void> {
  const now = Date.now();
  const all = readJson<WebOutboxEntry[]>(`${OUTBOX_PREFIX}${ownerUid}`, []);
  const next = all.map((item) => {
    if (item.clientMessageId !== clientMessageId) return item;
    const retryCount = item.retryCount + 1;
    return {
      ...item,
      state: (retryable ? 'RETRYABLE_FAILURE' : 'PERMANENT_FAILURE') as WebOutboxState,
      retryCount,
      nextRetryAtMillis: retryable
        ? now + computeRetryBackoffMs(retryCount, Math.random())
        : Number.MAX_SAFE_INTEGER,
      lastErrorCode: errorCode,
      lastErrorMessage: errorMessage,
      updatedAtMillis: now,
    };
  });
  writeJson(`${OUTBOX_PREFIX}${ownerUid}`, next);
  emitBroadcast({ type: 'outbox', ownerUid, atMillis: now });
}

export async function removeWebOutbox(
  ownerUid: string,
  clientMessageId: string,
  conversationId?: string
): Promise<void> {
  const now = Date.now();
  const all = readJson<WebOutboxEntry[]>(`${OUTBOX_PREFIX}${ownerUid}`, []);
  const next = all.filter(item => item.clientMessageId !== clientMessageId ||
    (conversationId !== undefined && item.conversationId !== conversationId));
  // A replayed server snapshot must not start an endless cross-tab reload.
  if (next.length === all.length) return;
  writeJson(`${OUTBOX_PREFIX}${ownerUid}`, next);
  emitBroadcast({ type: 'outbox', ownerUid, conversationId, atMillis: now });
}

export async function loadWebSyncCursor(
  ownerUid: string,
  conversationId: string
): Promise<{ cursorMs: number; lastSyncedAtMillis: number; gapDetected: boolean }> {
  if (!ownerUid || !conversationId) return { cursorMs: 0, lastSyncedAtMillis: 0, gapDetected: false };
  const record = readJson<{ cursorMs?: number; gapDetected?: boolean }>(
    `${CURSOR_PREFIX}${ownerUid}_${conversationId}`,
    {}
  );
  const cursor = typeof record.cursorMs === 'number' && record.cursorMs > 0 ? record.cursorMs : 0;
  return {
    cursorMs: cursor,
    lastSyncedAtMillis: cursor,
    gapDetected: Boolean(record.gapDetected),
  };
}

export async function saveWebSyncCursor(
  ownerUid: string,
  conversationId: string,
  cursorMs: number,
  gapDetected = false
): Promise<void> {
  if (!ownerUid || !conversationId) return;
  writeJson(`${CURSOR_PREFIX}${ownerUid}_${conversationId}`, {
    cursorMs: Math.max(0, cursorMs),
    gapDetected: Boolean(gapDetected),
    updatedAtMillis: Date.now(),
  });
  emitBroadcast({ type: 'cursor', ownerUid, conversationId, atMillis: Date.now() });
}

type StoredTombstone = { id: string; expiresAtMillis: number };

export async function listWebTombstoneIds(ownerUid: string, conversationId: string): Promise<Set<string>> {
  if (!ownerUid || !conversationId) return new Set();
  const now = Date.now();
  const key = `${TOMBSTONE_PREFIX}${ownerUid}_${conversationId}`;
  const list = readJson<StoredTombstone[]>(key, []);
  const kept = list.filter((entry) => entry && typeof entry.id === 'string' && entry.expiresAtMillis > now);
  if (kept.length !== list.length) {
    writeJson(key, kept);
  }
  return new Set(kept.map((entry) => entry.id));
}

export async function addWebTombstone(
  ownerUid: string,
  conversationId: string,
  messageId: string
): Promise<void> {
  if (!ownerUid || !conversationId || !messageId) return;
  const now = Date.now();
  const key = `${TOMBSTONE_PREFIX}${ownerUid}_${conversationId}`;
  const list = readJson<StoredTombstone[]>(key, []).filter(
    (entry) => entry.id !== messageId && entry.expiresAtMillis > now
  );
  list.push({ id: messageId, expiresAtMillis: now + TOMBSTONE_TTL_MS });
  writeJson(key, list);
  emitBroadcast({ type: 'tombstone', ownerUid, conversationId, atMillis: now });
}

export async function clearWebOfflineStateForUser(ownerUid: string): Promise<void> {
  if (!ownerUid) return;
  if (hasStorage()) {
    try {
      const toRemove: string[] = [];
      for (let i = 0; i < window.localStorage.length; i += 1) {
        const key = window.localStorage.key(i);
        if (!key) continue;
        if (
          key === `${OUTBOX_PREFIX}${ownerUid}` ||
          key.startsWith(`${CURSOR_PREFIX}${ownerUid}_`) ||
          key.startsWith(`${TOMBSTONE_PREFIX}${ownerUid}_`) ||
          key.startsWith(`imi_e2ee_grp_v1_${ownerUid}_`)
        ) {
          toRemove.push(key);
        }
      }
      for (const key of toRemove) {
        window.localStorage.removeItem(key);
      }
    } catch {
      // Ignore storage cleanup restrictions in private mode
    }
  }
  emitBroadcast({ type: 'session_cleared', ownerUid, atMillis: Date.now() });
}

