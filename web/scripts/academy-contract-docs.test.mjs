import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { createHash } from "node:crypto";
import { reactionDocId } from "../src/lib/server/academy-contract-core.mjs";

const apiContract = readFileSync(new URL("../../docs/API_CONTRACT.md", import.meta.url), "utf8");
const liveContract = readFileSync(new URL("../../docs/ACADEMY_LIVE_CONTRACT.md", import.meta.url), "utf8");
const teacherProfileContract = readFileSync(new URL("../../docs/TEACHER_PROFILE_CONTRACT.md", import.meta.url), "utf8");
const teacherProfileRoute = readFileSync(new URL("../src/app/api/v1/teachers/profile/route.ts", import.meta.url), "utf8");
const imiApi = readFileSync(new URL("../src/lib/server/imi-api.ts", import.meta.url), "utf8");
const securityCore = readFileSync(new URL("../src/lib/server/request-security-core.mjs", import.meta.url), "utf8");

test("aggregate API contract documents teacher profile, academy routes, and exact rate limits", () => {
  for (const route of [
    "POST /api/v1/teachers/profile",
    "POST /api/v1/academy/live-sessions",
    "POST /api/v1/academy/live-sessions/status",
    "POST /api/v1/academy/videos",
    "POST /api/v1/academy/videos/decision",
    "POST /api/v1/academy/reactions",
    "POST /api/v1/notifications/push",
    "POST /api/v1/calls/offer",
    "POST /api/v1/calls/turn-credentials",
  ]) assert.ok(apiContract.includes(route), "Missing route contract: " + route);
  assert.ok(apiContract.includes("Save teacher profile | 5 per minute"));
  assert.ok(apiContract.includes("HMAC-SHA-256"));
  assert.ok(apiContract.includes("IP_HASH_SECRET"));
  assert.ok(apiContract.includes("bodyless exception"));
});

test("detailed live contract documents canonical reaction IDs and TURN exception", () => {
  assert.ok(liveContract.includes('teacherContentReactions/{sha256(contentId + ":" + uid)}'));
  assert.ok(!liveContract.includes("teacherContentReactions/{contentId}__{uid}"));
  assert.ok(liveContract.includes("bodyless write-route exception"));
  assert.ok(liveContract.includes("turnAvailable: false"));
  assert.ok(liveContract.includes("IP_HASH_SECRET"));
  assert.ok(liveContract.includes("POST /api/v1/teachers/profile"));
  assert.ok(liveContract.includes("./TEACHER_PROFILE_CONTRACT.md"));
  for (const collection of ["teacherLiveSessions", "teacherContent", "teacherContentReactions", "users/{uid}/fcmTokens"]) {
    assert.ok(liveContract.includes(collection), "Missing canonical collection: " + collection);
  }
  assert.ok(liveContract.includes(`kind: "recorded-video"`));
  assert.ok(liveContract.includes("Admin publishes"));
});

test("push contract documents the opt-in FCM gate and per-recipient chat delivery", () => {
  assert.ok(liveContract.includes('pushDispatch="disabled"'));
  assert.ok(liveContract.includes('delivery.status="disabled"'));
  assert.ok(liveContract.includes('delivery.status="pending"'));
  assert.ok(apiContract.includes("NOTIFICATIONS_DISPATCH_ENABLED=true"));
  assert.ok(apiContract.includes("deterministic in-app notification per recipient/message"));
  assert.ok(apiContract.includes("data-only FCM"));
  assert.ok(apiContract.includes("no_tokens"));
});

test("reaction document ID implementation is SHA-256 of contentId:uid", () => {
  const expected = createHash("sha256").update("content-123:verified-uid").digest("hex");
  assert.equal(reactionDocId("content-123", "verified-uid"), expected);
});

test("IP rate-limit contract uses keyed HMAC and Vercel platform headers", () => {
  assert.ok(securityCore.includes('createHmac("sha256"'));
  assert.ok(securityCore.includes('"x-vercel-forwarded-for"'));
  assert.ok(securityCore.includes('"x-real-ip"'));
  assert.ok(!securityCore.includes('"x-forwarded-for"'));
});

test("teacher profile contract matches the implemented route, handler, limits and response", () => {
  assert.ok(teacherProfileRoute.includes('handleImiPost(request, "saveTeacherProfile")'));
  assert.ok(imiApi.includes('saveTeacherProfile: async () =>'));
  assert.ok(imiApi.includes('saveTeacherProfile: { count: 5, windowMs: 60_000 }'));
  for (const required of [
    "subjectIds", "levelIds", "contentAgreement", "childSafetyAgreement",
    "profileComplete", '"photoPath": ""', "HMAC-SHA-256", "IP_HASH_SECRET",
    "| 400 |", "| 401 |", "| 403 |", "| 409 |", "| 413 |", "| 415 |", "| 429 |", "| 503 |",
  ]) assert.ok(teacherProfileContract.includes(required), "Missing teacher profile contract detail: " + required);
  assert.ok(apiContract.includes("TEACHER_PROFILE_CONTRACT.md"));
});
