#!/usr/bin/env node
/**
 * Non-destructive, idempotent migration script from legacy `phoneDirectory/{sha256}`
 * to server-only HMAC indexes (`contactDirectory/{uid}` and `contactHmacIndex/{phoneHmac}`).
 *
 * SECURITY NOTE:
 * Raw E.164 phone numbers CANNOT be reversed from legacy SHA-256 digests.
 * This script computes `phoneHmac = HMAC-SHA256(CONTACTS_HMAC_SECRET, legacySha256)`
 * which matches the exact algorithm used by `web/src/lib/server/imi-social-handlers.ts`.
 *
 * Usage:
 *   Dry-run (default, no writes):
 *     CONTACTS_HMAC_SECRET=... GOOGLE_APPLICATION_CREDENTIALS=... node scripts/migrate-phone-directory-hmac.cjs
 *   Apply writes:
 *     CONTACTS_HMAC_SECRET=... GOOGLE_APPLICATION_CREDENTIALS=... node scripts/migrate-phone-directory-hmac.cjs --apply
 */
'use strict';

const { createHmac } = require('node:crypto');
const admin = require('firebase-admin');

const APPLY = process.argv.includes('--apply');
const SECRET = (process.env.CONTACTS_HMAC_SECRET || '').trim();
const PROJECT_ID = process.env.FIREBASE_PROJECT_ID || 'imi-indroid';
const HEX64 = /^[a-f0-9]{64}$/;

if (!SECRET || SECRET.length < 16) {
  console.error('ERROR: CONTACTS_HMAC_SECRET must be set (minimum 16 chars) in environment only.');
  process.exit(1);
}

if (!admin.apps.length) {
  admin.initializeApp({ projectId: PROJECT_ID });
}

const db = admin.firestore();

async function main() {
  const snap = await db.collection('phoneDirectory').get();
  let scanned = 0;
  let eligible = 0;
  let skippedInvalid = 0;
  let migrated = 0;
  let conflicts = 0;

  for (const doc of snap.docs) {
    scanned += 1;
    const phoneHash = doc.id.trim().toLowerCase();
    const uid = typeof doc.get('uid') === 'string' ? doc.get('uid').trim() : '';
    const discoverable = doc.get('discoverable') !== false;

    if (!HEX64.test(phoneHash) || !uid) {
      skippedInvalid += 1;
      continue;
    }

    eligible += 1;
    const phoneHmac = createHmac('sha256', SECRET).update(phoneHash).digest('hex');
    const indexRef = db.doc(`contactHmacIndex/${phoneHmac}`);
    const contactRef = db.doc(`contactDirectory/${uid}`);
    const userRef = db.doc(`users/${uid}`);

    if (!APPLY) {
      continue;
    }

    await db.runTransaction(async tx => {
      const indexSnap = await tx.get(indexRef);
      if (indexSnap.exists && indexSnap.get('uid') !== uid) {
        conflicts += 1;
        return;
      }
      const now = admin.firestore.FieldValue.serverTimestamp();
      tx.set(indexRef, {
        uid,
        phoneHmac,
        discoverable,
        verified: false,
        verificationStatus: 'PHONE_LINKED',
        migratedFromLegacy: true,
        updatedAt: now,
      }, { merge: true });

      if (discoverable) {
        tx.set(contactRef, {
          uid,
          phoneHmac,
          updatedAt: now,
        }, { merge: true });
      } else {
        tx.delete(contactRef);
      }

      tx.set(userRef, {
        phoneVerificationStatus: 'PHONE_LINKED',
        updatedAt: now,
      }, { merge: true });
      migrated += 1;
    });
  }

  // Never log raw phone numbers, SHA-256 hashes, HMACs, or secrets.
  console.log(JSON.stringify({
    mode: APPLY ? 'apply' : 'dry-run',
    projectId: PROJECT_ID,
    scanned,
    eligible,
    skippedInvalid,
    migrated,
    conflicts,
  }, null, 2));
}

main().catch(err => {
  console.error('Migration failed:', err && err.code ? err.code : 'internal_error');
  process.exit(1);
});
