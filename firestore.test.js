const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";
const CHARLIE_UID = "charlie_789";
const ADMIN_UID = "admin_001";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastDate(msOffset = 5000) {
  return new Date(Date.now() - msOffset);
}

function futureDate(msOffset = 120000) {
  return new Date(Date.now() + msOffset);
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

async function seedUsers() {
  const created = pastDate(20000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("admins").doc(ADMIN_UID).set({ uid: ADMIN_UID });
    for (const [uid, name] of [
      [ALICE_UID, "Alice Walid"],
      [BOB_UID, "Bob Tariq"],
      [CHARLIE_UID, "Charlie Karim"],
    ]) {
      await db.collection("users").doc(uid).set({
        uid,
        displayName: name,
        city: "الجزائر",
        bio: "",
        languages: ["العربية"],
        role: "student",
        isTeacher: false,
        createdAt: created,
        updatedAt: created,
      });
      await db.collection("publicProfiles").doc(uid).set({
        uid,
        displayName: name,
        city: "الجزائر",
        listed: true,
        createdAt: created,
        updatedAt: created,
      });
    }
  });
}

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("publicProfiles").get());
  await assertFails(unauthDb.collection("conversations").get());
  await assertFails(unauthDb.collection("curriculumNodes").where("status", "==", "published").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "Hacker",
      city: "",
      bio: "",
      languages: ["العربية"],
      role: "student",
      isTeacher: false,
      createdAt: pastDate(),
      updatedAt: pastDate(),
    })
  );
});

test("User registration & profile updates enforce role immutability, timestamps, and PII isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = pastDate();

  // Reject self-assigned teacher/admin role on create
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "Alice Admin",
      city: "",
      bio: "",
      languages: ["العربية"],
      role: "admin",
      isTeacher: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Reject tampered future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "Alice",
      city: "",
      bio: "",
      languages: ["العربية"],
      role: "student",
      isTeacher: false,
      createdAt: futureDate(),
      updatedAt: now,
    })
  );

  // Valid create matching AuthScreen.ensureUserProfileDocuments
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "Alice",
      city: "",
      bio: "",
      languages: ["العربية"],
      role: "student",
      isTeacher: false,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Valid publicProfile create matching AuthScreen
  await assertSucceeds(
    aliceDb.collection("publicProfiles").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "Alice",
      city: "",
      listed: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Valid partial update matching SocialAcademyRepository.saveProfile
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Alice Updated",
      city: "وهران",
      bio: "طالبة في الأكاديمية",
      languages: ["العربية", "الفرنسية"],
      updatedAt: pastDate(1000),
    })
  );

  // Reject role escalation or ghost field on update
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      role: "admin",
      updatedAt: pastDate(1000),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isVerified: true,
      updatedAt: pastDate(1000),
    })
  );

  // Bob cannot read Alice's private user document, but can read publicProfiles
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertSucceeds(bobDb.collection("publicProfiles").doc(ALICE_UID).get());
  await assertSucceeds(
    bobDb.collection("publicProfiles")
      .where("listed", "==", true)
      .limit(100)
      .get()
  );
  await assertFails(bobDb.collection("publicProfiles").get());
});

test("Friend requests, atomic friend acceptance, and removal enforce integrity", async () => {
  await seedUsers();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const now = pastDate(10000);
  const reqId = `${ALICE_UID}_${BOB_UID}`;

  // Cannot forge friend edge without accepted request
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("friends").doc(BOB_UID).set({
      friendUid: BOB_UID,
      requestId: reqId,
      status: "accepted",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Alice sends friend request to Bob
  await assertSucceeds(
    aliceDb.collection("friendRequests").doc(reqId).set({
      fromUid: ALICE_UID,
      toUid: BOB_UID,
      status: "pending",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Alice cannot self-accept her own outgoing request
  await assertFails(
    aliceDb.collection("friendRequests").doc(reqId).update({
      status: "accepted",
      updatedAt: pastDate(500),
    })
  );

  // Charlie cannot read Alice<->Bob friend request
  await assertFails(charlieDb.collection("friendRequests").doc(reqId).get());

  // Query parity: toUid & fromUid queries succeed; unfiltered list fails
  await assertSucceeds(bobDb.collection("friendRequests").where("toUid", "==", BOB_UID).get());
  await assertSucceeds(aliceDb.collection("friendRequests").where("fromUid", "==", ALICE_UID).get());
  await assertFails(bobDb.collection("friendRequests").get());

  // Bob accepts friend request atomically via batch (mirroring SocialAcademyRepository.acceptFriendRequest)
  const acceptTime = pastDate(500);
  const batch = bobDb.batch();
  batch.update(bobDb.collection("friendRequests").doc(reqId), {
    status: "accepted",
    updatedAt: acceptTime,
  });
  batch.set(bobDb.collection("users").doc(BOB_UID).collection("friends").doc(ALICE_UID), {
    friendUid: ALICE_UID,
    requestId: reqId,
    status: "accepted",
    createdAt: acceptTime,
    updatedAt: acceptTime,
  });
  batch.set(bobDb.collection("users").doc(ALICE_UID).collection("friends").doc(BOB_UID), {
    friendUid: BOB_UID,
    requestId: reqId,
    status: "accepted",
    createdAt: acceptTime,
    updatedAt: acceptTime,
  });
  await assertSucceeds(batch.commit());

  // Friend list query on user subcollection
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("friends").get());
  await assertFails(charlieDb.collection("users").doc(ALICE_UID).collection("friends").get());

  // Remove friend
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("friends").doc(BOB_UID).delete()
  );
});

test("Statuses enforce 28h bounds and viewerUids allowlist queries", async () => {
  await seedUsers();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();

  const created = pastDate(1000);
  const expires28h = new Date(Date.now() + 28 * 3600 * 1000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("statuses").doc("st_1").set({
      ownerUid: ALICE_UID,
      text: "حالة تجريبية لمدة 28 ساعة",
      viewerUids: [ALICE_UID, BOB_UID],
      createdAt: created,
      expiresAt: expires28h,
    })
  );

  // Excessive expiry (>29h) fails
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("statuses").doc("st_bad").set({
      ownerUid: ALICE_UID,
      text: "حالة أطول من المسموح",
      viewerUids: [ALICE_UID],
      createdAt: created,
      expiresAt: new Date(Date.now() + 40 * 3600 * 1000),
    })
  );

  // Own statuses query
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("statuses").where("ownerUid", "==", ALICE_UID).get()
  );
  // Friend statuses query (Bob is in viewerUids; Charlie is not)
  await assertSucceeds(
    bobDb.collection("users").doc(ALICE_UID).collection("statuses").where("viewerUids", "array-contains", BOB_UID).get()
  );
  await assertFails(
    charlieDb.collection("users").doc(ALICE_UID).collection("statuses").where("viewerUids", "array-contains", BOB_UID).get()
  );
});

test("Conversations, atomic messages, presence, typing, and receipts enforce membership", async () => {
  await seedUsers();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const now = pastDate(5000);
  const convId = "direct_alice_bob";

  await assertSucceeds(
    aliceDb.collection("conversations").doc(convId).set({
      type: "direct",
      participants: [ALICE_UID, BOB_UID],
      admins: [],
      status: "active",
      lastMessage: "",
      lastMessageId: "",
      lastSenderUid: "",
      createdAt: now,
      lastMessageAt: now,
    })
  );

  // Unfiltered conversation list fails; filtered participants query succeeds
  await assertFails(aliceDb.collection("conversations").get());
  await assertSucceeds(
    aliceDb.collection("conversations").where("participants", "array-contains", ALICE_UID).limit(50).get()
  );
  // Non-member Charlie cannot read conversation
  await assertFails(charlieDb.collection("conversations").doc(convId).get());

  // Atomic batch send message matching FirebaseChatRepository.sendMessage
  const msgTime = pastDate(1000);
  const msgRef = aliceDb.collection("conversations").doc(convId).collection("messages").doc("msg_1");
  const convRef = aliceDb.collection("conversations").doc(convId);
  const batch = aliceDb.batch();
  batch.set(msgRef, {
    senderUid: ALICE_UID,
    type: "text",
    text: "السلام عليكم",
    createdAt: msgTime,
  });
  batch.update(convRef, {
    lastMessage: "السلام عليكم",
    lastMessageId: "msg_1",
    lastMessageAt: msgTime,
    lastSenderUid: ALICE_UID,
  });
  await assertSucceeds(batch.commit());

  // Bob can query messages; Charlie cannot
  await assertSucceeds(
    bobDb.collection("conversations").doc(convId).collection("messages").orderBy("createdAt", "desc").limit(50).get()
  );
  await assertFails(
    charlieDb.collection("conversations").doc(convId).collection("messages").get()
  );

  // Signals: presence, typing, delivery/read receipts
  await assertSucceeds(
    bobDb.collection("conversations").doc(convId).collection("presence").doc(BOB_UID).set({
      uid: BOB_UID,
      isOnline: true,
      lastSeenAt: msgTime,
      updatedAt: msgTime,
    })
  );
  await assertSucceeds(
    bobDb.collection("conversations").doc(convId).collection("typing").doc(BOB_UID).set({
      uid: BOB_UID,
      isTyping: true,
      updatedAt: msgTime,
    })
  );
  await assertSucceeds(
    bobDb.collection("conversations").doc(convId).collection("readReceipts").doc(BOB_UID).set({
      uid: BOB_UID,
      lastReadAt: msgTime,
      lastReadMessageId: "msg_1",
    })
  );
  // Alice cannot write Bob's presence doc
  await assertFails(
    aliceDb.collection("conversations").doc(convId).collection("presence").doc(BOB_UID).set({
      uid: BOB_UID,
      isOnline: false,
      lastSeenAt: msgTime,
      updatedAt: msgTime,
    })
  );
});

test("Reels, teacherApplications, curriculumNodes, courses, and calls enforce roles and ownership", async () => {
  await seedUsers();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const adminDb = testEnv.authenticatedContext(ADMIN_UID).firestore();
  const now = pastDate(3000);

  // Alice submits pending reel
  await assertSucceeds(
    aliceDb.collection("reels").doc("reel_1").set({
      ownerUid: ALICE_UID,
      caption: "درس رياضيات",
      contentType: "video/mp4",
      storagePath: `reels/${ALICE_UID}/reel_1.mp4`,
      status: "pending",
      likesCount: 0,
      commentsCount: 0,
      durationSec: 0,
      createdAt: now,
      updatedAt: now,
    })
  );
  // Bob cannot list pending reels; Alice can list own reels
  await assertFails(bobDb.collection("reels").where("status", "==", "pending").get());
  await assertSucceeds(aliceDb.collection("reels").where("ownerUid", "==", ALICE_UID).get());
  // Alice cannot self-approve reel; Admin can
  await assertFails(aliceDb.collection("reels").doc("reel_1").update({ status: "approved", updatedAt: pastDate(500) }));
  await assertSucceeds(adminDb.collection("reels").doc("reel_1").update({ status: "approved", reviewNote: "مناسب", updatedAt: pastDate(500) }));
  // Now Bob can query approved reels
  await assertSucceeds(bobDb.collection("reels").where("status", "==", "approved").get());

  // Teacher application workflow
  await assertSucceeds(
    aliceDb.collection("teacherApplications").doc(ALICE_UID).set({
      uid: ALICE_UID,
      fullName: "أليس وليد",
      proofUrl: "https://example.edu/cert.pdf",
      subjectIds: ["math_1"],
      levelIds: ["high_1"],
      status: "pending",
      reviewNote: "",
      createdAt: now,
      updatedAt: now,
    })
  );
  // Non-admin cannot list pending teacher applications
  await assertFails(bobDb.collection("teacherApplications").where("status", "==", "pending").get());
  await assertSucceeds(adminDb.collection("teacherApplications").where("status", "==", "pending").get());

  // Admin approves Alice -> teacher
  const reviewTime = pastDate(500);
  const reviewBatch = adminDb.batch();
  reviewBatch.update(adminDb.collection("teacherApplications").doc(ALICE_UID), {
    status: "approved",
    reviewNote: "تم التحقق",
    updatedAt: reviewTime,
  });
  reviewBatch.update(adminDb.collection("users").doc(ALICE_UID), {
    role: "teacher",
    isTeacher: true,
    updatedAt: reviewTime,
  });
  await assertSucceeds(reviewBatch.commit());

  // Approved teacher Alice can publish teacherProfile; non-teacher Bob cannot
  await assertSucceeds(
    aliceDb.collection("teacherProfiles").doc(ALICE_UID).set({
      uid: ALICE_UID,
      displayName: "أ. أليس وليد",
      headline: "أستاذ معتمد",
      bio: "أستاذة رياضيات بخبرة تتجاوز ثماني سنوات في التعليم الثانوي.",
      subjectIds: ["math_1"],
      levelIds: ["high_1"],
      published: true,
      createdAt: reviewTime,
      updatedAt: reviewTime,
    })
  );
  await assertFails(
    bobDb.collection("teacherProfiles").doc(BOB_UID).set({
      uid: BOB_UID,
      displayName: "بـوب",
      headline: "أستاذ معتمد",
      bio: "محاولة إنشاء ملف أستاذ دون اعتماد رسمي من الإدارة.",
      subjectIds: ["math_1"],
      levelIds: ["high_1"],
      published: true,
      createdAt: reviewTime,
      updatedAt: reviewTime,
    })
  );

  // Published academy queries work; direct client writes rejected
  await assertSucceeds(bobDb.collection("curriculumNodes").where("status", "==", "published").get());
  await assertSucceeds(bobDb.collection("courses").where("published", "==", true).get());
  await assertSucceeds(bobDb.collection("teacherContent").where("published", "==", true).get());
  await assertSucceeds(bobDb.collection("teacherProfiles").where("published", "==", true).get());
  await assertSucceeds(bobDb.collection("teacherLiveSessions").where("status", "in", ["scheduled", "live"]).get());
  await assertSucceeds(bobDb.collection("calls").where("callerUid", "==", BOB_UID).get());
  await assertSucceeds(bobDb.collection("calls").where("calleeUid", "==", BOB_UID).get());
  await assertFails(bobDb.collection("curriculumNodes").doc("n1").set({ type: "level", nameAr: "fake", order: 1, status: "published" }));
});
