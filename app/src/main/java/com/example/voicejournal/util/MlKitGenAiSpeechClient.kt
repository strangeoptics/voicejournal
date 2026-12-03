package com.example.voicejournal.util

import android.speech.SpeechRecognizer as AndroidSpeechRecognizer
import android.util.Log
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.common.audio.AudioSource
import com.google.mlkit.genai.speechrecognition.SpeechRecognition
import com.google.mlkit.genai.speechrecognition.SpeechRecognizer
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerOptions
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerResponse
import com.google.mlkit.genai.speechrecognition.speechRecognizerOptions
import com.google.mlkit.genai.speechrecognition.speechRecognizerRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Collections
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration.Companion.milliseconds

enum class MlKitModelStatus {
    AVAILABLE,
    DOWNLOADABLE,
    DOWNLOADING,
    UNAVAILABLE
}

sealed class MlKitDownloadEvent {
    data class Started(val bytesToDownload: Long) : MlKitDownloadEvent()
    data class Progress(val totalBytesDownloaded: Long) : MlKitDownloadEvent()
    data object Completed : MlKitDownloadEvent()
    data class Failed(val errorCode: Int, val message: String) : MlKitDownloadEvent()
}

sealed class MlKitRecognitionEvent {
    data class PartialText(val text: String) : MlKitRecognitionEvent()
    data class FinalText(val text: String) : MlKitRecognitionEvent()
    data class AudioLevel(val level: Int) : MlKitRecognitionEvent()
    data object Completed : MlKitRecognitionEvent()
    data class Error(val errorCode: Int, val message: String) : MlKitRecognitionEvent()
}

interface MlKitSpeechSession {
    val events: Flow<MlKitRecognitionEvent>
    suspend fun stop()
    fun close()
}

interface MlKitGenAiSpeechClient {
    suspend fun checkStatus(locale: Locale = Locale.getDefault()): MlKitModelStatus
    fun downloadModel(locale: Locale = Locale.getDefault()): Flow<MlKitDownloadEvent>
    suspend fun startMicSession(locale: Locale = Locale.getDefault()): MlKitSpeechSession
    suspend fun warmup(locale: Locale = Locale.getDefault()) {}
    fun close() {}
}

internal sealed class MlKitSessionOutcome {
    data class Success(val transcript: String) : MlKitSessionOutcome()
    data class Error(val errorCode: Int) : MlKitSessionOutcome()
}

internal fun combineMlKitTranscript(
    committedSegments: List<String>,
    currentPartial: String
): String {
    val parts = committedSegments.map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
    val partialTrimmed = currentPartial.trim()
    if (partialTrimmed.isNotEmpty() && parts.lastOrNull() != partialTrimmed) {
        parts.add(partialTrimmed)
    }
    return parts.joinToString(" ").trim()
}

internal const val DEFAULT_ACTIVE_SPEECH_AUDIO_LEVEL_THRESHOLD = 0.25f

internal fun normalizeMlKitAudioLevel(level: Int): Float =
    (level.coerceIn(0, 100) / 100f)

internal suspend fun runMlKitRecognitionSession(
    client: MlKitGenAiSpeechClient,
    locale: Locale,
    maxRecordingTimeMs: Long,
    silenceTimeRequiredMs: Long,
    stopSignal: CompletableDeferred<Unit>,
    onRecordingStopped: () -> Unit,
    onLiveTranscriptChanged: (String) -> Unit = {},
    onAudioLevelChanged: (Float) -> Unit = {},
    clockMs: () -> Long = System::currentTimeMillis,
    silencePollIntervalMs: Long = 100L,
    stopFlushTimeoutMs: Long = 5_000L,
    cleanupStopTimeoutMs: Long = 2_000L,
    activeSpeechAudioLevelThreshold: Float = DEFAULT_ACTIVE_SPEECH_AUDIO_LEVEL_THRESHOLD
): MlKitSessionOutcome {
    when (client.checkStatus(locale)) {
        MlKitModelStatus.UNAVAILABLE -> {
            onRecordingStopped()
            return MlKitSessionOutcome.Error(SpeechRecognitionManager.ERROR_MLKIT_UNAVAILABLE)
        }
        MlKitModelStatus.DOWNLOADING -> {
            onRecordingStopped()
            return MlKitSessionOutcome.Error(SpeechRecognitionManager.ERROR_MLKIT_DOWNLOADING)
        }
        MlKitModelStatus.DOWNLOADABLE -> {
            var downloadErrorCode: Int? = null
            client.downloadModel(locale).takeWhile { event ->
                if (event is MlKitDownloadEvent.Failed) {
                    downloadErrorCode = event.errorCode
                    false
                } else {
                    !stopSignal.isCompleted
                }
            }.collect()

            val failedCode = downloadErrorCode
            if (failedCode != null) {
                onRecordingStopped()
                return MlKitSessionOutcome.Error(failedCode)
            }
            if (stopSignal.isCompleted) {
                onRecordingStopped()
                return MlKitSessionOutcome.Error(AndroidSpeechRecognizer.ERROR_NO_MATCH)
            }
        }
        MlKitModelStatus.AVAILABLE -> Unit
    }

    if (stopSignal.isCompleted) {
        onRecordingStopped()
        return MlKitSessionOutcome.Error(AndroidSpeechRecognizer.ERROR_NO_MATCH)
    }

    val session = client.startMicSession(locale)
    val committedSegments = Collections.synchronizedList(mutableListOf<String>())
    val currentPartial = AtomicReference("")
    val terminalErrorCode = AtomicInteger(NO_TERMINAL_ERROR)
    val hasReceivedSpeech = AtomicBoolean(false)
    val lastSpeechActivityMs = AtomicLong(0L)
    var lastActivityKey = ""

    fun emitLiveTranscript() {
        val segmentsSnapshot = synchronized(committedSegments) { committedSegments.toList() }
        val combined = combineMlKitTranscript(segmentsSnapshot, currentPartial.get())
        val formatted = if (combined.isNotEmpty()) {
            HttpGoogleCloudSpeechClient.capitalizeFirstLetter(combined)
        } else {
            ""
        }
        onLiveTranscriptChanged(formatted)
    }

    try {
        coroutineScope {
            val requestStop = {
                onRecordingStopped()
                stopSignal.complete(Unit)
            }

            val collectJob = launch {
                session.events.takeWhile { event ->
                    when (event) {
                        is MlKitRecognitionEvent.PartialText -> {
                            val trimmed = event.text.trim()
                            currentPartial.set(trimmed)
                            if (trimmed.isNotEmpty() && trimmed != lastActivityKey) {
                                lastActivityKey = trimmed
                                hasReceivedSpeech.set(true)
                                lastSpeechActivityMs.set(clockMs())
                            }
                            emitLiveTranscript()
                            true
                        }
                        is MlKitRecognitionEvent.FinalText -> {
                            val trimmed = event.text.trim()
                            if (trimmed.isNotEmpty()) {
                                committedSegments.add(trimmed)
                                lastActivityKey = ""
                                hasReceivedSpeech.set(true)
                                lastSpeechActivityMs.set(clockMs())
                            }
                            currentPartial.set("")
                            emitLiveTranscript()
                            true
                        }
                        is MlKitRecognitionEvent.AudioLevel -> {
                            val normalizedLevel = normalizeMlKitAudioLevel(event.level)
                            onAudioLevelChanged(normalizedLevel)
                            if (hasReceivedSpeech.get() &&
                                normalizedLevel >= activeSpeechAudioLevelThreshold
                            ) {
                                lastSpeechActivityMs.set(clockMs())
                            }
                            true
                        }
                        MlKitRecognitionEvent.Completed -> false
                        is MlKitRecognitionEvent.Error -> {
                            if (event.errorCode != SpeechRecognitionManager.ERROR_MLKIT_CANCELLED ||
                                !stopSignal.isCompleted
                            ) {
                                terminalErrorCode.set(event.errorCode)
                            }
                            false
                        }
                    }
                }.collect()
            }

            val maxTimeJob = launch {
                delay(maxRecordingTimeMs.coerceAtLeast(1_000L).milliseconds)
                requestStop()
            }

            val silenceJob = launch {
                val silenceLimitMs = silenceTimeRequiredMs.coerceAtLeast(500L)
                while (isActive && !stopSignal.isCompleted) {
                    delay(silencePollIntervalMs.milliseconds)
                    if (hasReceivedSpeech.get()) {
                        val elapsed = clockMs() - lastSpeechActivityMs.get()
                        if (elapsed >= silenceLimitMs) {
                            requestStop()
                            break
                        }
                    }
                }
            }

            val stopHandlerJob = launch {
                stopSignal.await()
                onRecordingStopped()
                session.stop()
                delay(stopFlushTimeoutMs.milliseconds)
                if (collectJob.isActive) {
                    collectJob.cancel()
                }
            }

            collectJob.join()
            maxTimeJob.cancel()
            silenceJob.cancel()
            stopHandlerJob.cancel()
        }
    } finally {
        onRecordingStopped()
        withContext(NonCancellable) {
            withTimeoutOrNull(cleanupStopTimeoutMs.milliseconds) {
                session.stop()
            }
            session.close()
        }
    }

    val segmentsSnapshot = synchronized(committedSegments) { committedSegments.toList() }
    val transcript = combineMlKitTranscript(segmentsSnapshot, currentPartial.get())
    val errorCode = terminalErrorCode.get()
    return when {
        transcript.isNotEmpty() -> {
            MlKitSessionOutcome.Success(HttpGoogleCloudSpeechClient.capitalizeFirstLetter(transcript))
        }
        errorCode != NO_TERMINAL_ERROR -> MlKitSessionOutcome.Error(errorCode)
        else -> MlKitSessionOutcome.Error(AndroidSpeechRecognizer.ERROR_NO_MATCH)
    }
}

private const val NO_TERMINAL_ERROR = Int.MIN_VALUE

class DefaultMlKitGenAiSpeechClient : MlKitGenAiSpeechClient {

    private val clientMutex = Mutex()
    private val clientRefLock = Any()
    private val isClosed = AtomicBoolean(false)
    private var cachedRequestedLocale: Locale? = null
    private var cachedClient: SpeechRecognizer? = null
    private var isWarmedUp: Boolean = false

    private fun createClient(locale: Locale): SpeechRecognizer {
        val options = speechRecognizerOptions {
            this.locale = locale
            preferredMode = SpeechRecognizerOptions.Mode.MODE_ADVANCED
        }
        return SpeechRecognition.getClient(options)
    }

    private fun closeCachedClientLocked() {
        val existing = synchronized(clientRefLock) {
            val current = cachedClient
            cachedClient = null
            cachedRequestedLocale = null
            isWarmedUp = false
            current
        }
        if (existing != null) {
            runCatching { existing.close() }
        }
    }

    private fun storeCachedClient(requestedLocale: Locale, client: SpeechRecognizer): Boolean {
        val stored = synchronized(clientRefLock) {
            if (isClosed.get()) {
                false
            } else {
                cachedRequestedLocale = requestedLocale
                cachedClient = client
                isWarmedUp = false
                true
            }
        }
        if (!stored) {
            runCatching { client.close() }
        }
        return stored
    }

    private suspend fun checkStatusOnClient(client: SpeechRecognizer, locale: Locale): MlKitModelStatus {
        return try {
            mapFeatureStatus(client.checkStatus())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to check ML Kit GenAI speech status for $locale", e)
            MlKitModelStatus.UNAVAILABLE
        }
    }

    /**
     * Resolves and caches a single reusable [SpeechRecognizer] for [requestedLocale] (falling back
     * to a supported regional variant such as `de-DE` when needed) and returns its current status.
     */
    private suspend fun ensureClientAndCheckStatus(requestedLocale: Locale): Pair<SpeechRecognizer?, MlKitModelStatus> {
        return clientMutex.withLock {
            if (isClosed.get()) {
                return@withLock null to MlKitModelStatus.UNAVAILABLE
            }
            val existing = cachedClient
            if (existing != null && cachedRequestedLocale == requestedLocale) {
                val status = checkStatusOnClient(existing, requestedLocale)
                if (status != MlKitModelStatus.UNAVAILABLE) {
                    return@withLock existing to status
                }
                closeCachedClientLocked()
            } else if (existing != null) {
                closeCachedClientLocked()
            }

            val primaryClient = createClient(requestedLocale)
            val primaryStatus = checkStatusOnClient(primaryClient, requestedLocale)
            if (primaryStatus != MlKitModelStatus.UNAVAILABLE) {
                return@withLock if (storeCachedClient(requestedLocale, primaryClient)) {
                    primaryClient to primaryStatus
                } else {
                    null to MlKitModelStatus.UNAVAILABLE
                }
            }
            runCatching { primaryClient.close() }

            val fallbackLocale = fallbackLocaleFor(requestedLocale)
            if (fallbackLocale != null && fallbackLocale != requestedLocale) {
                val fallbackClient = createClient(fallbackLocale)
                val fallbackStatus = checkStatusOnClient(fallbackClient, fallbackLocale)
                if (fallbackStatus != MlKitModelStatus.UNAVAILABLE) {
                    return@withLock if (storeCachedClient(requestedLocale, fallbackClient)) {
                        fallbackClient to fallbackStatus
                    } else {
                        null to MlKitModelStatus.UNAVAILABLE
                    }
                }
                runCatching { fallbackClient.close() }
            }

            null to MlKitModelStatus.UNAVAILABLE
        }
    }

    /**
     * Returns the already-cached [SpeechRecognizer] for [requestedLocale] without issuing a
     * redundant `checkStatus()` IPC call, creating it only if none is cached yet.
     */
    private suspend fun getOrCreateClient(requestedLocale: Locale): SpeechRecognizer {
        val existing = clientMutex.withLock {
            synchronized(clientRefLock) {
                if (!isClosed.get() && cachedRequestedLocale == requestedLocale) {
                    cachedClient
                } else {
                    null
                }
            }
        }
        if (existing != null) {
            return existing
        }
        val (resolved, _) = ensureClientAndCheckStatus(requestedLocale)
        if (resolved != null) {
            return resolved
        }
        return clientMutex.withLock {
            closeCachedClientLocked()
            val client = createClient(requestedLocale)
            storeCachedClient(requestedLocale, client)
            client
        }
    }

    private suspend fun invalidateClientIfMatches(client: SpeechRecognizer) {
        clientMutex.withLock {
            if (cachedClient === client) {
                closeCachedClientLocked()
            }
        }
    }

    override suspend fun checkStatus(locale: Locale): MlKitModelStatus {
        return ensureClientAndCheckStatus(locale).second
    }

    override suspend fun warmup(locale: Locale) {
        val (client, status) = ensureClientAndCheckStatus(locale)
        if (client == null || status != MlKitModelStatus.AVAILABLE) {
            return
        }
        val shouldWarmup = clientMutex.withLock {
            if (cachedClient === client && !isWarmedUp && !isClosed.get()) {
                isWarmedUp = true
                true
            } else {
                false
            }
        }
        if (!shouldWarmup) {
            return
        }
        try {
            client.warmup()
        } catch (e: CancellationException) {
            clientMutex.withLock {
                if (cachedClient === client) {
                    isWarmedUp = false
                }
            }
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "ML Kit GenAI warmup failed for $locale", e)
            clientMutex.withLock {
                if (cachedClient === client) {
                    isWarmedUp = false
                }
            }
        }
    }

    override fun downloadModel(locale: Locale): Flow<MlKitDownloadEvent> = flow {
        val (client, status) = ensureClientAndCheckStatus(locale)
        if (status == MlKitModelStatus.AVAILABLE) {
            emit(MlKitDownloadEvent.Completed)
            return@flow
        }
        if (client == null || status == MlKitModelStatus.UNAVAILABLE) {
            emit(
                MlKitDownloadEvent.Failed(
                    errorCode = SpeechRecognitionManager.ERROR_MLKIT_UNAVAILABLE,
                    message = "ML Kit GenAI Speech Recognition is unavailable on this device"
                )
            )
            return@flow
        }

        try {
            client.download().collect { downloadStatus ->
                when (downloadStatus) {
                    is DownloadStatus.DownloadStarted -> {
                        emit(MlKitDownloadEvent.Started(downloadStatus.bytesToDownload))
                    }
                    is DownloadStatus.DownloadProgress -> {
                        emit(MlKitDownloadEvent.Progress(downloadStatus.totalBytesDownloaded))
                    }
                    is DownloadStatus.DownloadCompleted -> {
                        emit(MlKitDownloadEvent.Completed)
                    }
                    is DownloadStatus.DownloadFailed -> {
                        emit(
                            MlKitDownloadEvent.Failed(
                                errorCode = mapGenAiErrorCode(downloadStatus.e),
                                message = downloadStatus.e.localizedMessage
                                    ?: "Model download failed (${downloadStatus.e.errorCode})"
                            )
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: GenAiException) {
            emit(
                MlKitDownloadEvent.Failed(
                    errorCode = mapGenAiErrorCode(e),
                    message = e.localizedMessage ?: "Model download failed (${e.errorCode})"
                )
            )
        } catch (e: Exception) {
            emit(
                MlKitDownloadEvent.Failed(
                    errorCode = SpeechRecognitionManager.ERROR_MLKIT_DOWNLOAD_FAILED,
                    message = e.localizedMessage ?: "Model download failed"
                )
            )
        }
    }

    override suspend fun startMicSession(locale: Locale): MlKitSpeechSession {
        val client = getOrCreateClient(locale)
        val request = speechRecognizerRequest {
            audioSource = AudioSource.fromMic()
        }
        val stopExecuted = AtomicBoolean(false)
        val sessionClosed = AtomicBoolean(false)

        val rawEvents: Flow<MlKitRecognitionEvent> = client.startRecognition(request)
            .map { response ->
                when (response) {
                    is SpeechRecognizerResponse.PartialTextResponse -> {
                        MlKitRecognitionEvent.PartialText(response.text)
                    }
                    is SpeechRecognizerResponse.FinalTextResponse -> {
                        MlKitRecognitionEvent.FinalText(response.text)
                    }
                    is SpeechRecognizerResponse.AudioLevelResponse -> {
                        MlKitRecognitionEvent.AudioLevel(response.audioLevel)
                    }
                    is SpeechRecognizerResponse.CompletedResponse -> {
                        stopExecuted.set(true)
                        MlKitRecognitionEvent.Completed
                    }
                    is SpeechRecognizerResponse.ErrorResponse -> {
                        stopExecuted.set(true)
                        val mappedCode = mapGenAiErrorCode(response.e)
                        if (shouldInvalidateClientOnError(mappedCode)) {
                            invalidateClientIfMatches(client)
                        }
                        MlKitRecognitionEvent.Error(
                            errorCode = mappedCode,
                            message = response.e.localizedMessage
                                ?: "ML Kit GenAI error (${response.e.errorCode})"
                        )
                    }
                }
            }
            .catch { throwable ->
                stopExecuted.set(true)
                val mappedCode = if (throwable is GenAiException) {
                    mapGenAiErrorCode(throwable)
                } else {
                    SpeechRecognitionManager.ERROR_MLKIT_GENERIC
                }
                if (shouldInvalidateClientOnError(mappedCode)) {
                    invalidateClientIfMatches(client)
                }
                emit(
                    MlKitRecognitionEvent.Error(
                        errorCode = mappedCode,
                        message = throwable.localizedMessage ?: "ML Kit GenAI recognition failed"
                    )
                )
            }

        return object : MlKitSpeechSession {
            override val events: Flow<MlKitRecognitionEvent> = rawEvents

            override suspend fun stop() {
                if (!stopExecuted.compareAndSet(false, true)) {
                    return
                }
                try {
                    client.stopRecognition()
                } catch (e: CancellationException) {
                    stopExecuted.set(false)
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Error stopping ML Kit GenAI recognition", e)
                }
            }

            override fun close() {
                // Keep the warmed-up SpeechRecognizer cached for subsequent sessions;
                // only close it if the parent DefaultMlKitGenAiSpeechClient was closed.
                if (!sessionClosed.compareAndSet(false, true)) {
                    return
                }
                if (isClosed.get()) {
                    runCatching { client.close() }
                }
            }
        }
    }

    override fun close() {
        val toClose = synchronized(clientRefLock) {
            if (!isClosed.compareAndSet(false, true)) {
                return
            }
            val current = cachedClient
            cachedClient = null
            cachedRequestedLocale = null
            isWarmedUp = false
            current
        }
        if (toClose != null) {
            runCatching { toClose.close() }
        }
    }

    companion object {
        private const val TAG = "MlKitGenAiSpeechClient"

        internal fun shouldInvalidateClientOnError(errorCode: Int): Boolean {
            return errorCode == SpeechRecognitionManager.ERROR_MLKIT_UNAVAILABLE ||
                errorCode == SpeechRecognitionManager.ERROR_MLKIT_SYSTEM_UPDATE ||
                errorCode == SpeechRecognitionManager.ERROR_MLKIT_GENERIC
        }

        internal fun fallbackLocaleFor(locale: Locale): Locale? {
            return when {
                locale.language.equals("de", ignoreCase = true) &&
                    !locale.country.equals("DE", ignoreCase = true) -> Locale.GERMANY
                locale.language.equals("en", ignoreCase = true) &&
                    !locale.country.equals("US", ignoreCase = true) -> Locale.US
                else -> null
            }
        }

        internal fun mapFeatureStatus(status: Int): MlKitModelStatus {
            return when (status) {
                FeatureStatus.AVAILABLE -> MlKitModelStatus.AVAILABLE
                FeatureStatus.DOWNLOADABLE -> MlKitModelStatus.DOWNLOADABLE
                FeatureStatus.DOWNLOADING -> MlKitModelStatus.DOWNLOADING
                else -> MlKitModelStatus.UNAVAILABLE
            }
        }

        internal fun mapGenAiErrorCode(exception: GenAiException): Int {
            return mapGenAiErrorCode(exception.errorCode)
        }

        internal fun mapGenAiErrorCode(errorCode: Int): Int {
            return when (errorCode) {
                GenAiException.ErrorCode.NOT_AVAILABLE,
                GenAiException.ErrorCode.NOT_SUPPORTED -> SpeechRecognitionManager.ERROR_MLKIT_UNAVAILABLE
                GenAiException.ErrorCode.BUSY -> SpeechRecognitionManager.ERROR_MLKIT_BUSY
                GenAiException.ErrorCode.NOT_ENOUGH_DISK_SPACE -> SpeechRecognitionManager.ERROR_MLKIT_DISK_SPACE
                GenAiException.ErrorCode.NEEDS_SYSTEM_UPDATE,
                GenAiException.ErrorCode.AICORE_INCOMPATIBLE -> SpeechRecognitionManager.ERROR_MLKIT_SYSTEM_UPDATE
                GenAiException.ErrorCode.PER_APP_BATTERY_USE_QUOTA_EXCEEDED -> SpeechRecognitionManager.ERROR_MLKIT_QUOTA_EXCEEDED
                GenAiException.ErrorCode.BACKGROUND_USE_BLOCKED -> SpeechRecognitionManager.ERROR_MLKIT_BACKGROUND_BLOCKED
                GenAiException.ErrorCode.CANCELLED -> SpeechRecognitionManager.ERROR_MLKIT_CANCELLED
                else -> SpeechRecognitionManager.ERROR_MLKIT_GENERIC
            }
        }
    }
}
