import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import ts from 'typescript';

// Load and transpile the pure TypeScript state machine without extra test dependencies
const tsPath = new URL('./academy-live-machine.ts', import.meta.url);
const jsSource = ts.transpileModule(fs.readFileSync(tsPath, 'utf8'), {
  compilerOptions: { module: ts.ModuleKind.ESNext, target: ts.ScriptTarget.ES2022 },
}).outputText;
const mod = await import(`data:text/javascript;base64,${Buffer.from(jsSource).toString('base64')}`);

const {
  transitionLiveWorkflow,
  deterministicReplayDocId,
  isEligibleReplayRecord,
  isConsentExpired,
  computeConsentExpiryMillis,
} = mod;

test('live workflow transitions cover full state machine and reject illegal jumps', () => {
  assert.equal(transitionLiveWorkflow('idle', 'tapPlus'), 'check_page');
  assert.equal(transitionLiveWorkflow('check_page', 'missing'), 'create_page');
  assert.equal(transitionLiveWorkflow('check_page', 'exists'), 'check_teacher');
  assert.equal(transitionLiveWorkflow('create_page', 'validSubmit'), 'check_teacher');
  assert.equal(transitionLiveWorkflow('check_teacher', 'unverified'), 'waiting');
  assert.equal(transitionLiveWorkflow('check_teacher', 'verified'), 'prepare');
  assert.equal(transitionLiveWorkflow('waiting', 'verified'), 'prepare');
  assert.equal(transitionLiveWorkflow('prepare', 'validStart'), 'connecting');
  assert.equal(transitionLiveWorkflow('connecting', 'failed'), 'prepare');
  assert.equal(transitionLiveWorkflow('connecting', 'connected'), 'live');
  assert.equal(transitionLiveWorkflow('live', 'end'), 'finalizing');
  assert.equal(transitionLiveWorkflow('live', 'disconnected'), 'finalizing');
  assert.equal(transitionLiveWorkflow('finalizing', 'noRecording'), 'ended');
  assert.equal(transitionLiveWorkflow('finalizing', 'recordingReady'), 'awaiting_consent');

  // Consent branches: dismiss keeps private, approve saves, decline/expired discards, save_failed retries
  assert.equal(transitionLiveWorkflow('awaiting_consent', 'dismiss'), 'awaiting_consent');
  assert.equal(transitionLiveWorkflow('awaiting_consent', 'approve'), 'saving');
  assert.equal(transitionLiveWorkflow('awaiting_consent', 'decline'), 'discarding');
  assert.equal(transitionLiveWorkflow('awaiting_consent', 'expired'), 'discarding');
  assert.equal(transitionLiveWorkflow('saving', 'failure'), 'save_failed');
  assert.equal(transitionLiveWorkflow('save_failed', 'retry'), 'saving');
  assert.equal(transitionLiveWorkflow('save_failed', 'cancel'), 'discarding');
  assert.equal(transitionLiveWorkflow('saving', 'success'), 'published');
  assert.equal(transitionLiveWorkflow('discarding', 'deleted'), 'ended');

  // Illegal shortcuts must return null
  assert.equal(transitionLiveWorkflow('waiting', 'validStart'), null);
  assert.equal(transitionLiveWorkflow('idle', 'connected'), null);
  assert.equal(transitionLiveWorkflow('published', 'approve'), null);
  assert.equal(transitionLiveWorkflow('ended', 'connected'), null);
});

test('deterministicReplayDocId prevents duplicate replays on double-approve', () => {
  assert.equal(deterministicReplayDocId('sess_123'), 'replay_sess_123');
  assert.equal(deterministicReplayDocId('sess_123'), deterministicReplayDocId('sess_123'));
});

test('isEligibleReplayRecord rejects origin upload, non-owner, unended, unapproved, and non-HTTPS', () => {
  const valid = {
    origin: 'live_replay',
    published: true,
    state: 'saved',
    liveSessionId: 'sess_1',
    ownerUid: 'teacher_1',
    sessionTeacherUid: 'teacher_1',
    sessionEnded: true,
    consentDecision: 'approved',
    assetReady: true,
    mediaUrl: 'https://cdn.example.org/replays/sess_1.mp4',
  };
  assert.equal(isEligibleReplayRecord(valid), true);
  assert.equal(isEligibleReplayRecord({ ...valid, origin: 'upload' }), false);
  assert.equal(isEligibleReplayRecord({ ...valid, ownerUid: 'attacker' }), false);
  assert.equal(isEligibleReplayRecord({ ...valid, sessionEnded: false }), false);
  assert.equal(isEligibleReplayRecord({ ...valid, consentDecision: 'pending' }), false);
  assert.equal(isEligibleReplayRecord({ ...valid, assetReady: false }), false);
  assert.equal(isEligibleReplayRecord({ ...valid, published: false }), false);
  assert.equal(isEligibleReplayRecord({ ...valid, state: 'draft' }), false);
  assert.equal(isEligibleReplayRecord({ ...valid, mediaUrl: 'http://insecure.example/v.mp4' }), false);
});

test('consent expiry helper enforces 24h default window', () => {
  const t0 = 1_700_000_000_000;
  const expires = computeConsentExpiryMillis(t0, '24');
  assert.equal(expires - t0, 24 * 60 * 60 * 1000);
  assert.equal(isConsentExpired(expires, t0 + 1000), false);
  assert.equal(isConsentExpired(expires, expires), true);
  assert.equal(isConsentExpired(expires, expires + 10), true);
});
