const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_12345";
const BOB_UID = "bob_uid_67890";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validProfilePayload(uid, ts) {
  return {
    userId: uid,
    displayName: "Alice Director",
    photoUrl: "https://example.com/alice.png",
    createdAt: ts,
    updatedAt: ts,
  };
}

function validProjectPayload(uid, ts) {
  return {
    userId: uid,
    title: "Neo-Tokyo Trailer",
    aspectRatioTag: "16:9",
    clips: [
      {
        clipId: "clip-1",
        name: "Apertura",
        durationSec: 4.5,
        startTrimSec: 0.0,
        endTrimSec: 4.5,
        filter: "CINEMATIC",
        speed: 1.0,
        volume: 1.0,
        stockScene: "NEON_PULSE",
        transitionIn: "NONE",
      },
    ],
    textOverlays: [
      {
        overlayId: "txt-1",
        text: "CREA TU HISTORIA",
        startTimeSec: 0.0,
        endTimeSec: 2.5,
        textColorHex: 0xffffffff,
        fontSizeSp: 22,
        animation: "POP",
        positionYPercent: 0.3,
      },
    ],
    stickers: [],
    audioTrack: {
      trackId: "track_synth",
      title: "Synthwave Sunset",
      artist: "VideoCraft Beats",
      genre: "Lo-Fi Electronic",
      durationSec: 30.0,
      bpm: 128,
      volume: 0.8,
      muted: false,
      noteFrequencies: [261, 329, 392, 523],
    },
    exported: false,
    createdAt: ts,
    updatedAt: ts,
  };
}

function validMoviePayload(uid, ts) {
  return {
    userId: uid,
    title: "CHRONOS NEO-TOKYO",
    tagline: "La verdad es el arma más peligrosa.",
    synopsis: "Una detective androide busca respuestas bajo la lluvia de neón.",
    originalPrompt: "Detective androide en Neo-Tokyo",
    genre: "SCI_FI",
    productionType: "CINEMATIC_TRAILER",
    aspectRatioTag: "16:9",
    director: "Firebase AI • Gemini 3.8 + Nano Banana 2.1",
    scenes: [
      {
        sceneId: "scene-1",
        sceneNumber: 1,
        actName: "Prólogo",
        visualPrompt: "Ciudad futurista bajo lluvia de neón",
        shotType: "Plano General",
        cameraMotion: "SLOW_ZOOM_IN",
        atmosphere: "CYBER_RAIN",
        speaker: "NARRADOR",
        dialogue: "Todo comenzó esa noche.",
        durationSec: 6.0,
        primaryColorHex: 0xff0f2027,
        secondaryColorHex: 0xff203a43,
        filter: "CINEMATIC",
      },
    ],
    exported: false,
    createdAt: ts,
    updatedAt: ts,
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

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const past = new Date(Date.now() - 5000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).set(validProfilePayload(ALICE_UID, past)));
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("projects").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("projects").doc("proj-1").set(validProjectPayload(ALICE_UID, past)));
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("movies").get());
  await assertFails(unauthDb.collection("unknown_collection").doc("doc-1").get());
});

test("User profile: owner can create, read, and partially update; cross-user and ghost fields denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set(validProfilePayload(ALICE_UID, created))
  );
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).get());
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Alice Updated",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // List on /users is denied
  await assertFails(aliceDb.collection("users").get());
  // Cross-user read/write denied
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).update({ displayName: "Hacked", updatedAt: new Date(Date.now() - 500) }));
  // Shadow/ghost field denied on create
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set({
      ...validProfilePayload(ALICE_UID, created),
      isAdmin: true,
    })
  );
  // Future timestamp denied
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Future",
      updatedAt: new Date(Date.now() + 60000),
    })
  );
  // Immutable createdAt mutation denied
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Projects: owner CRUD and list succeed; invalid ID, extra @DocumentId, cross-user, and bad ratio fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const projectsRef = aliceDb.collection("users").doc(ALICE_UID).collection("projects");

  // Empty list allowed
  await assertSucceeds(projectsRef.get());

  // Create valid project (no `id` key)
  await assertSucceeds(projectsRef.doc("proj-1").set(validProjectPayload(ALICE_UID, created)));
  await assertSucceeds(projectsRef.doc("proj-1").get());
  await assertSucceeds(projectsRef.orderBy("updatedAt", "desc").get());

  // Partial update allowed
  await assertSucceeds(
    projectsRef.doc("proj-1").update({
      title: "Neo-Tokyo Director Cut",
      exported: true,
      exportedUri: "content://media/video/123",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject `@DocumentId` `id` field inside payload
  await assertFails(
    projectsRef.doc("proj-2").set({
      id: "proj-2",
      ...validProjectPayload(ALICE_UID, created),
    })
  );

  // Reject invalid aspect ratio
  await assertFails(
    projectsRef.doc("proj-3").set({
      ...validProjectPayload(ALICE_UID, created),
      aspectRatioTag: "99:1",
    })
  );

  // Reject ghost field
  await assertFails(
    projectsRef.doc("proj-1").update({
      title: "Sneaky",
      role: "admin",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject immutable createdAt edit
  await assertFails(
    projectsRef.doc("proj-1").update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject oversized title
  await assertFails(
    projectsRef.doc("proj-1").update({
      title: "x".repeat(250),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject cross-user read, list, update, delete
  const bobAliceProjects = bobDb.collection("users").doc(ALICE_UID).collection("projects");
  await assertFails(bobAliceProjects.doc("proj-1").get());
  await assertFails(bobAliceProjects.get());
  await assertFails(bobAliceProjects.doc("proj-1").update({ title: "Hijacked", updatedAt: new Date(Date.now() - 500) }));
  await assertFails(bobAliceProjects.doc("proj-1").delete());

  // Reject spoofed userId on create
  await assertFails(
    bobDb.collection("users").doc(BOB_UID).collection("projects").doc("spoof-1").set(
      validProjectPayload(ALICE_UID, created)
    )
  );

  // Owner delete succeeds
  await assertSucceeds(projectsRef.doc("proj-1").delete());
});

test("Movies: owner CRUD and list succeed; cross-user and oversized scenes fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const moviesRef = aliceDb.collection("users").doc(ALICE_UID).collection("movies");

  await assertSucceeds(moviesRef.get());
  await assertSucceeds(moviesRef.doc("movie-1").set(validMoviePayload(ALICE_UID, created)));
  await assertSucceeds(
    moviesRef.doc("movie-1").update({
      title: "CHRONOS REBORN",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Cross-user access denied
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("movies").doc("movie-1").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("movies").get());

  // Oversized scenes list (> 20) rejected
  const tooManyScenes = Array.from({ length: 21 }, (_, idx) => ({ sceneNumber: idx + 1 }));
  await assertFails(
    moviesRef.doc("movie-2").set({
      ...validMoviePayload(ALICE_UID, created),
      scenes: tooManyScenes,
    })
  );

  // Delete allowed by owner
  await assertSucceeds(moviesRef.doc("movie-1").delete());
});

test("videoQuota and videoJobs: owner can read; all client writes and cross-user reads denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const aliceQuotaRef = aliceDb.collection("users").doc(ALICE_UID).collection("videoQuota").doc("2026-12-28");
  const aliceJobsRef = aliceDb.collection("users").doc(ALICE_UID).collection("videoJobs");

  // Client writes strictly denied (server-only via Admin SDK)
  await assertFails(aliceQuotaRef.set({ usedCount: 0, dailyLimit: 2 }));
  await assertFails(aliceJobsRef.doc("job-1").set({ userId: ALICE_UID, status: "COMPLETED" }));

  // Owner reads/list allowed (empty docs allowed)
  await assertSucceeds(aliceQuotaRef.get());
  await assertSucceeds(aliceJobsRef.get());
  await assertSucceeds(aliceJobsRef.doc("job-1").get());

  // List on videoQuota denied
  await assertFails(aliceDb.collection("users").doc(ALICE_UID).collection("videoQuota").get());

  // Cross-user reads denied
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("videoQuota").doc("2026-12-28").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("videoJobs").get());

  // Monthly quota and subscription: owner get allowed; list, writes, and cross-user reads denied
  const aliceMonthlyRef = aliceDb.collection("users").doc(ALICE_UID).collection("videoMonthlyQuota").doc("2026-12");
  const aliceSubRef = aliceDb.collection("users").doc(ALICE_UID).collection("subscription").doc("current");
  await assertFails(aliceMonthlyRef.set({ usedCount: 0, monthlyLimit: 35 }));
  await assertFails(aliceSubRef.set({ planId: "PRO", monthlyLimit: 35 }));
  await assertSucceeds(aliceMonthlyRef.get());
  await assertSucceeds(aliceSubRef.get());
  await assertFails(aliceDb.collection("users").doc(ALICE_UID).collection("videoMonthlyQuota").get());
  await assertFails(aliceDb.collection("users").doc(ALICE_UID).collection("subscription").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("videoMonthlyQuota").doc("2026-12").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("subscription").doc("current").get());
});

