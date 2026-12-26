import type { App } from "firebase-admin/app";
import { getFirestore, type Firestore } from "firebase-admin/firestore";

export const APPROVED_FIREBASE_PROJECT_ID = "imi-indroid";
export const DEFAULT_FIRESTORE_DATABASE_ID = "ai-studio-android-901f3ddd-f06d-43e7-b39d-9f445c177c8b";

export function isUsingEmulators(projectId?: string): boolean {
  return process.env.IMI_USE_FIREBASE_EMULATORS === "true"
    && Boolean(process.env.FIREBASE_AUTH_EMULATOR_HOST && process.env.FIRESTORE_EMULATOR_HOST)
    && Boolean(projectId?.startsWith("demo-"));
}

export function serverFirestore(app: App): Firestore {
  if (isUsingEmulators(app.options.projectId)) {
    return getFirestore(app);
  }
  const databaseId = process.env.FIREBASE_DATABASE_ID?.trim() || DEFAULT_FIRESTORE_DATABASE_ID;
  if (!databaseId || databaseId === "(default)") {
    return getFirestore(app);
  }
  return getFirestore(app, databaseId);
}
