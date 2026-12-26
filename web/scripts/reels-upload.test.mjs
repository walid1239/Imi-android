import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import {
  buildCloudinaryDestroyRequest,
  buildCloudinaryThumbnailUrl,
  buildContentRangeHeader,
  buildPreparedReelUploadConfig,
  buildPreparedVoiceUploadConfig,
  canRePrepareReelDraft,
  canTransitionPublicationState,
  classifyReconciliationAnomaly,
  classifyReelUploadErrorCode,
  CLOUDINARY_CHUNK_BYTES,
  CLOUDINARY_MIN_CHUNK_BYTES,
  CLOUDINARY_SIGNATURE_TTL_SECONDS,
  computeCleanupRetryDelayMs,
  computeUploadRetryDelayMs,
  DEFAULT_ORPHAN_GRACE_PERIOD_MS,
  extractHashtags,
  formatCloudinaryUploadStatusError,
  hasValidBearerHeaderFormat,
  isCloudinarySignatureExpired,
  isPubliclyVisibleReel,
  isSafeToDeleteOrphanAsset,
  isValidUniqueUploadId,
  mapLegacyStatusToPublicationState,
  MAX_REEL_UPLOAD_BYTES,
  parseCloudinaryDestroyOutcome,
  REEL_PUBLICATION_STATES,
  sanitizeOptionalMediaMetadata,
  shouldRetryReelUploadStatus,
  validateCloudinaryUploadResponse,
  validateReelDeleteTarget,
  validateReelVideoUrlForSubmission,
  validateVoiceUrlForSubmission,
  verifyCloudinaryVideoHeaders,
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

test('buildCloudinaryDestroyRequest fails closed, validates publicId, and signs deterministically', () => {
  assert.equal(
    buildCloudinaryDestroyRequest({ publicId: 'imi_reels/userA/reel123456', env: {} }),
    null
  );

  const cloudEnv = {
    CLOUDINARY_CLOUD_NAME: 'imi_demo_cloud',
    CLOUDINARY_API_KEY: '123456789',
    CLOUDINARY_API_SECRET: 'super_secret_key',
  };
  assert.equal(
    buildCloudinaryDestroyRequest({ publicId: '../bad/id', env: cloudEnv }),
    null
  );
  assert.equal(
    buildCloudinaryDestroyRequest({ publicId: 'imi_reels/u/r', resourceType: 'invalid', env: cloudEnv }),
    null
  );

  const req = buildCloudinaryDestroyRequest({
    publicId: 'imi_reels/userA/reel123456',
    resourceType: 'video',
    env: cloudEnv,
    nowSeconds: 1700000000,
  });
  const expectedSig = createHash('sha1')
    .update('public_id=imi_reels/userA/reel123456&timestamp=1700000000super_secret_key')
    .digest('hex');
  assert.equal(req?.destroyUrl, 'https://api.cloudinary.com/v1_1/imi_demo_cloud/video/destroy');
  assert.equal(req?.body.signature, expectedSig);
  assert.equal(req?.body.timestamp, '1700000000');
});

test('formatCloudinaryUploadStatusError returns honest Arabic messages for quota, size, and auth limits', () => {
  assert.match(formatCloudinaryUploadStatusError(402), /الحد المجاني/);
  assert.match(formatCloudinaryUploadStatusError(420), /الحد المجاني/);
  assert.match(formatCloudinaryUploadStatusError(429), /الحد المجاني/);
  assert.match(formatCloudinaryUploadStatusError(413), /حجم الملف/);
  assert.match(formatCloudinaryUploadStatusError(401), /صلاحيات الرفع/);
  assert.match(formatCloudinaryUploadStatusError(500), /500/);
});

test('parseCloudinaryDestroyOutcome validates JSON result and backoff grows cleanly with cap', () => {
  assert.deepEqual(
    parseCloudinaryDestroyOutcome({ ok: true, status: 200, bodyText: '{"result":"ok"}' }),
    { ok: true, result: 'ok' }
  );
  assert.deepEqual(
    parseCloudinaryDestroyOutcome({ ok: true, status: 200, bodyText: '{"result":"not found"}' }),
    { ok: true, result: 'not found' }
  );
  assert.equal(
    parseCloudinaryDestroyOutcome({ ok: false, status: 503, bodyText: 'err' }).ok,
    false
  );
  assert.equal(
    parseCloudinaryDestroyOutcome({ ok: true, status: 200, bodyText: '{"result":"error"}' }).ok,
    false
  );
  assert.equal(computeCleanupRetryDelayMs(1), 60_000);
  assert.equal(computeCleanupRetryDelayMs(2), 120_000);
  assert.equal(computeCleanupRetryDelayMs(12), 3_600_000);
});

test('buildPreparedReelUploadConfig returns signatureExpiresAt and expiry helper enforces TTL', () => {
  const cloudEnv = {
    CLOUDINARY_CLOUD_NAME: 'imi_demo_cloud',
    CLOUDINARY_API_KEY: '123456789',
    CLOUDINARY_API_SECRET: 'super_secret_key',
  };
  const nowSec = 1700000000;
  const prepared = buildPreparedReelUploadConfig({
    uid: 'userA',
    reelId: 'reel123456',
    env: cloudEnv,
    nowSeconds: nowSec,
  });
  assert.equal(prepared?.signatureExpiresAt, nowSec + CLOUDINARY_SIGNATURE_TTL_SECONDS);
  assert.equal(prepared?.uploadParams?.signatureExpiresAt, nowSec + CLOUDINARY_SIGNATURE_TTL_SECONDS);

  assert.equal(
    isCloudinarySignatureExpired({ signatureExpiresAtSeconds: nowSec + 60, nowSeconds: nowSec }),
    false
  );
  assert.equal(
    isCloudinarySignatureExpired({ signatureExpiresAtSeconds: nowSec - 1, nowSeconds: nowSec }),
    true
  );
  assert.equal(
    isCloudinarySignatureExpired({ preparedTimestampSeconds: nowSec - 3700, nowSeconds: nowSec }),
    true
  );
  assert.equal(
    isCloudinarySignatureExpired({ preparedTimestampSeconds: nowSec - 300, nowSeconds: nowSec }),
    false
  );
  assert.equal(isCloudinarySignatureExpired({ nowSeconds: nowSec }), false);
});

test('error classification, retry policy, and bounded exponential backoff behave deterministically', () => {
  assert.equal(classifyReelUploadErrorCode(401), 'unauthenticated');
  assert.equal(classifyReelUploadErrorCode(403), 'permission_denied');
  assert.equal(classifyReelUploadErrorCode(402), 'quota_exceeded');
  assert.equal(classifyReelUploadErrorCode(420), 'quota_exceeded');
  assert.equal(classifyReelUploadErrorCode(429), 'quota_exceeded');
  assert.equal(classifyReelUploadErrorCode(413), 'file_too_large');
  assert.equal(classifyReelUploadErrorCode(400), 'invalid_media');
  assert.equal(classifyReelUploadErrorCode(503), 'cloudinary_unavailable');
  assert.equal(classifyReelUploadErrorCode(408), 'timeout');
  assert.equal(classifyReelUploadErrorCode(504), 'timeout');
  assert.equal(classifyReelUploadErrorCode(502), 'provider_error');

  for (const status of [408, 500, 502, 503, 504]) {
    assert.equal(shouldRetryReelUploadStatus(status), true, `Expected retry for ${status}`);
  }
  for (const status of [400, 401, 402, 403, 404, 409, 413, 420, 429]) {
    assert.equal(shouldRetryReelUploadStatus(status), false, `Expected no retry for ${status}`);
  }

  assert.equal(computeUploadRetryDelayMs(1, 0), 800);
  assert.equal(computeUploadRetryDelayMs(2, 0), 1600);
  assert.equal(computeUploadRetryDelayMs(3, 0), 3200);
  assert.equal(computeUploadRetryDelayMs(1, 1), 1000);
  assert.equal(computeUploadRetryDelayMs(6, 1), 10_000);
});

test('verifyCloudinaryVideoHeaders validates MIME type, size bounds, missing assets, and transient failures', () => {
  assert.deepEqual(
    verifyCloudinaryVideoHeaders({
      ok: true,
      status: 200,
      contentType: 'video/mp4; charset=binary',
      contentLength: '123456',
    }),
    { ok: true, contentType: 'video/mp4', sizeBytes: 123456 }
  );

  const nonVideo = verifyCloudinaryVideoHeaders({
    ok: true,
    status: 200,
    contentType: 'text/html',
    contentLength: '512',
  });
  assert.equal(nonVideo.ok, false);
  assert.equal(nonVideo.retryable, false);
  assert.equal(nonVideo.code, 'failed-precondition');

  const tooLarge = verifyCloudinaryVideoHeaders({
    ok: true,
    status: 200,
    contentType: 'video/mp4',
    contentLength: String(MAX_REEL_UPLOAD_BYTES + 1),
  });
  assert.equal(tooLarge.ok, false);
  assert.equal(tooLarge.retryable, false);
  assert.equal(tooLarge.code, 'failed-precondition');

  const missing404 = verifyCloudinaryVideoHeaders({ ok: false, status: 404 });
  assert.equal(missing404.ok, false);
  assert.equal(missing404.retryable, false);
  assert.equal(missing404.code, 'not-found');

  const missing410 = verifyCloudinaryVideoHeaders({ ok: false, status: 410 });
  assert.equal(missing410.ok, false);
  assert.equal(missing410.code, 'not-found');

  const transient503 = verifyCloudinaryVideoHeaders({ ok: false, status: 503 });
  assert.equal(transient503.ok, false);
  assert.equal(transient503.retryable, true);
  assert.equal(transient503.code, 'unavailable');
});

test('Phase 2.2 chunk size constants, Content-Range header, and X-Unique-Upload-Id validation', () => {
  assert.ok(CLOUDINARY_CHUNK_BYTES >= CLOUDINARY_MIN_CHUNK_BYTES);
  assert.equal(CLOUDINARY_CHUNK_BYTES, 6 * 1024 * 1024);

  assert.equal(buildContentRangeHeader(0, 6291455, 14000000), 'bytes 0-6291455/14000000');
  assert.equal(buildContentRangeHeader(6291456, 12582911, 14000000), 'bytes 6291456-12582911/14000000');
  // Clamps end byte safely to totalBytes - 1 and negative start to 0
  assert.equal(buildContentRangeHeader(-50, 99999999, 1000), 'bytes 0-999/1000');

  assert.equal(isValidUniqueUploadId('up_1234567890abcdef'), true);
  assert.equal(isValidUniqueUploadId('short'), false);
  assert.equal(isValidUniqueUploadId('bad id with spaces'), false);
  assert.equal(isValidUniqueUploadId('../traversal/id'), false);
  assert.equal(isValidUniqueUploadId(null), false);
});

test('Phase 2.2 validateCloudinaryUploadResponse rejects intermediate chunk responses and spoofed payloads', () => {
  const valid = validateCloudinaryUploadResponse(
    {
      secure_url: 'https://res.cloudinary.com/imi_demo_cloud/video/upload/v1/imi_reels/userA/reel123.mp4',
      resource_type: 'video',
      public_id: 'imi_reels/userA/reel123',
      bytes: 4_500_000,
    },
    { expectedPublicId: 'reel123', expectedFolder: 'imi_reels/userA' }
  );
  assert.equal(valid.ok, true);
  assert.equal(valid.publicId, 'imi_reels/userA/reel123');
  assert.equal(valid.bytes, 4_500_000);

  // Intermediate chunk 200 OK without secure_url must NOT be treated as completed
  assert.deepEqual(
    validateCloudinaryUploadResponse({ done: false, bytes: 6_291_456 }, { expectedPublicId: 'reel123' }),
    { ok: false, reason: 'incomplete_chunk_upload' }
  );

  // Untrusted host or HTTP scheme
  assert.equal(
    validateCloudinaryUploadResponse({
      secure_url: 'https://evil.example.com/imi_reels/userA/reel123.mp4',
      resource_type: 'video',
    }).reason,
    'untrusted_host'
  );
  assert.equal(
    validateCloudinaryUploadResponse({
      secure_url: 'http://res.cloudinary.com/imi_demo_cloud/video/upload/v1/r.mp4',
      resource_type: 'video',
    }).reason,
    'untrusted_host'
  );

  // Wrong resource_type
  assert.equal(
    validateCloudinaryUploadResponse({
      secure_url: 'https://res.cloudinary.com/imi_demo_cloud/image/upload/v1/r.jpg',
      resource_type: 'image',
    }).reason,
    'wrong_resource_type'
  );

  // public_id mismatch
  assert.equal(
    validateCloudinaryUploadResponse(
      {
        secure_url: 'https://res.cloudinary.com/imi_demo_cloud/video/upload/v1/imi_reels/userB/other.mp4',
        resource_type: 'video',
        public_id: 'imi_reels/userB/other',
      },
      { expectedPublicId: 'reel123', expectedFolder: 'imi_reels/userA' }
    ).reason,
    'public_id_mismatch'
  );

  // Invalid byte size (over max or zero)
  assert.equal(
    validateCloudinaryUploadResponse({
      secure_url: 'https://res.cloudinary.com/imi_demo_cloud/video/upload/v1/r.mp4',
      resource_type: 'video',
      bytes: MAX_REEL_UPLOAD_BYTES + 1,
    }).reason,
    'invalid_byte_size'
  );
  assert.equal(
    validateCloudinaryUploadResponse({
      secure_url: 'https://res.cloudinary.com/imi_demo_cloud/video/upload/v1/r.mp4',
      resource_type: 'video',
      bytes: 0,
    }).reason,
    'invalid_byte_size'
  );
});

test('Phase 2.2 canRePrepareReelDraft enforces strict owner, status, and storagePath invariants', () => {
  assert.equal(
    canRePrepareReelDraft({
      existingOwnerUid: 'userA',
      requestUid: 'userA',
      existingStatus: 'uploading',
      existingStoragePath: 'reels/userA/reel1/video.mp4',
      expectedStoragePath: 'reels/userA/reel1/video.mp4',
    }),
    true
  );

  // Wrong owner
  assert.equal(
    canRePrepareReelDraft({
      existingOwnerUid: 'userA',
      requestUid: 'userB',
      existingStatus: 'uploading',
      existingStoragePath: 'reels/userA/reel1/video.mp4',
      expectedStoragePath: 'reels/userA/reel1/video.mp4',
    }),
    false
  );

  // Already submitted/approved/rejected
  for (const status of ['pending', 'approved', 'rejected']) {
    assert.equal(
      canRePrepareReelDraft({
        existingOwnerUid: 'userA',
        requestUid: 'userA',
        existingStatus: status,
        existingStoragePath: 'reels/userA/reel1/video.mp4',
        expectedStoragePath: 'reels/userA/reel1/video.mp4',
      }),
      false
    );
  }

  // Storage path mismatch
  assert.equal(
    canRePrepareReelDraft({
      existingOwnerUid: 'userA',
      requestUid: 'userA',
      existingStatus: 'uploading',
      existingStoragePath: 'reels/userA/reel1/video.mp4',
      expectedStoragePath: 'reels/userA/reel2/video.mp4',
    }),
    false
  );

  // Empty requestUid
  assert.equal(
    canRePrepareReelDraft({
      existingOwnerUid: 'userA',
      requestUid: '',
      existingStatus: 'uploading',
      existingStoragePath: 'reels/userA/reel1/video.mp4',
      expectedStoragePath: 'reels/userA/reel1/video.mp4',
    }),
    false
  );

  // Phase 2.3: cancelled/deleting/deleted/published publicationStates cannot be re-prepared
  for (const pubState of ['PUBLISHED', 'CANCELLED', 'DELETING', 'DELETE_FAILED', 'DELETED']) {
    assert.equal(
      canRePrepareReelDraft({
        existingOwnerUid: 'userA',
        requestUid: 'userA',
        existingStatus: 'uploading',
        existingPublicationState: pubState,
        existingStoragePath: 'reels/userA/reel1/video.mp4',
        expectedStoragePath: 'reels/userA/reel1/video.mp4',
      }),
      false,
      `Expected rejection for publicationState=${pubState}`
    );
  }
});

test('Phase 2.3 publication state machine covers all 13 states and forbids resurrection or skipping upload', () => {
  assert.equal(REEL_PUBLICATION_STATES.length, 13);
  assert.equal(canTransitionPublicationState('DRAFT', 'UPLOADING'), true);
  assert.equal(canTransitionPublicationState('UPLOADING', 'UPLOADED'), true);
  assert.equal(canTransitionPublicationState('UPLOADED', 'PROCESSING'), true);
  assert.equal(canTransitionPublicationState('PROCESSING', 'VERIFYING'), true);
  assert.equal(canTransitionPublicationState('VERIFYING', 'READY_TO_PUBLISH'), true);
  assert.equal(canTransitionPublicationState('READY_TO_PUBLISH', 'PUBLISHING'), true);
  assert.equal(canTransitionPublicationState('PUBLISHING', 'PUBLISHED'), true);
  assert.equal(canTransitionPublicationState('PUBLISHED', 'DELETING'), true);
  assert.equal(canTransitionPublicationState('DELETING', 'DELETE_FAILED'), true);
  assert.equal(canTransitionPublicationState('DELETE_FAILED', 'DELETED'), true);

  // Forbidden transitions (PUB-02, DEL-07, PUB-16)
  assert.equal(canTransitionPublicationState('DRAFT', 'PUBLISHED'), false);
  assert.equal(canTransitionPublicationState('UPLOADING', 'PUBLISHED'), false);
  assert.equal(canTransitionPublicationState('UPLOADED', 'PUBLISHED'), false);
  assert.equal(canTransitionPublicationState('CANCELLED', 'PUBLISHED'), false);
  assert.equal(canTransitionPublicationState('CANCELLED', 'PUBLISHING'), false);
  assert.equal(canTransitionPublicationState('DELETED', 'PUBLISHED'), false);
  assert.equal(canTransitionPublicationState('DELETED', 'DELETING'), false);
  assert.equal(canTransitionPublicationState('DELETE_FAILED', 'PUBLISHED'), false);
});

test('Phase 2.3 visibility, legacy mapping, hashtags, metadata, and safe thumbnail derivation', () => {
  assert.equal(mapLegacyStatusToPublicationState('approved'), 'PUBLISHED');
  assert.equal(mapLegacyStatusToPublicationState('pending'), 'PUBLISHING');
  assert.equal(mapLegacyStatusToPublicationState('uploading'), 'UPLOADING');
  assert.equal(mapLegacyStatusToPublicationState('rejected'), 'PUBLISH_FAILED');
  assert.equal(mapLegacyStatusToPublicationState('approved', 'DELETING'), 'DELETING');

  // Legacy approved docs stay publicly visible (SYNC-04)
  assert.equal(isPubliclyVisibleReel({ status: 'approved' }), true);
  assert.equal(isPubliclyVisibleReel({ status: 'approved', publicationState: 'PUBLISHED' }), true);

  // Drafts, cancelled, and deleted states NEVER leak publicly (PUB-13, DEL-07)
  for (const hidden of ['DRAFT', 'UPLOADING', 'UPLOADED', 'PROCESSING', 'VERIFYING', 'READY_TO_PUBLISH', 'PUBLISH_FAILED', 'CANCELLED', 'DELETING', 'DELETE_FAILED', 'DELETED']) {
    assert.equal(isPubliclyVisibleReel({ status: 'approved', publicationState: hidden }), false);
  }
  assert.equal(isPubliclyVisibleReel({ status: 'pending' }), false);
  assert.equal(isPubliclyVisibleReel({ status: 'uploading' }), false);

  // Thumbnail URL preserves orientation with c_limit and handles non-Cloudinary gracefully (PUB-14, PUB-15)
  assert.equal(
    buildCloudinaryThumbnailUrl('https://res.cloudinary.com/demo/video/upload/v123/imi_reels/u1/reel1.mp4'),
    'https://res.cloudinary.com/demo/video/upload/so_0,w_540,c_limit,f_jpg,q_auto/v123/imi_reels/u1/reel1.jpg'
  );
  assert.equal(buildCloudinaryThumbnailUrl('https://example.com/video.mp4'), null);
  assert.equal(buildCloudinaryThumbnailUrl('http://res.cloudinary.com/demo/video/upload/v1/a.mp4'), null);
  assert.equal(buildCloudinaryThumbnailUrl('imi://firestore/reels/legacy1'), null);

  assert.deepEqual(extractHashtags('Hello #IMI #البرمجة #imi #code_2026'), ['#imi', '#البرمجة', '#code_2026']);
  assert.deepEqual(
    sanitizeOptionalMediaMetadata({ duration: 15200, width: 720, height: 1280, codec: 'video/avc', visibility: 'friends' }),
    { duration: 15200, width: 720, height: 1280, codec: 'video/avc', visibility: 'friends' }
  );
  assert.deepEqual(
    sanitizeOptionalMediaMetadata({ duration: -5, width: 999999, codec: 'bad codec!', visibility: 'hacked' }),
    { duration: null, width: 4096, height: null, codec: null, visibility: 'public' }
  );
});

test('Phase 2.3 delete target ownership validation, reconciliation anomalies, and orphan asset safety', () => {
  const validDel = validateReelDeleteTarget({
    ownerUid: 'userA',
    reelId: 'reel123456',
    publicId: 'imi_reels/userA/reel123456',
    storagePath: 'reels/userA/reel123456/video.mp4',
  });
  assert.deepEqual(validDel, {
    ok: true,
    publicId: 'imi_reels/userA/reel123456',
    deleteRequestId: 'del_reel123456',
  });

  // Cross-owner publicId / storagePath / traversal rejected (DEL-02)
  assert.equal(
    validateReelDeleteTarget({ ownerUid: 'userA', reelId: 'reel123456', publicId: 'imi_reels/userB/reel123456' }).ok,
    false
  );
  assert.equal(
    validateReelDeleteTarget({ ownerUid: 'userA', reelId: 'reel123456', storagePath: 'reels/userB/reel123456/video.mp4' }).ok,
    false
  );
  assert.equal(
    validateReelDeleteTarget({ ownerUid: 'userA', reelId: 'reel123456', storagePath: 'reels/userA/../userB/video.mp4' }).ok,
    false
  );

  // All 6 reconciliation anomalies
  const now = 1_700_000_000_000;
  assert.equal(
    classifyReconciliationAnomaly({ cloudinaryExists: true, firestoreExists: true, firestoreStatus: 'approved', publicationState: 'PUBLISHED' }).anomaly,
    'MATCHED_VALID'
  );
  assert.equal(
    classifyReconciliationAnomaly({ cloudinaryExists: false, firestoreExists: true, firestoreStatus: 'approved', publicationState: 'PUBLISHED' }).anomaly,
    'BROKEN_DOCUMENT'
  );
  assert.equal(
    classifyReconciliationAnomaly({ cloudinaryExists: true, firestoreExists: true, firestoreStatus: 'deleted', publicationState: 'DELETE_FAILED' }).anomaly,
    'DANGLING_DELETED_ASSET'
  );
  assert.equal(
    classifyReconciliationAnomaly({ cloudinaryExists: true, firestoreExists: true, firestoreStatus: 'pending', publicationState: 'PUBLISHING' }).anomaly,
    'AWAITING_PUBLISH_CONFIRMATION'
  );
  assert.equal(
    classifyReconciliationAnomaly({ cloudinaryExists: false, firestoreExists: true, firestoreStatus: 'uploading', publicationState: 'DRAFT' }).anomaly,
    'INCOMPLETE_DRAFT'
  );
  const youngOrphan = classifyReconciliationAnomaly({
    cloudinaryExists: true,
    firestoreExists: false,
    updatedAtMs: now - 1000,
    nowMs: now,
  });
  assert.equal(youngOrphan.anomaly, 'ORPHAN_ASSET_CANDIDATE');
  assert.equal(youngOrphan.safeToDeleteAsset, false);

  const oldOrphan = classifyReconciliationAnomaly({
    cloudinaryExists: true,
    firestoreExists: false,
    updatedAtMs: now - DEFAULT_ORPHAN_GRACE_PERIOD_MS - 1000,
    nowMs: now,
  });
  assert.equal(oldOrphan.anomaly, 'ORPHAN_ASSET_CANDIDATE');
  assert.equal(oldOrphan.safeToDeleteAsset, true);

  // DEL-09: NEVER delete asset attached to published or active reel
  assert.equal(
    isSafeToDeleteOrphanAsset({
      hasPublishedReelDoc: true,
      matchesOwnerPrefix: true,
      hasValidAssetId: true,
      pastGracePeriod: true,
      lifecycleState: 'PUBLISHED',
    }),
    false
  );
  assert.equal(
    isSafeToDeleteOrphanAsset({
      hasPublishedReelDoc: false,
      matchesOwnerPrefix: false,
      hasValidAssetId: true,
      pastGracePeriod: true,
      lifecycleState: 'CANCELLED',
    }),
    false
  );
  assert.equal(
    isSafeToDeleteOrphanAsset({
      hasPublishedReelDoc: false,
      matchesOwnerPrefix: true,
      hasValidAssetId: true,
      pastGracePeriod: false,
      lifecycleState: 'DELETE_FAILED',
    }),
    true
  );
});

