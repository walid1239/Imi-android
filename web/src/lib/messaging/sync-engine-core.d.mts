import type { NormalizedChatMessage } from './chat-engine-core.mjs';

export type SyncCapableMessage = NormalizedChatMessage;

export interface DeltaSyncWindow {
  mode: 'initial' | 'delta';
  sinceMillis: number;
}

export interface DeltaSyncBatchResult<T extends SyncCapableMessage = SyncCapableMessage> {
  messages: T[];
  nextCursorMs: number;
  gapDetected: boolean;
}

export interface TombstoneRecord {
  id: string;
  expiresAtMillis: number;
}

export interface OfflineSyncSummary {
  bannerTone: 'offline' | 'syncing' | 'warning' | 'online';
  canFlushOutbox: boolean;
  queuedOutboxCount: number;
  failedOutboxCount?: number;
  hasGap?: boolean;
  labelAr: string;
}

export const DEFAULT_LOOKBACK_WINDOW_MS: number;
export const DEFAULT_RETRY_BASE_MS: number;
export const DEFAULT_RETRY_MAX_MS: number;

export function buildDeltaSyncWindow(lastCursorMs?: number, lookbackMs?: number): DeltaSyncWindow;
export function computeDeltaCursor(messages?: SyncCapableMessage[], previousCursorMs?: number): number;
export function detectSequenceGap(
  existingMessages?: SyncCapableMessage[],
  incomingMessages?: SyncCapableMessage[],
  pageLimit?: number
): boolean;
export function resolveConflictMessage<T extends SyncCapableMessage>(
  localMsg: T | null | undefined,
  remoteMsg: T | null | undefined,
  tombstoneIds?: Set<string>
): T | null;
export function applyDeltaSyncBatch<T extends SyncCapableMessage>(params?: {
  existingMessages?: T[];
  incomingMessages?: T[];
  tombstoneIds?: Set<string> | string[];
  previousCursorMs?: number;
  pageLimit?: number;
}): DeltaSyncBatchResult<T>;
export function computeRetryBackoffMs(
  attempt?: number,
  jitterRatio?: number,
  baseDelayMs?: number,
  maxDelayMs?: number
): number;
export function pruneExpiredTombstones<T extends TombstoneRecord>(entries?: T[], nowMs?: number): T[];
export function summarizeOfflineSyncState(params?: {
  isOnline: boolean;
  queuedOutboxCount?: number;
  failedOutboxCount?: number;
  hasGap?: boolean;
  isFromCache?: boolean;
  hasPendingWrites?: boolean;
}): OfflineSyncSummary;
