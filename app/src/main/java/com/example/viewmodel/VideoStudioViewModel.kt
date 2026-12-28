package com.example.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.CineAiDirectorEngine
import com.example.ai.FirebaseAiStudioEngine
import com.example.data.AudioCatalog
import com.example.data.FirestoreProjectRepository
import com.example.data.StudioAudioSynthesizer
import com.example.database.ProjectJsonParser
import com.example.database.VideoCraftDatabase
import com.example.model.*
import com.example.ui.ai.AiScriptResult
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class StudioScreenTab {
    GENERATOR_IA,
    THEATER,
    STUDIO,
    TEMPLATES,
    PROJECTS
}

sealed interface AiGenerationUiState {
    data object Idle : AiGenerationUiState
    data class Loading(val title: String, val stage: String, val progress: Float) : AiGenerationUiState
    data class Success(val message: String) : AiGenerationUiState
    data class Error(val message: String) : AiGenerationUiState
}

sealed interface CloudSyncUiState {
    data object Syncing : CloudSyncUiState
    data class Synced(val count: Int) : CloudSyncUiState
    data class Error(val message: String) : CloudSyncUiState
}

class VideoStudioViewModel(
    private val appContext: Context,
    private val firestoreRepository: FirestoreProjectRepository,
    val currentUserId: String
) : ViewModel() {

    private val db = VideoCraftDatabase.getDatabase(appContext)
    private val dao = db.projectDao()
    private val audioSynth = StudioAudioSynthesizer()

    // Current active movie generated from prompt
    private val _currentMovie = MutableStateFlow<AiMovieProject?>(
        CineAiDirectorEngine.generateMovieFromPrompt(
            prompt = "Una detective androide buscando la verdad en Neo-Tokyo bajo lluvia de neón",
            selectedGenre = CinemaGenre.SCI_FI,
            productionType = MovieProductionType.CINEMATIC_TRAILER
        )
    )
    val currentMovie: StateFlow<AiMovieProject?> = _currentMovie.asStateFlow()

    private val _savedMovies = MutableStateFlow<List<AiMovieProject>>(emptyList())
    val savedMovies: StateFlow<List<AiMovieProject>> = _savedMovies.asStateFlow()

    private val _currentProject = MutableStateFlow(
        CineAiDirectorEngine.convertMovieToVideoProject(_currentMovie.value!!)
    )
    val currentProject: StateFlow<VideoProject> = _currentProject.asStateFlow()

    private val _savedProjects = MutableStateFlow<List<VideoProject>>(emptyList())
    val savedProjects: StateFlow<List<VideoProject>> = _savedProjects.asStateFlow()

    private val _cloudSyncState = MutableStateFlow<CloudSyncUiState>(CloudSyncUiState.Syncing)
    val cloudSyncState: StateFlow<CloudSyncUiState> = _cloudSyncState.asStateFlow()

    private val _currentTimeSec = MutableStateFlow(0f)
    val currentTimeSec: StateFlow<Float> = _currentTimeSec.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _selectedClipIndex = MutableStateFlow(0)
    val selectedClipIndex: StateFlow<Int> = _selectedClipIndex.asStateFlow()

    private val _currentTab = MutableStateFlow(StudioScreenTab.GENERATOR_IA)
    val currentTab: StateFlow<StudioScreenTab> = _currentTab.asStateFlow()

    private val _aiUiState = MutableStateFlow<AiGenerationUiState>(AiGenerationUiState.Idle)
    val aiUiState: StateFlow<AiGenerationUiState> = _aiUiState.asStateFlow()

    private val _sceneImageLoadingIds = MutableStateFlow<Set<String>>(emptySet())
    val sceneImageLoadingIds: StateFlow<Set<String>> = _sceneImageLoadingIds.asStateFlow()

    private val _sceneImageErrors = MutableStateFlow<Map<String, String>>(emptyMap())
    val sceneImageErrors: StateFlow<Map<String, String>> = _sceneImageErrors.asStateFlow()

    private var playbackJob: Job? = null
    private var audioJob: Job? = null

    init {
        // Load local cache immediately for offline resilience
        viewModelScope.launch {
            dao.getAllProjects().collect { entities ->
                if (_savedProjects.value.isEmpty() && entities.isNotEmpty()) {
                    _savedProjects.value = entities.map { ProjectJsonParser.toModel(it) }
                }
            }
        }

        // Ensure signed-in user profile exists in Firestore and start cloud listeners
        if (currentUserId.isNotBlank()) {
            viewModelScope.launch {
                Firebase.auth.currentUser?.let { user ->
                    val profileRes = firestoreRepository.ensureUserProfile(user)
                    if (profileRes.isFailure) {
                        _cloudSyncState.value = CloudSyncUiState.Error(
                            profileRes.exceptionOrNull()?.localizedMessage ?: "No se pudo verificar el perfil en Firestore"
                        )
                    }
                }
            }

            viewModelScope.launch {
                firestoreRepository.observeProjects()
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        _cloudSyncState.value = CloudSyncUiState.Error(
                            rootError.localizedMessage ?: "Error de sincronización en la nube"
                        )
                    }
                    .collect { cloudProjects ->
                        _savedProjects.value = cloudProjects
                        _cloudSyncState.value = CloudSyncUiState.Synced(cloudProjects.size)
                    }
            }

            viewModelScope.launch {
                firestoreRepository.observeMovies()
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        _cloudSyncState.value = CloudSyncUiState.Error(
                            rootError.localizedMessage ?: "Error al cargar películas en la nube"
                        )
                    }
                    .collect { cloudMovies ->
                        _savedMovies.value = cloudMovies
                    }
            }
        }
    }

    fun setTab(tab: StudioScreenTab) {
        if (_isPlaying.value) {
            pause()
        }
        _currentTab.value = tab
    }

    fun onMovieGenerated(movie: AiMovieProject) {
        pause()
        _currentMovie.value = movie
        val converted = CineAiDirectorEngine.convertMovieToVideoProject(movie)
        _currentProject.value = converted
        _savedMovies.value = listOf(movie) + _savedMovies.value.filterNot { it.id == movie.id }
        _currentTimeSec.value = 0f
        _selectedClipIndex.value = 0
        _currentTab.value = StudioScreenTab.THEATER
        persistCurrentProject()
        persistMovieToCloud(movie)
    }

    fun openMovieInEditor(movie: AiMovieProject) {
        pause()
        _currentMovie.value = movie
        val converted = CineAiDirectorEngine.convertMovieToVideoProject(movie)
        _currentProject.value = converted
        _currentTimeSec.value = 0f
        _selectedClipIndex.value = 0
        _currentTab.value = StudioScreenTab.STUDIO
        persistCurrentProject()
        persistMovieToCloud(movie)
    }

    fun updateMovieScenes(updatedMovie: AiMovieProject) {
        _currentMovie.value = updatedMovie
        val converted = CineAiDirectorEngine.convertMovieToVideoProject(updatedMovie)
        _currentProject.value = converted
        _savedMovies.value = listOf(updatedMovie) + _savedMovies.value.filterNot { it.id == updatedMovie.id }
        persistCurrentProject()
        persistMovieToCloud(updatedMovie)
    }

    fun clearAiState() {
        _aiUiState.value = AiGenerationUiState.Idle
    }

    fun generateSingleShotWithAiImage(
        prompt: String,
        genre: CinemaGenre,
        style: VisualStyleEnum,
        shotType: ShotTypeEnum,
        lighting: LightingStyleEnum,
        durationSec: Float,
        aspectRatio: AspectRatioType
    ) {
        viewModelScope.launch {
            _aiUiState.value = AiGenerationUiState.Loading(
                title = "Generando Fotograma IA",
                stage = "Sintetizando imagen cinematográfica con Gemini Nano Banana 2.1 (15–45s)...",
                progress = 0.45f
            )
            val result = FirebaseAiStudioEngine.generateSceneImage(
                context = appContext,
                prompt = prompt,
                visualStyle = style,
                shotType = shotType.label,
                lighting = lighting.label,
                aspectRatio = aspectRatio
            )
            if (result.isSuccess) {
                val imageUri = result.getOrThrow()
                val clipName = "Toma IA: ${shotType.label.split(" ").first()} • ${prompt.take(16)}"
                val newClip = VideoClip(
                    name = clipName,
                    uri = imageUri,
                    durationSec = durationSec,
                    endTrimSec = durationSec,
                    stockScene = when (genre) {
                        CinemaGenre.SCI_FI -> StockSceneType.NEON_PULSE
                        CinemaGenre.FANTASY_MYTH -> StockSceneType.AURORA_BOREALIS
                        CinemaGenre.ACTION_THRILLER -> StockSceneType.CYBER_MATRIX
                        else -> StockSceneType.DARK_CINEMA
                    },
                    filter = when (style) {
                        VisualStyleEnum.CYBERPUNK_NEON -> VideoFilter.CYBER_NEON
                        VisualStyleEnum.FILM_NOIR -> VideoFilter.FILM_NOIR
                        else -> VideoFilter.CINEMATIC
                    },
                    transitionIn = TransitionType.ZOOM_IN
                )
                val prevDuration = _currentProject.value.totalDurationSec
                addClip(newClip)
                addTextOverlay(
                    TextOverlay(
                        text = prompt.take(55),
                        startTimeSec = prevDuration,
                        endTimeSec = prevDuration + durationSec - 0.4f,
                        textColorHex = 0xFFFFD700L,
                        fontSizeSp = 18,
                        animation = TextAnimation.TYPEWRITER,
                        positionYPercent = 0.84f
                    )
                )
                seekTo(prevDuration)
                play()
                _aiUiState.value = AiGenerationUiState.Success("🖼️ ¡Nueva imagen cinematográfica creada y reproduciéndose!")
            } else {
                val err = result.exceptionOrNull()?.localizedMessage ?: "No se pudo generar la imagen con IA."
                _aiUiState.value = AiGenerationUiState.Error(err)
            }
        }
    }

    fun generateFullMovieWithAiImages(
        prompt: String,
        genre: CinemaGenre,
        style: VisualStyleEnum = VisualStyleEnum.ANAMORPHIC_35MM,
        lighting: LightingStyleEnum = LightingStyleEnum.NEON_CYBER,
        productionType: MovieProductionType = MovieProductionType.CINEMATIC_TRAILER,
        aspectRatio: AspectRatioType = AspectRatioType.RATIO_16_9,
        onCompleteSwitchToTheater: Boolean = false
    ) {
        viewModelScope.launch {
            _aiUiState.value = AiGenerationUiState.Loading(
                title = "Dirigiendo Película con IA",
                stage = "Iniciando generación por partes con Gemini Flash (streaming)...",
                progress = 0.04f
            )
            val movieResult = FirebaseAiStudioEngine.generateAiMovie(
                prompt = prompt,
                genre = genre,
                productionType = productionType,
                aspectRatio = aspectRatio,
                onProgress = { stage, progress ->
                    _aiUiState.value = AiGenerationUiState.Loading(
                        title = "Dirigiendo Película con IA",
                        stage = stage,
                        progress = progress
                    )
                }
            )
            if (movieResult.isFailure) {
                val err = movieResult.exceptionOrNull()?.localizedMessage ?: "Error al generar la estructura de la película."
                _aiUiState.value = AiGenerationUiState.Error(err)
                return@launch
            }

            val baseMovie = movieResult.getOrThrow()
            val updatedScenes = baseMovie.scenes.toMutableList()
            val totalScenes = updatedScenes.size

            for (idx in updatedScenes.indices) {
                val scene = updatedScenes[idx]
                val stepFrac = 0.25f + (0.70f * ((idx + 1).toFloat() / totalScenes.coerceAtLeast(1)))
                _aiUiState.value = AiGenerationUiState.Loading(
                    title = "Ilustrando Escena ${idx + 1} de $totalScenes",
                    stage = "Paso 2/2: Generando imagen real con Gemini Nano Banana 2.1 (${scene.actName})...",
                    progress = stepFrac
                )
                val imgRes = FirebaseAiStudioEngine.generateSceneImage(
                    context = appContext,
                    prompt = scene.visualPrompt,
                    visualStyle = style,
                    shotType = scene.shotType,
                    lighting = lighting.label,
                    aspectRatio = aspectRatio
                )
                if (imgRes.isSuccess) {
                    updatedScenes[idx] = scene.copy(imageUri = imgRes.getOrThrow())
                } else {
                    val err = imgRes.exceptionOrNull()?.localizedMessage ?: "Error al generar la imagen de la escena ${idx + 1}."
                    // Keep any already generated movie data if past scene 0, or fail visibly immediately
                    if (idx > 0) {
                        val partialMovie = baseMovie.copy(scenes = updatedScenes)
                        _currentMovie.value = partialMovie
                        _currentProject.value = CineAiDirectorEngine.convertMovieToVideoProject(partialMovie)
                        _savedMovies.value = listOf(partialMovie) + _savedMovies.value.filterNot { it.id == partialMovie.id }
                        persistCurrentProject()
                    }
                    _aiUiState.value = AiGenerationUiState.Error("Escena ${idx + 1}: $err")
                    return@launch
                }
            }

            val finalMovie = baseMovie.copy(scenes = updatedScenes)
            onMovieGenerated(finalMovie)
            if (!onCompleteSwitchToTheater) {
                _currentTab.value = StudioScreenTab.STUDIO
            }
            play()
            _aiUiState.value = AiGenerationUiState.Success("🎬 ¡Película '${finalMovie.title}' generada con ${updatedScenes.size} imágenes reales!")
        }
    }

    fun generateMissingSceneImagesForCurrentMovie(
        style: VisualStyleEnum = VisualStyleEnum.ANAMORPHIC_35MM
    ) {
        val movie = _currentMovie.value ?: return
        viewModelScope.launch {
            val updated = movie.scenes.toMutableList()
            val pendingIndices = updated.indices.filter { updated[it].imageUri.isNullOrBlank() }
            if (pendingIndices.isEmpty()) {
                _aiUiState.value = AiGenerationUiState.Success("Todas las escenas ya tienen imagen generada.")
                return@launch
            }

            for ((pos, idx) in pendingIndices.withIndex()) {
                val scene = updated[idx]
                _aiUiState.value = AiGenerationUiState.Loading(
                    title = "Generando Imágenes del Storyboard",
                    stage = "Renderizando escena ${pos + 1} de ${pendingIndices.size}: ${scene.actName}...",
                    progress = (pos + 1).toFloat() / pendingIndices.size.coerceAtLeast(1)
                )
                val res = FirebaseAiStudioEngine.generateSceneImage(
                    context = appContext,
                    prompt = scene.visualPrompt,
                    visualStyle = style,
                    shotType = scene.shotType,
                    aspectRatio = movie.aspectRatio
                )
                if (res.isSuccess) {
                    updated[idx] = scene.copy(imageUri = res.getOrThrow())
                    updateMovieScenes(movie.copy(scenes = updated.toList()))
                } else {
                    val err = res.exceptionOrNull()?.localizedMessage ?: "No se pudo generar la imagen."
                    _aiUiState.value = AiGenerationUiState.Error("Escena ${scene.sceneNumber}: $err")
                    return@launch
                }
            }
            _aiUiState.value = AiGenerationUiState.Success("🖼️ ¡Todas las imágenes de las escenas fueron generadas!")
        }
    }

    fun regenerateImageForStoryboardScene(
        sceneId: String,
        visualStyle: VisualStyleEnum = VisualStyleEnum.ANAMORPHIC_35MM
    ) {
        val movie = _currentMovie.value ?: return
        val scene = movie.scenes.firstOrNull { it.id == sceneId } ?: return
        viewModelScope.launch {
            _sceneImageLoadingIds.value = _sceneImageLoadingIds.value + sceneId
            _sceneImageErrors.value = _sceneImageErrors.value - sceneId
            val res = FirebaseAiStudioEngine.generateSceneImage(
                context = appContext,
                prompt = scene.visualPrompt,
                visualStyle = visualStyle,
                shotType = scene.shotType,
                aspectRatio = movie.aspectRatio
            )
            _sceneImageLoadingIds.value = _sceneImageLoadingIds.value - sceneId
            if (res.isSuccess) {
                val uri = res.getOrThrow()
                val latestMovie = _currentMovie.value ?: movie
                val updatedScenes = latestMovie.scenes.map {
                    if (it.id == sceneId) it.copy(imageUri = uri) else it
                }
                updateMovieScenes(latestMovie.copy(scenes = updatedScenes))
            } else {
                val err = res.exceptionOrNull()?.localizedMessage ?: "Error al generar imagen."
                _sceneImageErrors.value = _sceneImageErrors.value + (sceneId to err)
            }
        }
    }

    fun togglePlay() {
        if (_isPlaying.value) {
            pause()
        } else {
            play()
        }
    }

    fun play() {
        _isPlaying.value = true
        val total = _currentProject.value.totalDurationSec
        if (_currentTimeSec.value >= total) {
            _currentTimeSec.value = 0f
        }

        playbackJob?.cancel()
        playbackJob = viewModelScope.launch {
            val stepSec = 0.05f
            val stepMs = 50L
            while (_isPlaying.value && _currentTimeSec.value < total) {
                delay(stepMs)
                val next = _currentTimeSec.value + stepSec
                if (next >= total) {
                    _currentTimeSec.value = 0f
                    _isPlaying.value = false
                    break
                } else {
                    _currentTimeSec.value = next
                }
            }
        }

        // Start native audio synthesis if audio track present and not muted
        val track = _currentProject.value.audioTrack
        if (track != null && !track.isMuted) {
            audioJob?.cancel()
            audioJob = viewModelScope.launch {
                val remaining = (total - _currentTimeSec.value).coerceAtLeast(0.5f)
                audioSynth.playTrackLoop(track, remaining)
            }
        }
    }

    fun pause() {
        _isPlaying.value = false
        playbackJob?.cancel()
        playbackJob = null
        audioJob?.cancel()
        audioJob = null
        audioSynth.stop()
    }

    fun seekTo(seconds: Float) {
        val total = _currentProject.value.totalDurationSec
        _currentTimeSec.value = seconds.coerceIn(0f, total)
    }

    fun selectClip(index: Int) {
        _selectedClipIndex.value = index.coerceIn(0, (_currentProject.value.clips.size - 1).coerceAtLeast(0))
    }

    fun updateProjectTitle(newTitle: String) {
        val updated = _currentProject.value.copy(title = newTitle, updatedAt = System.currentTimeMillis())
        _currentProject.value = updated
        persistCurrentProject()
    }

    fun updateClip(index: Int, clip: VideoClip) {
        val currentClips = _currentProject.value.clips.toMutableList()
        if (index in currentClips.indices) {
            currentClips[index] = clip
            val updated = _currentProject.value.copy(
                clips = currentClips,
                updatedAt = System.currentTimeMillis()
            )
            _currentProject.value = updated
            persistCurrentProject()
        }
    }

    fun addClip(clip: VideoClip) {
        val updatedClips = _currentProject.value.clips + clip
        val updated = _currentProject.value.copy(
            clips = updatedClips,
            updatedAt = System.currentTimeMillis()
        )
        _currentProject.value = updated
        _selectedClipIndex.value = updatedClips.size - 1
        persistCurrentProject()
    }

    fun deleteClip(index: Int) {
        val currentClips = _currentProject.value.clips.toMutableList()
        if (currentClips.size > 1 && index in currentClips.indices) {
            currentClips.removeAt(index)
            val updated = _currentProject.value.copy(
                clips = currentClips,
                updatedAt = System.currentTimeMillis()
            )
            _currentProject.value = updated
            _selectedClipIndex.value = (_selectedClipIndex.value - 1).coerceAtLeast(0)
            persistCurrentProject()
        }
    }

    fun addTextOverlay(textOverlay: TextOverlay) {
        val updated = _currentProject.value.copy(
            textOverlays = _currentProject.value.textOverlays + textOverlay,
            updatedAt = System.currentTimeMillis()
        )
        _currentProject.value = updated
        persistCurrentProject()
    }

    fun removeTextOverlay(id: String) {
        val updated = _currentProject.value.copy(
            textOverlays = _currentProject.value.textOverlays.filterNot { it.id == id },
            updatedAt = System.currentTimeMillis()
        )
        _currentProject.value = updated
        persistCurrentProject()
    }

    fun addSticker(sticker: StickerOverlay) {
        val updated = _currentProject.value.copy(
            stickers = _currentProject.value.stickers + sticker,
            updatedAt = System.currentTimeMillis()
        )
        _currentProject.value = updated
        persistCurrentProject()
    }

    fun removeSticker(id: String) {
        val updated = _currentProject.value.copy(
            stickers = _currentProject.value.stickers.filterNot { it.id == id },
            updatedAt = System.currentTimeMillis()
        )
        _currentProject.value = updated
        persistCurrentProject()
    }

    fun setAudioTrack(track: AudioTrack?) {
        val updated = _currentProject.value.copy(
            audioTrack = track,
            updatedAt = System.currentTimeMillis()
        )
        _currentProject.value = updated
        persistCurrentProject()
    }

    fun playSfx(freqHz: Int) {
        viewModelScope.launch {
            audioSynth.playSfx(freqHz)
        }
    }

    fun setAspectRatio(ratio: AspectRatioType) {
        val updated = _currentProject.value.copy(
            aspectRatio = ratio,
            updatedAt = System.currentTimeMillis()
        )
        _currentProject.value = updated
        persistCurrentProject()
    }

    fun createNewProject() {
        pause()
        val newProj = VideoProject(
            title = "Video Proyecto #${(100..999).random()}"
        )
        _currentProject.value = newProj
        _currentTimeSec.value = 0f
        _selectedClipIndex.value = 0
        _currentTab.value = StudioScreenTab.STUDIO
        persistCurrentProject()
    }

    fun loadProject(project: VideoProject) {
        pause()
        _currentProject.value = project
        _currentTimeSec.value = 0f
        _selectedClipIndex.value = 0
        _currentTab.value = StudioScreenTab.STUDIO
    }

    fun deleteSavedProject(id: String) {
        viewModelScope.launch {
            dao.deleteById(id)
            _cloudSyncState.value = CloudSyncUiState.Syncing
            val res = firestoreRepository.deleteProject(id)
            if (res.isFailure) {
                _cloudSyncState.value = CloudSyncUiState.Error(
                    res.exceptionOrNull()?.localizedMessage ?: "No se pudo eliminar en la nube"
                )
            }
            if (_currentProject.value.id == id) {
                createNewProject()
            }
        }
    }

    fun applyTemplate(template: VideoTemplate) {
        pause()
        val matchedAudio = AudioCatalog.availableTracks.firstOrNull {
            it.title.contains(template.defaultMusic.take(5), ignoreCase = true)
        } ?: AudioCatalog.availableTracks.first()

        val newProject = VideoProject(
            title = template.title,
            aspectRatio = template.aspectRatio,
            clips = template.initialClips,
            textOverlays = template.initialTexts,
            stickers = template.initialStickers,
            audioTrack = matchedAudio,
            updatedAt = System.currentTimeMillis()
        )
        _currentProject.value = newProject
        _currentTimeSec.value = 0f
        _selectedClipIndex.value = 0
        _currentTab.value = StudioScreenTab.STUDIO
        persistCurrentProject()
    }

    fun applyAiScript(script: AiScriptResult) {
        pause()
        val clips = script.scenes.mapIndexed { idx, scene ->
            VideoClip(
                name = scene.title,
                durationSec = scene.durationSec,
                endTrimSec = scene.durationSec,
                stockScene = scene.stockScene,
                filter = scene.filter,
                transitionIn = if (idx == 0) TransitionType.NONE else TransitionType.ZOOM_IN
            )
        }

        var accum = 0f
        val texts = mutableListOf<TextOverlay>()
        // Hook text
        texts.add(
            TextOverlay(
                text = script.hook,
                startTimeSec = 0f,
                endTimeSec = 2.5f,
                textColorHex = 0xFFFFD700L,
                fontSizeSp = 24,
                animation = TextAnimation.BOUNCE,
                positionYPercent = 0.3f
            )
        )

        script.scenes.forEach { scene ->
            texts.add(
                TextOverlay(
                    text = scene.overlayText,
                    startTimeSec = accum,
                    endTimeSec = accum + scene.durationSec,
                    textColorHex = 0xFFFFFFFFL,
                    fontSizeSp = 20,
                    animation = TextAnimation.POP,
                    positionYPercent = 0.7f
                )
            )
            accum += scene.durationSec
        }

        // Call to action text
        texts.add(
            TextOverlay(
                text = script.callToAction,
                startTimeSec = (accum - 2.5f).coerceAtLeast(0f),
                endTimeSec = accum,
                textColorHex = 0xFFFF3B5CL,
                fontSizeSp = 22,
                animation = TextAnimation.POP,
                positionYPercent = 0.5f
            )
        )

        val updated = _currentProject.value.copy(
            title = script.topic,
            clips = clips,
            textOverlays = texts,
            audioTrack = AudioCatalog.availableTracks.first(),
            updatedAt = System.currentTimeMillis()
        )
        _currentProject.value = updated
        _currentTimeSec.value = 0f
        _selectedClipIndex.value = 0
        persistCurrentProject()
    }

    fun onExportCompleted(exportedProject: VideoProject) {
        _currentProject.value = exportedProject
        persistCurrentProject()
    }

    fun syncNow() {
        persistCurrentProject()
        _currentMovie.value?.let { persistMovieToCloud(it) }
    }

    private fun persistCurrentProject() {
        val projectSnapshot = _currentProject.value
        viewModelScope.launch {
            val entity = ProjectJsonParser.toEntity(projectSnapshot)
            dao.insertOrUpdate(entity)
            _cloudSyncState.value = CloudSyncUiState.Syncing
            val res = firestoreRepository.upsertProject(projectSnapshot)
            if (res.isSuccess) {
                _cloudSyncState.value = CloudSyncUiState.Synced(_savedProjects.value.size.coerceAtLeast(1))
            } else {
                _cloudSyncState.value = CloudSyncUiState.Error(
                    res.exceptionOrNull()?.localizedMessage ?: "Error al guardar en Firestore"
                )
            }
        }
    }

    private fun persistMovieToCloud(movie: AiMovieProject) {
        viewModelScope.launch {
            val res = firestoreRepository.upsertMovie(movie)
            if (res.isFailure) {
                _cloudSyncState.value = CloudSyncUiState.Error(
                    res.exceptionOrNull()?.localizedMessage ?: "Error al guardar película en Firestore"
                )
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        pause()
    }
}
