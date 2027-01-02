package com.example.model

enum class CameraMotionPreset(
    val label: String,
    val subtitle: String,
    val promptModifier: String
) {
    DOLLY_IN(
        label = "Dolly In",
        subtitle = "Acercamiento dramático",
        promptModifier = "smooth cinematic dolly-in camera movement toward the subject, shallow depth of field, subtle natural motion"
    ),
    ORBIT_360(
        label = "Órbita 360°",
        subtitle = "Giro alrededor",
        promptModifier = "slow steady orbital arc camera circling around the subject, parallax background depth, cinematic lighting"
    ),
    AERIAL_DRONE(
        label = "Dron Aéreo",
        subtitle = "Plano épico en ascenso",
        promptModifier = "sweeping aerial drone shot gliding smoothly forward and rising to reveal the full environment"
    ),
    TRACKING_SHOT(
        label = "Tracking",
        subtitle = "Seguimiento lateral",
        promptModifier = "fluid lateral tracking shot keeping the subject framed while moving smoothly across the scene"
    ),
    CRASH_ZOOM(
        label = "Crash Zoom",
        subtitle = "Impacto rápido",
        promptModifier = "dynamic fast cinematic push-in zoom with crisp motion energy and dramatic focus lock"
    ),
    WIND_PARTICLES(
        label = "Viento & Luz",
        subtitle = "Atmósfera viva",
        promptModifier = "gentle locked-off camera with flowing wind motion, drifting atmospheric particles, shifting volumetric light rays"
    )
}

enum class VideoJobStatus {
    QUEUED,
    PROCESSING,
    COMPLETED,
    FAILED;

    companion object {
        fun fromString(raw: String?): VideoJobStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: QUEUED
    }
}

const val MAX_DIALOGUE_WORDS = 12

val VOICE_TONE_SUGGESTIONS = listOf(
    "Cálido y nostálgico",
    "Alegre y expresivo",
    "Sereno y suave",
    "Decidido y firme",
    "Susurro misterioso"
)

fun countDialogueWords(text: String): Int =
    text.trim().split(Regex("\\s+")).count { it.isNotBlank() }

fun buildCinematicVideoPrompt(
    userPrompt: String,
    cameraPreset: CameraMotionPreset,
    generateAudio: Boolean,
    characterName: String,
    dialogue: String,
    voiceTone: String,
    ambientSounds: String
): String {
    val cleanScene = userPrompt.trim().ifBlank {
        "Animate this scene smoothly with natural cinematic motion"
    }
    val cleanCharacter = characterName.trim()
    val cleanDialogue = dialogue.trim().trim('"', '“', '”').trim()
    val cleanTone = voiceTone.trim()
    val cleanAmbient = ambientSounds.trim()

    return buildString {
        append(cleanScene)
        if (!cleanScene.endsWith(".")) append(".")
        append(" ")
        append(cameraPreset.promptModifier)
        append(".")
        if (generateAudio) {
            if (cleanDialogue.isNotBlank()) {
                val speaker = cleanCharacter.ifBlank { "el personaje" }
                val tone = cleanTone.ifBlank { "natural" }
                append(" En español latino, ")
                append(speaker)
                append(" habla con tono ")
                append(tone)
                append(" y labios sincronizados diciendo: \"")
                append(cleanDialogue)
                append("\".")
            }
            if (cleanAmbient.isNotBlank()) {
                append(" Sonidos de fondo: ")
                append(cleanAmbient)
                if (!cleanAmbient.endsWith(".")) append(".")
            }
        }
    }.trim().take(1400)
}

data class VideoGenerationJob(
    val jobId: String,
    val prompt: String,
    val cameraPreset: String,
    val aspectRatio: String,
    val resolution: String = "720p",
    val durationSec: Int = 6,
    val generateAudio: Boolean = false,
    val characterName: String = "",
    val dialogue: String = "",
    val voiceTone: String = "",
    val ambientSounds: String = "",
    val model: String = "veo-3.1-fast-generate-001",
    val status: VideoJobStatus = VideoJobStatus.QUEUED,
    val progress: Int = 0,
    val videoUrl: String? = null,
    val errorMessage: String? = null,
    val createdAtMs: Long = 0L
)

data class VideoDailyQuota(
    val usedCount: Int = 0,
    val pendingCount: Int = 0,
    val dailyLimit: Int = 2
) {
    val reservedTotal: Int get() = usedCount + pendingCount
    val remaining: Int get() = (dailyLimit - reservedTotal).coerceAtLeast(0)
    val isExhausted: Boolean get() = dailyLimit <= 0 || reservedTotal >= dailyLimit
}

data class VideoMonthlyQuota(
    val usedCount: Int = 0,
    val pendingCount: Int = 0,
    val monthlyLimit: Int = 6
) {
    val reservedTotal: Int get() = usedCount + pendingCount
    val remaining: Int get() = (monthlyLimit - reservedTotal).coerceAtLeast(0)
    val isExhausted: Boolean get() = monthlyLimit <= 0 || reservedTotal >= monthlyLimit
}

enum class SubscriptionPlan(
    val planId: String,
    val displayName: String,
    val priceCop: Int,
    val priceLabel: String,
    val monthlyVideos: Int,
    val playProductId: String?,
    val tagline: String,
    val features: List<String>
) {
    FREE(
        planId = "FREE",
        displayName = "Gratis",
        priceCop = 0,
        priceLabel = "$0 / mes",
        monthlyVideos = 0,
        playProductId = null,
        tagline = "Solo guiones",
        features = listOf(
            "Guiones e ideas con IA",
            "Sin generación de video",
            "Ideal para probar tus historias"
        )
    ),
    BASIC(
        planId = "BASIC",
        displayName = "Básico",
        priceCop = 29900,
        priceLabel = "$29.900 / mes",
        monthlyVideos = 6,
        playProductId = "videocraft_basic_monthly",
        tagline = "Para empezar a crear",
        features = listOf(
            "6 videos de 6 segundos al mes",
            "Máximo 2 videos por día",
            "Voz y sonido nativo opcional",
            "Solo descuenta si el video sale bien"
        )
    ),
    CREATOR(
        planId = "CREATOR",
        displayName = "Creador",
        priceCop = 79900,
        priceLabel = "$79.900 / mes",
        monthlyVideos = 18,
        playProductId = "videocraft_creator_monthly",
        tagline = "El más popular",
        features = listOf(
            "18 videos de 6 segundos al mes",
            "Máximo 2 videos por día",
            "Voz y sonido nativo opcional",
            "Solo descuenta si el video sale bien"
        )
    ),
    PRO(
        planId = "PRO",
        displayName = "Pro",
        priceCop = 149900,
        priceLabel = "$149.900 / mes",
        monthlyVideos = 35,
        playProductId = "videocraft_pro_monthly",
        tagline = "Producción constante",
        features = listOf(
            "35 videos de 6 segundos al mes",
            "Máximo 2 videos por día",
            "Voz y sonido nativo opcional",
            "Solo descuenta si el video sale bien"
        )
    );

    companion object {
        fun fromId(raw: String?): SubscriptionPlan =
            entries.firstOrNull { it.planId.equals(raw, ignoreCase = true) } ?: BASIC
    }
}

data class UserSubscription(
    val plan: SubscriptionPlan = SubscriptionPlan.BASIC,
    val isTestMode: Boolean = true,
    val isExplicitlySet: Boolean = false
)

fun humanizeVideoError(raw: String?): String {
    val msg = raw?.trim().orEmpty()
    if (msg.isBlank()) return "Ocurrió un problema inesperado. Intenta de nuevo en unos segundos."
    val lower = msg.lowercase()
    return when {
        "<!doctype html" in lower || "error 404" in lower ->
            "El servicio de video está actualizándose o no responde. Intenta de nuevo en unos minutos."
        "bucket" in lower && "not found" in lower ->
            "Falta activar el almacenamiento en la nube (Firebase Storage) para guardar el MP4."
        "free_plan_no_video" in lower || "plan gratis" in lower ->
            "Tu plan Gratis solo incluye guiones. Elige un plan en la pestaña Planes para crear videos."
        "daily" in lower || "2 videos" in lower || "límite diario" in lower ->
            "Ya usaste tus 2 videos de hoy. Vuelve mañana para crear más."
        "monthly" in lower || "este mes" in lower ->
            "Ya usaste los videos incluidos en tu plan este mes. Puedes cambiar de plan en Planes."
        "12 palabras" in lower ->
            msg
        "filtros de seguridad" in lower || "safety" in lower || "rai" in lower ->
            "Esta foto o descripción fue bloqueada por seguridad. Prueba con otra imagen o texto."
        "401" in lower || "sesión" in lower || "token" in lower ->
            "Tu sesión expiró. Cierra sesión y vuelve a entrar con Google."
        "403" in lower && "permission" in lower ->
            "Faltan permisos en el servidor para crear o guardar el video."
        "413" in lower || "demasiado grande" in lower ->
            "La foto es muy pesada. Elige una imagen más ligera."
        "timeout" in lower || "timed out" in lower ->
            "La conexión tardó demasiado. Revisa tu internet e intenta otra vez."
        "unknownhost" in lower || "unable to resolve" in lower || "failed to connect" in lower ->
            "No hay conexión con el servidor. Revisa tu internet e intenta de nuevo."
        else -> msg.take(220)
    }
}
