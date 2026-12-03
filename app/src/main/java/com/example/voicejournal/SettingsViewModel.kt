package com.example.voicejournal

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.voicejournal.data.SettingsRepository
import com.example.voicejournal.data.SpeechService
import com.example.voicejournal.di.Injector
import com.example.voicejournal.util.DefaultMlKitGenAiSpeechClient
import com.example.voicejournal.util.MlKitDownloadEvent
import com.example.voicejournal.util.MlKitGenAiSpeechClient
import com.example.voicejournal.util.MlKitModelStatus
import com.example.voicejournal.worker.PendingSpeechRetryWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed class MlKitModelUiState {
    data object Checking : MlKitModelUiState()
    data object Available : MlKitModelUiState()
    data object Downloadable : MlKitModelUiState()
    data class Downloading(
        val bytesDownloaded: Long = 0L,
        val totalBytes: Long = 0L
    ) : MlKitModelUiState()
    data object Unavailable : MlKitModelUiState()
    data class Error(val message: String) : MlKitModelUiState()
}

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val applicationContext: Context,
    private val mlKitSpeechClient: MlKitGenAiSpeechClient = DefaultMlKitGenAiSpeechClient()
) : ViewModel() {

    val isGpsTrackingEnabled: StateFlow<Boolean> = settingsRepository.isGpsTrackingEnabled
    val isWebServerEnabled: StateFlow<Boolean> = settingsRepository.isWebServerEnabled
    val gpsInterval: StateFlow<Int> = settingsRepository.gpsIntervalMinutes
    val speechService: StateFlow<SpeechService> = settingsRepository.speechService
    val googleCloudApiKey: StateFlow<String> = settingsRepository.googleCloudApiKey
    val maxRecordingTime: StateFlow<Int> = settingsRepository.maxRecordingTime
    val silenceThreshold: StateFlow<Int> = settingsRepository.silenceThreshold
    val silenceTimeRequired: StateFlow<Int> = settingsRepository.silenceTimeRequired
    val truncationLength: StateFlow<Int> = settingsRepository.truncationLength
    val isDeveloperModeEnabled: StateFlow<Boolean> = settingsRepository.isDeveloperModeEnabled

    private val _mlKitModelUiState = MutableStateFlow<MlKitModelUiState>(MlKitModelUiState.Checking)
    val mlKitModelUiState: StateFlow<MlKitModelUiState> = _mlKitModelUiState.asStateFlow()

    private var mlKitStatusJob: Job? = null
    private var mlKitDownloadJob: Job? = null

    init {
        if (speechService.value == SpeechService.MLKIT_GENAI) {
            refreshMlKitModelStatus()
        }
    }

    fun saveGpsTrackingEnabled(isEnabled: Boolean) {
        settingsRepository.setGpsTrackingEnabled(isEnabled)
        VoiceJournalApplication.setupLocationWorker(
            context = applicationContext,
            replaceExisting = true,
            isAppInForeground = true
        )
    }

    fun saveWebServerEnabled(isEnabled: Boolean) {
        settingsRepository.setWebServerEnabled(isEnabled)
        if (isEnabled) {
            WebServerService.start(applicationContext)
        } else {
            WebServerService.stop(applicationContext)
        }
    }

    fun saveGpsInterval(interval: Int) {
        settingsRepository.setGpsIntervalMinutes(interval)
        VoiceJournalApplication.setupLocationWorker(
            context = applicationContext,
            replaceExisting = true,
            isAppInForeground = true
        )
    }

    fun saveSpeechService(service: SpeechService) {
        settingsRepository.setSpeechService(service)
        if (service == SpeechService.MLKIT_GENAI) {
            refreshMlKitModelStatus()
        }
    }

    fun refreshMlKitModelStatus() {
        if (mlKitDownloadJob?.isActive == true) {
            return
        }
        mlKitStatusJob?.cancel()
        mlKitStatusJob = viewModelScope.launch(Dispatchers.IO) {
            _mlKitModelUiState.value = MlKitModelUiState.Checking
            try {
                _mlKitModelUiState.value = when (mlKitSpeechClient.checkStatus()) {
                    MlKitModelStatus.AVAILABLE -> MlKitModelUiState.Available
                    MlKitModelStatus.DOWNLOADABLE -> MlKitModelUiState.Downloadable
                    MlKitModelStatus.DOWNLOADING -> MlKitModelUiState.Downloading()
                    MlKitModelStatus.UNAVAILABLE -> MlKitModelUiState.Unavailable
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _mlKitModelUiState.value = MlKitModelUiState.Error(
                    e.localizedMessage ?: "Status konnte nicht geprüft werden"
                )
            }
        }
    }

    fun downloadMlKitModel() {
        if (mlKitDownloadJob?.isActive == true) {
            return
        }
        mlKitStatusJob?.cancel()
        mlKitDownloadJob = viewModelScope.launch(Dispatchers.IO) {
            var totalBytes = 0L
            _mlKitModelUiState.value = MlKitModelUiState.Downloading()
            try {
                mlKitSpeechClient.downloadModel().collect { event ->
                    when (event) {
                        is MlKitDownloadEvent.Started -> {
                            totalBytes = event.bytesToDownload
                            _mlKitModelUiState.value = MlKitModelUiState.Downloading(
                                bytesDownloaded = 0L,
                                totalBytes = totalBytes
                            )
                        }
                        is MlKitDownloadEvent.Progress -> {
                            _mlKitModelUiState.value = MlKitModelUiState.Downloading(
                                bytesDownloaded = event.totalBytesDownloaded,
                                totalBytes = totalBytes
                            )
                        }
                        MlKitDownloadEvent.Completed -> {
                            _mlKitModelUiState.value = MlKitModelUiState.Available
                        }
                        is MlKitDownloadEvent.Failed -> {
                            _mlKitModelUiState.value = MlKitModelUiState.Error(event.message)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _mlKitModelUiState.value = MlKitModelUiState.Error(
                    e.localizedMessage ?: "Download fehlgeschlagen"
                )
            }
        }
    }

    fun saveApiKey(apiKey: String) {
        settingsRepository.saveGoogleCloudApiKey(apiKey)
        if (apiKey.isNotBlank() && Injector.providePendingSpeechQueue(applicationContext).pendingCount.value > 0) {
            PendingSpeechRetryWorker.enqueue(
                context = applicationContext,
                replaceExisting = true
            )
        }
    }

    fun saveMaxRecordingTime(time: Int) {
        settingsRepository.setMaxRecordingTime(time)
    }

    fun saveSilenceThreshold(threshold: Int) {
        settingsRepository.setSilenceThreshold(threshold)
    }

    fun saveSilenceTimeRequired(time: Int) {
        settingsRepository.setSilenceTimeRequired(time)
    }

    fun saveTruncationLength(length: Int) {
        settingsRepository.setTruncationLength(length)
    }

    fun saveDeveloperModeEnabled(isEnabled: Boolean) {
        settingsRepository.setDeveloperModeEnabled(isEnabled)
    }
}

class SettingsViewModelFactory(private val context: Context) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(SettingsViewModel::class.java)) {
            val appContext = context.applicationContext
            @Suppress("UNCHECKED_CAST")
            return SettingsViewModel(
                settingsRepository = Injector.provideSettingsRepository(appContext),
                applicationContext = appContext
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
