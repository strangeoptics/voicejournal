package com.example.voicejournal

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.example.voicejournal.data.GeminiProvider
import com.example.voicejournal.util.CloudGeminiDescriptionClient
import com.example.voicejournal.util.DescriptionSource
import com.example.voicejournal.util.GeminiDescriptionResult
import com.example.voicejournal.util.GeminiErrorKind
import com.example.voicejournal.util.GeminiPromptBuilder
import com.example.voicejournal.util.HttpGeminiDescriptionClient
import com.example.voicejournal.util.HybridGeminiDescriptionGenerator
import com.example.voicejournal.util.MlKitDownloadEvent
import com.example.voicejournal.util.MlKitModelStatus
import com.example.voicejournal.util.MlKitPromptClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiDescriptionTest {

    private class FakeMlKitPromptClient(
        private val result: GeminiDescriptionResult,
        private val status: MlKitModelStatus = MlKitModelStatus.AVAILABLE
    ) : MlKitPromptClient {
        var generateCalls = 0
        var lastSystemInstruction: String? = null
        var closed = false

        override suspend fun checkStatus(): MlKitModelStatus = status
        override fun downloadModel(): Flow<MlKitDownloadEvent> = emptyFlow()

        override suspend fun generateDescription(
            selectedText: String,
            surroundingContext: String?,
            systemInstruction: String
        ): GeminiDescriptionResult {
            generateCalls++
            lastSystemInstruction = systemInstruction
            return result
        }

        override fun close() {
            closed = true
        }
    }

    private class FakeCloudGeminiClient(
        private val result: GeminiDescriptionResult
    ) : CloudGeminiDescriptionClient {
        var generateCalls = 0
        var lastApiKey: String? = null
        var lastSystemInstruction: String? = null

        override suspend fun generateDescription(
            selectedText: String,
            surroundingContext: String?,
            apiKey: String,
            systemInstruction: String
        ): GeminiDescriptionResult {
            generateCalls++
            lastApiKey = apiKey
            lastSystemInstruction = systemInstruction
            return result
        }
    }

    @Test
    fun `extractSurroundingContext returns null when whole text is selected`() {
        val text = "Photosynthese"
        val context = GeminiPromptBuilder.extractSurroundingContext(text, 0, text.length)
        assertNull(context)
    }

    @Test
    fun `extractSurroundingContext extracts surrounding sentence snippet`() {
        val text = "Heute im Biologieunterricht haben wir über Photosynthese bei Pflanzen gesprochen."
        val start = text.indexOf("Photosynthese")
        val end = start + "Photosynthese".length

        val context = GeminiPromptBuilder.extractSurroundingContext(text, start, end, maxRadius = 25)
        assertTrue(context != null && context.contains("Photosynthese"))
        assertTrue(context!!.length < text.length)
    }

    @Test
    fun `sanitizeGeneratedDescription strips markdown formatting and outer quotes`() {
        val raw = "  \"## **Photosynthese**\n- Pflanzen nutzen Licht.\n* Sie erzeugen Sauerstoff.\"  "
        val cleaned = GeminiPromptBuilder.sanitizeGeneratedDescription(raw)
        assertEquals("Photosynthese Pflanzen nutzen Licht. Sie erzeugen Sauerstoff.", cleaned)
    }

    @Test
    fun `buildOnDevicePrompt includes structured delimiters and optional context`() {
        val prompt = GeminiPromptBuilder.buildOnDevicePrompt("Java", "Ich entwickle in Java eine App.")
        assertTrue(prompt.contains("## Anweisung"))
        assertTrue(prompt.contains("Antworte immer auf Deutsch"))
        assertTrue(prompt.contains("## Markierter Text\nJava"))
        assertTrue(prompt.contains("## Kontext\nIch entwickle in Java eine App."))
        assertTrue(prompt.contains("## Antwort"))
    }

    @Test
    fun `resolveSystemInstruction falls back to default when blank and preserves custom text`() {
        assertEquals(
            GeminiPromptBuilder.DEFAULT_SYSTEM_INSTRUCTION,
            GeminiPromptBuilder.resolveSystemInstruction("   ")
        )
        assertEquals(
            "Antworte in genau einem Satz.",
            GeminiPromptBuilder.resolveSystemInstruction("  Antworte in genau einem Satz.  ")
        )
    }

    @Test
    fun `hybrid forwards custom system instruction to cloud and on-device clients`() = runBlocking {
        val customPrompt = "Antworte in einem sehr kurzen Stichpunkt auf Deutsch."
        val onDevice = FakeMlKitPromptClient(
            GeminiDescriptionResult.Success("Stichpunkt", DescriptionSource.ON_DEVICE)
        )
        val cloud = FakeCloudGeminiClient(
            GeminiDescriptionResult.Error(GeminiErrorKind.NETWORK_ERROR)
        )
        val generator = HybridGeminiDescriptionGenerator(onDevice, cloud)

        generator.generateDescription(
            selectedText = "Test",
            surroundingContext = null,
            provider = GeminiProvider.AUTO,
            apiKey = "secret-key",
            systemInstruction = customPrompt
        )

        assertEquals(customPrompt, cloud.lastSystemInstruction)
        assertEquals(customPrompt, onDevice.lastSystemInstruction)
    }

    @Test
    fun `http parseSuccessResponse extracts candidate text`() {
        val json = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      { "text": "**Kurz:** Ein Beispielsatz. Noch einer." }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val result = HttpGeminiDescriptionClient.parseSuccessResponse(json)
        assertEquals(
            GeminiDescriptionResult.Success(
                text = "Kurz: Ein Beispielsatz. Noch einer.",
                source = DescriptionSource.CLOUD
            ),
            result
        )
    }

    @Test
    fun `http parseSuccessResponse returns EMPTY_RESPONSE for empty candidates`() {
        val result = HttpGeminiDescriptionClient.parseSuccessResponse("""{"candidates": []}""")
        assertEquals(GeminiDescriptionResult.Error(GeminiErrorKind.EMPTY_RESPONSE), result)
    }

    @Test
    fun `http mapHttpError maps auth, rate limit, and server errors`() {
        assertEquals(
            GeminiErrorKind.INVALID_API_KEY,
            (HttpGeminiDescriptionClient.mapHttpError(403, "") as GeminiDescriptionResult.Error).kind
        )
        assertEquals(
            GeminiErrorKind.INVALID_API_KEY,
            (HttpGeminiDescriptionClient.mapHttpError(
                400,
                """{"error":{"message":"API key not valid. Please pass a valid API key."}}"""
            ) as GeminiDescriptionResult.Error).kind
        )
        assertEquals(
            GeminiErrorKind.RATE_LIMITED,
            (HttpGeminiDescriptionClient.mapHttpError(429, "") as GeminiDescriptionResult.Error).kind
        )
        assertEquals(
            GeminiErrorKind.NETWORK_ERROR,
            (HttpGeminiDescriptionClient.mapHttpError(503, "") as GeminiDescriptionResult.Error).kind
        )
    }

    @Test
    fun `hybrid AUTO uses cloud when api key is configured and skips on-device`() = runBlocking {
        val onDevice = FakeMlKitPromptClient(
            GeminiDescriptionResult.Success("Offline Beschreibung.", DescriptionSource.ON_DEVICE)
        )
        val cloud = FakeCloudGeminiClient(
            GeminiDescriptionResult.Success("Cloud Beschreibung.", DescriptionSource.CLOUD)
        )
        val generator = HybridGeminiDescriptionGenerator(onDevice, cloud)

        val result = generator.generateDescription(
            selectedText = "Test",
            surroundingContext = "Kontext",
            provider = GeminiProvider.AUTO,
            apiKey = "secret-key"
        )

        assertEquals(
            GeminiDescriptionResult.Success("Cloud Beschreibung.", DescriptionSource.CLOUD),
            result
        )
        assertEquals(1, cloud.generateCalls)
        assertEquals("secret-key", cloud.lastApiKey)
        assertEquals(0, onDevice.generateCalls)
    }

    @Test
    fun `hybrid AUTO falls back to on-device when cloud fails`() = runBlocking {
        val onDevice = FakeMlKitPromptClient(
            GeminiDescriptionResult.Success("Offline Beschreibung.", DescriptionSource.ON_DEVICE)
        )
        val cloud = FakeCloudGeminiClient(
            GeminiDescriptionResult.Error(GeminiErrorKind.NETWORK_ERROR)
        )
        val generator = HybridGeminiDescriptionGenerator(onDevice, cloud)

        val result = generator.generateDescription(
            selectedText = "Test",
            surroundingContext = "Kontext",
            provider = GeminiProvider.AUTO,
            apiKey = "secret-key"
        )

        assertEquals(
            GeminiDescriptionResult.Success("Offline Beschreibung.", DescriptionSource.ON_DEVICE),
            result
        )
        assertEquals(1, cloud.generateCalls)
        assertEquals(1, onDevice.generateCalls)
    }

    @Test
    fun `hybrid AUTO returns cloud error when both cloud and on-device fail`() = runBlocking {
        val onDevice = FakeMlKitPromptClient(
            GeminiDescriptionResult.Error(GeminiErrorKind.ON_DEVICE_UNAVAILABLE),
            status = MlKitModelStatus.UNAVAILABLE
        )
        val cloud = FakeCloudGeminiClient(
            GeminiDescriptionResult.Error(GeminiErrorKind.NETWORK_ERROR)
        )
        val generator = HybridGeminiDescriptionGenerator(onDevice, cloud)

        val result = generator.generateDescription(
            selectedText = "Test",
            surroundingContext = null,
            provider = GeminiProvider.AUTO,
            apiKey = "secret-key"
        )

        assertEquals(GeminiDescriptionResult.Error(GeminiErrorKind.NETWORK_ERROR), result)
        assertEquals(1, cloud.generateCalls)
        assertEquals(1, onDevice.generateCalls)
    }

    @Test
    fun `hybrid AUTO uses on-device directly when no cloud api key configured`() = runBlocking {
        val onDevice = FakeMlKitPromptClient(
            GeminiDescriptionResult.Success("Offline Beschreibung.", DescriptionSource.ON_DEVICE)
        )
        val cloud = FakeCloudGeminiClient(
            GeminiDescriptionResult.Success("Cloud Beschreibung.", DescriptionSource.CLOUD)
        )
        val generator = HybridGeminiDescriptionGenerator(onDevice, cloud)

        val result = generator.generateDescription(
            selectedText = "Test",
            surroundingContext = null,
            provider = GeminiProvider.AUTO,
            apiKey = "   "
        )

        assertEquals(
            GeminiDescriptionResult.Success("Offline Beschreibung.", DescriptionSource.ON_DEVICE),
            result
        )
        assertEquals(0, cloud.generateCalls)
        assertEquals(1, onDevice.generateCalls)
    }

    @Test
    fun `hybrid ON_DEVICE never calls cloud`() = runBlocking {
        val onDevice = FakeMlKitPromptClient(
            GeminiDescriptionResult.Error(GeminiErrorKind.ON_DEVICE_UNAVAILABLE)
        )
        val cloud = FakeCloudGeminiClient(
            GeminiDescriptionResult.Success("Cloud", DescriptionSource.CLOUD)
        )
        val generator = HybridGeminiDescriptionGenerator(onDevice, cloud)

        val result = generator.generateDescription(
            selectedText = "Test",
            surroundingContext = null,
            provider = GeminiProvider.ON_DEVICE,
            apiKey = "secret-key"
        )

        assertEquals(GeminiDescriptionResult.Error(GeminiErrorKind.ON_DEVICE_UNAVAILABLE), result)
        assertEquals(0, cloud.generateCalls)
    }

    @Test
    fun `hybrid CLOUD never calls on-device`() = runBlocking {
        val onDevice = FakeMlKitPromptClient(
            GeminiDescriptionResult.Success("Offline", DescriptionSource.ON_DEVICE)
        )
        val cloud = FakeCloudGeminiClient(
            GeminiDescriptionResult.Success("Cloud", DescriptionSource.CLOUD)
        )
        val generator = HybridGeminiDescriptionGenerator(onDevice, cloud)

        val result = generator.generateDescription(
            selectedText = "Test",
            surroundingContext = null,
            provider = GeminiProvider.CLOUD,
            apiKey = "secret-key"
        )

        assertEquals(GeminiDescriptionResult.Success("Cloud", DescriptionSource.CLOUD), result)
        assertEquals(0, onDevice.generateCalls)
        assertEquals(1, cloud.generateCalls)
    }

    @Test
    fun `insertDescriptionAtSelection adds smart spacing between words`() {
        val current = TextFieldValue("HalloWelt", selection = TextRange(5))
        val updated = EditEntryViewModel.insertDescriptionAtSelection(current, "schöne")
        assertEquals("Hallo schöne Welt", updated.text)
        assertEquals(TextRange("Hallo schöne".length), updated.selection)
    }

    @Test
    fun `insertDescriptionAtSelection avoids extra space before punctuation or after whitespace`() {
        val current = TextFieldValue("Siehe hier: .", selection = TextRange(12))
        val updated = EditEntryViewModel.insertDescriptionAtSelection(current, "Kurze Erklärung")
        assertEquals("Siehe hier: Kurze Erklärung.", updated.text)
        assertEquals(TextRange("Siehe hier: Kurze Erklärung".length), updated.selection)
    }

    @Test
    fun `insertDescriptionAtSelection replaces active reverse selection`() {
        val current = TextFieldValue("Text [PLATZHALTER] Ende", selection = TextRange(18, 5))
        val updated = EditEntryViewModel.insertDescriptionAtSelection(current, "Beschreibung.")
        assertEquals("Text Beschreibung. Ende", updated.text)
        assertEquals(TextRange("Text Beschreibung.".length), updated.selection)
    }

    @Test
    fun `insertDescriptionAfterRange appends newline at end of text`() {
        val current = TextFieldValue("Photosynthese", selection = TextRange(0, 13))
        val updated = EditEntryViewModel.insertDescriptionAfterRange(
            current = current,
            originalSelection = TextRange(0, 13),
            description = "Pflanzen wandeln Licht in Energie um."
        )
        assertEquals("Photosynthese\nPflanzen wandeln Licht in Energie um.", updated.text)
        assertEquals(TextRange(updated.text.length), updated.selection)
    }

    @Test
    fun `insertDescriptionAfterRange inserts cleanly mid-sentence`() {
        val current = TextFieldValue("Über Photosynthese gelesen.", selection = TextRange(5, 18))
        val updated = EditEntryViewModel.insertDescriptionAfterRange(
            current = current,
            originalSelection = TextRange(5, 18),
            description = "(Umwandlung von Licht)"
        )
        assertEquals("Über Photosynthese (Umwandlung von Licht) gelesen.", updated.text)
    }

    @Test
    fun `geminiProvider fromPrefValue parses case-insensitively with AUTO fallback`() {
        assertEquals(GeminiProvider.AUTO, GeminiProvider.fromPrefValue(null))
        assertEquals(GeminiProvider.AUTO, GeminiProvider.fromPrefValue("unknown"))
        assertEquals(GeminiProvider.ON_DEVICE, GeminiProvider.fromPrefValue("on_device"))
        assertEquals(GeminiProvider.CLOUD, GeminiProvider.fromPrefValue("CLOUD"))
    }

    @Test
    fun `geminiInsertionUndoBuffer restores exact previous TextFieldValue once`() {
        val buffer = GeminiInsertionUndoBuffer()
        assertFalse(buffer.hasSnapshot)
        assertNull(buffer.currentTokenOrNull())
        assertNull(buffer.consume())

        val previous = TextFieldValue("Über Photosynthese gelesen.", selection = TextRange(5, 18))
        val token = buffer.record(previous)
        assertTrue(buffer.hasSnapshot)
        assertEquals(token, buffer.currentTokenOrNull())

        val restored = buffer.consume()
        assertEquals(previous, restored)
        assertFalse(buffer.hasSnapshot)
        assertNull(buffer.currentTokenOrNull())
        assertNull(buffer.consume())
    }

    @Test
    fun `geminiInsertionUndoBuffer ignores stale token clear after newer insertion`() {
        val buffer = GeminiInsertionUndoBuffer()
        val first = TextFieldValue("Erster Zustand", selection = TextRange(6))
        val second = TextFieldValue("Zweiter Zustand", selection = TextRange(0, 7))

        val firstToken = buffer.record(first)
        val secondToken = buffer.record(second)

        assertFalse(buffer.clearIfMatches(firstToken))
        assertEquals(secondToken, buffer.currentTokenOrNull())
        assertTrue(buffer.hasSnapshot)
        assertEquals(second, buffer.consume())

        val thirdToken = buffer.record(first)
        assertTrue(buffer.clearIfMatches(thirdToken))
        assertFalse(buffer.hasSnapshot)
        assertNull(buffer.consume())
    }
}
