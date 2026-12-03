package com.example.voicejournal.util

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.annotation.StringRes
import androidx.core.app.ActivityCompat
import com.example.voicejournal.R
import com.example.voicejournal.data.SpeechService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds
import java.io.ByteArrayOutputStream
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * Snapshot of a completed Google Cloud PCM recording whose immediate upload failed due to a
 * retryable network/server error, allowing callers to cache and transcribe it later offline.
 */
data class CapturedCloudAudio(
    val pcmData: ByteArray,
    val sampleRateHertz: Int,
    val languageCode: String,
    val recordedAtMillis: Long,
    val zoneId: String,
    val errorCode: Int,
    val errorReason: String
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CapturedCloudAudio) return false
        return pcmData.contentEquals(other.pcmData) &&
            sampleRateHertz == other.sampleRateHertz &&
            languageCode == other.languageCode &&
            recordedAtMillis == other.recordedAtMillis &&
            zoneId == other.zoneId &&
            errorCode == other.errorCode &&
            errorReason == other.errorReason
    }

    override fun hashCode(): Int {
        var result = pcmData.contentHashCode()
        result = 31 * result + sampleRateHertz
        result = 31 * result + languageCode.hashCode()
        result = 31 * result + recordedAtMillis.hashCode()
        result = 31 * result + zoneId.hashCode()
        result = 31 * result + errorCode
        result = 31 * result + errorReason.hashCode()
        return result
    }
}

class SpeechRecognitionManager(
    context: Context,
    private val onTextRecognized: (String) -> Unit,
    private val scope: CoroutineScope,
    private val onError: ((Int) -> Unit)? = null,
    private val onGoogleCloudNetworkFailure: ((CapturedCloudAudio) -> Unit)? = null,
    private val cloudSpeechTranscriber: CloudSpeechTranscriber = HttpGoogleCloudSpeechClient(),
    private val mlKitSpeechClient: MlKitGenAiSpeechClient = DefaultMlKitGenAiSpeechClient()
) {

    private val appContext: Context = context.applicationContext
    private var speechRecognizer: SpeechRecognizer? = null
    private var recordingJob: Job? = null
    private var warmupJob: Job? = null
    @Volatile
    private var activeMlKitStopSignal: CompletableDeferred<Unit>? = null
    private val sessionCounter = AtomicLong(0L)
    private val activeSessionId = AtomicLong(0L)
    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()
    private val _liveTranscript = MutableStateFlow("")
    val liveTranscript: StateFlow<String> = _liveTranscript.asStateFlow()
    private val _audioLevel = MutableStateFlow(0f)
    val audioLevel: StateFlow<Float> = _audioLevel.asStateFlow()

    /**
     * Lazily initializes Android's system [SpeechRecognizer] on the main thread only when
     * [SpeechService.ANDROID] (or the API-key-less fallback) is actually used, avoiding
     * unnecessary service binding when using [SpeechService.MLKIT_GENAI] or Google Cloud.
     */
    private fun getOrCreateAndroidSpeechRecognizer(): SpeechRecognizer? {
        speechRecognizer?.let { return it }
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            return null
        }
        val recognizer = SpeechRecognizer.createSpeechRecognizer(appContext)
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                val sessionId = activeSessionId.getAndSet(0L)
                _isRecording.value = false
                _audioLevel.value = 0f
                if (sessionId == 0L) {
                    return
                }
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (matches.isNullOrEmpty()) {
                    onError?.invoke(SpeechRecognizer.ERROR_NO_MATCH)
                    return
                }

                val recognizedText = matches[0].trim()
                if (recognizedText.isEmpty()) {
                    onError?.invoke(SpeechRecognizer.ERROR_NO_MATCH)
                    return
                }
                val formatted = HttpGoogleCloudSpeechClient.capitalizeFirstLetter(recognizedText)
                _liveTranscript.value = formatted
                onTextRecognized(formatted)
            }

            override fun onError(error: Int) {
                val sessionId = activeSessionId.getAndSet(0L)
                _isRecording.value = false
                _audioLevel.value = 0f
                _liveTranscript.value = ""
                if (sessionId == 0L) {
                    return
                }
                onError?.invoke(error)
            }

            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {
                if (activeSessionId.get() != 0L && _isRecording.value) {
                    _audioLevel.value = normalizeAndroidRmsDb(rmsdB)
                }
            }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {
                if (activeSessionId.get() != 0L) {
                    _isRecording.value = false
                    _audioLevel.value = 0f
                }
            }
            override fun onPartialResults(partialResults: Bundle?) {
                if (activeSessionId.get() == 0L) {
                    return
                }
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    .orEmpty()
                if (partial.isNotEmpty()) {
                    _liveTranscript.value = HttpGoogleCloudSpeechClient.capitalizeFirstLetter(partial)
                }
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        speechRecognizer = recognizer
        return recognizer
    }

    /**
     * Pre-warms the on-device ML Kit GenAI recognizer in the background when [service] is
     * [SpeechService.MLKIT_GENAI], minimizing first-word latency once recording begins.
     */
    fun warmup(service: SpeechService) {
        if (service != SpeechService.MLKIT_GENAI || _isRecording.value) {
            return
        }
        if (warmupJob?.isActive == true) {
            return
        }
        warmupJob = scope.launch(Dispatchers.IO) {
            mlKitSpeechClient.warmup(Locale.getDefault())
        }
    }

    fun startListening(
        service: SpeechService = SpeechService.ANDROID,
        apiKey: String? = null,
        maxRecordingTimeSeconds: Int = 15,
        silenceThreshold: Int = 500,
        silenceTimeRequired: Int = 2000
    ) {
        if (_isRecording.value) {
            return
        }
        when (service) {
            SpeechService.MLKIT_GENAI -> {
                startMlKitGenAiListening(
                    maxRecordingTimeSeconds = maxRecordingTimeSeconds,
                    silenceTimeRequired = silenceTimeRequired
                )
            }
            SpeechService.GOOGLE_CLOUD -> {
                if (!apiKey.isNullOrEmpty()) {
                    startGoogleCloudListening(
                        apiKey = apiKey,
                        maxRecordingTimeSeconds = maxRecordingTimeSeconds,
                        silenceThreshold = silenceThreshold,
                        silenceTimeRequired = silenceTimeRequired
                    )
                } else {
                    startAndroidListening()
                }
            }
            SpeechService.ANDROID -> {
                startAndroidListening()
            }
        }
    }

    fun stopListening() {
        if (_isRecording.value) {
            // For Google Cloud, setting _isRecording to false exits the PCM read loop cleanly.
            _isRecording.value = false
            _audioLevel.value = 0f
            // For ML Kit GenAI, signal stopRecognition() so the recognizer flushes its final segment.
            activeMlKitStopSignal?.complete(Unit)
            // For Android SpeechRecognizer
            if (Looper.myLooper() == Looper.getMainLooper()) {
                speechRecognizer?.stopListening()
            } else {
                scope.launch(Dispatchers.Main) {
                    speechRecognizer?.stopListening()
                }
            }
        }
    }

    /**
     * Cancels any active recording or pending transcription without delivering results or
     * tearing down the underlying [SpeechRecognizer] instance.
     */
    fun cancelListening() {
        activeSessionId.set(0L)
        _isRecording.value = false
        _audioLevel.value = 0f
        _liveTranscript.value = ""
        activeMlKitStopSignal?.complete(Unit)
        activeMlKitStopSignal = null
        // Keep recordingJob reference so a rapid subsequent startListening() can cancelAndJoin()
        // until NonCancellable session cleanup finishes and AICore releases the microphone.
        recordingJob?.cancel()
        val cancelAction = {
            try {
                speechRecognizer?.cancel()
            } catch (_: Exception) {
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            cancelAction()
        } else {
            scope.launch(Dispatchers.Main) {
                cancelAction()
            }
        }
    }

    private fun startAndroidListening() {
        recordingJob?.cancel()
        recordingJob = null
        activeMlKitStopSignal = null
        val sessionId = sessionCounter.incrementAndGet()
        activeSessionId.set(sessionId)
        _liveTranscript.value = ""
        _audioLevel.value = 0f
        _isRecording.value = true
        val speechRecognizerIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 2000L)
        }
        val startAction = {
            if (activeSessionId.get() == sessionId) {
                val recognizer = getOrCreateAndroidSpeechRecognizer()
                if (recognizer == null) {
                    if (activeSessionId.compareAndSet(sessionId, 0L)) {
                        _isRecording.value = false
                        _audioLevel.value = 0f
                        onError?.invoke(SpeechRecognizer.ERROR_CLIENT)
                    }
                } else {
                    recognizer.startListening(speechRecognizerIntent)
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            startAction()
        } else {
            scope.launch(Dispatchers.Main) {
                startAction()
            }
        }
    }

    private fun startMlKitGenAiListening(
        maxRecordingTimeSeconds: Int,
        silenceTimeRequired: Int
    ) {
        if (ActivityCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            onError?.invoke(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
            return
        }

        val previousJob = recordingJob
        val activeWarmupJob = warmupJob
        val sessionId = sessionCounter.incrementAndGet()
        activeSessionId.set(sessionId)
        val stopSignal = CompletableDeferred<Unit>()
        activeMlKitStopSignal = stopSignal
        _liveTranscript.value = ""
        _audioLevel.value = 0f
        _isRecording.value = true

        recordingJob = scope.launch(Dispatchers.IO) {
            try {
                // Ensure any previous session finishes stopRecognition()/close() before opening a
                // new microphone session so AICore does not fail with ERROR_MLKIT_BUSY.
                previousJob?.cancelAndJoin()
                if (activeWarmupJob != null && activeWarmupJob.isActive) {
                    val finishedWarmup = withTimeoutOrNull(MLKIT_WARMUP_WAIT_TIMEOUT_MS.milliseconds) {
                        activeWarmupJob.join()
                        true
                    }
                    if (finishedWarmup == null) {
                        activeWarmupJob.cancelAndJoin()
                    }
                }

                if (!isActive || activeSessionId.get() != sessionId) {
                    return@launch
                }

                val outcome = runMlKitRecognitionSession(
                    client = mlKitSpeechClient,
                    locale = Locale.getDefault(),
                    maxRecordingTimeMs = maxRecordingTimeSeconds.coerceAtLeast(1) * 1000L,
                    silenceTimeRequiredMs = silenceTimeRequired.coerceAtLeast(500).toLong(),
                    stopSignal = stopSignal,
                    onRecordingStopped = {
                        if (activeSessionId.get() == sessionId) {
                            _isRecording.value = false
                            _audioLevel.value = 0f
                        }
                    },
                    onLiveTranscriptChanged = { transcript ->
                        if (activeSessionId.get() == sessionId) {
                            _liveTranscript.value = transcript
                        }
                    },
                    onAudioLevelChanged = { level ->
                        if (activeSessionId.get() == sessionId && _isRecording.value) {
                            _audioLevel.value = level
                        }
                    }
                )

                if (!isActive || activeSessionId.get() != sessionId) {
                    return@launch
                }

                when (outcome) {
                    is MlKitSessionOutcome.Success -> {
                        withContext(Dispatchers.Main) {
                            if (activeSessionId.compareAndSet(sessionId, 0L)) {
                                _liveTranscript.value = outcome.transcript
                                onTextRecognized(outcome.transcript)
                            }
                        }
                    }
                    is MlKitSessionOutcome.Error -> {
                        dispatchErrorIfSessionActive(sessionId, outcome.errorCode)
                    }
                }
            } catch (e: CancellationException) {
                activeSessionId.compareAndSet(sessionId, 0L)
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error during ML Kit GenAI speech recognition", e)
                dispatchErrorIfSessionActive(sessionId, ERROR_MLKIT_GENERIC)
            } finally {
                if (activeMlKitStopSignal === stopSignal) {
                    activeMlKitStopSignal = null
                }
                if (activeSessionId.get() == sessionId || activeSessionId.get() == 0L) {
                    _isRecording.value = false
                    _audioLevel.value = 0f
                }
            }
        }
    }

    private fun startGoogleCloudListening(
        apiKey: String,
        maxRecordingTimeSeconds: Int,
        silenceThreshold: Int,
        silenceTimeRequired: Int
    ) {
        if (ActivityCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            onError?.invoke(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
            return
        }

        val previousJob = recordingJob
        val sessionId = sessionCounter.incrementAndGet()
        activeSessionId.set(sessionId)
        _liveTranscript.value = ""
        _audioLevel.value = 0f
        _isRecording.value = true
        recordingJob = scope.launch(Dispatchers.IO) {
            previousJob?.cancelAndJoin()
            if (!isActive || activeSessionId.get() != sessionId) {
                return@launch
            }
            var audioRecord: AudioRecord? = null
            val audioData = ByteArrayOutputStream()
            val sampleRate = GOOGLE_CLOUD_SAMPLE_RATE_HZ
            var recordedAtMillis: Long
            val recordingZoneId = ZoneId.systemDefault().id
            val recordingLanguageCode = Locale.getDefault().toLanguageTag()

            try {
                val channelConfig = AudioFormat.CHANNEL_IN_MONO
                val audioFormat = AudioFormat.ENCODING_PCM_16BIT
                val minBufferSize = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
                if (minBufferSize <= 0) {
                    Log.e(TAG, "Invalid minBufferSize from AudioRecord: $minBufferSize")
                    dispatchErrorIfSessionActive(sessionId, SpeechRecognizer.ERROR_AUDIO)
                    return@launch
                }
                val bufferSize = minBufferSize * 2

                val record = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    channelConfig,
                    audioFormat,
                    bufferSize
                )
                audioRecord = record

                if (record.state != AudioRecord.STATE_INITIALIZED) {
                    Log.e(TAG, "AudioRecord failed to initialize (state=${record.state})")
                    dispatchErrorIfSessionActive(sessionId, SpeechRecognizer.ERROR_AUDIO)
                    return@launch
                }

                val buffer = ByteArray(bufferSize)
                record.startRecording()
                if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    Log.e(TAG, "AudioRecord failed to start recording")
                    dispatchErrorIfSessionActive(sessionId, SpeechRecognizer.ERROR_AUDIO)
                    return@launch
                }

                val startTime = System.currentTimeMillis()
                recordedAtMillis = startTime
                val maxRecordingTimeMs = maxRecordingTimeSeconds.coerceAtLeast(1) * 1000L
                var lastSoundTime = startTime

                while (isActive && _isRecording.value && activeSessionId.get() == sessionId && (System.currentTimeMillis() - startTime < maxRecordingTimeMs)) {
                    val read = record.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        audioData.write(buffer, 0, read)

                        var maxAmplitude = 0
                        var i = 0
                        // Ensure i + 1 < read so odd byte counts never cause IndexOutOfBoundsException
                        while (i + 1 < read) {
                            val lowByte = buffer[i].toInt() and 0xFF
                            val highByte = buffer[i + 1].toInt()
                            val sample = ((highByte shl 8) or lowByte).toShort().toInt()
                            val amplitude = abs(sample)
                            if (amplitude > maxAmplitude) {
                                maxAmplitude = amplitude
                            }
                            i += 2
                        }

                        _audioLevel.value = normalizePcmAmplitude(maxAmplitude)
                        val hasSound = maxAmplitude > silenceThreshold
                        if (hasSound) {
                            lastSoundTime = System.currentTimeMillis()
                        } else if (System.currentTimeMillis() - lastSoundTime > silenceTimeRequired) {
                            break // Stop recording due to silence
                        }
                    } else if (read < 0) {
                        Log.e(TAG, "AudioRecord read error: $read")
                        break
                    }
                }
            } catch (e: CancellationException) {
                activeSessionId.compareAndSet(sessionId, 0L)
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error during Google Cloud audio recording", e)
                dispatchErrorIfSessionActive(sessionId, SpeechRecognizer.ERROR_AUDIO)
                return@launch
            } finally {
                _isRecording.value = false
                _audioLevel.value = 0f
                audioRecord?.let { record ->
                    if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                        try {
                            record.stop()
                        } catch (e: IllegalStateException) {
                            Log.w(TAG, "Error stopping AudioRecord", e)
                        }
                    }
                    try {
                        record.release()
                    } catch (e: Exception) {
                        Log.w(TAG, "Error releasing AudioRecord", e)
                    }
                }
            }

            if (!isActive || activeSessionId.get() != sessionId) {
                return@launch
            }

            val pcmBytes = audioData.toByteArray()
            if (pcmBytes.isEmpty()) {
                dispatchErrorIfSessionActive(sessionId, SpeechRecognizer.ERROR_AUDIO)
                return@launch
            }

            try {
                when (
                    val result = cloudSpeechTranscriber.transcribe(
                        pcmAudio = pcmBytes,
                        sampleRateHertz = sampleRate,
                        languageCode = recordingLanguageCode,
                        apiKey = apiKey
                    )
                ) {
                    is GoogleCloudSpeechResult.Success -> {
                        withContext(Dispatchers.Main) {
                            if (activeSessionId.compareAndSet(sessionId, 0L)) {
                                onTextRecognized(result.transcript)
                            }
                        }
                    }
                    GoogleCloudSpeechResult.NoMatch -> {
                        dispatchErrorIfSessionActive(sessionId, SpeechRecognizer.ERROR_NO_MATCH)
                    }
                    is GoogleCloudSpeechResult.RetryableError -> {
                        val offlineHandler = onGoogleCloudNetworkFailure
                        if (offlineHandler != null) {
                            withContext(Dispatchers.Main) {
                                if (activeSessionId.compareAndSet(sessionId, 0L)) {
                                    offlineHandler(
                                        CapturedCloudAudio(
                                            pcmData = pcmBytes,
                                            sampleRateHertz = sampleRate,
                                            languageCode = recordingLanguageCode,
                                            recordedAtMillis = recordedAtMillis,
                                            zoneId = recordingZoneId,
                                            errorCode = result.errorCode,
                                            errorReason = result.reason
                                        )
                                    )
                                }
                            }
                        } else {
                            dispatchErrorIfSessionActive(sessionId, result.errorCode)
                        }
                    }
                    is GoogleCloudSpeechResult.NonRetryableError -> {
                        dispatchErrorIfSessionActive(sessionId, result.errorCode)
                    }
                }
            } catch (e: CancellationException) {
                activeSessionId.compareAndSet(sessionId, 0L)
                throw e
            }
        }
    }

    private suspend fun dispatchErrorIfSessionActive(sessionId: Long, errorCode: Int) {
        withContext(Dispatchers.Main) {
            if (activeSessionId.compareAndSet(sessionId, 0L)) {
                _audioLevel.value = 0f
                _liveTranscript.value = ""
                onError?.invoke(errorCode)
            }
        }
    }

    fun destroy() {
        activeSessionId.set(0L)
        _isRecording.value = false
        _audioLevel.value = 0f
        _liveTranscript.value = ""
        activeMlKitStopSignal?.complete(Unit)
        activeMlKitStopSignal = null
        warmupJob?.cancel()
        warmupJob = null
        recordingJob?.cancel()
        recordingJob = null
        mlKitSpeechClient.close()
        speechRecognizer?.let { recognizer ->
            recognizer.setRecognitionListener(null)
            try {
                recognizer.cancel()
            } catch (_: Exception) {
            }
            try {
                recognizer.destroy()
            } catch (_: Exception) {
            }
        }
        speechRecognizer = null
    }

    companion object {
        private const val TAG = "SpeechRecognitionManager"
        const val GOOGLE_CLOUD_SAMPLE_RATE_HZ = 16_000
        private const val MLKIT_WARMUP_WAIT_TIMEOUT_MS = 500L
        private const val PCM_PEAK_REFERENCE_AMPLITUDE = 12_000f

        const val ERROR_MLKIT_UNAVAILABLE = 1001
        const val ERROR_MLKIT_DOWNLOAD_FAILED = 1002
        const val ERROR_MLKIT_DOWNLOADING = 1003
        const val ERROR_MLKIT_BUSY = 1004
        const val ERROR_MLKIT_DISK_SPACE = 1005
        const val ERROR_MLKIT_SYSTEM_UPDATE = 1006
        const val ERROR_MLKIT_QUOTA_EXCEEDED = 1007
        const val ERROR_MLKIT_BACKGROUND_BLOCKED = 1008
        const val ERROR_MLKIT_CANCELLED = 1009
        const val ERROR_MLKIT_GENERIC = 1010

        internal fun normalizeAndroidRmsDb(rmsdB: Float): Float =
            ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)

        internal fun normalizePcmAmplitude(peakAmplitude: Int): Float {
            if (peakAmplitude <= 0) return 0f
            return (peakAmplitude.toFloat() / PCM_PEAK_REFERENCE_AMPLITUDE).coerceIn(0f, 1f)
        }

        internal fun parseGoogleSpeechTranscript(responseJson: String): String =
            HttpGoogleCloudSpeechClient.parseTranscript(responseJson)

        @StringRes
        fun errorMessageResForCode(error: Int): Int {
            return when (error) {
                SpeechRecognizer.ERROR_AUDIO -> R.string.speech_error_audio
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> R.string.speech_error_insufficient_permissions
                SpeechRecognizer.ERROR_NETWORK -> R.string.speech_error_network
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> R.string.speech_error_network_timeout
                SpeechRecognizer.ERROR_NO_MATCH -> R.string.speech_error_no_match
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> R.string.speech_error_recognizer_busy
                SpeechRecognizer.ERROR_SERVER -> R.string.speech_error_server
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> R.string.speech_error_speech_timeout
                ERROR_MLKIT_UNAVAILABLE -> R.string.speech_error_mlkit_unavailable
                ERROR_MLKIT_DOWNLOAD_FAILED -> R.string.speech_error_mlkit_download_failed
                ERROR_MLKIT_DOWNLOADING -> R.string.speech_error_mlkit_downloading
                ERROR_MLKIT_BUSY -> R.string.speech_error_mlkit_busy
                ERROR_MLKIT_DISK_SPACE -> R.string.speech_error_mlkit_disk_space
                ERROR_MLKIT_SYSTEM_UPDATE -> R.string.speech_error_mlkit_system_update
                ERROR_MLKIT_QUOTA_EXCEEDED -> R.string.speech_error_mlkit_quota_exceeded
                ERROR_MLKIT_BACKGROUND_BLOCKED -> R.string.speech_error_mlkit_background_blocked
                ERROR_MLKIT_CANCELLED -> R.string.speech_error_mlkit_cancelled
                ERROR_MLKIT_GENERIC -> R.string.speech_error_mlkit_generic
                else -> R.string.speech_error_unknown
            }
        }

        fun errorMessageForCode(context: Context, error: Int): String {
            val resId = errorMessageResForCode(error)
            return if (resId == R.string.speech_error_unknown) {
                context.getString(resId, error)
            } else {
                context.getString(resId)
            }
        }

        fun errorMessageForCode(error: Int): String {
            return when (error) {
                SpeechRecognizer.ERROR_AUDIO -> "Audio recording error"
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Insufficient microphone permissions"
                SpeechRecognizer.ERROR_NETWORK -> "Network error or invalid API key"
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network timeout"
                SpeechRecognizer.ERROR_NO_MATCH -> "No speech was recognized"
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer is busy"
                SpeechRecognizer.ERROR_SERVER -> "Server error"
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech input"
                ERROR_MLKIT_UNAVAILABLE -> "ML Kit GenAI is not available on this device"
                ERROR_MLKIT_DOWNLOAD_FAILED -> "Offline speech model could not be downloaded (please download via Wi-Fi in Settings)"
                ERROR_MLKIT_DOWNLOADING -> "Offline speech model is currently downloading"
                ERROR_MLKIT_BUSY -> "ML Kit GenAI is currently busy, please wait a moment"
                ERROR_MLKIT_DISK_SPACE -> "Not enough storage space for the offline speech model"
                ERROR_MLKIT_SYSTEM_UPDATE -> "Please update Android AICore / system components"
                ERROR_MLKIT_QUOTA_EXCEEDED -> "ML Kit GenAI battery quota temporarily reached"
                ERROR_MLKIT_BACKGROUND_BLOCKED -> "ML Kit GenAI is only available in the foreground"
                ERROR_MLKIT_CANCELLED -> "Speech recognition cancelled"
                ERROR_MLKIT_GENERIC -> "ML Kit GenAI speech recognition error"
                else -> "An unknown error occurred ($error)"
            }
        }
    }
}
