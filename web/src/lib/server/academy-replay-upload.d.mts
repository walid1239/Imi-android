export const MAX_ACADEMY_P2P_VIEWERS: number;
export const MAX_ACADEMY_REPLAY_BYTES: number;

export function isReplayUploadConfigured(
  env?: NodeJS.ProcessEnv | Record<string, string | undefined>,
): boolean;

export function buildPreparedReplayUploadConfig(params: {
  uid: string;
  sessionId: string;
  env?: NodeJS.ProcessEnv | Record<string, string | undefined>;
  nowSeconds?: number;
}): {
  provider: 'cloudinary';
  cloudName: string;
  maxBytes: number;
  uploadUrl: string;
  uploadParams: {
    provider: 'cloudinary';
    uploadUrl: string;
    apiKey: string;
    timestamp: number;
    folder: string;
    publicId: string;
    signature: string;
  };
} | null;

export function validateReplayVideoUrlForSubmission(params: {
  videoUrl: unknown;
  uid: string;
  sessionId: string;
  env?: NodeJS.ProcessEnv | Record<string, string | undefined>;
}):
  | { ok: true; mode: 'cloudinary'; videoUrl: string }
  | { ok: false; code: 'invalid-argument' | 'failed-precondition'; message: string };
