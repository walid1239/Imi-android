import test from "node:test";
import assert from "node:assert/strict";
import { isJsonContentType, readBoundedRequestText, hashClientIp, segmentClientIp } from "../src/lib/server/request-security-core.mjs";

const secret = "test-only-ip-hash-secret-with-32-bytes-minimum";

test("accepts only application/json and an optional UTF-8 charset", () => {
  assert.equal(isJsonContentType("application/json"), true);
  assert.equal(isJsonContentType("Application/JSON; charset=utf-8"), true);
  assert.equal(isJsonContentType('application/json; charset="utf-8"'), true);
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
    start(controller) {
      controller.enqueue(new TextEncoder().encode("1234"));
      controller.enqueue(new TextEncoder().encode("5678"));
      controller.close();
    }
  });
  const request = new Request("https://example.test/api", { method: "POST", body: stream, duplex: "half" });
  await assert.rejects(readBoundedRequestText(request, 5), { message: "BODY_TOO_LARGE" });
});

test("segments IPv4 to /24 and uses a keyed HMAC", () => {
  assert.equal(segmentClientIp("203.0.113.7"), "203.0.113.0/24");
  const first = hashClientIp(new Headers({ "x-vercel-forwarded-for": "203.0.113.7" }), secret);
  const sameRange = hashClientIp(new Headers({ "x-vercel-forwarded-for": "203.0.113.250" }), secret);
  const otherRange = hashClientIp(new Headers({ "x-vercel-forwarded-for": "203.0.114.7" }), secret);
  assert.equal(first, sameRange);
  assert.notEqual(first, otherRange);
  assert.notEqual(first, hashClientIp(new Headers({ "x-vercel-forwarded-for": "203.0.113.7" }), secret + "-rotated"));
  assert.equal(first.length, 64);
});

test("segments IPv6 to /64, including compressed notation", () => {
  assert.equal(segmentClientIp("2001:db8:abcd:12::1"), "2001:0db8:abcd:0012:0000:0000:0000:0000/64");
  const first = hashClientIp(new Headers({ "x-vercel-forwarded-for": "2001:db8:abcd:12::1" }), secret);
  const sameRange = hashClientIp(new Headers({ "x-vercel-forwarded-for": "2001:db8:abcd:12:ffff::99" }), secret);
  assert.equal(first, sameRange);
  assert.notEqual(first, hashClientIp(new Headers({ "x-vercel-forwarded-for": "2001:db8:abcd:13::1" }), secret));
});

test("ignores generic x-forwarded-for and rejects missing or weak HMAC secrets", () => {
  assert.equal(hashClientIp(new Headers({ "x-forwarded-for": "198.51.100.4" }), secret), null);
  assert.equal(hashClientIp(new Headers({ "x-vercel-forwarded-for": "not-an-ip" }), secret), null);
  assert.throws(() => hashClientIp(new Headers({ "x-real-ip": "203.0.113.7" }), "weak"), /at least 32/);
});
