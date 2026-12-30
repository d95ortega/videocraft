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

const ALLOWED_ASPECT_RATIOS = new Set(["16:9", "9:16"]);
const ALLOWED_MIME_TYPES = new Set(["image/jpeg", "image/png", "image/webp"]);

const db = getFirestore(admin.app(), FIRESTORE_DATABASE_ID);
const authClient = new GoogleAuth({
  scopes: ["https://www.googleapis.com/auth/cloud-platform"],
});

function getUtcDateKey() {
  return new Date().toISOString().slice(0, 10); // yyyy-MM-dd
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

async function refundDailyQuota(uid, dateKey, jobRef) {
  if (!dateKey) return;
  const quotaRef = db.collection("users").doc(uid).collection("videoQuota").doc(dateKey);
  try {
    await db.runTransaction(async (tx) => {
      const jobSnap = await tx.get(jobRef);
      if (!jobSnap.exists || jobSnap.data()?.quotaRefunded === true) {
        return;
      }
      const quotaSnap = await tx.get(quotaRef);
      const currentCount = quotaSnap.exists ? Number(quotaSnap.data()?.usedCount || 0) : 0;
      const nextCount = Math.max(0, currentCount - 1);
      tx.set(
        quotaRef,
        {
          dateKey,
          usedCount: nextCount,
          dailyLimit: DAILY_VIDEO_LIMIT,
          updatedAt: FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
      tx.update(jobRef, {
        quotaRefunded: true,
        updatedAt: FieldValue.serverTimestamp(),
      });
    });
  } catch (err) {
    logger.error("Failed to refund daily quota", { uid, dateKey, error: err?.message });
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
    const prompt = String(body.prompt || "").trim().slice(0, 1000);
    const cameraPreset = String(body.cameraPreset || "DOLLY_IN").trim().slice(0, 40);
    const aspectRatio = ALLOWED_ASPECT_RATIOS.has(body.aspectRatio) ? body.aspectRatio : "16:9";
    const mimeType = ALLOWED_MIME_TYPES.has(body.mimeType) ? body.mimeType : "image/jpeg";
    const imageBase64 = String(body.imageBase64 || "").replace(/^data:[^;]+;base64,/, "").trim();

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

    const dateKey = getUtcDateKey();
    const jobId = crypto.randomUUID();
    const quotaRef = db.collection("users").doc(uid).collection("videoQuota").doc(dateKey);
    const jobRef = db.collection("users").doc(uid).collection("videoJobs").doc(jobId);

    // Atomically enforce the strict 2 videos / user / day limit before calling Veo.
    let usedCountAfterReserve = 0;
    try {
      usedCountAfterReserve = await db.runTransaction(async (tx) => {
        const quotaSnap = await tx.get(quotaRef);
        const currentUsed = quotaSnap.exists ? Number(quotaSnap.data()?.usedCount || 0) : 0;
        if (currentUsed >= DAILY_VIDEO_LIMIT) {
          const limitErr = new Error("DAILY_LIMIT_REACHED");
          limitErr.code = "DAILY_LIMIT_REACHED";
          throw limitErr;
        }
        const nextUsed = currentUsed + 1;
        tx.set(
          quotaRef,
          {
            dateKey,
            usedCount: nextUsed,
            dailyLimit: DAILY_VIDEO_LIMIT,
            updatedAt: FieldValue.serverTimestamp(),
          },
          { merge: true }
        );
        tx.set(jobRef, {
          userId: uid,
          jobId,
          prompt,
          cameraPreset,
          aspectRatio,
          resolution: DEFAULT_RESOLUTION,
          durationSec: DEFAULT_DURATION_SEC,
          model: VEO_MODEL,
          status: "QUEUED",
          progress: 10,
          dateKey,
          quotaRefunded: false,
          createdAt: FieldValue.serverTimestamp(),
          updatedAt: FieldValue.serverTimestamp(),
        });
        return nextUsed;
      });
    } catch (err) {
      if (err?.code === "DAILY_LIMIT_REACHED") {
        res.status(429).json({
          error: `Has alcanzado tu límite diario de ${DAILY_VIDEO_LIMIT} videos. Intenta mañana (UTC).`,
          remainingToday: 0,
        });
        return;
      }
      logger.error("Quota transaction failed", { uid, error: err?.message });
      res.status(500).json({ error: `No se pudo reservar tu cuota diaria: ${err?.message || "Error interno"}` });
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
            prompt,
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
          generateAudio: false,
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
        remainingToday: Math.max(0, DAILY_VIDEO_LIMIT - usedCountAfterReserve),
      });
    } catch (err) {
      logger.error("startImageToVideo Vertex AI call failed", { uid, jobId, error: err?.message });
      await refundDailyQuota(uid, dateKey, jobRef);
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
        await refundDailyQuota(uid, job.dateKey, jobRef);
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
          await refundDailyQuota(uid, job.dateKey, jobRef);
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
