package com.example.voicejournal

import android.speech.SpeechRecognizer
import com.example.voicejournal.ui.screens.formatMlKitDownloadProgress
import com.example.voicejournal.util.DefaultMlKitGenAiSpeechClient
import com.example.voicejournal.util.MlKitDownloadEvent
import com.example.voicejournal.util.MlKitGenAiSpeechClient
import com.example.voicejournal.util.MlKitModelStatus
import com.example.voicejournal.util.MlKitRecognitionEvent
import com.example.voicejournal.util.MlKitSessionOutcome
import com.example.voicejournal.util.MlKitSpeechSession
import com.example.voicejournal.util.SpeechRecognitionManager
import com.example.voicejournal.util.combineMlKitTranscript
import com.example.voicejournal.util.normalizeMlKitAudioLevel
import com.example.voicejournal.util.runMlKitRecognitionSession
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class MlKitGenAiSpeechTest {

    @Test
    fun fallbackLocaleFor_normalizesRegionalGermanAndEnglishVariants() {
        assertEquals(Locale.GERMANY, DefaultMlKitGenAiSpeechClient.fallbackLocaleFor(Locale.forLanguageTag("de-CH")))
        assertEquals(Locale.GERMANY, DefaultMlKitGenAiSpeechClient.fallbackLocaleFor(Locale.forLanguageTag("de-AT")))
        assertNull(DefaultMlKitGenAiSpeechClient.fallbackLocaleFor(Locale.GERMANY))
        assertEquals(Locale.US, DefaultMlKitGenAiSpeechClient.fallbackLocaleFor(Locale.UK))
        assertNull(DefaultMlKitGenAiSpeechClient.fallbackLocaleFor(Locale.US))
        assertNull(DefaultMlKitGenAiSpeechClient.fallbackLocaleFor(Locale.FRANCE))
    }

    @Test
    fun mapFeatureStatus_andGenAiErrorCodes_mapExpectedValues() {
        assertEquals(MlKitModelStatus.AVAILABLE, DefaultMlKitGenAiSpeechClient.mapFeatureStatus(FeatureStatus.AVAILABLE))
        assertEquals(MlKitModelStatus.DOWNLOADABLE, DefaultMlKitGenAiSpeechClient.mapFeatureStatus(FeatureStatus.DOWNLOADABLE))
        assertEquals(MlKitModelStatus.DOWNLOADING, DefaultMlKitGenAiSpeechClient.mapFeatureStatus(FeatureStatus.DOWNLOADING))
        assertEquals(MlKitModelStatus.UNAVAILABLE, DefaultMlKitGenAiSpeechClient.mapFeatureStatus(FeatureStatus.UNAVAILABLE))

        assertEquals(
            SpeechRecognitionManager.ERROR_MLKIT_UNAVAILABLE,
            DefaultMlKitGenAiSpeechClient.mapGenAiErrorCode(GenAiException.ErrorCode.NOT_SUPPORTED)
        )
        assertEquals(
            SpeechRecognitionManager.ERROR_MLKIT_BUSY,
            DefaultMlKitGenAiSpeechClient.mapGenAiErrorCode(GenAiException.ErrorCode.BUSY)
        )
        assertEquals(
            SpeechRecognitionManager.ERROR_MLKIT_DISK_SPACE,
            DefaultMlKitGenAiSpeechClient.mapGenAiErrorCode(GenAiException.ErrorCode.NOT_ENOUGH_DISK_SPACE)
        )
        assertEquals(
            SpeechRecognitionManager.ERROR_MLKIT_SYSTEM_UPDATE,
            DefaultMlKitGenAiSpeechClient.mapGenAiErrorCode(GenAiException.ErrorCode.NEEDS_SYSTEM_UPDATE)
        )
        assertEquals(
            SpeechRecognitionManager.ERROR_MLKIT_CANCELLED,
            DefaultMlKitGenAiSpeechClient.mapGenAiErrorCode(GenAiException.ErrorCode.CANCELLED)
        )
    }

    @Test
    fun shouldInvalidateClientOnError_invalidatesOnlyFatalClientErrors() {
        assertTrue(DefaultMlKitGenAiSpeechClient.shouldInvalidateClientOnError(SpeechRecognitionManager.ERROR_MLKIT_UNAVAILABLE))
        assertTrue(DefaultMlKitGenAiSpeechClient.shouldInvalidateClientOnError(SpeechRecognitionManager.ERROR_MLKIT_SYSTEM_UPDATE))
        assertTrue(DefaultMlKitGenAiSpeechClient.shouldInvalidateClientOnError(SpeechRecognitionManager.ERROR_MLKIT_GENERIC))

        assertFalse(DefaultMlKitGenAiSpeechClient.shouldInvalidateClientOnError(SpeechRecognitionManager.ERROR_MLKIT_BUSY))
        assertFalse(DefaultMlKitGenAiSpeechClient.shouldInvalidateClientOnError(SpeechRecognitionManager.ERROR_MLKIT_CANCELLED))
        assertFalse(DefaultMlKitGenAiSpeechClient.shouldInvalidateClientOnError(SpeechRecognitionManager.ERROR_MLKIT_QUOTA_EXCEEDED))
    }

    @Test
    fun combineMlKitTranscript_mergesSegmentsAndDeduplicatesTrailingPartial() {
        assertEquals(
            "Einkaufen Milch. Brot und Äpfel",
            combineMlKitTranscript(
                committedSegments = listOf("  Einkaufen Milch. ", " "),
                currentPartial = "Brot und Äpfel"
            )
        )
        assertEquals(
            "Hallo Welt.",
            combineMlKitTranscript(
                committedSegments = listOf("Hallo Welt."),
                currentPartial = "Hallo Welt."
            )
        )
        assertEquals(
            "",
            combineMlKitTranscript(committedSegments = emptyList(), currentPartial = "   ")
        )
    }

    @Test
    fun runMlKitRecognitionSession_combinesMultipleSegmentsAcrossPauses() = runBlocking {
        val events = Channel<MlKitRecognitionEvent>(Channel.UNLIMITED)
        val stopCalled = AtomicBoolean(false)
        val closed = AtomicBoolean(false)
        val fakeClient = FakeMlKitClient(
            statusProvider = { MlKitModelStatus.AVAILABLE },
            sessionFactory = {
                FakeMlKitSession(
                    events = events.receiveAsFlow(),
                    onStop = {
                        stopCalled.set(true)
                        events.trySend(MlKitRecognitionEvent.Completed)
                    },
                    onClose = { closed.set(true) }
                )
            }
        )

        val stopSignal = CompletableDeferred<Unit>()
        val producer = launch {
            events.send(MlKitRecognitionEvent.PartialText("einkaufen"))
            events.send(MlKitRecognitionEvent.FinalText("einkaufen Milch und Brot."))
            delay(150.milliseconds)
            events.send(MlKitRecognitionEvent.PartialText("Außerdem"))
            events.send(MlKitRecognitionEvent.FinalText("Außerdem Äpfel."))
            stopSignal.complete(Unit)
        }

        val outcome = runMlKitRecognitionSession(
            client = fakeClient,
            locale = Locale.GERMANY,
            maxRecordingTimeMs = 10_000L,
            silenceTimeRequiredMs = 2_000L,
            stopSignal = stopSignal,
            onRecordingStopped = {}
        )
        producer.join()

        assertEquals(
            MlKitSessionOutcome.Success("Einkaufen Milch und Brot. Außerdem Äpfel."),
            outcome
        )
        assertTrue(stopCalled.get())
        assertTrue(closed.get())
    }

    @Test
    fun runMlKitRecognitionSession_emitsLiveTranscriptAndNormalizedAudioLevels() = runBlocking {
        val events = Channel<MlKitRecognitionEvent>(Channel.UNLIMITED)
        val liveUpdates = mutableListOf<String>()
        val levelUpdates = mutableListOf<Float>()
        val fakeClient = FakeMlKitClient(
            statusProvider = { MlKitModelStatus.AVAILABLE },
            sessionFactory = {
                FakeMlKitSession(
                    events = events.receiveAsFlow(),
                    onStop = { events.trySend(MlKitRecognitionEvent.Completed) }
                )
            }
        )

        val stopSignal = CompletableDeferred<Unit>()
        val producer = launch {
            events.send(MlKitRecognitionEvent.AudioLevel(0))
            events.send(MlKitRecognitionEvent.PartialText("einkaufen"))
            events.send(MlKitRecognitionEvent.AudioLevel(50))
            events.send(MlKitRecognitionEvent.FinalText("einkaufen Milch."))
            events.send(MlKitRecognitionEvent.AudioLevel(130))
            events.send(MlKitRecognitionEvent.PartialText("Und Brot"))
            events.send(MlKitRecognitionEvent.FinalText("Und Brot."))
            stopSignal.complete(Unit)
        }

        val outcome = runMlKitRecognitionSession(
            client = fakeClient,
            locale = Locale.GERMANY,
            maxRecordingTimeMs = 10_000L,
            silenceTimeRequiredMs = 2_000L,
            stopSignal = stopSignal,
            onRecordingStopped = {},
            onLiveTranscriptChanged = { liveUpdates.add(it) },
            onAudioLevelChanged = { levelUpdates.add(it) }
        )
        producer.join()

        assertEquals(MlKitSessionOutcome.Success("Einkaufen Milch. Und Brot."), outcome)
        assertEquals(
            listOf(
                "Einkaufen",
                "Einkaufen Milch.",
                "Einkaufen Milch. Und Brot",
                "Einkaufen Milch. Und Brot."
            ),
            liveUpdates
        )
        assertEquals(listOf(0f, 0.5f, 1f), levelUpdates)
    }

    @Test
    fun audioLevelNormalization_clampsAcrossMlKitAndroidAndPcmInputs() {
        assertEquals(0f, normalizeMlKitAudioLevel(-10), 0.0001f)
        assertEquals(0.45f, normalizeMlKitAudioLevel(45), 0.0001f)
        assertEquals(1f, normalizeMlKitAudioLevel(150), 0.0001f)

        assertEquals(0f, SpeechRecognitionManager.normalizeAndroidRmsDb(-5f), 0.0001f)
        assertEquals(0.5f, SpeechRecognitionManager.normalizeAndroidRmsDb(4f), 0.0001f)
        assertEquals(1f, SpeechRecognitionManager.normalizeAndroidRmsDb(15f), 0.0001f)

        assertEquals(0f, SpeechRecognitionManager.normalizePcmAmplitude(-100), 0.0001f)
        assertEquals(0f, SpeechRecognitionManager.normalizePcmAmplitude(0), 0.0001f)
        assertEquals(0.5f, SpeechRecognitionManager.normalizePcmAmplitude(6_000), 0.0001f)
        assertEquals(1f, SpeechRecognitionManager.normalizePcmAmplitude(32_767), 0.0001f)
    }

    @Test
    fun runMlKitRecognitionSession_cancellingMidSessionStillStopsAndClosesSession() = runBlocking {
        val events = Channel<MlKitRecognitionEvent>(Channel.UNLIMITED)
        val sessionStarted = CompletableDeferred<Unit>()
        val stopCalls = AtomicInteger(0)
        val closeCalls = AtomicInteger(0)
        val fakeClient = FakeMlKitClient(
            statusProvider = { MlKitModelStatus.AVAILABLE },
            sessionFactory = {
                FakeMlKitSession(
                    events = flow {
                        sessionStarted.complete(Unit)
                        events.receiveAsFlow().collect { emit(it) }
                    },
                    onStop = { stopCalls.incrementAndGet() },
                    onClose = { closeCalls.incrementAndGet() }
                )
            }
        )

        val sessionJob = launch(Dispatchers.Default) {
            runMlKitRecognitionSession(
                client = fakeClient,
                locale = Locale.GERMANY,
                maxRecordingTimeMs = 10_000L,
                silenceTimeRequiredMs = 2_000L,
                stopSignal = CompletableDeferred(),
                onRecordingStopped = {}
            )
        }

        withTimeout(2.seconds) {
            sessionStarted.await()
        }
        sessionJob.cancelAndJoin()

        assertEquals(1, stopCalls.get())
        assertEquals(1, closeCalls.get())
    }

    @Test
    fun runMlKitRecognitionSession_doesNotCutOffBeforeFirstSpeechAndStopsAfterConfiguredSilence() = runBlocking {
        val events = Channel<MlKitRecognitionEvent>(Channel.UNLIMITED)
        val stopCalled = AtomicBoolean(false)
        val fakeClient = FakeMlKitClient(
            statusProvider = { MlKitModelStatus.AVAILABLE },
            sessionFactory = {
                FakeMlKitSession(
                    events = events.receiveAsFlow(),
                    onStop = {
                        stopCalled.set(true)
                        events.trySend(MlKitRecognitionEvent.Completed)
                    }
                )
            }
        )

        val stopSignal = CompletableDeferred<Unit>()
        val producer = launch {
            // Wait longer than silenceTimeRequiredMs BEFORE speaking -> must NOT cut off!
            delay(650.milliseconds)
            events.send(MlKitRecognitionEvent.PartialText("notiz"))
            delay(150.milliseconds)
            events.send(MlKitRecognitionEvent.FinalText("notiz später anrufen"))
            // Now stay silent -> silence watchdog should stop after ~500ms
        }

        val outcome = runMlKitRecognitionSession(
            client = fakeClient,
            locale = Locale.GERMANY,
            maxRecordingTimeMs = 10_000L,
            silenceTimeRequiredMs = 500L,
            stopSignal = stopSignal,
            onRecordingStopped = {},
            silencePollIntervalMs = 50L
        )
        producer.join()

        assertEquals(
            MlKitSessionOutcome.Success("Notiz später anrufen"),
            outcome
        )
        assertTrue(stopCalled.get())
    }

    @Test
    fun runMlKitRecognitionSession_downloadsModelWhenDownloadableAndRecognizes() = runBlocking {
        val downloadAttempts = AtomicInteger(0)
        val events = Channel<MlKitRecognitionEvent>(Channel.UNLIMITED)
        val fakeClient = FakeMlKitClient(
            statusProvider = { MlKitModelStatus.DOWNLOADABLE },
            downloadFlowProvider = {
                flow {
                    downloadAttempts.incrementAndGet()
                    emit(MlKitDownloadEvent.Started(1000L))
                    emit(MlKitDownloadEvent.Progress(500L))
                    emit(MlKitDownloadEvent.Completed)
                }
            },
            sessionFactory = {
                FakeMlKitSession(
                    events = events.receiveAsFlow(),
                    onStop = { events.trySend(MlKitRecognitionEvent.Completed) }
                )
            }
        )

        val stopSignal = CompletableDeferred<Unit>()
        launch {
            delay(50.milliseconds)
            events.send(MlKitRecognitionEvent.FinalText("hallo pixel"))
            events.send(MlKitRecognitionEvent.Completed)
        }

        val outcome = runMlKitRecognitionSession(
            client = fakeClient,
            locale = Locale.GERMANY,
            maxRecordingTimeMs = 5_000L,
            silenceTimeRequiredMs = 2_000L,
            stopSignal = stopSignal,
            onRecordingStopped = {}
        )

        assertEquals(1, downloadAttempts.get())
        assertEquals(MlKitSessionOutcome.Success("Hallo pixel"), outcome)
    }

    @Test
    fun runMlKitRecognitionSession_returnsDownloadFailureWhenOfflineDownloadFails() = runBlocking {
        val fakeClient = FakeMlKitClient(
            statusProvider = { MlKitModelStatus.DOWNLOADABLE },
            downloadFlowProvider = {
                flow {
                    emit(
                        MlKitDownloadEvent.Failed(
                            errorCode = SpeechRecognitionManager.ERROR_MLKIT_DOWNLOAD_FAILED,
                            message = "No network"
                        )
                    )
                }
            }
        )

        val outcome = runMlKitRecognitionSession(
            client = fakeClient,
            locale = Locale.GERMANY,
            maxRecordingTimeMs = 5_000L,
            silenceTimeRequiredMs = 2_000L,
            stopSignal = CompletableDeferred(),
            onRecordingStopped = {}
        )

        assertEquals(
            MlKitSessionOutcome.Error(SpeechRecognitionManager.ERROR_MLKIT_DOWNLOAD_FAILED),
            outcome
        )
    }

    @Test
    fun runMlKitRecognitionSession_returnsUnavailableWhenUnsupported() = runBlocking {
        val fakeClient = FakeMlKitClient(statusProvider = { MlKitModelStatus.UNAVAILABLE })
        val outcome = runMlKitRecognitionSession(
            client = fakeClient,
            locale = Locale.GERMANY,
            maxRecordingTimeMs = 5_000L,
            silenceTimeRequiredMs = 2_000L,
            stopSignal = CompletableDeferred(),
            onRecordingStopped = {}
        )
        assertEquals(
            MlKitSessionOutcome.Error(SpeechRecognitionManager.ERROR_MLKIT_UNAVAILABLE),
            outcome
        )
    }

    @Test
    fun runMlKitRecognitionSession_deliversPartialFallbackWhenFlushTimesOutAfterStop() = runBlocking {
        val events = Channel<MlKitRecognitionEvent>(Channel.UNLIMITED)
        val fakeClient = FakeMlKitClient(
            statusProvider = { MlKitModelStatus.AVAILABLE },
            sessionFactory = {
                FakeMlKitSession(
                    events = events.receiveAsFlow(),
                    onStop = {
                        // Simulate engine never emitting Completed after stop()
                    }
                )
            }
        )

        val stopSignal = CompletableDeferred<Unit>()
        launch {
            events.send(MlKitRecognitionEvent.PartialText("termin morgen zehn uhr"))
            delay(40.milliseconds)
            stopSignal.complete(Unit)
        }

        val outcome = runMlKitRecognitionSession(
            client = fakeClient,
            locale = Locale.GERMANY,
            maxRecordingTimeMs = 5_000L,
            silenceTimeRequiredMs = 2_000L,
            stopSignal = stopSignal,
            onRecordingStopped = {},
            stopFlushTimeoutMs = 150L
        )

        assertEquals(MlKitSessionOutcome.Success("Termin morgen zehn uhr"), outcome)
    }

    @Test
    fun runMlKitRecognitionSession_returnsNoMatchWhenSessionCompletesEmpty() = runBlocking {
        val events = Channel<MlKitRecognitionEvent>(Channel.UNLIMITED)
        val fakeClient = FakeMlKitClient(
            statusProvider = { MlKitModelStatus.AVAILABLE },
            sessionFactory = {
                FakeMlKitSession(
                    events = events.receiveAsFlow(),
                    onStop = { events.trySend(MlKitRecognitionEvent.Completed) }
                )
            }
        )
        val stopSignal = CompletableDeferred<Unit>()
        launch {
            delay(30.milliseconds)
            events.send(MlKitRecognitionEvent.Completed)
        }

        val outcome = runMlKitRecognitionSession(
            client = fakeClient,
            locale = Locale.GERMANY,
            maxRecordingTimeMs = 5_000L,
            silenceTimeRequiredMs = 2_000L,
            stopSignal = stopSignal,
            onRecordingStopped = {}
        )

        assertEquals(MlKitSessionOutcome.Error(SpeechRecognizer.ERROR_NO_MATCH), outcome)
    }

    @Test
    fun formatMlKitDownloadProgress_formatsPercentAndMegabytes() {
        val mb = 1024L * 1024L
        assertEquals(
            "Modell wird heruntergeladen…",
            formatMlKitDownloadProgress(bytesDownloaded = 0L, totalBytes = 0L, locale = Locale.GERMANY)
        )
        assertEquals(
            "Modell wird heruntergeladen… (5,0 MB)",
            formatMlKitDownloadProgress(bytesDownloaded = 5L * mb, totalBytes = 0L, locale = Locale.GERMANY)
        )
        assertEquals(
            "Modell wird heruntergeladen… 25 % (50,0 / 200,0 MB)",
            formatMlKitDownloadProgress(bytesDownloaded = 50L * mb, totalBytes = 200L * mb, locale = Locale.GERMANY)
        )
        assertEquals(
            "Modell wird heruntergeladen… 100 % (250,0 / 200,0 MB)",
            formatMlKitDownloadProgress(bytesDownloaded = 250L * mb, totalBytes = 200L * mb, locale = Locale.GERMANY)
        )
    }

    @Test
    fun mlKitModelStateController_downloadingStatusAttachesCollectorAndTransitionsToAvailable() = runBlocking {
        val downloadEvents = Channel<MlKitDownloadEvent>(Channel.UNLIMITED)
        val fakeClient = FakeMlKitClient(
            statusProvider = { MlKitModelStatus.DOWNLOADING },
            downloadFlowProvider = { downloadEvents.receiveAsFlow() }
        )

        val controller = MlKitModelStateController(
            scope = this,
            mlKitSpeechClient = fakeClient,
            ioDispatcher = Dispatchers.Default
        )
        try {
            controller.refresh()

            val mb = 1024L * 1024L
            downloadEvents.send(MlKitDownloadEvent.Started(200L * mb))
            downloadEvents.send(MlKitDownloadEvent.Progress(100L * mb))

            val progressState = withTimeout(2.seconds) {
                controller.uiState.first {
                    it is MlKitModelUiState.Downloading && it.bytesDownloaded == 100L * mb
                }
            }
            assertEquals(MlKitModelUiState.Downloading(100L * mb, 200L * mb), progressState)

            downloadEvents.send(MlKitDownloadEvent.Completed)
            downloadEvents.close()

            val finalState = withTimeout(2.seconds) {
                controller.uiState.first { it is MlKitModelUiState.Available }
            }
            assertEquals(MlKitModelUiState.Available, finalState)
        } finally {
            controller.close()
        }
    }

    @Test
    fun mlKitModelStateController_rechecksStatusWhenDownloadFlowEndsWithoutTerminalEvent() = runBlocking {
        val statusRef = AtomicReference(MlKitModelStatus.DOWNLOADING)
        val fakeClient = FakeMlKitClient(
            statusProvider = { statusRef.get() },
            downloadFlowProvider = {
                flow {
                    emit(MlKitDownloadEvent.Started(100L))
                    // Simulate download completing externally without Completed event
                    statusRef.set(MlKitModelStatus.AVAILABLE)
                }
            }
        )

        val controller = MlKitModelStateController(
            scope = this,
            mlKitSpeechClient = fakeClient,
            ioDispatcher = Dispatchers.Default
        )
        try {
            controller.refresh()
            val finalState = withTimeout(2.seconds) {
                controller.uiState.first { it is MlKitModelUiState.Available }
            }
            assertEquals(MlKitModelUiState.Available, finalState)
        } finally {
            controller.close()
        }
    }

    @Test
    fun mlKitModelStateController_forceRefreshEscapesStalledDownloadAndCloseReleasesClient() = runBlocking {
        val statusRef = AtomicReference(MlKitModelStatus.DOWNLOADING)
        val downloadStarted = CompletableDeferred<Unit>()
        val clientClosed = AtomicBoolean(false)
        val fakeClient = FakeMlKitClient(
            statusProvider = { statusRef.get() },
            downloadFlowProvider = {
                flow {
                    downloadStarted.complete(Unit)
                    // Stall indefinitely until cancelled
                    CompletableDeferred<Unit>().await()
                }
            },
            onClose = { clientClosed.set(true) }
        )

        val controller = MlKitModelStateController(
            scope = this,
            mlKitSpeechClient = fakeClient,
            ioDispatcher = Dispatchers.Default
        )
        controller.refresh()
        withTimeout(2.seconds) {
            downloadStarted.await()
        }

        // Non-forced refresh must not interrupt active download collection
        statusRef.set(MlKitModelStatus.AVAILABLE)
        controller.refresh(force = false)
        assertTrue(controller.uiState.value is MlKitModelUiState.Downloading)

        // Forced refresh (user taps "Status prüfen") escapes stalled download and reflects real state
        controller.refresh(force = true)
        val recoveredState = withTimeout(2.seconds) {
            controller.uiState.first { it is MlKitModelUiState.Available }
        }
        assertEquals(MlKitModelUiState.Available, recoveredState)

        controller.close()
        assertTrue(clientClosed.get())
    }

    @Test
    fun runMlKitRecognitionSession_activeAudioLevelDefersSilenceCutoffUntilQuiet() = runBlocking {
        val events = Channel<MlKitRecognitionEvent>(Channel.UNLIMITED)
        val stopCalled = AtomicBoolean(false)
        val fakeClient = FakeMlKitClient(
            statusProvider = { MlKitModelStatus.AVAILABLE },
            sessionFactory = {
                FakeMlKitSession(
                    events = events.receiveAsFlow(),
                    onStop = {
                        stopCalled.set(true)
                        events.trySend(MlKitRecognitionEvent.Completed)
                    }
                )
            }
        )

        val stopSignal = CompletableDeferred<Unit>()
        val producer = launch {
            events.send(MlKitRecognitionEvent.FinalText("erster teil"))
            // Keep speaking (AudioLevel above threshold) for 750ms > silenceTimeRequiredMs (500ms)
            // without emitting text yet -> silence watchdog MUST NOT stop early!
            repeat(5) {
                delay(150.milliseconds)
                events.send(MlKitRecognitionEvent.AudioLevel(60))
            }
            assertFalse("Active speech audio level should defer silence cutoff", stopCalled.get())
            events.send(MlKitRecognitionEvent.FinalText("zweiter teil."))
            // Drop to quiet background noise below threshold -> silence watchdog should now stop
            events.send(MlKitRecognitionEvent.AudioLevel(5))
        }

        val outcome = runMlKitRecognitionSession(
            client = fakeClient,
            locale = Locale.GERMANY,
            maxRecordingTimeMs = 10_000L,
            silenceTimeRequiredMs = 500L,
            stopSignal = stopSignal,
            onRecordingStopped = {},
            silencePollIntervalMs = 50L
        )
        producer.join()

        assertEquals(MlKitSessionOutcome.Success("Erster teil zweiter teil."), outcome)
        assertTrue(stopCalled.get())
    }

    @Test
    fun errorMessageResForCode_mapsAllKnownErrorsToDistinctResources() {
        val codes = listOf(
            SpeechRecognizer.ERROR_AUDIO,
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
            SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
            SpeechRecognizer.ERROR_SERVER,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
            SpeechRecognitionManager.ERROR_MLKIT_UNAVAILABLE,
            SpeechRecognitionManager.ERROR_MLKIT_DOWNLOAD_FAILED,
            SpeechRecognitionManager.ERROR_MLKIT_DOWNLOADING,
            SpeechRecognitionManager.ERROR_MLKIT_BUSY,
            SpeechRecognitionManager.ERROR_MLKIT_DISK_SPACE,
            SpeechRecognitionManager.ERROR_MLKIT_SYSTEM_UPDATE,
            SpeechRecognitionManager.ERROR_MLKIT_QUOTA_EXCEEDED,
            SpeechRecognitionManager.ERROR_MLKIT_BACKGROUND_BLOCKED,
            SpeechRecognitionManager.ERROR_MLKIT_CANCELLED,
            SpeechRecognitionManager.ERROR_MLKIT_GENERIC
        )
        val resIds = codes.map { code ->
            val resId = SpeechRecognitionManager.errorMessageResForCode(code)
            assertTrue(
                "Expected specific string resource for $code",
                resId != R.string.speech_error_unknown
            )
            val fallbackMsg = SpeechRecognitionManager.errorMessageForCode(code)
            assertTrue(
                "Expected specific fallback message for $code, got: $fallbackMsg",
                !fallbackMsg.startsWith("An unknown error")
            )
            resId
        }
        assertEquals(codes.size, resIds.toSet().size)
        assertEquals(
            R.string.speech_error_unknown,
            SpeechRecognitionManager.errorMessageResForCode(9999)
        )
    }

    private class FakeMlKitClient(
        private val statusProvider: () -> MlKitModelStatus,
        private val downloadFlowProvider: () -> Flow<MlKitDownloadEvent> = { emptyFlow() },
        private val sessionFactory: () -> MlKitSpeechSession = {
            FakeMlKitSession(emptyFlow())
        },
        private val onClose: () -> Unit = {}
    ) : MlKitGenAiSpeechClient {
        override suspend fun checkStatus(locale: Locale): MlKitModelStatus = statusProvider()
        override fun downloadModel(locale: Locale): Flow<MlKitDownloadEvent> = downloadFlowProvider()
        override suspend fun startMicSession(locale: Locale): MlKitSpeechSession = sessionFactory()
        override fun close() = onClose()
    }

    private class FakeMlKitSession(
        override val events: Flow<MlKitRecognitionEvent>,
        private val onStop: () -> Unit = {},
        private val onClose: () -> Unit = {}
    ) : MlKitSpeechSession {
        override suspend fun stop() = onStop()
        override fun close() = onClose()
    }
}
