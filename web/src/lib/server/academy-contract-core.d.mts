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
  contentId: string;
  ownerUid: string;
  sessionId: string;
  title: string;
  subjectId: string;
  levelId: string;
  trackId: string;
  recordingUrl: string | null;
}): Record<string, unknown>;

export function parseTeacherVideoInput(input: unknown): {
  title: string;
  kind: "text" | "video" | "image" | "pdf" | "embed";
  subjectId: string;
  levelId: string;
  trackId: string;
  unitId: string | null;
  body: string;
  mediaUrl: string | null;
  sourceType: "original" | "teacher-agreement" | "official" | "open-license" | "embed";
  sourceName: string;
  sourceUrl: string | null;
  license: string;
  permissionNote: string;
};

export function parseVideoDecision(input: unknown): {
  contentId: string;
  decision: "publish" | "save" | "remove";
  note: string;
};
export function resolveVideoDecision(
  current: "saved" | "published" | "pendingDecision" | "removed" | "draft" | "rejected",
  decision: "publish" | "save" | "remove"
): "saved" | "published" | "removed";

export function parseReactionInput(input: unknown): {
  contentId: string;
  reaction: "like" | "save" | "none";
};
export function reactionDocId(contentId: string, uid: string): string;
export function nextReactionCounts(
  likeCount: number,
  saveCount: number,
  previous: "like" | "save" | "none",
  next: "like" | "save" | "none"
): { likeCount: number; saveCount: number };

export function parsePushInput(input: unknown): {
  targetUid: string;
  title: string;
  body: string;
  data: Record<string, string>;
};
