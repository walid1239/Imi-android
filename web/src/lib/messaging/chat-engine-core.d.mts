export type DeliveryStatus = 'failed' | 'queued' | 'sending' | 'sent' | 'delivered' | 'read';

export interface NormalizedChatMessage {
  id: string;
  senderUid: string;
  type: string;
  text: string;
  mediaPath?: string;
  contentType?: string;
  fileName?: string;
  createdAt?: unknown;
  createdAtMillis?: number;
  editedAt?: unknown;
  editedAtMillis?: number;
  clientCreatedAtMillis?: number;
  clientMessageId?: string;
  replyToId?: string;
  replyToText?: string;
  replyToSender?: string;
  hasPendingWrites?: boolean;
  isFromCache?: boolean;
  isDeleted?: boolean;
  errorCode?: string;
  errorMessage?: string;
  retryable?: boolean;
  status: DeliveryStatus | string;
}

export type ValidationResult =
  | { ok: true; text: string; utf8Bytes: number }
  | { ok: false; code: string; reason: string; message: string };

export interface SanitizedReply {
  replyToId?: string;
  replyToText?: string;
  replyToSender?: string;
}

export interface ClassifiedMessagingError {
  code: string;
  retryable: boolean;
  message: string;
  userHintAr: string;
}

export const MAX_OUTBOUND_TEXT_CHARS: number;
export const MAX_E2EE_UTF8_BYTES: number;
export const MAX_REPLY_TEXT_CHARS: number;
export const MAX_REPLY_SENDER_CHARS: number;
export const DEFAULT_TYPING_THROTTLE_MS: number;
export const DEFAULT_PRESENCE_TTL_MS: number;

export function createClientMessageId(prefix?: string): string;
export function sanitizeClientMessageId(raw: unknown, fallbackPrefix?: string): string;
export function buildKeyAnnouncementMessageId(uid: string, chatId: string): string;
export function validateOutboundText(rawText: string, isEncrypted?: boolean): ValidationResult;
export function sanitizeReplyPayload(reply: {
  replyToId?: string | null;
  replyToText?: string | null;
  replyToSender?: string | null;
} | null | undefined): SanitizedReply;
export function maxDeliveryStatus(statusA: string | undefined, statusB: string | undefined): DeliveryStatus;
export function shouldAdvanceCursor(previousMessageId: string | null | undefined, nextMessageId: string | null | undefined): boolean;
export function shouldEmitTyping(nowMs: number, lastEmittedMs: number, draftText: string, throttleMs?: number): boolean;
export function isPresenceActive(isOnline: boolean, lastSeenMs: number, nowMs: number, ttlMs?: number): boolean;
export function computeMessageDeliveryState(params: {
  isMine: boolean;
  status?: string;
  createdAtMillis: number;
  otherDeliveredAtMillis?: number;
  otherReadAtMillis?: number;
}): DeliveryStatus;
export function createDoubleTapGuard(windowMs?: number): {
  shouldAccept(conversationId: string, text: string, nowMs?: number): boolean;
  clear(): void;
};
export function extractTimestampMillis(value: unknown): number;
export function normalizeMessageRecord(id: string, data?: Record<string, unknown>): NormalizedChatMessage;
export function mergeAndOrderMessages<T extends NormalizedChatMessage>(
  pendingLocal?: T[],
  serverCommitted?: T[],
  outboxItems?: T[],
  nowMs?: number
): T[];
export function classifyMessagingError(error: unknown): ClassifiedMessagingError;
