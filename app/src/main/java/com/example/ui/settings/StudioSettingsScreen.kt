package com.example.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.BuildConfig
import com.example.ai.AppCheckDiagnostics
import com.example.ai.FirebaseAiStudioEngine
import com.example.model.AspectRatioType
import com.example.model.VisualStyleEnum
import com.example.ui.theme.*
import com.example.viewmodel.CloudSyncUiState
import com.google.firebase.appcheck.FirebaseAppCheck
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.io.File

@Composable
fun StudioSettingsScreen(
    currentUserDisplayName: String = "Director VideoCraft",
    currentUserEmail: String? = null,
    cloudSyncState: CloudSyncUiState = CloudSyncUiState.Syncing,
    onSyncNow: () -> Unit = {},
    onSignOut: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var testTextStatus by remember { mutableStateOf<String?>(null) }
    var isTestingText by remember { mutableStateOf(false) }

    var testImageStatus by remember { mutableStateOf<String?>(null) }
    var testImageUri by remember { mutableStateOf<String?>(null) }
    var isTestingImage by remember { mutableStateOf(false) }

    var appCheckStatus by remember { mutableStateOf<String?>(null) }
    var isCheckingToken by remember { mutableStateOf(false) }
    var copiedDebugToken by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(StudioDarkBg)
            .padding(14.dp)
            .verticalScroll(rememberScrollState())
            .testTag("studio_settings_screen")
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Settings, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(22.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Configuración & Firebase AI",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Text(
            text = "Motores generativos integrados de texto e imagen sin clave manual",
            color = TextSecondaryDark,
            fontSize = 11.sp
        )

        Spacer(modifier = Modifier.height(14.dp))

        // Google Account & Cloud Firestore Sync Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = StudioSurfaceElevated),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(
                1.dp,
                when (cloudSyncState) {
                    is CloudSyncUiState.Synced -> MintGreen.copy(alpha = 0.5f)
                    is CloudSyncUiState.Error -> CoralPink.copy(alpha = 0.6f)
                    is CloudSyncUiState.Syncing -> NeonCyan.copy(alpha = 0.5f)
                }
            )
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("CUENTA GOOGLE & FIRESTORE", color = TextSecondaryDark, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    val (badgeText, badgeColor) = when (cloudSyncState) {
                        is CloudSyncUiState.Synced -> "● Sincronizado (${cloudSyncState.count})" to MintGreen
                        is CloudSyncUiState.Syncing -> "● Sincronizando..." to NeonCyan
                        is CloudSyncUiState.Error -> "● Error Sync" to CoralPink
                    }
                    Surface(
                        color = badgeColor.copy(alpha = 0.18f),
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = badgeText,
                            color = badgeColor,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = currentUserDisplayName,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                if (!currentUserEmail.isNullOrBlank()) {
                    Text(
                        text = currentUserEmail,
                        color = TextSecondaryDark,
                        fontSize = 12.sp
                    )
                }
                if (cloudSyncState is CloudSyncUiState.Error) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = cloudSyncState.message,
                        color = CoralPink,
                        fontSize = 11.sp
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onSyncNow,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonCyan),
                        border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f).testTag("sync_now_button")
                    ) {
                        Icon(Icons.Default.CloudSync, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Sincronizar", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }

                    OutlinedButton(
                        onClick = onSignOut,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = CoralPink),
                        border = BorderStroke(1.dp, CoralPink.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f).testTag("sign_out_button")
                    ) {
                        Icon(Icons.Default.Logout, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Cerrar sesión", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Firebase AI Logic Status Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = StudioSurfaceElevated),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, MintGreen.copy(alpha = 0.45f))
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("FIREBASE AI LOGIC", color = TextSecondaryDark, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Surface(
                        color = MintGreen.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = "● Activo + App Check",
                            color = MintGreen,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "VideoCraft está conectado directamente con Firebase AI Logic:\n" +
                            "• Guion, historias y diálogos: Gemini 3.8 Flash\n" +
                            "• Generación real de imágenes y fotogramas: Gemini Nano Banana 2.1\n" +
                            "• App Check activo: ${AppCheckDiagnostics.activeProvider}",
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )
                if (!AppCheckDiagnostics.lastInitError.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Error inicio App Check: ${AppCheckDiagnostics.lastInitError}",
                        color = CoralPink,
                        fontSize = 11.sp
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        isCheckingToken = true
                        appCheckStatus = "Solicitando token de App Check..."
                        coroutineScope.launch {
                            try {
                                val tokenResult = FirebaseAppCheck.getInstance().getAppCheckToken(true).await()
                                isCheckingToken = false
                                appCheckStatus = "✅ Token obtenido (${AppCheckDiagnostics.activeProvider}, ${tokenResult.token.length} chars)"
                            } catch (e: Exception) {
                                isCheckingToken = false
                                appCheckStatus = "❌ Error Token (${AppCheckDiagnostics.activeProvider}): ${e.localizedMessage ?: e.javaClass.simpleName}"
                            }
                        }
                    },
                    enabled = !isCheckingToken,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MintGreen),
                    border = BorderStroke(1.dp, MintGreen.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth().testTag("verify_appcheck_token_button")
                ) {
                    if (isCheckingToken) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), color = MintGreen, strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Verificando...", fontSize = 11.sp)
                    } else {
                        Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Verificar Token App Check", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
                if (appCheckStatus != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = appCheckStatus!!,
                        color = if (appCheckStatus!!.startsWith("✅")) MintGreen else CoralPink,
                        fontSize = 11.sp
                    )
                }
                if (BuildConfig.DEBUG) {
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            val token = AppCheckDiagnostics.enableAndGetDebugToken(context)
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(ClipData.newPlainText("App Check Debug Token", token))
                            copiedDebugToken = token
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = BrightAmber),
                        border = BorderStroke(1.dp, BrightAmber.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth().testTag("copy_appcheck_debug_token_button")
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Activar y Copiar Token Debug", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    if (copiedDebugToken != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Copiado al portapapeles:\n$copiedDebugToken\n\nPégalo en Firebase Console → App Check → com.aistudio.videocraft.qkryvm → Manage debug tokens, guarda, y cierra/abre la app por completo.",
                            color = BrightAmber,
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Diagnostics & Live Tests Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = StudioSurfaceDark),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, StudioCardBorder)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = "Diagnóstico en Vivo de IA",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Prueba directamente en tu teléfono la generación de texto e imagen.",
                    color = TextSecondaryDark,
                    fontSize = 11.sp
                )

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            isTestingText = true
                            testTextStatus = "Conectando con Gemini 3.8 Flash..."
                            coroutineScope.launch {
                                val res = FirebaseAiStudioEngine.testTextConnection()
                                isTestingText = false
                                testTextStatus = if (res.isSuccess) {
                                    "✅ Texto OK: ${res.getOrThrow()}"
                                } else {
                                    "❌ Error Texto: ${res.exceptionOrNull()?.localizedMessage}"
                                }
                            }
                        },
                        enabled = !isTestingText,
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f).testTag("test_firebase_text_button")
                    ) {
                        if (isTestingText) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), color = Color.White, strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Probando...", fontSize = 11.sp)
                        } else {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Probar Texto IA", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            isTestingImage = true
                            testImageStatus = "Generando imagen de prueba (15-45s)..."
                            testImageUri = null
                            coroutineScope.launch {
                                val res = FirebaseAiStudioEngine.generateSceneImage(
                                    context = context,
                                    prompt = "A futuristic cinema camera floating in neon space with golden volumetric light",
                                    visualStyle = VisualStyleEnum.ANAMORPHIC_35MM,
                                    shotType = "Plano Medio",
                                    lighting = "Hora Dorada y Neón",
                                    aspectRatio = AspectRatioType.RATIO_16_9
                                )
                                isTestingImage = false
                                if (res.isSuccess) {
                                    testImageUri = res.getOrThrow()
                                    testImageStatus = "✅ ¡Imagen generada con Nano Banana 2.1!"
                                } else {
                                    testImageStatus = "❌ Error Imagen: ${res.exceptionOrNull()?.localizedMessage}"
                                }
                            }
                        },
                        enabled = !isTestingImage,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = NeonCyan),
                        border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f).testTag("test_firebase_image_button")
                    ) {
                        if (isTestingImage) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), color = NeonCyan, strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Creando...", fontSize = 11.sp)
                        } else {
                            Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Probar Imagen IA", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                if (testTextStatus != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = testTextStatus!!,
                        color = if (testTextStatus!!.startsWith("✅")) MintGreen else CoralPink,
                        fontSize = 11.sp
                    )
                }

                if (testImageStatus != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = testImageStatus!!,
                        color = if (testImageStatus!!.startsWith("✅")) MintGreen else CoralPink,
                        fontSize = 11.sp
                    )
                }

                if (testImageUri != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    val parsed = Uri.parse(testImageUri!!)
                    val data: Any = if (parsed.scheme == "file" && !parsed.path.isNullOrBlank()) File(parsed.path!!) else parsed
                    AsyncImage(
                        model = ImageRequest.Builder(context).data(data).crossfade(true).build(),
                        contentDescription = "Imagen de prueba generada por IA",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(8.dp))
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // How AI works in VideoCraft
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = StudioSurfaceElevated),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, StudioCardBorder)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Info, contentDescription = null, tint = BrightAmber, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("¿CÓMO SE GENERAN LAS ESCENAS?", color = BrightAmber, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "1. Texto y Guion (Gemini 3.8 Flash): Escribe la historia, escenas, diálogos y parámetros de cámara de tu prompt.\n\n" +
                            "2. Imágenes Reales (Gemini Nano Banana 2.1): Ilustra fotogramas cinematográficos reales para cada escena y los guarda en tu dispositivo. (Nota: la generación de imágenes con Nano Banana requiere plan Blaze en Firebase).\n\n" +
                            "3. Reproductor y Montaje 60fps: Anima tus imágenes con movimientos de cámara (Dolly, Zoom, Pan), filtros, subtítulos y banda sonora.",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 11.sp,
                    lineHeight = 16.sp
                )
            }
        }
    }
}
