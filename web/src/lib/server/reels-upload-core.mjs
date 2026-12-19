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
