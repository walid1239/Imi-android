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

export function buildRecordedVideoContent({ ownerUid, sessionId, title, subjectId, levelId, trackId, recordingUrl }) {
  return {
    ownerUid,
    title,
    kind: "recorded-video",
    status: "pendingDecision",
    published: false,
    subjectId,
    levelId,
    trackId,
    unitId: null,
    body: "",
    mediaUrl: recordingUrl ?? null,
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
