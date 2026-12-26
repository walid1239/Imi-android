import test from 'node:test';
import assert from 'node:assert/strict';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const e2eePath = path.resolve(__dirname, '../src/lib/e2ee.ts');

// Node 22 supports native TypeScript stripping for direct import in tests.
const e2ee = await import(e2eePath);

function hexToBytes(hex) {
  const clean = hex.replace(/\s+/g, '');
  const out = new Uint8Array(clean.length / 2);
  for (let i = 0; i < out.length; i += 1) {
    out[i] = parseInt(clean.slice(i * 2, i * 2 + 2), 16);
  }
  return out;
}

function bytesToHex(bytes) {
  return Array.from(bytes, b => b.toString(16).padStart(2, '0')).join('');
}

test('x25519 matches official RFC 7748 Section 6.1 test vector', () => {
  const scalar = hexToBytes('a546e36bf0527c9d3b16154b82465edd62144c0ac1fc5a18506a2244ba449ac4');
  const uCoord = hexToBytes('e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c');
  const expected = 'c3da55379de9c6908e94ea4df28d084f32eccf03491c71f754b4075577a28552';
  assert.equal(bytesToHex(e2ee.x25519(scalar, uCoord)), expected);
});

test('x25519 matches RFC 7748 Alice/Bob Diffie-Hellman agreement', () => {
  const alicePriv = hexToBytes('77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a');
  const bobPriv = hexToBytes('5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb');
  const alicePub = e2ee.publicFromPrivate(alicePriv);
  const bobPub = e2ee.publicFromPrivate(bobPriv);

  assert.equal(
    bytesToHex(alicePub),
    '8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a'
  );
  assert.equal(
    bytesToHex(bobPub),
    'de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f'
  );
  assert.equal(
    bytesToHex(e2ee.x25519(alicePriv, bobPub)),
    '4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742'
  );
  assert.equal(
    bytesToHex(e2ee.x25519(bobPriv, alicePub)),
    '4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742'
  );
});

test('pairwise v2 encrypt/decrypt round-trip matches Android wire format and rejects wrong context/tampering', async () => {
  const alice = e2ee.generateKeyPair();
  const bob = e2ee.generateKeyPair();
  const eve = e2ee.generateKeyPair();
  const chatId = 'direct_' + 'a'.repeat(64);
  const msg = 'مرحباً من تطبيق IMI — اختبار التشفير المشترك 🔒';

  const aliceAnnounce = e2ee.buildKeyAnnouncement(alice.publicKey);
  const bobAnnounce = e2ee.buildKeyAnnouncement(bob.publicKey);
  assert.equal(e2ee.isKeyAnnouncement(aliceAnnounce), true);
  assert.equal(e2ee.parseKeyAnnouncement(bobAnnounce), e2ee.encodeBase64Url(bob.publicKey));

  const ciphertext = await e2ee.encryptPairwise(
    alice.privateKey,
    e2ee.encodeBase64Url(bob.publicKey),
    msg,
    chatId
  );
  assert.ok(ciphertext.startsWith('imi:e2ee:v2:'));
  assert.equal(e2ee.isEncryptedMessage(ciphertext), true);

  // Recipient decrypts
  const bobPlain = await e2ee.decryptPairwise(
    bob.privateKey,
    e2ee.encodeBase64Url(alice.publicKey),
    ciphertext,
    chatId
  );
  assert.equal(bobPlain, msg);

  // Sender also decrypts sent history
  const alicePlain = await e2ee.decryptPairwise(
    alice.privateKey,
    e2ee.encodeBase64Url(bob.publicKey),
    ciphertext,
    chatId
  );
  assert.equal(alicePlain, msg);

  // Wrong contextId rejected by AAD
  const wrongCtx = await e2ee.decryptPairwise(
    bob.privateKey,
    e2ee.encodeBase64Url(alice.publicKey),
    ciphertext,
    'direct_' + 'b'.repeat(64)
  );
  assert.equal(wrongCtx, null);

  // Third party rejected
  const evePlain = await e2ee.decryptPairwise(
    eve.privateKey,
    e2ee.encodeBase64Url(alice.publicKey),
    ciphertext,
    chatId
  );
  assert.equal(evePlain, null);

  // Tampered ciphertext (flip a non-padding character in ciphertext/tag) rejected
  const midIdx = ciphertext.length - 5;
  const tampered = ciphertext.slice(0, midIdx) + (ciphertext[midIdx] === 'A' ? 'B' : 'A') + ciphertext.slice(midIdx + 1);
  const tamperedPlain = await e2ee.decryptPairwise(
    bob.privateKey,
    e2ee.encodeBase64Url(alice.publicKey),
    tampered,
    chatId
  );
  assert.equal(tamperedPlain, null);
});

test('computeSafetyNumber is symmetric and matches 60-digit 3x4 grouped format', async () => {
  const alice = e2ee.generateKeyPair();
  const bob = e2ee.generateKeyPair();
  const ab = await e2ee.computeSafetyNumber(alice.publicKey, bob.publicKey);
  const ba = await e2ee.computeSafetyNumber(bob.publicKey, alice.publicKey);
  assert.equal(ab, ba);
  assert.match(ab, /^\d{5}( \d{5}){3}\n\d{5}( \d{5}){3}\n\d{5}( \d{5}){3}$/);
});

test('group E2EE wraps per-member epoch keys and enforces groupId/epoch rotation isolation', async () => {
  const alice = e2ee.generateKeyPair();
  const bob = e2ee.generateKeyPair();
  const carol = e2ee.generateKeyPair();
  const alicePub = e2ee.encodeBase64Url(alice.publicKey);
  const bobPub = e2ee.encodeBase64Url(bob.publicKey);
  const groupId = 'group_study_2bac';

  const epoch1Key = e2ee.generateGroupKey();
  const wrapForBob = await e2ee.wrapGroupKeyForMember(alice.privateKey, bobPub, epoch1Key, groupId, 1);
  assert.equal(e2ee.isGroupKeyEnvelope(wrapForBob), true);
  assert.equal(e2ee.isGroupEncryptedMessage(wrapForBob), false);
  const unwrappedBob = await e2ee.unwrapGroupKeyFromMember(bob.privateKey, alicePub, wrapForBob, groupId);
  assert.equal(unwrappedBob?.epoch, 1);
  assert.deepEqual(unwrappedBob?.groupKey, epoch1Key);
  assert.equal(await e2ee.unwrapGroupKeyFromMember(carol.privateKey, alicePub, wrapForBob, groupId), null);

  const plaintext = 'رسالة جماعية مشفرة بالكامل 🔐';
  const ctEpoch1 = await e2ee.encryptGroupMessage(epoch1Key, groupId, 1, plaintext);
  assert.ok(ctEpoch1.startsWith('imi:e2ee:grp:v1:'));
  assert.equal(e2ee.isEncryptedMessage(ctEpoch1), true);
  assert.equal(e2ee.isGroupEncryptedMessage(ctEpoch1), true);
  assert.equal(e2ee.parseGroupMessageEpoch(ctEpoch1), 1);
  assert.equal(await e2ee.decryptGroupMessage(unwrappedBob.groupKey, groupId, 1, ctEpoch1), plaintext);
  assert.equal(await e2ee.decryptGroupMessage(unwrappedBob.groupKey, 'group_other', 1, ctEpoch1), null);
  assert.equal(await e2ee.decryptGroupMessage(unwrappedBob.groupKey, groupId, 2, ctEpoch1), null);

  const epoch2Key = e2ee.generateGroupKey();
  const ctEpoch2 = await e2ee.encryptGroupMessage(epoch2Key, groupId, 2, 'بعد إزالة عضو');
  assert.equal(await e2ee.decryptGroupMessage(epoch1Key, groupId, 1, ctEpoch2), null);
  assert.equal(await e2ee.decryptGroupMessage(epoch1Key, groupId, 2, ctEpoch2), null);
  assert.equal(await e2ee.decryptGroupMessage(epoch2Key, groupId, 2, ctEpoch2), 'بعد إزالة عضو');
});

