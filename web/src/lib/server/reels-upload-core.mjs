import { createHash } from 'node:crypto';

export function hasValidBearerHeaderFormat(authorization) {
  if (!authorization || typeof authorization !== 'string' || !authorization.startsWith('Bearer ')) {
    return { ok: false, message: 'يجب تسجيل الدخول أولاً.' };
  }
  const token = authorization.slice(7).trim();
  if (!token || token.length > 8192 || /\s/.test(token)) {
    return { ok: false, message: 'بيانات المصادقة غير صالحة.' };
  }
  return { ok: true, token };
}

export const CLOUDINARY_SIGNATURE_TTL_SECONDS = 3600;
export const MAX_REEL_UPLOAD_BYTES = 100 * 1024 * 1024;

export function buildPreparedReelUploadConfig({
  uid,
  reelId,
  env = process.env,
  nowSeconds = Math.floor(Date.now() / 1000)
}) {
  const cloudName = env.CLOUDINARY_CLOUD_NAME?.trim() || '';
  const apiKey = env.CLOUDINARY_API_KEY?.trim() || '';
  const apiSecret = env.CLOUDINARY_API_SECRET?.trim() || '';
  const allowStorageFallback = env.IMI_ALLOW_FIREBASE_STORAGE_REELS === 'true';

  if (cloudName && apiKey && apiSecret) {
    const folder = `imi_reels/${uid}`;
    const publicId = reelId;
    const signatureExpiresAt = nowSeconds + CLOUDINARY_SIGNATURE_TTL_SECONDS;
    const toSign = `folder=${folder}&public_id=${publicId}&timestamp=${nowSeconds}${apiSecret}`;
    const signature = createHash('sha1').update(toSign).digest('hex');
    return {
      provider: 'cloudinary',
      cloudName,
      uploadUrl: `https://api.cloudinary.com/v1_1/${cloudName}/video/upload`,
      signatureExpiresAt,
      uploadParams: {
        provider: 'cloudinary',
        uploadUrl: `https://api.cloudinary.com/v1_1/${cloudName}/video/upload`,
        apiKey,
        timestamp: nowSeconds,
        signatureExpiresAt,
        folder,
        publicId,
        signature
      }
    };
  }

  if (allowStorageFallback) {
    return {
      provider: 'storage',
      cloudName: '',
      uploadUrl: null,
      uploadParams: null
    };
  }

  return null;
}

export function validateReelVideoUrlForSubmission({
  videoUrl,
  uid,
  reelId,
  expectedStoragePath,
  preparedProvider,
  env = process.env
}) {
  const cleanUrl = typeof videoUrl === 'string' ? videoUrl.trim() : '';
  const cloudName = env.CLOUDINARY_CLOUD_NAME?.trim() || '';
  const allowStorageFallback = env.IMI_ALLOW_FIREBASE_STORAGE_REELS === 'true';
  const expectsCloudinary = preparedProvider === 'cloudinary' || Boolean(cloudName);

  if (!cleanUrl) {
    if (expectsCloudinary || !allowStorageFallback) {
      return { ok: false, code: 'invalid-argument', message: 'رابط الفيديو المرفوع مطلوب.' };
    }
    return { ok: true, mode: 'storage', videoUrl: '' };
  }

  let parsed;
  try {
    parsed = new URL(cleanUrl);
  } catch {
    return { ok: false, code: 'invalid-argument', message: 'عنوان الفيديو غير مصرح به.' };
  }

  if (
    parsed.protocol !== 'https:'
    || parsed.username
    || parsed.password
    || parsed.search
    || parsed.hash
  ) {
    return { ok: false, code: 'invalid-argument', message: 'عنوان الفيديو غير مصرح به.' };
  }

  if (expectsCloudinary) {
    if (!cloudName) {
      return { ok: false, code: 'failed-precondition', message: 'إعدادات Cloudinary غير متوفرة على الخادم.' };
    }
    const prefix = `/${cloudName}/video/upload/`;
    const escapedUid = uid.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    const escapedReelId = reelId.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    const ownershipPattern = new RegExp(`/imi_reels/${escapedUid}/${escapedReelId}(?:\\.[a-z0-9]+)?$`, 'i');
    if (
      parsed.hostname !== 'res.cloudinary.com'
      || !parsed.pathname.startsWith(prefix)
      || !ownershipPattern.test(parsed.pathname)
    ) {
      return { ok: false, code: 'invalid-argument', message: 'عنوان الفيديو لا يطابق حسابك أو معرّف المقطع المعتمد.' };
    }
    return { ok: true, mode: 'cloudinary', videoUrl: cleanUrl };
  }

  if (
    parsed.hostname === 'storage.googleapis.com'
    && expectedStoragePath
    && parsed.pathname.includes(expectedStoragePath)
  ) {
    return { ok: true, mode: 'storage', videoUrl: cleanUrl };
  }

  return { ok: false, code: 'invalid-argument', message: 'عنوان الفيديو غير مصرح به.' };
}

export function buildPreparedVoiceUploadConfig({
  uid,
  conversationId,
  voiceId,
  env = process.env,
  nowSeconds = Math.floor(Date.now() / 1000)
}) {
  const cloudName = env.CLOUDINARY_CLOUD_NAME?.trim() || '';
  const apiKey = env.CLOUDINARY_API_KEY?.trim() || '';
  const apiSecret = env.CLOUDINARY_API_SECRET?.trim() || '';

  if (cloudName && apiKey && apiSecret) {
    const folder = `imi_chat_voice/${conversationId}/${uid}`;
    const publicId = voiceId;
    const toSign = `folder=${folder}&public_id=${publicId}&timestamp=${nowSeconds}${apiSecret}`;
    const signature = createHash('sha1').update(toSign).digest('hex');
    return {
      provider: 'cloudinary',
      cloudName,
      uploadUrl: `https://api.cloudinary.com/v1_1/${cloudName}/video/upload`,
      uploadParams: {
        provider: 'cloudinary',
        uploadUrl: `https://api.cloudinary.com/v1_1/${cloudName}/video/upload`,
        apiKey,
        timestamp: nowSeconds,
        folder,
        publicId,
        signature
      }
    };
  }

  return null;
}

export function validateVoiceUrlForSubmission({
  voiceUrl,
  uid,
  conversationId,
  voiceId,
  env = process.env
}) {
  const cleanUrl = typeof voiceUrl === 'string' ? voiceUrl.trim() : '';
  const cloudName = env.CLOUDINARY_CLOUD_NAME?.trim() || '';

  if (!cleanUrl) {
    return { ok: false, code: 'invalid-argument', message: 'رابط الصوت المرفوع مطلوب.' };
  }

  let parsed;
  try {
    parsed = new URL(cleanUrl);
  } catch {
    return { ok: false, code: 'invalid-argument', message: 'عنوان التسجيل الصوتي غير مصرح به.' };
  }

  if (
    parsed.protocol !== 'https:'
    || parsed.username
    || parsed.password
    || parsed.search
    || parsed.hash
  ) {
    return { ok: false, code: 'invalid-argument', message: 'عنوان التسجيل الصوتي غير مصرح به.' };
  }

  if (!cloudName) {
    return { ok: false, code: 'failed-precondition', message: 'إعدادات Cloudinary غير متوفرة على الخادم.' };
  }

  const prefix = `/${cloudName}/video/upload/`;
  const escapedConv = conversationId.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  const escapedUid = uid.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  const escapedVoiceId = voiceId.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  const ownershipPattern = new RegExp(`/imi_chat_voice/${escapedConv}/${escapedUid}/${escapedVoiceId}(?:\\.[a-z0-9]+)?$`, 'i');

  if (
    parsed.hostname !== 'res.cloudinary.com'
    || !parsed.pathname.startsWith(prefix)
    || !ownershipPattern.test(parsed.pathname)
  ) {
    return { ok: false, code: 'invalid-argument', message: 'عنوان التسجيل الصوتي لا يطابق المحادثة أو المعرّف المعتمد.' };
  }

  return { ok: true, mode: 'cloudinary', voiceUrl: cleanUrl };
}

export function buildCloudinaryDestroyRequest({
  publicId,
  resourceType = 'video',
  env = process.env,
  nowSeconds = Math.floor(Date.now() / 1000)
}) {
  const cloudName = env.CLOUDINARY_CLOUD_NAME?.trim() || '';
  const apiKey = env.CLOUDINARY_API_KEY?.trim() || '';
  const apiSecret = env.CLOUDINARY_API_SECRET?.trim() || '';
  const cleanPublicId = typeof publicId === 'string' ? publicId.trim() : '';

  if (!cloudName || !apiKey || !apiSecret) {
    return null;
  }
  if (!cleanPublicId || cleanPublicId.length > 300 || !/^[A-Za-z0-9/_-]+$/.test(cleanPublicId)) {
    return null;
  }
  if (resourceType !== 'video' && resourceType !== 'image' && resourceType !== 'raw') {
    return null;
  }

  const toSign = `public_id=${cleanPublicId}&timestamp=${nowSeconds}${apiSecret}`;
  const signature = createHash('sha1').update(toSign).digest('hex');
  return {
    destroyUrl: `https://api.cloudinary.com/v1_1/${cloudName}/${resourceType}/destroy`,
    body: {
      public_id: cleanPublicId,
      api_key: apiKey,
      timestamp: String(nowSeconds),
      signature
    }
  };
}

export function formatCloudinaryUploadStatusError(status) {
  if (status === 402 || status === 420 || status === 429) {
    return `تم بلوغ الحد المجاني أو حد الطلبات لدى مزود التخزين Cloudinary (${status}). حاول لاحقاً أو راجع استهلاك الخطة المجانية.`;
  }
  if (status === 413) {
    return `حجم الملف يتجاوز الحد المسموح به في مزود التخزين (${status}). قلّل مدة أو دقة الفيديو وحاول مجدداً.`;
  }
  if (status === 401 || status === 403) {
    return `تعذر التحقق من صلاحيات الرفع لدى مزود التخزين (${status}). تحقق من إعدادات الخادم.`;
  }
  return `فشل رفع الفيديو إلى التخزين السحابي (${status}).`;
}

export function parseCloudinaryDestroyOutcome({ ok, status, bodyText }) {
  if (!ok) {
    return { ok: false, reason: `HTTP_${status}` };
  }
  try {
    const parsed = JSON.parse(bodyText || '{}');
    const result = typeof parsed.result === 'string' ? parsed.result : '';
    if (result === 'ok' || result === 'not found') {
      return { ok: true, result };
    }
    return { ok: false, reason: result || 'unexpected_result' };
  } catch {
    return { ok: false, reason: 'invalid_json' };
  }
}

export function computeCleanupRetryDelayMs(attempts) {
  const safeAttempts = Math.max(1, Math.min(20, Number(attempts) || 1));
  return Math.min(3_600_000, 60_000 * Math.pow(2, safeAttempts - 1));
}

export function isCloudinarySignatureExpired({
  preparedTimestampSeconds,
  signatureExpiresAtSeconds,
  nowSeconds = Math.floor(Date.now() / 1000),
  ttlSeconds = CLOUDINARY_SIGNATURE_TTL_SECONDS,
}) {
  const explicitExpiry = Number(signatureExpiresAtSeconds);
  if (Number.isFinite(explicitExpiry) && explicitExpiry > 0) {
    return nowSeconds > explicitExpiry;
  }
  const issuedAt = Number(preparedTimestampSeconds);
  if (!Number.isFinite(issuedAt) || issuedAt <= 0) {
    return false;
  }
  return nowSeconds - issuedAt > Math.max(60, ttlSeconds);
}

export function classifyReelUploadErrorCode(status) {
  const code = Number(status) || 0;
  if (code === 401) return 'unauthenticated';
  if (code === 403) return 'permission_denied';
  if (code === 402 || code === 420 || code === 429) return 'quota_exceeded';
  if (code === 413) return 'file_too_large';
  if (code === 400) return 'invalid_media';
  if (code === 503) return 'cloudinary_unavailable';
  if (code === 408 || code === 504) return 'timeout';
  if (code >= 500) return 'provider_error';
  return 'upload_failed';
}

export function shouldRetryReelUploadStatus(status) {
  const code = Number(status) || 0;
  return code === 408 || code === 500 || code === 502 || code === 503 || code === 504;
}

export function computeUploadRetryDelayMs(attempt, jitterRatio = 0) {
  const safeAttempt = Math.max(1, Math.min(6, Number(attempt) || 1));
  const baseMs = Math.min(10_000, 800 * Math.pow(2, safeAttempt - 1));
  const clampedJitter = Math.max(0, Math.min(1, Number(jitterRatio) || 0));
  return Math.min(10_000, Math.round(baseMs + baseMs * 0.25 * clampedJitter));
}

export function verifyCloudinaryVideoHeaders({
  ok,
  status,
  contentType,
  contentLength,
  maxBytes = MAX_REEL_UPLOAD_BYTES,
}) {
  const code = Number(status) || 0;
  if (code === 404 || code === 410) {
    return { ok: false, retryable: false, code: 'not-found', message: 'لم يتم العثور على الفيديو المرفوع لدى مزود التخزين.' };
  }
  if (!ok || code < 200 || code >= 300) {
    return {
      ok: false,
      retryable: shouldRetryReelUploadStatus(code) || code === 0,
      code: shouldRetryReelUploadStatus(code) ? 'unavailable' : 'failed-precondition',
      message: 'تعذر التحقق من وجود الفيديو لدى مزود التخزين حالياً.',
    };
  }
  const normalizedType = String(contentType || '').split(';')[0].trim().toLowerCase();
  if (
    normalizedType
    && !normalizedType.startsWith('video/')
    && normalizedType !== 'application/octet-stream'
  ) {
    return { ok: false, retryable: false, code: 'failed-precondition', message: 'الملف المرفوع ليس فيديو صالحاً.' };
  }
  const parsedLength = Number(contentLength);
  if (Number.isFinite(parsedLength) && contentLength !== null && contentLength !== undefined && String(contentLength).trim() !== '') {
    if (parsedLength <= 0 || parsedLength > maxBytes) {
      return { ok: false, retryable: false, code: 'failed-precondition', message: 'حجم الفيديو المرفوع خارج الحدود المسموحة (حتى 100 MB).' };
    }
  }
  return { ok: true, contentType: normalizedType || null, sizeBytes: Number.isFinite(parsedLength) && parsedLength > 0 ? parsedLength : null };
}

export const CLOUDINARY_CHUNK_BYTES = 6 * 1024 * 1024;
export const CLOUDINARY_MIN_CHUNK_BYTES = 5 * 1024 * 1024;

export function buildContentRangeHeader(startByte, endByteInclusive, totalBytes) {
  const start = Math.max(0, Math.floor(Number(startByte) || 0));
  const total = Math.max(1, Math.floor(Number(totalBytes) || 0));
  const end = Math.min(total - 1, Math.max(start, Math.floor(Number(endByteInclusive) || 0)));
  return `bytes ${start}-${end}/${total}`;
}

export function isValidUniqueUploadId(uploadId) {
  return typeof uploadId === 'string' && /^[A-Za-z0-9_-]{8,128}$/.test(uploadId.trim());
}

export function validateCloudinaryUploadResponse(payload, { expectedPublicId, expectedFolder } = {}) {
  if (!payload || typeof payload !== 'object') {
    return { ok: false, reason: 'invalid_response' };
  }
  const secureUrl = typeof payload.secure_url === 'string' ? payload.secure_url.trim() : '';
  if (!secureUrl) {
    return { ok: false, reason: 'incomplete_chunk_upload' };
  }
  let parsed;
  try {
    parsed = new URL(secureUrl);
  } catch {
    return { ok: false, reason: 'invalid_url' };
  }
  if (parsed.protocol !== 'https:' || parsed.hostname !== 'res.cloudinary.com') {
    return { ok: false, reason: 'untrusted_host' };
  }
  if (payload.resource_type && payload.resource_type !== 'video') {
    return { ok: false, reason: 'wrong_resource_type' };
  }
  const reportedPublicId = typeof payload.public_id === 'string' ? payload.public_id.trim() : '';
  if (expectedPublicId && reportedPublicId) {
    const expectedFull = expectedFolder ? `${expectedFolder}/${expectedPublicId}` : expectedPublicId;
    if (reportedPublicId !== expectedFull && reportedPublicId !== expectedPublicId) {
      return { ok: false, reason: 'public_id_mismatch' };
    }
  }
  const bytes = Number(payload.bytes ?? 0);
  if (payload.bytes !== undefined && (!Number.isFinite(bytes) || bytes <= 0 || bytes > MAX_REEL_UPLOAD_BYTES)) {
    return { ok: false, reason: 'invalid_byte_size' };
  }
  return {
    ok: true,
    secureUrl,
    publicId: reportedPublicId || null,
    bytes: Number.isFinite(bytes) && bytes > 0 ? bytes : null,
  };
}

export function canRePrepareReelDraft({
  existingOwnerUid,
  requestUid,
  existingStatus,
  existingPublicationState,
  existingStoragePath,
  expectedStoragePath,
}) {
  const pubState = typeof existingPublicationState === 'string'
    ? existingPublicationState.trim().toUpperCase()
    : '';
  if (pubState && ['PUBLISHED', 'CANCELLED', 'DELETING', 'DELETE_FAILED', 'DELETED'].includes(pubState)) {
    return false;
  }
  return (
    Boolean(requestUid)
    && existingOwnerUid === requestUid
    && (existingStatus === 'uploading' || pubState === 'DRAFT' || pubState === 'UPLOADING' || pubState === 'PUBLISH_FAILED')
    && existingStoragePath === expectedStoragePath
  );
}

// ============================================================================
// PHASE 2.3 — Publication Lifecycle, Idempotency, Thumbnails, Safe Delete & Saga Reconciliation
// ============================================================================

export const REEL_PUBLICATION_STATES = Object.freeze([
  'DRAFT',
  'UPLOADING',
  'UPLOADED',
  'PROCESSING',
  'VERIFYING',
  'READY_TO_PUBLISH',
  'PUBLISHING',
  'PUBLISHED',
  'PUBLISH_FAILED',
  'CANCELLED',
  'DELETING',
  'DELETE_FAILED',
  'DELETED',
]);

export const HIDDEN_PUBLICATION_STATES = Object.freeze(new Set([
  'DRAFT',
  'UPLOADING',
  'UPLOADED',
  'PROCESSING',
  'VERIFYING',
  'READY_TO_PUBLISH',
  'PUBLISH_FAILED',
  'CANCELLED',
  'DELETING',
  'DELETE_FAILED',
  'DELETED',
]));

const ALLOWED_PUBLICATION_TRANSITIONS = Object.freeze({
  DRAFT: ['UPLOADING', 'CANCELLED', 'DELETING'],
  UPLOADING: ['UPLOADED', 'PROCESSING', 'VERIFYING', 'PUBLISH_FAILED', 'CANCELLED', 'DELETING'],
  UPLOADED: ['PROCESSING', 'VERIFYING', 'READY_TO_PUBLISH', 'PUBLISH_FAILED', 'CANCELLED', 'DELETING'],
  PROCESSING: ['VERIFYING', 'READY_TO_PUBLISH', 'PUBLISH_FAILED', 'CANCELLED', 'DELETING'],
  VERIFYING: ['READY_TO_PUBLISH', 'PUBLISHING', 'PUBLISH_FAILED', 'CANCELLED', 'DELETING'],
  READY_TO_PUBLISH: ['PUBLISHING', 'PUBLISH_FAILED', 'CANCELLED', 'DELETING'],
  PUBLISHING: ['PUBLISHED', 'PUBLISH_FAILED', 'CANCELLED', 'DELETING'],
  PUBLISHED: ['DELETING'],
  PUBLISH_FAILED: ['DRAFT', 'UPLOADING', 'VERIFYING', 'READY_TO_PUBLISH', 'PUBLISHING', 'CANCELLED', 'DELETING'],
  CANCELLED: ['DELETING', 'DELETED'],
  DELETING: ['DELETE_FAILED', 'DELETED'],
  DELETE_FAILED: ['DELETING', 'DELETED'],
  DELETED: [],
});

export function canTransitionPublicationState(fromState, toState) {
  const from = typeof fromState === 'string' ? fromState.trim().toUpperCase() : '';
  const to = typeof toState === 'string' ? toState.trim().toUpperCase() : '';
  if (!REEL_PUBLICATION_STATES.includes(from) || !REEL_PUBLICATION_STATES.includes(to)) {
    return false;
  }
  if (from === to) return true;
  return Boolean(ALLOWED_PUBLICATION_TRANSITIONS[from]?.includes(to));
}

export function mapLegacyStatusToPublicationState(legacyStatus, explicitPublicationState) {
  const explicit = typeof explicitPublicationState === 'string'
    ? explicitPublicationState.trim().toUpperCase()
    : '';
  if (explicit && REEL_PUBLICATION_STATES.includes(explicit)) {
    return explicit;
  }
  const legacy = typeof legacyStatus === 'string' ? legacyStatus.trim().toLowerCase() : '';
  switch (legacy) {
    case 'approved':
      return 'PUBLISHED';
    case 'pending':
      return 'PUBLISHING';
    case 'uploading':
      return 'UPLOADING';
    case 'rejected':
      return 'PUBLISH_FAILED';
    case 'cancelled':
      return 'CANCELLED';
    case 'deleting':
      return 'DELETING';
    case 'delete_failed':
      return 'DELETE_FAILED';
    case 'deleted':
      return 'DELETED';
    default:
      return 'DRAFT';
  }
}

export function isPubliclyVisibleReel(docData) {
  if (!docData || typeof docData !== 'object') return false;
  const legacyStatus = typeof docData.status === 'string' ? docData.status.trim().toLowerCase() : '';
  if (legacyStatus !== 'approved') return false;
  const pubState = typeof docData.publicationState === 'string'
    ? docData.publicationState.trim().toUpperCase()
    : '';
  if (pubState && HIDDEN_PUBLICATION_STATES.has(pubState)) {
    return false;
  }
  return true;
}

export function extractHashtags(text, maxTags = 10) {
  if (typeof text !== 'string' || !text.trim()) return [];
  const matches = text.match(/#[\p{L}\p{N}_]{1,40}/gu) || [];
  const seen = new Set();
  const out = [];
  for (const tag of matches) {
    const normalized = tag.toLowerCase();
    if (!seen.has(normalized)) {
      seen.add(normalized);
      out.push(normalized);
      if (out.length >= maxTags) break;
    }
  }
  return out;
}

/**
 * Derives a deterministic, distortion-free Cloudinary poster URL without extra storage or paid add-ons.
 * Uses `so_0,w_540,c_limit,f_jpg,q_auto` to preserve exact portrait/landscape orientation.
 * Returns null for non-Cloudinary or unsafe URLs so callers fall back gracefully.
 */
export function buildCloudinaryThumbnailUrl(videoUrl) {
  if (typeof videoUrl !== 'string') return null;
  const trimmed = videoUrl.trim();
  if (!trimmed) return null;
  let parsed;
  try {
    parsed = new URL(trimmed);
  } catch {
    return null;
  }
  if (parsed.protocol !== 'https:' || parsed.hostname !== 'res.cloudinary.com') {
    return null;
  }
  const marker = '/video/upload/';
  const idx = parsed.pathname.indexOf(marker);
  if (idx === -1) return null;
  const prefix = parsed.pathname.slice(0, idx + marker.length);
  const rest = parsed.pathname.slice(idx + marker.length);
  if (!rest || rest.includes('..')) return null;
  const withoutExt = rest.replace(/\.(mp4|webm|mov|mkv|3gp)$/i, '');
  const transform = rest.startsWith('so_') ? '' : 'so_0,w_540,c_limit,f_jpg,q_auto/';
  return `https://res.cloudinary.com${prefix}${transform}${withoutExt}.jpg`;
}

export function sanitizeOptionalMediaMetadata(body = {}) {
  const toPositiveBoundedInt = (val, max) => {
    const n = Number(val);
    if (!Number.isFinite(n) || n <= 0) return null;
    return Math.min(max, Math.round(n));
  };
  const duration = toPositiveBoundedInt(body.duration ?? body.durationMs, 600_000);
  const width = toPositiveBoundedInt(body.width, 4096);
  const height = toPositiveBoundedInt(body.height, 4096);
  const codecRaw = typeof body.codec === 'string' ? body.codec.trim().toLowerCase().slice(0, 48) : '';
  const codec = codecRaw && /^[a-z0-9/._-]+$/.test(codecRaw) ? codecRaw : null;
  const visibilityRaw = typeof body.visibility === 'string' ? body.visibility.trim().toLowerCase() : 'public';
  const visibility = visibilityRaw === 'private' || visibilityRaw === 'friends' ? visibilityRaw : 'public';
  return { duration, width, height, codec, visibility };
}

export function validateReelDeleteTarget({
  ownerUid,
  reelId,
  publicId,
  storagePath,
}) {
  if (!ownerUid || typeof ownerUid !== 'string' || !/^[A-Za-z0-9_-]{2,128}$/.test(ownerUid)) {
    return { ok: false, reason: 'invalid_owner' };
  }
  if (!reelId || typeof reelId !== 'string' || !/^[A-Za-z0-9_-]{8,128}$/.test(reelId)) {
    return { ok: false, reason: 'invalid_reel_id' };
  }
  const canonicalPublicId = `imi_reels/${ownerUid}/${reelId}`;
  if (typeof publicId === 'string' && publicId.trim()) {
    const trimmed = publicId.trim();
    if (trimmed !== canonicalPublicId) {
      return { ok: false, reason: 'public_id_owner_mismatch' };
    }
  }
  if (typeof storagePath === 'string' && storagePath.trim()) {
    const expectedPrefix = `reels/${ownerUid}/${reelId}/`;
    if (!storagePath.trim().startsWith(expectedPrefix) || storagePath.includes('..')) {
      return { ok: false, reason: 'storage_path_owner_mismatch' };
    }
  }
  return {
    ok: true,
    publicId: canonicalPublicId,
    deleteRequestId: `del_${reelId}`,
  };
}

export const DEFAULT_ORPHAN_GRACE_PERIOD_MS = 24 * 60 * 60 * 1000; // 24 hours

/**
 * Classifies a Cloudinary/Firestore pair during bounded reconciliation.
 * Never permits deleting an asset purely by age or when attached to a published reel.
 */
export function classifyReconciliationAnomaly({
  cloudinaryExists,
  firestoreExists,
  firestoreStatus,
  publicationState,
  updatedAtMs = 0,
  nowMs = Date.now(),
  gracePeriodMs = DEFAULT_ORPHAN_GRACE_PERIOD_MS,
}) {
  const pubState = firestoreExists
    ? mapLegacyStatusToPublicationState(firestoreStatus, publicationState)
    : null;
  const ageMs = updatedAtMs > 0 ? Math.max(0, nowMs - updatedAtMs) : 0;
  const pastGrace = ageMs >= gracePeriodMs;

  if (cloudinaryExists && firestoreExists && pubState === 'PUBLISHED') {
    return { anomaly: 'MATCHED_VALID', safeToDeleteAsset: false, needsDocumentRepair: false };
  }
  if (!cloudinaryExists && firestoreExists && pubState === 'PUBLISHED') {
    return { anomaly: 'BROKEN_DOCUMENT', safeToDeleteAsset: false, needsDocumentRepair: true };
  }
  if (cloudinaryExists && firestoreExists && ['DELETING', 'DELETE_FAILED', 'DELETED'].includes(pubState)) {
    return { anomaly: 'DANGLING_DELETED_ASSET', safeToDeleteAsset: true, needsDocumentRepair: false };
  }
  if (cloudinaryExists && firestoreExists && ['UPLOADED', 'PROCESSING', 'VERIFYING', 'READY_TO_PUBLISH', 'PUBLISHING'].includes(pubState)) {
    return { anomaly: 'AWAITING_PUBLISH_CONFIRMATION', safeToDeleteAsset: false, needsDocumentRepair: false };
  }
  if (cloudinaryExists && firestoreExists && pubState === 'CANCELLED') {
    return { anomaly: 'ORPHAN_ASSET_CANDIDATE', safeToDeleteAsset: pastGrace, needsDocumentRepair: false };
  }
  if (!cloudinaryExists && firestoreExists && ['DRAFT', 'UPLOADING', 'PUBLISH_FAILED'].includes(pubState)) {
    return { anomaly: 'INCOMPLETE_DRAFT', safeToDeleteAsset: false, needsDocumentRepair: false };
  }
  if (cloudinaryExists && !firestoreExists) {
    return { anomaly: 'ORPHAN_ASSET_CANDIDATE', safeToDeleteAsset: pastGrace, needsDocumentRepair: false };
  }
  return { anomaly: 'INCOMPLETE_DRAFT', safeToDeleteAsset: false, needsDocumentRepair: false };
}

export function isSafeToDeleteOrphanAsset({
  hasPublishedReelDoc,
  matchesOwnerPrefix,
  hasValidAssetId,
  pastGracePeriod,
  lifecycleState,
}) {
  if (hasPublishedReelDoc) return false;
  if (!matchesOwnerPrefix || !hasValidAssetId) return false;
  if (['PUBLISHED', 'PUBLISHING', 'READY_TO_PUBLISH', 'VERIFYING', 'UPLOADED', 'PROCESSING'].includes(String(lifecycleState || '').toUpperCase())) {
    return false;
  }
  const forceEligible = ['DELETING', 'DELETE_FAILED', 'DELETED'].includes(String(lifecycleState || '').toUpperCase());
  return forceEligible || Boolean(pastGracePeriod);
}
