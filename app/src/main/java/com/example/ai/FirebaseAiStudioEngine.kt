package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import com.example.model.*
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.ai.type.ImageConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.ImageSize
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

private const val TAG = "FirebaseAiStudioEngine"
private const val AI_TIMEOUT_MS = 180_000L
private const val PRIMARY_ATTEMPT_TIMEOUT_MS = 90_000L
private const val FALLBACK_ATTEMPT_TIMEOUT_MS = 90_000L
private const val SCENE_BATCH_SIZE = 2

private const val FLASH_PRIMARY_MODEL = "gemini-3.8-flash"
private const val FLASH_FAST_FALLBACK_MODEL = "gemini-3.5-flash-lite"

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

object FirebaseAiStudioEngine {

    private val primaryTextModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FLASH_PRIMARY_MODEL,
            generationConfig = generationConfig {
                maxOutputTokens = 2048
                thinkingConfig = thinkingConfig {
                    // gemini-3.8-flash rejects MINIMAL with HTTP 400; LOW keeps latency low safely.
                    thinkingLevel = ThinkingLevel.LOW
                }
            }
        )
    }

    private val fallbackTextModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FLASH_FAST_FALLBACK_MODEL,
            generationConfig = generationConfig {
                maxOutputTokens = 2048
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            }
        )
    }

    private val movieOutlineSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "title" to Schema.string(description = "Título cinematográfico en mayúsculas"),
                "tagline" to Schema.string(description = "Frase promocional épica de una línea"),
                "synopsis" to Schema.string(description = "Sinopsis breve de 2 a 3 oraciones en español"),
                "actNames" to Schema.array(
                    description = "Lista exacta de nombres cortos de actos/escenas en orden",
                    items = Schema.string()
                )
            )
        )
    }

    private val movieScenesBatchSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "scenes" to Schema.array(
                    description = "Lote de escenas cinematográficas",
                    items = Schema.obj(
                        properties = mapOf(
                            "sceneNumber" to Schema.integer(description = "Número secuencial de escena"),
                            "actName" to Schema.string(description = "Nombre corto del acto o escena"),
                            "visualPrompt" to Schema.string(description = "Descripción visual detallada para generar imagen, sin texto ni marcas"),
                            "shotType" to Schema.string(description = "Tipo de plano, ej. Plano General, Primer Plano"),
                            "cameraMotion" to Schema.enumeration(
                                values = listOf(
                                    "SLOW_ZOOM_IN",
                                    "SLOW_ZOOM_OUT",
                                    "AERIAL_SWEEP",
                                    "DOLLY_PUSH",
                                    "SLOW_PAN_RIGHT",
                                    "SLOW_PAN_LEFT",
                                    "STATIC_STILL"
                                ),
                                description = "Movimiento de cámara"
                            ),
                            "atmosphere" to Schema.enumeration(
                                values = listOf(
                                    "CYBER_RAIN",
                                    "GLOWING_EMBERS",
                                    "SPACE_STARS",
                                    "FOG_SMOKE",
                                    "LENS_FLARE",
                                    "NONE"
                                ),
                                description = "Atmósfera visual"
                            ),
                            "speaker" to Schema.string(description = "Personaje que habla o NARRADOR"),
                            "dialogue" to Schema.string(description = "Línea de diálogo dramático en español"),
                            "durationSec" to Schema.double(description = "Duración entre 4.5 y 8.0"),
                            "sfxCue" to Schema.string(description = "Efectos sonoros recomendados")
                        )
                    )
                )
            )
        )
    }

    private fun createJsonModel(
        modelName: String,
        schema: Schema,
        level: ThinkingLevel,
        maxTokens: Int = 4096,
        temp: Float = 0.75f
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        generationConfig = generationConfig {
            responseMimeType = "application/json"
            responseSchema = schema
            maxOutputTokens = maxTokens
            temperature = temp
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        }
    )

    private val primaryOutlineModel by lazy {
        createJsonModel(FLASH_FAST_FALLBACK_MODEL, movieOutlineSchema, ThinkingLevel.MINIMAL, maxTokens = 2048)
    }

    private val fallbackOutlineModel by lazy {
        createJsonModel(FLASH_PRIMARY_MODEL, movieOutlineSchema, ThinkingLevel.LOW, maxTokens = 2048)
    }

    private val primaryScenesBatchModel by lazy {
        createJsonModel(FLASH_PRIMARY_MODEL, movieScenesBatchSchema, ThinkingLevel.LOW, maxTokens = 4096)
    }

    private val fallbackScenesBatchModel by lazy {
        createJsonModel(FLASH_FAST_FALLBACK_MODEL, movieScenesBatchSchema, ThinkingLevel.MINIMAL, maxTokens = 4096)
    }

    private val screenplaySchema by lazy {
        Schema.obj(
            properties = mapOf(
                "title" to Schema.string(description = "Título cinematográfico en mayúsculas"),
                "logline" to Schema.string(description = "Resumen breve e impactante del conflicto"),
                "synopsis" to Schema.string(description = "Sinopsis dramática de 3 a 5 oraciones"),
                "protagonist" to Schema.obj(
                    properties = mapOf(
                        "name" to Schema.string(),
                        "role" to Schema.string(),
                        "apparentAge" to Schema.string(),
                        "physicalDescription" to Schema.string(),
                        "wardrobe" to Schema.string(),
                        "personality" to Schema.string(),
                        "voiceTone" to Schema.string()
                    )
                ),
                "antagonist" to Schema.obj(
                    properties = mapOf(
                        "name" to Schema.string(),
                        "role" to Schema.string(),
                        "apparentAge" to Schema.string(),
                        "physicalDescription" to Schema.string(),
                        "wardrobe" to Schema.string(),
                        "personality" to Schema.string(),
                        "voiceTone" to Schema.string()
                    )
                ),
                "scenes" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "sceneNumber" to Schema.integer(),
                            "sceneHeading" to Schema.string(),
                            "visualAction" to Schema.string(),
                            "speaker" to Schema.string(),
                            "dialogue" to Schema.string(),
                            "shotType" to Schema.enumeration(
                                values = listOf("WIDE_SHOT", "CLOSE_UP", "MEDIUM_SHOT", "OVERHEAD", "LOW_ANGLE")
                            ),
                            "cameraMove" to Schema.enumeration(
                                values = listOf("DOLLY_IN", "DOLLY_OUT", "TRAVELLING", "PAN", "ORBIT", "SLOW_MOTION", "STATIC")
                            ),
                            "lighting" to Schema.enumeration(
                                values = listOf("NEON_CYBER", "GOLDEN_HOUR", "CHIAROSCURO", "LUNAR_COLD", "STUDIO_SOFT")
                            ),
                            "durationSec" to Schema.double(),
                            "soundEffects" to Schema.string()
                        )
                    )
                )
            )
        )
    }

    private val primaryScreenplayModel by lazy {
        createJsonModel(FLASH_PRIMARY_MODEL, screenplaySchema, ThinkingLevel.LOW, maxTokens = 8192)
    }

    private val fallbackScreenplayModel by lazy {
        createJsonModel(FLASH_FAST_FALLBACK_MODEL, screenplaySchema, ThinkingLevel.MINIMAL, maxTokens = 8192)
    }

    private val imageModelLandscape by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-nano-banana-2.1",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
                imageConfig = ImageConfig.builder()
                    .setAspectRatio(AspectRatio.LANDSCAPE_16x9)
                    .setImageSize(ImageSize.SIZE_1K)
                    .build()
            }
        )
    }

    private val imageModelPortrait by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-nano-banana-2.1",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
                imageConfig = ImageConfig.builder()
                    .setAspectRatio(AspectRatio.PORTRAIT_9x16)
                    .setImageSize(ImageSize.SIZE_1K)
                    .build()
            }
        )
    }

    private val imageModelSquare by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-nano-banana-2.1",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
            }
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private fun formatRealError(operation: String, e: Throwable): String {
        val root = generateSequence(e) { it.cause }.lastOrNull() ?: e
        val msg = e.localizedMessage ?: e.message ?: "Error desconocido"
        val formatted = buildString {
            append("[${e.javaClass.simpleName}] $msg")
            if (root !== e && !root.message.isNullOrBlank() && root.message != msg) {
                append(" | Causa (${root.javaClass.simpleName}): ${root.message}")
            }
        }
        Log.e(TAG, "$operation failed -> $formatted", e)
        return formatted
    }

    private suspend fun streamOnce(
        model: GenerativeModel,
        prompt: String,
        operation: String,
        onChunkReceived: ((Int) -> Unit)? = null
    ): String {
        val startedAt = System.currentTimeMillis()
        val buffer = StringBuilder()
        var chunkCount = 0
        model.generateContentStream(prompt).collect { chunk ->
            val delta = chunk.text
            if (!delta.isNullOrEmpty()) {
                buffer.append(delta)
                chunkCount++
                onChunkReceived?.invoke(buffer.length)
            }
        }
        val elapsedMs = System.currentTimeMillis() - startedAt
        Log.d(TAG, "$operation completed in ${elapsedMs}ms ($chunkCount chunks, ${buffer.length} chars)")
        return buffer.toString()
    }

    private suspend fun streamWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        prompt: String,
        operation: String,
        primaryLabel: String,
        fallbackLabel: String,
        onStatus: ((String) -> Unit)? = null
    ): String {
        try {
            return withTimeout(PRIMARY_ATTEMPT_TIMEOUT_MS) {
                streamOnce(primary, prompt, "$operation [$primaryLabel]") { chars ->
                    onStatus?.invoke("Recibiendo respuesta de $primaryLabel ($chars caracteres)...")
                }
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "$operation [$primaryLabel] timed out after ${PRIMARY_ATTEMPT_TIMEOUT_MS}ms; switching to $fallbackLabel", e)
            onStatus?.invoke("El modelo $primaryLabel tardó demasiado; reintentando con $fallbackLabel...")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "$operation [$primaryLabel] hit transient error; switching to $fallbackLabel: ${e.message}", e)
            onStatus?.invoke("Reintentando $operation con $fallbackLabel por alta demanda...")
        }

        return withTimeout(FALLBACK_ATTEMPT_TIMEOUT_MS) {
            streamOnce(fallback, prompt, "$operation [$fallbackLabel]") { chars ->
                onStatus?.invoke("Recibiendo respuesta de $fallbackLabel ($chars caracteres)...")
            }
        }
    }

    suspend fun testTextConnection(): Result<String> {
        return try {
            val text = streamWithFallback(
                primary = fallbackTextModel,
                fallback = primaryTextModel,
                prompt = "Responde brevemente en español: Conexión activa con VideoCraft AI.",
                operation = "testTextConnection",
                primaryLabel = FLASH_FAST_FALLBACK_MODEL,
                fallbackLabel = FLASH_PRIMARY_MODEL
            ).trim()
            if (text.isNotBlank()) {
                Result.success(text)
            } else {
                val msg = "El modelo devolvió una respuesta vacía."
                Log.e(TAG, "testTextConnection: $msg")
                Result.failure(IllegalStateException(msg))
            }
        } catch (e: TimeoutCancellationException) {
            val msg = formatRealError("testTextConnection (timeout 180s)", e)
            Result.failure(IllegalStateException("Tiempo de espera agotado (180s). $msg"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(formatRealError("testTextConnection", e), e))
        }
    }

    suspend fun enhancePrompt(
        simplePrompt: String,
        genre: CinemaGenre,
        style: VisualStyleEnum
    ): Result<String> {
        val clean = simplePrompt.trim().ifEmpty { "Una escena cinematográfica de alto impacto" }
        val instruction = """
            Eres un director de fotografía de Hollywood. Expande esta idea en un prompt cinematográfico visual y detallado en español (máximo 3 oraciones).
            Incluye óptica de cámara, iluminación, atmósfera y composición. No incluyas comillas ni introducciones.
            Idea: "$clean"
            Género: ${genre.displayName}
            Estilo visual: ${style.label}
        """.trimIndent()

        return try {
            val text = streamWithFallback(
                primary = fallbackTextModel,
                fallback = primaryTextModel,
                prompt = instruction,
                operation = "enhancePrompt",
                primaryLabel = FLASH_FAST_FALLBACK_MODEL,
                fallbackLabel = FLASH_PRIMARY_MODEL
            ).trim()
            if (text.isNotBlank()) {
                Result.success(text)
            } else {
                Result.failure(IllegalStateException("Gemini no devolvió texto mejorado."))
            }
        } catch (e: TimeoutCancellationException) {
            val msg = formatRealError("enhancePrompt (timeout 180s)", e)
            Result.failure(IllegalStateException("Tiempo de espera agotado (180s) mejorando el prompt. $msg"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(formatRealError("enhancePrompt", e), e))
        }
    }

    /**
     * Generates a movie in multiple fast streamed parts:
     * 1) Outline (title, tagline, synopsis, act names) with gemini-3.5-flash-lite (MINIMAL thinking).
     * 2+) Scenes in batches of 2 with streaming and automatic failover between Flash models.
     */
    suspend fun generateAiMovie(
        prompt: String,
        genre: CinemaGenre,
        productionType: MovieProductionType = MovieProductionType.CINEMATIC_TRAILER,
        aspectRatio: AspectRatioType = AspectRatioType.RATIO_16_9,
        onProgress: ((stage: String, progress: Float) -> Unit)? = null
    ): Result<AiMovieProject> {
        val cleanPrompt = prompt.trim().ifEmpty { "Una expedición cinematográfica hacia un mundo desconocido" }
        val sceneCount = productionType.sceneCount.coerceAtLeast(1)
        val totalBatches = (sceneCount + SCENE_BATCH_SIZE - 1) / SCENE_BATCH_SIZE
        val totalParts = 1 + totalBatches

        return try {
            // Part 1: Fast story outline
            onProgress?.invoke("Parte 1/$totalParts: Creando título, sinopsis y actos (streaming)...", 0.04f)
            val outlinePrompt = """
                Eres un director de cine en VideoCraft AI.
                Crea únicamente la estructura base en español para una película/tráiler de exactamente $sceneCount escenas.
                Idea: "$cleanPrompt"
                Género: ${genre.displayName}
                Devuelve title, tagline, synopsis breve y exactamente $sceneCount nombres cortos en actNames.
            """.trimIndent()

            val outlineJsonString = streamWithFallback(
                primary = primaryOutlineModel,
                fallback = fallbackOutlineModel,
                prompt = outlinePrompt,
                operation = "generateAiMovie.outline",
                primaryLabel = FLASH_FAST_FALLBACK_MODEL,
                fallbackLabel = FLASH_PRIMARY_MODEL,
                onStatus = { status ->
                    onProgress?.invoke("Parte 1/$totalParts: $status", 0.07f)
                }
            )
            if (outlineJsonString.isBlank()) {
                return Result.failure(IllegalStateException("La Parte 1 (historia base) devolvió JSON vacío."))
            }

            val outlineJson = JSONObject(outlineJsonString)
            val title = outlineJson.optString("title", "PRODUCCIÓN CINEMATOGRÁFICA")
                .ifBlank { "PRODUCCIÓN CINEMATOGRÁFICA" }
            val tagline = outlineJson.optString("tagline", "Una historia generada por Inteligencia Artificial.")
            val synopsis = outlineJson.optString("synopsis", "Obra audiovisual dirigida con Gemini Flash.")
            val actNamesArr = outlineJson.optJSONArray("actNames")
            val actNames = (0 until sceneCount).map { idx ->
                actNamesArr?.optString(idx)?.takeIf { it.isNotBlank() } ?: "Acto ${idx + 1}"
            }

            Log.d(TAG, "generateAiMovie outline ready: title='$title', acts=$actNames")

            // Part 2..N: Generate scenes in small streamed batches
            val allScenes = mutableListOf<MovieScene>()
            for (batchIndex in 0 until totalBatches) {
                currentCoroutineContext().ensureActive()
                val startIdx = batchIndex * SCENE_BATCH_SIZE
                val endIdx = minOf(startIdx + SCENE_BATCH_SIZE, sceneCount)
                val partNumber = batchIndex + 2
                val batchActs = (startIdx until endIdx).joinToString(", ") { i ->
                    "Escena ${i + 1}: \"${actNames[i]}\""
                }
                val baseProgress = 0.08f + (0.16f * (batchIndex.toFloat() / totalBatches.coerceAtLeast(1)))
                onProgress?.invoke(
                    "Parte $partNumber/$totalParts: Generando escenas ${startIdx + 1}–$endIdx de $sceneCount (streaming)...",
                    baseProgress
                )

                val batchPrompt = """
                    Eres un director de cine en VideoCraft AI. Continúa la película sin repetir escenas previas.
                    Título: "$title"
                    Sinopsis: "$synopsis"
                    Género: ${genre.displayName}
                    Idea original: "$cleanPrompt"
                    Genera EXACTAMENTE ${endIdx - startIdx} escenas: $batchActs.
                    Numera sceneNumber desde ${startIdx + 1} hasta $endIdx.
                    Cada escena necesita un visualPrompt muy descriptivo (escenario, personajes, luz, colores, acción) sin texto ni marcas de agua, y diálogo en español.
                """.trimIndent()

                val batchJsonString = streamWithFallback(
                    primary = primaryScenesBatchModel,
                    fallback = fallbackScenesBatchModel,
                    prompt = batchPrompt,
                    operation = "generateAiMovie.scenes[${startIdx + 1}..$endIdx]",
                    primaryLabel = FLASH_PRIMARY_MODEL,
                    fallbackLabel = FLASH_FAST_FALLBACK_MODEL,
                    onStatus = { status ->
                        onProgress?.invoke("Parte $partNumber/$totalParts (escenas ${startIdx + 1}–$endIdx): $status", baseProgress + 0.02f)
                    }
                )
                if (batchJsonString.isBlank()) {
                    return Result.failure(
                        IllegalStateException("La Parte $partNumber/$totalParts (escenas ${startIdx + 1}–$endIdx) devolvió JSON vacío.")
                    )
                }

                val parsedBatch = parseScenesBatchJson(batchJsonString, cleanPrompt, startIdx, actNames)
                allScenes.addAll(parsedBatch)
            }

            if (allScenes.isEmpty()) {
                return Result.failure(IllegalStateException("El modelo no generó escenas válidas."))
            }

            val movie = AiMovieProject(
                id = UUID.randomUUID().toString(),
                title = title,
                tagline = tagline,
                synopsis = synopsis,
                originalPrompt = cleanPrompt,
                genre = genre,
                productionType = productionType,
                aspectRatio = aspectRatio,
                director = "Firebase AI • Gemini Flash + Nano Banana 2.1",
                scenes = allScenes
            )
            Result.success(movie)
        } catch (e: TimeoutCancellationException) {
            val detail = formatRealError("generateAiMovie (timeout 180s)", e)
            Result.failure(IllegalStateException("Tiempo de espera agotado (180s) al generar la historia. $detail"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(formatRealError("generateAiMovie", e), e))
        }
    }

    suspend fun generateFullScreenplay(
        ideaPrompt: String,
        genre: CinemaGenre,
        style: VisualStyleEnum
    ): Result<FullScreenplay> {
        val cleanPrompt = ideaPrompt.trim().ifEmpty {
            "Una exploradora descubre una ciudad futurista escondida entre montañas donde una civilización ha permanecido oculta."
        }
        val instruction = """
            Eres un guionista cinematográfico galardonado.
            Escribe un guion estructurado completo en español de 4 escenas para la idea: "$cleanPrompt".
            Género: ${genre.displayName}. Estilo visual: ${style.label}.
            Describe detalladamente cada personaje y la acción visual de cada escena.
        """.trimIndent()

        return try {
            val jsonString = streamWithFallback(
                primary = primaryScreenplayModel,
                fallback = fallbackScreenplayModel,
                prompt = instruction,
                operation = "generateFullScreenplay",
                primaryLabel = FLASH_PRIMARY_MODEL,
                fallbackLabel = FLASH_FAST_FALLBACK_MODEL
            )
            if (jsonString.isBlank()) {
                return Result.failure(IllegalStateException("El modelo no devolvió guion JSON."))
            }
            val screenplay = parseScreenplayJson(jsonString, genre, style)
            Result.success(screenplay)
        } catch (e: TimeoutCancellationException) {
            val detail = formatRealError("generateFullScreenplay (timeout 180s)", e)
            Result.failure(IllegalStateException("Tiempo de espera agotado (180s) al escribir el guion. $detail"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IllegalStateException(formatRealError("generateFullScreenplay", e), e))
        }
    }

    /**
     * Generates a real image Bitmap using Gemini Nano Banana 2.1 (`gemini-nano-banana-2.1`),
     * saves it into app-private storage (`ai_frames/`), and returns its local `file://` URI string.
     */
    suspend fun generateSceneImage(
        context: Context,
        prompt: String,
        visualStyle: VisualStyleEnum = VisualStyleEnum.ANAMORPHIC_35MM,
        shotType: String = "Plano General Cinematográfico",
        lighting: String = "Iluminación volumétrica dramática",
        aspectRatio: AspectRatioType = AspectRatioType.RATIO_16_9
    ): Result<String> {
        val cleanPrompt = prompt.trim().ifEmpty { "A breathtaking cinematic sci-fi cityscape at night with neon reflections" }
        val fullImagePrompt = """
            Cinematic movie film still frame.
            Scene description: $cleanPrompt.
            Visual style: ${visualStyle.label} (${visualStyle.aspectHint}).
            Camera framing: $shotType.
            Lighting & mood: $lighting.
            Ultra-detailed photorealistic cinematography, rich depth of field, high dynamic range, no text, no subtitles, no watermarks, no UI borders.
        """.trimIndent()

        val model = when (aspectRatio) {
            AspectRatioType.RATIO_9_16, AspectRatioType.RATIO_4_5 -> imageModelPortrait
            AspectRatioType.RATIO_1_1 -> imageModelSquare
            AspectRatioType.RATIO_16_9 -> imageModelLandscape
        }

        return try {
            val response = withTimeout(AI_TIMEOUT_MS) {
                model.generateContent(fullImagePrompt)
            }
            val imagePart = response.candidates.firstOrNull()
                ?.content?.parts?.filterIsInstance<ImagePart>()
                ?.firstOrNull()

            val bitmap = imagePart?.image
                ?: return Result.failure(IllegalStateException("El modelo de imagen no devolvió ningún fotograma."))

            val savedUri = saveBitmapToAppStorage(context, bitmap)
            Result.success(savedUri)
        } catch (e: TimeoutCancellationException) {
            val detail = formatRealError("generateSceneImage (timeout 180s)", e)
            Result.failure(IllegalStateException("La generación de imagen superó los 180 segundos. $detail"))
        } catch (e: QuotaExceededException) {
            val detail = formatRealError("generateSceneImage (quota)", e)
            Result.failure(IllegalStateException("Cuota excedida o se requiere el plan Blaze en Firebase para Nano Banana 2.1. $detail"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val detail = formatRealError("generateSceneImage", e)
            val diagnostic = if (detail.contains("billing", ignoreCase = true) ||
                detail.contains("Blaze", ignoreCase = true) ||
                detail.contains("403")
            ) {
                "$detail (Verifica que el proyecto Firebase tenga habilitado el plan Blaze para Nano Banana 2.1)."
            } else {
                detail
            }
            Result.failure(IllegalStateException(diagnostic, e))
        }
    }

    private suspend fun saveBitmapToAppStorage(context: Context, bitmap: Bitmap): String =
        withContext(Dispatchers.IO) {
            val dir = File(context.filesDir, "ai_frames").apply {
                if (!exists()) mkdirs()
            }
            val file = File(dir, "frame_${UUID.randomUUID()}.jpg")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
            }
            Uri.fromFile(file).toString()
        }

    private fun parseScenesBatchJson(
        jsonString: String,
        originalPrompt: String,
        startIndex: Int,
        actNames: List<String>
    ): List<MovieScene> {
        val json = JSONObject(jsonString)
        val scenes = mutableListOf<MovieScene>()
        val scenesArr = json.optJSONArray("scenes") ?: return scenes

        for (i in 0 until scenesArr.length()) {
            val scObj = scenesArr.getJSONObject(i)
            val expectedNum = startIndex + i + 1
            val num = scObj.optInt("sceneNumber", expectedNum)
            val defaultAct = actNames.getOrNull(startIndex + i) ?: "Acto $num"
            val act = scObj.optString("actName", defaultAct).ifBlank { defaultAct }
            val visualPrompt = scObj.optString("visualPrompt", originalPrompt).ifBlank { originalPrompt }
            val shot = scObj.optString("shotType", "Plano Medio").ifBlank { "Plano Medio" }
            val motion = runCatching { CameraMotion.valueOf(scObj.optString("cameraMotion", "SLOW_ZOOM_IN")) }
                .getOrDefault(CameraMotion.SLOW_ZOOM_IN)
            val atmo = runCatching { AtmosphereEffect.valueOf(scObj.optString("atmosphere", "LENS_FLARE")) }
                .getOrDefault(AtmosphereEffect.LENS_FLARE)
            val speaker = scObj.optString("speaker", "NARRADOR").ifBlank { "NARRADOR" }
            val dialogue = scObj.optString("dialogue", "...")
            val dur = scObj.optDouble("durationSec", 6.0).toFloat().coerceIn(4f, 9f)
            val sfx = scObj.optString("sfxCue", "Banda sonora orquestal")

            val (col1, col2) = when (atmo) {
                AtmosphereEffect.CYBER_RAIN -> 0xFF8A2387L to 0xFF00E5FFL
                AtmosphereEffect.GLOWING_EMBERS -> 0xFFFF512FL to 0xFFDD2476L
                AtmosphereEffect.SPACE_STARS -> 0xFF000428L to 0xFF004E92L
                AtmosphereEffect.FOG_SMOKE -> 0xFF0F2027L to 0xFF203A43L
                AtmosphereEffect.LENS_FLARE -> 0xFFF12711L to 0xFFF5AF19L
                else -> 0xFF141E30L to 0xFF243B55L
            }

            scenes.add(
                MovieScene(
                    id = UUID.randomUUID().toString(),
                    sceneNumber = num,
                    actName = act,
                    visualPrompt = visualPrompt,
                    shotType = shot,
                    cameraMotion = motion,
                    atmosphere = atmo,
                    speaker = speaker,
                    dialogue = dialogue,
                    durationSec = dur,
                    primaryColorHex = col1,
                    secondaryColorHex = col2,
                    filter = VideoFilter.CINEMATIC,
                    sfxCue = sfx,
                    imageUri = null
                )
            )
        }
        return scenes
    }

    private fun parseScreenplayJson(
        jsonString: String,
        genre: CinemaGenre,
        style: VisualStyleEnum
    ): FullScreenplay {
        val json = JSONObject(jsonString)
        val title = json.optString("title", "GUION CINEMATOGRÁFICO").ifBlank { "GUION CINEMATOGRÁFICO" }
        val logline = json.optString("logline", "Una historia cinematográfica.")
        val synopsis = json.optString("synopsis", "Sinopsis generada por Gemini.")

        val protObj = json.optJSONObject("protagonist")
        val protagonist = if (protObj != null) {
            CharacterProfile(
                name = protObj.optString("name", "Protagonista"),
                role = protObj.optString("role", "Protagonista"),
                apparentAge = protObj.optString("apparentAge", "30 años"),
                physicalDescription = protObj.optString("physicalDescription", "Aspecto cinematográfico."),
                wardrobe = protObj.optString("wardrobe", "Vestuario de época/futurista."),
                personality = protObj.optString("personality", "Valiente y resuelto."),
                voiceTone = protObj.optString("voiceTone", "Firme"),
                avatarColorHex = 0xFF7F5AF0L
            )
        } else {
            CharacterProfile(
                name = "Protagonista",
                physicalDescription = "Presencia cinematográfica.",
                wardrobe = "Indumentaria principal.",
                personality = "Determinado."
            )
        }

        val antObj = json.optJSONObject("antagonist")
        val antagonist = if (antObj != null) {
            CharacterProfile(
                name = antObj.optString("name", "Antagonista"),
                role = antObj.optString("role", "Antagonista"),
                apparentAge = antObj.optString("apparentAge", "Indefinida"),
                physicalDescription = antObj.optString("physicalDescription", "Figura misteriosa."),
                wardrobe = antObj.optString("wardrobe", "Túnica o blindaje oscuro."),
                personality = antObj.optString("personality", "Calculador."),
                voiceTone = antObj.optString("voiceTone", "Grave"),
                avatarColorHex = 0xFFFF3B5CL
            )
        } else null

        val scenesList = mutableListOf<ScreenplaySceneData>()
        val scenesArr = json.optJSONArray("scenes")
        if (scenesArr != null) {
            for (i in 0 until scenesArr.length()) {
                val scObj = scenesArr.getJSONObject(i)
                val sceneNum = scObj.optInt("sceneNumber", i + 1)
                val heading = scObj.optString("sceneHeading", "EXT. ESCENA $sceneNum - DÍA")
                val visual = scObj.optString("visualAction", "Acción cinematográfica en desarrollo.")
                val speaker = scObj.optString("speaker", "NARRADOR")
                val dialogue = scObj.optString("dialogue", "...")
                val duration = scObj.optDouble("durationSec", 6.0).toFloat()
                val sfx = scObj.optString("soundEffects", "Atmósfera ambiental")

                val shot = runCatching { ShotTypeEnum.valueOf(scObj.optString("shotType", "WIDE_SHOT")) }
                    .getOrDefault(ShotTypeEnum.WIDE_SHOT)
                val camMove = runCatching { CameraMoveEnum.valueOf(scObj.optString("cameraMove", "DOLLY_IN")) }
                    .getOrDefault(CameraMoveEnum.DOLLY_IN)
                val light = runCatching { LightingStyleEnum.valueOf(scObj.optString("lighting", "GOLDEN_HOUR")) }
                    .getOrDefault(LightingStyleEnum.GOLDEN_HOUR)

                scenesList.add(
                    ScreenplaySceneData(
                        sceneNumber = sceneNum,
                        sceneHeading = heading,
                        visualAction = visual,
                        characterDialogues = listOf(speaker to dialogue),
                        shotSuggestion = shot,
                        cameraMoveSuggestion = camMove,
                        lightingSuggestion = light,
                        durationSec = duration,
                        soundEffects = sfx
                    )
                )
            }
        }

        if (scenesList.isEmpty()) {
            throw IllegalStateException("El guion recibido no contiene escenas.")
        }

        return FullScreenplay(
            title = title,
            logline = logline,
            synopsis = synopsis,
            genre = genre,
            visualStyle = style,
            protagonist = protagonist,
            antagonist = antagonist,
            scenes = scenesList
        )
    }
}
