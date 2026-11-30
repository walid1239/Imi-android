import test from "node:test";
import assert from "node:assert/strict";
import { isJsonContentType, readBoundedRequestText, hashClientIp, segmentClientIp } from "../src/lib/server/request-security-core.mjs";

test("accepts only application/json and UTF-8 charset parameters", () => {
  assert.equal(isJsonContentType("application/json"), true);
  assert.equal(isJsonContentType("Application/JSON; charset=utf-8"), true);
  assert.equal(isJsonContentType("application/jsonp"), false);
  assert.equal(isJsonContentType("text/application/json"), false);
  assert.equal(isJsonContentType("application/json; charset=iso-8859-1"), false);
  assert.equal(isJsonContentType("application/json; charset=utf-8; charset=utf-8"), false);
});

test("reads a request body within its byte limit", async () => {
  const request = new Request("https://example.test/api", { method: "POST", body: '{"ok":true}' });
  assert.equal(await readBoundedRequestText(request, 11), '{"ok":true}');
});

test("rejects declared oversized bodies before reading", async () => {
  const request = {
    headers: new Headers({ "content-length": "100" }),
    body: { getReader() { throw new Error("The body should not be read."); } }
  };
  await assert.rejects(readBoundedRequestText(request, 10), { message: "BODY_TOO_LARGE" });
});

test("rejects streamed bodies that exceed the limit", async () => {
  const stream = new ReadableStream({
    start(controller) { controller.enqueue(new TextEncoder().encode("1234")); controller.enqueue(new TextEncoder().encode("5678")); controller.close(); }
  });
  const request = new Request("https://example.test/api", { method: "POST", body: stream, duplex: "half" });
  await assert.rejects(readBoundedRequestText(request, 5), { message: "BODY_TOO_LARGE" });
});

test("segments IPv4 addresses to /24 before hashing", () => {
  assert.equal(segmentClientIp("203.0.113.7"), "203.0.113.0/24");
  assert.equal(hashClientIp(new Headers({ "x-real-ip": "203.0.113.7" })), hashClientIp(new Headers({ "x-real-ip": "203.0.113.250" })));
  assert.notEqual(hashClientIp(new Headers({ "x-real-ip": "203.0.114.7" })), hashClientIp(new Headers({ "x-real-ip": "203.0.113.7" })));
});

test("segments IPv6 addresses to /64, including compressed notation", () => {
  assert.equal(segmentClientIp("2001:db8:abcd:12::1"), "2001:0db8:abcd:0012:0000:0000:0000:0000/64");
  assert.equal(hashClientIp(new Headers({ "x-real-ip": "2001:db8:abcd:12::1" })), hashClientIp(new Headers({ "x-real-ip": "2001:db8:abcd:12:ffff::99" })));
  assert.notEqual(hashClientIp(new Headers({ "x-real-ip": "2001:db8:abcd:13::1" })), hashClientIp(new Headers({ "x-real-ip": "2001:db8:abcd:12::1" })));
});

test("stores only a deterministic hash of a validated segmented client IP", () => {
  const first = hashClientIp(new Headers({ "x-real-ip": "203.0.113.7" }));
  const second = hashClientIp(new Headers({ "x-real-ip": "203.0.113.7" }));
  assert.match(first, /^[a-f0-9]{64}$/);
  assert.equal(first, second);
  assert.equal(hashClientIp(new Headers({ "x-real-ip": "not-an-ip" })), null);
  assert.equal(hashClientIp(new Headers({ "x-real-ip": "invalid", "x-forwarded-for": "198.51.100.4, 10.0.0.1" })), hashClientIp(new Headers({ "x-real-ip": "198.51.100.99" })));
});
