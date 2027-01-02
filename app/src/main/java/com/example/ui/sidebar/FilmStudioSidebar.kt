package com.example.ui.sidebar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.FilmStudioSection
import com.example.ui.theme.*

data class DrawerItem(
    val section: FilmStudioSection,
    val icon: ImageVector
)

@Composable
fun FilmStudioDrawerContent(
    currentSection: FilmStudioSection,
    onSelectSection: (FilmStudioSection) -> Unit,
    activePlanLabel: String = "Plan Básico (prueba)",
    modifier: Modifier = Modifier
) {
    val accent = MaterialTheme.colorScheme.primary
    val primaryItems = listOf(
        DrawerItem(FilmStudioSection.IMAGE_TO_VIDEO, Icons.Default.AddCircleOutline),
        DrawerItem(FilmStudioSection.MY_VIDEOS, Icons.Default.VideoLibrary),
        DrawerItem(FilmStudioSection.CREDITS, Icons.Default.WorkspacePremium)
    )
    val advancedItems = listOf(
        DrawerItem(FilmStudioSection.STUDIO, Icons.Default.VideoCameraBack),
        DrawerItem(FilmStudioSection.SCREENPLAY, Icons.Default.AutoAwesome),
        DrawerItem(FilmStudioSection.CHARACTERS, Icons.Default.Group),
        DrawerItem(FilmStudioSection.STORYBOARD, Icons.Default.AutoAwesomeMotion),
        DrawerItem(FilmStudioSection.THEATER, Icons.Default.Theaters),
        DrawerItem(FilmStudioSection.TIMELINE_EDITOR, Icons.Default.MovieCreation),
        DrawerItem(FilmStudioSection.PROJECTS, Icons.Default.Folder),
        DrawerItem(FilmStudioSection.PC_MODE, Icons.Default.LaptopMac),
        DrawerItem(FilmStudioSection.SETTINGS, Icons.Default.Settings)
    )

    ModalDrawerSheet(
        modifier = modifier
            .width(280.dp)
            .fillMaxHeight(),
        drawerContainerColor = StudioSurfaceDark,
        drawerContentColor = TextPrimaryDark
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 16.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(accent),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.MovieFilter, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = "VideoCraft",
                        color = TextPrimaryDark,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Video IA en 3 pasos",
                        color = TextSecondaryDark,
                        fontSize = 11.sp
                    )
                }
            }

            HorizontalDivider(color = StudioCardBorder, thickness = 1.dp)
            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "PRINCIPAL",
                color = TextMutedDark,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
            primaryItems.forEach { item ->
                DrawerNavRow(item, currentSection == item.section, accent, onSelectSection)
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = StudioCardBorder, thickness = 1.dp)
            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "AVANZADO",
                color = TextMutedDark,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
            advancedItems.forEach { item ->
                DrawerNavRow(item, currentSection == item.section, accent, onSelectSection)
            }

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = StudioCardBorder, thickness = 1.dp)
            Spacer(modifier = Modifier.height(12.dp))

            Surface(
                color = StudioSurfaceElevated,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, StudioCardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelectSection(FilmStudioSection.CREDITS) }
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.WorkspacePremium, contentDescription = null, tint = accent, modifier = Modifier.size(16.dp))
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(activePlanLabel, color = TextPrimaryDark, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text("Ver planes y cupos", color = TextSecondaryDark, fontSize = 10.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawerNavRow(
    item: DrawerItem,
    isSelected: Boolean,
    accent: Color,
    onSelectSection: (FilmStudioSection) -> Unit
) {
    NavigationDrawerItem(
        icon = {
            Icon(
                imageVector = item.icon,
                contentDescription = item.section.title,
                tint = if (isSelected) accent else TextSecondaryDark,
                modifier = Modifier.size(20.dp)
            )
        },
        label = {
            Text(
                text = item.section.title,
                fontSize = 13.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                color = if (isSelected) TextPrimaryDark else TextSecondaryDark
            )
        },
        selected = isSelected,
        onClick = { onSelectSection(item.section) },
        colors = NavigationDrawerItemDefaults.colors(
            selectedContainerColor = accent.copy(alpha = 0.14f),
            unselectedContainerColor = Color.Transparent
        ),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .padding(vertical = 2.dp)
            .testTag("drawer_item_${item.section.name.lowercase()}")
    )
}
