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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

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

internal suspend fun runMlKitRecognitionSession(
    client: MlKitGenAiSpeechClient,
    locale: Locale,
    maxRecordingTimeMs: Long,
    silenceTimeRequiredMs: Long,
    stopSignal: CompletableDeferred<Unit>,
    onRecordingStopped: () -> Unit,
    clockMs: () -> Long = System::currentTimeMillis,
    silencePollIntervalMs: Long = 100L,
    stopFlushTimeoutMs: Long = 5_000L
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
    val committedSegments = mutableListOf<String>()
    var currentPartial = ""
    var lastActivityKey = ""
    var terminalErrorCode: Int? = null
    val hasReceivedSpeech = AtomicBoolean(false)
    val lastSpeechActivityMs = AtomicLong(0L)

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
                            currentPartial = trimmed
                            if (trimmed.isNotEmpty() && trimmed != lastActivityKey) {
                                lastActivityKey = trimmed
                                hasReceivedSpeech.set(true)
                                lastSpeechActivityMs.set(clockMs())
                            }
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
                            currentPartial = ""
                            true
                        }
                        is MlKitRecognitionEvent.AudioLevel -> true
                        MlKitRecognitionEvent.Completed -> false
                        is MlKitRecognitionEvent.Error -> {
                            if (event.errorCode != SpeechRecognitionManager.ERROR_MLKIT_CANCELLED ||
                                !stopSignal.isCompleted
                            ) {
                                terminalErrorCode = event.errorCode
                            }
                            false
                        }
                    }
                }.collect()
            }

            val maxTimeJob = launch {
                delay(maxRecordingTimeMs.coerceAtLeast(1_000L))
                requestStop()
            }

            val silenceJob = launch {
                val silenceLimitMs = silenceTimeRequiredMs.coerceAtLeast(500L)
                while (isActive && !stopSignal.isCompleted) {
                    delay(silencePollIntervalMs)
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
                delay(stopFlushTimeoutMs)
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
        session.close()
    }

    val transcript = combineMlKitTranscript(committedSegments, currentPartial)
    return when {
        transcript.isNotEmpty() -> {
            MlKitSessionOutcome.Success(HttpGoogleCloudSpeechClient.capitalizeFirstLetter(transcript))
        }
        terminalErrorCode != null -> MlKitSessionOutcome.Error(terminalErrorCode!!)
        else -> MlKitSessionOutcome.Error(AndroidSpeechRecognizer.ERROR_NO_MATCH)
    }
}

class DefaultMlKitGenAiSpeechClient : MlKitGenAiSpeechClient {

    private fun createClient(locale: Locale): SpeechRecognizer {
        val options = speechRecognizerOptions {
            this.locale = locale
            preferredMode = SpeechRecognizerOptions.Mode.MODE_ADVANCED
        }
        return SpeechRecognition.getClient(options)
    }

    private suspend fun resolveEffectiveLocale(requestedLocale: Locale): Pair<Locale, MlKitModelStatus> {
        val primaryStatus = checkStatusForLocale(requestedLocale)
        if (primaryStatus != MlKitModelStatus.UNAVAILABLE) {
            return requestedLocale to primaryStatus
        }
        val fallback = fallbackLocaleFor(requestedLocale)
        if (fallback != null && fallback != requestedLocale) {
            val fallbackStatus = checkStatusForLocale(fallback)
            if (fallbackStatus != MlKitModelStatus.UNAVAILABLE) {
                return fallback to fallbackStatus
            }
        }
        return requestedLocale to primaryStatus
    }

    private suspend fun checkStatusForLocale(locale: Locale): MlKitModelStatus {
        val client = createClient(locale)
        return try {
            mapFeatureStatus(client.checkStatus())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to check ML Kit GenAI speech status for $locale", e)
            MlKitModelStatus.UNAVAILABLE
        } finally {
            runCatching { client.close() }
        }
    }

    override suspend fun checkStatus(locale: Locale): MlKitModelStatus {
        return resolveEffectiveLocale(locale).second
    }

    override fun downloadModel(locale: Locale): Flow<MlKitDownloadEvent> = flow {
        val (effectiveLocale, status) = resolveEffectiveLocale(locale)
        if (status == MlKitModelStatus.AVAILABLE) {
            emit(MlKitDownloadEvent.Completed)
            return@flow
        }
        if (status == MlKitModelStatus.UNAVAILABLE) {
            emit(
                MlKitDownloadEvent.Failed(
                    errorCode = SpeechRecognitionManager.ERROR_MLKIT_UNAVAILABLE,
                    message = "ML Kit GenAI Speech Recognition is unavailable on this device"
                )
            )
            return@flow
        }

        val client = createClient(effectiveLocale)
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
        } finally {
            runCatching { client.close() }
        }
    }

    override suspend fun startMicSession(locale: Locale): MlKitSpeechSession {
        val (effectiveLocale, _) = resolveEffectiveLocale(locale)
        val client = createClient(effectiveLocale)
        val request = speechRecognizerRequest {
            audioSource = AudioSource.fromMic()
        }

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
                        MlKitRecognitionEvent.Completed
                    }
                    is SpeechRecognizerResponse.ErrorResponse -> {
                        MlKitRecognitionEvent.Error(
                            errorCode = mapGenAiErrorCode(response.e),
                            message = response.e.localizedMessage
                                ?: "ML Kit GenAI error (${response.e.errorCode})"
                        )
                    }
                }
            }
            .catch { throwable ->
                val mappedCode = if (throwable is GenAiException) {
                    mapGenAiErrorCode(throwable)
                } else {
                    SpeechRecognitionManager.ERROR_MLKIT_GENERIC
                }
                emit(
                    MlKitRecognitionEvent.Error(
                        errorCode = mappedCode,
                        message = throwable.localizedMessage ?: "ML Kit GenAI recognition failed"
                    )
                )
            }
            .onCompletion {
                runCatching { client.close() }
            }

        return object : MlKitSpeechSession {
            override val events: Flow<MlKitRecognitionEvent> = rawEvents

            override suspend fun stop() {
                try {
                    client.stopRecognition()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Error stopping ML Kit GenAI recognition", e)
                }
            }

            override fun close() {
                runCatching { client.close() }
            }
        }
    }

    companion object {
        private const val TAG = "MlKitGenAiSpeechClient"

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
