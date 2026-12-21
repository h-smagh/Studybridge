const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_study_1";
const BOB_UID = "bob_study_2";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validNotePayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 1000);
  return {
    userId: uid,
    title: "Cellular Respiration Lecture",
    content: "Glycolysis breaks glucose into pyruvate in the cytoplasm.",
    source: "SAMSUNG_NOTES",
    topic: "Biology",
    importMethod: "PASTE",
    wordCount: 8,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function validSynthesisPayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 1000);
  return {
    userId: uid,
    title: "Cellular Respiration Unified Guide",
    topic: "Biology",
    focusMode: "BALANCED",
    sourceNoteIds: ["note_1", "note_2"],
    sourceNoteTitles: ["Lecture Notes", "NotebookLM Briefing"],
    hasSamsungSource: true,
    hasNotebookSource: true,
    executiveSummary: "Combined guide connecting ATP yields with lecture diagrams.",
    keyConcepts: [
      {
        term: "Glycolysis",
        explanation: "Anaerobic breakdown of glucose to pyruvate.",
        sourceTag: "Both",
      },
    ],
    gapsAndInsights: [
      "NotebookLM lists exact NADH yields missing from handwritten notes.",
    ],
    outlineSections: [
      {
        heading: "1. Glycolysis",
        bullets: ["Occurs in cytosol", "Net 2 ATP"],
      },
    ],
    flashcards: [
      {
        id: "fc_1",
        question: "Where does glycolysis occur?",
        answer: "In the cytoplasm / cytosol.",
        hint: "Outside the mitochondria",
        mastered: false,
      },
    ],
    quizQuestions: [
      {
        question: "What is the net ATP yield of glycolysis?",
        options: ["1 ATP", "2 ATP", "4 ATP", "32 ATP"],
        correctIndex: 1,
        explanation: "4 ATP are produced, 2 consumed -> net 2 ATP.",
      },
    ],
    audioRecapScript: "Welcome to your quick recap on cellular respiration.",
    bestQuizScore: 0,
    quizAttempts: 0,
    masteredCardCount: 0,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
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

test("Unauthenticated users cannot read or write notes or syntheses", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("notes").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("notes")
      .doc("n1")
      .set(validNotePayload(ALICE_UID))
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("syntheses")
      .doc("s1")
      .set(validSynthesisPayload(ALICE_UID))
  );
});

test("Owner can list empty collections, create, partially update, and delete notes", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const notesRef = aliceDb.collection("users").doc(ALICE_UID).collection("notes");

  // Empty list query succeeds
  await assertSucceeds(notesRef.get());

  // Valid create (no @DocumentId id field)
  await assertSucceeds(notesRef.doc("note_1").set(validNotePayload(ALICE_UID)));

  // Valid partial update
  await assertSucceeds(
    notesRef.doc("note_1").update({
      title: "Cellular Respiration (Edited)",
      source: "NOTEBOOK_LM",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject ghost field / @DocumentId id key on create
  await assertFails(
    notesRef.doc("note_bad_id").set(validNotePayload(ALICE_UID, { id: "note_bad_id" }))
  );

  // Reject invalid source enum
  await assertFails(
    notesRef.doc("note_bad_src").set(validNotePayload(ALICE_UID, { source: "EVERNOTE" }))
  );

  // Reject future timestamp
  await assertFails(
    notesRef
      .doc("note_future")
      .set(validNotePayload(ALICE_UID, { createdAt: new Date(Date.now() + 60000) }))
  );

  // Reject mutating createdAt or userId
  await assertFails(
    notesRef.doc("note_1").update({
      createdAt: new Date(Date.now() - 200),
      updatedAt: new Date(Date.now() - 200),
    })
  );
  await assertFails(
    notesRef.doc("note_1").update({
      userId: BOB_UID,
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // Valid delete
  await assertSucceeds(notesRef.doc("note_1").delete());
});

test("Cross-user read, list, create, update, and delete are strictly denied", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context
      .firestore()
      .collection("users")
      .doc(BOB_UID)
      .collection("notes")
      .doc("bob_note")
      .set(validNotePayload(BOB_UID));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobNotes = aliceDb.collection("users").doc(BOB_UID).collection("notes");

  await assertFails(bobNotes.get());
  await assertFails(bobNotes.doc("bob_note").get());
  await assertFails(bobNotes.doc("alice_inject").set(validNotePayload(ALICE_UID)));
  await assertFails(bobNotes.doc("bob_note").update({ title: "Hijacked" }));
  await assertFails(bobNotes.doc("bob_note").delete());
});

test("Owner can create syntheses and run allowed action updates while blocking invalid updates", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const synthRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("syntheses");

  await assertSucceeds(synthRef.get());
  await assertSucceeds(
    synthRef.doc("synth_1").set(validSynthesisPayload(ALICE_UID))
  );

  // Action: flashcard mastery update
  await assertSucceeds(
    synthRef.doc("synth_1").update({
      flashcards: [
        {
          id: "fc_1",
          question: "Where does glycolysis occur?",
          answer: "In the cytoplasm / cytosol.",
          hint: "Outside the mitochondria",
          mastered: true,
        },
      ],
      masteredCardCount: 1,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Action: quiz score update
  await assertSucceeds(
    synthRef.doc("synth_1").update({
      bestQuizScore: 100,
      quizAttempts: 1,
      updatedAt: new Date(Date.now() - 400),
    })
  );

  // Reject out-of-range score
  await assertFails(
    synthRef.doc("synth_1").update({
      bestQuizScore: 150,
      quizAttempts: 2,
      updatedAt: new Date(Date.now() - 300),
    })
  );

  // Reject mixing unrelated fields (shadow update)
  await assertFails(
    synthRef.doc("synth_1").update({
      bestQuizScore: 80,
      quizAttempts: 2,
      executiveSummary: "Tampered",
      updatedAt: new Date(Date.now() - 200),
    })
  );
});
