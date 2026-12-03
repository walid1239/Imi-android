const { applicationDefault, initializeApp } = require("firebase-admin/app");
const { FieldValue, getFirestore } = require("firebase-admin/firestore");

const projectId = process.env.FIREBASE_PROJECT_ID;
const apply = process.argv.includes("--apply");

if (!projectId) {
  throw new Error("Set FIREBASE_PROJECT_ID to the Firebase project you own.");
}

initializeApp({ credential: applicationDefault(), projectId });
const db = getFirestore();

async function main() {
  let cursor = null;
  let scanned = 0;
  let changed = 0;

  while (true) {
    let query = db.collection("conversations")
      .where("status", "==", "blocked")
      .orderBy("__name__")
      .limit(400);
    if (cursor) query = query.startAfter(cursor);
    const page = await query.get();
    if (page.empty) break;

    const batch = db.batch();
    let pageChanges = 0;
    for (const snapshot of page.docs) {
      scanned += 1;
      const participants = snapshot.get("participants");
      if (!Array.isArray(participants) || participants.length === 0) continue;
      pageChanges += 1;
      changed += 1;
      if (apply) {
        batch.update(snapshot.ref, {
          participants: [],
          lastMessage: "",
          lastMessageId: FieldValue.delete(),
          lastSenderUid: FieldValue.delete(),
          updatedAt: FieldValue.serverTimestamp(),
        });
      }
    }

    if (apply && pageChanges > 0) await batch.commit();
    cursor = page.docs[page.docs.length - 1];
    if (page.size < 400) break;
  }

  process.stdout.write(JSON.stringify({
    projectId,
    mode: apply ? "apply" : "dry-run",
    scannedBlockedConversations: scanned,
    conversationsToUpdate: changed,
    applied: apply ? changed : 0,
  }, null, 2) + "\n");
}

main().catch(error => {
  process.stderr.write(String(error?.stack || error) + "\n");
  process.exitCode = 1;
});
