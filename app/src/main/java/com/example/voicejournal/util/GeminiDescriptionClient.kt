package com.example.voicejournal.util

import android.util.Log
import com.example.voicejournal.data.GeminiProvider
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

enum class DescriptionSource {
    ON_DEVICE,
    CLOUD
}

enum class GeminiErrorKind {
    EMPTY_SELECTION,
    MISSING_API_KEY,
    ON_DEVICE_UNAVAILABLE,
    ON_DEVICE_DOWNLOADABLE,
    ON_DEVICE_DOWNLOADING,
    ON_DEVICE_QUOTA_EXCEEDED,
    NETWORK_ERROR,
    INVALID_API_KEY,
    RATE_LIMITED,
    EMPTY_RESPONSE,
    GENERIC
}

sealed interface GeminiDescriptionResult {
    data class Success(
        val text: String,
        val source: DescriptionSource
    ) : GeminiDescriptionResult

    data class Error(
        val kind: GeminiErrorKind,
        val detail: String? = null
    ) : GeminiDescriptionResult
}

object GeminiPromptBuilder {

    const val DEFAULT_SYSTEM_INSTRUCTION =
        "Erkläre oder beschreibe das markierte Wort, den Begriff oder den Satz kurz und sachlich in 1 bis 3 prägnanten Sätzen. " +
            "Antworte immer auf Deutsch, auch wenn der markierte Text fremdsprachig ist. " +
            "Gib ausschließlich reinen Fließtext ohne Markdown, Aufzählungen, Überschriften oder Einleitungsfloskeln aus."

    fun resolveSystemInstruction(customPrompt: String?): String {
        return customPrompt?.trim()?.takeIf { it.isNotEmpty() } ?: DEFAULT_SYSTEM_INSTRUCTION
    }

    internal const val DEFAULT_CONTEXT_RADIUS = 150

    /**
     * Extracts a compact surrounding snippet around [selectionStart]..[selectionEnd] so
     * ambiguous terms (e.g. "Java", "Bank") can be disambiguated without sending an entire entry.
     * Returns null if the selection already covers practically the entire text.
     */
    fun extractSurroundingContext(
        fullText: String,
        selectionStart: Int,
        selectionEnd: Int,
        maxRadius: Int = DEFAULT_CONTEXT_RADIUS
    ): String? {
        if (fullText.isBlank()) return null
        val start = selectionStart.coerceIn(0, fullText.length)
        val end = selectionEnd.coerceIn(start, fullText.length)
        if (start == end) return null

        val selectedTrimmed = fullText.substring(start, end).trim()
        val fullTrimmed = fullText.trim()
        if (selectedTrimmed.isEmpty() || selectedTrimmed == fullTrimmed) {
            return null
        }

        val windowStart = (start - maxRadius).coerceAtLeast(0)
        val windowEnd = (end + maxRadius).coerceAtMost(fullText.length)

        val adjustedStart = if (windowStart > 0) {
            val boundary = fullText.indexOf(' ', windowStart)
            if (boundary in windowStart until start) boundary + 1 else windowStart
        } else {
            0
        }

        val adjustedEnd = if (windowEnd < fullText.length) {
            val boundary = fullText.lastIndexOf(' ', windowEnd)
            if (boundary in end..windowEnd) boundary else windowEnd
        } else {
            fullText.length
        }

        val snippet = fullText.substring(adjustedStart, adjustedEnd).trim()
        return snippet.takeIf { it.isNotEmpty() && it != selectedTrimmed }
    }

    fun buildCloudUserPrompt(selectedText: String, surroundingContext: String?): String {
        val cleanSelection = selectedText.trim()
        val cleanContext = surroundingContext?.trim()?.takeIf { it.isNotEmpty() }
        return buildString {
            append("Markierter Text:\n")
            append(cleanSelection)
            if (cleanContext != null) {
                append("\n\nUmgebender Kontext (nur zur Bedeutungszuordnung):\n")
                append(cleanContext)
            }
        }
    }

    /**
     * Uses concise instructions with `##` delimiters for reliable Gemini Nano adherence
     * across both V2 and V3 on-device runtimes.
     */
    fun buildOnDevicePrompt(
        selectedText: String,
        surroundingContext: String?,
        systemInstruction: String = DEFAULT_SYSTEM_INSTRUCTION
    ): String {
        val cleanSelection = selectedText.trim()
        val cleanContext = surroundingContext?.trim()?.takeIf { it.isNotEmpty() }
        val resolvedInstruction = resolveSystemInstruction(systemInstruction)
        return buildString {
            append("## Anweisung\n")
            append(resolvedInstruction)
            append("\n\n## Markierter Text\n")
            append(cleanSelection)
            if (cleanContext != null) {
                append("\n\n## Kontext\n")
                append(cleanContext)
            }
            append("\n\n## Antwort\n")
        }
    }

    fun sanitizeGeneratedDescription(rawText: String): String {
        val normalized = rawText
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .trim()
            .let { unwrapOuterQuotes(it) }
        if (normalized.isEmpty()) return ""

        val cleanedLines = normalized
            .lines()
            .map { line ->
                line.trim()
                    .removePrefix("### ")
                    .removePrefix("## ")
                    .removePrefix("# ")
                    .removePrefix("- ")
                    .removePrefix("* ")
                    .removePrefix("• ")
                    .replace("**", "")
                    .replace("__", "")
                    .trim()
            }
            .filter { it.isNotEmpty() }

        val joined = cleanedLines.joinToString(" ").replace(Regex("\\s{2,}"), " ").trim()
        return unwrapOuterQuotes(joined)
    }

    private fun unwrapOuterQuotes(text: String): String {
        return if (text.length >= 2 &&
            ((text.startsWith("\"") && text.endsWith("\"")) ||
                (text.startsWith("„") && text.endsWith("“")))
        ) {
            text.substring(1, text.length - 1).trim()
        } else {
            text
        }
    }
}

interface MlKitPromptClient {
    suspend fun checkStatus(): MlKitModelStatus
    fun downloadModel(): Flow<MlKitDownloadEvent>
    suspend fun generateDescription(
        selectedText: String,
        surroundingContext: String?,
        systemInstruction: String = GeminiPromptBuilder.DEFAULT_SYSTEM_INSTRUCTION
    ): GeminiDescriptionResult
    suspend fun warmup() {}
    fun close() {}
}

class DefaultMlKitPromptClient(
    private val modelFactory: () -> GenerativeModel = { Generation.getClient() },
    private val logger: (String, Throwable?) -> Unit = { message, throwable ->
        if (throwable != null) {
            Log.e(TAG, message, throwable)
        } else {
            Log.e(TAG, message)
        }
    }
) : MlKitPromptClient {

    private val clientLock = Any()
    private val isClosed = AtomicBoolean(false)
    private var cachedModel: GenerativeModel? = null
    private var isWarmedUp = false

    private fun getOrCreateModel(): GenerativeModel {
        return synchronized(clientLock) {
            if (isClosed.get()) {
                isClosed.set(false)
            }
            cachedModel ?: modelFactory().also { cachedModel = it }
        }
    }

    override suspend fun checkStatus(): MlKitModelStatus {
        return try {
            val model = getOrCreateModel()
            mapFeatureStatus(model.checkStatus())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger("Failed to check ML Kit Prompt API status", e)
            MlKitModelStatus.UNAVAILABLE
        }
    }

    override fun downloadModel(): Flow<MlKitDownloadEvent> = flow {
        val status = checkStatus()
        if (status == MlKitModelStatus.AVAILABLE) {
            emit(MlKitDownloadEvent.Completed)
            return@flow
        }
        if (status == MlKitModelStatus.UNAVAILABLE) {
            emit(
                MlKitDownloadEvent.Failed(
                    errorCode = GenAiException.ErrorCode.NOT_AVAILABLE,
                    message = "Gemini Nano is unavailable on this device"
                )
            )
            return@flow
        }

        val model = getOrCreateModel()
        try {
            model.download().collect { downloadStatus ->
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
                                errorCode = downloadStatus.e.errorCode,
                                message = downloadStatus.e.localizedMessage
                                    ?: "Gemini Nano download failed (${downloadStatus.e.errorCode})"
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
                    errorCode = e.errorCode,
                    message = e.localizedMessage ?: "Gemini Nano download failed (${e.errorCode})"
                )
            )
        } catch (e: Exception) {
            emit(
                MlKitDownloadEvent.Failed(
                    errorCode = GenAiException.ErrorCode.UNKNOWN,
                    message = e.localizedMessage ?: "Gemini Nano download failed"
                )
            )
        }
    }

    override suspend fun warmup() {
        val status = checkStatus()
        if (status != MlKitModelStatus.AVAILABLE) return
        val shouldWarmup = synchronized(clientLock) {
            if (isWarmedUp) false else {
                isWarmedUp = true
                true
            }
        }
        if (!shouldWarmup) return
        try {
            getOrCreateModel().warmup()
        } catch (e: CancellationException) {
            synchronized(clientLock) { isWarmedUp = false }
            throw e
        } catch (e: Exception) {
            synchronized(clientLock) { isWarmedUp = false }
            logger("ML Kit Prompt API warmup failed", e)
        }
    }

    override suspend fun generateDescription(
        selectedText: String,
        surroundingContext: String?,
        systemInstruction: String
    ): GeminiDescriptionResult {
        val cleanSelection = selectedText.trim()
        if (cleanSelection.isEmpty()) {
            return GeminiDescriptionResult.Error(GeminiErrorKind.EMPTY_SELECTION)
        }

        when (checkStatus()) {
            MlKitModelStatus.UNAVAILABLE -> {
                return GeminiDescriptionResult.Error(GeminiErrorKind.ON_DEVICE_UNAVAILABLE)
            }
            MlKitModelStatus.DOWNLOADABLE -> {
                return GeminiDescriptionResult.Error(GeminiErrorKind.ON_DEVICE_DOWNLOADABLE)
            }
            MlKitModelStatus.DOWNLOADING -> {
                return GeminiDescriptionResult.Error(GeminiErrorKind.ON_DEVICE_DOWNLOADING)
            }
            MlKitModelStatus.AVAILABLE -> Unit
        }

        val prompt = GeminiPromptBuilder.buildOnDevicePrompt(
            selectedText = cleanSelection,
            surroundingContext = surroundingContext,
            systemInstruction = systemInstruction
        )
        return try {
            val request = generateContentRequest(TextPart(prompt)) {
                temperature = 0.2f
                topK = 16
                candidateCount = 1
                maxOutputTokens = 200
            }
            val response = getOrCreateModel().generateContent(request)
            val rawText = response.candidates.firstOrNull()?.text.orEmpty()
            val cleaned = GeminiPromptBuilder.sanitizeGeneratedDescription(rawText)
            if (cleaned.isEmpty()) {
                GeminiDescriptionResult.Error(GeminiErrorKind.EMPTY_RESPONSE)
            } else {
                GeminiDescriptionResult.Success(
                    text = cleaned,
                    source = DescriptionSource.ON_DEVICE
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: GenAiException) {
            logger("ML Kit Prompt API inference failed (${e.errorCode})", e)
            GeminiDescriptionResult.Error(
                kind = mapGenAiErrorKind(e.errorCode),
                detail = e.localizedMessage
            )
        } catch (e: Exception) {
            logger("ML Kit Prompt API inference failed", e)
            GeminiDescriptionResult.Error(
                kind = GeminiErrorKind.GENERIC,
                detail = e.localizedMessage
            )
        }
    }

    override fun close() {
        val toClose = synchronized(clientLock) {
            if (!isClosed.compareAndSet(false, true)) {
                return
            }
            val current = cachedModel
            cachedModel = null
            isWarmedUp = false
            current
        }
        if (toClose != null) {
            runCatching { toClose.close() }
        }
    }

    companion object {
        private const val TAG = "MlKitPromptClient"

        internal fun mapFeatureStatus(status: Int): MlKitModelStatus {
            return when (status) {
                FeatureStatus.AVAILABLE -> MlKitModelStatus.AVAILABLE
                FeatureStatus.DOWNLOADABLE -> MlKitModelStatus.DOWNLOADABLE
                FeatureStatus.DOWNLOADING -> MlKitModelStatus.DOWNLOADING
                else -> MlKitModelStatus.UNAVAILABLE
            }
        }

        internal fun mapGenAiErrorKind(errorCode: Int): GeminiErrorKind {
            return when (errorCode) {
                GenAiException.ErrorCode.NOT_AVAILABLE,
                GenAiException.ErrorCode.NOT_SUPPORTED,
                GenAiException.ErrorCode.NEEDS_SYSTEM_UPDATE,
                GenAiException.ErrorCode.AICORE_INCOMPATIBLE -> GeminiErrorKind.ON_DEVICE_UNAVAILABLE
                GenAiException.ErrorCode.PER_APP_BATTERY_USE_QUOTA_EXCEEDED -> GeminiErrorKind.ON_DEVICE_QUOTA_EXCEEDED
                else -> GeminiErrorKind.GENERIC
            }
        }
    }
}

@Serializable
internal data class GeminiGenerateContentRequest(
    @SerialName("system_instruction")
    val systemInstruction: GeminiContent,
    val contents: List<GeminiContent>,
    val generationConfig: GeminiGenerationConfig
)

@Serializable
internal data class GeminiContent(
    val role: String? = null,
    val parts: List<GeminiPart>
)

@Serializable
internal data class GeminiPart(
    val text: String = ""
)

@Serializable
internal data class GeminiGenerationConfig(
    val temperature: Double = 0.2,
    val maxOutputTokens: Int = 256
)

@Serializable
internal data class GeminiGenerateContentResponse(
    val candidates: List<GeminiCandidate> = emptyList(),
    val error: GeminiApiErrorPayload? = null
)

@Serializable
internal data class GeminiCandidate(
    val content: GeminiContent? = null
)

@Serializable
internal data class GeminiApiErrorPayload(
    val code: Int? = null,
    val message: String? = null,
    val status: String? = null
)

interface CloudGeminiDescriptionClient {
    suspend fun generateDescription(
        selectedText: String,
        surroundingContext: String?,
        apiKey: String,
        systemInstruction: String = GeminiPromptBuilder.DEFAULT_SYSTEM_INSTRUCTION
    ): GeminiDescriptionResult
}

class HttpGeminiDescriptionClient(
    private val endpointUrl: String = DEFAULT_ENDPOINT_URL,
    private val connectTimeoutMs: Int = CONNECT_TIMEOUT_MS,
    private val readTimeoutMs: Int = READ_TIMEOUT_MS,
    private val logger: (String, Throwable?) -> Unit = { message, throwable ->
        if (throwable != null) {
            Log.e(TAG, message, throwable)
        } else {
            Log.e(TAG, message)
        }
    }
) : CloudGeminiDescriptionClient {

    override suspend fun generateDescription(
        selectedText: String,
        surroundingContext: String?,
        apiKey: String,
        systemInstruction: String
    ): GeminiDescriptionResult {
        val cleanSelection = selectedText.trim()
        if (cleanSelection.isEmpty()) {
            return GeminiDescriptionResult.Error(GeminiErrorKind.EMPTY_SELECTION)
        }

        val trimmedKey = apiKey.trim()
        if (trimmedKey.isEmpty()) {
            return GeminiDescriptionResult.Error(GeminiErrorKind.MISSING_API_KEY)
        }

        val resolvedInstruction = GeminiPromptBuilder.resolveSystemInstruction(systemInstruction)
        val userPrompt = GeminiPromptBuilder.buildCloudUserPrompt(cleanSelection, surroundingContext)
        val requestJson = geminiJson.encodeToString(
            GeminiGenerateContentRequest(
                systemInstruction = GeminiContent(
                    parts = listOf(GeminiPart(text = resolvedInstruction))
                ),
                contents = listOf(
                    GeminiContent(
                        role = "user",
                        parts = listOf(GeminiPart(text = userPrompt))
                    )
                ),
                generationConfig = GeminiGenerationConfig(
                    temperature = 0.2,
                    maxOutputTokens = 256
                )
            )
        )

        return withContext(Dispatchers.IO) {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(endpointUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = connectTimeoutMs
                    readTimeout = readTimeoutMs
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    setRequestProperty("x-goog-api-key", trimmedKey)
                }

                OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(requestJson)
                    writer.flush()
                }

                val responseCode = connection.responseCode
                val responseBody = readResponseBody(connection, responseCode)

                if (responseCode in 200..299) {
                    parseSuccessResponse(responseBody)
                } else {
                    mapHttpError(responseCode, responseBody)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SocketTimeoutException) {
                logger("Gemini Cloud API timed out", e)
                GeminiDescriptionResult.Error(
                    kind = GeminiErrorKind.NETWORK_ERROR,
                    detail = e.localizedMessage
                )
            } catch (e: IOException) {
                logger("Gemini Cloud API network error", e)
                GeminiDescriptionResult.Error(
                    kind = GeminiErrorKind.NETWORK_ERROR,
                    detail = e.localizedMessage
                )
            } catch (e: Exception) {
                logger("Gemini Cloud API unexpected error", e)
                GeminiDescriptionResult.Error(
                    kind = GeminiErrorKind.GENERIC,
                    detail = e.localizedMessage
                )
            } finally {
                connection?.disconnect()
            }
        }
    }

    private fun readResponseBody(connection: HttpURLConnection, responseCode: Int): String {
        val stream = if (responseCode in 200..299) {
            connection.inputStream
        } else {
            connection.errorStream
        } ?: return ""
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    companion object {
        private const val TAG = "HttpGeminiClient"
        const val DEFAULT_MODEL = "gemini-2.5-flash"
        const val DEFAULT_ENDPOINT_URL =
            "https://generativelanguage.googleapis.com/v1beta/models/$DEFAULT_MODEL:generateContent"
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 30_000

        private val geminiJson = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        internal fun parseSuccessResponse(responseBody: String): GeminiDescriptionResult {
            if (responseBody.isBlank()) {
                return GeminiDescriptionResult.Error(GeminiErrorKind.EMPTY_RESPONSE)
            }
            return try {
                val parsed = geminiJson.decodeFromString<GeminiGenerateContentResponse>(responseBody)
                val rawText = parsed.candidates
                    .firstOrNull()
                    ?.content
                    ?.parts
                    ?.joinToString("\n") { it.text }
                    .orEmpty()
                val cleaned = GeminiPromptBuilder.sanitizeGeneratedDescription(rawText)
                if (cleaned.isEmpty()) {
                    GeminiDescriptionResult.Error(GeminiErrorKind.EMPTY_RESPONSE)
                } else {
                    GeminiDescriptionResult.Success(
                        text = cleaned,
                        source = DescriptionSource.CLOUD
                    )
                }
            } catch (e: Exception) {
                GeminiDescriptionResult.Error(
                    kind = GeminiErrorKind.GENERIC,
                    detail = e.localizedMessage
                )
            }
        }

        internal fun mapHttpError(responseCode: Int, responseBody: String): GeminiDescriptionResult {
            val apiError = runCatching {
                geminiJson.decodeFromString<GeminiGenerateContentResponse>(responseBody).error
            }.getOrNull()
            val detail = apiError?.message?.takeIf { it.isNotBlank() }
                ?: "HTTP $responseCode"

            val kind = when {
                responseCode == 401 || responseCode == 403 -> GeminiErrorKind.INVALID_API_KEY
                responseCode == 400 && (
                    detail.contains("API key", ignoreCase = true) ||
                        detail.contains("API_KEY", ignoreCase = true)
                    ) -> GeminiErrorKind.INVALID_API_KEY
                responseCode == 429 -> GeminiErrorKind.RATE_LIMITED
                responseCode in 500..599 -> GeminiErrorKind.NETWORK_ERROR
                else -> GeminiErrorKind.GENERIC
            }
            return GeminiDescriptionResult.Error(kind = kind, detail = detail)
        }
    }
}

interface GeminiDescriptionGenerator {
    suspend fun generateDescription(
        selectedText: String,
        surroundingContext: String?,
        provider: GeminiProvider,
        apiKey: String,
        systemInstruction: String = GeminiPromptBuilder.DEFAULT_SYSTEM_INSTRUCTION
    ): GeminiDescriptionResult

    suspend fun warmupOnDeviceIfNeeded(provider: GeminiProvider) {}
    fun close() {}
}

class HybridGeminiDescriptionGenerator(
    private val onDeviceClient: MlKitPromptClient = DefaultMlKitPromptClient(),
    private val cloudClient: CloudGeminiDescriptionClient = HttpGeminiDescriptionClient()
) : GeminiDescriptionGenerator {

    override suspend fun generateDescription(
        selectedText: String,
        surroundingContext: String?,
        provider: GeminiProvider,
        apiKey: String,
        systemInstruction: String
    ): GeminiDescriptionResult {
        val cleanSelection = selectedText.trim()
        if (cleanSelection.isEmpty()) {
            return GeminiDescriptionResult.Error(GeminiErrorKind.EMPTY_SELECTION)
        }

        val resolvedInstruction = GeminiPromptBuilder.resolveSystemInstruction(systemInstruction)

        return when (provider) {
            GeminiProvider.ON_DEVICE -> {
                onDeviceClient.generateDescription(
                    selectedText = cleanSelection,
                    surroundingContext = surroundingContext,
                    systemInstruction = resolvedInstruction
                )
            }
            GeminiProvider.CLOUD -> {
                cloudClient.generateDescription(
                    selectedText = cleanSelection,
                    surroundingContext = surroundingContext,
                    apiKey = apiKey,
                    systemInstruction = resolvedInstruction
                )
            }
            GeminiProvider.AUTO -> {
                if (apiKey.trim().isNotEmpty()) {
                    val cloudResult = cloudClient.generateDescription(
                        selectedText = cleanSelection,
                        surroundingContext = surroundingContext,
                        apiKey = apiKey,
                        systemInstruction = resolvedInstruction
                    )
                    if (cloudResult is GeminiDescriptionResult.Success) {
                        cloudResult
                    } else {
                        val onDeviceResult = onDeviceClient.generateDescription(
                            selectedText = cleanSelection,
                            surroundingContext = surroundingContext,
                            systemInstruction = resolvedInstruction
                        )
                        if (onDeviceResult is GeminiDescriptionResult.Success) {
                            onDeviceResult
                        } else {
                            cloudResult
                        }
                    }
                } else {
                    onDeviceClient.generateDescription(
                        selectedText = cleanSelection,
                        surroundingContext = surroundingContext,
                        systemInstruction = resolvedInstruction
                    )
                }
            }
        }
    }

    override suspend fun warmupOnDeviceIfNeeded(provider: GeminiProvider) {
        if (provider == GeminiProvider.ON_DEVICE || provider == GeminiProvider.AUTO) {
            onDeviceClient.warmup()
        }
    }

    override fun close() {
        onDeviceClient.close()
    }
}
