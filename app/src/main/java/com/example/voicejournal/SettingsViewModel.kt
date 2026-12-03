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
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.coroutines.CoroutineContext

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

internal class MlKitModelStateController(
    private val scope: CoroutineScope,
    private val mlKitSpeechClient: MlKitGenAiSpeechClient,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val _uiState = MutableStateFlow<MlKitModelUiState>(MlKitModelUiState.Checking)
    val uiState: StateFlow<MlKitModelUiState> = _uiState.asStateFlow()

    private val jobLock = Any()
    private var statusJob: Job? = null
    private var downloadJob: Job? = null

    fun refresh(force: Boolean = false) {
        synchronized(jobLock) {
            if (!force && (downloadJob?.isActive == true || statusJob?.isActive == true)) {
                return
            }
            if (force) {
                downloadJob?.cancel()
                downloadJob = null
            }
            statusJob?.cancel()
            statusJob = scope.launch(ioDispatcher) {
                _uiState.value = MlKitModelUiState.Checking
                try {
                    when (mlKitSpeechClient.checkStatus()) {
                        MlKitModelStatus.AVAILABLE -> {
                            _uiState.value = MlKitModelUiState.Available
                        }
                        MlKitModelStatus.DOWNLOADABLE -> {
                            _uiState.value = MlKitModelUiState.Downloadable
                        }
                        MlKitModelStatus.DOWNLOADING -> {
                            ensureActive()
                            startDownloadCollection(callerContext = coroutineContext)
                        }
                        MlKitModelStatus.UNAVAILABLE -> {
                            _uiState.value = MlKitModelUiState.Unavailable
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _uiState.value = MlKitModelUiState.Error(
                        e.localizedMessage ?: "Status konnte nicht geprüft werden"
                    )
                }
            }
        }
    }

    fun download() {
        synchronized(jobLock) {
            if (downloadJob?.isActive == true) {
                return
            }
            statusJob?.cancel()
            statusJob = null
            startDownloadCollection()
        }
    }

    private fun startDownloadCollection(callerContext: CoroutineContext? = null) {
        synchronized(jobLock) {
            if (callerContext != null && !callerContext.isActive) {
                return
            }
            if (downloadJob?.isActive == true) {
                return
            }
            downloadJob = scope.launch(ioDispatcher) {
                var totalBytes = 0L
                _uiState.value = MlKitModelUiState.Downloading()
                try {
                    mlKitSpeechClient.downloadModel().collect { event ->
                        when (event) {
                            is MlKitDownloadEvent.Started -> {
                                totalBytes = event.bytesToDownload
                                _uiState.value = MlKitModelUiState.Downloading(
                                    bytesDownloaded = 0L,
                                    totalBytes = totalBytes
                                )
                            }
                            is MlKitDownloadEvent.Progress -> {
                                _uiState.value = MlKitModelUiState.Downloading(
                                    bytesDownloaded = event.totalBytesDownloaded,
                                    totalBytes = totalBytes
                                )
                            }
                            MlKitDownloadEvent.Completed -> {
                                _uiState.value = MlKitModelUiState.Available
                            }
                            is MlKitDownloadEvent.Failed -> {
                                _uiState.value = MlKitModelUiState.Error(event.message)
                            }
                        }
                    }
                    // If the download flow ends without a terminal Completed/Failed event,
                    // re-query AICore status so the UI never stays stuck in Downloading.
                    if (_uiState.value is MlKitModelUiState.Downloading) {
                        _uiState.value = when (mlKitSpeechClient.checkStatus()) {
                            MlKitModelStatus.AVAILABLE -> MlKitModelUiState.Available
                            MlKitModelStatus.DOWNLOADABLE -> MlKitModelUiState.Downloadable
                            MlKitModelStatus.DOWNLOADING -> MlKitModelUiState.Downloading()
                            MlKitModelStatus.UNAVAILABLE -> MlKitModelUiState.Unavailable
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _uiState.value = MlKitModelUiState.Error(
                        e.localizedMessage ?: "Download fehlgeschlagen"
                    )
                }
            }
        }
    }

    fun close() {
        synchronized(jobLock) {
            statusJob?.cancel()
            statusJob = null
            downloadJob?.cancel()
            downloadJob = null
        }
        mlKitSpeechClient.close()
    }
}

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val applicationContext: Context,
    mlKitSpeechClient: MlKitGenAiSpeechClient = DefaultMlKitGenAiSpeechClient()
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
    val isQuickSettingsTileAdded: StateFlow<Boolean> = settingsRepository.isQuickSettingsTileAdded

    private val mlKitModelController = MlKitModelStateController(
        scope = viewModelScope,
        mlKitSpeechClient = mlKitSpeechClient
    )
    val mlKitModelUiState: StateFlow<MlKitModelUiState> = mlKitModelController.uiState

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

    fun refreshMlKitModelStatus(force: Boolean = false) {
        mlKitModelController.refresh(force = force)
    }

    fun downloadMlKitModel() {
        mlKitModelController.download()
    }

    override fun onCleared() {
        mlKitModelController.close()
        super.onCleared()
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

    fun setQuickSettingsTileAdded(added: Boolean) {
        settingsRepository.setQuickSettingsTileAdded(added)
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
