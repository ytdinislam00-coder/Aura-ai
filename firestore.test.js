const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_101";
const BOB_UID = "bob_uid_202";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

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

test("Unauthenticated user cannot read or write sessions or messages", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("sessions").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("sessions").doc("sess_1").set({
      userId: ALICE_UID,
      title: "Unauthorized",
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Owner can create, list, update, and delete sessions and messages matching Kotlin schema", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const sessionRef = aliceDb.collection("users").doc(ALICE_UID).collection("sessions").doc("sess_1");

  await assertSucceeds(
    sessionRef.set({
      userId: ALICE_UID,
      title: "First AI Chat",
      createdAt: created,
      updatedAt: created,
    })
  );

  // List sessions (matches Kotlin ChatCloudRepository.observeSessions)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("sessions").orderBy("updatedAt", "desc").get()
  );

  // Update session timestamp/title preserving createdAt
  await assertSucceeds(
    sessionRef.update({
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Add message inside existing session
  const msgRef = sessionRef.collection("messages").doc("msg_1");
  await assertSucceeds(
    msgRef.set({
      userId: ALICE_UID,
      sessionId: "sess_1",
      role: "user",
      content: "হ্যালো Aura AI",
      sourceMode: "TEXT",
      errorFlag: false,
      interrupted: false,
      hasImage: false,
      createdAt: new Date(Date.now() - 1000),
    })
  );

  // List messages (matches Kotlin ChatCloudRepository.observeMessages)
  await assertSucceeds(sessionRef.collection("messages").orderBy("createdAt", "asc").get());

  // Delete message & session
  await assertSucceeds(msgRef.delete());
  await assertSucceeds(sessionRef.delete());
});

test("Rejects ghost fields, @DocumentId id injection, immutable field tampering, and orphan messages", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 2000);
  const sessionRef = aliceDb.collection("users").doc(ALICE_UID).collection("sessions").doc("sess_2");

  // Reject extra 'id' field
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("sessions").doc("sess_bad").set({
      id: "sess_bad",
      userId: ALICE_UID,
      title: "Bad Session",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("sessions").doc("sess_future").set({
      userId: ALICE_UID,
      title: "Future Session",
      createdAt: new Date(Date.now() + 60000),
      updatedAt: now,
    })
  );

  // Reject orphan message where parent session does not exist
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("sessions").doc("missing_sess")
      .collection("messages").doc("msg_orphan").set({
        userId: ALICE_UID,
        sessionId: "missing_sess",
        role: "user",
        content: "Orphan",
        sourceMode: "TEXT",
        errorFlag: false,
        interrupted: false,
        hasImage: false,
        createdAt: now,
      })
  );

  await assertSucceeds(
    sessionRef.set({
      userId: ALICE_UID,
      title: "Valid Session",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Reject immutable createdAt modification
  await assertFails(
    sessionRef.update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Cross-user isolation prevents Bob from reading or writing Alice's sessions or messages", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    const t = new Date(Date.now() - 5000);
    await db.collection("users").doc(ALICE_UID).collection("sessions").doc("alice_sess").set({
      userId: ALICE_UID,
      title: "Alice Private Chat",
      createdAt: t,
      updatedAt: t,
    });
    await db.collection("users").doc(ALICE_UID).collection("sessions").doc("alice_sess")
      .collection("messages").doc("alice_msg").set({
        userId: ALICE_UID,
        sessionId: "alice_sess",
        role: "user",
        content: "Secret",
        sourceMode: "TEXT",
        errorFlag: false,
        interrupted: false,
        hasImage: false,
        createdAt: t,
      });
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("sessions").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("sessions").doc("alice_sess").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("sessions").doc("alice_sess").delete());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("sessions").doc("alice_sess")
      .collection("messages").get()
  );
});
