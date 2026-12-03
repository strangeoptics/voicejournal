package com.example.voicejournal.util

import android.speech.SpeechRecognizer
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.IOException
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.Base64
import java.util.Locale

@Serializable
internal data class GoogleSpeechRequest(
    val config: RecognitionConfig,
    val audio: RecognitionAudio
)

@Serializable
internal data class RecognitionConfig(
    val encoding: String,
    val sampleRateHertz: Int,
    val languageCode: String
)

@Serializable
internal data class RecognitionAudio(
    val content: String
)

@Serializable
internal data class GoogleSpeechResponse(
    val results: List<SpeechRecognitionResult> = emptyList()
)

@Serializable
internal data class SpeechRecognitionResult(
    val alternatives: List<SpeechRecognitionAlternative> = emptyList()
)

@Serializable
internal data class SpeechRecognitionAlternative(
    val transcript: String = ""
)

sealed interface GoogleCloudSpeechResult {
    data class Success(val transcript: String) : GoogleCloudSpeechResult
    data object NoMatch : GoogleCloudSpeechResult
    data class RetryableError(
        val errorCode: Int,
        val reason: String
    ) : GoogleCloudSpeechResult

    data class NonRetryableError(
        val errorCode: Int,
        val httpCode: Int? = null,
        val reason: String
    ) : GoogleCloudSpeechResult
}

interface CloudSpeechTranscriber {
    suspend fun transcribe(
        pcmAudio: ByteArray,
        sampleRateHertz: Int,
        languageCode: String,
        apiKey: String
    ): GoogleCloudSpeechResult
}

class HttpGoogleCloudSpeechClient(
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
) : CloudSpeechTranscriber {

    override suspend fun transcribe(
        pcmAudio: ByteArray,
        sampleRateHertz: Int,
        languageCode: String,
        apiKey: String
    ): GoogleCloudSpeechResult {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isEmpty()) {
            return GoogleCloudSpeechResult.NonRetryableError(
                errorCode = SpeechRecognizer.ERROR_NETWORK,
                reason = "Missing Google Cloud API key"
            )
        }
        if (pcmAudio.isEmpty()) {
            return GoogleCloudSpeechResult.NonRetryableError(
                errorCode = SpeechRecognizer.ERROR_AUDIO,
                reason = "Empty audio payload"
            )
        }

        val base64Audio = Base64.getEncoder().encodeToString(pcmAudio)
        val requestPayload = speechJson.encodeToString(
            GoogleSpeechRequest(
                config = RecognitionConfig(
                    encoding = "LINEAR16",
                    sampleRateHertz = sampleRateHertz,
                    languageCode = languageCode
                ),
                audio = RecognitionAudio(content = base64Audio)
            )
        )

        return try {
            val httpResult = withContext(Dispatchers.IO) {
                val connection = (URL(endpointUrl).openConnection() as HttpURLConnection)
                try {
                    connection.requestMethod = "POST"
                    connection.connectTimeout = connectTimeoutMs
                    connection.readTimeout = readTimeoutMs
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    connection.setRequestProperty("X-Goog-Api-Key", trimmedKey)

                    connection.outputStream.use { os ->
                        OutputStreamWriter(os, Charsets.UTF_8).use { osw ->
                            osw.write(requestPayload)
                        }
                    }

                    val responseCode = connection.responseCode
                    val body = if (responseCode == HttpURLConnection.HTTP_OK) {
                        connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    } else {
                        connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                    }
                    responseCode to body
                } finally {
                    connection.disconnect()
                }
            }

            val (responseCode, body) = httpResult
            if (responseCode == HttpURLConnection.HTTP_OK) {
                val transcript = parseTranscript(body)
                if (transcript.isNotEmpty()) {
                    GoogleCloudSpeechResult.Success(capitalizeFirstLetter(transcript))
                } else {
                    GoogleCloudSpeechResult.NoMatch
                }
            } else {
                logger("Google API Error: $responseCode - $body", null)
                classifyHttpError(responseCode, body)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocketTimeoutException) {
            logger("Timeout sending audio to Google Cloud", e)
            GoogleCloudSpeechResult.RetryableError(
                errorCode = SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                reason = "Socket timeout"
            )
        } catch (e: IOException) {
            logger("Network error sending audio to Google Cloud", e)
            GoogleCloudSpeechResult.RetryableError(
                errorCode = SpeechRecognizer.ERROR_NETWORK,
                reason = e.javaClass.simpleName
            )
        } catch (e: SerializationException) {
            logger("Invalid response JSON from Google Cloud", e)
            GoogleCloudSpeechResult.NonRetryableError(
                errorCode = SpeechRecognizer.ERROR_SERVER,
                reason = "Invalid JSON response"
            )
        } catch (e: Exception) {
            logger("Unexpected error sending to Google Cloud", e)
            GoogleCloudSpeechResult.RetryableError(
                errorCode = SpeechRecognizer.ERROR_NETWORK,
                reason = e.localizedMessage ?: e.javaClass.simpleName
            )
        }
    }

    companion object {
        private const val TAG = "GoogleCloudSpeechClient"
        const val DEFAULT_ENDPOINT_URL = "https://speech.googleapis.com/v1/speech:recognize"
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000

        private val speechJson = Json {
            ignoreUnknownKeys = true
        }

        internal fun classifyHttpError(responseCode: Int, errorBody: String): GoogleCloudSpeechResult {
            val detail = errorBody.take(160).trim()
            val reason = if (detail.isNotEmpty()) "HTTP $responseCode: $detail" else "HTTP $responseCode"
            return when {
                responseCode == 408 -> GoogleCloudSpeechResult.RetryableError(
                    errorCode = SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                    reason = reason
                )
                responseCode == 429 || responseCode in 500..599 -> GoogleCloudSpeechResult.RetryableError(
                    errorCode = SpeechRecognizer.ERROR_SERVER,
                    reason = reason
                )
                else -> GoogleCloudSpeechResult.NonRetryableError(
                    errorCode = SpeechRecognizer.ERROR_NETWORK,
                    httpCode = responseCode,
                    reason = reason
                )
            }
        }

        internal fun parseTranscript(responseJson: String): String {
            val response = speechJson.decodeFromString<GoogleSpeechResponse>(responseJson)
            return response.results
                .mapNotNull { result ->
                    result.alternatives
                        .firstOrNull()
                        ?.transcript
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                }
                .joinToString(" ")
        }

        internal fun capitalizeFirstLetter(text: String, locale: Locale = Locale.getDefault()): String {
            return text.replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() }
        }
    }
}
