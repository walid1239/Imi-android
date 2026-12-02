import test from "node:test";
import assert from "node:assert/strict";
import { parseCallOfferInput } from "../src/lib/server/calls-core.mjs";

test("accepts a valid WebRTC offer update with a positive revision", () => {
  const parsed = parseCallOfferInput({
    callId: "call_123",
    sdp: "v=0\\r\\no=- 1 2 IN IP4 127.0.0.1\\r\\ns=-\\r\\nt=0 0\\r\\n",
    revision: 2
  });
  assert.equal(parsed.callId, "call_123");
  assert.equal(parsed.revision, 2);
  assert.ok(parsed.sdp.startsWith("v=0"));
});

test("rejects malformed IDs, SDP and non-monotonic revision values", () => {
  const valid = { callId: "call_123", sdp: "v=0\\r\\ns=-\\r\\nt=0 0\\r\\n", revision: 1 };
  assert.throws(() => parseCallOfferInput({ ...valid, callId: "!" }), /invalid-call-id/);
  assert.throws(() => parseCallOfferInput({ ...valid, sdp: "not-sdp" }), /invalid-sdp/);
  for (const revision of [0, -1, 1.5, "2", Number.MAX_SAFE_INTEGER + 1]) {
    assert.throws(() => parseCallOfferInput({ ...valid, revision }), /invalid-revision/);
  }
});

test("rejects empty and oversized SDP payloads", () => {
  const base = { callId: "call_123", revision: 1 };
  assert.throws(() => parseCallOfferInput({ ...base, sdp: "" }), /invalid-sdp/);
  assert.throws(() => parseCallOfferInput({ ...base, sdp: "v=0" + "x".repeat(200000) }), /invalid-sdp/);
});

test("offer route is POST-only and delegates to the authenticated server handler", async () => {
  const { readFileSync } = await import("node:fs");
  const route = readFileSync(new URL("../src/app/api/v1/calls/offer/route.ts", import.meta.url), "utf8");
  const handler = readFileSync(new URL("../src/lib/server/calls-api.ts", import.meta.url), "utf8");
  assert.match(route, /export async function POST\\(request: Request\\)/);
  assert.match(route, /handleCallOffer\\(request\\)/);
  assert.match(handler, /export async function handleCallOffer/);
  assert.match(handler, /call\\.callerUid !== uid/);
  assert.match(handler, /input\\.revision <= currentRevision/);
  assert.match(handler, /answerRevision: -1/);
});
