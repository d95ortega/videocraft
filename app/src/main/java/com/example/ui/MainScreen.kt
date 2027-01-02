package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.FilmStudioSection
import com.example.ui.characters.ConsistentCharactersScreen
import com.example.ui.credits.PlansScreen
import com.example.ui.export.ExportVideoDialog
import com.example.ui.movie.CinemaTheaterScreen
import com.example.ui.pc.PcModeScreen
import com.example.ui.projects.ProjectsGalleryScreen
import com.example.ui.screenplay.AiScreenplayWriterScreen
import com.example.ui.settings.StudioSettingsScreen
import com.example.ui.sidebar.FilmStudioDrawerContent
import com.example.ui.storyboard.AutomaticStoryboardScreen
import com.example.ui.studio.CinematicDirectorStudioScreen
import com.example.ui.studio.VideoStudioScreen
import com.example.ui.theme.*
import com.example.ui.video.ImageToVideoScreen
import com.example.ui.video.MyVideosScreen
import com.example.viewmodel.CloudSyncUiState
import com.example.viewmodel.ImageToVideoViewModel
import com.example.viewmodel.VideoStudioViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    viewModel: VideoStudioViewModel,
    imageToVideoViewModel: ImageToVideoViewModel,
    currentUserDisplayName: String = "Director VideoCraft",
    currentUserEmail: String? = null,
    onSignOut: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val coroutineScope = rememberCoroutineScope()
    val accent = MaterialTheme.colorScheme.primary

    // Fase 2: default landing screen is "Crear"
    var activeSection by remember { mutableStateOf(FilmStudioSection.IMAGE_TO_VIDEO) }

    val project by viewModel.currentProject.collectAsState()
    val currentMovie by viewModel.currentMovie.collectAsState()
    val savedProjects by viewModel.savedProjects.collectAsState()
    val cloudSyncState by viewModel.cloudSyncState.collectAsState()
    val aiUiState by viewModel.aiUiState.collectAsState()
    val sceneImageLoadingIds by viewModel.sceneImageLoadingIds.collectAsState()
    val sceneImageErrors by viewModel.sceneImageErrors.collectAsState()
    val i2vState by imageToVideoViewModel.uiState.collectAsState()

    var showExportDialog by remember { mutableStateOf(false) }

    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        try {
            focusRequester.requestFocus()
        } catch (_: Exception) {}
    }

    // Return to "Crear" or close drawer on back press
    BackHandler(enabled = drawerState.isOpen || activeSection != FilmStudioSection.IMAGE_TO_VIDEO) {
        if (drawerState.isOpen) {
            coroutineScope.launch { drawerState.close() }
        } else {
            activeSection = FilmStudioSection.IMAGE_TO_VIDEO
        }
    }

    val isAdvancedSection = activeSection.category == "Avanzado"

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .focusRequester(focusRequester)
            .focusable()
            .onKeyEvent { keyEvent ->
                if (keyEvent.type == KeyEventType.KeyDown) {
                    when (keyEvent.key) {
                        Key.Spacebar -> {
                            viewModel.togglePlay()
                            true
                        }
                        Key.DirectionLeft -> {
                            val cur = viewModel.currentTimeSec.value
                            viewModel.seekTo((cur - 1.5f).coerceAtLeast(0f))
                            true
                        }
                        Key.DirectionRight -> {
                            val cur = viewModel.currentTimeSec.value
                            viewModel.seekTo((cur + 1.5f).coerceAtMost(project.totalDurationSec))
                            true
                        }
                        Key.Escape -> {
                            if (activeSection != FilmStudioSection.IMAGE_TO_VIDEO) {
                                activeSection = FilmStudioSection.IMAGE_TO_VIDEO
                                true
                            } else {
                                false
                            }
                        }
                        else -> false
                    }
                } else {
                    false
                }
            }
    ) {
        val isDesktop = maxWidth >= 760.dp

        val mainTabs = remember {
            listOf(
                Triple(FilmStudioSection.IMAGE_TO_VIDEO, "Crear", Icons.Default.AddCircleOutline),
                Triple(FilmStudioSection.MY_VIDEOS, "Mis videos", Icons.Default.VideoLibrary),
                Triple(FilmStudioSection.CREDITS, "Planes", Icons.Default.WorkspacePremium)
            )
        }

        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
                FilmStudioDrawerContent(
                    currentSection = activeSection,
                    activePlanLabel = "Plan ${i2vState.subscription.plan.displayName}" +
                        if (i2vState.subscription.isTestMode) " (prueba)" else "",
                    onSelectSection = { section ->
                        activeSection = section
                        coroutineScope.launch { drawerState.close() }
                    }
                )
            }
        ) {
            Scaffold(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("film_studio_scaffold"),
                containerColor = StudioDarkBg,
                topBar = {
                    TopAppBar(
                        title = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = if (isAdvancedSection) activeSection.title else "VideoCraft",
                                    color = TextPrimaryDark,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                                if (isAdvancedSection) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Surface(
                                        color = StudioSurfaceElevated,
                                        shape = RoundedCornerShape(6.dp),
                                        border = BorderStroke(1.dp, StudioCardBorder)
                                    ) {
                                        Text(
                                            text = "Avanzado",
                                            color = TextSecondaryDark,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        },
                        navigationIcon = {
                            IconButton(
                                onClick = {
                                    coroutineScope.launch {
                                        if (drawerState.isClosed) drawerState.open() else drawerState.close()
                                    }
                                },
                                modifier = Modifier.testTag("drawer_menu_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Menu,
                                    contentDescription = "Abrir menú Avanzado",
                                    tint = TextPrimaryDark
                                )
                            }
                        },
                        actions = {
                            // Real server-synced quota pill linking to Planes
                            Surface(
                                color = StudioSurfaceElevated,
                                shape = RoundedCornerShape(20.dp),
                                border = BorderStroke(1.dp, StudioCardBorder),
                                modifier = Modifier
                                    .padding(end = 4.dp)
                                    .minimumInteractiveComponentSize()
                                    .clickable { activeSection = FilmStudioSection.CREDITS }
                                    .testTag("topbar_quota_pill")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.MovieCreation,
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = if (i2vState.isFreePlan) {
                                            "Gratis"
                                        } else {
                                            "${i2vState.quota.remaining}/${i2vState.quota.dailyLimit} hoy"
                                        },
                                        color = TextPrimaryDark,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            IconButton(
                                onClick = { activeSection = FilmStudioSection.SETTINGS },
                                modifier = Modifier.testTag("settings_topbar_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Settings,
                                    contentDescription = "Configuración y cuenta",
                                    tint = if (activeSection == FilmStudioSection.SETTINGS) accent else TextSecondaryDark
                                )
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = StudioSurfaceDark
                        )
                    )
                },
                bottomBar = {
                    if (!isDesktop) {
                        NavigationBar(
                            containerColor = StudioSurfaceDark,
                            contentColor = TextPrimaryDark,
                            tonalElevation = 0.dp
                        ) {
                            mainTabs.forEach { (sec, label, icon) ->
                                val isSelected = activeSection == sec
                                NavigationBarItem(
                                    selected = isSelected,
                                    onClick = { activeSection = sec },
                                    icon = {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = label,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = label,
                                            fontSize = 12.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = accent,
                                        selectedTextColor = accent,
                                        unselectedIconColor = TextSecondaryDark,
                                        unselectedTextColor = TextSecondaryDark,
                                        indicatorColor = accent.copy(alpha = 0.14f)
                                    ),
                                    modifier = Modifier.testTag("nav_quick_${sec.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (isDesktop) {
                        NavigationRail(
                            containerColor = StudioSurfaceDark,
                            contentColor = TextPrimaryDark,
                            modifier = Modifier.width(88.dp)
                        ) {
                            mainTabs.forEach { (sec, label, icon) ->
                                val isSelected = activeSection == sec
                                NavigationRailItem(
                                    selected = isSelected,
                                    onClick = { activeSection = sec },
                                    icon = {
                                        Icon(icon, contentDescription = label, modifier = Modifier.size(22.dp))
                                    },
                                    label = { Text(label, fontSize = 11.sp, maxLines = 1) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = accent,
                                        selectedTextColor = accent,
                                        unselectedIconColor = TextSecondaryDark,
                                        unselectedTextColor = TextSecondaryDark,
                                        indicatorColor = accent.copy(alpha = 0.14f)
                                    )
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .weight(1f)
                    ) {
                        when (activeSection) {
                            FilmStudioSection.IMAGE_TO_VIDEO -> {
                                ImageToVideoScreen(
                                    viewModel = imageToVideoViewModel,
                                    onNavigateToMyVideos = { activeSection = FilmStudioSection.MY_VIDEOS },
                                    onNavigateToPlans = { activeSection = FilmStudioSection.CREDITS }
                                )
                            }
                            FilmStudioSection.MY_VIDEOS -> {
                                MyVideosScreen(
                                    viewModel = imageToVideoViewModel,
                                    onCreateFirstVideo = { activeSection = FilmStudioSection.IMAGE_TO_VIDEO }
                                )
                            }
                            FilmStudioSection.CREDITS -> {
                                PlansScreen(viewModel = imageToVideoViewModel)
                            }
                            FilmStudioSection.STUDIO -> {
                                CinematicDirectorStudioScreen(viewModel = viewModel)
                            }
                            FilmStudioSection.SCREENPLAY -> {
                                AiScreenplayWriterScreen(
                                    onLoadMovieToStudio = { movie ->
                                        viewModel.onMovieGenerated(movie)
                                        activeSection = FilmStudioSection.THEATER
                                    }
                                )
                            }
                            FilmStudioSection.CHARACTERS -> {
                                ConsistentCharactersScreen()
                            }
                            FilmStudioSection.STORYBOARD -> {
                                if (currentMovie != null) {
                                    AutomaticStoryboardScreen(
                                        currentMovie = currentMovie!!,
                                        sceneLoadingIds = sceneImageLoadingIds,
                                        sceneErrors = sceneImageErrors,
                                        onGenerateSceneImage = { sceneId ->
                                            viewModel.regenerateImageForStoryboardScene(sceneId)
                                        },
                                        onGenerateAllMissingImages = {
                                            viewModel.generateMissingSceneImagesForCurrentMovie()
                                        },
                                        onOpenInStudio = { updatedMovie ->
                                            viewModel.openMovieInEditor(updatedMovie)
                                            activeSection = FilmStudioSection.STUDIO
                                        }
                                    )
                                } else {
                                    CinematicDirectorStudioScreen(viewModel = viewModel)
                                }
                            }
                            FilmStudioSection.THEATER -> {
                                if (currentMovie != null) {
                                    CinemaTheaterScreen(
                                        movie = currentMovie!!,
                                        aiUiState = aiUiState,
                                        onGenerateMissingImages = {
                                            viewModel.generateMissingSceneImagesForCurrentMovie()
                                        },
                                        onClearAiState = { viewModel.clearAiState() },
                                        onOpenInEditor = { movie ->
                                            viewModel.openMovieInEditor(movie)
                                            activeSection = FilmStudioSection.TIMELINE_EDITOR
                                        },
                                        onExportMovie = { movie ->
                                            viewModel.openMovieInEditor(movie)
                                            showExportDialog = true
                                        }
                                    )
                                } else {
                                    CinematicDirectorStudioScreen(viewModel = viewModel)
                                }
                            }
                            FilmStudioSection.TIMELINE_EDITOR -> {
                                VideoStudioScreen(viewModel = viewModel)
                            }
                            FilmStudioSection.PROJECTS -> {
                                ProjectsGalleryScreen(
                                    projects = savedProjects,
                                    onOpenProject = { proj ->
                                        viewModel.loadProject(proj)
                                        activeSection = FilmStudioSection.STUDIO
                                    },
                                    onDeleteProject = { id ->
                                        viewModel.deleteSavedProject(id)
                                    },
                                    onCreateNew = {
                                        viewModel.createNewProject()
                                        activeSection = FilmStudioSection.STUDIO
                                    }
                                )
                            }
                            FilmStudioSection.PC_MODE -> {
                                PcModeScreen(onNavigateToStudio = {
                                    activeSection = FilmStudioSection.STUDIO
                                })
                            }
                            FilmStudioSection.SETTINGS, FilmStudioSection.LOCATIONS, FilmStudioSection.AUDIO_POST -> {
                                StudioSettingsScreen(
                                    currentUserDisplayName = currentUserDisplayName,
                                    currentUserEmail = currentUserEmail,
                                    cloudSyncState = cloudSyncState,
                                    onSyncNow = { viewModel.syncNow() },
                                    onSignOut = onSignOut
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showExportDialog) {
        ExportVideoDialog(
            project = project,
            onDismiss = { showExportDialog = false },
            onExportComplete = { exported ->
                viewModel.onExportCompleted(exported)
            }
        )
    }
}
