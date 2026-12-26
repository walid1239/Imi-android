import assert from 'node:assert/strict';
import test from 'node:test';
import {
  applyDeltaSyncBatch,
  buildDeltaSyncWindow,
  computeDeltaCursor,
  computeRetryBackoffMs,
  detectSequenceGap,
  pruneExpiredTombstones,
  resolveConflictMessage,
  summarizeOfflineSyncState
} from '../src/lib/messaging/sync-engine-core.mjs';

test('Phase 3.2 delta sync window applies 5-minute overlap lookback without missing out-of-order commits', () => {
  assert.deepEqual(buildDeltaSyncWindow(0), { mode: 'initial', sinceMillis: 0 });
  const win = buildDeltaSyncWindow(1_000_000, 300_000);
  assert.equal(win.mode, 'delta');
  assert.equal(win.sinceMillis, 700_000);
});

test('Phase 3.2 delta cursor ignores uncommitted hasPendingWrites and advances monotonically', () => {
  const cursor = computeDeltaCursor([
    { id: 'm1', createdAt: 1000, hasPendingWrites: false },
    { id: 'm2', createdAt: 99999, hasPendingWrites: true }, // unacked optimistic write must not advance cursor
    { id: 'm3', createdAt: 2000, editedAt: 3500, hasPendingWrites: false },
  ], 1500);
  assert.equal(cursor, 3500);
});

test('Phase 3.2 gap detection triggers when full page disconnects from existing local timeline', () => {
  const existing = [{ id: 'm1', createdAt: 1000 }, { id: 'm2', createdAt: 2000 }];
  const contiguousIncoming = [{ id: 'm2', createdAt: 2000 }, { id: 'm3', createdAt: 3000 }];
  assert.equal(detectSequenceGap(existing, contiguousIncoming, 2), false);

  const gappedIncoming = [{ id: 'm50', createdAt: 50_000 }, { id: 'm51', createdAt: 51_000 }];
  assert.equal(detectSequenceGap(existing, gappedIncoming, 2), true);
});

test('Phase 3.2 conflict resolution prevents tombstone resurrection and prefers committed state & newer edit', () => {
  const tombstones = new Set(['m_deleted']);
  assert.equal(resolveConflictMessage(
    { id: 'm_deleted', text: 'old', createdAt: 100 },
    { id: 'm_deleted', text: 'old', createdAt: 100 },
    tombstones
  ), null);

  const localPending = {
    id: 'msg_1',
    clientMessageId: 'msg_1',
    senderUid: 'alice',
    type: 'text',
    text: 'نص',
    createdAt: null,
    clientCreatedAtMillis: 1000,
    hasPendingWrites: true,
    status: 'sending'
  };
  const remoteCommitted = {
    id: 'msg_1',
    clientMessageId: 'msg_1',
    senderUid: 'alice',
    type: 'text',
    text: 'نص معدّل',
    createdAt: 1200,
    editedAt: 1300,
    hasPendingWrites: false,
    status: 'sent'
  };
  const merged = resolveConflictMessage(localPending, remoteCommitted, tombstones);
  assert.equal(merged?.status, 'sent');
  assert.equal(merged?.text, 'نص معدّل');
  assert.equal(merged?.hasPendingWrites, false);
});

test('Phase 3.2 applyDeltaSyncBatch removes tombstoned items and preserves chronological order', () => {
  const res = applyDeltaSyncBatch({
    existingMessages: [
      { id: 'm1', text: 'one', createdAt: 100, status: 'delivered' },
      { id: 'm_deleted', text: 'bye', createdAt: 200, status: 'sent' },
    ],
    incomingMessages: [
      { id: 'm_deleted', text: 'bye', createdAt: 200, status: 'sent', hasPendingWrites: false },
      { id: 'm3', text: 'three', createdAt: 300, status: 'sent', hasPendingWrites: false },
    ],
    tombstoneIds: new Set(['m_deleted']),
    previousCursorMs: 100,
    pageLimit: 50,
  });
  assert.deepEqual(res.messages.map(m => m.id), ['m1', 'm3']);
  assert.equal(res.nextCursorMs, 300);
});

test('Phase 3.2 retry backoff bounds, tombstone TTL pruning, and offline banner state', () => {
  assert.ok(computeRetryBackoffMs(1, 0) === 2000);
  assert.ok(computeRetryBackoffMs(10, 0) === 60_000);

  const kept = pruneExpiredTombstones([
    { id: 'old', expiresAtMillis: 900 },
    { id: 'active', expiresAtMillis: 2000 },
  ], 1000);
  assert.deepEqual(kept.map(x => x.id), ['active']);

  const offlineState = summarizeOfflineSyncState({ isOnline: false, queuedOutboxCount: 3 });
  assert.equal(offlineState.bannerTone, 'offline');
  assert.equal(offlineState.canFlushOutbox, false);

  const syncingState = summarizeOfflineSyncState({ isOnline: true, queuedOutboxCount: 2 });
  assert.equal(syncingState.bannerTone, 'syncing');
  assert.equal(syncingState.canFlushOutbox, true);
});
