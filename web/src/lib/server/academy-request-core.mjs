import { isJsonContentType, readBoundedRequestText } from "./request-security-core.mjs";

export function hasDuplicateIds(value) {
  return Array.isArray(value) && new Set(value).size !== value.length;
}

export function isAllowedOrigin(origin, requestOrigin) {
  return !origin || origin === requestOrigin;
}

export function parseRequestBody(raw, contentType, maxBytes = 8192) {
  if (!isJsonContentType(contentType)) {
    throw new Error("CONTENT_TYPE_REJECTED");
  }
  if (typeof raw !== "string" || new TextEncoder().encode(raw).byteLength > maxBytes) {
    throw new Error("BODY_TOO_LARGE");
  }
  let value;
  try { value = JSON.parse(raw); } catch { throw new Error("INVALID_JSON_BODY"); }
  if (!value || typeof value !== "object" || Array.isArray(value)) throw new Error("INVALID_JSON_BODY");
  return value;
}

export function nextRateLimitWindow(windowStartedAtMs, count, nowMs, limit, windowMs = 60_000) {
  const expired = !Number.isFinite(windowStartedAtMs)
    || windowStartedAtMs <= 0
    || nowMs < windowStartedAtMs
    || nowMs - windowStartedAtMs >= windowMs;
  const currentCount = Number.isSafeInteger(count) && count >= 0 ? count : 0;
  if (expired) return { allowed: true, windowStartedAtMs: nowMs, count: 1 };
  if (currentCount >= limit) return { allowed: false, windowStartedAtMs, count: currentCount };
  return { allowed: true, windowStartedAtMs, count: currentCount + 1 };
}

export function isVerifiedTeacherAccount(account, application, profile) {
  return account?.customClaims?.teacherVerified === true
    && application?.status === "approved"
    && profile?.profileComplete === true
    && profile?.published === true
    && profile?.contentAgreement === true
    && profile?.childSafetyAgreement === true;
}

export async function readJsonRequest(request, maxBytes = 8192) {
  if (!isJsonContentType(request.headers.get("content-type") ?? "")) {
    throw new Error("CONTENT_TYPE_REJECTED");
  }
  const raw = await readBoundedRequestText(request, maxBytes);
  return parseRequestBody(raw, "application/json", maxBytes);
}
