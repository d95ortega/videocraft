package com.example.ui.video

import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.widget.VideoView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.model.VideoGenerationJob
import com.example.model.VideoJobStatus
import com.example.model.humanizeVideoError
import com.example.ui.theme.*
import com.example.viewmodel.ImageToVideoViewModel

@Composable
fun MyVideosScreen(
    viewModel: ImageToVideoViewModel,
    onCreateFirstVideo: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsState()
    val accent = MaterialTheme.colorScheme.primary

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StudioDarkBg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag("my_videos_screen"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Mis videos",
                    color = TextPrimaryDark,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${state.jobs.size} ${if (state.jobs.size == 1) "video" else "videos"} • Límite de ${state.quota.dailyLimit} por día",
                    color = TextSecondaryDark,
                    fontSize = 12.sp
                )
            }
            if (state.jobs.isNotEmpty()) {
                Button(
                    onClick = onCreateFirstVideo,
                    colors = ButtonDefaults.buttonColors(containerColor = accent),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Nuevo", fontWeight = FontWeight.Bold)
                }
            }
        }

        if (!state.statusMessage.isNullOrBlank()) {
            Surface(
                color = MintGreen.copy(alpha = 0.12f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, MintGreen.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = state.statusMessage!!,
                    color = MintGreen,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        if (state.jobs.isEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = StudioSurfaceElevated),
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, StudioCardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 40.dp, horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.VideoLibrary,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = "Aún no tienes videos",
                        color = TextPrimaryDark,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Sube una foto en Crear y convierte tu idea en un video de 6 segundos.",
                        color = TextSecondaryDark,
                        fontSize = 13.sp
                    )
                    Spacer(modifier = Modifier.height(18.dp))
                    Button(
                        onClick = onCreateFirstVideo,
                        colors = ButtonDefaults.buttonColors(containerColor = accent),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("my_videos_empty_create_button")
                    ) {
                        Text("Crear mi primer video", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else {
            state.jobs.forEach { job ->
                VideoGalleryCard(
                    job = job,
                    isDownloading = job.jobId in state.downloadingJobIds,
                    localUri = state.downloadedUris[job.jobId],
                    onDownload = { viewModel.downloadJobMp4(job) },
                    onOpenExternal = { uri ->
                        val intent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, "video/mp4")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        runCatching { context.startActivity(intent) }
                    }
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun VideoGalleryCard(
    job: VideoGenerationJob,
    isDownloading: Boolean,
    localUri: Uri?,
    onDownload: () -> Unit,
    onOpenExternal: (Uri) -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    val (statusLabel, statusColor) = when (job.status) {
        VideoJobStatus.QUEUED -> "En cola" to BrightAmber
        VideoJobStatus.PROCESSING -> "Creando ${job.progress}%" to accent
        VideoJobStatus.COMPLETED -> "Listo" to MintGreen
        VideoJobStatus.FAILED -> "No se pudo crear" to accent
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = StudioSurfaceElevated),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, StudioCardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("my_video_card_${job.jobId.take(8)}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            // Inline looping MP4 preview when completed
            if (job.status == VideoJobStatus.COMPLETED && !job.videoUrl.isNullOrBlank()) {
                val aspect = if (job.aspectRatio == "9:16") 9f / 14f else 16f / 9f
                var isPlaying by remember(job.jobId) { mutableStateOf(true) }
                var isMuted by remember(job.jobId) { mutableStateOf(false) }
                var mediaPlayerRef by remember(job.jobId) { mutableStateOf<MediaPlayer?>(null) }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(aspect.coerceIn(0.6f, 1.9f))
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black)
                ) {
                    AndroidView(
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                setVideoURI(localUri ?: Uri.parse(job.videoUrl))
                                setOnPreparedListener { mp ->
                                    mediaPlayerRef = mp
                                    mp.isLooping = true
                                    val vol = if (isMuted) 0f else 1f
                                    mp.setVolume(vol, vol)
                                    if (isPlaying) start()
                                }
                                setOnErrorListener { _, _, _ -> true }
                            }
                        },
                        update = { view ->
                            mediaPlayerRef?.let { mp ->
                                val vol = if (isMuted) 0f else 1f
                                runCatching { mp.setVolume(vol, vol) }
                            }
                            if (isPlaying && !view.isPlaying) {
                                runCatching { view.start() }
                            } else if (!isPlaying && view.isPlaying) {
                                runCatching { view.pause() }
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.65f),
                            shape = CircleShape
                        ) {
                            IconButton(
                                onClick = { isMuted = !isMuted },
                                modifier = Modifier.testTag("video_mute_${job.jobId.take(8)}")
                            ) {
                                Icon(
                                    imageVector = if (isMuted) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                                    contentDescription = if (isMuted) "Activar sonido" else "Silenciar",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Surface(
                            color = Color.Black.copy(alpha = 0.65f),
                            shape = CircleShape
                        ) {
                            IconButton(
                                onClick = { isPlaying = !isPlaying },
                                modifier = Modifier.testTag("video_play_pause_${job.jobId.take(8)}")
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (isPlaying) "Pausar" else "Reproducir",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            // Metadata row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = buildString {
                        append(job.aspectRatio)
                        append(" • ")
                        append("${job.durationSec}s")
                        append(if (job.generateAudio) " • Con sonido" else " • Sin sonido")
                    },
                    color = TextPrimaryDark,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
                Surface(
                    color = statusColor.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = statusLabel,
                        color = statusColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            if (job.generateAudio && job.dialogue.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "${job.characterName.ifBlank { "Personaje" }}: \"${job.dialogue}\"",
                    color = TextPrimaryDark.copy(alpha = 0.9f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }

            if (job.prompt.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = job.prompt.take(160),
                    color = TextSecondaryDark,
                    fontSize = 12.sp,
                    maxLines = 2
                )
            }

            if (job.status == VideoJobStatus.QUEUED || job.status == VideoJobStatus.PROCESSING) {
                Spacer(modifier = Modifier.height(12.dp))
                LinearProgressIndicator(
                    progress = { (job.progress.coerceIn(5, 95)) / 100f },
                    color = accent,
                    trackColor = StudioSurfaceDark,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                )
            }

            if (job.status == VideoJobStatus.FAILED) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = humanizeVideoError(job.errorMessage),
                    color = accent,
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Este intento no descontó tu cupo.",
                    color = TextMutedDark,
                    fontSize = 11.sp
                )
            }

            if (job.status == VideoJobStatus.COMPLETED && !job.videoUrl.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onDownload,
                        enabled = !isDownloading,
                        colors = ButtonDefaults.buttonColors(containerColor = accent),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("my_video_download_${job.jobId.take(8)}")
                    ) {
                        if (isDownloading) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Guardando...", fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (localUri != null) "Guardar otra vez" else "Descargar MP4", fontWeight = FontWeight.Bold)
                        }
                    }

                    if (localUri != null) {
                        OutlinedButton(
                            onClick = { onOpenExternal(localUri) },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimaryDark),
                            border = BorderStroke(1.dp, StudioCardBorder),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("my_video_open_${job.jobId.take(8)}")
                        ) {
                            Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Abrir", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}
