import { createHash } from 'node:crypto';

/**
 * Honest $0 Spark/free-tier operational limits for IMI Academy Live.
 * - P2P WebRTC mesh broadcast (no paid SFU): teacher uplink safely serves up to 6 viewers.
 * - Cloudinary free-tier video upload: keep single replay under 95 MB (platform limit ~100 MB).
 */
export const MAX_ACADEMY_P2P_VIEWERS = 6;
export const MAX_ACADEMY_REPLAY_BYTES = 95 * 1024 * 1024;

export function isReplayUploadConfigured(env = process.env) {
  return Boolean(
    env.CLOUDINARY_CLOUD_NAME?.trim()
    && env.CLOUDINARY_API_KEY?.trim()
    && env.CLOUDINARY_API_SECRET?.trim()
  );
}

export function buildPreparedReplayUploadConfig({
  uid,
  sessionId,
  env = process.env,
  nowSeconds = Math.floor(Date.now() / 1000),
}) {
  const cloudName = env.CLOUDINARY_CLOUD_NAME?.trim() || '';
  const apiKey = env.CLOUDINARY_API_KEY?.trim() || '';
  const apiSecret = env.CLOUDINARY_API_SECRET?.trim() || '';

  if (!cloudName || !apiKey || !apiSecret) {
    return null;
  }

  const folder = `imi_academy_replays/${uid}`;
  const publicId = `replay_${sessionId}`;
  const toSign = `folder=${folder}&public_id=${publicId}&timestamp=${nowSeconds}${apiSecret}`;
  const signature = createHash('sha1').update(toSign).digest('hex');

  return {
    provider: 'cloudinary',
    cloudName,
    maxBytes: MAX_ACADEMY_REPLAY_BYTES,
    uploadUrl: `https://api.cloudinary.com/v1_1/${cloudName}/video/upload`,
    uploadParams: {
      provider: 'cloudinary',
      uploadUrl: `https://api.cloudinary.com/v1_1/${cloudName}/video/upload`,
      apiKey,
      timestamp: nowSeconds,
      folder,
      publicId,
      signature,
    },
  };
}

export function validateReplayVideoUrlForSubmission({
  videoUrl,
  uid,
  sessionId,
  env = process.env,
}) {
  const cleanUrl = typeof videoUrl === 'string' ? videoUrl.trim() : '';
  const cloudName = env.CLOUDINARY_CLOUD_NAME?.trim() || '';

  if (!cleanUrl) {
    return { ok: false, code: 'invalid-argument', message: 'رابط الفيديو المرفوع مطلوب.' };
  }

  let parsed;
  try {
    parsed = new URL(cleanUrl);
  } catch {
    return { ok: false, code: 'invalid-argument', message: 'رابط الفيديو غير صالح.' };
  }

  if (
    parsed.protocol !== 'https:'
    || parsed.username
    || parsed.password
    || parsed.search
    || parsed.hash
  ) {
    return { ok: false, code: 'invalid-argument', message: 'رابط الفيديو يجب أن يكون HTTPS نظيفاً بدون معلمات.' };
  }

  if (!cloudName) {
    return { ok: false, code: 'failed-precondition', message: 'إعدادات Cloudinary غير مفعّلة على الخادم.' };
  }

  const prefix = `/${cloudName}/video/upload/`;
  const escapedUid = uid.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  const escapedSessionId = sessionId.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  const ownershipPattern = new RegExp(
    `/imi_academy_replays/${escapedUid}/replay_${escapedSessionId}(?:\\.(mp4|webm|m3u8))?$`,
    'i',
  );

  if (
    parsed.hostname !== 'res.cloudinary.com'
    || !parsed.pathname.startsWith(prefix)
    || !ownershipPattern.test(parsed.pathname)
  ) {
    return {
      ok: false,
      code: 'invalid-argument',
      message: 'رابط التسجيل لا يطابق حساب الأستاذ أو معرّف البث المعتمد.',
    };
  }

  return { ok: true, mode: 'cloudinary', videoUrl: cleanUrl };
}
