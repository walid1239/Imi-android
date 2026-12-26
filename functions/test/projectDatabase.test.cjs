const {test} = require("node:test");
const assert = require("node:assert/strict");
const { readFileSync } = require("node:fs");
const { resolve } = require("node:path");
const { PROJECT_DATABASE_ID, DATABASE_ID } = require("../lib/projectDatabase.js");
test("Firestore database matches deployment config, client defaults and local emulator mode", () => {
  const read = path => readFileSync(resolve(__dirname, "../..", path), "utf8");
  assert.equal(PROJECT_DATABASE_ID, JSON.parse(read("firebase.json")).firestore.database);
  assert.equal(DATABASE_ID, process.env.FIRESTORE_EMULATOR_HOST ? "(default)" : PROJECT_DATABASE_ID);
  for (const file of ["app/src/main/res/values/firebase_applet_config.xml", "web/src/lib/firebase/client.ts", "web/src/lib/server/firebase-project.ts"]) {
    assert.ok(read(file).includes(PROJECT_DATABASE_ID), file);
  }
});
