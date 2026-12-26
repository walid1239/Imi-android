export function hasValidBearerHeaderFormat(
  authorization: string | null | undefined
): { ok: true; token: string } | { ok: false; message: string };

export const CLOUDINARY_SIGNATURE_TTL_SECONDS: number;
export const MAX_REEL_UPLOAD_BYTES: number;

export function buildPreparedReelUploadConfig(params: {
  uid: string;
  reelId: string;
  env?: NodeJS.ProcessEnv | Record<string, string | undefined>;
  nowSeconds?: number;
}): {
  provider: 'cloudinary' | 'storage';
  cloudName: string;
  uploadUrl: string | null;
  signatureExpiresAt?: number;
  uploadParams: Record<string, unknown> | null;
} | null;

export function validateReelVideoUrlForSubmission(params: {
  videoUrl: unknown;
  uid: string;
  reelId: string;
  expectedStoragePath: string;
  preparedProvider?: string | null;
  env?: NodeJS.ProcessEnv | Record<string, string | undefined>;
}):
  | { ok: true; mode: 'cloudinary' | 'storage'; videoUrl: string }
  | { ok: false; code: 'invalid-argument' | 'failed-precondition'; message: string };

export function buildPreparedVoiceUploadConfig(params: {
  uid: string;
  conversationId: string;
  voiceId: string;
  env?: NodeJS.ProcessEnv | Record<string, string | undefined>;
  nowSeconds?: number;
}): {
  provider: 'cloudinary';
  cloudName: string;
  uploadUrl: string;
  uploadParams: Record<string, unknown>;
} | null;

export function validateVoiceUrlForSubmission(params: {
  voiceUrl: unknown;
  uid: string;
  conversationId: string;
  voiceId: string;
  env?: NodeJS.ProcessEnv | Record<string, string | undefined>;
}):
  | { ok: true; mode: 'cloudinary'; voiceUrl: string }
  | { ok: false; code: 'invalid-argument' | 'failed-precondition'; message: string };

export function buildCloudinaryDestroyRequest(params: {
  publicId: string;
  resourceType?: 'video' | 'image' | 'raw';
  env?: NodeJS.ProcessEnv | Record<string, string | undefined>;
  nowSeconds?: number;
}): {
  destroyUrl: string;
  body: {
    public_id: string;
    api_key: string;
    timestamp: string;
    signature: string;
  };
} | null;

export function formatCloudinaryUploadStatusError(status: number): string;

export function parseCloudinaryDestroyOutcome(params: {
  ok: boolean;
  status: number;
  bodyText: string;
}): { ok: true; result: 'ok' | 'not found' } | { ok: false; reason: string };

export function computeCleanupRetryDelayMs(attempts: number): number;

export function isCloudinarySignatureExpired(params: {
  preparedTimestampSeconds?: number | null;
  signatureExpiresAtSeconds?: number | null;
  nowSeconds?: number;
  ttlSeconds?: number;
}): boolean;

export function classifyReelUploadErrorCode(status: number): string;

export function shouldRetryReelUploadStatus(status: number): boolean;

export function computeUploadRetryDelayMs(attempt: number, jitterRatio?: number): number;

export function verifyCloudinaryVideoHeaders(params: {
  ok: boolean;
  status: number;
  contentType?: string | null;
  contentLength?: string | number | null;
  maxBytes?: number;
}):
  | { ok: true; contentType: string | null; sizeBytes: number | null }
  | { ok: false; retryable: boolean; code: 'not-found' | 'unavailable' | 'failed-precondition'; message: string };

export const CLOUDINARY_CHUNK_BYTES: number;
export const CLOUDINARY_MIN_CHUNK_BYTES: number;

export function buildContentRangeHeader(
  startByte: number,
  endByteInclusive: number,
  totalBytes: number
): string;

export function isValidUniqueUploadId(uploadId: unknown): boolean;

export function validateCloudinaryUploadResponse(
  payload: Record<string, unknown> | null | undefined,
  options?: { expectedPublicId?: string; expectedFolder?: string }
):
  | { ok: true; secureUrl: string; publicId: string | null; bytes: number | null }
  | { ok: false; reason: string };

export function canRePrepareReelDraft(params: {
  existingOwnerUid?: string | null;
  requestUid?: string | null;
  existingStatus?: string | null;
  existingPublicationState?: string | null;
  existingStoragePath?: string | null;
  expectedStoragePath?: string | null;
}): boolean;

export type ReelPublicationState =
  | 'DRAFT'
  | 'UPLOADING'
  | 'UPLOADED'
  | 'PROCESSING'
  | 'VERIFYING'
  | 'READY_TO_PUBLISH'
  | 'PUBLISHING'
  | 'PUBLISHED'
  | 'PUBLISH_FAILED'
  | 'CANCELLED'
  | 'DELETING'
  | 'DELETE_FAILED'
  | 'DELETED';

export const REEL_PUBLICATION_STATES: ReadonlyArray<ReelPublicationState>;
export const HIDDEN_PUBLICATION_STATES: ReadonlySet<string>;
export const DEFAULT_ORPHAN_GRACE_PERIOD_MS: number;

export function canTransitionPublicationState(fromState: unknown, toState: unknown): boolean;
export function mapLegacyStatusToPublicationState(
  legacyStatus: unknown,
  explicitPublicationState?: unknown
): ReelPublicationState;
export function isPubliclyVisibleReel(docData: unknown): boolean;
export function extractHashtags(text: unknown, maxTags?: number): string[];
export function buildCloudinaryThumbnailUrl(videoUrl: unknown): string | null;
export function sanitizeOptionalMediaMetadata(body?: Record<string, unknown>): {
  duration: number | null;
  width: number | null;
  height: number | null;
  codec: string | null;
  visibility: 'public' | 'private' | 'friends';
};
export function validateReelDeleteTarget(params: {
  ownerUid: unknown;
  reelId: unknown;
  publicId?: unknown;
  storagePath?: unknown;
}):
  | { ok: true; publicId: string; deleteRequestId: string }
  | { ok: false; reason: string };
export function classifyReconciliationAnomaly(params: {
  cloudinaryExists: boolean;
  firestoreExists: boolean;
  firestoreStatus?: unknown;
  publicationState?: unknown;
  updatedAtMs?: number;
  nowMs?: number;
  gracePeriodMs?: number;
}): {
  anomaly:
    | 'MATCHED_VALID'
    | 'ORPHAN_ASSET_CANDIDATE'
    | 'BROKEN_DOCUMENT'
    | 'INCOMPLETE_DRAFT'
    | 'DANGLING_DELETED_ASSET'
    | 'AWAITING_PUBLISH_CONFIRMATION';
  safeToDeleteAsset: boolean;
  needsDocumentRepair: boolean;
};
export function isSafeToDeleteOrphanAsset(params: {
  hasPublishedReelDoc: boolean;
  matchesOwnerPrefix: boolean;
  hasValidAssetId: boolean;
  pastGracePeriod: boolean;
  lifecycleState?: unknown;
}): boolean;
