import test from 'node:test';
import assert from 'node:assert/strict';
import {
  MAX_ACADEMY_P2P_VIEWERS,
  MAX_ACADEMY_REPLAY_BYTES,
  buildPreparedReplayUploadConfig,
  validateReplayVideoUrlForSubmission,
} from './academy-replay-upload.mjs';

const MOCK_ENV = {
  CLOUDINARY_CLOUD_NAME: 'imi-test-cloud',
  CLOUDINARY_API_KEY: '123456',
  CLOUDINARY_API_SECRET: 'super-secret-value',
};

test('returns null honestly when Cloudinary credentials are missing', () => {
  const cfg = buildPreparedReplayUploadConfig({ uid: 'teacherA', sessionId: 'sess01', env: {} });
  assert.equal(cfg, null);
});

test('builds deterministic SHA-1 signed upload params scoped to teacher UID and sessionId', () => {
  const cfg = buildPreparedReplayUploadConfig({
    uid: 'teacherA',
    sessionId: 'sess01',
    env: MOCK_ENV,
    nowSeconds: 1700000000,
  });
  assert.ok(cfg);
  assert.equal(cfg.provider, 'cloudinary');
  assert.equal(cfg.uploadParams.folder, 'imi_academy_replays/teacherA');
  assert.equal(cfg.uploadParams.publicId, 'replay_sess01');
  assert.equal(cfg.uploadParams.signature.length, 40);
  assert.equal(MAX_ACADEMY_P2P_VIEWERS, 6);
  assert.ok(MAX_ACADEMY_REPLAY_BYTES <= 100 * 1024 * 1024);
});

test('validates ownership and rejects HTTP, wrong UID, wrong session, or query strings', () => {
  const valid = validateReplayVideoUrlForSubmission({
    videoUrl: 'https://res.cloudinary.com/imi-test-cloud/video/upload/v170/imi_academy_replays/teacherA/replay_sess01.webm',
    uid: 'teacherA',
    sessionId: 'sess01',
    env: MOCK_ENV,
  });
  assert.equal(valid.ok, true);

  for (const bad of [
    'http://res.cloudinary.com/imi-test-cloud/video/upload/v1/imi_academy_replays/teacherA/replay_sess01.webm',
    'https://res.cloudinary.com/imi-test-cloud/video/upload/v1/imi_academy_replays/otherTeacher/replay_sess01.webm',
    'https://res.cloudinary.com/imi-test-cloud/video/upload/v1/imi_academy_replays/teacherA/replay_otherSess.webm',
    'https://res.cloudinary.com/imi-test-cloud/video/upload/v1/imi_academy_replays/teacherA/replay_sess01.webm?token=x',
    'https://evil.example/imi_academy_replays/teacherA/replay_sess01.webm',
  ]) {
    const res = validateReplayVideoUrlForSubmission({
      videoUrl: bad,
      uid: 'teacherA',
      sessionId: 'sess01',
      env: MOCK_ENV,
    });
    assert.equal(res.ok, false, `Should reject ${bad}`);
  }
});
