import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { parseCallTransitionInput } from "../src/lib/server/calls-core.mjs";

test("maps Android connecting/connected states to the server-owned accepted status", () => {
  assert.deepEqual(parseCallTransitionInput({
    callId: "call_123",
    fromState: "ringing",
    toState: "connecting"
  }), {
    callId: "call_123",
    fromState: "ringing",
    toState: "connecting",
    expectedStatus: "ringing",
    targetStatus: "accepted"
  });
  assert.deepEqual(parseCallTransitionInput({
    callId: "call_123",
    fromState: "connecting",
    toState: "connected"
  }), {
    callId: "call_123",
    fromState: "connecting",
    toState: "connected",
    expectedStatus: "accepted",
    targetStatus: "accepted"
  });
});

test("maps terminal Android states to the server lifecycle vocabulary", () => {
  for (const state of ["ended", "declined", "missed", "failed"]) {
    const fromState = state === "declined" || state === "missed" ? "ringing" : "connected";
    const result = parseCallTransitionInput({ callId: "call_123", fromState, toState: state });
    assert.equal(result.targetStatus, state);
  }
});

test("rejects malformed IDs and invalid lifecycle transitions", () => {
  assert.throws(() => parseCallTransitionInput({
    callId: "x", fromState: "ringing", toState: "connecting"
  }));
  assert.throws(() => parseCallTransitionInput({
    callId: "call_123", fromState: "ended", toState: "connected"
  }));
  assert.throws(() => parseCallTransitionInput({
    callId: "call_123", fromState: "ringing", toState: "accepted"
  }));
});

test("transition route exposes POST only", () => {
  const route = readFileSync(new URL("../src/app/api/v1/calls/transition/route.ts", import.meta.url), "utf8");
  assert.match(route, /export async function POST\(request: Request\)/);
  assert.match(route, /export async function GET\(\): Promise<Response>/);
});
