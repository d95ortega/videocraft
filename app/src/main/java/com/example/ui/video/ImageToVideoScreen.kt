package com.example.ui.video

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import com.example.model.MAX_DIALOGUE_WORDS
import com.example.model.VOICE_TONE_SUGGESTIONS
import com.example.model.VideoJobStatus
import com.example.model.humanizeVideoError
import com.example.ui.theme.*
import com.example.viewmodel.ImageToVideoViewModel

@Composable
fun ImageToVideoScreen(
    viewModel: ImageToVideoViewModel,
    onNavigateToMyVideos: () -> Unit = {},
    onNavigateToPlans: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsState()
    val accent = MaterialTheme.colorScheme.primary

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.selectImage(uri)
        }
    }

    val activeJob = state.jobs.firstOrNull {
        it.status == VideoJobStatus.QUEUED || it.status == VideoJobStatus.PROCESSING
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StudioDarkBg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag("image_to_video_screen"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Minimal Header + Available Quota Summary
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Crear video",
                    color = TextPrimaryDark,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Plan ${state.subscription.plan.displayName} • 6 segundos por video",
                    color = TextSecondaryDark,
                    fontSize = 12.sp
                )
            }
            Surface(
                color = StudioSurfaceElevated,
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, StudioCardBorder),
                modifier = Modifier
                    .clickable { onNavigateToPlans() }
                    .testTag("i2v_quota_pill")
            ) {
                Text(
                    text = if (state.isFreePlan) {
                        "Solo guiones"
                    } else {
                        "${state.quota.remaining}/${state.quota.dailyLimit} hoy • ${state.monthlyQuota.remaining} mes"
                    },
                    color = if (state.canCreateVideo) TextPrimaryDark else accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        // Notice if user is on Free plan
        if (state.isFreePlan) {
            Card(
                colors = CardDefaults.cardColors(containerColor = StudioSurfaceElevated),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Tu plan Gratis solo incluye guiones",
                            color = TextPrimaryDark,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Elige un plan en modo de prueba para crear videos.",
                            color = TextSecondaryDark,
                            fontSize = 12.sp
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Button(
                        onClick = onNavigateToPlans,
                        colors = ButtonDefaults.buttonColors(containerColor = accent),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Ver planes", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // PASO 1: SUBIR FOTO
        StepCard(
            stepNumber = "1",
            title = "Sube tu foto",
            subtitle = "Elige la imagen inicial desde tu galería"
        ) {
            if (state.selectedImageUri != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                        .testTag("i2v_image_picker_card")
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(state.selectedImageUri)
                            .crossfade(true)
                            .build(),
                        contentDescription = "Foto seleccionada",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Surface(
                        color = Color.Black.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.SwapHoriz,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Cambiar foto", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            } else {
                Surface(
                    color = StudioSurfaceDark,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, StudioCardBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(176.dp)
                        .clickable {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                        .testTag("i2v_image_picker_card")
                ) {
                    Column(
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(16.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(accent.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.AddPhotoAlternate,
                                contentDescription = "Subir foto",
                                tint = accent,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Toca para elegir una foto",
                            color = TextPrimaryDark,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "JPG, PNG o WebP",
                            color = TextMutedDark,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        // PASO 2: DESCRIBIR LA ESCENA (+ voz y sonido opcional)
        StepCard(
            stepNumber = "2",
            title = "Describe la escena",
            subtitle = "Qué ocurre, movimiento, formato y sonido"
        ) {
            OutlinedTextField(
                value = state.prompt,
                onValueChange = { viewModel.updatePrompt(it) },
                label = { Text("Acción de la escena") },
                placeholder = { Text("Ej. La abuela teje con calma mientras entra luz cálida por la ventana") },
                minLines = 3,
                maxLines = 4,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TextPrimaryDark,
                    unfocusedTextColor = TextPrimaryDark,
                    focusedBorderColor = accent,
                    unfocusedBorderColor = StudioCardBorder,
                    focusedLabelColor = accent,
                    unfocusedLabelColor = TextSecondaryDark,
                    cursorColor = accent,
                    focusedContainerColor = StudioSurfaceDark,
                    unfocusedContainerColor = StudioSurfaceDark
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("i2v_prompt_input")
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Format selector
            Text(
                text = "Formato del video",
                color = TextSecondaryDark,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                listOf("9:16" to "Vertical 9:16", "16:9" to "Horizontal 16:9").forEach { (ratio, label) ->
                    val selected = state.aspectRatio == ratio
                    Surface(
                        color = if (selected) accent.copy(alpha = 0.16f) else StudioSurfaceDark,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, if (selected) accent else StudioCardBorder),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clickable { viewModel.selectAspectRatio(ratio) }
                            .testTag("i2v_ratio_${ratio.replace(":", "x")}")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                            Text(
                                text = label,
                                color = if (selected) TextPrimaryDark else TextSecondaryDark,
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Camera movement chips
            Text(
                text = "Movimiento de cámara",
                color = TextSecondaryDark,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(8.dp))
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
                            Text(
                                text = preset.label,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = StudioSurfaceDark,
                            labelColor = TextSecondaryDark,
                            selectedContainerColor = accent,
                            selectedLabelColor = Color.White
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = StudioCardBorder,
                            selectedBorderColor = accent
                        ),
                        modifier = Modifier.testTag("i2v_preset_${preset.name.lowercase()}")
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = StudioCardBorder, thickness = 1.dp)
            Spacer(modifier = Modifier.height(12.dp))

            // Fase 1 Audio & Voice Section ("Con sonido")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (state.enableAudio) Icons.Default.GraphicEq else Icons.Default.VolumeOff,
                        contentDescription = null,
                        tint = if (state.enableAudio) accent else TextSecondaryDark,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Con sonido",
                            color = TextPrimaryDark,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (state.enableAudio) {
                                "Voz en español latino y sonido ambiente"
                            } else {
                                "Video sin audio"
                            },
                            color = TextSecondaryDark,
                            fontSize = 12.sp
                        )
                    }
                }
                Switch(
                    checked = state.enableAudio,
                    onCheckedChange = { viewModel.setEnableAudio(it) },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = accent,
                        uncheckedThumbColor = TextSecondaryDark,
                        uncheckedTrackColor = StudioSurfaceDark
                    ),
                    modifier = Modifier.testTag("i2v_audio_switch")
                )
            }

            AnimatedVisibility(visible = state.enableAudio) {
                Column(
                    modifier = Modifier.padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = state.characterName,
                        onValueChange = { viewModel.updateCharacterName(it) },
                        label = { Text("Personaje") },
                        placeholder = { Text("Ej. La abuela") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = minimalFieldColors(accent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("i2v_character_input")
                    )

                    val isOverLimit = state.isDialogueTooLong
                    val wordCount = state.dialogueWordCount
                    OutlinedTextField(
                        value = state.dialogue,
                        onValueChange = { viewModel.updateDialogue(it) },
                        label = { Text("Diálogo (máx. $MAX_DIALOGUE_WORDS palabras)") },
                        placeholder = { Text("Ej. Nunca olvidaré este atardecer contigo") },
                        isError = isOverLimit,
                        supportingText = {
                            Text(
                                text = if (isOverLimit) {
                                    "$wordCount/$MAX_DIALOGUE_WORDS palabras — acórtalo para que quepa en 6s"
                                } else {
                                    "$wordCount/$MAX_DIALOGUE_WORDS palabras • español latino con labios sincronizados"
                                },
                                color = if (isOverLimit) accent else TextMutedDark,
                                fontSize = 11.sp
                            )
                        },
                        minLines = 2,
                        maxLines = 3,
                        shape = RoundedCornerShape(12.dp),
                        colors = minimalFieldColors(accent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("i2v_dialogue_input")
                    )

                    OutlinedTextField(
                        value = state.voiceTone,
                        onValueChange = { viewModel.updateVoiceTone(it) },
                        label = { Text("Tono de voz") },
                        placeholder = { Text("Ej. Cálido y nostálgico") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = minimalFieldColors(accent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("i2v_voice_tone_input")
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VOICE_TONE_SUGGESTIONS.forEach { tone ->
                            val selected = state.voiceTone.equals(tone, ignoreCase = true)
                            FilterChip(
                                selected = selected,
                                onClick = { viewModel.updateVoiceTone(tone) },
                                label = { Text(tone, fontSize = 11.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = StudioSurfaceDark,
                                    labelColor = TextSecondaryDark,
                                    selectedContainerColor = accent,
                                    selectedLabelColor = Color.White
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = StudioCardBorder,
                                    selectedBorderColor = accent
                                ),
                                modifier = Modifier.testTag("i2v_tone_chip_${tone.lowercase().replace(" ", "_")}")
                            )
                        }
                    }

                    OutlinedTextField(
                        value = state.ambientSounds,
                        onValueChange = { viewModel.updateAmbientSounds(it) },
                        label = { Text("Sonidos de fondo") },
                        placeholder = { Text("Ej. Lluvia suave, reloj de pared, viento") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = minimalFieldColors(accent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("i2v_ambient_sounds_input")
                    )
                }
            }
        }

        // PASO 3: CREAR VIDEO
        StepCard(
            stepNumber = "3",
            title = "Crea tu video",
            subtitle = "Solo se descuenta tu cupo si el video sale bien"
        ) {
            Button(
                onClick = { viewModel.startGeneration() },
                enabled = !state.isSubmitting && state.canCreateVideo && state.selectedImageUri != null && !state.isDialogueTooLong,
                colors = ButtonDefaults.buttonColors(
                    containerColor = accent,
                    disabledContainerColor = StudioSurfaceDark
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .testTag("i2v_generate_button")
            ) {
                when {
                    state.isSubmitting -> {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Enviando tu foto...", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                    state.isFreePlan -> {
                        Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Activa un plan para crear videos", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    state.quota.isExhausted -> {
                        Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Cupo de hoy lleno (${state.quota.dailyLimit}/${state.quota.dailyLimit})", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    state.monthlyQuota.isExhausted -> {
                        Icon(Icons.Default.CreditCard, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Cupo del mes lleno", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    else -> {
                        Icon(Icons.Default.MovieCreation, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Crear video de 6s", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (activeJob != null) {
                Spacer(modifier = Modifier.height(14.dp))
                Surface(
                    color = StudioSurfaceDark,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, StudioCardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Creando tu video...",
                                color = TextPrimaryDark,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${activeJob.progress}%",
                                color = accent,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { (activeJob.progress.coerceIn(5, 95)) / 100f },
                            color = accent,
                            trackColor = StudioSurfaceElevated,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(6.dp))
                        )
                    }
                }
            }

            if (!state.statusMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    color = MintGreen.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MintGreen.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = state.statusMessage!!,
                            color = MintGreen,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                        if (state.jobs.isNotEmpty()) {
                            TextButton(onClick = onNavigateToMyVideos) {
                                Text("Ver", color = MintGreen, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            if (!state.errorMessage.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    color = accent.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = humanizeVideoError(state.errorMessage),
                            color = TextPrimaryDark,
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun StepCard(
    stepNumber: String,
    title: String,
    subtitle: String,
    content: @Composable ColumnScope.() -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    Card(
        colors = CardDefaults.cardColors(containerColor = StudioSurfaceElevated),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, StudioCardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(accent),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stepNumber,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = title,
                        color = TextPrimaryDark,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = subtitle,
                        color = TextSecondaryDark,
                        fontSize = 12.sp
                    )
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
            content()
        }
    }
}

@Composable
private fun minimalFieldColors(accent: Color) = OutlinedTextFieldDefaults.colors(
    focusedTextColor = TextPrimaryDark,
    unfocusedTextColor = TextPrimaryDark,
    focusedBorderColor = accent,
    unfocusedBorderColor = StudioCardBorder,
    errorBorderColor = accent,
    focusedLabelColor = accent,
    unfocusedLabelColor = TextSecondaryDark,
    errorLabelColor = accent,
    cursorColor = accent,
    focusedContainerColor = StudioSurfaceDark,
    unfocusedContainerColor = StudioSurfaceDark
)
