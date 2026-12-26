import { getFirestore } from "firebase-admin/firestore";

// Keep trigger registration and document reads on the same database as Android and the web.
// Local Firebase tests seed the default database only.
export const PROJECT_DATABASE_ID = "ai-studio-android-901f3ddd-f06d-43e7-b39d-9f445c177c8b";
export const DATABASE_ID: string = process.env.FIRESTORE_EMULATOR_HOST ? "(default)" : PROJECT_DATABASE_ID;

export function projectDb() {
  return DATABASE_ID === "(default)" ? getFirestore() : getFirestore(DATABASE_ID);
}
