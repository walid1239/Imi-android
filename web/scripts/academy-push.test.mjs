import test from "node:test";
import assert from "node:assert/strict";
import { parsePushInput } from "../src/lib/server/academy-contract-core.mjs";

test("accepts bounded Academy push payloads and normalizes strings", () => {
  assert.deepEqual(parsePushInput({
    targetUid: "user_123",
    title: " موعد جديد ",
    body: "تمت إضافة جلسة أكاديمية.",
    data: { type: "academy", sessionId: "session_123456" }
  }), {
    targetUid: "user_123",
    title: "موعد جديد",
    body: "تمت إضافة جلسة أكاديمية.",
    data: { type: "academy", sessionId: "session_123456" }
  });
});

test("rejects invalid target, empty/oversized copy, and non-string data", () => {
  for (const patch of [
    { targetUid: "x" },
    { title: "" },
    { title: "x".repeat(81) },
    { body: "x".repeat(241) },
    { data: { sessionId: 3 } },
    { data: { "google.bad": "x" } },
    { data: Object.fromEntries(Array.from({ length: 11 }, (_, i) => ["k" + i, "v"])) }
  ]) {
    assert.throws(() => parsePushInput({
      targetUid: "user_123", title: "موعد", body: "نص إشعار", data: {}, ...patch
    }));
  }
});

test("defaults optional data to an empty map", () => {
  assert.deepEqual(parsePushInput({
    targetUid: "user_123", title: "موعد", body: "نص"
  }).data, {});
});
