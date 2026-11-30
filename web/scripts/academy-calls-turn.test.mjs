import test from "node:test";
import assert from "node:assert/strict";
import { normalizeOpenRelayIceServers } from "../src/lib/server/calls-core.mjs";

test("accepts Open Relay STUN and authenticated TURN server configuration", () => {
  const result = normalizeOpenRelayIceServers([
    { urls: ["stun:stun.metered.ca:80"] },
    { urls: ["turn:global.relay.metered.ca:80?transport=tcp"], username: "user", credential: "secret" }
  ]);
  assert.equal(result.turnAvailable, true);
  assert.equal(result.iceServers.length, 2);
  assert.equal(result.iceServers[1].credential, "secret");
});

test("rejects malformed URLs, missing TURN credentials, and STUN-only responses", () => {
  assert.throws(() => normalizeOpenRelayIceServers({ iceServers: [] }));
  assert.throws(() => normalizeOpenRelayIceServers([{ urls: ["https://evil.example"] }]));
  assert.throws(() => normalizeOpenRelayIceServers([{ urls: ["turn:relay.example:3478"] }]));
  assert.throws(() => normalizeOpenRelayIceServers([{ urls: ["stun:stun.example:3478"] }]));
});
