package com.example.voicejournal

import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.voicejournal.util.EntryBulletItem
import com.example.voicejournal.util.EntryContentBlock
import com.example.voicejournal.util.EntryHeadingLevel
import com.example.voicejournal.util.EntryLineType
import com.example.voicejournal.util.EntryMarkupFormatter
import com.example.voicejournal.util.ParsedEntryLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EntryMarkupFormatterTest {

    @Test
    fun parseLine_recognizesFirstAndSecondLevelHeadings() {
        assertEquals(
            ParsedEntryLine(EntryLineType.H1, "Erste Überschrift"),
            EntryMarkupFormatter.parseLine("# Erste Überschrift")
        )
        assertEquals(
            ParsedEntryLine(EntryLineType.H2, "Zweite Überschrift"),
            EntryMarkupFormatter.parseLine("## Zweite Überschrift")
        )
    }

    @Test
    fun parseLine_recognizesBulletListMarkersAndNesting() {
        assertEquals(
            ParsedEntryLine(EntryLineType.BULLET, "Milch", indentLevel = 0),
            EntryMarkupFormatter.parseLine("- Milch")
        )
        assertEquals(
            ParsedEntryLine(EntryLineType.BULLET, "Brot", indentLevel = 0),
            EntryMarkupFormatter.parseLine("+ Brot")
        )
        assertEquals(
            ParsedEntryLine(EntryLineType.BULLET, "Äpfel", indentLevel = 0),
            EntryMarkupFormatter.parseLine("* Äpfel")
        )
        assertEquals(
            ParsedEntryLine(EntryLineType.BULLET, "Unterpunkt", indentLevel = 1),
            EntryMarkupFormatter.parseLine("  - Unterpunkt")
        )
        assertEquals(
            ParsedEntryLine(EntryLineType.BULLET, "Tab-Unterpunkt", indentLevel = 1),
            EntryMarkupFormatter.parseLine("\t* Tab-Unterpunkt")
        )
        assertEquals(
            ParsedEntryLine(EntryLineType.BULLET, "Tief", indentLevel = 2),
            EntryMarkupFormatter.parseLine("    + Tief")
        )
        assertEquals(
            ParsedEntryLine(EntryLineType.BULLET, "Maximal eingerückt", indentLevel = 2),
            EntryMarkupFormatter.parseLine("        - Maximal eingerückt")
        )
    }

    @Test
    fun parseLine_trimsExtraHorizontalWhitespaceAndCarriageReturn() {
        assertEquals(
            ParsedEntryLine(EntryLineType.H1, "Titel"),
            EntryMarkupFormatter.parseLine("#   \t Titel\r")
        )
        assertEquals(
            ParsedEntryLine(EntryLineType.H2, "Untertitel"),
            EntryMarkupFormatter.parseLine("##\t  Untertitel\r")
        )
        assertEquals(
            ParsedEntryLine(EntryLineType.BULLET, "Eintrag", indentLevel = 0),
            EntryMarkupFormatter.parseLine("-   \t Eintrag\r")
        )
    }

    @Test
    fun parseLine_ignoresUnsupportedLevelsHashtagsPhoneNumbersAndEmptyMarkers() {
        val nonMarkupLines = listOf(
            "### Dritte Überschrift",
            "#### Vierte Überschrift",
            "#hashtag",
            "##tag",
            "#",
            "# ",
            "#   \t",
            "##",
            "## ",
            "Normaler Text # mitten drin",
            " # Eingerückt",
            "+49 170 123456",
            "-5 Grad",
            "*wichtig*",
            "---",
            "***",
            "+++",
            "-",
            "- ",
            "+ ",
            "* \t",
            "Text mit - Bindestrich",
            ""
        )

        nonMarkupLines.forEach { raw ->
            assertEquals(
                "Expected plain body text for '$raw'",
                ParsedEntryLine(EntryLineType.BODY, raw),
                EntryMarkupFormatter.parseLine(raw)
            )
        }
    }

    @Test
    fun parseBlocks_groupsHeadingsBulletListsAndBodyLines() {
        val content = """
            # Wochenplan
            Montag: Sport
            Dienstag: Einkauf

            ## Einkaufsliste
            - Milch
            + Brot
            * Äpfel
              - Boskoop
            ### Kein Header
        """.trimIndent()

        val blocks = EntryMarkupFormatter.parseBlocks(content)

        assertEquals(
            listOf(
                EntryContentBlock.Heading(EntryHeadingLevel.H1, "Wochenplan"),
                EntryContentBlock.Body("Montag: Sport\nDienstag: Einkauf\n"),
                EntryContentBlock.Heading(EntryHeadingLevel.H2, "Einkaufsliste"),
                EntryContentBlock.BulletList(
                    listOf(
                        EntryBulletItem("Milch", indentLevel = 0),
                        EntryBulletItem("Brot", indentLevel = 0),
                        EntryBulletItem("Äpfel", indentLevel = 0),
                        EntryBulletItem("Boskoop", indentLevel = 1)
                    )
                ),
                EntryContentBlock.Body("### Kein Header")
            ),
            blocks
        )
    }

    @Test
    fun parseBlocks_preservesBlankLineBetweenHeadingsAndBetweenLists() {
        val content = "# Titel\n\n- Eins\n\n+ Zwei"
        val blocks = EntryMarkupFormatter.parseBlocks(content)

        assertEquals(
            listOf(
                EntryContentBlock.Heading(EntryHeadingLevel.H1, "Titel"),
                EntryContentBlock.Body(""),
                EntryContentBlock.BulletList(listOf(EntryBulletItem("Eins", 0))),
                EntryContentBlock.Body(""),
                EntryContentBlock.BulletList(listOf(EntryBulletItem("Zwei", 0)))
            ),
            blocks
        )
    }

    @Test
    fun hasMarkup_detectsHeadingsAndBulletListsOnly() {
        assertTrue(EntryMarkupFormatter.hasMarkup("# Titel"))
        assertTrue(EntryMarkupFormatter.hasMarkup("Intro\n## Abschnitt"))
        assertTrue(EntryMarkupFormatter.hasMarkup("- Milch"))
        assertTrue(EntryMarkupFormatter.hasMarkup("Notiz\n+ Punkt"))
        assertTrue(EntryMarkupFormatter.hasMarkup("  * Unterpunkt"))

        assertFalse(EntryMarkupFormatter.hasMarkup("Nur Text"))
        assertFalse(EntryMarkupFormatter.hasMarkup("#hashtag im Text"))
        assertFalse(EntryMarkupFormatter.hasMarkup("### Drei Rauten"))
        assertFalse(EntryMarkupFormatter.hasMarkup("+49 123456"))
        assertFalse(EntryMarkupFormatter.hasMarkup("-5 Grad"))
        assertFalse(EntryMarkupFormatter.hasMarkup("*kursiv*"))
        assertFalse(EntryMarkupFormatter.hasMarkup("---"))
        assertFalse(EntryMarkupFormatter.hasMarkup("- "))
    }

    @Test
    fun extractPlainTitle_stripsHeadingOrBulletPrefixFromFirstNonBlankLine() {
        assertEquals(
            "Zahnarzttermin",
            EntryMarkupFormatter.extractPlainTitle("\n# Zahnarzttermin\nKontrolle", 120)
        )
        assertEquals(
            "Team Meeting",
            EntryMarkupFormatter.extractPlainTitle("## Team Meeting\nAgenda", 120)
        )
        assertEquals(
            "Milch kaufen",
            EntryMarkupFormatter.extractPlainTitle("- Milch kaufen\n+ Brot", 120)
        )
        assertEquals(
            "#hashtag Heute",
            EntryMarkupFormatter.extractPlainTitle("#hashtag Heute", 120)
        )
        assertEquals(
            "Kurz",
            EntryMarkupFormatter.extractPlainTitle("# Kurzer Titel", 4)
        )
    }

    @Test
    fun formatAnnotated_formatsHeadingsAndBulletItems() {
        val h1Style = SpanStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold)
        val h2Style = SpanStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold)

        val annotated = EntryMarkupFormatter.formatAnnotated(
            content = "# Kopf\nNormal\n## Liste\n- Eins\n  + Zwei\n    * Drei",
            h1SpanStyle = h1Style,
            h2SpanStyle = h2Style
        )

        assertEquals("Kopf\nNormal\nListe\n• Eins\n  ◦ Zwei\n    ▪ Drei", annotated.text)
        assertEquals(2, annotated.spanStyles.size)

        val firstSpan = annotated.spanStyles[0]
        assertEquals(0, firstSpan.start)
        assertEquals(4, firstSpan.end)
        assertEquals(h1Style, firstSpan.item)

        val secondSpan = annotated.spanStyles[1]
        assertEquals(12, secondSpan.start)
        assertEquals(17, secondSpan.end)
        assertEquals(h2Style, secondSpan.item)
    }
}
