import { createHash } from "node:crypto";

const ID_PATTERN = /^[A-Za-z0-9_-]{2,128}$/;

export function parseLiveSessionCreate(input, nowMs = Date.now()) {
  if (!input || typeof input !== "object" || Array.isArray(input)) throw new Error("invalid-body");
  const title = typeof input.title === "string" ? input.title.trim() : "";
  const subjectId = typeof input.subjectId === "string" ? input.subjectId.trim() : "";
  if (title.length < 4 || title.length > 120) throw new Error("invalid-title");
  if (!/^[a-z0-9][a-z0-9_-]{1,100}$/.test(subjectId)) throw new Error("invalid-subject");
  if (typeof input.startsAt !== "string" || !/^\d{4}-\d{2}-\d{2}T/.test(input.startsAt)) throw new Error("invalid-start");
  const startsAtMillis = Date.parse(input.startsAt);
  if (!Number.isFinite(startsAtMillis) || startsAtMillis <= nowMs || startsAtMillis > nowMs + 90 * 24 * 60 * 60_000) {
    throw new Error("invalid-start");
  }
  return { title, subjectId, startsAtMillis };
}

export function parseLiveSessionStatus(input) {
  if (!input || typeof input !== "object" || Array.isArray(input)) throw new Error("invalid-body");
  const sessionId = typeof input.sessionId === "string" ? input.sessionId.trim() : "";
  if (!ID_PATTERN.test(sessionId)) throw new Error("invalid-session-id");
  if (input.status !== "live" && input.status !== "ended") throw new Error("invalid-status");
  let recordingUrl = null;
  if (input.recordingUrl !== undefined && input.recordingUrl !== null && input.recordingUrl !== "") {
    if (typeof input.recordingUrl !== "string" || input.recordingUrl.length > 2048) throw new Error("invalid-recording-url");
    let parsed;
    try { parsed = new URL(input.recordingUrl); } catch { throw new Error("invalid-recording-url"); }
    if (parsed.protocol !== "https:" || !parsed.hostname || parsed.username || parsed.password) throw new Error("invalid-recording-url");
    recordingUrl = parsed.toString();
  }
  return { sessionId, status: input.status, recordingUrl };
}

export function canTransitionSession(current, next) {
  return (current === "scheduled" && next === "live") || (current === "live" && next === "ended");
}

export function buildRecordedVideoContent({ contentId, ownerUid, sessionId, title, subjectId, levelId, trackId, recordingUrl }) {
  return {
    id: contentId,
    ownerUid,
    title,
    kind: "recorded-video",
    status: "pendingDecision",
    published: false,
    subjectId,
    levelId,
    trackId,
    unitId: null,
    curriculumNodeIds: [levelId, trackId, subjectId],
    body: "",
    mediaUrl: recordingUrl ?? null,
    mediaPath: null,
    contentType: null,
    fileName: null,
    reviewTier: "light",
    reviewStatus: "pending",
    needsHumanReview: true,
    sourceType: "original",
    sourceName: "تسجيل جلسة مباشرة من الأستاذ",
    sourceUrl: null,
    license: "محتوى أصلي من الأستاذ",
    permissionNote: "تسجيل جلسة الأستاذ؛ يحتاج مراجعة بشرية قبل النشر.",
    sessionId,
    likeCount: 0,
    saveCount: 0
  };
}

export function parseTeacherVideoInput(input) {
  if (!input || typeof input !== "object" || Array.isArray(input)) throw new Error("invalid-body");
  const title = typeof input.title === "string" ? input.title.trim() : "";
  const kind = input.kind;
  const subjectId = typeof input.subjectId === "string" ? input.subjectId.trim() : "";
  const levelId = typeof input.levelId === "string" ? input.levelId.trim() : "";
  const trackId = typeof input.trackId === "string" ? input.trackId.trim() : "";
  const unitId = input.unitId === undefined || input.unitId === null || input.unitId === "" ? null : input.unitId;
  const body = typeof input.body === "string" ? input.body : "";
  const mediaUrl = typeof input.mediaUrl === "string" ? input.mediaUrl.trim() : "";
  const sourceType = input.sourceType;
  const sourceName = typeof input.sourceName === "string" ? input.sourceName.trim() : "";
  const sourceUrl = typeof input.sourceUrl === "string" ? input.sourceUrl.trim() : "";
  const license = typeof input.license === "string" ? input.license.trim() : "";
  const permissionNote = typeof input.permissionNote === "string" ? input.permissionNote.trim() : "";
  if (title.length < 4 || title.length > 140) throw new Error("invalid-title");
  if (!["text", "video", "image", "pdf", "embed"].includes(kind)) throw new Error("invalid-kind");
  for (const id of [subjectId, levelId, trackId]) if (!/^[a-z0-9][a-z0-9_-]{1,100}$/.test(id)) throw new Error("invalid-curriculum-id");
  if (unitId !== null && (typeof unitId !== "string" || !/^[a-z0-9][a-z0-9_-]{1,100}$/.test(unitId))) throw new Error("invalid-unit-id");
  if (body.length > 20000 || (kind === "text" && body.trim().length < 50)) throw new Error("invalid-body");
  let normalizedMediaUrl = null;
  if (kind !== "text") {
    if (!mediaUrl || mediaUrl.length > 2048) throw new Error("missing-media-url");
    let parsed;
    try { parsed = new URL(mediaUrl); } catch { throw new Error("invalid-media-url"); }
    if (parsed.protocol !== "https:" || !parsed.hostname || parsed.username || parsed.password) throw new Error("invalid-media-url");
    if (kind === "embed" && !["youtube.com", "www.youtube.com", "youtu.be", "youtube-nocookie.com", "www.youtube-nocookie.com"].includes(parsed.hostname.toLowerCase())) {
      throw new Error("invalid-embed-host");
    }
    normalizedMediaUrl = parsed.toString();
  }
  if (!["original", "teacher-agreement", "official", "open-license", "embed"].includes(sourceType)) throw new Error("invalid-source-type");
  if (!sourceName || sourceName.length > 160 || !license || license.length > 160 || permissionNote.length < 5 || permissionNote.length > 1000) throw new Error("invalid-source-metadata");
  if (sourceUrl) {
    let parsed;
    try { parsed = new URL(sourceUrl); } catch { throw new Error("invalid-source-url"); }
    if (parsed.protocol !== "https:" || parsed.username || parsed.password) throw new Error("invalid-source-url");
  }
  return {
    title, kind, subjectId, levelId, trackId, unitId,
    body: body.trim(), mediaUrl: normalizedMediaUrl,
    sourceType, sourceName, sourceUrl: sourceUrl || null, license, permissionNote
  };
}

export function parseVideoDecision(input) {
  if (!input || typeof input !== "object" || Array.isArray(input)) throw new Error("invalid-body");
  const contentId = typeof input.contentId === "string" ? input.contentId.trim() : "";
  const decision = input.decision;
  const note = typeof input.note === "string" ? input.note.trim().slice(0, 500) : "";
  if (!/^[A-Za-z0-9_-]{8,128}$/.test(contentId)) throw new Error("invalid-content-id");
  if (!["publish", "save", "remove"].includes(decision)) throw new Error("invalid-decision");
  if (typeof input.note !== "undefined" && typeof input.note !== "string") throw new Error("invalid-note");
  return { contentId, decision, note };
}

export function resolveVideoDecision(current, decision) {
  const normalizedCurrent = current === "draft" ? "saved" : current === "rejected" ? "removed" : current;
  if (!["saved", "published", "pendingDecision", "removed"].includes(normalizedCurrent)) throw new Error("invalid-current-state");
  if (!["publish", "save", "remove"].includes(decision)) throw new Error("invalid-decision");
  if (normalizedCurrent === "removed") {
    if (decision === "remove") return "removed";
    throw new Error("removed-is-terminal");
  }
  if (decision === "publish") return "published";
  if (decision === "save") return "saved";
  return "removed";
}

export function parseReactionInput(input) {
  if (!input || typeof input !== "object" || Array.isArray(input)) throw new Error("invalid-body");
  const contentId = typeof input.contentId === "string" ? input.contentId.trim() : "";
  if (!/^[A-Za-z0-9_-]{8,128}$/.test(contentId)) throw new Error("invalid-content-id");
  if (!["like", "save", "none"].includes(input.reaction)) throw new Error("invalid-reaction");
  return { contentId, reaction: input.reaction };
}

export function reactionDocId(contentId, uid) {
  return createHash("sha256").update(`${contentId}:${uid}`).digest("hex");
}

export function nextReactionCounts(likeCount, saveCount, previous, next) {
  let likes = Number.isSafeInteger(likeCount) && likeCount >= 0 ? likeCount : 0;
  let saves = Number.isSafeInteger(saveCount) && saveCount >= 0 ? saveCount : 0;
  if (previous === "like") likes = Math.max(0, likes - 1);
  if (previous === "save") saves = Math.max(0, saves - 1);
  if (next === "like") likes += 1;
  if (next === "save") saves += 1;
  return { likeCount: likes, saveCount: saves };
}

export function parsePushInput(input) {
  if (!input || typeof input !== "object" || Array.isArray(input)) throw new Error("invalid-body");
  const targetUid = typeof input.targetUid === "string" ? input.targetUid.trim() : "";
  const title = typeof input.title === "string" ? input.title.trim() : "";
  const body = typeof input.body === "string" ? input.body.trim() : "";
  if (!/^[A-Za-z0-9_-]{2,128}$/.test(targetUid)) throw new Error("invalid-target");
  if (!title || title.length > 80 || !body || body.length > 240) throw new Error("invalid-copy");
  const rawData = input.data === undefined || input.data === null ? {} : input.data;
  if (!rawData || typeof rawData !== "object" || Array.isArray(rawData)) throw new Error("invalid-data");
  const entries = Object.entries(rawData);
  if (entries.length > 10) throw new Error("too-many-data-fields");
  const data = {};
  for (const [key, value] of entries) {
    if (!/^[A-Za-z][A-Za-z0-9_]{0,63}$/.test(key)
      || /^(from|message_type)$/i.test(key)
      || /^(google\.|gcm\.)/i.test(key)
      || typeof value !== "string" || value.length > 500) throw new Error("invalid-data-field");
    data[key] = value;
  }
  return { targetUid, title, body, data };
}
