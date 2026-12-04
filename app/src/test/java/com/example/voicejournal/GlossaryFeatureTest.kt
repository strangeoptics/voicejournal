package com.example.voicejournal

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.voicejournal.data.AppDatabase
import com.example.voicejournal.data.GlossaryEntry
import com.example.voicejournal.data.GlossaryIndex
import com.example.voicejournal.data.GlossaryUtils
import com.example.voicejournal.data.JournalEntry
import com.example.voicejournal.data.SharedEntriesExport
import com.example.voicejournal.ui.screens.importexport.ImportViewModel
import com.example.voicejournal.util.EntryMarkupFormatter
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.lang.reflect.Proxy
import java.util.UUID

class GlossaryFeatureTest {

    @Test
    fun findGlossaryMatches_parsesSingleMultiWordHyphenAndUmlauts() {
        val text = "Termin beim ?Kardiologen wegen ?Morbus_Crohn, ?Beta-Blocker und (?Ärzte) sowie „?Maßnahme“."
        val matches = EntryMarkupFormatter.findGlossaryMatches(text)

        assertEquals(5, matches.size)
        assertEquals("Kardiologen", matches[0].displayText)
        assertEquals("kardiologen", matches[0].normalizedKey)

        assertEquals("Morbus Crohn", matches[1].displayText)
        assertEquals("morbus crohn", matches[1].normalizedKey)

        assertEquals("Beta-Blocker", matches[2].displayText)
        assertEquals("beta-blocker", matches[2].normalizedKey)

        assertEquals("Ärzte", matches[3].displayText)
        assertEquals("ärzte", matches[3].normalizedKey)

        assertEquals("Maßnahme", matches[4].displayText)
        assertEquals("maßnahme", matches[4].normalizedKey)
    }

    @Test
    fun findGlossaryMatches_ignoresUrlsQuestionsNumbersDoubleQuestionMarkAndMidWord() {
        val text = "Warum? Siehe https://example.com/?id=42 oder host/a?b=1, ?123, ??Wort, foo?bar, ?"
        val matches = EntryMarkupFormatter.findGlossaryMatches(text)
        assertTrue("Expected no glossary matches, got $matches", matches.isEmpty())
        assertFalse(EntryMarkupFormatter.hasGlossaryMarkup(text))
    }

    @Test
    fun stripGlossaryMarkup_andExtractPlainTitle_removePrefixAndUnderscores() {
        assertEquals(
            "War beim Kardiologen wegen Morbus Crohn.",
            EntryMarkupFormatter.stripGlossaryMarkup("War beim ?Kardiologen wegen ?Morbus_Crohn.")
        )
        assertEquals(
            "Besuch beim Kardiologen",
            EntryMarkupFormatter.extractPlainTitle("# Besuch beim ?Kardiologen\nDetails", maxLength = 80)
        )
    }

    @Test
    fun truncatePreservingMarkup_countsVisibleCharsAndDoesNotSplitGlossaryToken() {
        val text = "Hallo ?Morbus_Crohn Welt"
        // Visible text is "Hallo Morbus Crohn Welt" (length 23)
        assertEquals(23, EntryMarkupFormatter.visibleTextLength(text))

        // Limit 10 falls inside "?Morbus_Crohn" -> stops before token instead of splitting it
        val truncatedBeforeToken = EntryMarkupFormatter.truncatePreservingMarkup(text, 10)
        assertEquals("Hallo...", truncatedBeforeToken)

        // Limit 18 includes full "?Morbus_Crohn" (visible "Hallo Morbus Crohn" = 18 chars)
        val truncatedAfterToken = EntryMarkupFormatter.truncatePreservingMarkup(text, 18)
        assertEquals("Hallo ?Morbus_Crohn...", truncatedAfterToken)
        assertEquals("Hallo Morbus Crohn...", EntryMarkupFormatter.stripGlossaryMarkup(truncatedAfterToken))

        // No truncation when visible length <= limit
        assertEquals(text, EntryMarkupFormatter.truncatePreservingMarkup(text, 23))
    }

    @Test
    fun formatInlineText_hidesPrefixAndDistinguishesKnownVsUnknownStyles() {
        val knownEntry = GlossaryEntry(
            term = "Kardiologe",
            normalizedTerm = "kardiologe",
            aliases = "Kardiologen",
            description = "Facharzt für Herzkrankheiten."
        )
        val index = GlossaryIndex.fromEntries(listOf(knownEntry))
        val knownColor = Color.Blue
        val unknownColor = Color.Red

        val annotated = EntryMarkupFormatter.formatInlineText(
            text = "Beim ?Kardiologen wegen ?Unbekanntes_Wort.",
            glossaryIndex = index,
            knownLinkStyle = TextLinkStyles(style = SpanStyle(color = knownColor)),
            unknownLinkStyle = TextLinkStyles(style = SpanStyle(color = unknownColor)),
            onGlossaryTermClick = null
        )

        assertEquals("Beim Kardiologen wegen Unbekanntes Wort.", annotated.text)
        assertEquals(2, annotated.spanStyles.size)
        assertEquals(knownColor, annotated.spanStyles[0].item.color)
        assertEquals(unknownColor, annotated.spanStyles[1].item.color)
    }

    @Test
    fun glossaryUtils_andIndex_resolveTermsAliasesAndPrecedence() {
        assertEquals("?Morbus_Crohn", GlossaryUtils.formatAsMarkup("  Morbus   Crohn "))
        assertEquals("?Beta-Blocker", GlossaryUtils.formatAsMarkup("?Beta-Blocker"))
        assertEquals(
            "Kardiologen, Kardiologin",
            GlossaryUtils.mergeAliases("Kardiologen", "Kardiologin")
        )
        assertEquals(
            "Kardiologen",
            GlossaryUtils.mergeAliases("Kardiologen", "kardiologen")
        )

        val primaryEntry = GlossaryEntry(
            term = "Herz",
            normalizedTerm = "herz",
            aliases = "",
            description = "Organ."
        )
        val aliasEntry = GlossaryEntry(
            term = "Kardiologe",
            normalizedTerm = "kardiologe",
            aliases = "Kardiologen, Herz",
            description = "Facharzt."
        )

        val index = GlossaryIndex.fromEntries(listOf(aliasEntry, primaryEntry))
        assertEquals(aliasEntry.id, index.resolve("Kardiologen")?.id)
        assertEquals(aliasEntry.id, index.resolve("?Kardiologe")?.id)
        // Primary term "Herz" takes precedence over alias "Herz" on aliasEntry
        assertEquals(primaryEntry.id, index.resolve("Herz")?.id)
        assertNull(index.resolve("NichtVorhanden"))
    }

    @Test
    fun replaceSelectionWithGlossaryMarkup_preservesWhitespaceAndAvoidsDoublePrefix() {
        val initial = TextFieldValue(
            text = "Termin wegen Morbus Crohn heute",
            selection = TextRange(12, 26) // " Morbus Crohn "
        )
        val replaced = EditEntryViewModel.replaceSelectionWithGlossaryMarkup(
            current = initial,
            targetRange = initial.selection,
            markupToken = "?Morbus_Crohn"
        )
        assertEquals("Termin wegen ?Morbus_Crohn heute", replaced.text)

        // Already prefixed with '?' -> must not become '??Kardiologen'
        val alreadyPrefixed = TextFieldValue(
            text = "Beim ?Kardiologen",
            selection = TextRange(6, 17) // "Kardiologen"
        )
        val reLinked = EditEntryViewModel.replaceSelectionWithGlossaryMarkup(
            current = alreadyPrefixed,
            targetRange = alreadyPrefixed.selection,
            markupToken = "?Kardiologen"
        )
        assertEquals("Beim ?Kardiologen", reLinked.text)

        // Collapsed cursor in middle of sentence inserts with smart spacing
        val collapsed = TextFieldValue(
            text = "Heute Termin",
            selection = TextRange(5, 5)
        )
        val inserted = EditEntryViewModel.replaceSelectionWithGlossaryMarkup(
            current = collapsed,
            targetRange = collapsed.selection,
            markupToken = "?Kardiologe"
        )
        assertEquals("Heute ?Kardiologe Termin", inserted.text)
    }

    @Test
    fun decodeSharedPayloadStream_supportsLegacyArrayAndSharedEntriesExportObject() {
        val entry = JournalEntry(
            id = UUID.fromString("11111111-1111-1111-1111-111111111111"),
            content = "Besuch beim ?Kardiologen",
            start_datetime = 1720000000000L
        )
        val glossaryEntry = GlossaryEntry(
            id = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"),
            term = "Kardiologe",
            normalizedTerm = "kardiologe",
            aliases = "Kardiologen",
            description = "Facharzt für Herz-Kreislauf-Erkrankungen."
        )
        val unusedGlossary = GlossaryEntry(
            id = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb"),
            term = "Unbenutzt",
            normalizedTerm = "unbenutzt",
            aliases = "",
            description = "Sollte gefiltert werden."
        )

        val json = Json { encodeDefaults = true }

        // Legacy array format
        val legacyBytes = json.encodeToString(ListSerializer(JournalEntry.serializer()), listOf(entry))
            .toByteArray(Charsets.UTF_8)
        val legacyDecoded = ImportViewModel.decodeSharedPayloadStream(ByteArrayInputStream(legacyBytes))
        assertEquals(1, legacyDecoded.entries.size)
        assertTrue(legacyDecoded.glossary.isEmpty())

        // New SharedEntriesExport object format
        val v1Payload = SharedEntriesExport(
            version = 1,
            entries = listOf(entry),
            glossary = listOf(glossaryEntry, unusedGlossary)
        )
        val v1Bytes = json.encodeToString(SharedEntriesExport.serializer(), v1Payload)
            .toByteArray(Charsets.UTF_8)
        val v1Decoded = ImportViewModel.decodeSharedPayloadStream(ByteArrayInputStream(v1Bytes))
        assertEquals(1, v1Decoded.entries.size)
        assertEquals(2, v1Decoded.glossary.size)

        val filtered = ImportViewModel.filterReferencedGlossaryEntries(
            entries = v1Decoded.entries,
            glossary = v1Decoded.glossary
        )
        assertEquals(listOf(glossaryEntry), filtered)
    }

    @Test
    fun migration19To20_createsGlossaryTableAndExportedSchemaMatches() {
        val migrations = AppDatabase.ALL_MIGRATIONS
        assertEquals(19, migrations.size)
        assertEquals(19, migrations.last().startVersion)
        assertEquals(20, migrations.last().endVersion)

        val executedStatements = mutableListOf<String>()
        val recordingDb = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java)
        ) { _, method, args ->
            if (method.name == "execSQL" && args != null && args.isNotEmpty()) {
                executedStatements += args[0] as String
            }
            null
        } as SupportSQLiteDatabase

        AppDatabase.MIGRATION_19_20.migrate(recordingDb)
        assertTrue(executedStatements.any { it.contains("CREATE TABLE IF NOT EXISTS `glossary_entries`") })
        assertTrue(executedStatements.any { it.contains("CREATE UNIQUE INDEX IF NOT EXISTS `index_glossary_entries_normalizedTerm`") })

        val schemaFile = listOf(
            File("schemas/com.example.voicejournal.data.AppDatabase/20.json"),
            File("app/schemas/com.example.voicejournal.data.AppDatabase/20.json")
        ).firstOrNull { it.exists() }
        assertTrue("Expected exported Room schema 20.json to exist", schemaFile != null)
        val schemaText = schemaFile!!.readText()
        assertTrue(schemaText.contains("\"version\": 20"))
        assertTrue(schemaText.contains("\"tableName\": \"glossary_entries\""))
    }
}
