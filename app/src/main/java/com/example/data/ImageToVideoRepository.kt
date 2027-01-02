package com.example.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.util.Log
import com.example.R
import com.example.model.CameraMotionPreset
import com.example.model.SubscriptionPlan
import com.example.model.UserSubscription
import com.example.model.VideoDailyQuota
import com.example.model.VideoGenerationJob
import com.example.model.VideoJobStatus
import com.example.model.VideoMonthlyQuota
import com.example.model.buildCinematicVideoPrompt
import com.example.model.humanizeVideoError
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

private const val TAG = "ImageToVideoRepo"
private const val MAX_IMAGE_DIM = 1280
private const val JPEG_QUALITY = 85

data class StartVideoResponse(
    val jobId: String,
    val status: VideoJobStatus,
    val progress: Int,
    val remainingToday: Int
)

data class PollVideoResponse(
    val jobId: String,
    val status: VideoJobStatus,
    val progress: Int,
    val videoUrl: String?,
    val errorMessage: String?
)

class ImageToVideoRepository(
    private val appContext: Context,
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance(
        appContext.getString(R.string.firestore_database_id)
    )
) {
    private val auth = Firebase.auth

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val downloadClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    private fun functionsBaseUrl(): String {
        val resId = appContext.resources.getIdentifier("video_functions_base_url", "string", appContext.packageName)
        if (resId == 0) {
            throw IllegalStateException("Falta video_functions_base_url en firebase_applet_config.xml.")
        }
        return appContext.getString(resId).trimEnd('/')
    }

    private fun todayUtcKey(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date())
    }

    private fun currentUtcMonthKey(): String {
        val fmt = SimpleDateFormat("yyyy-MM", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date())
    }

    private suspend fun requireIdToken(): String {
        val user = auth.currentUser
            ?: throw IllegalStateException("Debes iniciar sesión con Google para generar videos.")
        val result = user.getIdToken(false).await()
        return result.token?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("No se pudo obtener el token de sesión de Firebase Auth.")
    }

    fun observeTodayQuota(userId: String): Flow<VideoDailyQuota> = flow {
        val dateKey = todayUtcKey()
        emitAll(
            db.collection("users").document(userId)
                .collection("videoQuota").document(dateKey)
                .snapshots()
                .map { snap ->
                    if (!snap.exists()) {
                        VideoDailyQuota(usedCount = 0, pendingCount = 0, dailyLimit = 2)
                    } else {
                        val used = (snap.get("usedCount") as? Number)?.toInt() ?: 0
                        val pending = (snap.get("pendingCount") as? Number)?.toInt() ?: 0
                        val limit = (snap.get("dailyLimit") as? Number)?.toInt() ?: 2
                        VideoDailyQuota(usedCount = used, pendingCount = pending, dailyLimit = limit)
                    }
                }
                .catch { error ->
                    if (error is CancellationException) throw error
                    Log.w(TAG, "observeTodayQuota error: ${error.message}")
                    emit(VideoDailyQuota(usedCount = 0, pendingCount = 0, dailyLimit = 2))
                }
        )
    }

    fun observeMonthlyQuota(userId: String): Flow<VideoMonthlyQuota> = flow {
        val monthKey = currentUtcMonthKey()
        emitAll(
            db.collection("users").document(userId)
                .collection("videoMonthlyQuota").document(monthKey)
                .snapshots()
                .map { snap ->
                    if (!snap.exists()) {
                        VideoMonthlyQuota(usedCount = 0, pendingCount = 0, monthlyLimit = 6)
                    } else {
                        val used = (snap.get("usedCount") as? Number)?.toInt() ?: 0
                        val pending = (snap.get("pendingCount") as? Number)?.toInt() ?: 0
                        val limit = (snap.get("monthlyLimit") as? Number)?.toInt() ?: 6
                        VideoMonthlyQuota(usedCount = used, pendingCount = pending, monthlyLimit = limit)
                    }
                }
                .catch { error ->
                    if (error is CancellationException) throw error
                    Log.w(TAG, "observeMonthlyQuota error: ${error.message}")
                    emit(VideoMonthlyQuota(usedCount = 0, pendingCount = 0, monthlyLimit = 6))
                }
        )
    }

    fun observeSubscription(userId: String): Flow<UserSubscription> = flow {
        emitAll(
            db.collection("users").document(userId)
                .collection("subscription").document("current")
                .snapshots()
                .map { snap ->
                    if (!snap.exists()) {
                        UserSubscription(
                            plan = SubscriptionPlan.BASIC,
                            isTestMode = true,
                            isExplicitlySet = false
                        )
                    } else {
                        val planId = snap.getString("planId")
                        val billingMode = snap.getString("billingMode") ?: "test"
                        UserSubscription(
                            plan = SubscriptionPlan.fromId(planId),
                            isTestMode = billingMode.equals("test", ignoreCase = true),
                            isExplicitlySet = true
                        )
                    }
                }
                .catch { error ->
                    if (error is CancellationException) throw error
                    Log.w(TAG, "observeSubscription error: ${error.message}")
                    emit(UserSubscription(plan = SubscriptionPlan.BASIC, isTestMode = true, isExplicitlySet = false))
                }
        )
    }

    suspend fun activateTestPlan(plan: SubscriptionPlan): Result<SubscriptionPlan> = withContext(Dispatchers.IO) {
        try {
            val idToken = requireIdToken()
            val payload = JSONObject().put("planId", plan.planId)
            val url = "${functionsBaseUrl()}/activateTestPlan"
            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $idToken")
                .header("Content-Type", "application/json")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val serverMsg = parseErrorMessage(body, response.code)
                    if (response.code == 404) {
                        return@withContext Result.failure(
                            IllegalStateException("Falta desplegar la función 'activateTestPlan' en la nube para cambiar de plan en modo de prueba.")
                        )
                    }
                    return@withContext Result.failure(IllegalStateException(humanizeVideoError(serverMsg)))
                }
                Result.success(plan)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "activateTestPlan failed", e)
            Result.failure(IllegalStateException(humanizeVideoError(e.localizedMessage)))
        }
    }

    fun observeVideoJobs(userId: String): Flow<List<VideoGenerationJob>> = flow {
        emitAll(
            db.collection("users").document(userId)
                .collection("videoJobs")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(20)
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc ->
                        val data = doc.data ?: return@mapNotNull null
                        val createdTs = doc.getTimestamp("createdAt")?.toDate()?.time ?: 0L
                        VideoGenerationJob(
                            jobId = (data["jobId"] as? String).orEmpty().ifBlank { doc.id },
                            prompt = (data["prompt"] as? String).orEmpty(),
                            cameraPreset = (data["cameraPreset"] as? String).orEmpty(),
                            aspectRatio = (data["aspectRatio"] as? String).orEmpty().ifBlank { "16:9" },
                            resolution = (data["resolution"] as? String).orEmpty().ifBlank { "720p" },
                            durationSec = (data["durationSec"] as? Number)?.toInt() ?: 6,
                            generateAudio = (data["generateAudio"] as? Boolean) ?: false,
                            characterName = (data["characterName"] as? String).orEmpty(),
                            dialogue = (data["dialogue"] as? String).orEmpty(),
                            voiceTone = (data["voiceTone"] as? String).orEmpty(),
                            ambientSounds = (data["ambientSounds"] as? String).orEmpty(),
                            model = (data["model"] as? String).orEmpty().ifBlank { "veo-3.1-fast-generate-001" },
                            status = VideoJobStatus.fromString(data["status"] as? String),
                            progress = (data["progress"] as? Number)?.toInt() ?: 0,
                            videoUrl = data["videoUrl"] as? String,
                            errorMessage = data["errorMessage"] as? String,
                            createdAtMs = createdTs
                        )
                    }
                }
                .catch { error ->
                    if (error is CancellationException) throw error
                    Log.w(TAG, "observeVideoJobs error: ${error.message}")
                    emit(emptyList())
                }
        )
    }

    suspend fun startImageToVideo(
        imageUri: Uri,
        userPrompt: String,
        cameraPreset: CameraMotionPreset,
        aspectRatio: String,
        generateAudio: Boolean = true,
        characterName: String = "",
        dialogue: String = "",
        voiceTone: String = "",
        ambientSounds: String = ""
    ): Result<StartVideoResponse> = withContext(Dispatchers.IO) {
        try {
            val idToken = requireIdToken()
            val encodedImage = encodeResizedJpegBase64(imageUri)
            val cleanDialogue = dialogue.trim().trim('"', '“', '”').trim()
            val fullPrompt = buildCinematicVideoPrompt(
                userPrompt = userPrompt,
                cameraPreset = cameraPreset,
                generateAudio = generateAudio,
                characterName = characterName,
                dialogue = cleanDialogue,
                voiceTone = voiceTone,
                ambientSounds = ambientSounds
            )

            val payload = JSONObject().apply {
                put("prompt", fullPrompt)
                put("cameraPreset", cameraPreset.name)
                put("aspectRatio", aspectRatio)
                put("mimeType", "image/jpeg")
                put("imageBase64", encodedImage)
                put("generateAudio", generateAudio)
                if (generateAudio) {
                    put("characterName", characterName.trim())
                    put("dialogue", cleanDialogue)
                    put("voiceTone", voiceTone.trim())
                    put("ambientSounds", ambientSounds.trim())
                }
            }

            val url = "${functionsBaseUrl()}/startImageToVideo"
            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $idToken")
                .header("Content-Type", "application/json")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val serverMsg = parseErrorMessage(body, response.code)
                    if (response.code == 404) {
                        return@withContext Result.failure(
                            IllegalStateException(
                                "La Cloud Function 'startImageToVideo' aún no está desplegada (HTTP 404). Activa Blaze, Vertex AI y Storage, y ejecuta 'firebase deploy --only functions' desde Cloud Shell."
                            )
                        )
                    }
                    Log.e(TAG, "startImageToVideo HTTP ${response.code}: $serverMsg")
                    return@withContext Result.failure(IllegalStateException(serverMsg))
                }
                val json = JSONObject(body)
                Result.success(
                    StartVideoResponse(
                        jobId = json.getString("jobId"),
                        status = VideoJobStatus.fromString(json.optString("status", "PROCESSING")),
                        progress = json.optInt("progress", 22),
                        remainingToday = json.optInt("remainingToday", 0)
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "startImageToVideo failed", e)
            Result.failure(
                IllegalStateException(e.localizedMessage ?: "Error al iniciar la generación de video.")
            )
        }
    }

    suspend fun checkJobStatus(jobId: String): Result<PollVideoResponse> = withContext(Dispatchers.IO) {
        try {
            val idToken = requireIdToken()
            val payload = JSONObject().put("jobId", jobId)
            val url = "${functionsBaseUrl()}/checkImageToVideoStatus"
            val request = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $idToken")
                .header("Content-Type", "application/json")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val msg = parseErrorMessage(body, response.code)
                    Log.e(TAG, "checkJobStatus HTTP ${response.code}: $msg")
                    return@withContext Result.failure(IllegalStateException(msg))
                }
                val json = JSONObject(body)
                Result.success(
                    PollVideoResponse(
                        jobId = json.optString("jobId", jobId),
                        status = VideoJobStatus.fromString(json.optString("status", "PROCESSING")),
                        progress = json.optInt("progress", 25),
                        videoUrl = json.optString("videoUrl").takeIf { it.isNotBlank() && it != "null" },
                        errorMessage = json.optString("errorMessage").takeIf { it.isNotBlank() && it != "null" }
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "checkJobStatus failed", e)
            Result.failure(IllegalStateException(e.localizedMessage ?: "Error al consultar estado del video."))
        }
    }

    suspend fun downloadMp4ToDevice(
        videoUrl: String,
        displayName: String
    ): Result<Uri> = withContext(Dispatchers.IO) {
        try {
            val safeName = displayName.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(48)
                .ifBlank { "videocraft_veo" }
            val fileName = "${safeName}.mp4"
            val request = Request.Builder().url(videoUrl).get().build()

            downloadClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException("No se pudo descargar el MP4 (HTTP ${response.code}).")
                    )
                }
                val body = response.body
                    ?: return@withContext Result.failure(IllegalStateException("El servidor devolvió un MP4 vacío."))

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val resolver = appContext.contentResolver
                    val values = ContentValues().apply {
                        put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                        put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/VideoCraft")
                        put(MediaStore.Video.Media.IS_PENDING, 1)
                    }
                    val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                        ?: return@withContext Result.failure(IllegalStateException("No se pudo crear el archivo en la Galería."))
                    try {
                        resolver.openOutputStream(uri)?.use { out ->
                            body.byteStream().copyTo(out)
                        } ?: throw IllegalStateException("No se pudo abrir el archivo destino.")
                        values.clear()
                        values.put(MediaStore.Video.Media.IS_PENDING, 0)
                        resolver.update(uri, values, null, null)
                        Result.success(uri)
                    } catch (e: Exception) {
                        resolver.delete(uri, null, null)
                        throw e
                    }
                } else {
                    val dir = File(appContext.filesDir, "generated_videos").apply {
                        if (!exists()) mkdirs()
                    }
                    val file = File(dir, fileName)
                    FileOutputStream(file).use { out ->
                        body.byteStream().copyTo(out)
                    }
                    Result.success(Uri.fromFile(file))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "downloadMp4ToDevice failed", e)
            Result.failure(IllegalStateException(e.localizedMessage ?: "Error al guardar el MP4."))
        }
    }

    private fun encodeResizedJpegBase64(uri: Uri): String {
        val resolver = appContext.contentResolver
        val original = resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream)
        } ?: throw IllegalStateException("No se pudo leer la imagen seleccionada.")

        val maxSide = maxOf(original.width, original.height)
        val scaled = if (maxSide > MAX_IMAGE_DIM) {
            val scale = MAX_IMAGE_DIM.toFloat() / maxSide.toFloat()
            val newW = (original.width * scale).toInt().coerceAtLeast(1)
            val newH = (original.height * scale).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(original, newW, newH, true)
        } else {
            original
        }

        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        if (scaled !== original) {
            scaled.recycle()
        }
        original.recycle()
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    private fun parseErrorMessage(body: String, httpCode: Int): String {
        return try {
            val json = JSONObject(body)
            val err = json.optString("error").ifBlank { json.optString("errorMessage") }
            if (err.isNotBlank()) err else "HTTP $httpCode: ${body.take(200)}"
        } catch (_: Exception) {
            "HTTP $httpCode: ${body.take(200).ifBlank { "Error del servidor" }}"
        }
    }
}
