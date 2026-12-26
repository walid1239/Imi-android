const test = require("node:test");
const assert = require("node:assert/strict");
const { cleanupAccountData } = require("../lib/shared/accountDeletion.js");

function makeHarness({ failStorage = false, failFirstRecursiveDelete = false } = {}) {
  const state = {
    storageDeleteCalls: 0,
    storageObjectsDeleted: 0,
    recursiveDeleteCalls: 0,
    documentDeleteCalls: 0,
    batchCommits: 0,
    failStorage,
    failFirstRecursiveDelete,
  };
  const refs = new Map();
  function ref(path) {
    if (!refs.has(path)) {
      refs.set(path, {
        path,
        async get() {
          return { id: path.split("/").at(-1), exists: false, ref: this, get: () => undefined };
        },
        async delete() { state.documentDeleteCalls += 1; },
      });
    }
    return refs.get(path);
  }

  const conversation = {
    id: "direct_123",
    ref: ref("conversations/direct_123"),
    get(field) {
      if (field === "participants") return ["teacher_123"];
      if (field === "type") return "direct";
      return undefined;
    },
  };
  const emptySnapshot = { docs: [] };
  const queryFor = name => ({
    where() { return this; },
    async get() { return name === "conversations" ? { docs: [conversation] } : emptySnapshot; },
    doc(id) { return ref(`${name}/${id}`); },
  });

  const db = {
    collection(name) { return queryFor(name); },
    collectionGroup() { return queryFor("collectionGroup"); },
    doc(path) { return ref(path); },
    batch() {
      return {
        delete() {},
        update() {},
        async commit() { state.batchCommits += 1; },
      };
    },
    async recursiveDelete(documentRef) {
      state.recursiveDeleteCalls += 1;
      if (state.failFirstRecursiveDelete) {
        state.failFirstRecursiveDelete = false;
        throw new Error("simulated Firestore interruption");
      }
      state.documentDeleteCalls += 1;
      return documentRef.path;
    },
  };

  const storedFile = {
    name: "users/teacher_123/avatar.png",
    async delete() {
      state.storageDeleteCalls += 1;
      if (state.failStorage) throw new Error("simulated Storage outage");
      if (state.storageObjectsDeleted === 0) state.storageObjectsDeleted += 1;
    },
  };
  const bucket = {
    async getFiles({ prefix }) {
      return [prefix === "users/teacher_123/" && state.storageObjectsDeleted === 0 ? [storedFile] : []];
    },
    file(path) { return { ...storedFile, name: path }; },
  };

  return { db, bucket, state };
}

test("account cleanup can resume after a mid-cleanup Firestore failure without deleting Storage objects twice", async () => {
  const harness = makeHarness({ failFirstRecursiveDelete: true });

  await assert.rejects(
    cleanupAccountData(harness.db, harness.bucket, "teacher_123"),
    /simulated Firestore interruption/,
  );
  assert.equal(harness.state.storageObjectsDeleted, 1);
  assert.equal(harness.state.recursiveDeleteCalls, 1);

  await cleanupAccountData(harness.db, harness.bucket, "teacher_123");
  assert.equal(harness.state.storageObjectsDeleted, 1);
  assert.equal(harness.state.recursiveDeleteCalls, 3);
  assert.ok(harness.state.documentDeleteCalls > 0);
});

test("account cleanup does not swallow Storage deletion errors or begin Firestore mutation", async () => {
  const harness = makeHarness({ failStorage: true });

  await assert.rejects(
    cleanupAccountData(harness.db, harness.bucket, "teacher_123"),
    /simulated Storage outage/,
  );
  assert.equal(harness.state.storageDeleteCalls, 1);
  assert.equal(harness.state.recursiveDeleteCalls, 0);
  assert.equal(harness.state.documentDeleteCalls, 0);
  assert.equal(harness.state.batchCommits, 0);
});

test("account cleanup removes phoneDirectory, teacherPages, liveReplayConsents, liveRecordingAssets, and Academy/Voice rate limits", async () => {
  const { createHash } = require("node:crypto");
  const phoneHash = "a".repeat(64);
  const deletedPaths = new Set();
  const refs = new Map();
  const makeRef = path => {
    if (!refs.has(path)) {
      refs.set(path, {
        path,
        async get() {
          if (path === "users/teacher_456") {
            return { id: "teacher_456", exists: true, ref: this, get: f => (f === "phoneHash" ? phoneHash : undefined) };
          }
          if (path === "publicProfiles/teacher_456") {
            return { id: "teacher_456", exists: true, ref: this, get: f => (f === "usernameLower" ? "prof_ali" : undefined) };
          }
          return { id: path.split("/").at(-1), exists: false, ref: this, get: () => undefined };
        },
        async delete() { deletedPaths.add(path); },
      });
    }
    return refs.get(path);
  };
  const makeSnap = (name, id) => ({ id, ref: makeRef(`${name}/${id}`), get: () => undefined });
  const db = {
    collection(name) {
      return {
        where() { return this; },
        async get() {
          if (name === "liveReplayConsents") return { docs: [makeSnap(name, "c1")] };
          if (name === "liveRecordingAssets") return { docs: [makeSnap(name, "a1")] };
          return { docs: [] };
        },
        doc(id) { return makeRef(`${name}/${id}`); },
      };
    },
    collectionGroup() {
      return { where() { return this; }, async get() { return { docs: [] }; } };
    },
    doc(path) { return makeRef(path); },
    batch() {
      const pending = [];
      return {
        delete(r) { pending.push(r.path); },
        update() {},
        async commit() { for (const p of pending) deletedPaths.add(p); },
      };
    },
    async recursiveDelete(r) { deletedPaths.add(r.path); },
  };

  await cleanupAccountData(db, null, "teacher_456");

  assert.ok(deletedPaths.has("users/teacher_456"));
  assert.ok(deletedPaths.has("publicProfiles/teacher_456"));
  assert.ok(deletedPaths.has("teacherPages/teacher_456"));
  assert.ok(deletedPaths.has("usernames/prof_ali"));
  assert.ok(deletedPaths.has(`phoneDirectory/${phoneHash}`));
  assert.ok(deletedPaths.has("liveReplayConsents/c1"));
  assert.ok(deletedPaths.has("liveRecordingAssets/a1"));
  for (const op of [
    "prepareConversationVoice",
    "submitConversationVoice",
    "upsertAcademyTeacherPage",
    "academyLiveLifecycle",
    "prepareAcademyReplayUpload",
    "confirmAcademyReplayUpload",
    "deleteAcademyOwnReplay",
  ]) {
    const key = createHash("sha256").update(`${op}:teacher_456`).digest("hex");
    assert.ok(deletedPaths.has(`apiRateLimits/${key}`), `missing rate limit cleanup for ${op}`);
  }
});

