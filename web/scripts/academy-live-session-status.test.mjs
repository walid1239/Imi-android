import test from "node:test";
import assert from "node:assert/strict";
import {
  parseLiveSessionStatus,
  canTransitionSession,
  buildRecordedVideoContent
} from "../src/lib/server/academy-contract-core.mjs";

test("accepts only valid live or ended status requests", () => {
  assert.deepEqual(parseLiveSessionStatus({ sessionId: "session_123456", status: "live" }), {
    sessionId: "session_123456", status: "live", recordingUrl: null
  });
  assert.deepEqual(parseLiveSessionStatus({
    sessionId: "session_123456", status: "ended", recordingUrl: "https://media.example.org/a.mp4"
  }), {
    sessionId: "session_123456", status: "ended", recordingUrl: "https://media.example.org/a.mp4"
  });
  for (const value of [
    { sessionId: "x", status: "live" },
    { sessionId: "session_123456", status: "scheduled" },
    { sessionId: "session_123456", status: "ended", recordingUrl: "http://media.example.org/a.mp4" },
    { sessionId: "session_123456", status: "ended", recordingUrl: "https://user:pass@media.example.org/a.mp4" }
  ]) assert.throws(() => parseLiveSessionStatus(value));
});

test("allows only scheduled to live and live to ended transitions", () => {
  assert.equal(canTransitionSession("scheduled", "live"), true);
  assert.equal(canTransitionSession("live", "ended"), true);
  assert.equal(canTransitionSession("scheduled", "ended"), false);
  assert.equal(canTransitionSession("ended", "live"), false);
  assert.equal(canTransitionSession("live", "live"), false);
});

test("ended session creates a private recorded-video decision item", () => {
  const item = buildRecordedVideoContent({
    contentId: "content_123456", ownerUid: "teacher-uid", sessionId: "session_123456", title: "مراجعة الوحدة",
    subjectId: "math-primary", levelId: "primary", trackId: "general",
    recordingUrl: "https://media.example.org/recording.mp4"
  });
  assert.equal(item.id, "content_123456");
  assert.equal(item.reviewStatus, "pending");
  assert.equal(item.needsHumanReview, true);
  assert.equal(item.kind, "recorded-video");
  assert.equal(item.status, "pendingDecision");
  assert.equal(item.published, false);
  assert.equal(item.ownerUid, "teacher-uid");
  assert.equal(item.sessionId, "session_123456");
  assert.equal(item.mediaUrl, "https://media.example.org/recording.mp4");
  assert.equal(item.likeCount, 0);
  assert.equal(item.saveCount, 0);
});
