import test from "node:test";
import assert from "node:assert/strict";
import { parseLiveSessionCreate } from "../src/lib/server/academy-contract-core.mjs";

const now = Date.parse("2026-11-30T12:00:00.000Z");

test("accepts a valid future live-session request and normalizes title", () => {
  const result = parseLiveSessionCreate({
    title: "  مراجعة الوحدة الأولى  ",
    subjectId: "math-primary",
    startsAt: "2026-12-01T18:00:00.000Z"
  }, now);
  assert.deepEqual(result, {
    title: "مراجعة الوحدة الأولى",
    subjectId: "math-primary",
    startsAtMillis: Date.parse("2026-12-01T18:00:00.000Z")
  });
});

test("rejects malformed, short, or oversized session fields", () => {
  assert.throws(() => parseLiveSessionCreate([], now));
  assert.throws(() => parseLiveSessionCreate({ title: "abc", subjectId: "math", startsAt: "2026-12-01T18:00:00Z" }, now));
  assert.throws(() => parseLiveSessionCreate({ title: "Valid title", subjectId: "../bad", startsAt: "2026-12-01T18:00:00Z" }, now));
  assert.throws(() => parseLiveSessionCreate({ title: "x".repeat(121), subjectId: "math-primary", startsAt: "2026-12-01T18:00:00Z" }, now));
});

test("rejects past, invalid, and more-than-90-day schedule dates", () => {
  for (const startsAt of ["not-a-date", "2026-11-30T11:00:00.000Z", "2027-04-01T12:00:00.000Z"]) {
    assert.throws(() => parseLiveSessionCreate({ title: "Valid title", subjectId: "math-primary", startsAt }, now));
  }
});
