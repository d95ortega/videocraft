package com.example.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ImageToVideoRepository
import com.example.model.CameraMotionPreset
import com.example.model.VideoDailyQuota
import com.example.model.VideoGenerationJob
import com.example.model.VideoJobStatus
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
    val quota: VideoDailyQuota = VideoDailyQuota(),
    val jobs: List<VideoGenerationJob> = emptyList(),
    val isSubmitting: Boolean = false,
    val downloadingJobIds: Set<String> = emptySet(),
    val downloadedUris: Map<String, Uri> = emptyMap(),
    val errorMessage: String? = null,
    val statusMessage: String? = null
)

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

    fun clearMessages() {
        _uiState.value = _uiState.value.copy(errorMessage = null, statusMessage = null)
    }

    fun startGeneration() {
        val state = _uiState.value
        val imageUri = state.selectedImageUri
        if (imageUri == null) {
            _uiState.value = state.copy(errorMessage = "Primero selecciona una imagen desde tu galería.")
            return
        }
        if (state.quota.isExhausted) {
            _uiState.value = state.copy(
                errorMessage = "Has alcanzado el límite de ${state.quota.dailyLimit} videos por hoy. Vuelve mañana (UTC)."
            )
            return
        }
        if (state.isSubmitting) return

        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isSubmitting = true,
                errorMessage = null,
                statusMessage = "Subiendo imagen y reservando turno en Veo 3.1 Fast..."
            )
            val result = repository.startImageToVideo(
                imageUri = imageUri,
                userPrompt = state.prompt,
                cameraPreset = state.selectedPreset,
                aspectRatio = state.aspectRatio
            )
            if (result.isSuccess) {
                val res = result.getOrThrow()
                _uiState.value = _uiState.value.copy(
                    isSubmitting = false,
                    statusMessage = "Generación iniciada (suele tardar 1 a 2 minutos)."
                )
                startPollingIfNeeded(res.jobId)
            } else {
                _uiState.value = _uiState.value.copy(
                    isSubmitting = false,
                    statusMessage = null,
                    errorMessage = result.exceptionOrNull()?.localizedMessage
                        ?: "No se pudo iniciar la generación de video."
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
                                    errorMessage = status.errorMessage ?: "La generación del video falló."
                                )
                                break
                            }
                            VideoJobStatus.QUEUED, VideoJobStatus.PROCESSING -> Unit
                        }
                    } else {
                        consecutiveErrors++
                        val errMsg = result.exceptionOrNull()?.localizedMessage
                            ?: "No se pudo consultar el estado del video."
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
