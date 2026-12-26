/**
 * Pure state machine and validation rules for IMI Academy Live & Replay consent flow.
 * Matches schemaVersion "IMI.Academy.1.0" (`live.transitions` + `live.recording` + `video`).
 */

export const ACADEMY_SUBJECT_IDS = new Set(["MATH", "FR", "EN", "PC", "SVT"]);
export const DEFAULT_CONSENT_EXPIRY_HOURS = 24;

export type LiveWorkflowState =
  | "idle"
  | "check_page"
  | "create_page"
  | "check_teacher"
  | "waiting"
  | "prepare"
  | "connecting"
  | "live"
  | "finalizing"
  | "awaiting_consent"
  | "saving"
  | "save_failed"
  | "discarding"
  | "ended"
  | "published";

export type LiveWorkflowEvent =
  | "tapPlus"
  | "missing"
  | "exists"
  | "validSubmit"
  | "cancel"
  | "unverified"
  | "verified"
  | "validStart"
  | "failed"
  | "connected"
  | "end"
  | "disconnected"
  | "noRecording"
  | "recordingReady"
  | "dismiss"
  | "decline"
  | "expired"
  | "approve"
  | "failure"
  | "retry"
  | "deleteFailed"
  | "deleted"
  | "success";

export interface ReplayEligibilityInput {
  origin: unknown;
  published: unknown;
  state: unknown;
  liveSessionId: unknown;
  ownerUid: unknown;
  sessionTeacherUid: unknown;
  sessionEnded: unknown;
  consentDecision: unknown;
  assetReady: unknown;
  mediaUrl: unknown;
}

export function transitionLiveWorkflow(
  state: LiveWorkflowState,
  event: LiveWorkflowEvent
): LiveWorkflowState | null {
  switch (state) {
    case "idle":
      return event === "tapPlus" ? "check_page" : null;
    case "check_page":
      if (event === "missing") return "create_page";
      if (event === "exists") return "check_teacher";
      return null;
    case "create_page":
      if (event === "validSubmit") return "check_teacher";
      if (event === "cancel") return "idle";
      return null;
    case "check_teacher":
      if (event === "unverified") return "waiting";
      if (event === "verified") return "prepare";
      return null;
    case "waiting":
      return event === "verified" ? "prepare" : null;
    case "prepare":
      if (event === "cancel") return "idle";
      if (event === "validStart") return "connecting";
      return null;
    case "connecting":
      if (event === "failed") return "prepare";
      if (event === "connected") return "live";
      return null;
    case "live":
      if (event === "end" || event === "disconnected") return "finalizing";
      return null;
    case "finalizing":
      if (event === "noRecording") return "ended";
      if (event === "recordingReady") return "awaiting_consent";
      return null;
    case "awaiting_consent":
      if (event === "dismiss") return "awaiting_consent";
      if (event === "decline" || event === "expired") return "discarding";
      if (event === "approve") return "saving";
      return null;
    case "saving":
      if (event === "failure") return "save_failed";
      if (event === "success") return "published";
      return null;
    case "save_failed":
      if (event === "retry") return "saving";
      if (event === "cancel" || event === "expired") return "discarding";
      return null;
    case "discarding":
      if (event === "deleteFailed") return "discarding";
      if (event === "deleted") return "ended";
      return null;
    case "ended":
    case "published":
      return null;
  }
}

export function deterministicReplayDocId(liveSessionId: string): string {
  return `replay_${liveSessionId}`;
}

export function isValidHttpsUrl(raw: unknown): raw is string {
  if (typeof raw !== "string") return false;
  const clean = raw.trim();
  if (!clean || clean.length > 500) return false;
  try {
    const parsed = new URL(clean);
    return parsed.protocol === "https:" && Boolean(parsed.hostname) && !parsed.username && !parsed.password;
  } catch {
    return false;
  }
}

export function isEligibleReplayRecord(input: ReplayEligibilityInput): boolean {
  return (
    input.origin === "live_replay" &&
    input.published === true &&
    input.state === "saved" &&
    typeof input.liveSessionId === "string" &&
    input.liveSessionId.trim().length > 0 &&
    typeof input.ownerUid === "string" &&
    input.ownerUid.trim().length > 0 &&
    input.ownerUid === input.sessionTeacherUid &&
    input.sessionEnded === true &&
    input.consentDecision === "approved" &&
    input.assetReady === true &&
    isValidHttpsUrl(input.mediaUrl)
  );
}

export function getConsentExpiryHours(envValue?: string): number {
  const parsed = Number(envValue ?? process.env.IMI_REPLAY_CONSENT_EXPIRY_HOURS ?? DEFAULT_CONSENT_EXPIRY_HOURS);
  if (!Number.isFinite(parsed) || parsed <= 0 || parsed > 720) {
    return DEFAULT_CONSENT_EXPIRY_HOURS;
  }
  return Math.trunc(parsed);
}

export function computeConsentExpiryMillis(nowMillis: number, envValue?: string): number {
  return nowMillis + getConsentExpiryHours(envValue) * 60 * 60 * 1000;
}

export function isConsentExpired(expiresAtMillis: unknown, nowMillis: number): boolean {
  return typeof expiresAtMillis === "number" && Number.isFinite(expiresAtMillis) && nowMillis >= expiresAtMillis;
}
