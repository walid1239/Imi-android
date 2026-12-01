import test from "node:test";
import assert from "node:assert/strict";
import {
  isAllowedOrigin, parseRequestBody, nextRateLimitWindow, isVerifiedTeacherAccount, hasDuplicateIds
} from "../src/lib/server/academy-request-core.mjs";

test("Origin guard permits native requests without Origin and exact same-origin requests only", () => {
  assert.equal(isAllowedOrigin(null, "https://imi.example"), true);
  assert.equal(isAllowedOrigin("https://imi.example", "https://imi.example"), true);
  assert.equal(isAllowedOrigin("https://evil.example", "https://imi.example"), false);
});

test("JSON guard accepts objects and rejects wrong media type, malformed, array and oversized bodies", () => {
  assert.deepEqual(parseRequestBody('{"title":"ok"}', "application/json"), { title: "ok" });
  assert.throws(() => parseRequestBody("{}", "text/plain"), /CONTENT_TYPE_REJECTED/);
  assert.throws(() => parseRequestBody("{", "application/json"), /INVALID_JSON_BODY/);
  assert.throws(() => parseRequestBody("[]", "application/json"), /INVALID_JSON_BODY/);
  assert.throws(() => parseRequestBody('"primitive"', "application/json"), /INVALID_JSON_BODY/);
  assert.throws(() => parseRequestBody('{"x":"' + "a".repeat(9000) + '"}', "application/json"), /BODY_TOO_LARGE/);
});

test("rate limiter enforces per-window cap and resets after the window", () => {
  assert.deepEqual(nextRateLimitWindow(0, 0, 1000, 2), {
    allowed: true, windowStartedAtMs: 1000, count: 1
  });
  assert.deepEqual(nextRateLimitWindow(1000, 1, 2000, 2), {
    allowed: true, windowStartedAtMs: 1000, count: 2
  });
  assert.equal(nextRateLimitWindow(1000, 2, 3000, 2).allowed, false);
  assert.deepEqual(nextRateLimitWindow(1000, 2, 61_000, 2), {
    allowed: true, windowStartedAtMs: 61_000, count: 1
  });
});

test("teacher authorization requires verified claim, approved application and published complete profile", () => {
  const good = { customClaims: { teacherVerified: true } };
  assert.equal(isVerifiedTeacherAccount(good, { status: "approved" }, {
    profileComplete: true, published: true, contentAgreement: true, childSafetyAgreement: true
  }), true);
  assert.equal(isVerifiedTeacherAccount({ customClaims: {} }, { status: "approved" }, {
    profileComplete: true, published: true
  }), false);
  assert.equal(isVerifiedTeacherAccount(good, { status: "pending" }, {
    profileComplete: true, published: true
  }), false);
  assert.equal(isVerifiedTeacherAccount(good, { status: "approved" }, {
    profileComplete: false, published: true, contentAgreement: true, childSafetyAgreement: true
  }), false);
  assert.equal(isVerifiedTeacherAccount(good, { status: "approved" }, {
    profileComplete: true, published: true, contentAgreement: true, childSafetyAgreement: false
  }), false);
});

test("teacher subject and level selections reject duplicate IDs instead of silently deduplicating", () => {
  assert.equal(hasDuplicateIds(["math", "science"]), false);
  assert.equal(hasDuplicateIds(["math", "math"]), true);
  assert.equal(hasDuplicateIds(["level-1", "level-2", "level-1"]), true);
  assert.equal(hasDuplicateIds([]), false);
});
