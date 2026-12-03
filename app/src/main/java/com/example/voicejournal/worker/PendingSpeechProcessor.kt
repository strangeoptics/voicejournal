package com.example.voicejournal.worker

import com.example.voicejournal.data.Category
import com.example.voicejournal.data.EntryWithCategories
import com.example.voicejournal.data.JournalEntry
import com.example.voicejournal.data.JournalRepository
import com.example.voicejournal.data.PendingSpeechQueue
import com.example.voicejournal.data.SettingsRepository
import com.example.voicejournal.util.CloudSpeechTranscriber
import com.example.voicejournal.util.GoogleCloudSpeechResult
import com.example.voicejournal.util.TimeZoneUtils
import com.example.voicejournal.util.VoiceCategoryParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID

data class QueueProcessSummary(
    val succeededCount: Int,
    val discardedEmptyCount: Int,
    val remainingCount: Int,
    val shouldRetry: Boolean,
    val missingApiKey: Boolean = false,
    val nonRetryableFailureCount: Int = 0
)

interface PendingSpeechEntrySink {
    suspend fun ensureDefaultCategoriesSeeded()
    suspend fun getRealCategoriesList(): List<Category>
    suspend fun getEntryById(entryId: UUID): EntryWithCategories?
    suspend fun insert(entry: JournalEntry, categories: List<Category>): List<Category>
    suspend fun update(entry: JournalEntry, categories: List<Category>)
    fun notifyEntryCreated(entryId: UUID)
}

class RepositoryPendingSpeechEntrySink(
    private val repository: JournalRepository,
    private val settingsRepository: SettingsRepository
) : PendingSpeechEntrySink {
    override suspend fun ensureDefaultCategoriesSeeded() {
        repository.ensureDefaultCategoriesSeeded(
            areDefaultCategoriesAdded = { settingsRepository.areDefaultCategoriesAdded() },
            markDefaultCategoriesAdded = { settingsRepository.markDefaultCategoriesAdded() }
        )
    }

    override suspend fun getRealCategoriesList(): List<Category> =
        repository.getRealCategoriesList()

    override suspend fun getEntryById(entryId: UUID): EntryWithCategories? =
        repository.getEntryById(entryId)

    override suspend fun insert(entry: JournalEntry, categories: List<Category>): List<Category> =
        repository.insert(entry, categories)

    override suspend fun update(entry: JournalEntry, categories: List<Category>) {
        repository.update(entry, categories)
    }

    override fun notifyEntryCreated(entryId: UUID) {
        repository.notifyEntryCreated(entryId)
    }
}

/**
 * Drains queued offline Google Cloud Speech recordings in chronological order, transcribing each
 * cached WAV recording and persisting the resulting [JournalEntry] with its original recording
 * timestamp and IANA timezone.
 */
class PendingSpeechProcessor(
    private val queue: PendingSpeechQueue,
    private val transcriber: CloudSpeechTranscriber,
    private val entrySink: PendingSpeechEntrySink,
    private val apiKeyProvider: () -> String
) {
    private val processingMutex = Mutex()

    suspend fun processPendingQueue(): QueueProcessSummary = processingMutex.withLock {
        val pending = queue.listPending()
        if (pending.isEmpty()) {
            return@withLock QueueProcessSummary(
                succeededCount = 0,
                discardedEmptyCount = 0,
                remainingCount = 0,
                shouldRetry = false
            )
        }

        val apiKey = apiKeyProvider().trim()
        if (apiKey.isEmpty()) {
            return@withLock QueueProcessSummary(
                succeededCount = 0,
                discardedEmptyCount = 0,
                remainingCount = pending.size,
                shouldRetry = false,
                missingApiKey = true
            )
        }

        var succeededCount = 0
        var discardedEmptyCount = 0
        var nonRetryableFailureCount = 0
        var shouldRetry = false

        for (item in pending) {
            val pcmAudio = queue.readPcmAudio(item.id)
            if (pcmAudio == null || pcmAudio.isEmpty()) {
                queue.remove(item.id)
                discardedEmptyCount++
                continue
            }

            when (
                val result = transcriber.transcribe(
                    pcmAudio = pcmAudio,
                    sampleRateHertz = item.sampleRateHertz,
                    languageCode = item.languageCode,
                    apiKey = apiKey
                )
            ) {
                is GoogleCloudSpeechResult.Success -> {
                    val saved = persistTranscript(item.id, item.recordedAtMillis, item.zoneId, item.targetCategoryId, item.appendToEntryId, result.transcript)
                    if (saved) {
                        succeededCount++
                    } else {
                        discardedEmptyCount++
                    }
                }
                GoogleCloudSpeechResult.NoMatch -> {
                    queue.remove(item.id)
                    discardedEmptyCount++
                }
                is GoogleCloudSpeechResult.RetryableError -> {
                    queue.recordAttemptFailure(item.id, result.reason)
                    shouldRetry = true
                    // Network/server is currently unavailable; stop here and let WorkManager retry
                    // once connectivity stabilizes instead of hammering the endpoint.
                    break
                }
                is GoogleCloudSpeechResult.NonRetryableError -> {
                    // Keep the audio recording on disk (zero data loss) so the user can fix an
                    // invalid/expired API key and retry without losing their dictation.
                    queue.recordAttemptFailure(item.id, result.reason)
                    nonRetryableFailureCount++
                    if (result.httpCode in setOf(400, 401, 403)) {
                        break
                    }
                }
            }
        }

        val remainingCount = queue.listPending().size
        QueueProcessSummary(
            succeededCount = succeededCount,
            discardedEmptyCount = discardedEmptyCount,
            remainingCount = remainingCount,
            shouldRetry = shouldRetry,
            nonRetryableFailureCount = nonRetryableFailureCount
        )
    }

    private suspend fun persistTranscript(
        recordingId: String,
        recordedAtMillis: Long,
        zoneId: String,
        targetCategoryId: Int?,
        appendToEntryId: String?,
        transcript: String
    ): Boolean {
        return try {
            withContext(NonCancellable) {
                entrySink.ensureDefaultCategoriesSeeded()

                val existingTarget = appendToEntryId?.let { idString ->
                    try {
                        entrySink.getEntryById(UUID.fromString(idString))
                    } catch (_: IllegalArgumentException) {
                        null
                    }
                }

                if (existingTarget != null && existingTarget.entry.deletedAt == null) {
                    val updatedEntry = existingTarget.entry.copy(
                        content = existingTarget.entry.content + "\n" + transcript
                    )
                    entrySink.update(updatedEntry, existingTarget.categories)
                    queue.remove(recordingId)
                    return@withContext true
                }

                val categories = entrySink.getRealCategoriesList()
                val (targetCategory, contentToAdd) = VoiceCategoryParser.parseRecognizedTextForCategory(
                    text = transcript,
                    categories = categories,
                    currentCategoryId = targetCategoryId
                )

                if (contentToAdd.isBlank()) {
                    queue.remove(recordingId)
                    return@withContext false
                }

                val safeZoneId = TimeZoneUtils.sanitizeZoneId(zoneId)
                val entry = JournalEntry(
                    content = contentToAdd,
                    start_datetime = recordedAtMillis,
                    zoneId = safeZoneId
                )
                entrySink.insert(entry, listOf(targetCategory))
                entrySink.notifyEntryCreated(entry.id)
                queue.remove(recordingId)
                true
            }
        } catch (e: CancellationException) {
            throw e
        }
    }
}
