package com.example.voicejournal

import com.example.voicejournal.data.Category
import com.example.voicejournal.data.CategoryDto
import com.example.voicejournal.data.CreateJournalEntryDto
import com.example.voicejournal.data.EntryWithCategories
import com.example.voicejournal.data.GeminiDescribeRequestDto
import com.example.voicejournal.data.GeminiDescribeResponseDto
import com.example.voicejournal.data.GeminiErrorResponseDto
import com.example.voicejournal.data.GlossaryEntry
import com.example.voicejournal.data.GlossaryEntryDto
import com.example.voicejournal.data.GlossaryUtils
import com.example.voicejournal.data.JournalEntry
import com.example.voicejournal.data.JournalEntryDto
import com.example.voicejournal.data.UpsertGlossaryEntryDto
import com.example.voicejournal.util.DescriptionSource
import com.example.voicejournal.util.GeminiDescriptionResult
import com.example.voicejournal.util.GeminiErrorKind
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.UUID

/**
 * Verifies that the embedded Ktor REST API ([WebServer]) and its Kotlin DTOs stay in sync
 * with the shared OpenAPI contract (`api/openapi.yaml`) consumed by the Node.js web client.
 */
class WebServerContractTest {

    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = false
    }

    @Test
    fun openApiSchemasMatchKotlinDtoDescriptors() {
        val yamlLines = resolveOpenApiFile().readLines()

        assertDtoMatchesOpenApiSchema(
            yamlLines = yamlLines,
            schemaName = "CategoryDto",
            descriptor = CategoryDto.serializer().descriptor
        )
        assertDtoMatchesOpenApiSchema(
            yamlLines = yamlLines,
            schemaName = "JournalEntryDto",
            descriptor = JournalEntryDto.serializer().descriptor
        )
        assertDtoMatchesOpenApiSchema(
            yamlLines = yamlLines,
            schemaName = "CreateJournalEntryDto",
            descriptor = CreateJournalEntryDto.serializer().descriptor
        )
        assertDtoMatchesOpenApiSchema(
            yamlLines = yamlLines,
            schemaName = "GlossaryEntryDto",
            descriptor = GlossaryEntryDto.serializer().descriptor
        )
        assertDtoMatchesOpenApiSchema(
            yamlLines = yamlLines,
            schemaName = "UpsertGlossaryEntryDto",
            descriptor = UpsertGlossaryEntryDto.serializer().descriptor
        )
        assertDtoMatchesOpenApiSchema(
            yamlLines = yamlLines,
            schemaName = "GeminiDescribeRequestDto",
            descriptor = GeminiDescribeRequestDto.serializer().descriptor
        )
        assertDtoMatchesOpenApiSchema(
            yamlLines = yamlLines,
            schemaName = "GeminiDescribeResponseDto",
            descriptor = GeminiDescribeResponseDto.serializer().descriptor
        )
        assertDtoMatchesOpenApiSchema(
            yamlLines = yamlLines,
            schemaName = "GeminiErrorResponseDto",
            descriptor = GeminiErrorResponseDto.serializer().descriptor
        )
    }

    @Test
    fun openApiPageSizeLimitMatchesWebServerConstant() {
        val yamlLines = resolveOpenApiFile().readLines()
        val openApiMaxPageSize = parsePageSizeMaximum(yamlLines)
        assertEquals(
            "PageSizeParam maximum in api/openapi.yaml must match WebServer.MAX_PAGE_SIZE",
            WebServer.MAX_PAGE_SIZE,
            openApiMaxPageSize
        )
    }

    @Test
    fun openApiPathsMatchImplementedRoutes() {
        val yamlLines = resolveOpenApiFile().readLines()
        val expectedPaths = mapOf(
            "/categories" to setOf("get"),
            "/journalentries" to setOf("get", "post"),
            "/journalentries/category/{id}" to setOf("get"),
            "/journalentries/{id}" to setOf("get", "put", "delete"),
            "/journalentries/{id}/restore" to setOf("post"),
            "/glossary" to setOf("get", "post"),
            "/glossary/{id}" to setOf("get", "put", "delete"),
            "/gemini/describe" to setOf("post")
        )
        assertEquals(expectedPaths, parseOpenApiPaths(yamlLines))
    }

    @Test
    fun getCategories_returnsCategoryDtoMatchingOpenApiContract() = testApplication {
        val yamlLines = resolveOpenApiFile().readLines()
        val expectedKeys = parseSchemaProperties(yamlLines, "CategoryDto")
        val fakeDataSource = FakeWebServerDataSource()

        application {
            configureWebServerApi(fakeDataSource)
        }

        val response = client.get("/categories")
        assertEquals(HttpStatusCode.OK, response.status)

        val payload = json.parseToJsonElement(response.bodyAsText()).jsonArray
        assertEquals(2, payload.size)
        payload.forEach { element ->
            assertEquals(expectedKeys, element.jsonObject.keys)
        }
    }

    @Test
    fun getJournalEntries_clampsPageSizeAndMatchesOpenApiContract() = testApplication {
        val yamlLines = resolveOpenApiFile().readLines()
        val expectedKeys = parseSchemaProperties(yamlLines, "JournalEntryDto")
        val fakeDataSource = FakeWebServerDataSource()

        application {
            configureWebServerApi(fakeDataSource)
        }

        val response = client.get("/journalentries?page=1&pageSize=10000")
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(WebServer.MAX_PAGE_SIZE, fakeDataSource.lastLimit)
        assertEquals(0, fakeDataSource.lastOffset)

        val entries = json.parseToJsonElement(response.bodyAsText()).jsonArray
        assertEquals(1, entries.size)
        assertEquals(expectedKeys, entries.first().jsonObject.keys)

        val categoryResponse = client.get("/journalentries/category/1?page=2&pageSize=25")
        assertEquals(HttpStatusCode.OK, categoryResponse.status)
        assertEquals(1, fakeDataSource.lastCategoryId)
        assertEquals(25, fakeDataSource.lastLimit)
        assertEquals(25, fakeDataSource.lastOffset)

        // Very large page number does not wrap around to a negative offset
        val hugePageResponse = client.get("/journalentries?page=2147483647&pageSize=500")
        assertEquals(HttpStatusCode.OK, hugePageResponse.status)
        assertEquals(Int.MAX_VALUE, fakeDataSource.lastOffset)

        val invalidCategoryResponse = client.get("/journalentries/category/not-a-number")
        assertEquals(HttpStatusCode.BadRequest, invalidCategoryResponse.status)
    }

    @Test
    fun getJournalEntries_supportsOptionalSearchQueryInAllCategoriesAndRecycleBin() = testApplication {
        val yamlLines = resolveOpenApiFile().readLines()
        val searchParamBlock = extractIndentedBlock(yamlLines, "    SearchQueryParam:")
        assertTrue(
            "SearchQueryParam in api/openapi.yaml must declare query parameter name 'q'",
            searchParamBlock.any { it.trim() == "name: q" }
        )

        val fakeDataSource = FakeWebServerDataSource().apply {
            insert(
                entry = JournalEntry(
                    id = UUID.fromString("22222222-2222-2222-2222-222222222222"),
                    content = "Äpfel und Brötchen kaufen",
                    start_datetime = 1720001000000L,
                    stop_datetime = null,
                    hasImage = false,
                    checked = false,
                    zoneId = "Europe/Berlin"
                ),
                categories = listOf(getCategoriesByIds(listOf(2)).first())
            )
            insert(
                entry = JournalEntry(
                    id = UUID.fromString("33333333-3333-3333-3333-333333333333"),
                    content = "Gelöschte Urlaubsnotiz",
                    start_datetime = 1720002000000L,
                    stop_datetime = null,
                    hasImage = false,
                    checked = false,
                    zoneId = "Europe/Berlin",
                    deletedAt = 1720003000000L
                ),
                categories = listOf(getCategoriesByIds(listOf(1)).first())
            )
        }

        application {
            configureWebServerApi(fakeDataSource)
        }

        // Blank q is treated as unfiltered (null)
        val blankQueryResponse = client.get("/journalentries?q=%20%20&page=1&pageSize=10")
        assertEquals(HttpStatusCode.OK, blankQueryResponse.status)
        assertNull(fakeDataSource.lastQuery)
        assertEquals(2, json.parseToJsonElement(blankQueryResponse.bodyAsText()).jsonArray.size)

        // All active entries search (trimmed & case-insensitive)
        val allSearchResponse = client.get("/journalentries?q=%20äpfel%20&page=1&pageSize=10")
        assertEquals(HttpStatusCode.OK, allSearchResponse.status)
        assertEquals("äpfel", fakeDataSource.lastQuery)
        val allMatches = json.parseToJsonElement(allSearchResponse.bodyAsText()).jsonArray
        assertEquals(1, allMatches.size)

        // Category-scoped search
        val catMismatch = client.get("/journalentries/category/1?q=äpfel&page=1&pageSize=10")
        assertEquals(HttpStatusCode.OK, catMismatch.status)
        assertEquals(0, json.parseToJsonElement(catMismatch.bodyAsText()).jsonArray.size)

        val catMatch = client.get("/journalentries/category/2?q=brötchen&page=1&pageSize=10")
        assertEquals(HttpStatusCode.OK, catMatch.status)
        assertEquals("brötchen", fakeDataSource.lastQuery)
        assertEquals(1, json.parseToJsonElement(catMatch.bodyAsText()).jsonArray.size)

        // Recycle-bin search (id = -1)
        val recycleMatch = client.get("/journalentries/category/-1?q=urlaub&page=1&pageSize=10")
        assertEquals(HttpStatusCode.OK, recycleMatch.status)
        assertEquals("urlaub", fakeDataSource.lastQuery)
        assertEquals(1, json.parseToJsonElement(recycleMatch.bodyAsText()).jsonArray.size)
    }

    @Test
    fun crudLifecycle_postGetPutDelete_matchesOpenApiContract() = testApplication {
        val yamlLines = resolveOpenApiFile().readLines()
        val expectedKeys = parseSchemaProperties(yamlLines, "JournalEntryDto")
        val fakeDataSource = FakeWebServerDataSource()

        application {
            configureWebServerApi(fakeDataSource)
        }

        // POST /journalentries
        val createPayload = CreateJournalEntryDto(
            content = "Reisenotiz aus New York",
            start_datetime = 1730000000000L,
            stop_datetime = 1730003600000L,
            hasImage = false,
            checked = false,
            categoryIds = listOf(1),
            zoneId = "America/New_York"
        )
        val postResponse = client.post("/journalentries") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(CreateJournalEntryDto.serializer(), createPayload))
        }
        assertEquals(HttpStatusCode.Created, postResponse.status)

        val createdJson = json.parseToJsonElement(postResponse.bodyAsText()).jsonObject
        assertEquals(expectedKeys, createdJson.keys)
        val createdDto = json.decodeFromString(JournalEntryDto.serializer(), postResponse.bodyAsText())
        assertEquals("Reisenotiz aus New York", createdDto.content)
        assertEquals("America/New_York", createdDto.zoneId)
        assertEquals(createdDto.id, fakeDataSource.lastNotifiedEntryId)

        // GET /journalentries/{id}
        val getResponse = client.get("/journalentries/${createdDto.id}")
        assertEquals(HttpStatusCode.OK, getResponse.status)
        val fetchedDto = json.decodeFromString(JournalEntryDto.serializer(), getResponse.bodyAsText())
        assertEquals(createdDto, fetchedDto)

        // Invalid & missing IDs
        assertEquals(HttpStatusCode.BadRequest, client.get("/journalentries/not-a-uuid").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/journalentries/${UUID.randomUUID()}").status)

        // PUT /journalentries/{id} with null zoneId preserves stored zoneId
        val updatePayload = createdDto.copy(
            content = "Aktualisierte Reisenotiz",
            checked = true,
            zoneId = null
        )
        val putResponse = client.put("/journalentries/${createdDto.id}") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(JournalEntryDto.serializer(), updatePayload))
        }
        assertEquals(HttpStatusCode.OK, putResponse.status)

        val putJson = json.parseToJsonElement(putResponse.bodyAsText()).jsonObject
        assertEquals(expectedKeys, putJson.keys)
        val putDto = json.decodeFromString(JournalEntryDto.serializer(), putResponse.bodyAsText())
        assertEquals(createdDto.id, putDto.id)
        assertEquals("Aktualisierte Reisenotiz", putDto.content)
        assertTrue(putDto.checked)
        assertEquals("America/New_York", putDto.zoneId)

        val updatedEntry = fakeDataSource.getEntryById(createdDto.id)
        assertNotNull(updatedEntry)
        assertEquals("Aktualisierte Reisenotiz", updatedEntry!!.entry.content)
        assertTrue(updatedEntry.entry.checked)
        assertEquals("America/New_York", updatedEntry.entry.zoneId)

        // DELETE /journalentries/{id}
        val deleteResponse = client.delete("/journalentries/${createdDto.id}")
        assertEquals(HttpStatusCode.NoContent, deleteResponse.status)
        assertEquals(HttpStatusCode.NotFound, client.get("/journalentries/${createdDto.id}").status)

        // Recycle bin returns soft-deleted entries, while PUT/DELETE on soft-deleted entry return 404
        val deletedListResponse = client.get("/journalentries/category/-1?page=1&pageSize=10")
        assertEquals(HttpStatusCode.OK, deletedListResponse.status)
        val deletedList = json.parseToJsonElement(deletedListResponse.bodyAsText()).jsonArray
        assertEquals(1, deletedList.size)
        assertEquals(
            HttpStatusCode.NotFound,
            client.put("/journalentries/${createdDto.id}") {
                contentType(ContentType.Application.Json)
                setBody(json.encodeToString(JournalEntryDto.serializer(), updatePayload))
            }.status
        )
        assertEquals(HttpStatusCode.NotFound, client.delete("/journalentries/${createdDto.id}").status)

        // POST /journalentries/{id}/restore restores soft-deleted entry
        assertEquals(HttpStatusCode.BadRequest, client.post("/journalentries/not-a-uuid/restore").status)
        assertEquals(HttpStatusCode.NotFound, client.post("/journalentries/${UUID.randomUUID()}/restore").status)

        val restoreResponse = client.post("/journalentries/${createdDto.id}/restore")
        assertEquals(HttpStatusCode.OK, restoreResponse.status)
        val restoredDto = json.decodeFromString(JournalEntryDto.serializer(), restoreResponse.bodyAsText())
        assertEquals(createdDto.id, restoredDto.id)
        assertEquals("Aktualisierte Reisenotiz", restoredDto.content)

        // Restoring an already active entry returns 404
        assertEquals(HttpStatusCode.NotFound, client.post("/journalentries/${createdDto.id}/restore").status)
        assertEquals(HttpStatusCode.OK, client.get("/journalentries/${createdDto.id}").status)
    }

    @Test
    fun postAndPut_rejectInvalidDatesAndMalformedPayloadsWithBadRequest() = testApplication {
        val fakeDataSource = FakeWebServerDataSource()

        application {
            configureWebServerApi(fakeDataSource)
        }

        // POST with stop_datetime < start_datetime
        val invalidRangeCreate = CreateJournalEntryDto(
            content = "Ungültiger Zeitraum",
            start_datetime = 1730003600000L,
            stop_datetime = 1730000000000L,
            hasImage = false,
            checked = false,
            categoryIds = listOf(1),
            zoneId = "Europe/Berlin"
        )
        val postInvalidRange = client.post("/journalentries") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(CreateJournalEntryDto.serializer(), invalidRangeCreate))
        }
        assertEquals(HttpStatusCode.BadRequest, postInvalidRange.status)

        // POST with null start_datetime (e.g. from NaN in JS)
        val postNullStart = client.post("/journalentries") {
            contentType(ContentType.Application.Json)
            setBody("""{"content":"x","start_datetime":null,"hasImage":false,"categoryIds":[1]}""")
        }
        assertEquals(HttpStatusCode.BadRequest, postNullStart.status)

        // PUT with stop_datetime < start_datetime
        val existingId = UUID.fromString("11111111-1111-1111-1111-111111111111")
        val invalidRangeUpdate = JournalEntryDto(
            id = existingId,
            content = "Ungültiger Zeitraum",
            start_datetime = 1730003600000L,
            stop_datetime = 1730000000000L,
            hasImage = false,
            checked = false,
            categoryIds = listOf(1),
            zoneId = "Europe/Berlin"
        )
        val putInvalidRange = client.put("/journalentries/$existingId") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(JournalEntryDto.serializer(), invalidRangeUpdate))
        }
        assertEquals(HttpStatusCode.BadRequest, putInvalidRange.status)

        // PUT with null start_datetime
        val putNullStart = client.put("/journalentries/$existingId") {
            contentType(ContentType.Application.Json)
            setBody("""{"id":"$existingId","content":"x","start_datetime":null,"hasImage":false,"checked":false,"categoryIds":[1]}""")
        }
        assertEquals(HttpStatusCode.BadRequest, putNullStart.status)
    }

    @Test
    fun glossaryLifecycle_getPostPutDelete_matchesOpenApiContract() = testApplication {
        val yamlLines = resolveOpenApiFile().readLines()
        val expectedKeys = parseSchemaProperties(yamlLines, "GlossaryEntryDto")
        val fakeDataSource = FakeWebServerDataSource()

        application {
            configureWebServerApi(fakeDataSource)
        }

        // POST /glossary rejects blank fields
        val invalidPost = client.post("/glossary") {
            contentType(ContentType.Application.Json)
            setBody("""{"term":"   ","description":"Test"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, invalidPost.status)

        // POST /glossary creates entry
        val createPayload = UpsertGlossaryEntryDto(
            term = "Kardiologe",
            aliases = "Kardiologen, Kardiologin",
            description = "Facharzt für Herz-Kreislauf-Erkrankungen."
        )
        val postResponse = client.post("/glossary") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(UpsertGlossaryEntryDto.serializer(), createPayload))
        }
        assertEquals(HttpStatusCode.Created, postResponse.status)
        val createdJson = json.parseToJsonElement(postResponse.bodyAsText()).jsonObject
        assertEquals(expectedKeys, createdJson.keys)
        val createdDto = json.decodeFromString(GlossaryEntryDto.serializer(), postResponse.bodyAsText())
        assertEquals("Kardiologe", createdDto.term)
        assertEquals("Kardiologen, Kardiologin", createdDto.aliases)

        // GET /glossary & search filter
        val listResponse = client.get("/glossary?q=kardiologin")
        assertEquals(HttpStatusCode.OK, listResponse.status)
        val listed = json.parseToJsonElement(listResponse.bodyAsText()).jsonArray
        assertEquals(1, listed.size)
        assertEquals(expectedKeys, listed.first().jsonObject.keys)

        // GET /glossary/{id}
        val getResponse = client.get("/glossary/${createdDto.id}")
        assertEquals(HttpStatusCode.OK, getResponse.status)
        assertEquals(HttpStatusCode.BadRequest, client.get("/glossary/not-a-uuid").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/glossary/${UUID.randomUUID()}").status)

        // PUT /glossary/{id}
        val updatePayload = UpsertGlossaryEntryDto(
            term = "Kardiologe",
            aliases = "Kardiologen, Herzspezialist",
            description = "Aktualisierte Erklärung."
        )
        val putResponse = client.put("/glossary/${createdDto.id}") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(UpsertGlossaryEntryDto.serializer(), updatePayload))
        }
        assertEquals(HttpStatusCode.OK, putResponse.status)
        val updatedDto = json.decodeFromString(GlossaryEntryDto.serializer(), putResponse.bodyAsText())
        assertEquals("Aktualisierte Erklärung.", updatedDto.description)
        assertEquals("Kardiologen, Herzspezialist", updatedDto.aliases)
        assertEquals(HttpStatusCode.NotFound, client.put("/glossary/${UUID.randomUUID()}") {
            contentType(ContentType.Application.Json)
            setBody(json.encodeToString(UpsertGlossaryEntryDto.serializer(), updatePayload))
        }.status)

        // DELETE /glossary/{id}
        assertEquals(HttpStatusCode.NoContent, client.delete("/glossary/${createdDto.id}").status)
        assertEquals(HttpStatusCode.NotFound, client.delete("/glossary/${createdDto.id}").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/glossary/${createdDto.id}").status)
    }

    @Test
    fun postGeminiDescribe_proxiesSuggestionsAndMapsErrorsMatchingOpenApiContract() = testApplication {
        val yamlLines = resolveOpenApiFile().readLines()
        val expectedResponseKeys = parseSchemaProperties(yamlLines, "GeminiDescribeResponseDto")
        val expectedErrorKeys = parseSchemaProperties(yamlLines, "GeminiErrorResponseDto")
        val fakeDataSource = FakeWebServerDataSource()

        application {
            configureWebServerApi(fakeDataSource)
        }

        // Disabled proxy returns 403 Forbidden with PROXY_DISABLED
        fakeDataSource.geminiProxyEnabled = false
        val disabledResponse = client.post("/gemini/describe") {
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    GeminiDescribeRequestDto.serializer(),
                    GeminiDescribeRequestDto(text = "Kardiologe")
                )
            )
        }
        assertEquals(HttpStatusCode.Forbidden, disabledResponse.status)
        val disabledJson = json.parseToJsonElement(disabledResponse.bodyAsText()).jsonObject
        assertEquals(expectedErrorKeys, disabledJson.keys)
        val disabledDto = json.decodeFromString(GeminiErrorResponseDto.serializer(), disabledResponse.bodyAsText())
        assertEquals("PROXY_DISABLED", disabledDto.errorKind)

        // Re-enable proxy
        fakeDataSource.geminiProxyEnabled = true

        // Malformed payload returns 400 Bad Request
        val malformedResponse = client.post("/gemini/describe") {
            contentType(ContentType.Application.Json)
            setBody("""{"unexpected":123}""")
        }
        assertEquals(HttpStatusCode.BadRequest, malformedResponse.status)
        val malformedDto = json.decodeFromString(GeminiErrorResponseDto.serializer(), malformedResponse.bodyAsText())
        assertEquals("INVALID_REQUEST", malformedDto.errorKind)

        // Blank text returns 400 Bad Request with EMPTY_SELECTION
        val blankResponse = client.post("/gemini/describe") {
            contentType(ContentType.Application.Json)
            setBody("""{"text":"   "}""")
        }
        assertEquals(HttpStatusCode.BadRequest, blankResponse.status)
        val blankDto = json.decodeFromString(GeminiErrorResponseDto.serializer(), blankResponse.bodyAsText())
        assertEquals(GeminiErrorKind.EMPTY_SELECTION.name, blankDto.errorKind)

        // Successful CLOUD description
        fakeDataSource.nextGeminiResult = GeminiDescriptionResult.Success(
            text = "Ein Kardiologe ist ein Facharzt für Herz- und Kreislauferkrankungen.",
            source = DescriptionSource.CLOUD
        )
        val successResponse = client.post("/gemini/describe") {
            contentType(ContentType.Application.Json)
            setBody(
                json.encodeToString(
                    GeminiDescribeRequestDto.serializer(),
                    GeminiDescribeRequestDto(
                        text = "  Kardiologe  ",
                        surroundingContext = "Termin beim Kardiologen am Montag."
                    )
                )
            )
        }
        assertEquals(HttpStatusCode.OK, successResponse.status)
        val successBody = successResponse.bodyAsText()
        assertEquals(expectedResponseKeys, json.parseToJsonElement(successBody).jsonObject.keys)
        val successDto = json.decodeFromString(GeminiDescribeResponseDto.serializer(), successBody)
        assertEquals("Ein Kardiologe ist ein Facharzt für Herz- und Kreislauferkrankungen.", successDto.description)
        assertEquals("CLOUD", successDto.source)
        assertEquals("Kardiologe", fakeDataSource.lastGeminiText)
        assertEquals("Termin beim Kardiologen am Montag.", fakeDataSource.lastGeminiContext)

        // Successful ON_DEVICE description
        fakeDataSource.nextGeminiResult = GeminiDescriptionResult.Success(
            text = "Chronisch-entzündliche Darmerkrankung.",
            source = DescriptionSource.ON_DEVICE
        )
        val onDeviceResponse = client.post("/gemini/describe") {
            contentType(ContentType.Application.Json)
            setBody("""{"text":"Morbus Crohn"}""")
        }
        assertEquals(HttpStatusCode.OK, onDeviceResponse.status)
        val onDeviceDto = json.decodeFromString(GeminiDescribeResponseDto.serializer(), onDeviceResponse.bodyAsText())
        assertEquals("ON_DEVICE", onDeviceDto.source)
        assertNull(fakeDataSource.lastGeminiContext)

        // Error mappings: 503 (MISSING_API_KEY), 429 (RATE_LIMITED), 502 (NETWORK_ERROR)
        fakeDataSource.nextGeminiResult = GeminiDescriptionResult.Error(GeminiErrorKind.MISSING_API_KEY)
        val missingKeyResp = client.post("/gemini/describe") {
            contentType(ContentType.Application.Json)
            setBody("""{"text":"Kardiologe"}""")
        }
        assertEquals(HttpStatusCode.ServiceUnavailable, missingKeyResp.status)
        assertEquals(
            GeminiErrorKind.MISSING_API_KEY.name,
            json.decodeFromString(GeminiErrorResponseDto.serializer(), missingKeyResp.bodyAsText()).errorKind
        )

        fakeDataSource.nextGeminiResult = GeminiDescriptionResult.Error(GeminiErrorKind.RATE_LIMITED)
        val rateLimitedResp = client.post("/gemini/describe") {
            contentType(ContentType.Application.Json)
            setBody("""{"text":"Kardiologe"}""")
        }
        assertEquals(HttpStatusCode.TooManyRequests, rateLimitedResp.status)
        assertEquals(
            GeminiErrorKind.RATE_LIMITED.name,
            json.decodeFromString(GeminiErrorResponseDto.serializer(), rateLimitedResp.bodyAsText()).errorKind
        )

        fakeDataSource.nextGeminiResult = GeminiDescriptionResult.Error(GeminiErrorKind.NETWORK_ERROR)
        val networkErrResp = client.post("/gemini/describe") {
            contentType(ContentType.Application.Json)
            setBody("""{"text":"Kardiologe"}""")
        }
        assertEquals(HttpStatusCode.BadGateway, networkErrResp.status)
        assertEquals(
            GeminiErrorKind.NETWORK_ERROR.name,
            json.decodeFromString(GeminiErrorResponseDto.serializer(), networkErrResp.bodyAsText()).errorKind
        )
    }

    @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
    private fun assertDtoMatchesOpenApiSchema(
        yamlLines: List<String>,
        schemaName: String,
        descriptor: SerialDescriptor
    ) {
        val openApiProps = parseSchemaProperties(yamlLines, schemaName)
        val openApiRequired = parseSchemaRequired(yamlLines, schemaName)

        val kotlinProps = (0 until descriptor.elementsCount)
            .map { descriptor.getElementName(it) }
            .toSet()
        val kotlinMandatory = (0 until descriptor.elementsCount)
            .filter { !descriptor.isElementOptional(it) }
            .map { descriptor.getElementName(it) }
            .toSet()

        assertEquals(
            "Property names of Kotlin $schemaName must match api/openapi.yaml",
            openApiProps,
            kotlinProps
        )
        assertTrue(
            "All required properties in api/openapi.yaml for $schemaName must exist in Kotlin DTO",
            kotlinProps.containsAll(openApiRequired)
        )
        assertTrue(
            "All mandatory Kotlin properties of $schemaName ($kotlinMandatory) must be marked required in api/openapi.yaml ($openApiRequired)",
            openApiRequired.containsAll(kotlinMandatory)
        )
    }

    private fun resolveOpenApiFile(): File {
        val candidates = listOf(
            File("../api/openapi.yaml"),
            File("api/openapi.yaml")
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Could not locate api/openapi.yaml from ${File(".").absolutePath}")
    }

    private fun parseSchemaProperties(lines: List<String>, schemaName: String): Set<String> {
        val schemaBlock = extractIndentedBlock(lines, "    $schemaName:")
        val propsBlock = extractIndentedBlock(schemaBlock, "      properties:")
        return propsBlock
            .mapNotNull { line ->
                val match = Regex("^ {8}([A-Za-z0-9_]+):\\s*$").matchEntire(line)
                match?.groupValues?.get(1)
            }
            .toSet()
    }

    private fun parseSchemaRequired(lines: List<String>, schemaName: String): Set<String> {
        val schemaBlock = extractIndentedBlock(lines, "    $schemaName:")
        val reqBlock = extractIndentedBlock(schemaBlock, "      required:")
        return reqBlock
            .mapNotNull { line ->
                val match = Regex("^ {8}-\\s+([A-Za-z0-9_]+)\\s*$").matchEntire(line)
                match?.groupValues?.get(1)
            }
            .toSet()
    }

    private fun parseOpenApiPaths(lines: List<String>): Map<String, Set<String>> {
        val pathsBlock = extractIndentedBlock(lines, "paths:")
        val result = linkedMapOf<String, MutableSet<String>>()
        var currentPath: String? = null
        for (line in pathsBlock) {
            val pathMatch = Regex("^ {2}(/[^:]+):\\s*$").matchEntire(line)
            if (pathMatch != null) {
                currentPath = pathMatch.groupValues[1]
                result.putIfAbsent(currentPath, linkedSetOf())
                continue
            }
            val methodMatch = Regex("^ {4}(get|post|put|patch|delete):\\s*$").matchEntire(line)
            if (methodMatch != null && currentPath != null) {
                result.getValue(currentPath).add(methodMatch.groupValues[1])
            }
        }
        return result
    }

    private fun parsePageSizeMaximum(lines: List<String>): Int {
        val paramBlock = extractIndentedBlock(lines, "    PageSizeParam:")
        val maxLine = paramBlock.firstOrNull { it.trim().startsWith("maximum:") }
            ?: error("maximum not found under PageSizeParam in api/openapi.yaml")
        return maxLine.substringAfter("maximum:").trim().toInt()
    }

    private fun extractIndentedBlock(lines: List<String>, header: String): List<String> {
        val startIndex = lines.indexOfFirst { it == header }
        if (startIndex == -1) {
            error("Section '$header' not found in api/openapi.yaml")
        }
        val baseIndent = header.takeWhile { it == ' ' }.length
        val block = mutableListOf<String>()
        for (i in (startIndex + 1) until lines.size) {
            val line = lines[i]
            if (line.isBlank()) continue
            val indent = line.takeWhile { it == ' ' }.length
            if (indent <= baseIndent) break
            block.add(line)
        }
        return block
    }

    private class FakeWebServerDataSource : WebServerDataSource {
        private val categories = listOf(
            Category(
                id = 1,
                category = "Journal",
                aliases = "tagebuch",
                showAll = false,
                orderIndex = 0,
                color = "#FFFFFF",
                checkable = false,
                showDate = true,
                deleteLineOnDoubleTap = false
            ),
            Category(
                id = 2,
                category = "Einkauf",
                aliases = "kaufen",
                showAll = false,
                orderIndex = 1,
                color = "#E3F2FD",
                checkable = true,
                showDate = false,
                deleteLineOnDoubleTap = true
            )
        )

        private val entries = linkedMapOf<UUID, EntryWithCategories>().apply {
            val initialId = UUID.fromString("11111111-1111-1111-1111-111111111111")
            put(
                initialId,
                EntryWithCategories(
                    entry = JournalEntry(
                        id = initialId,
                        content = "Erster Eintrag",
                        start_datetime = 1720000000000L,
                        stop_datetime = null,
                        hasImage = false,
                        checked = false,
                        zoneId = "Europe/Berlin"
                    ),
                    categories = listOf(categories.first())
                )
            )
        }

        var lastLimit: Int = -1
        var lastOffset: Int = -1
        var lastCategoryId: Int? = null
        var lastQuery: String? = null
        var lastNotifiedEntryId: UUID? = null

        override suspend fun getAllCategoriesList(): List<Category> = categories

        override suspend fun getPaginatedEntries(
            limit: Int,
            offset: Int,
            query: String?
        ): List<EntryWithCategories> {
            lastLimit = limit
            lastOffset = offset
            lastQuery = query
            return entries.values
                .filter { it.entry.deletedAt == null }
                .filter { query == null || it.entry.content.contains(query, ignoreCase = true) }
                .sortedByDescending { it.entry.start_datetime }
                .drop(offset)
                .take(limit)
        }

        override suspend fun getPaginatedEntriesForCategory(
            categoryId: Int,
            limit: Int,
            offset: Int,
            query: String?
        ): List<EntryWithCategories> {
            lastCategoryId = categoryId
            lastLimit = limit
            lastOffset = offset
            lastQuery = query
            if (categoryId == -1) {
                return entries.values
                    .filter { it.entry.deletedAt != null }
                    .filter { query == null || it.entry.content.contains(query, ignoreCase = true) }
                    .sortedByDescending { it.entry.deletedAt }
                    .drop(offset)
                    .take(limit)
            }
            return entries.values
                .filter { it.entry.deletedAt == null && it.categories.any { c -> c.id == categoryId } }
                .filter { query == null || it.entry.content.contains(query, ignoreCase = true) }
                .sortedByDescending { it.entry.start_datetime }
                .drop(offset)
                .take(limit)
        }

        override suspend fun getEntryById(id: UUID): EntryWithCategories? =
            entries[id]?.takeIf { it.entry.deletedAt == null }

        override suspend fun getEntryByIdIncludingDeleted(id: UUID): EntryWithCategories? =
            entries[id]

        override suspend fun getCategoriesByIds(ids: List<Int>): List<Category> =
            categories.filter { it.id in ids }

        override suspend fun insert(entry: JournalEntry, categories: List<Category>) {
            entries[entry.id] = EntryWithCategories(entry = entry, categories = categories)
        }

        override fun notifyEntryCreated(entryId: UUID) {
            lastNotifiedEntryId = entryId
        }

        override suspend fun update(entry: JournalEntry, categories: List<Category>) {
            entries[entry.id] = EntryWithCategories(entry = entry, categories = categories)
        }

        override suspend fun softDeleteEntry(entryId: UUID) {
            val existing = entries[entryId] ?: return
            entries[entryId] = existing.copy(
                entry = existing.entry.copy(deletedAt = System.currentTimeMillis())
            )
        }

        override suspend fun restoreEntry(entryId: UUID) {
            val existing = entries[entryId] ?: return
            entries[entryId] = existing.copy(
                entry = existing.entry.copy(deletedAt = null)
            )
        }

        private val glossary = linkedMapOf<UUID, GlossaryEntry>()

        override suspend fun getAllGlossaryEntriesList(): List<GlossaryEntry> =
            glossary.values.sortedBy { it.normalizedTerm }

        override suspend fun getGlossaryEntryById(id: UUID): GlossaryEntry? =
            glossary[id]

        override suspend fun saveGlossaryEntry(
            term: String,
            description: String,
            aliases: String,
            existingId: UUID?
        ): GlossaryEntry {
            val cleanTerm = GlossaryUtils.displayTerm(term)
            val normalized = GlossaryUtils.normalizeKey(cleanTerm)
            val cleanAliases = GlossaryUtils.formatAliases(GlossaryUtils.parseAliases(aliases))
            val now = System.currentTimeMillis()
            val targetId = existingId
                ?: glossary.values.firstOrNull { it.normalizedTerm == normalized }?.id
                ?: UUID.randomUUID()
            val prev = glossary[targetId]
            val saved = GlossaryEntry(
                id = targetId,
                term = cleanTerm,
                normalizedTerm = normalized,
                aliases = cleanAliases,
                description = description.trim(),
                createdAt = prev?.createdAt ?: now,
                updatedAt = now
            )
            glossary[targetId] = saved
            return saved
        }

        override suspend fun deleteGlossaryEntry(id: UUID) {
            glossary.remove(id)
        }

        var geminiProxyEnabled: Boolean = true
        var lastGeminiText: String? = null
        var lastGeminiContext: String? = null
        var nextGeminiResult: GeminiDescriptionResult = GeminiDescriptionResult.Success(
            text = "Standard-Testbeschreibung",
            source = DescriptionSource.CLOUD
        )

        override fun isGeminiProxyEnabled(): Boolean = geminiProxyEnabled

        override suspend fun describeWithGemini(
            text: String,
            surroundingContext: String?
        ): GeminiDescriptionResult {
            lastGeminiText = text
            lastGeminiContext = surroundingContext
            return nextGeminiResult
        }
    }
}
