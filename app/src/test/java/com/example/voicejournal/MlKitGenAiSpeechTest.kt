package com.example.voicejournal

import android.speech.SpeechRecognizer
import com.example.voicejournal.util.DefaultMlKitGenAiSpeechClient
import com.example.voicejournal.util.MlKitDownloadEvent
import com.example.voicejournal.util.MlKitGenAiSpeechClient
import com.example.voicejournal.util.MlKitModelStatus
import com.example.voicejournal.util.MlKitRecognitionEvent
import com.example.voicejournal.util.MlKitSessionOutcome
import com.example.voicejournal.util.MlKitSpeechSession
import com.example.voicejournal.util.SpeechRecognitionManager
import com.example.voicejournal.util.combineMlKitTranscript
import com.example.voicejournal.util.runMlKitRecognitionSession
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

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
            status = MlKitModelStatus.AVAILABLE,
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
            delay(150L)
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
    fun runMlKitRecognitionSession_doesNotCutOffBeforeFirstSpeechAndStopsAfterConfiguredSilence() = runBlocking {
        val events = Channel<MlKitRecognitionEvent>(Channel.UNLIMITED)
        val stopCalled = AtomicBoolean(false)
        val fakeClient = FakeMlKitClient(
            status = MlKitModelStatus.AVAILABLE,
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
            delay(650L)
            events.send(MlKitRecognitionEvent.PartialText("notiz"))
            delay(150L)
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
            status = MlKitModelStatus.DOWNLOADABLE,
            downloadFlow = flow {
                downloadAttempts.incrementAndGet()
                emit(MlKitDownloadEvent.Started(1000L))
                emit(MlKitDownloadEvent.Progress(500L))
                emit(MlKitDownloadEvent.Completed)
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
            delay(50L)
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
            status = MlKitModelStatus.DOWNLOADABLE,
            downloadFlow = flow {
                emit(
                    MlKitDownloadEvent.Failed(
                        errorCode = SpeechRecognitionManager.ERROR_MLKIT_DOWNLOAD_FAILED,
                        message = "No network"
                    )
                )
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
        val fakeClient = FakeMlKitClient(status = MlKitModelStatus.UNAVAILABLE)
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
            status = MlKitModelStatus.AVAILABLE,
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
            delay(40L)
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
            status = MlKitModelStatus.AVAILABLE,
            sessionFactory = {
                FakeMlKitSession(
                    events = events.receiveAsFlow(),
                    onStop = { events.trySend(MlKitRecognitionEvent.Completed) }
                )
            }
        )
        val stopSignal = CompletableDeferred<Unit>()
        launch {
            delay(30L)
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
    fun errorMessageForCode_providesHelpfulMessagesForMlKitErrorCodes() {
        val codes = listOf(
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
        codes.forEach { code ->
            val msg = SpeechRecognitionManager.errorMessageForCode(code)
            assertTrue("Expected specific message for $code, got: $msg", !msg.startsWith("An unknown error"))
        }
    }

    private class FakeMlKitClient(
        private val status: MlKitModelStatus,
        private val downloadFlow: Flow<MlKitDownloadEvent> = emptyFlow(),
        private val sessionFactory: () -> MlKitSpeechSession = {
            FakeMlKitSession(emptyFlow())
        }
    ) : MlKitGenAiSpeechClient {
        override suspend fun checkStatus(locale: Locale): MlKitModelStatus = status
        override fun downloadModel(locale: Locale): Flow<MlKitDownloadEvent> = downloadFlow
        override suspend fun startMicSession(locale: Locale): MlKitSpeechSession = sessionFactory()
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
