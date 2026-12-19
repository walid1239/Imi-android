import {mediaRoot} from '@/lib/server/media-files';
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
  const reelsUploadAvailable = cloudinaryConfigured || process.env.IMI_ALLOW_FIREBASE_STORAGE_REELS === 'true';

  return NextResponse.json({
    status: 'ok',
    service: 'imi-web',
    timestamp: new Date().toISOString(),
    firebase: { configured: firebaseConfigured, projectId: process.env.NEXT_PUBLIC_FIREBASE_PROJECT_ID ?? null },
    localMedia:Boolean(mediaRoot()),
    reelsUploadAvailable: Boolean(mediaRoot()) || reelsUploadAvailable,
    note: 'This endpoint reports application configuration, not a verified Firebase production connectivity check.',
  });
}
