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


test("chat push endpoint authenticates the sender, checks blocks, and sends data-only FCM", () => {
  const source = readFileSync(new URL("../src/lib/server/academy-api.ts", import.meta.url), "utf8");
  const route = readFileSync(new URL("../src/app/api/v1/notifications/push/route.ts", import.meta.url), "utf8");
  const start = source.indexOf("async function sendChatPush(");
  const end = source.indexOf("async function sendAcademyPush(", start);
  const handler = source.slice(start, end);
  assert.ok(start >= 0 && end > start);
  assert.match(handler, /message\.get\("senderUid"\) !== uid/);
  assert.match(handler, /blockedUsers.*doc\(uid\)/s);
  assert.match(handler, /blockedUsers.*doc\(recipientUid\)/s);
  assert.match(handler, /sendEachForMulticast/);
  assert.match(handler, /createHash\("sha256"\)[\s\S]*update\(\`\$\{chatId\}:\$\{messageId\}:\$\{recipientUid\}\`\)/);
  assert.match(handler, /db\.runTransaction\(async transaction/);\n  assert.match(handler, /if \(!created\)/);
  assert.match(handler, /data: \{ chatId, messageId, senderUid: uid, senderName, text: preview, type: "message", timestamp \}/);
  assert.doesNotMatch(handler, /notification: \{ title: senderName/);
  assert.match(route, /sendChatPush/);
});
