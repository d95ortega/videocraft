package com.example.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ImageToVideoRepository
import com.example.model.CameraMotionPreset
import com.example.model.MAX_DIALOGUE_WORDS
import com.example.model.SubscriptionPlan
import com.example.model.UserSubscription
import com.example.model.VideoDailyQuota
import com.example.model.VideoGenerationJob
import com.example.model.VideoJobStatus
import com.example.model.VideoMonthlyQuota
import com.example.model.countDialogueWords
import com.example.model.humanizeVideoError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class ImageToVideoUiState(
    val selectedImageUri: Uri? = null,
    val prompt: String = "",
    val selectedPreset: CameraMotionPreset = CameraMotionPreset.DOLLY_IN,
    val aspectRatio: String = "16:9",
    val enableAudio: Boolean = true,
    val characterName: String = "",
    val dialogue: String = "",
    val voiceTone: String = "Cálido y nostálgico",
    val ambientSounds: String = "",
    val quota: VideoDailyQuota = VideoDailyQuota(),
    val monthlyQuota: VideoMonthlyQuota = VideoMonthlyQuota(),
    val subscription: UserSubscription = UserSubscription(),
    val jobs: List<VideoGenerationJob> = emptyList(),
    val isSubmitting: Boolean = false,
    val isUpdatingPlan: Boolean = false,
    val downloadingJobIds: Set<String> = emptySet(),
    val downloadedUris: Map<String, Uri> = emptyMap(),
    val errorMessage: String? = null,
    val statusMessage: String? = null
) {
    val dialogueWordCount: Int get() = countDialogueWords(dialogue)
    val isDialogueTooLong: Boolean get() = enableAudio && dialogueWordCount > MAX_DIALOGUE_WORDS
    val isFreePlan: Boolean get() = subscription.plan == SubscriptionPlan.FREE
    val canCreateVideo: Boolean get() = !isFreePlan && !quota.isExhausted && !monthlyQuota.isExhausted
}

class ImageToVideoViewModel(
    private val repository: ImageToVideoRepository,
    private val currentUserId: String
) : ViewModel() {

    private val _uiState = MutableStateFlow(ImageToVideoUiState())
    val uiState: StateFlow<ImageToVideoUiState> = _uiState.asStateFlow()

    private val activePollingJobs = mutableMapOf<String, Job>()

    init {
        viewModelScope.launch {
            repository.observeTodayQuota(currentUserId).collect { quota ->
                _uiState.value = _uiState.value.copy(quota = quota)
            }
        }
        viewModelScope.launch {
            repository.observeMonthlyQuota(currentUserId).collect { monthlyQuota ->
                _uiState.value = _uiState.value.copy(monthlyQuota = monthlyQuota)
            }
        }
        viewModelScope.launch {
            repository.observeSubscription(currentUserId).collect { subscription ->
                _uiState.value = _uiState.value.copy(subscription = subscription)
            }
        }
        viewModelScope.launch {
            repository.observeVideoJobs(currentUserId).collect { jobs ->
                _uiState.value = _uiState.value.copy(jobs = jobs)
                jobs.filter { it.status == VideoJobStatus.QUEUED || it.status == VideoJobStatus.PROCESSING }
                    .forEach { startPollingIfNeeded(it.jobId) }
            }
        }
    }

    fun selectImage(uri: Uri?) {
        _uiState.value = _uiState.value.copy(
            selectedImageUri = uri,
            errorMessage = null
        )
    }

    fun updatePrompt(text: String) {
        _uiState.value = _uiState.value.copy(prompt = text)
    }

    fun selectPreset(preset: CameraMotionPreset) {
        _uiState.value = _uiState.value.copy(selectedPreset = preset)
    }

    fun selectAspectRatio(ratio: String) {
        _uiState.value = _uiState.value.copy(aspectRatio = ratio)
    }

    fun setEnableAudio(enabled: Boolean) {
        _uiState.value = _uiState.value.copy(
            enableAudio = enabled,
            errorMessage = null
        )
    }

    fun updateCharacterName(name: String) {
        _uiState.value = _uiState.value.copy(characterName = name.take(80))
    }

    fun updateDialogue(text: String) {
        _uiState.value = _uiState.value.copy(
            dialogue = text,
            errorMessage = null
        )
    }

    fun updateVoiceTone(tone: String) {
        _uiState.value = _uiState.value.copy(voiceTone = tone.take(60))
    }

    fun updateAmbientSounds(sounds: String) {
        _uiState.value = _uiState.value.copy(ambientSounds = sounds.take(200))
    }

    fun clearMessages() {
        _uiState.value = _uiState.value.copy(errorMessage = null, statusMessage = null)
    }

    fun activateTestPlan(plan: SubscriptionPlan) {
        if (_uiState.value.isUpdatingPlan) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isUpdatingPlan = true,
                errorMessage = null,
                statusMessage = "Activando plan ${plan.displayName} en modo de prueba..."
            )
            val result = repository.activateTestPlan(plan)
            if (result.isSuccess) {
                _uiState.value = _uiState.value.copy(
                    isUpdatingPlan = false,
                    statusMessage = "Plan ${plan.displayName} activo en modo de prueba (sin cobro real)."
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    isUpdatingPlan = false,
                    statusMessage = null,
                    errorMessage = humanizeVideoError(result.exceptionOrNull()?.localizedMessage)
                )
            }
        }
    }

    fun startGeneration() {
        val state = _uiState.value
        val imageUri = state.selectedImageUri
        if (state.isFreePlan) {
            _uiState.value = state.copy(
                errorMessage = "Tu plan Gratis solo incluye guiones. Elige un plan en la pestaña Planes para crear videos."
            )
            return
        }
        if (imageUri == null) {
            _uiState.value = state.copy(errorMessage = "Primero sube una foto en el Paso 1.")
            return
        }
        if (state.isDialogueTooLong) {
            _uiState.value = state.copy(
                errorMessage = "El diálogo tiene ${state.dialogueWordCount} palabras. Acórtalo a máximo $MAX_DIALOGUE_WORDS palabras."
            )
            return
        }
        if (state.quota.isExhausted) {
            _uiState.value = state.copy(
                errorMessage = "Ya usaste tus ${state.quota.dailyLimit} videos de hoy. Vuelve mañana."
            )
            return
        }
        if (state.monthlyQuota.isExhausted) {
            _uiState.value = state.copy(
                errorMessage = "Ya usaste los ${state.monthlyQuota.monthlyLimit} videos del plan ${state.subscription.plan.displayName} este mes."
            )
            return
        }
        if (state.isSubmitting) return

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isSubmitting = true,
                errorMessage = null,
                statusMessage = if (state.enableAudio) {
                    "Subiendo tu foto con voz y sonido..."
                } else {
                    "Subiendo tu foto para crear el video..."
                }
            )
            val result = repository.startImageToVideo(
                imageUri = imageUri,
                userPrompt = state.prompt,
                cameraPreset = state.selectedPreset,
                aspectRatio = state.aspectRatio,
                generateAudio = state.enableAudio,
                characterName = state.characterName,
                dialogue = state.dialogue,
                voiceTone = state.voiceTone,
                ambientSounds = state.ambientSounds
            )
            if (result.isSuccess) {
                val res = result.getOrThrow()
                _uiState.value = _uiState.value.copy(
                    isSubmitting = false,
                    statusMessage = "Creando tu video de 6s. Puedes seguir el progreso aquí o en Mis videos."
                )
                startPollingIfNeeded(res.jobId)
            } else {
                _uiState.value = _uiState.value.copy(
                    isSubmitting = false,
                    statusMessage = null,
                    errorMessage = humanizeVideoError(result.exceptionOrNull()?.localizedMessage)
                )
            }
        }
    }

    private fun startPollingIfNeeded(jobId: String) {
        if (activePollingJobs[jobId]?.isActive == true) return
        val job = viewModelScope.launch {
            var consecutiveErrors = 0
            try {
                while (isActive) {
                    val result = repository.checkJobStatus(jobId)
                    if (result.isSuccess) {
                        consecutiveErrors = 0
                        val status = result.getOrThrow()
                        when (status.status) {
                            VideoJobStatus.COMPLETED -> {
                                _uiState.value = _uiState.value.copy(
                                    statusMessage = "¡Video MP4 listo para descargar!",
                                    errorMessage = null
                                )
                                break
                            }
                            VideoJobStatus.FAILED -> {
                                _uiState.value = _uiState.value.copy(
                                    errorMessage = humanizeVideoError(status.errorMessage)
                                )
                                break
                            }
                            VideoJobStatus.QUEUED, VideoJobStatus.PROCESSING -> Unit
                        }
                    } else {
                        consecutiveErrors++
                        val errMsg = humanizeVideoError(result.exceptionOrNull()?.localizedMessage)
                        _uiState.value = _uiState.value.copy(
                            errorMessage = errMsg
                        )
                        if (consecutiveErrors >= 5) {
                            break
                        }
                    }
                    val delayMs = if (consecutiveErrors == 0) 8_000L else (8_000L * (consecutiveErrors + 1)).coerceAtMost(30_000L)
                    delay(delayMs)
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                activePollingJobs.remove(jobId)
            }
        }
        activePollingJobs[jobId] = job
    }

    fun downloadJobMp4(job: VideoGenerationJob) {
        val url = job.videoUrl ?: return
        if (job.jobId in _uiState.value.downloadingJobIds) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                downloadingJobIds = _uiState.value.downloadingJobIds + job.jobId,
                errorMessage = null
            )
            val result = repository.downloadMp4ToDevice(
                videoUrl = url,
                displayName = "videocraft_${job.jobId.take(8)}"
            )
            _uiState.value = _uiState.value.copy(
                downloadingJobIds = _uiState.value.downloadingJobIds - job.jobId
            )
            if (result.isSuccess) {
                val localUri = result.getOrThrow()
                _uiState.value = _uiState.value.copy(
                    downloadedUris = _uiState.value.downloadedUris + (job.jobId to localUri),
                    statusMessage = "MP4 guardado en Galería (Movies/VideoCraft)."
                )
            } else {
                _uiState.value = _uiState.value.copy(
                    errorMessage = result.exceptionOrNull()?.localizedMessage ?: "No se pudo descargar el MP4."
                )
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        activePollingJobs.values.forEach { it.cancel() }
        activePollingJobs.clear()
    }
}
