package com.example.voicejournal

import android.speech.SpeechRecognizer
import com.example.voicejournal.data.Category
import com.example.voicejournal.data.EntryWithCategories
import com.example.voicejournal.data.FilePendingSpeechQueueStore
import com.example.voicejournal.data.JournalConstants
import com.example.voicejournal.data.JournalEntry
import com.example.voicejournal.data.WavAudioCodec
import com.example.voicejournal.util.CloudSpeechTranscriber
import com.example.voicejournal.util.GoogleCloudSpeechResult
import com.example.voicejournal.util.HttpGoogleCloudSpeechClient
import com.example.voicejournal.worker.PendingSpeechEntrySink
import com.example.voicejournal.worker.PendingSpeechProcessor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.UUID

class PendingSpeechQueueTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeEntrySink(
        initialCategories: List<Category>,
        initialEntries: List<EntryWithCategories> = emptyList(),
        private val seedDefaultCategoriesOnEnsure: Boolean = false
    ) : PendingSpeechEntrySink {
        private val categories = initialCategories.toMutableList()
        private val existingById = initialEntries.associateBy { it.entry.id }.toMutableMap()
        val insertedEntries = mutableListOf<Pair<JournalEntry, List<Category>>>()
        val updatedEntries = mutableListOf<Pair<JournalEntry, List<Category>>>()
        val notifiedEntryIds = mutableListOf<UUID>()
        var seedCallCount: Int = 0
            private set

        override suspend fun ensureDefaultCategoriesSeeded() {
            seedCallCount++
            if (seedDefaultCategoriesOnEnsure && categories.isEmpty()) {
                JournalConstants.DEFAULT_CATEGORIES.forEachIndexed { index, defaultCategory ->
                    categories.add(defaultCategory.copy(id = index + 1))
                }
            }
        }

        override suspend fun getRealCategoriesList(): List<Category> = categories.toList()

        override suspend fun getEntryById(entryId: UUID): EntryWithCategories? = existingById[entryId]

        override suspend fun insert(entry: JournalEntry, categories: List<Category>): List<Category> {
            insertedEntries.add(entry to categories)
            existingById[entry.id] = EntryWithCategories(entry, categories)
            return categories
        }

        override suspend fun update(entry: JournalEntry, categories: List<Category>) {
            updatedEntries.add(entry to categories)
            existingById[entry.id] = EntryWithCategories(entry, categories)
        }

        override fun notifyEntryCreated(entryId: UUID) {
            notifiedEntryIds.add(entryId)
        }
    }

    private class ScriptedTranscriber(
        private val responses: ArrayDeque<GoogleCloudSpeechResult>
    ) : CloudSpeechTranscriber {
        class Call(
            val pcmAudio: ByteArray,
            val sampleRateHertz: Int,
            val languageCode: String,
            val apiKey: String
        )

        val calls = mutableListOf<Call>()

        override suspend fun transcribe(
            pcmAudio: ByteArray,
            sampleRateHertz: Int,
            languageCode: String,
            apiKey: String
        ): GoogleCloudSpeechResult {
            calls.add(Call(pcmAudio.copyOf(), sampleRateHertz, languageCode, apiKey))
            return responses.removeFirst()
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

    @Test
    fun wavAudioCodec_encodesStandardWavHeaderAndExtractsExactPcmBytes() {
        val pcm = byteArrayOf(0x01, 0x02, 0x7F, -0x80, 0x10, 0x20, 0x30, 0x40)

        val wav = WavAudioCodec.encodePcm16MonoToWav(pcm, sampleRateHertz = 16_000)

        assertEquals(44 + pcm.size, wav.size)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
        assertEquals("data", String(wav, 36, 4, Charsets.US_ASCII))

        val extracted = WavAudioCodec.extractPcmFromWavOrRaw(wav)
        assertArrayEquals(pcm, extracted)

        // Non-WAV raw PCM passes through untouched
        assertArrayEquals(pcm, WavAudioCodec.extractPcmFromWavOrRaw(pcm))
    }

    @Test
    fun filePendingSpeechQueueStore_persistsSortsCleansOrphansAndUpdatesAttempts() = runBlocking {
        val dir = tempFolder.newFolder("pending_queue")
        val store = FilePendingSpeechQueueStore(dir)

        val second = store.enqueue(
            pcmAudio = byteArrayOf(3, 4, 5, 6),
            sampleRateHertz = 16_000,
            languageCode = "de-DE",
            recordedAtMillis = 2_000L,
            zoneId = "Europe/Berlin",
            targetCategoryId = 2
        )
        val first = store.enqueue(
            pcmAudio = byteArrayOf(1, 2),
            sampleRateHertz = 16_000,
            languageCode = "en-US",
            recordedAtMillis = 1_000L,
            zoneId = "America/New_York"
        )

        assertEquals(2, store.pendingCount.value)
        assertEquals(listOf(first.id, second.id), store.listPending().map { it.id })
        assertArrayEquals(byteArrayOf(1, 2), store.readPcmAudio(first.id))
        assertArrayEquals(byteArrayOf(3, 4, 5, 6), store.readPcmAudio(second.id))

        // Write an orphaned .wav file without JSON metadata and reload in a fresh store instance
        val orphanWav = File(dir, "orphan-recording.wav").apply { writeBytes(byteArrayOf(9, 9, 9)) }
        store.recordAttemptFailure(first.id, "Socket timeout")

        val reloadedStore = FilePendingSpeechQueueStore(dir)
        val reloaded = reloadedStore.listPending()
        assertEquals(2, reloaded.size)
        assertEquals(1, reloaded.first().attemptCount)
        assertEquals("Socket timeout", reloaded.first().lastError)
        assertFalse(orphanWav.exists())

        reloadedStore.remove(first.id)
        assertEquals(1, reloadedStore.pendingCount.value)
        assertNull(reloadedStore.readPcmAudio(first.id))
        assertFalse(File(dir, "${first.id}.wav").exists())
        assertFalse(File(dir, "${first.id}.json").exists())
    }

    @Test(expected = IOException::class)
    fun filePendingSpeechQueueStore_enforcesMaxQueuedRecordingsQuota() = runBlocking {
        val dir = tempFolder.newFolder("quota_queue")
        val store = FilePendingSpeechQueueStore(dir, maxQueuedRecordings = 1)

        store.enqueue(
            pcmAudio = byteArrayOf(1, 2),
            sampleRateHertz = 16_000,
            languageCode = "de-DE",
            recordedAtMillis = 1_000L,
            zoneId = "UTC"
        )
        // Second enqueue must fail with IOException
        store.enqueue(
            pcmAudio = byteArrayOf(3, 4),
            sampleRateHertz = 16_000,
            languageCode = "de-DE",
            recordedAtMillis = 2_000L,
            zoneId = "UTC"
        )
        Unit
    }

    @Test
    fun httpGoogleCloudSpeechClient_parsesMultiResultTranscriptAndClassifiesHttpErrors() {
        val multiSegmentJson = """
            {
              "results": [
                { "alternatives": [ { "transcript": "  Kaufen Milch " } ] },
                { "alternatives": [ { "transcript": "und Haferflocken  " } ] }
              ]
            }
        """.trimIndent()
        assertEquals(
            "Kaufen Milch und Haferflocken",
            HttpGoogleCloudSpeechClient.parseTranscript(multiSegmentJson)
        )

        val timeoutErr = HttpGoogleCloudSpeechClient.classifyHttpError(408, "timeout")
        assertTrue(timeoutErr is GoogleCloudSpeechResult.RetryableError)
        assertEquals(
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
            (timeoutErr as GoogleCloudSpeechResult.RetryableError).errorCode
        )

        val serverErr = HttpGoogleCloudSpeechClient.classifyHttpError(503, "Service Unavailable")
        assertTrue(serverErr is GoogleCloudSpeechResult.RetryableError)
        assertEquals(
            SpeechRecognizer.ERROR_SERVER,
            (serverErr as GoogleCloudSpeechResult.RetryableError).errorCode
        )

        val rateLimitErr = HttpGoogleCloudSpeechClient.classifyHttpError(429, "Quota exceeded")
        assertTrue(rateLimitErr is GoogleCloudSpeechResult.RetryableError)

        val authErr = HttpGoogleCloudSpeechClient.classifyHttpError(403, "API key invalid")
        assertTrue(authErr is GoogleCloudSpeechResult.NonRetryableError)
        assertEquals(403, (authErr as GoogleCloudSpeechResult.NonRetryableError).httpCode)
    }

    @Test
    fun pendingSpeechProcessor_transcribesInOrderPreservesTimestampTimezoneAndCategorizes() = runBlocking {
        val dir = tempFolder.newFolder("processor_success")
        val queue = FilePendingSpeechQueueStore(dir)
        val sink = FakeEntrySink(initialCategories = emptyList(), seedDefaultCategoriesOnEnsure = true)

        val rec1 = queue.enqueue(
            pcmAudio = byteArrayOf(10, 20, 30, 40),
            sampleRateHertz = 16_000,
            languageCode = "de-DE",
            recordedAtMillis = 1_765_000_000_000L,
            zoneId = "Asia/Tokyo"
        )
        val rec2 = queue.enqueue(
            pcmAudio = byteArrayOf(50, 60, 70, 80),
            sampleRateHertz = 16_000,
            languageCode = "de-DE",
            recordedAtMillis = 1_765_000_060_000L,
            zoneId = "Europe/Berlin",
            targetCategoryId = 2 // todo fallback if no keyword spoken
        )

        val transcriber = ScriptedTranscriber(
            ArrayDeque(
                listOf(
                    GoogleCloudSpeechResult.Success("Einkaufen: Brot und Butter"),
                    GoogleCloudSpeechResult.Success("Zahnarzt anrufen")
                )
            )
        )
        val processor = PendingSpeechProcessor(
            queue = queue,
            transcriber = transcriber,
            entrySink = sink,
            apiKeyProvider = { "test-api-key" }
        )

        val summary = processor.processPendingQueue()

        assertEquals(2, summary.succeededCount)
        assertEquals(0, summary.remainingCount)
        assertFalse(summary.shouldRetry)
        assertEquals(0, queue.pendingCount.value)
        assertEquals(2, sink.insertedEntries.size)
        assertEquals(2, sink.seedCallCount)

        val (entry1, cats1) = sink.insertedEntries[0]
        assertEquals("Brot und Butter", entry1.content)
        assertEquals(rec1.recordedAtMillis, entry1.start_datetime)
        assertEquals("Asia/Tokyo", entry1.zoneId)
        assertEquals(listOf("kaufen"), cats1.map { it.category })

        val (entry2, cats2) = sink.insertedEntries[1]
        assertEquals("Zahnarzt anrufen", entry2.content)
        assertEquals(rec2.recordedAtMillis, entry2.start_datetime)
        assertEquals("Europe/Berlin", entry2.zoneId)
        assertEquals(listOf("todo"), cats2.map { it.category })

        assertEquals(listOf(entry1.id, entry2.id), sink.notifiedEntryIds)
        assertEquals(listOf("test-api-key", "test-api-key"), transcriber.calls.map { it.apiKey })
        assertArrayEquals(byteArrayOf(10, 20, 30, 40), transcriber.calls[0].pcmAudio)
        assertEquals(16_000, transcriber.calls[0].sampleRateHertz)
        assertEquals("de-DE", transcriber.calls[0].languageCode)
    }

    @Test
    fun pendingSpeechProcessor_appendsToSelectedEntryOrFallsBackToNewEntryIfDeleted() = runBlocking {
        val dir = tempFolder.newFolder("processor_append")
        val queue = FilePendingSpeechQueueStore(dir)
        val existingId = UUID.randomUUID()
        val existingEntry = EntryWithCategories(
            entry = JournalEntry(
                id = existingId,
                content = "Erste Zeile",
                start_datetime = 1_700_000_000_000L,
                zoneId = "Europe/Berlin"
            ),
            categories = listOf(sampleCategories[0])
        )
        val deletedTargetId = UUID.randomUUID()
        val deletedEntry = EntryWithCategories(
            entry = JournalEntry(
                id = deletedTargetId,
                content = "Gelöscht",
                start_datetime = 1_700_000_000_000L,
                deletedAt = 1_700_000_005_000L,
                zoneId = "Europe/Berlin"
            ),
            categories = listOf(sampleCategories[0])
        )
        val sink = FakeEntrySink(sampleCategories, listOf(existingEntry, deletedEntry))

        queue.enqueue(
            pcmAudio = byteArrayOf(1, 2),
            sampleRateHertz = 16_000,
            languageCode = "de-DE",
            recordedAtMillis = 1_700_000_010_000L,
            zoneId = "Europe/Berlin",
            appendToEntryId = existingId.toString()
        )
        queue.enqueue(
            pcmAudio = byteArrayOf(3, 4),
            sampleRateHertz = 16_000,
            languageCode = "de-DE",
            recordedAtMillis = 1_700_000_020_000L,
            zoneId = "Europe/Berlin",
            appendToEntryId = deletedTargetId.toString()
        )

        val transcriber = ScriptedTranscriber(
            ArrayDeque(
                listOf(
                    GoogleCloudSpeechResult.Success("Zweite Zeile"),
                    GoogleCloudSpeechResult.Success("Todo Rettungseintrag")
                )
            )
        )
        val processor = PendingSpeechProcessor(queue, transcriber, sink) { "key" }

        val summary = processor.processPendingQueue()

        assertEquals(2, summary.succeededCount)
        assertEquals(0, queue.pendingCount.value)
        assertEquals(1, sink.updatedEntries.size)
        assertEquals("Erste Zeile\nZweite Zeile", sink.updatedEntries.single().first.content)
        assertEquals(1, sink.insertedEntries.size)
        assertEquals("Rettungseintrag", sink.insertedEntries.single().first.content)
        assertEquals(listOf("todo"), sink.insertedEntries.single().second.map { it.category })
    }

    @Test
    fun pendingSpeechProcessor_stopsAndRetriesOnNetworkErrorAndPreservesAudioOnAuthError() = runBlocking {
        val dir = tempFolder.newFolder("processor_errors")
        val queue = FilePendingSpeechQueueStore(dir)
        val sink = FakeEntrySink(sampleCategories)

        val item1 = queue.enqueue(
            pcmAudio = byteArrayOf(1, 2),
            sampleRateHertz = 16_000,
            languageCode = "de-DE",
            recordedAtMillis = 1_000L,
            zoneId = "UTC"
        )
        queue.enqueue(
            pcmAudio = byteArrayOf(3, 4),
            sampleRateHertz = 16_000,
            languageCode = "de-DE",
            recordedAtMillis = 2_000L,
            zoneId = "UTC"
        )

        // First attempt: transient network error stops immediately and requests WorkManager retry
        val networkFailingTranscriber = ScriptedTranscriber(
            ArrayDeque(
                listOf(
                    GoogleCloudSpeechResult.RetryableError(
                        errorCode = SpeechRecognizer.ERROR_NETWORK,
                        reason = "UnknownHostException"
                    )
                )
            )
        )
        val networkSummary = PendingSpeechProcessor(queue, networkFailingTranscriber, sink) { "key" }
            .processPendingQueue()

        assertTrue(networkSummary.shouldRetry)
        assertEquals(2, networkSummary.remainingCount)
        assertEquals(1, networkFailingTranscriber.calls.size)
        assertEquals(1, queue.listPending().first { it.id == item1.id }.attemptCount)

        // Second attempt: HTTP 403 invalid key keeps both recordings intact without deleting audio
        val authFailingTranscriber = ScriptedTranscriber(
            ArrayDeque(
                listOf(
                    GoogleCloudSpeechResult.NonRetryableError(
                        errorCode = SpeechRecognizer.ERROR_NETWORK,
                        httpCode = 403,
                        reason = "HTTP 403"
                    )
                )
            )
        )
        val authSummary = PendingSpeechProcessor(queue, authFailingTranscriber, sink) { "bad-key" }
            .processPendingQueue()

        assertFalse(authSummary.shouldRetry)
        assertEquals(1, authSummary.nonRetryableFailureCount)
        assertEquals(2, authSummary.remainingCount)
        assertEquals(2, queue.pendingCount.value)
    }

    @Test
    fun pendingSpeechProcessor_discardsNoMatchAndSkipsWhenApiKeyMissing() = runBlocking {
        val dir = tempFolder.newFolder("processor_nomatch")
        val queue = FilePendingSpeechQueueStore(dir)
        val sink = FakeEntrySink(sampleCategories)

        queue.enqueue(
            pcmAudio = byteArrayOf(0, 0, 0, 0),
            sampleRateHertz = 16_000,
            languageCode = "de-DE",
            recordedAtMillis = 1_000L,
            zoneId = "UTC"
        )

        // Blank API key preserves queue without calling network
        val emptyKeyTranscriber = ScriptedTranscriber(ArrayDeque())
        val missingKeySummary = PendingSpeechProcessor(queue, emptyKeyTranscriber, sink) { "   " }
            .processPendingQueue()

        assertTrue(missingKeySummary.missingApiKey)
        assertFalse(missingKeySummary.shouldRetry)
        assertEquals(1, missingKeySummary.remainingCount)
        assertTrue(emptyKeyTranscriber.calls.isEmpty())

        // NoMatch cleans up silent audio from queue
        val noMatchTranscriber = ScriptedTranscriber(ArrayDeque(listOf(GoogleCloudSpeechResult.NoMatch)))
        val noMatchSummary = PendingSpeechProcessor(queue, noMatchTranscriber, sink) { "valid-key" }
            .processPendingQueue()

        assertEquals(0, noMatchSummary.succeededCount)
        assertEquals(1, noMatchSummary.discardedEmptyCount)
        assertEquals(0, noMatchSummary.remainingCount)
        assertFalse(noMatchSummary.shouldRetry)
    }
}
