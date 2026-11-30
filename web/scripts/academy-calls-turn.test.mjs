import test from "node:test";
import assert from "node:assert/strict";
import { methodNotAllowedResponse, normalizeOpenRelayIceServers } from "../src/lib/server/calls-core.mjs";
import { readFileSync } from "node:fs";

const routeSource = readFileSync(new URL("../src/app/api/v1/calls/turn-credentials/route.ts", import.meta.url), "utf8");
test("TURN credentials route accepts POST and explicitly rejects GET with 405", () => {
  assert.match(routeSource, /export async function POST\(request: Request\)/);
  assert.match(routeSource, /export async function GET\(\): Promise<Response>[\s\S]*return methodNotAllowedResponse\("POST"\)/);
  assert.doesNotMatch(routeSource, /export async function GET\(request: Request\)/);
  const response = methodNotAllowedResponse("POST");
  assert.equal(response.status, 405);
  assert.equal(response.headers.get("allow"), "POST");
});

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
