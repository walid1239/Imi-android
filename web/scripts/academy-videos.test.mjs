import test from "node:test";
import assert from "node:assert/strict";
import { parseTeacherVideoInput } from "../src/lib/server/academy-contract-core.mjs";

const base = {
  title: "شرح الكسور",
  kind: "video",
  subjectId: "math-primary",
  levelId: "primary",
  trackId: "general",
  unitId: null,
  body: "",
  mediaUrl: "https://media.example.org/lesson.mp4",
  sourceType: "original",
  sourceName: "محتوى أصلي من الأستاذ",
  sourceUrl: "",
  license: "محتوى أصلي",
  permissionNote: "أؤكد امتلاك الحقوق وأطلب مراجعة بشرية قبل النشر."
};

test("accepts externally hosted HTTPS video metadata without uploading bytes", () => {
  const value = parseTeacherVideoInput(base);
  assert.equal(value.kind, "video");
  assert.equal(value.mediaUrl, base.mediaUrl);
  assert.equal(value.unitId, null);
  assert.equal(value.sourceUrl, null);
});

test("accepts text content only with a meaningful body", () => {
  const value = parseTeacherVideoInput({
    ...base, kind: "text", mediaUrl: "", body: "شرح تعليمي ".repeat(8)
  });
  assert.equal(value.mediaUrl, null);
  assert.ok(value.body.length >= 50);
  assert.throws(() => parseTeacherVideoInput({ ...base, kind: "text", mediaUrl: "", body: "قصير" }));
});

test("rejects unsupported kinds, invalid hierarchy IDs, and recorded-video spoofing", () => {
  for (const patch of [
    { kind: "recorded-video" },
    { kind: "video", subjectId: "../x" },
    { kind: "video", levelId: "" },
    { kind: "video", trackId: "../x" },
    { kind: "video", unitId: "../x" }
  ]) assert.throws(() => parseTeacherVideoInput({ ...base, ...patch }));
});

test("requires safe HTTPS media and restricts embeds to YouTube hosts", () => {
  for (const mediaUrl of ["http://media.example.org/a.mp4", "https://user:pass@media.example.org/a.mp4", "javascript:alert(1)"]) {
    assert.throws(() => parseTeacherVideoInput({ ...base, mediaUrl }));
  }
  assert.throws(() => parseTeacherVideoInput({ ...base, kind: "embed", mediaUrl: "https://evil.example/embed/123" }));
  assert.equal(parseTeacherVideoInput({ ...base, kind: "embed", mediaUrl: "https://youtu.be/abcd1234" }).kind, "embed");
});

test("requires source, license, and permission metadata", () => {
  for (const patch of [{ sourceName: "" }, { license: "" }, { permissionNote: "no" }]) {
    assert.throws(() => parseTeacherVideoInput({ ...base, ...patch }));
  }
});
