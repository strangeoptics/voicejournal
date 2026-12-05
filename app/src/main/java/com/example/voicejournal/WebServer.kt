package com.example.voicejournal

import com.example.voicejournal.data.Category
import com.example.voicejournal.data.CreateJournalEntryDto
import com.example.voicejournal.data.EntryWithCategories
import com.example.voicejournal.data.GeminiDescribeRequestDto
import com.example.voicejournal.data.GeminiDescribeResponseDto
import com.example.voicejournal.data.GeminiErrorResponseDto
import com.example.voicejournal.data.GlossaryEntry
import com.example.voicejournal.data.GlossaryUtils
import com.example.voicejournal.data.JournalEntry
import com.example.voicejournal.data.JournalEntryDto
import com.example.voicejournal.data.JournalRepository
import com.example.voicejournal.data.SettingsRepository
import com.example.voicejournal.data.UpsertGlossaryEntryDto
import com.example.voicejournal.data.toDto
import com.example.voicejournal.util.GeminiDescriptionGenerator
import com.example.voicejournal.util.GeminiDescriptionResult
import com.example.voicejournal.util.GeminiErrorKind
import com.example.voicejournal.util.GeminiPromptBuilder
import com.example.voicejournal.util.TimeZoneUtils
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.engine.ApplicationEngine
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.request.ContentTransformationException
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.routing
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.time.ZoneId
import java.util.UUID

internal interface WebServerDataSource {
    suspend fun getAllCategoriesList(): List<Category>
    suspend fun getPaginatedEntries(
        limit: Int,
        offset: Int,
        query: String? = null
    ): List<EntryWithCategories>
    suspend fun getPaginatedEntriesForCategory(
        categoryId: Int,
        limit: Int,
        offset: Int,
        query: String? = null
    ): List<EntryWithCategories>
    suspend fun getEntryById(id: UUID): EntryWithCategories?
    suspend fun getEntryByIdIncludingDeleted(id: UUID): EntryWithCategories?
    suspend fun getCategoriesByIds(ids: List<Int>): List<Category>
    suspend fun insert(entry: JournalEntry, categories: List<Category>)
    fun notifyEntryCreated(entryId: UUID)
    suspend fun update(entry: JournalEntry, categories: List<Category>)
    suspend fun softDeleteEntry(entryId: UUID)
    suspend fun restoreEntry(entryId: UUID)
    suspend fun getAllGlossaryEntriesList(): List<GlossaryEntry>
    suspend fun getGlossaryEntryById(id: UUID): GlossaryEntry?
    suspend fun saveGlossaryEntry(
        term: String,
        description: String,
        aliases: String = "",
        existingId: UUID? = null
    ): GlossaryEntry
    suspend fun deleteGlossaryEntry(id: UUID)
    fun isGeminiProxyEnabled(): Boolean = false
    suspend fun describeWithGemini(
        text: String,
        surroundingContext: String? = null
    ): GeminiDescriptionResult = GeminiDescriptionResult.Error(GeminiErrorKind.ON_DEVICE_UNAVAILABLE)
}

private class RepositoryWebServerDataSource(
    private val repository: JournalRepository,
    private val settingsRepository: SettingsRepository?,
    private val descriptionGenerator: GeminiDescriptionGenerator?
) : WebServerDataSource {
    override suspend fun getAllCategoriesList(): List<Category> =
        repository.getAllCategoriesList()

    override suspend fun getPaginatedEntries(
        limit: Int,
        offset: Int,
        query: String?
    ): List<EntryWithCategories> =
        repository.getPaginatedEntries(limit, offset, query)

    override suspend fun getPaginatedEntriesForCategory(
        categoryId: Int,
        limit: Int,
        offset: Int,
        query: String?
    ): List<EntryWithCategories> =
        repository.getPaginatedEntriesForCategory(categoryId, limit, offset, query)

    override suspend fun getEntryById(id: UUID): EntryWithCategories? =
        repository.getEntryById(id)

    override suspend fun getEntryByIdIncludingDeleted(id: UUID): EntryWithCategories? =
        repository.getEntryByIdIncludingDeleted(id)

    override suspend fun getCategoriesByIds(ids: List<Int>): List<Category> =
        repository.getCategoriesByIds(ids)

    override suspend fun insert(entry: JournalEntry, categories: List<Category>) {
        repository.insert(entry, categories)
    }

    override fun notifyEntryCreated(entryId: UUID) =
        repository.notifyEntryCreated(entryId)

    override suspend fun update(entry: JournalEntry, categories: List<Category>) =
        repository.update(entry, categories)

    override suspend fun softDeleteEntry(entryId: UUID) =
        repository.softDeleteEntry(entryId)

    override suspend fun restoreEntry(entryId: UUID) =
        repository.restoreEntries(setOf(entryId))

    override suspend fun getAllGlossaryEntriesList(): List<GlossaryEntry> =
        repository.getAllGlossaryEntriesList()

    override suspend fun getGlossaryEntryById(id: UUID): GlossaryEntry? =
        repository.getGlossaryEntryById(id)

    override suspend fun saveGlossaryEntry(
        term: String,
        description: String,
        aliases: String,
        existingId: UUID?
    ): GlossaryEntry = repository.saveGlossaryEntry(
        term = term,
        description = description,
        aliases = aliases,
        existingId = existingId
    )

    override suspend fun deleteGlossaryEntry(id: UUID) =
        repository.deleteGlossaryEntry(id)

    override fun isGeminiProxyEnabled(): Boolean =
        settingsRepository?.isWebServerGeminiProxyEnabled?.value == true &&
            descriptionGenerator != null

    override suspend fun describeWithGemini(
        text: String,
        surroundingContext: String?
    ): GeminiDescriptionResult {
        val settings = settingsRepository
            ?: return GeminiDescriptionResult.Error(GeminiErrorKind.ON_DEVICE_UNAVAILABLE)
        val generator = descriptionGenerator
            ?: return GeminiDescriptionResult.Error(GeminiErrorKind.ON_DEVICE_UNAVAILABLE)
        val effectiveContext = if (settings.geminiIncludeContext.value) {
            surroundingContext?.trim()?.takeIf { it.isNotEmpty() }?.take(WebServer.MAX_GEMINI_CONTEXT_LENGTH)
        } else {
            null
        }
        return generator.generateDescription(
            selectedText = text,
            surroundingContext = effectiveContext,
            provider = settings.geminiProvider.value,
            apiKey = settings.geminiApiKey.value,
            systemInstruction = GeminiPromptBuilder.resolveSystemInstruction(
                settings.geminiSystemPrompt.value
            )
        )
    }
}

class WebServer(
    private val repository: JournalRepository,
    private val settingsRepository: SettingsRepository? = null,
    private val descriptionGenerator: GeminiDescriptionGenerator? = null
) {

    companion object {
        const val DEFAULT_PORT = 8080
        const val DEFAULT_PAGE_SIZE = 10
        const val MAX_PAGE_SIZE = 500
        const val MAX_GEMINI_TEXT_LENGTH = 500
        const val MAX_GEMINI_CONTEXT_LENGTH = 600
    }

    @Volatile
    private var server: ApplicationEngine? = null

    val isRunning: Boolean
        get() = server != null

    @Synchronized
    fun start() {
        if (isRunning) return
        val dataSource = RepositoryWebServerDataSource(
            repository = repository,
            settingsRepository = settingsRepository,
            descriptionGenerator = descriptionGenerator
        )
        server = embeddedServer(Netty, port = DEFAULT_PORT) {
            configureWebServerApi(dataSource)
        }.start(wait = false)
    }

    @Synchronized
    fun stop() {
        server?.stop(1000, 2000)
        server = null
        runCatching { descriptionGenerator?.close() }
    }
}

internal fun Application.configureWebServerApi(dataSource: WebServerDataSource) {
    install(ContentNegotiation) {
        json(
            Json {
                encodeDefaults = true
                ignoreUnknownKeys = true
            }
        )
    }
    install(CORS) {
        anyHost()
        allowHeader(HttpHeaders.ContentType)
        allowMethod(HttpMethod.Options)
        allowMethod(HttpMethod.Get)
        allowMethod(HttpMethod.Post)
        allowMethod(HttpMethod.Put)
        allowMethod(HttpMethod.Patch)
        allowMethod(HttpMethod.Delete)
    }
    routing {
        get("/categories") {
            val categories = dataSource.getAllCategoriesList()
            call.respond(categories.map { it.toDto() })
        }
        get("/journalentries") {
            val page = (call.request.queryParameters["page"]?.toIntOrNull() ?: 1).coerceAtLeast(1)
            val pageSize = (call.request.queryParameters["pageSize"]?.toIntOrNull()
                ?: WebServer.DEFAULT_PAGE_SIZE).coerceIn(1, WebServer.MAX_PAGE_SIZE)
            val offset = computeSafeOffset(page, pageSize)
            val query = call.request.queryParameters["q"]?.trim()?.takeIf { it.isNotEmpty() }

            val entries = dataSource.getPaginatedEntries(pageSize, offset, query)
            call.respond(entries.map { it.toDto() })
        }
        get("/journalentries/category/{id}") {
            val id = call.parameters["id"]?.toIntOrNull()
            if (id == null) {
                call.respond(HttpStatusCode.BadRequest, "Invalid or missing category ID")
                return@get
            }

            val page = (call.request.queryParameters["page"]?.toIntOrNull() ?: 1).coerceAtLeast(1)
            val pageSize = (call.request.queryParameters["pageSize"]?.toIntOrNull()
                ?: WebServer.DEFAULT_PAGE_SIZE).coerceIn(1, WebServer.MAX_PAGE_SIZE)
            val offset = computeSafeOffset(page, pageSize)
            val query = call.request.queryParameters["q"]?.trim()?.takeIf { it.isNotEmpty() }

            val entries = dataSource.getPaginatedEntriesForCategory(id, pageSize, offset, query)
            call.respond(entries.map { it.toDto() })
        }
        get("/journalentries/{id}") {
            val id = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            if (id == null) {
                call.respond(HttpStatusCode.BadRequest, "Invalid or missing entry ID")
                return@get
            }

            val entry = dataSource.getEntryById(id)
            if (entry == null) {
                call.respond(HttpStatusCode.NotFound, "Entry not found")
                return@get
            }

            call.respond(entry.toDto())
        }
        post("/journalentries") {
            val createDto = try {
                call.receive<CreateJournalEntryDto>()
            } catch (e: Exception) {
                if (e is BadRequestException || e is ContentTransformationException || e is SerializationException) {
                    call.respond(HttpStatusCode.BadRequest, "Invalid journal entry payload")
                    return@post
                }
                throw e
            }

            if (createDto.stop_datetime != null && createDto.stop_datetime < createDto.start_datetime) {
                call.respond(
                    HttpStatusCode.BadRequest,
                    "stop_datetime must not be earlier than start_datetime"
                )
                return@post
            }

            val entry = JournalEntry(
                content = createDto.content,
                start_datetime = createDto.start_datetime,
                stop_datetime = createDto.stop_datetime,
                hasImage = createDto.hasImage,
                checked = createDto.checked,
                zoneId = TimeZoneUtils.sanitizeZoneId(createDto.zoneId) ?: ZoneId.systemDefault().id
            )

            val categories = dataSource.getCategoriesByIds(createDto.categoryIds)
            dataSource.insert(entry, categories)
            dataSource.notifyEntryCreated(entry.id)

            val newEntry = dataSource.getEntryById(entry.id)
            if (newEntry != null) {
                call.respond(HttpStatusCode.Created, newEntry.toDto())
            } else {
                call.respond(
                    HttpStatusCode.InternalServerError,
                    "Could not retrieve the newly created entry."
                )
            }
        }
        put("/journalentries/{id}") {
            val id = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            if (id == null) {
                call.respond(HttpStatusCode.BadRequest, "Invalid or missing entry ID")
                return@put
            }

            val journalEntryDto = try {
                call.receive<JournalEntryDto>()
            } catch (e: Exception) {
                if (e is BadRequestException || e is ContentTransformationException || e is SerializationException) {
                    call.respond(HttpStatusCode.BadRequest, "Invalid journal entry payload")
                    return@put
                }
                throw e
            }

            if (journalEntryDto.stop_datetime != null && journalEntryDto.stop_datetime < journalEntryDto.start_datetime) {
                call.respond(
                    HttpStatusCode.BadRequest,
                    "stop_datetime must not be earlier than start_datetime"
                )
                return@put
            }

            val existingEntry = dataSource.getEntryById(id)
            if (existingEntry == null) {
                call.respond(HttpStatusCode.NotFound, "Entry not found")
                return@put
            }

            val resolvedZoneId = if (journalEntryDto.zoneId != null) {
                TimeZoneUtils.sanitizeZoneId(journalEntryDto.zoneId) ?: existingEntry.entry.zoneId
            } else {
                existingEntry.entry.zoneId
            }

            val entry = JournalEntry(
                id = id,
                content = journalEntryDto.content,
                start_datetime = journalEntryDto.start_datetime,
                stop_datetime = journalEntryDto.stop_datetime,
                hasImage = journalEntryDto.hasImage,
                checked = journalEntryDto.checked,
                zoneId = resolvedZoneId
            )
            val categories = dataSource.getCategoriesByIds(journalEntryDto.categoryIds)
            dataSource.update(entry, categories)
            val updatedEntry = dataSource.getEntryById(id)
            if (updatedEntry != null) {
                call.respond(HttpStatusCode.OK, updatedEntry.toDto())
            } else {
                call.respond(
                    HttpStatusCode.InternalServerError,
                    "Could not retrieve the updated entry."
                )
            }
        }
        delete("/journalentries/{id}") {
            val id = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            if (id == null) {
                call.respond(HttpStatusCode.BadRequest, "Invalid or missing entry ID")
                return@delete
            }

            val entryWithCategories = dataSource.getEntryById(id)
            if (entryWithCategories == null) {
                call.respond(HttpStatusCode.NotFound, "Entry not found")
                return@delete
            }

            dataSource.softDeleteEntry(entryWithCategories.entry.id)
            call.respond(HttpStatusCode.NoContent)
        }
        post("/journalentries/{id}/restore") {
            val id = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            if (id == null) {
                call.respond(HttpStatusCode.BadRequest, "Invalid or missing entry ID")
                return@post
            }

            val deletedEntry = dataSource.getEntryByIdIncludingDeleted(id)
            if (deletedEntry == null || deletedEntry.entry.deletedAt == null) {
                call.respond(HttpStatusCode.NotFound, "Deleted entry not found")
                return@post
            }

            dataSource.restoreEntry(deletedEntry.entry.id)
            val restoredEntry = dataSource.getEntryById(deletedEntry.entry.id)
            if (restoredEntry != null) {
                call.respond(HttpStatusCode.OK, restoredEntry.toDto())
            } else {
                call.respond(
                    HttpStatusCode.InternalServerError,
                    "Could not retrieve the restored entry."
                )
            }
        }
        get("/glossary") {
            val query = call.request.queryParameters["q"]?.trim()?.takeIf { it.isNotEmpty() }
            val entries = dataSource.getAllGlossaryEntriesList()
            val filtered = if (query == null) {
                entries
            } else {
                val normalizedQuery = GlossaryUtils.normalizeKey(query)
                val lowerQuery = query.lowercase()
                entries.filter { entry ->
                    entry.normalizedTerm.contains(normalizedQuery) ||
                        entry.term.lowercase().contains(lowerQuery) ||
                        GlossaryUtils.normalizeKey(entry.aliases).contains(normalizedQuery) ||
                        entry.aliases.lowercase().contains(lowerQuery) ||
                        entry.description.lowercase().contains(lowerQuery)
                }
            }
            call.respond(filtered.map { it.toDto() })
        }
        get("/glossary/{id}") {
            val id = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            if (id == null) {
                call.respond(HttpStatusCode.BadRequest, "Invalid or missing glossary ID")
                return@get
            }
            val entry = dataSource.getGlossaryEntryById(id)
            if (entry == null) {
                call.respond(HttpStatusCode.NotFound, "Glossary entry not found")
                return@get
            }
            call.respond(entry.toDto())
        }
        post("/glossary") {
            val dto = try {
                call.receive<UpsertGlossaryEntryDto>()
            } catch (e: Exception) {
                if (e is BadRequestException || e is ContentTransformationException || e is SerializationException) {
                    call.respond(HttpStatusCode.BadRequest, "Invalid glossary entry payload")
                    return@post
                }
                throw e
            }
            if (GlossaryUtils.displayTerm(dto.term).isEmpty() || dto.description.isBlank()) {
                call.respond(HttpStatusCode.BadRequest, "Term and description must not be blank")
                return@post
            }
            val saved = dataSource.saveGlossaryEntry(
                term = dto.term,
                description = dto.description,
                aliases = dto.aliases,
                existingId = null
            )
            call.respond(HttpStatusCode.Created, saved.toDto())
        }
        put("/glossary/{id}") {
            val id = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            if (id == null) {
                call.respond(HttpStatusCode.BadRequest, "Invalid or missing glossary ID")
                return@put
            }
            val dto = try {
                call.receive<UpsertGlossaryEntryDto>()
            } catch (e: Exception) {
                if (e is BadRequestException || e is ContentTransformationException || e is SerializationException) {
                    call.respond(HttpStatusCode.BadRequest, "Invalid glossary entry payload")
                    return@put
                }
                throw e
            }
            if (GlossaryUtils.displayTerm(dto.term).isEmpty() || dto.description.isBlank()) {
                call.respond(HttpStatusCode.BadRequest, "Term and description must not be blank")
                return@put
            }
            val existing = dataSource.getGlossaryEntryById(id)
            if (existing == null) {
                call.respond(HttpStatusCode.NotFound, "Glossary entry not found")
                return@put
            }
            val saved = dataSource.saveGlossaryEntry(
                term = dto.term,
                description = dto.description,
                aliases = dto.aliases,
                existingId = id
            )
            call.respond(HttpStatusCode.OK, saved.toDto())
        }
        delete("/glossary/{id}") {
            val id = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            if (id == null) {
                call.respond(HttpStatusCode.BadRequest, "Invalid or missing glossary ID")
                return@delete
            }
            val existing = dataSource.getGlossaryEntryById(id)
            if (existing == null) {
                call.respond(HttpStatusCode.NotFound, "Glossary entry not found")
                return@delete
            }
            dataSource.deleteGlossaryEntry(id)
            call.respond(HttpStatusCode.NoContent)
        }
        post("/gemini/describe") {
            if (!dataSource.isGeminiProxyEnabled()) {
                call.respond(
                    HttpStatusCode.Forbidden,
                    GeminiErrorResponseDto(
                        errorKind = "PROXY_DISABLED",
                        message = "Der Gemini-Proxy ist in den Webserver-Einstellungen der Android-App deaktiviert."
                    )
                )
                return@post
            }

            val dto = try {
                call.receive<GeminiDescribeRequestDto>()
            } catch (e: Exception) {
                if (e is BadRequestException || e is ContentTransformationException || e is SerializationException) {
                    call.respond(
                        HttpStatusCode.BadRequest,
                        GeminiErrorResponseDto(
                            errorKind = "INVALID_REQUEST",
                            message = "Ungültige Gemini-Anfrage."
                        )
                    )
                    return@post
                }
                throw e
            }

            val cleanText = dto.text.trim().take(WebServer.MAX_GEMINI_TEXT_LENGTH)
            if (cleanText.isEmpty()) {
                call.respond(
                    HttpStatusCode.BadRequest,
                    GeminiErrorResponseDto(
                        errorKind = GeminiErrorKind.EMPTY_SELECTION.name,
                        message = "Bitte zuerst einen Begriff oder Text eingeben."
                    )
                )
                return@post
            }

            val cleanContext = dto.surroundingContext
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.take(WebServer.MAX_GEMINI_CONTEXT_LENGTH)

            when (val result = dataSource.describeWithGemini(cleanText, cleanContext)) {
                is GeminiDescriptionResult.Success -> {
                    call.respond(
                        HttpStatusCode.OK,
                        GeminiDescribeResponseDto(
                            description = result.text,
                            source = result.source.name
                        )
                    )
                }
                is GeminiDescriptionResult.Error -> {
                    val (status, errorBody) = mapGeminiErrorToHttpResponse(result)
                    call.respond(status, errorBody)
                }
            }
        }
    }
}

internal fun mapGeminiErrorToHttpResponse(
    error: GeminiDescriptionResult.Error
): Pair<HttpStatusCode, GeminiErrorResponseDto> {
    val status = when (error.kind) {
        GeminiErrorKind.EMPTY_SELECTION -> HttpStatusCode.BadRequest
        GeminiErrorKind.MISSING_API_KEY,
        GeminiErrorKind.INVALID_API_KEY,
        GeminiErrorKind.ON_DEVICE_UNAVAILABLE,
        GeminiErrorKind.ON_DEVICE_DOWNLOADABLE,
        GeminiErrorKind.ON_DEVICE_DOWNLOADING -> HttpStatusCode.ServiceUnavailable
        GeminiErrorKind.RATE_LIMITED,
        GeminiErrorKind.ON_DEVICE_QUOTA_EXCEEDED -> HttpStatusCode.TooManyRequests
        GeminiErrorKind.NETWORK_ERROR,
        GeminiErrorKind.EMPTY_RESPONSE,
        GeminiErrorKind.GENERIC -> HttpStatusCode.BadGateway
    }
    val message = when (error.kind) {
        GeminiErrorKind.EMPTY_SELECTION ->
            "Bitte zuerst einen Begriff oder Text eingeben."
        GeminiErrorKind.MISSING_API_KEY ->
            "Gemini-API-Key fehlt in den Einstellungen der Android-App."
        GeminiErrorKind.ON_DEVICE_UNAVAILABLE ->
            "Gemini Nano ist auf dem Smartphone nicht verfügbar. Bitte in den App-Einstellungen Cloud-Modus oder einen API-Key konfigurieren."
        GeminiErrorKind.ON_DEVICE_DOWNLOADABLE ->
            "Das Gemini-Nano-Modell wurde auf dem Smartphone noch nicht heruntergeladen."
        GeminiErrorKind.ON_DEVICE_DOWNLOADING ->
            "Das Gemini-Nano-Modell wird auf dem Smartphone gerade heruntergeladen. Bitte kurz warten."
        GeminiErrorKind.ON_DEVICE_QUOTA_EXCEEDED ->
            "Das On-Device-KI-Kontingent wurde vorübergehend erreicht. Bitte später erneut versuchen."
        GeminiErrorKind.NETWORK_ERROR ->
            "Netzwerkfehler bei Gemini. Bitte Verbindung des Smartphones prüfen."
        GeminiErrorKind.INVALID_API_KEY ->
            "Ungültiger Gemini-API-Key. Bitte in den Einstellungen der Android-App prüfen."
        GeminiErrorKind.RATE_LIMITED ->
            "Gemini-API-Limit erreicht. Bitte kurz warten und erneut versuchen."
        GeminiErrorKind.EMPTY_RESPONSE ->
            "Gemini hat keine Antwort geliefert. Bitte erneut versuchen."
        GeminiErrorKind.GENERIC ->
            error.detail?.takeIf { it.isNotBlank() } ?: "Beschreibung konnte nicht erstellt werden."
    }
    return status to GeminiErrorResponseDto(
        errorKind = error.kind.name,
        message = message
    )
}

internal fun computeSafeOffset(page: Int, pageSize: Int): Int {
    val safePage = page.coerceAtLeast(1).toLong()
    val safePageSize = pageSize.coerceAtLeast(1).toLong()
    return ((safePage - 1L) * safePageSize).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
}

internal fun EntryWithCategories.toDto(): JournalEntryDto {
    return JournalEntryDto(
        id = entry.id,
        content = entry.content,
        start_datetime = entry.start_datetime,
        stop_datetime = entry.stop_datetime,
        hasImage = entry.hasImage,
        checked = entry.checked,
        categoryIds = categories.map { it.id },
        zoneId = entry.zoneId
    )
}
