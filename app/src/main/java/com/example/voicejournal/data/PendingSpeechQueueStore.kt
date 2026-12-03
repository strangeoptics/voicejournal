package com.example.voicejournal.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/**
 * Pure-Kotlin helper for wrapping 16-bit mono LINEAR16 PCM bytes in a standard RIFF/WAVE container
 * and extracting the raw PCM payload back out for Google Cloud Speech-to-Text upload.
 */
object WavAudioCodec {
    private const val WAV_HEADER_SIZE = 44
    private const val NUM_CHANNELS: Short = 1
    private const val BITS_PER_SAMPLE: Short = 16

    fun encodePcm16MonoToWav(
        pcmData: ByteArray,
        sampleRateHertz: Int = 16_000
    ): ByteArray {
        val safeSampleRate = sampleRateHertz.coerceAtLeast(8_000)
        val byteRate = safeSampleRate * NUM_CHANNELS * (BITS_PER_SAMPLE / 8)
        val blockAlign = (NUM_CHANNELS * (BITS_PER_SAMPLE / 8)).toShort()
        val dataSize = pcmData.size
        val riffChunkSize = 36 + dataSize

        val buffer = ByteBuffer.allocate(WAV_HEADER_SIZE + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put('R'.code.toByte())
        buffer.put('I'.code.toByte())
        buffer.put('F'.code.toByte())
        buffer.put('F'.code.toByte())
        buffer.putInt(riffChunkSize)
        buffer.put('W'.code.toByte())
        buffer.put('A'.code.toByte())
        buffer.put('V'.code.toByte())
        buffer.put('E'.code.toByte())

        buffer.put('f'.code.toByte())
        buffer.put('m'.code.toByte())
        buffer.put('t'.code.toByte())
        buffer.put(' '.code.toByte())
        buffer.putInt(16) // PCM fmt subchunk size
        buffer.putShort(1) // AudioFormat = 1 (PCM)
        buffer.putShort(NUM_CHANNELS)
        buffer.putInt(safeSampleRate)
        buffer.putInt(byteRate)
        buffer.putShort(blockAlign)
        buffer.putShort(BITS_PER_SAMPLE)

        buffer.put('d'.code.toByte())
        buffer.put('a'.code.toByte())
        buffer.put('t'.code.toByte())
        buffer.put('a'.code.toByte())
        buffer.putInt(dataSize)
        buffer.put(pcmData)
        return buffer.array()
    }

    fun extractPcmFromWavOrRaw(bytes: ByteArray): ByteArray {
        if (bytes.size < WAV_HEADER_SIZE) return bytes
        val isRiff = bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte()
        val isWave = bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'A'.code.toByte() &&
            bytes[10] == 'V'.code.toByte() &&
            bytes[11] == 'E'.code.toByte()
        if (!isRiff || !isWave) return bytes

        var offset = 12
        val headerReader = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        while (offset + 8 <= bytes.size) {
            val isData = bytes[offset] == 'd'.code.toByte() &&
                bytes[offset + 1] == 'a'.code.toByte() &&
                bytes[offset + 2] == 't'.code.toByte() &&
                bytes[offset + 3] == 'a'.code.toByte()
            val chunkSize = headerReader.getInt(offset + 4)
            val dataStart = offset + 8
            if (chunkSize < 0) break
            if (isData) {
                val end = minOf(dataStart.toLong() + chunkSize.toLong(), bytes.size.toLong()).toInt()
                return bytes.copyOfRange(dataStart, end)
            }
            val paddedSize = chunkSize.toLong() + (chunkSize and 1).toLong()
            val nextOffset = dataStart.toLong() + paddedSize
            if (nextOffset > bytes.size) break
            offset = nextOffset.toInt()
        }
        return bytes
    }
}

@Serializable
data class PendingSpeechRecording(
    val id: String,
    val recordedAtMillis: Long,
    val zoneId: String,
    val languageCode: String,
    val sampleRateHertz: Int = 16_000,
    val targetCategoryId: Int? = null,
    val appendToEntryId: String? = null,
    val attemptCount: Int = 0,
    val lastError: String? = null
)

interface PendingSpeechQueue {
    val pendingItems: StateFlow<List<PendingSpeechRecording>>
    val pendingCount: StateFlow<Int>

    suspend fun enqueue(
        pcmAudio: ByteArray,
        sampleRateHertz: Int,
        languageCode: String,
        recordedAtMillis: Long,
        zoneId: String,
        targetCategoryId: Int? = null,
        appendToEntryId: String? = null,
        lastError: String? = null
    ): PendingSpeechRecording

    suspend fun listPending(): List<PendingSpeechRecording>

    suspend fun readPcmAudio(id: String): ByteArray?

    suspend fun recordAttemptFailure(id: String, errorMessage: String?)

    suspend fun remove(id: String)
}

/**
 * Durable, app-private file-backed queue for offline Google Cloud Speech-to-Text recordings.
 * Stores each recording as `<uuid>.wav` (16-bit mono PCM WAV) and `<uuid>.json` metadata inside
 * `noBackupFilesDir/pending_cloud_speech` so private voice recordings are excluded from Android
 * cloud backup/device transfer while surviving OS cache eviction until transcription succeeds.
 */
class FilePendingSpeechQueueStore(
    private val queueDir: File,
    private val maxQueuedRecordings: Int = DEFAULT_MAX_QUEUED_RECORDINGS,
    private val maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES
) : PendingSpeechQueue {

    constructor(context: Context) : this(
        queueDir = File(context.applicationContext.noBackupFilesDir, QUEUE_DIRECTORY_NAME)
    )

    private val mutex = Mutex()
    private val _pendingItems = MutableStateFlow<List<PendingSpeechRecording>>(emptyList())
    override val pendingItems: StateFlow<List<PendingSpeechRecording>> = _pendingItems.asStateFlow()

    private val _pendingCount = MutableStateFlow(0)
    override val pendingCount: StateFlow<Int> = _pendingCount.asStateFlow()

    override suspend fun enqueue(
        pcmAudio: ByteArray,
        sampleRateHertz: Int,
        languageCode: String,
        recordedAtMillis: Long,
        zoneId: String,
        targetCategoryId: Int?,
        appendToEntryId: String?,
        lastError: String?
    ): PendingSpeechRecording = withContext(Dispatchers.IO) {
        require(pcmAudio.isNotEmpty()) { "Cannot queue empty audio payload" }
        mutex.withLock {
            ensureDirectoryExists()
            cleanupStaleTempFiles()

            val existing = loadMetadataLocked()
            if (existing.size >= maxQueuedRecordings) {
                throw IOException("Offline voice queue is full ($maxQueuedRecordings recordings).")
            }
            val wavBytes = WavAudioCodec.encodePcm16MonoToWav(pcmAudio, sampleRateHertz)
            val currentBytes = queueDir.listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L
            if (currentBytes + wavBytes.size > maxTotalBytes) {
                throw IOException("Offline voice queue storage limit exceeded.")
            }

            val id = UUID.randomUUID().toString()
            val item = PendingSpeechRecording(
                id = id,
                recordedAtMillis = recordedAtMillis,
                zoneId = zoneId,
                languageCode = languageCode,
                sampleRateHertz = sampleRateHertz,
                targetCategoryId = targetCategoryId,
                appendToEntryId = appendToEntryId,
                attemptCount = 0,
                lastError = lastError
            )

            // Write audio first, then metadata last so a crash mid-write never leaves a valid
            // metadata record pointing to a missing/partial audio file.
            writeAtomically(audioFileFor(id), wavBytes)
            writeAtomically(
                metadataFileFor(id),
                queueJson.encodeToString(item).toByteArray(Charsets.UTF_8)
            )

            refreshStateLockedUnsafe()
            item
        }
    }

    override suspend fun listPending(): List<PendingSpeechRecording> = withContext(Dispatchers.IO) {
        mutex.withLock {
            refreshStateLockedUnsafe()
        }
    }

    override suspend fun readPcmAudio(id: String): ByteArray? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val audioFile = audioFileFor(id)
            if (!audioFile.isFile) return@withLock null
            val wavBytes = audioFile.readBytes()
            if (wavBytes.isEmpty()) return@withLock null
            WavAudioCodec.extractPcmFromWavOrRaw(wavBytes)
        }
    }

    override suspend fun recordAttemptFailure(id: String, errorMessage: String?) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val metaFile = metadataFileFor(id)
            if (!metaFile.isFile) return@withLock
            val existing = parseMetadataFile(metaFile) ?: return@withLock
            val updated = existing.copy(
                attemptCount = existing.attemptCount + 1,
                lastError = errorMessage
            )
            writeAtomically(
                metaFile,
                queueJson.encodeToString(updated).toByteArray(Charsets.UTF_8)
            )
            refreshStateLockedUnsafe()
        }
    }

    override suspend fun remove(id: String) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                // Delete metadata first so an interrupted delete never leaves a dangling entry.
                metadataFileFor(id).delete()
                audioFileFor(id).delete()
                refreshStateLockedUnsafe()
            }
        }
    }

    private fun ensureDirectoryExists() {
        if (!queueDir.exists() && !queueDir.mkdirs() && !queueDir.isDirectory) {
            throw IOException("Could not create offline voice queue directory: ${queueDir.absolutePath}")
        }
    }

    private fun audioFileFor(id: String): File = File(queueDir, "$id.wav")

    private fun metadataFileFor(id: String): File = File(queueDir, "$id.json")

    private fun writeAtomically(target: File, content: ByteArray) {
        val tempFile = File(target.parentFile, "${target.name}.tmp")
        tempFile.writeBytes(content)
        try {
            Files.move(
                tempFile.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        } catch (_: Exception) {
            Files.move(
                tempFile.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING
            )
        }
    }

    private fun refreshStateLockedUnsafe(): List<PendingSpeechRecording> {
        val items = loadMetadataLocked()
        _pendingItems.value = items
        _pendingCount.value = items.size
        return items
    }

    private fun loadMetadataLocked(): List<PendingSpeechRecording> {
        if (!queueDir.isDirectory) return emptyList()
        val files = queueDir.listFiles() ?: return emptyList()
        val validIds = HashSet<String>()
        val result = ArrayList<PendingSpeechRecording>()

        for (file in files) {
            if (!file.isFile || !file.name.endsWith(".json")) continue
            val parsed = parseMetadataFile(file)
            if (parsed == null) {
                file.delete()
                continue
            }
            validIds.add(parsed.id)
            result.add(parsed)
        }

        // Remove orphaned .wav files that no longer have a corresponding metadata JSON
        for (file in files) {
            if (file.isFile && file.name.endsWith(".wav")) {
                val stem = file.name.removeSuffix(".wav")
                if (stem !in validIds) {
                    file.delete()
                }
            }
        }

        return result.sortedWith(
            compareBy<PendingSpeechRecording> { it.recordedAtMillis }.thenBy { it.id }
        )
    }

    private fun cleanupStaleTempFiles() {
        val cutoff = System.currentTimeMillis() - TEMP_FILE_TTL_MS
        queueDir.listFiles()?.forEach { file ->
            if (file.isFile && file.name.endsWith(".tmp") && file.lastModified() < cutoff) {
                file.delete()
            }
        }
    }

    private fun parseMetadataFile(file: File): PendingSpeechRecording? {
        return try {
            queueJson.decodeFromString<PendingSpeechRecording>(file.readText(Charsets.UTF_8))
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        const val QUEUE_DIRECTORY_NAME = "pending_cloud_speech"
        const val DEFAULT_MAX_QUEUED_RECORDINGS = 50
        const val DEFAULT_MAX_TOTAL_BYTES = 50L * 1024L * 1024L // 50 MB
        private const val TEMP_FILE_TTL_MS = 60L * 60L * 1000L // 1 hour

        private val queueJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }
}
