export function hasDuplicateIds(value: unknown): boolean;
export function isAllowedOrigin(origin: string | null, requestOrigin: string): boolean;
export function parseRequestBody(raw: string, contentType: string, maxBytes?: number): Record<string, unknown>;
export function nextRateLimitWindow(
  windowStartedAtMs: number | undefined,
  count: number | undefined,
  nowMs: number,
  limit: number,
  windowMs?: number
): { allowed: boolean; windowStartedAtMs: number; count: number };
export function isVerifiedTeacherAccount(
  account: { customClaims?: Record<string, unknown> } | null | undefined,
  application: Record<string, unknown> | null | undefined,
  profile: Record<string, unknown> | null | undefined
): boolean;
export function readJsonRequest(request: Request, maxBytes?: number): Promise<Record<string, unknown>>;
