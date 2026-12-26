import { NextResponse } from 'next/server';

export const dynamic = 'force-dynamic';

export async function GET() {
  const firebaseConfigured = Boolean(
    process.env.NEXT_PUBLIC_FIREBASE_API_KEY &&
    process.env.NEXT_PUBLIC_FIREBASE_AUTH_DOMAIN &&
    process.env.NEXT_PUBLIC_FIREBASE_PROJECT_ID &&
    process.env.NEXT_PUBLIC_FIREBASE_STORAGE_BUCKET &&
    process.env.NEXT_PUBLIC_FIREBASE_MESSAGING_SENDER_ID &&
    process.env.NEXT_PUBLIC_FIREBASE_APP_ID
  );

  const cloudinaryConfigured = Boolean(
    process.env.CLOUDINARY_CLOUD_NAME?.trim() &&
    process.env.CLOUDINARY_API_KEY?.trim() &&
    process.env.CLOUDINARY_API_SECRET?.trim()
  );
  const contactsMatchConfigured = Boolean(process.env.CONTACTS_HMAC_SECRET?.trim());
  const turnUrls = (process.env.TURN_URLS ?? '')
    .split(',')
    .map(v => v.trim())
    .filter(v => v.startsWith('turn:') || v.startsWith('turns:'));
  const turnRelayConfigured = Boolean(
    turnUrls.length > 0 && (
      process.env.TURN_STATIC_SECRET?.trim() ||
      (process.env.TURN_USERNAME?.trim() && process.env.TURN_CREDENTIAL?.trim())
    )
  );
  const accountDeletionEnabled = process.env.IMI_ACCOUNT_DELETION_ENABLED === 'true';
  const allowStorageReels = process.env.IMI_ALLOW_FIREBASE_STORAGE_REELS === 'true';
  const reelsUploadAvailable = cloudinaryConfigured || allowStorageReels;
  const reelsUploadMode = cloudinaryConfigured
    ? 'cloudinary_signed'
    : allowStorageReels
      ? 'firebase_storage'
      : 'unavailable';

  return NextResponse.json({
    status: 'ok',
    service: 'imi-web',
    apiVersion: '2026.12-phase1',
    minAndroidVersionCode: 1,
    timestamp: new Date().toISOString(),
    firebase: { configured: firebaseConfigured, projectId: process.env.NEXT_PUBLIC_FIREBASE_PROJECT_ID ?? null },
    emailVerificationEnforced: true,
    phoneMatchingMode: contactsMatchConfigured ? 'server_hmac' : 'unconfigured',
    reelsUploadAvailable,
    reelsUploadMode,
    reelsLegacyChunksReadOnly: true,
    cloudinarySignatureTtlSeconds: 3600,
    cloudinaryConfigured,
    contactsMatchConfigured,
    turnRelayConfigured,
    accountDeletionEnabled,
    note: 'Boolean configuration flags only; run authenticated API probes and real-device WebRTC tests for end-to-end verification.',
  });
}
