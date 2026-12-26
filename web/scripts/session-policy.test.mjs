import test from 'node:test';
import assert from 'node:assert/strict';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const modulePath = path.resolve(__dirname, '../src/lib/auth/session-policy.mjs');

const {
  evaluateWebSessionUser,
  COUNTRIES_DIAL_CODES,
  normalizeDigitsPreservingPlus,
  combinePhoneWithDialCode,
  buildPhoneCandidatesE164,
  sha256Hex,
} = await import(modulePath);

test('evaluateWebSessionUser mirrors Android SessionGuard rules', () => {
  assert.deepEqual(evaluateWebSessionUser(null), {
    status: 'signed_out',
    uid: '',
    providerIds: [],
  });
  assert.deepEqual(
    evaluateWebSessionUser({ uid: 'u1', isAnonymous: true, emailVerified: false, providerData: [] }),
    { status: 'anonymous_rejected', uid: '', providerIds: [] }
  );
  assert.deepEqual(
    evaluateWebSessionUser({
      uid: 'u2',
      email: 'student@example.com',
      isAnonymous: false,
      emailVerified: false,
      providerData: [{ providerId: 'password' }],
    }),
    { status: 'email_verification_required', uid: 'u2', providerIds: ['password'] }
  );
  assert.deepEqual(
    evaluateWebSessionUser({
      uid: 'u3',
      isAnonymous: false,
      emailVerified: false,
      providerData: [{ providerId: 'google.com' }],
    }),
    { status: 'valid', uid: 'u3', providerIds: ['google.com'] }
  );
  assert.deepEqual(
    evaluateWebSessionUser({
      uid: 'u4',
      email: 'verified@example.com',
      isAnonymous: false,
      emailVerified: true,
      providerData: [{ providerId: 'password' }],
    }),
    { status: 'valid', uid: 'u4', providerIds: ['password'] }
  );
});

test('phone normalization, E.164 candidates, and SHA-256 align with Android phone matching', async () => {
  assert.ok(COUNTRIES_DIAL_CODES.length >= 40);
  assert.equal(normalizeDigitsPreservingPlus('٠٦١٢-٣٤٥٦٧٨'), '0612345678');
  assert.equal(combinePhoneWithDialCode('06 12 34 56 78', '+212'), '+212612345678');
  assert.equal(combinePhoneWithDialCode('+212612345678', '+212'), '+212612345678');
  const candidates = buildPhoneCandidatesE164('0612345678', '+212');
  assert.ok(candidates.includes('+212612345678'));
  const digest = await sha256Hex('+212612345678');
  assert.equal(digest.length, 64);
  assert.match(digest, /^[0-9a-f]{64}$/);
});

test('Moroccan trunk prefix yields one candidate without affecting other countries', () => {
  for (const input of ['0612345678', '+212 (0)6 12 34 56 78',
    '002120612345678', '2120612345678', '٠٦١٢٣٤٥٦٧٨']) {
    assert.equal(combinePhoneWithDialCode(input, '+212'), '+212612345678');
    assert.deepEqual(buildPhoneCandidatesE164(input, '+212'), ['+212612345678']);
  }
  assert.equal(combinePhoneWithDialCode('+390612345678'), '+390612345678');
});
