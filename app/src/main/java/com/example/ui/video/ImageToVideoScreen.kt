package com.example.ui.video

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.model.CameraMotionPreset
import com.example.model.VideoGenerationJob
import com.example.model.VideoJobStatus
import com.example.ui.theme.*
import com.example.viewmodel.ImageToVideoViewModel

@Composable
fun ImageToVideoScreen(
    viewModel: ImageToVideoViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsState()

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.selectImage(uri)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StudioDarkBg)
            .verticalScroll(rememberScrollState())
            .padding(14.dp)
            .testTag("image_to_video_screen")
    ) {
        // Header + daily quota pill
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.MotionPhotosAuto,
                        contentDescription = null,
                        tint = NeonCyan,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Imagen a Video",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = "Veo 3.1 Fast • 720p • 6s • solo video (~$0.48)",
                    color = TextSecondaryDark,
                    fontSize = 11.sp
                )
            }
            val quotaColor = if (state.quota.isExhausted) CoralPink else MintGreen
            Surface(
                color = quotaColor.copy(alpha = 0.18f),
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, quotaColor.copy(alpha = 0.5f))
            ) {
                Text(
                    text = "${state.quota.remaining}/${state.quota.dailyLimit} hoy",
                    color = quotaColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Image picker card (zero-permission Android Photo Picker)
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("i2v_image_picker_card"),
            colors = CardDefaults.cardColors(containerColor = StudioSurfaceElevated),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, StudioCardBorder)
        ) {
            if (state.selectedImageUri != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                        .clickable {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(state.selectedImageUri)
                            .crossfade(true)
                            .build(),
                        contentDescription = "Imagen base seleccionada para animar",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Surface(
                        color = Color.Black.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.SwapHoriz, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Cambiar imagen", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .clickable {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                        .padding(16.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Default.AddPhotoAlternate,
                        contentDescription = "Elegir imagen de galería",
                        tint = NeonCyan,
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Toca para elegir una foto de tu galería",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Se animará en un clip cinematográfico de 6 segundos",
                        color = TextSecondaryDark,
                        fontSize = 11.sp
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Higgsfield-style Camera Motion Presets
        Text(
            text = "MOVIMIENTO DE CÁMARA",
            color = TextSecondaryDark,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CameraMotionPreset.entries.forEach { preset ->
                val selected = state.selectedPreset == preset
                FilterChip(
                    selected = selected,
                    onClick = { viewModel.selectPreset(preset) },
                    label = {
                        Column {
                            Text(
                                text = preset.label,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = preset.subtitle,
                                fontSize = 9.sp,
                                color = if (selected) Color.White.copy(alpha = 0.85f) else TextMutedDark
                            )
                        }
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = StudioSurfaceDark,
                        labelColor = Color.White,
                        selectedContainerColor = ElectricViolet,
                        selectedLabelColor = Color.White
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = selected,
                        borderColor = StudioCardBorder,
                        selectedBorderColor = NeonCyan
                    ),
                    modifier = Modifier.testTag("i2v_preset_${preset.name.lowercase()}")
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Motion Prompt
        OutlinedTextField(
            value = state.prompt,
            onValueChange = { viewModel.updatePrompt(it) },
            label = { Text("Describe la acción y movimiento") },
            placeholder = { Text("Ej. La protagonista gira lentamente bajo la lluvia mientras las luces neón reflejan en su rostro") },
            minLines = 2,
            maxLines = 4,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = NeonCyan,
                unfocusedBorderColor = StudioCardBorder,
                focusedLabelColor = NeonCyan,
                unfocusedLabelColor = TextSecondaryDark,
                cursorColor = NeonCyan
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("i2v_prompt_input")
        )

        Spacer(modifier = Modifier.height(12.dp))

        // Aspect Ratio Selector
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Formato:",
                color = TextSecondaryDark,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
            listOf("16:9" to "Horizontal 16:9", "9:16" to "Vertical 9:16").forEach { (ratio, label) ->
                val selected = state.aspectRatio == ratio
                FilterChip(
                    selected = selected,
                    onClick = { viewModel.selectAspectRatio(ratio) },
                    label = { Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = StudioSurfaceDark,
                        labelColor = Color.White,
                        selectedContainerColor = CoralPink,
                        selectedLabelColor = Color.White
                    ),
                    modifier = Modifier.testTag("i2v_ratio_${ratio.replace(":", "x")}")
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Primary Generate Button
        Button(
            onClick = { viewModel.startGeneration() },
            enabled = !state.isSubmitting && !state.quota.isExhausted && state.selectedImageUri != null,
            colors = ButtonDefaults.buttonColors(
                containerColor = CoralPink,
                disabledContainerColor = StudioSurfaceElevated
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("i2v_generate_button")
        ) {
            if (state.isSubmitting) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Enviando a Veo 3.1 Fast...", fontSize = 13.sp, fontWeight = FontWeight.Bold)
            } else if (state.quota.isExhausted) {
                Icon(Icons.Default.HourglassEmpty, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Límite diario alcanzado (2/2)", fontSize = 13.sp, fontWeight = FontWeight.Bold)
            } else {
                Icon(Icons.Default.MovieCreation, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Animar Imagen a Video MP4", fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Status / Error Banner
        if (!state.statusMessage.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            Surface(
                color = MintGreen.copy(alpha = 0.14f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, MintGreen.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = state.statusMessage!!,
                    color = MintGreen,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }
        if (!state.errorMessage.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            Surface(
                color = CoralPink.copy(alpha = 0.14f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, CoralPink.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = CoralPink, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = state.errorMessage!!,
                        color = CoralPink,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // Generated Videos History + Progress
        Text(
            text = "TUS VIDEOS GENERADOS (${state.jobs.size})",
            color = TextSecondaryDark,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))

        if (state.jobs.isEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = StudioSurfaceDark),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, StudioCardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Brush.linearGradient(listOf(ElectricViolet, CoralPink))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.VideoLibrary, contentDescription = null, tint = Color.White)
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Aún no has generado videos",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Selecciona una foto, elige un movimiento y toca Animar.",
                        color = TextSecondaryDark,
                        fontSize = 11.sp
                    )
                }
            }
        } else {
            state.jobs.forEach { job ->
                VideoJobCard(
                    job = job,
                    isDownloading = job.jobId in state.downloadingJobIds,
                    localUri = state.downloadedUris[job.jobId],
                    onDownload = { viewModel.downloadJobMp4(job) },
                    onOpen = { uri ->
                        val intent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, "video/mp4")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        runCatching { context.startActivity(intent) }
                    }
                )
                Spacer(modifier = Modifier.height(10.dp))
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        Surface(
            color = StudioSurfaceDark,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, StudioCardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "Seguridad: la app no contiene claves API. Las peticiones pasan por Cloud Functions autenticadas con tu cuenta de Google hacia Vertex AI Veo 3.1 Fast, con límite estricto de 2 videos por usuario al día.",
                color = TextMutedDark,
                fontSize = 10.sp,
                lineHeight = 14.sp,
                modifier = Modifier.padding(10.dp)
            )
        }
    }
}

@Composable
private fun VideoJobCard(
    job: VideoGenerationJob,
    isDownloading: Boolean,
    localUri: Uri?,
    onDownload: () -> Unit,
    onOpen: (Uri) -> Unit
) {
    val (statusText, statusColor) = when (job.status) {
        VideoJobStatus.QUEUED -> "En cola..." to BrightAmber
        VideoJobStatus.PROCESSING -> "Renderizando ${job.progress}%" to NeonCyan
        VideoJobStatus.COMPLETED -> "Listo (${job.resolution} • ${job.durationSec}s)" to MintGreen
        VideoJobStatus.FAILED -> "Error" to CoralPink
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = StudioSurfaceElevated),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.4f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("i2v_job_card_${job.jobId.take(8)}")
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${job.cameraPreset.replace("_", " ")} • ${job.aspectRatio}",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
                Surface(
                    color = statusColor.copy(alpha = 0.18f),
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Text(
                        text = statusText,
                        color = statusColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }

            if (job.prompt.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = job.prompt.take(140),
                    color = TextSecondaryDark,
                    fontSize = 11.sp,
                    maxLines = 2
                )
            }

            if (job.status == VideoJobStatus.QUEUED || job.status == VideoJobStatus.PROCESSING) {
                Spacer(modifier = Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { (job.progress.coerceIn(5, 95)) / 100f },
                    color = NeonCyan,
                    trackColor = StudioSurfaceDark,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                )
            }

            if (job.status == VideoJobStatus.FAILED && !job.errorMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = job.errorMessage,
                    color = CoralPink,
                    fontSize = 11.sp
                )
            }

            if (job.status == VideoJobStatus.COMPLETED && !job.videoUrl.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onDownload,
                        enabled = !isDownloading,
                        colors = ButtonDefaults.buttonColors(containerColor = MintGreen),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("i2v_download_button_${job.jobId.take(8)}")
                    ) {
                        if (isDownloading) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), color = Color.White, strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Guardando...", fontSize = 11.sp)
                        } else {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (localUri != null) "Descargar otra vez" else "Descargar MP4", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (localUri != null) {
                        OutlinedButton(
                            onClick = { onOpen(localUri) },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonCyan),
                            border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.6f)),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.weight(0.75f)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Ver MP4", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
