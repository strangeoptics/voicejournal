package com.example.voicejournal

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.voicejournal.data.Category
import com.example.voicejournal.data.JournalEntry
import com.example.voicejournal.data.JournalRepository
import com.example.voicejournal.data.PendingSpeechQueue
import com.example.voicejournal.data.SettingsRepository
import com.example.voicejournal.data.SpeechService
import com.example.voicejournal.di.Injector
import com.example.voicejournal.util.CapturedCloudAudio
import com.example.voicejournal.util.SpeechRecognitionManager
import com.example.voicejournal.util.VoiceCategoryParser
import com.example.voicejournal.worker.PendingSpeechRetryWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

sealed interface QuickRecordUiState {
    data object PermissionRequired : QuickRecordUiState
    data object Listening : QuickRecordUiState
    data object Processing : QuickRecordUiState
    data class Saved(
        val categoryName: String,
        val previewText: String
    ) : QuickRecordUiState

    data object QueuedOffline : QuickRecordUiState

    data class Error(
        val message: String? = null,
        val isEmptyContent: Boolean = false
    ) : QuickRecordUiState
}

data class QuickRecordSpeechConfig(
    val service: SpeechService,
    val apiKey: String,
    val maxRecordingTimeSeconds: Int,
    val silenceThreshold: Int,
    val silenceTimeRequired: Int
)

internal interface QuickRecordEntryStore {
    suspend fun ensureDefaultCategoriesSeeded()
    suspend fun getRealCategoriesList(): List<Category>
    suspend fun insert(entry: JournalEntry, categories: List<Category>): List<Category>
    fun notifyEntryCreated(entryId: UUID)
}

internal class RepositoryQuickRecordEntryStore(
    private val repository: JournalRepository,
    private val settingsRepository: SettingsRepository
) : QuickRecordEntryStore {
    override suspend fun ensureDefaultCategoriesSeeded() {
        repository.ensureDefaultCategoriesSeeded(
            areDefaultCategoriesAdded = { settingsRepository.areDefaultCategoriesAdded() },
            markDefaultCategoriesAdded = { settingsRepository.markDefaultCategoriesAdded() }
        )
    }

    override suspend fun getRealCategoriesList(): List<Category> =
        repository.getRealCategoriesList()

    override suspend fun insert(entry: JournalEntry, categories: List<Category>): List<Category> =
        repository.insert(entry, categories)

    override fun notifyEntryCreated(entryId: UUID) {
        repository.notifyEntryCreated(entryId)
    }
}

class QuickRecordViewModel internal constructor(
    private val entryStore: QuickRecordEntryStore,
    private val speechConfigProvider: () -> QuickRecordSpeechConfig,
    private val pendingSpeechQueue: PendingSpeechQueue? = null,
    private val scheduleRetryWork: () -> Unit = {},
    private val resolveSpeechErrorMessage: (Int) -> String = SpeechRecognitionManager::errorMessageForCode
) : ViewModel() {

    constructor(
        repository: JournalRepository,
        settingsRepository: SettingsRepository,
        pendingSpeechQueue: PendingSpeechQueue? = null,
        scheduleRetryWork: () -> Unit = {},
        resolveSpeechErrorMessage: (Int) -> String = SpeechRecognitionManager::errorMessageForCode
    ) : this(
        entryStore = RepositoryQuickRecordEntryStore(repository, settingsRepository),
        speechConfigProvider = {
            QuickRecordSpeechConfig(
                service = settingsRepository.speechService.value,
                apiKey = settingsRepository.googleCloudApiKey.value,
                maxRecordingTimeSeconds = settingsRepository.maxRecordingTime.value,
                silenceThreshold = settingsRepository.silenceThreshold.value,
                silenceTimeRequired = settingsRepository.silenceTimeRequired.value
            )
        },
        pendingSpeechQueue = pendingSpeechQueue,
        scheduleRetryWork = scheduleRetryWork,
        resolveSpeechErrorMessage = resolveSpeechErrorMessage
    )

    private val activePersistenceCount = AtomicInteger(0)
    val isPersisting: Boolean
        get() = activePersistenceCount.get() > 0

    private val _uiState = MutableStateFlow<QuickRecordUiState>(QuickRecordUiState.Listening)
    val uiState: StateFlow<QuickRecordUiState> = _uiState.asStateFlow()

    fun currentSpeechConfig(): QuickRecordSpeechConfig = speechConfigProvider()

    fun onPermissionRequired() {
        _uiState.value = QuickRecordUiState.PermissionRequired
    }

    fun onStartListening() {
        _uiState.value = QuickRecordUiState.Listening
    }

    fun onRecordingStoppedAwaitingResult() {
        if (_uiState.value is QuickRecordUiState.Listening) {
            _uiState.value = QuickRecordUiState.Processing
        }
    }

    fun onRecognitionError(message: String) {
        _uiState.value = QuickRecordUiState.Error(message = message)
    }

    fun saveRecognizedText(
        recognizedText: String,
        zoneId: ZoneId = ZoneId.systemDefault(),
        nowMillis: Long = System.currentTimeMillis()
    ) {
        viewModelScope.launch {
            persistRecognizedText(
                recognizedText = recognizedText,
                zoneId = zoneId,
                nowMillis = nowMillis
            )
        }
    }

    fun queueAudioForRetry(capturedAudio: CapturedCloudAudio) {
        viewModelScope.launch {
            persistOfflineAudio(capturedAudio)
        }
    }

    internal suspend fun persistOfflineAudio(
        capturedAudio: CapturedCloudAudio
    ): QuickRecordUiState {
        val queue = pendingSpeechQueue ?: run {
            val errorState = QuickRecordUiState.Error(
                message = resolveSpeechErrorMessage(capturedAudio.errorCode)
            )
            _uiState.value = errorState
            return errorState
        }

        activePersistenceCount.incrementAndGet()
        _uiState.value = QuickRecordUiState.Processing
        return try {
            val resultState = withContext(NonCancellable) {
                queue.enqueue(
                    pcmAudio = capturedAudio.pcmData,
                    sampleRateHertz = capturedAudio.sampleRateHertz,
                    languageCode = capturedAudio.languageCode,
                    recordedAtMillis = capturedAudio.recordedAtMillis,
                    zoneId = capturedAudio.zoneId,
                    targetCategoryId = null,
                    appendToEntryId = null,
                    lastError = capturedAudio.errorReason
                )
                scheduleRetryWork()
                QuickRecordUiState.QueuedOffline
            }
            _uiState.value = resultState
            resultState
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val errorState = QuickRecordUiState.Error(
                message = e.localizedMessage
                    ?: resolveSpeechErrorMessage(capturedAudio.errorCode)
            )
            _uiState.value = errorState
            errorState
        } finally {
            activePersistenceCount.decrementAndGet()
        }
    }

    internal suspend fun persistRecognizedText(
        recognizedText: String,
        zoneId: ZoneId = ZoneId.systemDefault(),
        nowMillis: Long = System.currentTimeMillis()
    ): QuickRecordUiState {
        activePersistenceCount.incrementAndGet()
        _uiState.value = QuickRecordUiState.Processing
        return try {
            val resultState = withContext(NonCancellable) {
                entryStore.ensureDefaultCategoriesSeeded()
                val categories = entryStore.getRealCategoriesList()
                val (targetCategory, contentToAdd) = VoiceCategoryParser.parseRecognizedTextForCategory(
                    text = recognizedText,
                    categories = categories,
                    currentCategoryId = null
                )

                if (contentToAdd.isBlank()) {
                    QuickRecordUiState.Error(isEmptyContent = true)
                } else {
                    val entry = JournalEntry(
                        content = contentToAdd,
                        start_datetime = nowMillis,
                        zoneId = zoneId.id
                    )
                    val persistedCategories = entryStore.insert(entry, listOf(targetCategory))
                    entryStore.notifyEntryCreated(entry.id)
                    val persistedCategoryName = persistedCategories.firstOrNull()?.category
                        ?: targetCategory.category
                    QuickRecordUiState.Saved(
                        categoryName = persistedCategoryName,
                        previewText = contentToAdd
                    )
                }
            }
            _uiState.value = resultState
            resultState
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val errorState = QuickRecordUiState.Error(message = e.localizedMessage)
            _uiState.value = errorState
            errorState
        } finally {
            activePersistenceCount.decrementAndGet()
        }
    }
}

class QuickRecordViewModelFactory(private val context: Context) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(QuickRecordViewModel::class.java)) {
            val appContext = context.applicationContext
            @Suppress("UNCHECKED_CAST")
            return QuickRecordViewModel(
                repository = Injector.provideJournalRepository(appContext),
                settingsRepository = Injector.provideSettingsRepository(appContext),
                pendingSpeechQueue = Injector.providePendingSpeechQueue(appContext),
                scheduleRetryWork = { PendingSpeechRetryWorker.enqueue(appContext) },
                resolveSpeechErrorMessage = { code ->
                    SpeechRecognitionManager.errorMessageForCode(appContext, code)
                }
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
