const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_creator_1";
const BOB_UID = "bob_creator_2";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validProjectPayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    topic: "5 AI Tools That Save 10 Hours Every Week",
    language: "hinglish",
    aspectRatio: "9:16",
    viralTitle: "5 Crazy AI Tools You Need Today!",
    description: "Discover 5 AI tools that boost productivity. #ai #shorts #viral",
    viralHashtags: ["#ai", "#shorts", "#viral", "#tech"],
    tags: ["ai tools", "productivity", "shorts"],
    thumbnailHeadline: "5 INSANE AI TOOLS",
    thumbnailPrompt: "Futuristic glowing neon desk with holographic AI icons",
    captionStyle: "NEON",
    captionsEnabled: true,
    voiceRate: 1.0,
    sceneCount: 2,
    totalDurationSec: 10,
    scenes: [
      {
        sceneId: "scene_1",
        narration: "Number one is an automated video studio.",
        caption: "1. AI Video Studio",
        visualPrompt: "Neon studio timeline",
        durationSec: 5,
        motion: "ZOOM_IN",
        transition: "FADE",
      },
      {
        sceneId: "scene_2",
        narration: "Subscribe for more tech hacks.",
        caption: "Subscribe Now!",
        visualPrompt: "Glowing subscribe button",
        durationSec: 5,
        motion: "PAN_RIGHT",
        transition: "SLIDE",
      },
    ],
    status: "DRAFT",
    youtubePrivacy: "private",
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

test("Unauthenticated user cannot read or write projects", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("projects").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("projects").doc("proj_1")
      .set(validProjectPayload(ALICE_UID))
  );
});

test("Owner can create, list, edit, upload, and delete their own project", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const projectsRef = aliceDb.collection("users").doc(ALICE_UID).collection("projects");

  await assertSucceeds(projectsRef.doc("proj_1").set(validProjectPayload(ALICE_UID)));
  await assertSucceeds(projectsRef.get());

  // Partial update while DRAFT -> RENDERED
  await assertSucceeds(
    projectsRef.doc("proj_1").update({
      viralTitle: "Updated Viral Title!",
      status: "RENDERED",
      renderedVideoPath: "/data/user/0/app/cache/videos/proj_1.mp4",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Transition to UPLOADED terminal state
  await assertSucceeds(
    projectsRef.doc("proj_1").update({
      status: "UPLOADED",
      youtubePrivacy: "public",
      youtubeVideoId: "dQw4w9WgXcQ",
      youtubeVideoUrl: "https://youtube.com/watch?v=dQw4w9WgXcQ",
      youtubeChannelTitle: "Tech Creator",
      updatedAt: new Date(Date.now() - 200),
    })
  );

  // Terminal state lock rejects further edits
  await assertFails(
    projectsRef.doc("proj_1").update({
      viralTitle: "Tampered After Upload",
      updatedAt: new Date(Date.now() - 100),
    })
  );

  await assertSucceeds(projectsRef.doc("proj_1").delete());
});

test("Cross-user access and ghost fields are rejected", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("projects").doc("proj_a")
      .set(validProjectPayload(ALICE_UID))
  );

  // Cross-user read & write denied
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("projects").doc("proj_a").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("projects").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("projects").doc("proj_a")
      .update({ viralTitle: "Hijacked", updatedAt: new Date(Date.now() - 100) })
  );

  // Ghost field & explicit id field rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("projects").doc("proj_ghost")
      .set(validProjectPayload(ALICE_UID, { isAdmin: true }))
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("projects").doc("proj_id")
      .set(validProjectPayload(ALICE_UID, { id: "proj_id" }))
  );
});

test("Owner can create a multi-chapter long-form video project", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const longScenes = Array.from({ length: 10 }, (_, idx) => ({
    sceneId: `scene_${idx + 1}`,
    narration: `Chapter ${idx + 1} detailed narration explaining the topic in depth.`,
    caption: `Chapter ${idx + 1}`,
    visualPrompt: `Cinematic chapter ${idx + 1} illustration`,
    durationSec: 25,
    motion: "ZOOM_IN",
    transition: "FADE",
  }));

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("projects").doc("proj_long_1")
      .set(
        validProjectPayload(ALICE_UID, {
          aspectRatio: "16:9",
          sceneCount: 10,
          totalDurationSec: 250,
          scenes: longScenes,
        })
      )
  );
});
