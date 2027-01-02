const { onRequest } = require("firebase-functions/v2/https");
const logger = require("firebase-functions/logger");
const admin = require("firebase-admin");
const { getFirestore, FieldValue } = require("firebase-admin/firestore");
const { GoogleAuth } = require("google-auth-library");
const crypto = require("node:crypto");

admin.initializeApp();

const PROJECT_ID = process.env.GCLOUD_PROJECT || "gen-lang-client-0890796050";
const FUNCTIONS_REGION = "us-east1";
const VERTEX_LOCATION = "us-central1";
const FIRESTORE_DATABASE_ID = "ai-studio-android-videocra-396d6067-acbe-4839-8181-81f6e85c887c";
const STORAGE_BUCKET = process.env.STORAGE_BUCKET || `${PROJECT_ID}.firebasestorage.app`;

// Single video model configuration: Veo 3.1 Fast (720p, 6s, video-only -> ~$0.48 per clip)
const VEO_MODEL = "veo-3.1-fast-generate-001";
const DEFAULT_RESOLUTION = "720p";
const DEFAULT_DURATION_SEC = 6;
const DAILY_VIDEO_LIMIT = 2;
const MAX_IMAGE_BASE64_LENGTH = 8 * 1024 * 1024; // ~6MB raw image limit
const ALLOW_TEST_BILLING = process.env.ALLOW_TEST_BILLING !== "false";

const PLANS = {
  FREE: { planId: "FREE", name: "Gratis", priceCop: 0, monthlyLimit: 0, dailyLimit: 0 },
  BASIC: { planId: "BASIC", name: "Básico", priceCop: 29900, monthlyLimit: 6, dailyLimit: DAILY_VIDEO_LIMIT },
  CREATOR: { planId: "CREATOR", name: "Creador", priceCop: 79900, monthlyLimit: 18, dailyLimit: DAILY_VIDEO_LIMIT },
  PRO: { planId: "PRO", name: "Pro", priceCop: 149900, monthlyLimit: 35, dailyLimit: DAILY_VIDEO_LIMIT },
};

const ALLOWED_ASPECT_RATIOS = new Set(["16:9", "9:16"]);
const ALLOWED_MIME_TYPES = new Set(["image/jpeg", "image/png", "image/webp"]);

const db = getFirestore(admin.app(), FIRESTORE_DATABASE_ID);
const authClient = new GoogleAuth({
  scopes: ["https://www.googleapis.com/auth/cloud-platform"],
});

function getUtcDateKey() {
  return new Date().toISOString().slice(0, 10); // yyyy-MM-dd
}

function getUtcMonthKey() {
  return new Date().toISOString().slice(0, 7); // yyyy-MM
}

function resolveUserPlan(subSnap) {
  if (subSnap && subSnap.exists) {
    const rawId = String(subSnap.data()?.planId || "").toUpperCase();
    if (PLANS[rawId]) {
      return PLANS[rawId];
    }
  }
  // Keep existing test users working out-of-the-box until they explicitly switch plans.
  return PLANS.BASIC;
}

async function requireAuthenticatedUser(req, res) {
  const header = req.headers.authorization || "";
  if (!header.startsWith("Bearer ")) {
    res.status(401).json({ error: "Autenticación requerida (falta token de Firebase Auth)." });
    return null;
  }
  const idToken = header.slice("Bearer ".length).trim();
  if (!idToken) {
    res.status(401).json({ error: "Token de autenticación vacío." });
    return null;
  }
  try {
    return await admin.auth().verifyIdToken(idToken);
  } catch (err) {
    logger.warn("verifyIdToken failed", { message: err?.message });
    res.status(401).json({ error: "Sesión inválida o expirada. Vuelve a iniciar sesión con Google." });
    return null;
  }
}

async function getAccessToken() {
  const client = await authClient.getClient();
  const tokenResponse = await client.getAccessToken();
  const token = typeof tokenResponse === "string" ? tokenResponse : tokenResponse?.token;
  if (!token) {
    throw new Error("No se pudo obtener token OAuth del servicio para Vertex AI.");
  }
  return token;
}

async function chargeQuotaOnSuccess(uid, dateKey, monthKey, jobRef) {
  if (!dateKey) return;
  const effectiveMonthKey = monthKey || dateKey.slice(0, 7);
  const dailyRef = db.collection("users").doc(uid).collection("videoQuota").doc(dateKey);
  const monthlyRef = db.collection("users").doc(uid).collection("videoMonthlyQuota").doc(effectiveMonthKey);
  const subRef = db.collection("users").doc(uid).collection("subscription").doc("current");

  try {
    await db.runTransaction(async (tx) => {
      const jobSnap = await tx.get(jobRef);
      if (!jobSnap.exists) return;
      const jobData = jobSnap.data() || {};
      if (jobData.quotaCharged === true) return;

      const subSnap = await tx.get(subRef);
      const plan = resolveUserPlan(subSnap);
      const dailySnap = await tx.get(dailyRef);
      const monthlySnap = await tx.get(monthlyRef);

      const usedDaily = dailySnap.exists ? Number(dailySnap.data()?.usedCount || 0) : 0;
      const pendingDaily = dailySnap.exists ? Number(dailySnap.data()?.pendingCount || 0) : 0;
      const usedMonthly = monthlySnap.exists ? Number(monthlySnap.data()?.usedCount || 0) : 0;
      const pendingMonthly = monthlySnap.exists ? Number(monthlySnap.data()?.pendingCount || 0) : 0;

      if (jobData.pendingReserved === true) {
        tx.set(
          dailyRef,
          {
            dateKey,
            usedCount: usedDaily + 1,
            pendingCount: Math.max(0, pendingDaily - 1),
            dailyLimit: DAILY_VIDEO_LIMIT,
            updatedAt: FieldValue.serverTimestamp(),
          },
          { merge: true }
        );
        tx.set(
          monthlyRef,
          {
            monthKey: effectiveMonthKey,
            usedCount: usedMonthly + 1,
            pendingCount: Math.max(0, pendingMonthly - 1),
            monthlyLimit: plan.monthlyLimit,
            updatedAt: FieldValue.serverTimestamp(),
          },
          { merge: true }
        );
      } else {
        // Legacy job where daily usedCount was already incremented on start.
        tx.set(
          monthlyRef,
          {
            monthKey: effectiveMonthKey,
            usedCount: usedMonthly + 1,
            monthlyLimit: plan.monthlyLimit,
            updatedAt: FieldValue.serverTimestamp(),
          },
          { merge: true }
        );
      }

      tx.update(jobRef, {
        quotaCharged: true,
        updatedAt: FieldValue.serverTimestamp(),
      });
    });
  } catch (err) {
    logger.error("Failed to charge quota on success", { uid, dateKey, effectiveMonthKey, error: err?.message });
  }
}

async function releaseQuotaOnFailure(uid, dateKey, monthKey, jobRef) {
  if (!dateKey) return;
  const effectiveMonthKey = monthKey || dateKey.slice(0, 7);
  const dailyRef = db.collection("users").doc(uid).collection("videoQuota").doc(dateKey);
  const monthlyRef = db.collection("users").doc(uid).collection("videoMonthlyQuota").doc(effectiveMonthKey);
  try {
    await db.runTransaction(async (tx) => {
      const jobSnap = await tx.get(jobRef);
      if (!jobSnap.exists) return;
      const jobData = jobSnap.data() || {};
      if (jobData.quotaRefunded === true || jobData.quotaCharged === true) {
        return;
      }
      const dailySnap = await tx.get(dailyRef);
      const usedDaily = dailySnap.exists ? Number(dailySnap.data()?.usedCount || 0) : 0;
      const pendingDaily = dailySnap.exists ? Number(dailySnap.data()?.pendingCount || 0) : 0;

      if (jobData.pendingReserved === true) {
        const monthlySnap = await tx.get(monthlyRef);
        const pendingMonthly = monthlySnap.exists ? Number(monthlySnap.data()?.pendingCount || 0) : 0;
        tx.set(
          dailyRef,
          {
            dateKey,
            pendingCount: Math.max(0, pendingDaily - 1),
            dailyLimit: DAILY_VIDEO_LIMIT,
            updatedAt: FieldValue.serverTimestamp(),
          },
          { merge: true }
        );
        tx.set(
          monthlyRef,
          {
            monthKey: effectiveMonthKey,
            pendingCount: Math.max(0, pendingMonthly - 1),
            updatedAt: FieldValue.serverTimestamp(),
          },
          { merge: true }
        );
      } else {
        // Legacy fallback: decrement usedCount that was reserved on start.
        tx.set(
          dailyRef,
          {
            dateKey,
            usedCount: Math.max(0, usedDaily - 1),
            dailyLimit: DAILY_VIDEO_LIMIT,
            updatedAt: FieldValue.serverTimestamp(),
          },
          { merge: true }
        );
      }

      tx.update(jobRef, {
        quotaRefunded: true,
        updatedAt: FieldValue.serverTimestamp(),
      });
    });
  } catch (err) {
    logger.error("Failed to release quota on failure", { uid, dateKey, effectiveMonthKey, error: err?.message });
  }
}

async function buildDownloadUrlFromGcsUri(gcsUri) {
  const match = /^gs:\/\/([^/]+)\/(.+)$/.exec(gcsUri || "");
  if (!match) {
    return null;
  }
  const bucketName = match[1];
  const objectPath = match[2];
  const file = admin.storage().bucket(bucketName).file(objectPath);

  // Use a Firebase Storage download token URL (avoids requiring iam.serviceAccounts.signBlob).
  const [metadata] = await file.getMetadata();
  const existingTokens = metadata?.metadata?.firebaseStorageDownloadTokens;
  let token = existingTokens ? existingTokens.split(",")[0].trim() : "";
  if (!token) {
    token = crypto.randomUUID();
    await file.setMetadata({
      metadata: {
        ...(metadata?.metadata || {}),
        firebaseStorageDownloadTokens: token,
      },
    });
  }
  const encodedPath = encodeURIComponent(objectPath);
  return `https://firebasestorage.googleapis.com/v0/b/${bucketName}/o/${encodedPath}?alt=media&token=${token}`;
}

exports.startImageToVideo = onRequest(
  {
    region: FUNCTIONS_REGION,
    timeoutSeconds: 120,
    memory: "512MiB",
    cors: false,
  },
  async (req, res) => {
    if (req.method !== "POST") {
      res.status(405).json({ error: "Método no permitido. Usa POST." });
      return;
    }

    const decoded = await requireAuthenticatedUser(req, res);
    if (!decoded) return;
    const uid = decoded.uid;

    const body = req.body || {};
    const prompt = String(body.prompt || "").trim().slice(0, 1400);
    const cameraPreset = String(body.cameraPreset || "DOLLY_IN").trim().slice(0, 40);
    const aspectRatio = ALLOWED_ASPECT_RATIOS.has(body.aspectRatio) ? body.aspectRatio : "16:9";
    const mimeType = ALLOWED_MIME_TYPES.has(body.mimeType) ? body.mimeType : "image/jpeg";
    const imageBase64 = String(body.imageBase64 || "").replace(/^data:[^;]+;base64,/, "").trim();
    const generateAudio = body.generateAudio === true;
    const characterName = String(body.characterName || "").trim().slice(0, 80);
    const dialogue = String(body.dialogue || "").trim().replace(/^["“”]+|["“”]+$/g, "").trim();
    const voiceTone = String(body.voiceTone || "").trim().slice(0, 60);
    const ambientSounds = String(body.ambientSounds || "").trim().slice(0, 200);

    if (!imageBase64) {
      res.status(400).json({ error: "Debes seleccionar una imagen válida." });
      return;
    }
    if (imageBase64.length > MAX_IMAGE_BASE64_LENGTH) {
      res.status(413).json({ error: "La imagen es demasiado grande. Intenta con una foto más pequeña." });
      return;
    }
    if (!prompt) {
      res.status(400).json({ error: "Escribe una descripción del movimiento para animar la imagen." });
      return;
    }
    if (generateAudio && dialogue) {
      const words = dialogue.split(/\s+/).filter(Boolean);
      if (words.length > 12) {
        res.status(400).json({
          error: `El diálogo tiene ${words.length} palabras. El máximo permitido es 12 palabras para que quepa en 6 segundos.`,
        });
        return;
      }
    }

    // Guarantee Latin American Spanish quoted dialogue and lip-sync if dialogue is provided separately.
    let finalPrompt = prompt;
    if (generateAudio && dialogue && !finalPrompt.includes(`"${dialogue}"`)) {
      const speaker = characterName || "el personaje";
      const tone = voiceTone || "natural";
      finalPrompt = `${finalPrompt} En español latino, ${speaker} dice con tono ${tone} y labios sincronizados: "${dialogue}".`.slice(0, 1400);
    }
    if (generateAudio && ambientSounds && !finalPrompt.toLowerCase().includes(ambientSounds.toLowerCase())) {
      finalPrompt = `${finalPrompt} Sonidos de fondo: ${ambientSounds}.`.slice(0, 1400);
    }

    const dateKey = getUtcDateKey();
    const monthKey = getUtcMonthKey();
    const jobId = crypto.randomUUID();
    const quotaRef = db.collection("users").doc(uid).collection("videoQuota").doc(dateKey);
    const monthlyRef = db.collection("users").doc(uid).collection("videoMonthlyQuota").doc(monthKey);
    const subRef = db.collection("users").doc(uid).collection("subscription").doc("current");
    const jobRef = db.collection("users").doc(uid).collection("videoJobs").doc(jobId);

    // Reserve a pending slot atomically (usedCount is ONLY deducted once the video succeeds).
    let remainingTodayAfterReserve = 0;
    try {
      remainingTodayAfterReserve = await db.runTransaction(async (tx) => {
        const [subSnap, quotaSnap, monthlySnap] = await Promise.all([
          tx.get(subRef),
          tx.get(quotaRef),
          tx.get(monthlyRef),
        ]);
        const plan = resolveUserPlan(subSnap);
        if (plan.monthlyLimit <= 0) {
          const freeErr = new Error("FREE_PLAN_NO_VIDEO");
          freeErr.code = "FREE_PLAN_NO_VIDEO";
          throw freeErr;
        }

        const dailyUsed = quotaSnap.exists ? Number(quotaSnap.data()?.usedCount || 0) : 0;
        const dailyPending = quotaSnap.exists ? Number(quotaSnap.data()?.pendingCount || 0) : 0;
        if (dailyUsed + dailyPending >= DAILY_VIDEO_LIMIT) {
          const limitErr = new Error("DAILY_LIMIT_REACHED");
          limitErr.code = "DAILY_LIMIT_REACHED";
          throw limitErr;
        }

        const monthlyUsed = monthlySnap.exists ? Number(monthlySnap.data()?.usedCount || 0) : 0;
        const monthlyPending = monthlySnap.exists ? Number(monthlySnap.data()?.pendingCount || 0) : 0;
        if (monthlyUsed + monthlyPending >= plan.monthlyLimit) {
          const monthErr = new Error("MONTHLY_LIMIT_REACHED");
          monthErr.code = "MONTHLY_LIMIT_REACHED";
          monthErr.planName = plan.name;
          monthErr.monthlyLimit = plan.monthlyLimit;
          throw monthErr;
        }

        tx.set(
          quotaRef,
          {
            dateKey,
            usedCount: dailyUsed,
            pendingCount: dailyPending + 1,
            dailyLimit: DAILY_VIDEO_LIMIT,
            updatedAt: FieldValue.serverTimestamp(),
          },
          { merge: true }
        );
        tx.set(
          monthlyRef,
          {
            monthKey,
            usedCount: monthlyUsed,
            pendingCount: monthlyPending + 1,
            monthlyLimit: plan.monthlyLimit,
            updatedAt: FieldValue.serverTimestamp(),
          },
          { merge: true }
        );
        tx.set(jobRef, {
          userId: uid,
          jobId,
          prompt: finalPrompt,
          cameraPreset,
          aspectRatio,
          resolution: DEFAULT_RESOLUTION,
          durationSec: DEFAULT_DURATION_SEC,
          generateAudio,
          characterName: generateAudio ? characterName : "",
          dialogue: generateAudio ? dialogue : "",
          voiceTone: generateAudio ? voiceTone : "",
          ambientSounds: generateAudio ? ambientSounds : "",
          model: VEO_MODEL,
          planId: plan.planId,
          status: "QUEUED",
          progress: 10,
          dateKey,
          monthKey,
          pendingReserved: true,
          quotaCharged: false,
          quotaRefunded: false,
          createdAt: FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp(),
        });
        return Math.max(0, DAILY_VIDEO_LIMIT - (dailyUsed + dailyPending + 1));
      });
    } catch (err) {
      if (err?.code === "FREE_PLAN_NO_VIDEO") {
        res.status(403).json({
          error: "Tu plan Gratis solo incluye guiones. Elige un plan en la pestaña Planes (en modo de prueba) para crear videos.",
          remainingToday: 0,
        });
        return;
      }
      if (err?.code === "DAILY_LIMIT_REACHED") {
        res.status(429).json({
          error: `Ya usaste tus ${DAILY_VIDEO_LIMIT} videos de hoy. Vuelve mañana.`,
          remainingToday: 0,
        });
        return;
      }
      if (err?.code === "MONTHLY_LIMIT_REACHED") {
        res.status(429).json({
          error: `Ya usaste los ${err.monthlyLimit} videos del plan ${err.planName} este mes. Cambia de plan en la pestaña Planes.`,
          remainingToday: 0,
        });
        return;
      }
      logger.error("Quota transaction failed", { uid, error: err?.message });
      res.status(500).json({ error: `No se pudo reservar tu cupo: ${err?.message || "Error interno"}` });
      return;
    }

    // Start long-running Veo 3.1 Fast generation via Vertex AI (no API key required).
    try {
      const accessToken = await getAccessToken();
      const outputPrefix = `gs://${STORAGE_BUCKET}/generated_videos/${uid}/${jobId}/`;
      const endpoint =
        `https://${VERTEX_LOCATION}-aiplatform.googleapis.com/v1/projects/${PROJECT_ID}` +
        `/locations/${VERTEX_LOCATION}/publishers/google/models/${VEO_MODEL}:predictLongRunning`;

      const vertexPayload = {
        instances: [
          {
            prompt: finalPrompt,
            image: {
              bytesBase64Encoded: imageBase64,
              mimeType,
            },
          },
        ],
        parameters: {
          sampleCount: 1,
          resolution: DEFAULT_RESOLUTION,
          aspectRatio,
          durationSeconds: DEFAULT_DURATION_SEC,
          generateAudio,
          storageUri: outputPrefix,
        },
      };

      const vertexRes = await fetch(endpoint, {
        method: "POST",
        headers: {
          Authorization: `Bearer ${accessToken}`,
          "Content-Type": "application/json",
        },
        body: JSON.stringify(vertexPayload),
      });

      const responseText = await vertexRes.text();
      if (!vertexRes.ok) {
        throw new Error(`Vertex AI HTTP ${vertexRes.status}: ${responseText.slice(0, 500)}`);
      }

      const vertexJson = JSON.parse(responseText);
      const operationName = vertexJson?.name;
      if (!operationName) {
        throw new Error("Vertex AI no devolvió un nombre de operación válido.");
      }

      await jobRef.update({
        status: "PROCESSING",
        progress: 22,
        operationName,
        updatedAt: FieldValue.serverTimestamp(),
      });

      res.status(200).json({
        jobId,
        status: "PROCESSING",
        progress: 22,
        remainingToday: remainingTodayAfterReserve,
      });
    } catch (err) {
      logger.error("startImageToVideo Vertex AI call failed", { uid, jobId, error: err?.message });
      await releaseQuotaOnFailure(uid, dateKey, monthKey, jobRef);
      await jobRef.update({
        status: "FAILED",
        progress: 0,
        errorMessage: String(err?.message || "Error al iniciar la generación de video."),
        updatedAt: FieldValue.serverTimestamp(),
      });
      res.status(502).json({
        jobId,
        error: String(err?.message || "Error al iniciar Vertex AI Veo 3.1 Fast."),
      });
    }
  }
);

exports.checkImageToVideoStatus = onRequest(
  {
    region: FUNCTIONS_REGION,
    timeoutSeconds: 60,
    memory: "256MiB",
    cors: false,
  },
  async (req, res) => {
    if (req.method !== "POST") {
      res.status(405).json({ error: "Método no permitido. Usa POST." });
      return;
    }

    const decoded = await requireAuthenticatedUser(req, res);
    if (!decoded) return;
    const uid = decoded.uid;

    const jobId = String(req.body?.jobId || "").trim();
    if (!/^[a-zA-Z0-9_-]{1,128}$/.test(jobId)) {
      res.status(400).json({ error: "jobId inválido." });
      return;
    }

    const jobRef = db.collection("users").doc(uid).collection("videoJobs").doc(jobId);
    const jobSnap = await jobRef.get();
    if (!jobSnap.exists) {
      res.status(404).json({ error: "Trabajo de video no encontrado." });
      return;
    }

    const job = jobSnap.data();
    if (job.status === "COMPLETED" || job.status === "FAILED") {
      res.status(200).json({
        jobId,
        status: job.status,
        progress: job.progress || (job.status === "COMPLETED" ? 100 : 0),
        videoUrl: job.videoUrl || null,
        errorMessage: job.errorMessage || null,
      });
      return;
    }

    const operationName = job.operationName;
    if (!operationName) {
      res.status(200).json({
        jobId,
        status: job.status || "QUEUED",
        progress: job.progress || 10,
      });
      return;
    }

    try {
      const accessToken = await getAccessToken();
      const modelId = job.model || VEO_MODEL;
      const pollUrl =
        `https://${VERTEX_LOCATION}-aiplatform.googleapis.com/v1/projects/${PROJECT_ID}` +
        `/locations/${VERTEX_LOCATION}/publishers/google/models/${modelId}:fetchPredictOperation`;
      const pollRes = await fetch(pollUrl, {
        method: "POST",
        headers: {
          Authorization: `Bearer ${accessToken}`,
          "Content-Type": "application/json",
        },
        body: JSON.stringify({
          operationName,
        }),
      });
      const pollText = await pollRes.text();
      if (!pollRes.ok) {
        throw new Error(`Vertex AI Poll HTTP ${pollRes.status}: ${pollText.slice(0, 400)}`);
      }
      const op = JSON.parse(pollText);

      if (!op.done) {
        const createdMs = job.createdAt?.toMillis ? job.createdAt.toMillis() : Date.now();
        const elapsedSec = Math.max(0, (Date.now() - createdMs) / 1000);
        // Smooth progress curve from 22% up to 92% while Veo renders (~60-120s typical).
        const estimatedProgress = Math.min(92, Math.max(job.progress || 22, Math.round(22 + elapsedSec * 0.7)));
        await jobRef.update({
          status: "PROCESSING",
          progress: estimatedProgress,
          updatedAt: FieldValue.serverTimestamp(),
        });
        res.status(200).json({
          jobId,
          status: "PROCESSING",
          progress: estimatedProgress,
        });
        return;
      }

      if (op.error) {
        const errMsg = op.error.message || JSON.stringify(op.error);
        await releaseQuotaOnFailure(uid, job.dateKey, job.monthKey, jobRef);
        await jobRef.update({
          status: "FAILED",
          progress: 0,
          errorMessage: `Vertex AI error: ${errMsg}`,
          updatedAt: FieldValue.serverTimestamp(),
        });
        res.status(200).json({
          jobId,
          status: "FAILED",
          progress: 0,
          errorMessage: `Vertex AI error: ${errMsg}`,
        });
        return;
      }

      const videos = op.response?.videos || op.response?.predictions || [];
      const firstVideo = videos[0] || {};
      const gcsUri = firstVideo.gcsUri || firstVideo.videoUri || null;
      let downloadUrl = null;

      if (gcsUri) {
        downloadUrl = await buildDownloadUrlFromGcsUri(gcsUri);
      } else if (firstVideo.bytesBase64Encoded) {
        const buffer = Buffer.from(firstVideo.bytesBase64Encoded, "base64");
        const objectPath = `generated_videos/${uid}/${jobId}/output.mp4`;
        const token = crypto.randomUUID();
        const file = admin.storage().bucket(STORAGE_BUCKET).file(objectPath);
        await file.save(buffer, {
          contentType: "video/mp4",
          metadata: {
            metadata: {
              firebaseStorageDownloadTokens: token,
            },
          },
        });
        downloadUrl = `https://firebasestorage.googleapis.com/v0/b/${STORAGE_BUCKET}/o/${encodeURIComponent(objectPath)}?alt=media&token=${token}`;
      }

      if (!downloadUrl) {
        const filteredCount = Number(op.response?.raiMediaFilteredCount || 0);
        const reasons = Array.isArray(op.response?.raiMediaFilteredReasons)
          ? op.response.raiMediaFilteredReasons.join("; ")
          : "";
        if (filteredCount > 0 || reasons) {
          const msg = reasons
            ? `El video fue bloqueado por filtros de seguridad de Vertex AI: ${reasons}`
            : "El video fue bloqueado por filtros de seguridad de Vertex AI. Intenta con otro prompt o imagen.";
          await releaseQuotaOnFailure(uid, job.dateKey, job.monthKey, jobRef);
          await jobRef.update({
            status: "FAILED",
            progress: 0,
            errorMessage: msg,
            updatedAt: FieldValue.serverTimestamp(),
          });
          res.status(200).json({
            jobId,
            status: "FAILED",
            progress: 0,
            errorMessage: msg,
          });
          return;
        }
        throw new Error(
          `Vertex AI completó la operación pero no devolvió un archivo MP4 (${JSON.stringify(op.response || {}).slice(0, 260)}).`
        );
      }

      // Charge daily and monthly quota ONLY now that the video succeeded.
      await chargeQuotaOnSuccess(uid, job.dateKey, job.monthKey, jobRef);

      await jobRef.update({
        status: "COMPLETED",
        progress: 100,
        videoUrl: downloadUrl,
        gcsUri: gcsUri || null,
        completedAt: FieldValue.serverTimestamp(),
        updatedAt: FieldValue.serverTimestamp(),
      });

      res.status(200).json({
        jobId,
        status: "COMPLETED",
        progress: 100,
        videoUrl: downloadUrl,
      });
    } catch (err) {
      logger.error("checkImageToVideoStatus failed", { uid, jobId, error: err?.message });
      const errMsg = String(err?.message || "No se pudo consultar el estado del video.");
      res.status(502).json({
        jobId,
        status: "PROCESSING",
        error: errMsg,
        errorMessage: errMsg,
      });
    }
  }
);

exports.activateTestPlan = onRequest(
  {
    region: FUNCTIONS_REGION,
    timeoutSeconds: 30,
    memory: "256MiB",
    cors: false,
  },
  async (req, res) => {
    if (req.method !== "POST") {
      res.status(405).json({ error: "Método no permitido. Usa POST." });
      return;
    }
    if (!ALLOW_TEST_BILLING) {
      res.status(403).json({ error: "El modo de prueba de planes está deshabilitado." });
      return;
    }

    const decoded = await requireAuthenticatedUser(req, res);
    if (!decoded) return;
    const uid = decoded.uid;

    const requestedPlanId = String(req.body?.planId || "").trim().toUpperCase();
    const plan = PLANS[requestedPlanId];
    if (!plan) {
      res.status(400).json({ error: "Plan inválido. Elige GRATIS, BÁSICO, CREADOR o PRO." });
      return;
    }

    const monthKey = getUtcMonthKey();
    const subRef = db.collection("users").doc(uid).collection("subscription").doc("current");
    const monthlyRef = db.collection("users").doc(uid).collection("videoMonthlyQuota").doc(monthKey);

    try {
      await db.runTransaction(async (tx) => {
        const monthlySnap = await tx.get(monthlyRef);
        const monthlyUsed = monthlySnap.exists ? Number(monthlySnap.data()?.usedCount || 0) : 0;
        const monthlyPending = monthlySnap.exists ? Number(monthlySnap.data()?.pendingCount || 0) : 0;
        tx.set(
          subRef,
          {
            planId: plan.planId,
            planName: plan.name,
            priceCop: plan.priceCop,
            monthlyLimit: plan.monthlyLimit,
            dailyLimit: plan.dailyLimit,
            status: "active",
            billingMode: "test",
            updatedAt: FieldValue.serverTimestamp(),
          },
          { merge: true }
        );
        tx.set(
          monthlyRef,
          {
            monthKey,
            usedCount: monthlyUsed,
            pendingCount: monthlyPending,
            monthlyLimit: plan.monthlyLimit,
            updatedAt: FieldValue.serverTimestamp(),
          },
          { merge: true }
        );
      });

      res.status(200).json({
        planId: plan.planId,
        planName: plan.name,
        priceCop: plan.priceCop,
        monthlyLimit: plan.monthlyLimit,
        dailyLimit: plan.dailyLimit,
        billingMode: "test",
      });
    } catch (err) {
      logger.error("activateTestPlan failed", { uid, requestedPlanId, error: err?.message });
      res.status(500).json({ error: "No se pudo cambiar el plan en modo de prueba." });
    }
  }
);
