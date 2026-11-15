package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import com.example.model.*
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.ai.type.ImageConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.ImageSize
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

private const val TAG = "FirebaseAiStudioEngine"
private const val AI_TIMEOUT_MS = 60_000L

object FirebaseAiStudioEngine {

    private val textModel by lazy {
        Firebase.ai.generativeModel("gemini-3.8-flash")
    }

    private val movieSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "title" to Schema.string(description = "Título cinematográfico en mayúsculas"),
                "tagline" to Schema.string(description = "Frase promocional épica de una línea"),
                "synopsis" to Schema.string(description = "Sinopsis de 2 a 4 oraciones"),
                "scenes" to Schema.array(
                    description = "Lista de escenas cinematográficas",
                    items = Schema.obj(
                        properties = mapOf(
                            "sceneNumber" to Schema.integer(description = "Número secuencial de escena"),
                            "actName" to Schema.string(description = "Nombre corto del acto o escena"),
                            "visualPrompt" to Schema.string(description = "Descripción visual cinematográfica detallada en inglés o español para generar imagen, sin texto ni marcas"),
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
                            "speaker" to Schema.string(description = "Nombre del personaje que habla o NARRADOR"),
                            "dialogue" to Schema.string(description = "Línea de diálogo dramático en español"),
                            "durationSec" to Schema.double(description = "Duración de la escena entre 4.5 y 8.0"),
                            "sfxCue" to Schema.string(description = "Efectos sonoros recomendados")
                        )
                    )
                )
            )
        )
    }

    private val movieModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = movieSchema
                temperature = 0.75f
            }
        )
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

    private val screenplayModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = screenplaySchema
                temperature = 0.75f
            }
        )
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

    suspend fun testTextConnection(): Result<String> {
        return try {
            val response = withTimeout(AI_TIMEOUT_MS) {
                textModel.generateContent("Responde brevemente en español: Conexión activa con VideoCraft AI.")
            }
            val text = response.text?.trim()
            if (!text.isNullOrBlank()) {
                Result.success(text)
            } else {
                Result.failure(IllegalStateException("El modelo devolvió una respuesta vacía."))
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Text connection test timed out", e)
            Result.failure(IllegalStateException("Tiempo de espera agotado (60s) al conectar con Gemini."))
        } catch (e: QuotaExceededException) {
            Log.e(TAG, "Quota exceeded during connection test", e)
            Result.failure(IllegalStateException("Límite de cuota excedido. Intenta más tarde."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Firebase AI connection test failed", e)
            Result.failure(IllegalStateException(e.localizedMessage ?: "Error al conectar con Firebase AI."))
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
            val response = withTimeout(AI_TIMEOUT_MS) {
                textModel.generateContent(instruction)
            }
            val text = response.text?.trim()
            if (!text.isNullOrBlank()) {
                Result.success(text)
            } else {
                Result.failure(IllegalStateException("Gemini no devolvió texto mejorado."))
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "enhancePrompt timed out", e)
            Result.failure(IllegalStateException("Tiempo de espera agotado (60s) mejorando el prompt."))
        } catch (e: QuotaExceededException) {
            Log.e(TAG, "Quota exceeded during enhancePrompt", e)
            Result.failure(IllegalStateException("Límite de cuota excedido al mejorar el prompt."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "enhancePrompt failed", e)
            Result.failure(IllegalStateException(e.localizedMessage ?: "Error al mejorar prompt con IA."))
        }
    }

    suspend fun generateAiMovie(
        prompt: String,
        genre: CinemaGenre,
        productionType: MovieProductionType = MovieProductionType.CINEMATIC_TRAILER,
        aspectRatio: AspectRatioType = AspectRatioType.RATIO_16_9
    ): Result<AiMovieProject> {
        val cleanPrompt = prompt.trim().ifEmpty { "Una expedición cinematográfica hacia un mundo desconocido" }
        val sceneCount = productionType.sceneCount
        val instruction = """
            Eres un director de cine profesional en VideoCraft AI.
            Crea la estructura completa de una película/tráiler de exactamente $sceneCount escenas basada en esta idea: "$cleanPrompt".
            Género: ${genre.displayName}.
            Cada escena debe tener un `visualPrompt` muy descriptivo de lo que se ve en el fotograma (escenario, personajes, luz, colores, acción) listo para ilustrar la escena.
            Todos los diálogos y textos deben estar en español.
        """.trimIndent()

        return try {
            val response = withTimeout(AI_TIMEOUT_MS) {
                movieModel.generateContent(instruction)
            }
            val jsonString = response.text
                ?: return Result.failure(IllegalStateException("El modelo no devolvió contenido JSON."))
            val movie = parseMovieJson(jsonString, cleanPrompt, genre, productionType, aspectRatio)
            Result.success(movie)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "generateAiMovie timed out", e)
            Result.failure(IllegalStateException("Tiempo de espera agotado (60s) al generar la historia."))
        } catch (e: QuotaExceededException) {
            Log.e(TAG, "Quota exceeded during generateAiMovie", e)
            Result.failure(IllegalStateException("Cuota excedida en Gemini. Intenta nuevamente en unos momentos."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "generateAiMovie failed", e)
            Result.failure(IllegalStateException(e.localizedMessage ?: "Error al generar película con Gemini."))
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
            Escribe un guion estructurado completo en español de 4 a 5 escenas para la idea: "$cleanPrompt".
            Género: ${genre.displayName}. Estilo visual: ${style.label}.
            Describe detalladamente cada personaje y la acción visual de cada escena.
        """.trimIndent()

        return try {
            val response = withTimeout(AI_TIMEOUT_MS) {
                screenplayModel.generateContent(instruction)
            }
            val jsonString = response.text
                ?: return Result.failure(IllegalStateException("El modelo no devolvió guion JSON."))
            val screenplay = parseScreenplayJson(jsonString, genre, style)
            Result.success(screenplay)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "generateFullScreenplay timed out", e)
            Result.failure(IllegalStateException("Tiempo de espera agotado (60s) al escribir el guion."))
        } catch (e: QuotaExceededException) {
            Log.e(TAG, "Quota exceeded during generateFullScreenplay", e)
            Result.failure(IllegalStateException("Cuota excedida al generar el guion."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "generateFullScreenplay failed", e)
            Result.failure(IllegalStateException(e.localizedMessage ?: "Error al generar guion con Gemini."))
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
            Log.e(TAG, "Image generation timed out", e)
            Result.failure(IllegalStateException("La generación de imagen superó los 60 segundos. Intenta de nuevo."))
        } catch (e: QuotaExceededException) {
            Log.e(TAG, "Image generation quota exceeded", e)
            Result.failure(IllegalStateException("Cuota excedida o se requiere el plan Blaze en Firebase para generar imágenes con Nano Banana 2.1."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Image generation failed", e)
            val msg = e.localizedMessage ?: "Error al generar la imagen con IA."
            val diagnostic = if (msg.contains("billing", ignoreCase = true) || msg.contains("Blaze", ignoreCase = true) || msg.contains("403")) {
                "$msg (Verifica que el proyecto Firebase tenga habilitado el plan Blaze para generación de imágenes con Nano Banana 2.1)."
            } else {
                msg
            }
            Result.failure(IllegalStateException(diagnostic))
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

    private fun parseMovieJson(
        jsonString: String,
        originalPrompt: String,
        genre: CinemaGenre,
        productionType: MovieProductionType,
        aspectRatio: AspectRatioType
    ): AiMovieProject {
        val json = JSONObject(jsonString)
        val title = json.optString("title", "PRODUCCIÓN CINEMATOGRÁFICA").ifBlank { "PRODUCCIÓN CINEMATOGRÁFICA" }
        val tagline = json.optString("tagline", "Una historia generada por Inteligencia Artificial.")
        val synopsis = json.optString("synopsis", "Obra audiovisual dirigida con Gemini 3.8 Flash.")

        val scenes = mutableListOf<MovieScene>()
        val scenesArr = json.optJSONArray("scenes")
        if (scenesArr != null) {
            for (i in 0 until scenesArr.length()) {
                val scObj = scenesArr.getJSONObject(i)
                val num = scObj.optInt("sceneNumber", i + 1)
                val act = scObj.optString("actName", "Acto $num")
                val visualPrompt = scObj.optString("visualPrompt", originalPrompt)
                val shot = scObj.optString("shotType", "Plano Medio")
                val motion = runCatching { CameraMotion.valueOf(scObj.optString("cameraMotion", "SLOW_ZOOM_IN")) }
                    .getOrDefault(CameraMotion.SLOW_ZOOM_IN)
                val atmo = runCatching { AtmosphereEffect.valueOf(scObj.optString("atmosphere", "LENS_FLARE")) }
                    .getOrDefault(AtmosphereEffect.LENS_FLARE)
                val speaker = scObj.optString("speaker", "NARRADOR")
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
        }

        if (scenes.isEmpty()) {
            throw IllegalStateException("El modelo no generó escenas válidas.")
        }

        return AiMovieProject(
            id = UUID.randomUUID().toString(),
            title = title,
            tagline = tagline,
            synopsis = synopsis,
            originalPrompt = originalPrompt,
            genre = genre,
            productionType = productionType,
            aspectRatio = aspectRatio,
            director = "Firebase AI • Gemini 3.8 + Nano Banana 2.1",
            scenes = scenes
        )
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
