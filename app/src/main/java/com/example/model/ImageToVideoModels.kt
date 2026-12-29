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

data class VideoGenerationJob(
    val jobId: String,
    val prompt: String,
    val cameraPreset: String,
    val aspectRatio: String,
    val resolution: String = "720p",
    val durationSec: Int = 6,
    val model: String = "veo-3.1-fast-generate-001",
    val status: VideoJobStatus = VideoJobStatus.QUEUED,
    val progress: Int = 0,
    val videoUrl: String? = null,
    val errorMessage: String? = null,
    val createdAtMs: Long = 0L
)

data class VideoDailyQuota(
    val usedCount: Int = 0,
    val dailyLimit: Int = 2
) {
    val remaining: Int get() = (dailyLimit - usedCount).coerceAtLeast(0)
    val isExhausted: Boolean get() = usedCount >= dailyLimit
}
