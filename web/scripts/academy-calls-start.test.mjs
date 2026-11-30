import test from "node:test";
import assert from "node:assert/strict";
import { parseStartCallInput } from "../src/lib/server/calls-core.mjs";

test("accepts a valid audio/video call between different users", () => {
  assert.deepEqual(parseStartCallInput({
    conversationId: "conversation_123",
    calleeUid: "callee_123",
    kind: "video"
  }, "caller_123"), {
    conversationId: "conversation_123",
    calleeUid: "callee_123",
    kind: "video"
  });
});

test("rejects malformed IDs, self-calls, and unsupported call kinds", () => {
  for (const [body, caller] of [
    [{ conversationId: "x", calleeUid: "callee_123", kind: "audio" }, "caller_123"],
    [{ conversationId: "conversation_123", calleeUid: "x", kind: "audio" }, "caller_123"],
    [{ conversationId: "conversation_123", calleeUid: "caller_123", kind: "audio" }, "caller_123"],
    [{ conversationId: "conversation_123", calleeUid: "callee_123", kind: "screen" }, "caller_123"]
  ]) assert.throws(() => parseStartCallInput(body, caller));
});
