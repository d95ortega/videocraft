package com.example.data

import androidx.annotation.Keep
import com.example.model.*
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties

@Keep
@IgnoreExtraProperties
data class FirestoreUserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val photoUrl: String? = null,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

object FirestoreMappers {

    private inline fun <reified T : Enum<T>> safeEnum(raw: String?, default: T): T {
        if (raw.isNullOrBlank()) return default
        return enumValues<T>().firstOrNull { it.name == raw } ?: default
    }

    private fun clipToMap(clip: VideoClip): Map<String, Any> {
        val raw = mutableMapOf<String, Any?>(
            "clipId" to clip.id,
            "name" to clip.name.take(120),
            "uri" to clip.uri?.takeIf { it.isNotBlank() && it.length <= 1000 },
            "durationSec" to clip.durationSec.toDouble(),
            "startTrimSec" to clip.startTrimSec.toDouble(),
            "endTrimSec" to clip.endTrimSec.toDouble(),
            "filter" to clip.filter.name,
            "speed" to clip.speed.toDouble(),
            "volume" to clip.volume.toDouble(),
            "stockScene" to clip.stockScene.name,
            "transitionIn" to clip.transitionIn.name
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }

    private fun mapToClip(data: Map<String, Any?>): VideoClip {
        return VideoClip(
            id = (data["clipId"] as? String).orEmpty().ifBlank { java.util.UUID.randomUUID().toString() },
            name = (data["name"] as? String).orEmpty().ifBlank { "Clip" },
            uri = (data["uri"] as? String)?.takeIf { it.isNotBlank() },
            durationSec = ((data["durationSec"] as? Number)?.toDouble() ?: 3.5).toFloat(),
            startTrimSec = ((data["startTrimSec"] as? Number)?.toDouble() ?: 0.0).toFloat(),
            endTrimSec = ((data["endTrimSec"] as? Number)?.toDouble() ?: 3.5).toFloat(),
            filter = safeEnum(data["filter"] as? String, VideoFilter.ORIGINAL),
            speed = ((data["speed"] as? Number)?.toDouble() ?: 1.0).toFloat().coerceAtLeast(0.25f),
            volume = ((data["volume"] as? Number)?.toDouble() ?: 1.0).toFloat().coerceIn(0f, 1f),
            stockScene = safeEnum(data["stockScene"] as? String, StockSceneType.SUNSET_GRADIENT),
            transitionIn = safeEnum(data["transitionIn"] as? String, TransitionType.NONE)
        )
    }

    private fun textOverlayToMap(overlay: TextOverlay): Map<String, Any> {
        val raw = mutableMapOf<String, Any?>(
            "overlayId" to overlay.id,
            "text" to overlay.text.take(300),
            "startTimeSec" to overlay.startTimeSec.toDouble(),
            "endTimeSec" to overlay.endTimeSec.toDouble(),
            "textColorHex" to overlay.textColorHex,
            "backgroundColorHex" to overlay.backgroundColorHex,
            "fontSizeSp" to overlay.fontSizeSp.toLong(),
            "animation" to overlay.animation.name,
            "positionYPercent" to overlay.positionYPercent.toDouble()
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }

    private fun mapToTextOverlay(data: Map<String, Any?>): TextOverlay {
        return TextOverlay(
            id = (data["overlayId"] as? String).orEmpty().ifBlank { java.util.UUID.randomUUID().toString() },
            text = (data["text"] as? String).orEmpty(),
            startTimeSec = ((data["startTimeSec"] as? Number)?.toDouble() ?: 0.0).toFloat(),
            endTimeSec = ((data["endTimeSec"] as? Number)?.toDouble() ?: 3.0).toFloat(),
            textColorHex = (data["textColorHex"] as? Number)?.toLong() ?: 0xFFFFFFFFL,
            backgroundColorHex = (data["backgroundColorHex"] as? Number)?.toLong(),
            fontSizeSp = (data["fontSizeSp"] as? Number)?.toInt() ?: 22,
            animation = safeEnum(data["animation"] as? String, TextAnimation.POP),
            positionYPercent = ((data["positionYPercent"] as? Number)?.toDouble() ?: 0.5).toFloat()
        )
    }

    private fun stickerToMap(sticker: StickerOverlay): Map<String, Any> {
        return mapOf(
            "stickerId" to sticker.id,
            "emoji" to sticker.emoji.take(16),
            "startTimeSec" to sticker.startTimeSec.toDouble(),
            "endTimeSec" to sticker.endTimeSec.toDouble(),
            "posXPercent" to sticker.posXPercent.toDouble(),
            "posYPercent" to sticker.posYPercent.toDouble(),
            "scale" to sticker.scale.toDouble()
        )
    }

    private fun mapToSticker(data: Map<String, Any?>): StickerOverlay {
        return StickerOverlay(
            id = (data["stickerId"] as? String).orEmpty().ifBlank { java.util.UUID.randomUUID().toString() },
            emoji = (data["emoji"] as? String).orEmpty().ifBlank { "✨" },
            startTimeSec = ((data["startTimeSec"] as? Number)?.toDouble() ?: 0.0).toFloat(),
            endTimeSec = ((data["endTimeSec"] as? Number)?.toDouble() ?: 3.0).toFloat(),
            posXPercent = ((data["posXPercent"] as? Number)?.toDouble() ?: 0.5).toFloat(),
            posYPercent = ((data["posYPercent"] as? Number)?.toDouble() ?: 0.5).toFloat(),
            scale = ((data["scale"] as? Number)?.toDouble() ?: 1.0).toFloat()
        )
    }

    private fun audioToMap(audio: AudioTrack): Map<String, Any> {
        return mapOf(
            "trackId" to audio.id,
            "title" to audio.title.take(120),
            "artist" to audio.artist.take(120),
            "genre" to audio.genre.take(80),
            "durationSec" to audio.durationSec.toDouble(),
            "bpm" to audio.bpm.toLong(),
            "volume" to audio.volume.toDouble(),
            "muted" to audio.isMuted,
            "noteFrequencies" to audio.noteFrequencies.map { it.toLong() }.take(32)
        )
    }

    private fun mapToAudio(data: Map<String, Any?>): AudioTrack {
        val rawFreqs = data["noteFrequencies"] as? List<*>
        val freqs = rawFreqs?.mapNotNull { (it as? Number)?.toInt() }
            ?.takeIf { it.isNotEmpty() }
            ?: listOf(261, 329, 392, 523)

        return AudioTrack(
            id = (data["trackId"] as? String).orEmpty().ifBlank { "track_synth" },
            title = (data["title"] as? String).orEmpty().ifBlank { "Audio" },
            artist = (data["artist"] as? String).orEmpty().ifBlank { "VideoCraft" },
            genre = (data["genre"] as? String).orEmpty().ifBlank { "Instrumental" },
            durationSec = ((data["durationSec"] as? Number)?.toDouble() ?: 30.0).toFloat(),
            bpm = (data["bpm"] as? Number)?.toInt() ?: 120,
            volume = ((data["volume"] as? Number)?.toDouble() ?: 0.8).toFloat(),
            isMuted = (data["muted"] as? Boolean) ?: false,
            noteFrequencies = freqs
        )
    }

    fun projectToCreateMap(project: VideoProject, userId: String): Map<String, Any> {
        val raw = mutableMapOf<String, Any?>(
            "userId" to userId,
            "title" to project.title.trim().ifEmpty { "Mi Video" }.take(200),
            "aspectRatioTag" to project.aspectRatio.tag,
            "clips" to project.clips.take(50).map(::clipToMap),
            "textOverlays" to project.textOverlays.take(100).map(::textOverlayToMap),
            "stickers" to project.stickers.take(100).map(::stickerToMap),
            "audioTrack" to project.audioTrack?.let(::audioToMap),
            "exported" to project.isExported,
            "exportedUri" to project.exportedUri?.takeIf { it.isNotBlank() && it.length <= 1000 },
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }

    fun projectToUpdateMap(project: VideoProject): Map<String, Any> {
        val raw = mutableMapOf<String, Any?>(
            "title" to project.title.trim().ifEmpty { "Mi Video" }.take(200),
            "aspectRatioTag" to project.aspectRatio.tag,
            "clips" to project.clips.take(50).map(::clipToMap),
            "textOverlays" to project.textOverlays.take(100).map(::textOverlayToMap),
            "stickers" to project.stickers.take(100).map(::stickerToMap),
            "exported" to project.isExported,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        if (project.audioTrack != null) {
            raw["audioTrack"] = audioToMap(project.audioTrack)
        }
        val exportedUri = project.exportedUri?.takeIf { it.isNotBlank() && it.length <= 1000 }
        if (exportedUri != null) {
            raw["exportedUri"] = exportedUri
        }
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }

    @Suppress("UNCHECKED_CAST")
    fun snapshotToProject(doc: DocumentSnapshot): VideoProject? {
        val data = doc.data ?: return null
        val ratioTag = data["aspectRatioTag"] as? String ?: AspectRatioType.RATIO_9_16.tag
        val ratio = AspectRatioType.entries.firstOrNull { it.tag == ratioTag } ?: AspectRatioType.RATIO_9_16

        val clips = (data["clips"] as? List<*>)
            ?.mapNotNull { it as? Map<String, Any?> }
            ?.map(::mapToClip)
            ?: emptyList()

        val textOverlays = (data["textOverlays"] as? List<*>)
            ?.mapNotNull { it as? Map<String, Any?> }
            ?.map(::mapToTextOverlay)
            ?: emptyList()

        val stickers = (data["stickers"] as? List<*>)
            ?.mapNotNull { it as? Map<String, Any?> }
            ?.map(::mapToSticker)
            ?: emptyList()

        val audioMap = data["audioTrack"] as? Map<String, Any?>
        val audioTrack = audioMap?.let(::mapToAudio)

        val createdMs = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            ?.toDate()?.time ?: System.currentTimeMillis()
        val updatedMs = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            ?.toDate()?.time ?: createdMs

        return VideoProject(
            id = doc.id,
            title = (data["title"] as? String).orEmpty().ifBlank { "Mi Video" },
            aspectRatio = ratio,
            clips = clips,
            textOverlays = textOverlays,
            stickers = stickers,
            audioTrack = audioTrack,
            createdAt = createdMs,
            updatedAt = updatedMs,
            isExported = (data["exported"] as? Boolean) ?: false,
            exportedUri = (data["exportedUri"] as? String)?.takeIf { it.isNotBlank() }
        )
    }

    private fun sceneToMap(scene: MovieScene): Map<String, Any> {
        val raw = mutableMapOf<String, Any?>(
            "sceneId" to scene.id,
            "sceneNumber" to scene.sceneNumber.toLong(),
            "actName" to scene.actName.take(150),
            "visualPrompt" to scene.visualPrompt.take(1000),
            "shotType" to scene.shotType.take(120),
            "cameraMotion" to scene.cameraMotion.name,
            "atmosphere" to scene.atmosphere.name,
            "speaker" to scene.speaker.take(80),
            "dialogue" to scene.dialogue.take(500),
            "durationSec" to scene.durationSec.toDouble(),
            "primaryColorHex" to scene.primaryColorHex,
            "secondaryColorHex" to scene.secondaryColorHex,
            "filter" to scene.filter.name,
            "sfxCue" to scene.sfxCue?.takeIf { it.isNotBlank() }?.take(200),
            "imageUri" to scene.imageUri?.takeIf { it.isNotBlank() && it.length <= 500 }
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }

    private fun mapToScene(data: Map<String, Any?>): MovieScene {
        return MovieScene(
            id = (data["sceneId"] as? String).orEmpty().ifBlank { java.util.UUID.randomUUID().toString() },
            sceneNumber = (data["sceneNumber"] as? Number)?.toInt() ?: 1,
            actName = (data["actName"] as? String).orEmpty().ifBlank { "Escena" },
            visualPrompt = (data["visualPrompt"] as? String).orEmpty(),
            shotType = (data["shotType"] as? String).orEmpty().ifBlank { "Plano Medio" },
            cameraMotion = safeEnum(data["cameraMotion"] as? String, CameraMotion.SLOW_ZOOM_IN),
            atmosphere = safeEnum(data["atmosphere"] as? String, AtmosphereEffect.NONE),
            speaker = (data["speaker"] as? String).orEmpty().ifBlank { "NARRADOR" },
            dialogue = (data["dialogue"] as? String).orEmpty(),
            durationSec = ((data["durationSec"] as? Number)?.toDouble() ?: 6.0).toFloat(),
            primaryColorHex = (data["primaryColorHex"] as? Number)?.toLong() ?: 0xFF141E30L,
            secondaryColorHex = (data["secondaryColorHex"] as? Number)?.toLong() ?: 0xFF243B55L,
            filter = safeEnum(data["filter"] as? String, VideoFilter.CINEMATIC),
            sfxCue = (data["sfxCue"] as? String)?.takeIf { it.isNotBlank() },
            imageUri = (data["imageUri"] as? String)?.takeIf { it.isNotBlank() }
        )
    }

    fun movieToCreateMap(movie: AiMovieProject, userId: String): Map<String, Any> {
        return mapOf(
            "userId" to userId,
            "title" to movie.title.trim().ifEmpty { "Película IA" }.take(200),
            "tagline" to movie.tagline.take(300),
            "synopsis" to movie.synopsis.take(2000),
            "originalPrompt" to movie.originalPrompt.take(2000),
            "genre" to movie.genre.name,
            "productionType" to movie.productionType.name,
            "aspectRatioTag" to movie.aspectRatio.tag,
            "director" to movie.director.take(120),
            "scenes" to movie.scenes.take(20).map(::sceneToMap),
            "exported" to movie.isExported,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }

    fun movieToUpdateMap(movie: AiMovieProject): Map<String, Any> {
        return mapOf(
            "title" to movie.title.trim().ifEmpty { "Película IA" }.take(200),
            "tagline" to movie.tagline.take(300),
            "synopsis" to movie.synopsis.take(2000),
            "originalPrompt" to movie.originalPrompt.take(2000),
            "genre" to movie.genre.name,
            "productionType" to movie.productionType.name,
            "aspectRatioTag" to movie.aspectRatio.tag,
            "director" to movie.director.take(120),
            "scenes" to movie.scenes.take(20).map(::sceneToMap),
            "exported" to movie.isExported,
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }

    @Suppress("UNCHECKED_CAST")
    fun snapshotToMovie(doc: DocumentSnapshot): AiMovieProject? {
        val data = doc.data ?: return null
        val ratioTag = data["aspectRatioTag"] as? String ?: AspectRatioType.RATIO_16_9.tag
        val ratio = AspectRatioType.entries.firstOrNull { it.tag == ratioTag } ?: AspectRatioType.RATIO_16_9
        val scenes = (data["scenes"] as? List<*>)
            ?.mapNotNull { it as? Map<String, Any?> }
            ?.map(::mapToScene)
            ?: emptyList()
        if (scenes.isEmpty()) return null

        val createdMs = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            ?.toDate()?.time ?: System.currentTimeMillis()

        return AiMovieProject(
            id = doc.id,
            title = (data["title"] as? String).orEmpty().ifBlank { "Película IA" },
            tagline = (data["tagline"] as? String).orEmpty(),
            synopsis = (data["synopsis"] as? String).orEmpty(),
            originalPrompt = (data["originalPrompt"] as? String).orEmpty(),
            genre = safeEnum(data["genre"] as? String, CinemaGenre.SCI_FI),
            productionType = safeEnum(data["productionType"] as? String, MovieProductionType.CINEMATIC_TRAILER),
            aspectRatio = ratio,
            director = (data["director"] as? String).orEmpty().ifBlank { "CineAI Studio" },
            scenes = scenes,
            createdAt = createdMs,
            isExported = (data["exported"] as? Boolean) ?: false
        )
    }
}
