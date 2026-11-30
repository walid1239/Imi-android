import test from "node:test";
import assert from "node:assert/strict";
import {
  parseReactionInput, reactionDocId, nextReactionCounts
} from "../src/lib/server/academy-contract-core.mjs";

test("accepts like, save, and none reactions with a valid content ID", () => {
  assert.deepEqual(parseReactionInput({ contentId: "content_123456", reaction: "like" }), {
    contentId: "content_123456", reaction: "like"
  });
  assert.equal(parseReactionInput({ contentId: "content_123456", reaction: "none" }).reaction, "none");
  assert.throws(() => parseReactionInput({ contentId: "x", reaction: "like" }));
  assert.throws(() => parseReactionInput({ contentId: "content_123456", reaction: "clap" }));
});

test("reaction document IDs are deterministic and do not expose raw user IDs", () => {
  const a = reactionDocId("content_123456", "user-1");
  assert.equal(a, reactionDocId("content_123456", "user-1"));
  assert.notEqual(a, reactionDocId("content_123456", "user-2"));
  assert.equal(a.length, 64);
  assert.equal(a.includes("user-1"), false);
});

test("switching or removing a reaction keeps counters accurate and non-negative", () => {
  assert.deepEqual(nextReactionCounts(3, 4, "none", "like"), { likeCount: 4, saveCount: 4 });
  assert.deepEqual(nextReactionCounts(3, 4, "like", "save"), { likeCount: 2, saveCount: 5 });
  assert.deepEqual(nextReactionCounts(0, 1, "save", "none"), { likeCount: 0, saveCount: 0 });
  assert.deepEqual(nextReactionCounts(0, 0, "none", "none"), { likeCount: 0, saveCount: 0 });
});
