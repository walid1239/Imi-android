import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import {
  buildPreparedReelUploadConfig,
  buildPreparedVoiceUploadConfig,
  hasValidBearerHeaderFormat,
  validateReelVideoUrlForSubmission,
  validateVoiceUrlForSubmission,
} from '../src/lib/server/reels-upload-core.mjs';

test('hasValidBearerHeaderFormat rejects missing or malformed tokens before Admin SDK init', () => {
  assert.deepEqual(hasValidBearerHeaderFormat(null), { ok: false, message: 'يجب تسجيل الدخول أولاً.' });
  assert.deepEqual(hasValidBearerHeaderFormat(''), { ok: false, message: 'يجب تسجيل الدخول أولاً.' });
  assert.deepEqual(hasValidBearerHeaderFormat('Basic abc'), { ok: false, message: 'يجب تسجيل الدخول أولاً.' });
  assert.deepEqual(hasValidBearerHeaderFormat('Bearer   '), { ok: false, message: 'بيانات المصادقة غير صالحة.' });
  assert.deepEqual(hasValidBearerHeaderFormat('Bearer tok en'), { ok: false, message: 'بيانات المصادقة غير صالحة.' });
  assert.deepEqual(hasValidBearerHeaderFormat('Bearer ' + 'a'.repeat(8193)), { ok: false, message: 'بيانات المصادقة غير صالحة.' });
  assert.deepEqual(hasValidBearerHeaderFormat('Bearer valid_token_123'), { ok: true, token: 'valid_token_123' });
});

test('buildPreparedReelUploadConfig fails closed without env vars and signs Cloudinary params deterministically', () => {
  assert.equal(
    buildPreparedReelUploadConfig({ uid: 'userA', reelId: 'reel123456', env: {} }),
    null
  );

  const storageEnabled = buildPreparedReelUploadConfig({
    uid: 'userA',
    reelId: 'reel123456',
    env: { IMI_ALLOW_FIREBASE_STORAGE_REELS: 'true' },
  });
  assert.equal(storageEnabled?.provider, 'storage');

  const cloudEnv = {
    CLOUDINARY_CLOUD_NAME: 'imi_demo_cloud',
    CLOUDINARY_API_KEY: '123456789',
    CLOUDINARY_API_SECRET: 'super_secret_key',
  };
  const prepared = buildPreparedReelUploadConfig({
    uid: 'userA',
    reelId: 'reel123456',
    env: cloudEnv,
    nowSeconds: 1700000000,
  });
  assert.equal(prepared?.provider, 'cloudinary');
  assert.equal(prepared?.uploadUrl, 'https://api.cloudinary.com/v1_1/imi_demo_cloud/video/upload');
  const expectedSig = createHash('sha1')
    .update('folder=imi_reels/userA&public_id=reel123456&timestamp=1700000000super_secret_key')
    .digest('hex');
  assert.equal(prepared?.uploadParams?.signature, expectedSig);
});

test('validateReelVideoUrlForSubmission enforces HTTPS, cloudName, owner UID, and reelId ownership', () => {
  const env = { CLOUDINARY_CLOUD_NAME: 'imi_demo_cloud' };
  const uid = 'userAlice01';
  const reelId = 'reelAbcd1234';
  const expectedPath = `reels/${uid}/${reelId}/video.mp4`;

  const valid = validateReelVideoUrlForSubmission({
    videoUrl: `https://res.cloudinary.com/imi_demo_cloud/video/upload/v1700000000/imi_reels/${uid}/${reelId}.mp4`,
    uid,
    reelId,
    expectedStoragePath: expectedPath,
    preparedProvider: 'cloudinary',
    env,
  });
  assert.equal(valid.ok, true);
  assert.equal(valid.mode, 'cloudinary');

  const spoofedTests = [
    '',
    `http://res.cloudinary.com/imi_demo_cloud/video/upload/v1/imi_reels/${uid}/${reelId}.mp4`,
    `https://res.cloudinary.com/other_cloud/video/upload/v1/imi_reels/${uid}/${reelId}.mp4`,
    `https://res.cloudinary.com/imi_demo_cloud/video/upload/v1/imi_reels/otherUser/${reelId}.mp4`,
    `https://res.cloudinary.com/imi_demo_cloud/video/upload/v1/imi_reels/${uid}/differentReel.mp4`,
    `https://evil.example.com/imi_demo_cloud/video/upload/imi_reels/${uid}/${reelId}.mp4`,
    `https://res.cloudinary.com/imi_demo_cloud/video/upload/v1/imi_reels/${uid}/${reelId}.mp4?q=1`,
    `https://user:pass@res.cloudinary.com/imi_demo_cloud/video/upload/v1/imi_reels/${uid}/${reelId}.mp4`,
  ];

  for (const badUrl of spoofedTests) {
    const res = validateReelVideoUrlForSubmission({
      videoUrl: badUrl,
      uid,
      reelId,
      expectedStoragePath: expectedPath,
      preparedProvider: 'cloudinary',
      env,
    });
    assert.equal(res.ok, false, `Expected rejection for ${badUrl || '<empty>'}`);
  }
});

test('buildPreparedVoiceUploadConfig fails closed without Cloudinary and signs chat voice params', () => {
  assert.equal(
    buildPreparedVoiceUploadConfig({ uid: 'userA', conversationId: 'conv123', voiceId: 'voice456', env: {} }),
    null
  );

  const cloudEnv = {
    CLOUDINARY_CLOUD_NAME: 'imi_demo_cloud',
    CLOUDINARY_API_KEY: '123456789',
    CLOUDINARY_API_SECRET: 'super_secret_key',
  };
  const prepared = buildPreparedVoiceUploadConfig({
    uid: 'userA',
    conversationId: 'conv123',
    voiceId: 'voice456',
    env: cloudEnv,
    nowSeconds: 1700000000,
  });
  assert.equal(prepared?.provider, 'cloudinary');
  assert.equal(prepared?.uploadUrl, 'https://api.cloudinary.com/v1_1/imi_demo_cloud/video/upload');
  const expectedSig = createHash('sha1')
    .update('folder=imi_chat_voice/conv123/userA&public_id=voice456&timestamp=1700000000super_secret_key')
    .digest('hex');
  assert.equal(prepared?.uploadParams?.signature, expectedSig);
});

test('validateVoiceUrlForSubmission enforces conversationId, uid, and voiceId ownership', () => {
  const env = { CLOUDINARY_CLOUD_NAME: 'imi_demo_cloud' };
  const uid = 'userAlice';
  const conversationId = 'conv987';
  const voiceId = 'voice654';

  const valid = validateVoiceUrlForSubmission({
    voiceUrl: `https://res.cloudinary.com/imi_demo_cloud/video/upload/v1700000000/imi_chat_voice/${conversationId}/${uid}/${voiceId}.mp4`,
    uid,
    conversationId,
    voiceId,
    env,
  });
  assert.equal(valid.ok, true);
  assert.equal(valid.mode, 'cloudinary');

  const spoofedTests = [
    '',
    `http://res.cloudinary.com/imi_demo_cloud/video/upload/v1/imi_chat_voice/${conversationId}/${uid}/${voiceId}.mp4`,
    `https://res.cloudinary.com/other_cloud/video/upload/v1/imi_chat_voice/${conversationId}/${uid}/${voiceId}.mp4`,
    `https://res.cloudinary.com/imi_demo_cloud/video/upload/v1/imi_chat_voice/otherConv/${uid}/${voiceId}.mp4`,
    `https://res.cloudinary.com/imi_demo_cloud/video/upload/v1/imi_chat_voice/${conversationId}/otherUser/${voiceId}.mp4`,
    `https://res.cloudinary.com/imi_demo_cloud/video/upload/v1/imi_chat_voice/${conversationId}/${uid}/otherVoice.mp4`,
  ];

  for (const badUrl of spoofedTests) {
    const res = validateVoiceUrlForSubmission({
      voiceUrl: badUrl,
      uid,
      conversationId,
      voiceId,
      env,
    });
    assert.equal(res.ok, false, `Expected rejection for ${badUrl || '<empty>'}`);
  }
});
