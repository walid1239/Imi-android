const test = require("node:test");
const assert = require("node:assert/strict");
const {
  isE2eeEncryptedText,
  isE2eeKeyExchange,
  messageNotificationPreview,
} = require("../lib/notificationLogic.js");

test("message notification previews trim and bound user text", () => {
  assert.equal(messageNotificationPreview({ type: "text", text: "  مرحبا  " }), "مرحبا");
  assert.equal(messageNotificationPreview({ type: "text", text: "x".repeat(200) }).length, 120);
});

test("message notification previews describe media without exposing storage URLs", () => {
  assert.equal(messageNotificationPreview({ type: "image", text: "" }), "أرسل صورة");
  assert.equal(messageNotificationPreview({ type: "audio" }), "أرسل رسالة صوتية");
  assert.equal(messageNotificationPreview({ type: "video" }), "أرسل مقطع فيديو");
  assert.equal(messageNotificationPreview({ type: "unknown" }), "أرسل رسالة جديدة");
});

test("E2EE ciphertexts are masked and key announcements are suppressed in notifications", () => {
  assert.equal(isE2eeKeyExchange("imi:e2ee:key:v1:abc"), true);
  assert.equal(isE2eeKeyExchange("imi:e2ee:grpkey:v1:1:abc"), true);
  assert.equal(isE2eeKeyExchange("imi:e2ee:v2:nonce:ct"), false);

  assert.equal(messageNotificationPreview({ type: "text", text: "imi:e2ee:key:v1:abc" }), "");
  assert.equal(messageNotificationPreview({ type: "text", text: "imi:e2ee:grpkey:v1:1:abc" }), "");

  for (const cipher of [
    "imi:e2ee:v1:nonce:ct",
    "imi:e2ee:v2:nonce:ct",
    "imi:e2ee:grp:v1:1:nonce:ct",
  ]) {
    assert.equal(isE2eeEncryptedText(cipher), true);
    assert.equal(messageNotificationPreview({ type: "text", text: cipher }), "🔒 رسالة مشفّرة");
  }
});
