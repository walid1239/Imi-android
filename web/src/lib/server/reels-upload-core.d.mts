export function hasValidBearerHeaderFormat(
  authorization: string | null | undefined
): { ok: true; token: string } | { ok: false; message: string };

export function buildPreparedReelUploadConfig(params: {
  uid: string;
  reelId: string;
  env?: NodeJS.ProcessEnv | Record<string, string | undefined>;
  nowSeconds?: number;
}): {
  provider: 'cloudinary' | 'storage';
  cloudName: string;
  uploadUrl: string | null;
  uploadParams: Record<string, unknown> | null;
} | null;

export function validateReelVideoUrlForSubmission(params: {
  videoUrl: unknown;
  uid: string;
  reelId: string;
  expectedStoragePath: string;
  preparedProvider?: string | null;
  env?: NodeJS.ProcessEnv | Record<string, string | undefined>;
}):
  | { ok: true; mode: 'cloudinary' | 'storage'; videoUrl: string }
  | { ok: false; code: 'invalid-argument' | 'failed-precondition'; message: string };

export function buildPreparedVoiceUploadConfig(params: {
  uid: string;
  conversationId: string;
  voiceId: string;
  env?: NodeJS.ProcessEnv | Record<string, string | undefined>;
  nowSeconds?: number;
}): {
  provider: 'cloudinary';
  cloudName: string;
  uploadUrl: string;
  uploadParams: Record<string, unknown>;
} | null;

export function validateVoiceUrlForSubmission(params: {
  voiceUrl: unknown;
  uid: string;
  conversationId: string;
  voiceId: string;
  env?: NodeJS.ProcessEnv | Record<string, string | undefined>;
}):
  | { ok: true; mode: 'cloudinary'; voiceUrl: string }
  | { ok: false; code: 'invalid-argument' | 'failed-precondition'; message: string };
