package com.example.ui.storyboard

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import com.example.model.AiMovieProject
import com.example.ui.theme.*
import java.io.File

@Composable
fun AutomaticStoryboardScreen(
    currentMovie: AiMovieProject,
    sceneLoadingIds: Set<String> = emptySet(),
    sceneErrors: Map<String, String> = emptyMap(),
    onGenerateSceneImage: (String) -> Unit = {},
    onGenerateAllMissingImages: () -> Unit = {},
    onOpenInStudio: (AiMovieProject) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var scenes by remember { mutableStateOf(currentMovie.scenes) }

    LaunchedEffect(currentMovie.scenes) {
        scenes = currentMovie.scenes
    }

    val missingImagesCount = scenes.count { it.imageUri.isNullOrBlank() }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(StudioDarkBg)
            .padding(14.dp)
            .testTag("automatic_storyboard_screen")
    ) {
        val isWide = maxWidth >= 760.dp
        val gridColumns = if (isWide) GridCells.Adaptive(minSize = 340.dp) else GridCells.Fixed(1)

        Column(modifier = Modifier.fillMaxSize()) {
            // Top Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.AutoAwesomeMotion, contentDescription = null, tint = BrightAmber, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Storyboard Visual IA",
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (isWide) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                color = ElectricViolet.copy(alpha = 0.2f),
                                shape = RoundedCornerShape(4.dp),
                                border = BorderStroke(1.dp, ElectricViolet.copy(alpha = 0.5f))
                            ) {
                                Text(
                                    text = "MURAL DE PRODUCCIÓN PC",
                                    color = ElectricViolet,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = "${scenes.size} Escenas • ${currentMovie.title}",
                        color = TextSecondaryDark,
                        fontSize = 11.sp,
                        maxLines = 1
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (missingImagesCount > 0) {
                        Button(
                            onClick = onGenerateAllMissingImages,
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.testTag("generate_all_storyboard_images_button")
                        ) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Ilustrar ($missingImagesCount)", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    Button(
                        onClick = {
                            val updated = currentMovie.copy(scenes = scenes)
                            onOpenInStudio(updated)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = CoralPink),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Icon(Icons.Default.MovieFilter, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Estudio", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            LazyVerticalGrid(
                columns = gridColumns,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(scenes, key = { it.id }) { sc ->
                    val isSceneLoading = sceneLoadingIds.contains(sc.id)
                    val sceneError = sceneErrors[sc.id]

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = StudioSurfaceElevated),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, StudioCardBorder)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Surface(
                                        color = CoralPink.copy(alpha = 0.2f),
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = "ESCENA ${sc.sceneNumber}",
                                            color = CoralPink,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = sc.actName,
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "${sc.durationSec.toInt()}s",
                                        color = BrightAmber,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    IconButton(
                                        onClick = {
                                            val idx = scenes.indexOf(sc)
                                            if (idx != -1) {
                                                val copy = sc.copy(
                                                    id = java.util.UUID.randomUUID().toString(),
                                                    sceneNumber = scenes.size + 1
                                                )
                                                scenes = scenes.toMutableList().apply { add(idx + 1, copy) }
                                            }
                                        },
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(Icons.Default.ContentCopy, contentDescription = "Duplicar", tint = TextSecondaryDark, modifier = Modifier.size(14.dp))
                                    }
                                    Spacer(modifier = Modifier.width(4.dp))
                                    if (scenes.size > 1) {
                                        IconButton(
                                            onClick = {
                                                scenes = scenes.filterNot { it.id == sc.id }
                                            },
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Icon(Icons.Default.Delete, contentDescription = "Eliminar", tint = TextSecondaryDark, modifier = Modifier.size(14.dp))
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            // Real AI Generated Frame Preview Box
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF0B0A12))
                            ) {
                                val imageModel: Any? = sc.imageUri?.let { uriStr ->
                                    val parsed = Uri.parse(uriStr)
                                    if (parsed.scheme == "file" && !parsed.path.isNullOrBlank()) {
                                        File(parsed.path!!)
                                    } else {
                                        parsed
                                    }
                                }

                                if (imageModel != null) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(context)
                                            .data(imageModel)
                                            .crossfade(true)
                                            .build(),
                                        contentDescription = "Fotograma generado de ${sc.actName}",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(
                                                Brush.verticalGradient(
                                                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                                                )
                                            )
                                    )
                                }

                                if (isSceneLoading) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(Color.Black.copy(alpha = 0.7f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            CircularProgressIndicator(color = CoralPink, modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                                            Spacer(modifier = Modifier.height(6.dp))
                                            Text("Generando imagen IA (15-45s)...", color = Color.White, fontSize = 11.sp)
                                        }
                                    }
                                } else if (sc.imageUri.isNullOrBlank()) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(12.dp),
                                        verticalArrangement = Arrangement.Center,
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text(
                                            text = sc.visualPrompt,
                                            color = TextSecondaryDark,
                                            fontSize = 11.sp,
                                            maxLines = 2
                                        )
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Button(
                                            onClick = { onGenerateSceneImage(sc.id) },
                                            colors = ButtonDefaults.buttonColors(containerColor = ElectricViolet),
                                            shape = RoundedCornerShape(8.dp),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                            modifier = Modifier.testTag("generate_scene_image_${sc.sceneNumber}")
                                        ) {
                                            Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Generar Imagen IA", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                } else {
                                    // Regenerate button overlay when image already exists
                                    Surface(
                                        onClick = { onGenerateSceneImage(sc.id) },
                                        color = Color.Black.copy(alpha = 0.7f),
                                        shape = RoundedCornerShape(8.dp),
                                        border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.5f)),
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(Icons.Default.Refresh, contentDescription = "Regenerar", tint = NeonCyan, modifier = Modifier.size(13.dp))
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Regenerar", color = NeonCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }

                                    Text(
                                        text = sc.visualPrompt,
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        maxLines = 2,
                                        modifier = Modifier
                                            .align(Alignment.BottomStart)
                                            .padding(8.dp)
                                    )
                                }
                            }

                            if (sceneError != null) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Error: $sceneError",
                                    color = CoralPink,
                                    fontSize = 11.sp
                                )
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            // Camera & Lighting specs tags
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Surface(color = StudioSurfaceDark, shape = RoundedCornerShape(4.dp)) {
                                    Text(sc.shotType, color = NeonCyan, fontSize = 9.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp))
                                }
                                Surface(color = StudioSurfaceDark, shape = RoundedCornerShape(4.dp)) {
                                    Text(sc.cameraMotion.displayName, color = ElectricViolet, fontSize = 9.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp))
                                }
                                Surface(color = StudioSurfaceDark, shape = RoundedCornerShape(4.dp)) {
                                    Text(sc.atmosphere.displayName, color = BrightAmber, fontSize = 9.sp, modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp))
                                }
                            }

                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "${sc.speaker}: \"${sc.dialogue}\"",
                                color = Color.White.copy(alpha = 0.9f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }
}
