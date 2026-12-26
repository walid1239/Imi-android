/**
 * Cross-platform RFC 7748 X25519 + HKDF-SHA256 + AES-256-GCM end-to-end encryption module.
 * Wire-compatible with Android's ImiE2eeEngine.kt (`imi:e2ee:key:v1:`, `imi:e2ee:v1:`, `imi:e2ee:v2:`).
 *
 * Security note (honest scope):
 * - Provides interoperable X25519 pairwise encryption between Android and Web clients.
 * - Uses browser localStorage for identity key persistence (not hardware-backed Android Keystore).
 * - Does NOT yet implement an independently audited Signal Double Ratchet protocol.
 */

export const E2EE_KEY_PREFIX = 'imi:e2ee:key:v1:';
export const E2EE_MSG_PREFIX_V1 = 'imi:e2ee:v1:';
export const E2EE_MSG_PREFIX_V2 = 'imi:e2ee:v2:';
export const E2EE_GROUP_MSG_PREFIX = 'imi:e2ee:grp:v1:';
export const E2EE_GROUP_KEY_PREFIX = 'imi:e2ee:grpkey:v1:';

const GCM_IV_LEN = 12;
const GCM_TAG_BITS = 128;
const STORAGE_PREFIX = 'imi_e2ee_v1_';
const HKDF_SALT = 'IMI-E2EE-SALT-V1';

const ZERO = BigInt(0);
const ONE = BigInt(1);
const TWO = BigInt(2);
const EIGHT = BigInt(8);
const FF = BigInt(0xff);
const P = (ONE << BigInt(255)) - BigInt(19);
const A24 = BigInt(121665);
const BASE_POINT_U = new Uint8Array(32);
BASE_POINT_U[0] = 9;

export type E2eeKeyPair = {
  privateKey: Uint8Array;
  publicKey: Uint8Array;
};

const encoder = new TextEncoder();
const decoder = new TextDecoder('utf-8', { fatal: true });

function getSubtle(): SubtleCrypto {
  const subtle = globalThis.crypto?.subtle;
  if (!subtle) {
    throw new Error('Web Crypto API is unavailable in this environment.');
  }
  return subtle;
}

function toArrayBuffer(bytes: Uint8Array): ArrayBuffer {
  const copy = new Uint8Array(bytes.byteLength);
  copy.set(bytes);
  return copy.buffer;
}

function concatBytes(...chunks: Uint8Array[]): Uint8Array {
  const total = chunks.reduce((sum, item) => sum + item.byteLength, 0);
  const out = new Uint8Array(total);
  let offset = 0;
  for (const chunk of chunks) {
    out.set(chunk, offset);
    offset += chunk.byteLength;
  }
  return out;
}

export function encodeBase64Url(bytes: Uint8Array): string {
  let binary = '';
  for (let i = 0; i < bytes.byteLength; i += 1) {
    binary += String.fromCharCode(bytes[i]);
  }
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/g, '');
}

export function decodeBase64Url(value: string): Uint8Array {
  const clean = value.trim().replace(/-/g, '+').replace(/_/g, '/');
  if (!/^[A-Za-z0-9+/]*={0,2}$/.test(clean)) {
    throw new Error('Invalid base64url string.');
  }
  const padded = clean + '='.repeat((4 - (clean.length % 4)) % 4);
  const binary = atob(padded);
  const out = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i += 1) {
    out[i] = binary.charCodeAt(i);
  }
  return out;
}

function modP(value: bigint): bigint {
  const r = value % P;
  return r >= ZERO ? r : r + P;
}

function modPow(base: bigint, exp: bigint, mod: bigint): bigint {
  let result = ONE;
  let b = ((base % mod) + mod) % mod;
  let e = exp;
  while (e > ZERO) {
    if ((e & ONE) === ONE) {
      result = (result * b) % mod;
    }
    e >>= ONE;
    b = (b * b) % mod;
  }
  return result;
}

function clampScalar(scalar: Uint8Array): void {
  scalar[0] &= 248;
  scalar[31] &= 127;
  scalar[31] |= 64;
}

function decodeLittleEndian(bytes: Uint8Array): bigint {
  let acc = ZERO;
  for (let i = bytes.byteLength - 1; i >= 0; i -= 1) {
    acc = (acc << EIGHT) | BigInt(bytes[i]);
  }
  return acc;
}

function encodeLittleEndian(value: bigint): Uint8Array {
  let v = modP(value);
  const out = new Uint8Array(32);
  for (let i = 0; i < 32; i += 1) {
    out[i] = Number(v & FF);
    v >>= EIGHT;
  }
  return out;
}

/**
 * Exact RFC 7748 Section 5 X25519 scalar multiplication.
 */
export function x25519(k: Uint8Array, u: Uint8Array): Uint8Array {
  if (k.byteLength !== 32 || u.byteLength !== 32) {
    throw new Error('X25519 expects 32-byte keys.');
  }
  const clampedK = new Uint8Array(k);
  clampScalar(clampedK);

  const uCopy = new Uint8Array(u);
  uCopy[31] &= 0x7f;
  const x1 = modP(decodeLittleEndian(uCopy));

  let x2 = ONE;
  let z2 = ZERO;
  let x3 = x1;
  let z3 = ONE;
  let swap = 0;

  for (let t = 254; t >= 0; t -= 1) {
    const kt = (clampedK[t >>> 3] >>> (t & 7)) & 1;
    swap ^= kt;
    if (swap !== 0) {
      const tx = x2; x2 = x3; x3 = tx;
      const tz = z2; z2 = z3; z3 = tz;
    }
    swap = kt;

    const a = modP(x2 + z2);
    const aa = modP(a * a);
    const b = modP(x2 - z2);
    const bb = modP(b * b);
    const e = modP(aa - bb);
    const c = modP(x3 + z3);
    const d = modP(x3 - z3);
    const da = modP(d * a);
    const cb = modP(c * b);

    const daPlusCb = modP(da + cb);
    const daMinusCb = modP(da - cb);
    x3 = modP(daPlusCb * daPlusCb);
    z3 = modP(x1 * modP(daMinusCb * daMinusCb));
    x2 = modP(aa * bb);
    z2 = modP(e * modP(aa + modP(A24 * e)));
  }

  if (swap !== 0) {
    x2 = x3;
    z2 = z3;
  }

  const invZ2 = modPow(z2, P - TWO, P);
  return encodeLittleEndian(modP(x2 * invZ2));
}

export function generateKeyPair(): E2eeKeyPair {
  const priv = new Uint8Array(32);
  globalThis.crypto.getRandomValues(priv);
  clampScalar(priv);
  const pub = x25519(priv, BASE_POINT_U);
  return { privateKey: priv, publicKey: pub };
}

export function publicFromPrivate(privateKey: Uint8Array): Uint8Array {
  const clamped = new Uint8Array(privateKey.subarray(0, 32));
  clampScalar(clamped);
  return x25519(clamped, BASE_POINT_U);
}

export async function deriveAesKey(sharedSecret: Uint8Array, contextInfo: Uint8Array): Promise<Uint8Array> {
  let nonZero = 0;
  for (let i = 0; i < sharedSecret.byteLength; i += 1) {
    nonZero |= sharedSecret[i];
  }
  if (nonZero === 0) {
    throw new Error('Invalid low-order shared secret.');
  }
  const subtle = getSubtle();
  const saltKey = await subtle.importKey(
    'raw',
    toArrayBuffer(encoder.encode(HKDF_SALT)),
    { name: 'HMAC', hash: 'SHA-256' },
    false,
    ['sign']
  );
  const prk = new Uint8Array(await subtle.sign('HMAC', saltKey, toArrayBuffer(sharedSecret)));

  const prkKey = await subtle.importKey(
    'raw',
    toArrayBuffer(prk),
    { name: 'HMAC', hash: 'SHA-256' },
    false,
    ['sign']
  );
  const expandInput = concatBytes(contextInfo, new Uint8Array([0x01]));
  const okm = new Uint8Array(await subtle.sign('HMAC', prkKey, toArrayBuffer(expandInput)));
  return okm.subarray(0, 32);
}

export function pairwiseContextInfo(pubA: Uint8Array, pubB: Uint8Array, contextId = ''): Uint8Array {
  const b64A = encodeBase64Url(pubA);
  const b64B = encodeBase64Url(pubB);
  const [first, second] = b64A <= b64B ? [pubA, pubB] : [pubB, pubA];
  const base = concatBytes(encoder.encode('IMI-E2EE-V2'), first, second);
  const cleanCtx = contextId.trim();
  if (!cleanCtx) return base;
  return concatBytes(base, encoder.encode(`:ctx:${cleanCtx}`));
}

export async function encryptPairwise(
  myPrivateKey: Uint8Array,
  peerPubBase64: string,
  plaintext: string,
  contextId = ''
): Promise<string> {
  const peerPub = decodeBase64Url(peerPubBase64);
  if (peerPub.byteLength !== 32) {
    throw new Error('Invalid peer public key.');
  }
  const myPub = publicFromPrivate(myPrivateKey);
  const shared = x25519(myPrivateKey, peerPub);
  const info = pairwiseContextInfo(myPub, peerPub, contextId);
  const aesKeyBytes = await deriveAesKey(shared, info);

  const iv = new Uint8Array(GCM_IV_LEN);
  globalThis.crypto.getRandomValues(iv);
  const subtle = getSubtle();
  const key = await subtle.importKey('raw', toArrayBuffer(aesKeyBytes), { name: 'AES-GCM' }, false, ['encrypt']);
  const ciphertext = new Uint8Array(
    await subtle.encrypt(
      { name: 'AES-GCM', iv: toArrayBuffer(iv), additionalData: toArrayBuffer(info), tagLength: GCM_TAG_BITS },
      key,
      toArrayBuffer(encoder.encode(plaintext))
    )
  );
  return `${E2EE_MSG_PREFIX_V2}${encodeBase64Url(iv)}:${encodeBase64Url(ciphertext)}`;
}

export async function decryptPairwise(
  myPrivateKey: Uint8Array,
  peerPubBase64: string | null | undefined,
  payload: string,
  contextId = ''
): Promise<string | null> {
  const clean = payload.trim();
  if (!clean.startsWith(E2EE_MSG_PREFIX_V2) || !peerPubBase64?.trim()) return null;
  const parts = clean.slice(E2EE_MSG_PREFIX_V2.length).split(':');
  if (parts.length !== 2) return null;
  try {
    const peerPub = decodeBase64Url(peerPubBase64);
    const iv = decodeBase64Url(parts[0]);
    const ciphertext = decodeBase64Url(parts[1]);
    if (peerPub.byteLength !== 32 || iv.byteLength !== GCM_IV_LEN || ciphertext.byteLength < 16) return null;

    const myPub = publicFromPrivate(myPrivateKey);
    const shared = x25519(myPrivateKey, peerPub);
    const info = pairwiseContextInfo(myPub, peerPub, contextId);
    const aesKeyBytes = await deriveAesKey(shared, info);

    const subtle = getSubtle();
    const key = await subtle.importKey('raw', toArrayBuffer(aesKeyBytes), { name: 'AES-GCM' }, false, ['decrypt']);
    const plainBytes = new Uint8Array(
      await subtle.decrypt(
        { name: 'AES-GCM', iv: toArrayBuffer(iv), additionalData: toArrayBuffer(info), tagLength: GCM_TAG_BITS },
        key,
        toArrayBuffer(ciphertext)
      )
    );
    return decoder.decode(plainBytes);
  } catch {
    return null;
  }
}

export async function decryptV1(myPrivateKey: Uint8Array, payload: string): Promise<string | null> {
  const clean = payload.trim();
  if (!clean.startsWith(E2EE_MSG_PREFIX_V1)) return null;
  const parts = clean.slice(E2EE_MSG_PREFIX_V1.length).split(':');
  if (parts.length !== 3) return null;
  try {
    const ephPub = decodeBase64Url(parts[0]);
    const iv = decodeBase64Url(parts[1]);
    const ciphertext = decodeBase64Url(parts[2]);
    if (ephPub.byteLength !== 32 || iv.byteLength !== GCM_IV_LEN || ciphertext.byteLength < 16) return null;

    const myPub = publicFromPrivate(myPrivateKey);
    const shared = x25519(myPrivateKey, ephPub);
    const info = concatBytes(ephPub, myPub);
    const aesKeyBytes = await deriveAesKey(shared, info);

    const subtle = getSubtle();
    const key = await subtle.importKey('raw', toArrayBuffer(aesKeyBytes), { name: 'AES-GCM' }, false, ['decrypt']);
    const plainBytes = new Uint8Array(
      await subtle.decrypt(
        { name: 'AES-GCM', iv: toArrayBuffer(iv), additionalData: toArrayBuffer(info), tagLength: GCM_TAG_BITS },
        key,
        toArrayBuffer(ciphertext)
      )
    );
    return decoder.decode(plainBytes);
  } catch {
    return null;
  }
}

export async function decryptMessage(
  myPrivateKey: Uint8Array,
  payload: string,
  candidatePeerPubs: string[] = [],
  contextId = ''
): Promise<string | null> {
  const clean = payload.trim();
  if (clean.startsWith(E2EE_MSG_PREFIX_V2)) {
    const seen = new Set<string>();
    for (const candidate of candidatePeerPubs) {
      const trimmed = candidate.trim();
      if (!trimmed || seen.has(trimmed)) continue;
      seen.add(trimmed);
      const decrypted = await decryptPairwise(myPrivateKey, trimmed, clean, contextId);
      if (decrypted !== null) return decrypted;
    }
    return null;
  }
  if (clean.startsWith(E2EE_MSG_PREFIX_V1)) {
    return decryptV1(myPrivateKey, clean);
  }
  return null;
}

// ---- Group E2EE (Sender-Key / Epoch AES-256-GCM wrapped per-member via X25519) ----

export function generateGroupKey(): Uint8Array {
  const key = new Uint8Array(32);
  globalThis.crypto.getRandomValues(key);
  return key;
}

export async function wrapGroupKeyForMember(
  senderPrivateKey: Uint8Array,
  memberPubBase64: string,
  groupKey: Uint8Array,
  chatId: string,
  epoch: number
): Promise<string> {
  if (groupKey.byteLength !== 32) {
    throw new Error('Group key must be 32 bytes.');
  }
  if (!Number.isInteger(epoch) || epoch < 1) {
    throw new Error('Group key epoch must be >= 1.');
  }
  const wrapped = await encryptPairwise(
    senderPrivateKey,
    memberPubBase64,
    encodeBase64Url(groupKey),
    `grpkey:${chatId.trim()}:${epoch}`
  );
  return `${E2EE_GROUP_KEY_PREFIX}${epoch}:${wrapped}`;
}

export async function unwrapGroupKeyFromMember(
  myPrivateKey: Uint8Array,
  senderPubBase64: string,
  envelope: string,
  chatId: string
): Promise<{ epoch: number; groupKey: Uint8Array } | null> {
  const clean = envelope.trim();
  if (!clean.startsWith(E2EE_GROUP_KEY_PREFIX)) return null;
  const rest = clean.slice(E2EE_GROUP_KEY_PREFIX.length);
  const sep = rest.indexOf(':');
  if (sep <= 0) return null;
  const epoch = Number.parseInt(rest.slice(0, sep), 10);
  if (!Number.isInteger(epoch) || epoch < 1) return null;
  const wrapped = rest.slice(sep + 1);
  const keyB64 = await decryptPairwise(
    myPrivateKey,
    senderPubBase64,
    wrapped,
    `grpkey:${chatId.trim()}:${epoch}`
  );
  if (!keyB64) return null;
  try {
    const raw = decodeBase64Url(keyB64);
    return raw.byteLength === 32 ? { epoch, groupKey: raw } : null;
  } catch {
    return null;
  }
}

export async function encryptGroupMessage(
  groupKey: Uint8Array,
  chatId: string,
  epoch: number,
  plaintext: string
): Promise<string> {
  if (groupKey.byteLength !== 32) {
    throw new Error('Group key must be 32 bytes.');
  }
  if (!Number.isInteger(epoch) || epoch < 1) {
    throw new Error('Group key epoch must be >= 1.');
  }
  const aad = encoder.encode(`IMI-E2EE-GRP-V1:${chatId.trim()}:${epoch}`);
  const iv = new Uint8Array(GCM_IV_LEN);
  globalThis.crypto.getRandomValues(iv);
  const subtle = getSubtle();
  const key = await subtle.importKey('raw', toArrayBuffer(groupKey), { name: 'AES-GCM' }, false, ['encrypt']);
  const ciphertext = new Uint8Array(
    await subtle.encrypt(
      { name: 'AES-GCM', iv: toArrayBuffer(iv), additionalData: toArrayBuffer(aad), tagLength: GCM_TAG_BITS },
      key,
      toArrayBuffer(encoder.encode(plaintext))
    )
  );
  return `${E2EE_GROUP_MSG_PREFIX}${epoch}:${encodeBase64Url(iv)}:${encodeBase64Url(ciphertext)}`;
}

export async function decryptGroupMessage(
  groupKey: Uint8Array,
  chatId: string,
  expectedEpoch: number,
  payload: string
): Promise<string | null> {
  const clean = payload.trim();
  if (!clean.startsWith(E2EE_GROUP_MSG_PREFIX) || groupKey.byteLength !== 32 || expectedEpoch < 1) {
    return null;
  }
  const parts = clean.slice(E2EE_GROUP_MSG_PREFIX.length).split(':');
  if (parts.length !== 3) return null;
  const epoch = Number.parseInt(parts[0], 10);
  if (!Number.isInteger(epoch) || epoch !== expectedEpoch) return null;
  try {
    const iv = decodeBase64Url(parts[1]);
    const ciphertext = decodeBase64Url(parts[2]);
    if (iv.byteLength !== GCM_IV_LEN || ciphertext.byteLength < 16) return null;
    const aad = encoder.encode(`IMI-E2EE-GRP-V1:${chatId.trim()}:${epoch}`);
    const subtle = getSubtle();
    const key = await subtle.importKey('raw', toArrayBuffer(groupKey), { name: 'AES-GCM' }, false, ['decrypt']);
    const plainBytes = new Uint8Array(
      await subtle.decrypt(
        { name: 'AES-GCM', iv: toArrayBuffer(iv), additionalData: toArrayBuffer(aad), tagLength: GCM_TAG_BITS },
        key,
        toArrayBuffer(ciphertext)
      )
    );
    return decoder.decode(plainBytes);
  } catch {
    return null;
  }
}

export function parseGroupMessageEpoch(payload: string): number | null {
  const clean = payload.trim();
  if (!clean.startsWith(E2EE_GROUP_MSG_PREFIX)) return null;
  const rest = clean.slice(E2EE_GROUP_MSG_PREFIX.length);
  const first = rest.split(':', 1)[0];
  const epoch = Number.parseInt(first, 10);
  return Number.isInteger(epoch) && epoch >= 1 ? epoch : null;
}

export function isEncryptedMessage(text: string): boolean {
  const trimmed = text.trim();
  return (
    trimmed.startsWith(E2EE_MSG_PREFIX_V1) ||
    trimmed.startsWith(E2EE_MSG_PREFIX_V2) ||
    trimmed.startsWith(E2EE_GROUP_MSG_PREFIX)
  );
}

export function isGroupEncryptedMessage(text: string): boolean {
  return text.trim().startsWith(E2EE_GROUP_MSG_PREFIX);
}

export function isGroupKeyEnvelope(text: string): boolean {
  return text.trim().startsWith(E2EE_GROUP_KEY_PREFIX);
}

export function isKeyAnnouncement(text: string): boolean {
  return text.trim().startsWith(E2EE_KEY_PREFIX);
}

export function parseKeyAnnouncement(text: string): string | null {
  const clean = text.trim();
  if (!clean.startsWith(E2EE_KEY_PREFIX)) return null;
  const candidate = clean.slice(E2EE_KEY_PREFIX.length).trim();
  try {
    const decoded = decodeBase64Url(candidate);
    return decoded.byteLength === 32 ? candidate : null;
  } catch {
    return null;
  }
}

export async function computeSafetyNumber(keyA: Uint8Array, keyB: Uint8Array): Promise<string> {
  const b64A = encodeBase64Url(keyA);
  const b64B = encodeBase64Url(keyB);
  const [first, second] = b64A <= b64B ? [keyA, keyB] : [keyB, keyA];
  const digest = new Uint8Array(
    await getSubtle().digest('SHA-256', toArrayBuffer(concatBytes(encoder.encode('IMI-SAFETY-V1'), first, second)))
  );
  let digits = '';
  for (let i = 0; i < 12; i += 1) {
    const offset = (i * 2) % (digest.byteLength - 2);
    const chunk = ((digest[offset] << 8) | digest[offset + 1]) % 100000;
    digits += String(chunk).padStart(5, '0');
  }
  const groups = digits.match(/.{1,5}/g) ?? [];
  return [groups.slice(0, 4).join(' '), groups.slice(4, 8).join(' '), groups.slice(8, 12).join(' ')].join('\n');
}

const IDB_DB_NAME = 'imi_e2ee_keystore_db';
const IDB_STORE_NAME = 'wrap_keys';
const IDB_WRAP_KEY_ID = 'imi_master_wrap_v1';
const WRAPPED_PREFIX = 'idb1:';

export type WebKeyStorageMode = 'indexeddb-wrapped' | 'session-only' | 'legacy-raw';

export type LoadedWebIdentity = {
  pair: E2eeKeyPair;
  storageMode: WebKeyStorageMode;
};

function openWrapKeyDb(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    if (typeof indexedDB === 'undefined') {
      reject(new Error('IndexedDB unavailable'));
      return;
    }
    const req = indexedDB.open(IDB_DB_NAME, 1);
    req.onupgradeneeded = () => {
      const db = req.result;
      if (!db.objectStoreNames.contains(IDB_STORE_NAME)) {
        db.createObjectStore(IDB_STORE_NAME);
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error ?? new Error('Failed to open IndexedDB'));
  });
}

async function getOrCreateWrapCryptoKey(): Promise<CryptoKey> {
  const db = await openWrapKeyDb();
  try {
    const existing = await new Promise<CryptoKey | undefined>((resolve, reject) => {
      const tx = db.transaction(IDB_STORE_NAME, 'readonly');
      const req = tx.objectStore(IDB_STORE_NAME).get(IDB_WRAP_KEY_ID);
      req.onsuccess = () => resolve(req.result as CryptoKey | undefined);
      req.onerror = () => reject(req.error ?? new Error('Failed to read wrap key'));
    });
    if (existing) return existing;

    const generated = await getSubtle().generateKey(
      { name: 'AES-GCM', length: 256 },
      false, // Non-extractable wrapping key
      ['encrypt', 'decrypt']
    );
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(IDB_STORE_NAME, 'readwrite');
      const req = tx.objectStore(IDB_STORE_NAME).put(generated, IDB_WRAP_KEY_ID);
      req.onsuccess = () => resolve();
      req.onerror = () => reject(req.error ?? new Error('Failed to persist wrap key'));
    });
    return generated;
  } finally {
    db.close();
  }
}

async function wrapPrivateKeyForBrowser(privateKey: Uint8Array): Promise<string> {
  const wrapKey = await getOrCreateWrapCryptoKey();
  const iv = new Uint8Array(GCM_IV_LEN);
  globalThis.crypto.getRandomValues(iv);
  const ct = new Uint8Array(
    await getSubtle().encrypt(
      { name: 'AES-GCM', iv: toArrayBuffer(iv), tagLength: GCM_TAG_BITS },
      wrapKey,
      toArrayBuffer(privateKey)
    )
  );
  return `${WRAPPED_PREFIX}${encodeBase64Url(iv)}:${encodeBase64Url(ct)}`;
}

async function unwrapPrivateKeyFromBrowser(stored: string): Promise<Uint8Array | null> {
  if (!stored.startsWith(WRAPPED_PREFIX)) return null;
  const parts = stored.slice(WRAPPED_PREFIX.length).split(':');
  if (parts.length !== 2) return null;
  try {
    const wrapKey = await getOrCreateWrapCryptoKey();
    const iv = decodeBase64Url(parts[0]);
    const ct = decodeBase64Url(parts[1]);
    if (iv.byteLength !== GCM_IV_LEN || ct.byteLength < 16) return null;
    const raw = new Uint8Array(
      await getSubtle().decrypt(
        { name: 'AES-GCM', iv: toArrayBuffer(iv), tagLength: GCM_TAG_BITS },
        wrapKey,
        toArrayBuffer(ct)
      )
    );
    return raw.byteLength === 32 ? raw : null;
  } catch {
    return null;
  }
}

/**
 * Loads or generates the browser X25519 identity keypair, wrapping the private key with
 * a non-extractable AES-256-GCM CryptoKey stored in IndexedDB instead of raw localStorage.
 * Transparently migrates legacy raw localStorage entries when present.
 */
export async function loadOrCreateWebIdentityKeyPair(uid: string): Promise<LoadedWebIdentity | null> {
  if (typeof window === 'undefined') return null;
  const cleanUid = uid.trim() || 'default';
  const privKeyName = `${STORAGE_PREFIX}priv_${cleanUid}`;
  const pubKeyName = `${STORAGE_PREFIX}pub_${cleanUid}`;

  try {
    const storedPriv = window.localStorage.getItem(privKeyName);
    const storedPub = window.localStorage.getItem(pubKeyName);

    if (storedPriv && storedPub) {
      const pub = decodeBase64Url(storedPub);
      if (pub.byteLength === 32) {
        if (storedPriv.startsWith(WRAPPED_PREFIX)) {
          const unwrapped = await unwrapPrivateKeyFromBrowser(storedPriv);
          if (unwrapped) {
            return { pair: { privateKey: unwrapped, publicKey: pub }, storageMode: 'indexeddb-wrapped' };
          }
        } else {
          // Migrate legacy raw key into non-extractable IndexedDB-wrapped ciphertext
          const rawPriv = decodeBase64Url(storedPriv);
          if (rawPriv.byteLength === 32) {
            try {
              const wrapped = await wrapPrivateKeyForBrowser(rawPriv);
              window.localStorage.setItem(privKeyName, wrapped);
              return { pair: { privateKey: rawPriv, publicKey: pub }, storageMode: 'indexeddb-wrapped' };
            } catch {
              return { pair: { privateKey: rawPriv, publicKey: pub }, storageMode: 'legacy-raw' };
            }
          }
        }
      }
    }

    const generated = generateKeyPair();
    try {
      const wrapped = await wrapPrivateKeyForBrowser(generated.privateKey);
      window.localStorage.setItem(privKeyName, wrapped);
      window.localStorage.setItem(pubKeyName, encodeBase64Url(generated.publicKey));
      return { pair: generated, storageMode: 'indexeddb-wrapped' };
    } catch {
      // Do NOT fall back to writing raw private keys into localStorage.
      return { pair: generated, storageMode: 'session-only' };
    }
  } catch {
    return { pair: generateKeyPair(), storageMode: 'session-only' };
  }
}

export function getOrCreateWebIdentityKeyPair(uid: string): E2eeKeyPair | null {
  if (typeof window === 'undefined') return null;
  const cleanUid = uid.trim() || 'default';
  const privKeyName = `${STORAGE_PREFIX}priv_${cleanUid}`;
  const pubKeyName = `${STORAGE_PREFIX}pub_${cleanUid}`;
  try {
    const storedPriv = window.localStorage.getItem(privKeyName);
    const storedPub = window.localStorage.getItem(pubKeyName);
    if (storedPriv && !storedPriv.startsWith(WRAPPED_PREFIX) && storedPub) {
      const priv = decodeBase64Url(storedPriv);
      const pub = decodeBase64Url(storedPub);
      if (priv.byteLength === 32 && pub.byteLength === 32) {
        return { privateKey: priv, publicKey: pub };
      }
    }
    return generateKeyPair();
  } catch {
    return generateKeyPair();
  }
}

export function buildKeyAnnouncement(publicKey: Uint8Array): string {
  return E2EE_KEY_PREFIX + encodeBase64Url(publicKey);
}

const GROUP_KEY_STORAGE_PREFIX = 'imi_e2ee_grp_v1_';

export async function saveWebGroupKey(
  uid: string,
  chatId: string,
  epoch: number,
  groupKey: Uint8Array
): Promise<void> {
  if (typeof window === 'undefined' || groupKey.byteLength !== 32 || epoch < 1) return;
  const cleanUid = uid.trim() || 'default';
  const cleanChatId = chatId.trim();
  if (!cleanChatId) return;
  try {
    const wrapped = await wrapPrivateKeyForBrowser(groupKey);
    window.localStorage.setItem(`${GROUP_KEY_STORAGE_PREFIX}${cleanUid}_${cleanChatId}_${epoch}`, wrapped);
  } catch {
    // Do not store raw group keys in plaintext localStorage if IndexedDB wrapping is unavailable
  }
}

export async function loadWebGroupKey(
  uid: string,
  chatId: string,
  epoch: number
): Promise<Uint8Array | null> {
  if (typeof window === 'undefined' || epoch < 1) return null;
  const cleanUid = uid.trim() || 'default';
  const cleanChatId = chatId.trim();
  if (!cleanChatId) return null;
  try {
    const stored = window.localStorage.getItem(`${GROUP_KEY_STORAGE_PREFIX}${cleanUid}_${cleanChatId}_${epoch}`);
    if (!stored) return null;
    return await unwrapPrivateKeyFromBrowser(stored);
  } catch {
    return null;
  }
}
