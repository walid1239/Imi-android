import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";
import { isNotificationsDispatchEnabled } from "../src/lib/server/calls-core.mjs";

test("push dispatch is opt-in and remains disabled when the flag is unset", () => {
  assert.equal(isNotificationsDispatchEnabled(undefined), false);
  assert.equal(isNotificationsDispatchEnabled("false"), false);
  assert.equal(isNotificationsDispatchEnabled("TRUE"), false);
  assert.equal(isNotificationsDispatchEnabled("1"), false);
  assert.equal(isNotificationsDispatchEnabled("true"), true);
});

test("call-start FCM dispatch is guarded by NOTIFICATIONS_DISPATCH_ENABLED", () => {
  const source = readFileSync(new URL("../src/lib/server/calls-api.ts", import.meta.url), "utf8");
  const guard = source.indexOf("if (isNotificationsDispatchEnabled(process.env.NOTIFICATIONS_DISPATCH_ENABLED))");
  const dispatch = source.indexOf("await sendIncomingCallPush(", guard);
  assert.ok(guard >= 0 && dispatch > guard);
});

test("Academy push persists the in-app notification but gates FCM dispatch", () => {
  const source = readFileSync(new URL("../src/lib/server/academy-api.ts", import.meta.url), "utf8");
  const guard = source.indexOf("if (!isNotificationsDispatchEnabled(process.env.NOTIFICATIONS_DISPATCH_ENABLED))");
  const dispatch = source.indexOf("sendEachForMulticast", guard);
  assert.ok(guard >= 0 && dispatch > guard);
  assert.match(source.slice(guard, dispatch), /pushDispatch: "disabled"/);
});
