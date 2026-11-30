import test from "node:test";
import assert from "node:assert/strict";
import { parseVideoDecision, resolveVideoDecision } from "../src/lib/server/academy-contract-core.mjs";

test("parses admin video decisions and bounds notes", () => {
  assert.deepEqual(parseVideoDecision({
    contentId: "content_123456", decision: "publish", note: "تمت المراجعة"
  }), { contentId: "content_123456", decision: "publish", note: "تمت المراجعة" });
  assert.equal(parseVideoDecision({
    contentId: "content_123456", decision: "save", note: "x".repeat(700)
  }).note.length, 500);
  for (const input of [
    { contentId: "x", decision: "publish" },
    { contentId: "content_123456", decision: "approve" },
    { contentId: "content_123456", decision: "remove", note: 2 }
  ]) assert.throws(() => parseVideoDecision(input));
});

test("supports saved and published toggling and moderation from pendingDecision", () => {
  assert.equal(resolveVideoDecision("saved", "publish"), "published");
  assert.equal(resolveVideoDecision("published", "save"), "saved");
  assert.equal(resolveVideoDecision("pendingDecision", "publish"), "published");
  assert.equal(resolveVideoDecision("pendingDecision", "save"), "saved");
  assert.equal(resolveVideoDecision("pendingDecision", "remove"), "removed");
  assert.equal(resolveVideoDecision("published", "remove"), "removed");
  assert.equal(resolveVideoDecision("saved", "remove"), "removed");
});

test("legacy draft maps to saved and rejected maps to terminal removed", () => {
  assert.equal(resolveVideoDecision("draft", "save"), "saved");
  assert.equal(resolveVideoDecision("draft", "publish"), "published");
  assert.equal(resolveVideoDecision("rejected", "remove"), "removed");
  assert.throws(() => resolveVideoDecision("rejected", "publish"));
});

test("removed content is terminal except idempotent remove", () => {
  assert.equal(resolveVideoDecision("removed", "remove"), "removed");
  assert.throws(() => resolveVideoDecision("removed", "publish"));
  assert.throws(() => resolveVideoDecision("removed", "save"));
});
