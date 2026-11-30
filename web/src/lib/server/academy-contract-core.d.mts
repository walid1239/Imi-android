export function parseLiveSessionCreate(input: unknown, nowMs?: number): {
  title: string;
  subjectId: string;
  startsAtMillis: number;
};
export function parseLiveSessionStatus(input: unknown): {
  sessionId: string;
  status: "live" | "ended";
  recordingUrl: string | null;
};
export function canTransitionSession(current: unknown, next: unknown): boolean;
export function buildRecordedVideoContent(input: {
  ownerUid: string;
  sessionId: string;
  title: string;
  subjectId: string;
  levelId: string;
  trackId: string;
  recordingUrl: string | null;
}): Record<string, unknown>;
