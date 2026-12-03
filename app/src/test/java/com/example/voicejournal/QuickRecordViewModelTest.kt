package com.example.voicejournal

import android.speech.SpeechRecognizer
import com.example.voicejournal.data.Category
import com.example.voicejournal.data.FilePendingSpeechQueueStore
import com.example.voicejournal.data.JournalConstants
import com.example.voicejournal.data.JournalEntry
import com.example.voicejournal.data.PendingSpeechQueue
import com.example.voicejournal.data.SpeechService
import com.example.voicejournal.util.CapturedCloudAudio
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.ZoneId
import java.util.UUID

class QuickRecordViewModelTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeQuickRecordEntryStore(
        initialCategories: List<Category>,
        private val seedDefaultCategoriesOnEnsure: Boolean = false,
        private val failInsert: Boolean = false,
        private val insertStarted: CompletableDeferred<Unit>? = null,
        private val insertGate: CompletableDeferred<Unit>? = null
    ) : QuickRecordEntryStore {
        private val categories = initialCategories.toMutableList()
        var seedCallCount: Int = 0
            private set
        val insertedEntries = mutableListOf<Pair<JournalEntry, List<Category>>>()
        val notifiedEntryIds = mutableListOf<UUID>()

        override suspend fun ensureDefaultCategoriesSeeded() {
            seedCallCount++
            if (seedDefaultCategoriesOnEnsure && categories.isEmpty()) {
                JournalConstants.DEFAULT_CATEGORIES.forEachIndexed { index, defaultCategory ->
                    categories.add(defaultCategory.copy(id = index + 1))
                }
            }
        }

        override suspend fun getRealCategoriesList(): List<Category> = categories.toList()

        override suspend fun insert(entry: JournalEntry, categories: List<Category>): List<Category> {
            insertStarted?.complete(Unit)
            insertGate?.await()
            if (failInsert) {
                throw IllegalStateException("Disk full")
            }
            insertedEntries.add(entry to categories)
            return categories
        }

        override fun notifyEntryCreated(entryId: UUID) {
            notifiedEntryIds.add(entryId)
        }
    }

    private val sampleCategories = listOf(
        Category(id = 1, category = "journal", aliases = "journal,tagebuch", orderIndex = 0),
        Category(id = 2, category = "todo", aliases = "todo,to-do", orderIndex = 1),
        Category(id = 3, category = "kaufen", aliases = "einkaufen", orderIndex = 2),
        Category(
            id = JournalConstants.CATEGORY_DELETED_ID,
            category = JournalConstants.CATEGORY_DELETED_NAME,
            aliases = "",
            orderIndex = Int.MAX_VALUE
        )
    )

    private fun createViewModel(
        store: FakeQuickRecordEntryStore,
        pendingSpeechQueue: PendingSpeechQueue? = null,
        scheduleRetryWork: () -> Unit = {}
    ): QuickRecordViewModel {
        return QuickRecordViewModel(
            entryStore = store,
            speechConfigProvider = {
                QuickRecordSpeechConfig(
                    service = SpeechService.ANDROID,
                    apiKey = "",
                    maxRecordingTimeSeconds = 15,
                    silenceThreshold = 500,
                    silenceTimeRequired = 2000
                )
            },
            pendingSpeechQueue = pendingSpeechQueue,
            scheduleRetryWork = scheduleRetryWork
        )
    }

    @Test
    fun persistRecognizedText_matchesAliasStripsTriggerSavesEntryAndNotifiesMain() = runBlocking {
        val store = FakeQuickRecordEntryStore(sampleCategories)
        val viewModel = createViewModel(store)
        val zone = ZoneId.of("Europe/Berlin")
        val timestamp = 1_765_000_000_000L

        val result = viewModel.persistRecognizedText(
            recognizedText = "Einkaufen: Hafermilch und Äpfel",
            zoneId = zone,
            nowMillis = timestamp
        )

        assertTrue(result is QuickRecordUiState.Saved)
        val saved = result as QuickRecordUiState.Saved
        assertEquals("kaufen", saved.categoryName)
        assertEquals("Hafermilch und Äpfel", saved.previewText)
        assertEquals(saved, viewModel.uiState.value)

        assertEquals(1, store.insertedEntries.size)
        val (entry, entryCategories) = store.insertedEntries.single()
        assertEquals("Hafermilch und Äpfel", entry.content)
        assertEquals(timestamp, entry.start_datetime)
        assertEquals("Europe/Berlin", entry.zoneId)
        assertEquals(listOf("kaufen"), entryCategories.map { it.category })
        assertEquals(listOf(entry.id), store.notifiedEntryIds)
    }

    @Test
    fun persistRecognizedText_defaultsToFirstRealCategoryAndIgnoresDeletedCategory() = runBlocking {
        val store = FakeQuickRecordEntryStore(sampleCategories)
        val viewModel = createViewModel(store)

        val result = viewModel.persistRecognizedText(
            recognizedText = "Gelöscht ist nur normaler Text",
            zoneId = ZoneId.of("UTC"),
            nowMillis = 123456L
        )

        assertTrue(result is QuickRecordUiState.Saved)
        val saved = result as QuickRecordUiState.Saved
        assertEquals("journal", saved.categoryName)
        assertEquals("Gelöscht ist nur normaler Text", saved.previewText)
        assertFalse(JournalConstants.isVirtualDeletedCategory(store.insertedEntries.single().second.single()))
    }

    @Test
    fun persistRecognizedText_returnsEmptyContentErrorWhenOnlyCategoryTriggerSpoken() = runBlocking {
        val store = FakeQuickRecordEntryStore(sampleCategories)
        val viewModel = createViewModel(store)

        val result = viewModel.persistRecognizedText(recognizedText = "todo")

        assertTrue(result is QuickRecordUiState.Error)
        assertTrue((result as QuickRecordUiState.Error).isEmptyContent)
        assertTrue(store.insertedEntries.isEmpty())
        assertTrue(store.notifiedEntryIds.isEmpty())
    }

    @Test
    fun persistRecognizedText_transitionsToErrorWhenInsertFails() = runBlocking {
        val store = FakeQuickRecordEntryStore(sampleCategories, failInsert = true)
        val viewModel = createViewModel(store)

        val result = viewModel.persistRecognizedText(recognizedText = "Neuer Gedanke")

        assertTrue(result is QuickRecordUiState.Error)
        assertEquals("Disk full", (result as QuickRecordUiState.Error).message)
        assertTrue(store.notifiedEntryIds.isEmpty())
    }

    @Test
    fun stateTransitions_handleListeningStopPermissionAndErrorsCleanly() {
        val store = FakeQuickRecordEntryStore(sampleCategories)
        val viewModel = createViewModel(store)

        assertEquals(QuickRecordUiState.Listening, viewModel.uiState.value)

        viewModel.onRecordingStoppedAwaitingResult()
        assertEquals(QuickRecordUiState.Processing, viewModel.uiState.value)

        viewModel.onRecognitionError("No speech input")
        assertEquals(QuickRecordUiState.Error(message = "No speech input"), viewModel.uiState.value)

        // Stopping while already in Error should not overwrite the error state
        viewModel.onRecordingStoppedAwaitingResult()
        assertEquals(QuickRecordUiState.Error(message = "No speech input"), viewModel.uiState.value)

        viewModel.onPermissionRequired()
        assertEquals(QuickRecordUiState.PermissionRequired, viewModel.uiState.value)

        viewModel.onStartListening()
        assertEquals(QuickRecordUiState.Listening, viewModel.uiState.value)
    }

    @Test
    fun isPersisting_isTrueWhileSavingAndResetsOnCompletionAndFailure() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val store = FakeQuickRecordEntryStore(
            initialCategories = sampleCategories,
            insertStarted = started,
            insertGate = gate
        )
        val viewModel = createViewModel(store)

        assertFalse(viewModel.isPersisting)

        val saveDeferred = async {
            viewModel.persistRecognizedText(recognizedText = "Kurzer Test")
        }
        started.await()
        assertTrue(viewModel.isPersisting)
        assertEquals(QuickRecordUiState.Processing, viewModel.uiState.value)

        gate.complete(Unit)
        val result = saveDeferred.await()
        assertTrue(result is QuickRecordUiState.Saved)
        assertFalse(viewModel.isPersisting)

        val failingStore = FakeQuickRecordEntryStore(sampleCategories, failInsert = true)
        val failingViewModel = createViewModel(failingStore)
        val failureResult = failingViewModel.persistRecognizedText(recognizedText = "Fehlschlag")
        assertTrue(failureResult is QuickRecordUiState.Error)
        assertFalse(failingViewModel.isPersisting)
    }

    @Test
    fun persistRecognizedText_seedsDefaultCategoriesBeforeParsingOnColdStart() = runBlocking {
        val coldStartStore = FakeQuickRecordEntryStore(
            initialCategories = emptyList(),
            seedDefaultCategoriesOnEnsure = true
        )
        val viewModel = createViewModel(coldStartStore)

        val result = viewModel.persistRecognizedText(
            recognizedText = "Tagebuch Heute war ein guter Tag",
            zoneId = ZoneId.of("Europe/Berlin"),
            nowMillis = 1_765_000_000_000L
        )

        assertEquals(1, coldStartStore.seedCallCount)
        assertTrue(result is QuickRecordUiState.Saved)
        val saved = result as QuickRecordUiState.Saved
        assertEquals("journal", saved.categoryName)
        assertEquals("Heute war ein guter Tag", saved.previewText)
        val persistedCategory = coldStartStore.insertedEntries.single().second.single()
        assertEquals("journal,tagebuch", persistedCategory.aliases)
    }

    @Test
    fun persistOfflineAudio_queuesWavSchedulesRetryWorkerAndTransitionsToQueuedOffline() = runBlocking {
        val store = FakeQuickRecordEntryStore(sampleCategories)
        val queue = FilePendingSpeechQueueStore(tempFolder.newFolder("qr_offline"))
        var retryScheduledCount = 0
        val viewModel = createViewModel(
            store = store,
            pendingSpeechQueue = queue,
            scheduleRetryWork = { retryScheduledCount++ }
        )

        val captured = CapturedCloudAudio(
            pcmData = byteArrayOf(1, 2, 3, 4, 5, 6),
            sampleRateHertz = 16_000,
            languageCode = "de-DE",
            recordedAtMillis = 1_765_000_123_000L,
            zoneId = "Europe/Berlin",
            errorCode = SpeechRecognizer.ERROR_NETWORK,
            errorReason = "UnknownHostException"
        )

        val result = viewModel.persistOfflineAudio(captured)

        assertEquals(QuickRecordUiState.QueuedOffline, result)
        assertEquals(QuickRecordUiState.QueuedOffline, viewModel.uiState.value)
        assertFalse(viewModel.isPersisting)
        assertEquals(1, retryScheduledCount)
        assertEquals(1, queue.pendingCount.value)

        val queuedItem = queue.listPending().single()
        assertEquals(captured.recordedAtMillis, queuedItem.recordedAtMillis)
        assertEquals("Europe/Berlin", queuedItem.zoneId)
        assertEquals("de-DE", queuedItem.languageCode)
        assertEquals("UnknownHostException", queuedItem.lastError)
    }

    @Test
    fun persistOfflineAudio_fallsBackToErrorWhenQueueUnavailable() = runBlocking {
        val store = FakeQuickRecordEntryStore(sampleCategories)
        val viewModel = createViewModel(store = store, pendingSpeechQueue = null)

        val captured = CapturedCloudAudio(
            pcmData = byteArrayOf(1, 2),
            sampleRateHertz = 16_000,
            languageCode = "de-DE",
            recordedAtMillis = 1_000L,
            zoneId = "UTC",
            errorCode = SpeechRecognizer.ERROR_NETWORK,
            errorReason = "Offline"
        )

        val result = viewModel.persistOfflineAudio(captured)

        assertTrue(result is QuickRecordUiState.Error)
        assertEquals("Network error or invalid API key", (result as QuickRecordUiState.Error).message)
    }
}
