import assert from "node:assert/strict";
import test from "node:test";
import { isTurnCredentialsMethodAllowed } from "../src/lib/server/calls-core.mjs";

test("TURN credentials endpoint accepts POST and rejects other methods", () => {
  assert.equal(isTurnCredentialsMethodAllowed("POST"), true);
  for (const method of ["GET", "PUT", "PATCH", "DELETE", "HEAD"]) {
    assert.equal(isTurnCredentialsMethodAllowed(method), false, `${method} must not be accepted`);
  }
});
