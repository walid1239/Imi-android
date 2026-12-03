const test = require("node:test");
const assert = require("node:assert/strict");
const { createHash } = require("node:crypto");
const { cleanupAccountData } = require("../lib/shared/accountDeletion.js");

function makeHarness({ failStorage = false, failFirstRecursiveDelete = false } = {}) {
  const state = {
    storageDeleteCalls: 0,
    storageObjectsDeleted: 0,
    recursiveDeleteCalls: 0,
    documentDeleteCalls: 0,
    deletedPaths: [],
    recursiveDeletedPaths: [],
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
          return { id: path.split("/").at(-1), exists: path.startsWith("conversations/direct_") && path !== "conversations/direct_123", ref: this, get: () => undefined };
        },
        async delete() { state.documentDeleteCalls += 1; state.deletedPaths.push(path); },
        collection(name) {
          return queryFor(`${path}/${name}`);
        },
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
  const groupConversation = {
    id: "group_123",
    ref: ref("conversations/group_123"),
    get(field) {
      if (field === "participants") return ["teacher_123", "student_123"];
      if (field === "type") return "group";
      if (field === "admins") return ["teacher_123"];
      if (field === "ownerUid") return "teacher_123";
      return undefined;
    },
  };
  const incomingBlockedRef = {
    id: "teacher_123",
    ref: ref("users/other_user/blockedUsers/teacher_123"),
    get: () => undefined,
  };
  const outgoingBlockedRef = {
    id: "blocked_target",
    ref: ref("users/teacher_123/blockedUsers/blocked_target"),
    get: () => undefined,
  };
  const emptySnapshot = { docs: [] };
  const queryFor = name => ({
    where() { return this; },
    async get() {
      if (name === "conversations") return { docs: [conversation, groupConversation] };
      if (name === "collectionGroup/blockedUsers") return { docs: [incomingBlockedRef] };
      if (name === "users/teacher_123/blockedUsers") return { docs: [outgoingBlockedRef] };
      return emptySnapshot;
    },
    doc(id) { return ref(name + "/" + id); },
  });

  const db = {
    collection(name) { return queryFor(name); },
    collectionGroup(name) { return queryFor("collectionGroup/" + name); },
    doc(path) { return ref(path); },
    batch() {
      return {
        delete(documentRef) { state.deletedPaths.push(documentRef.path); },
        update() {},
        async commit() { state.batchCommits += 1; },
      };
    },
    async recursiveDelete(documentRef) {
      state.recursiveDeleteCalls += 1;
      state.recursiveDeletedPaths.push(documentRef.path);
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
  assert.equal(harness.state.recursiveDeleteCalls, 3);

  await cleanupAccountData(harness.db, harness.bucket, "teacher_123");
  assert.equal(harness.state.storageObjectsDeleted, 1);
  assert.equal(harness.state.recursiveDeleteCalls, 7);
  assert.ok(harness.state.documentDeleteCalls > 0);
  for (const name of ["readReceipts", "deliveryReceipts", "presence", "typing"]) {
    assert.ok(harness.state.deletedPaths.includes(`conversations/group_123/${name}/teacher_123`));
  }
  assert.ok(harness.state.deletedPaths.includes("statusRateLimits/teacher_123"));
  const chatPushRateLimitId = createHash("sha256").update("sendChatPush:teacher_123").digest("hex");
  assert.ok(harness.state.deletedPaths.includes(`apiRateLimits/${chatPushRateLimitId}`));
  const blockedDirectDeletes = harness.state.recursiveDeletedPaths.filter(path =>
    path.startsWith("conversations/direct_") && path !== "conversations/direct_123"
  );
  assert.equal(new Set(blockedDirectDeletes).size, 2, "both incoming and outgoing blocked direct chats must be deleted");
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
