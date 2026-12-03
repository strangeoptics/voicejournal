package com.example.voicejournal.util

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp

enum class EntryHeadingLevel {
    H1,
    H2
}

enum class EntryLineType {
    BODY,
    H1,
    H2,
    BULLET
}

@Immutable
data class ParsedEntryLine(
    val type: EntryLineType,
    val text: String,
    val indentLevel: Int = 0
)

@Immutable
data class EntryBulletItem(
    val text: String,
    val indentLevel: Int = 0
)

@Immutable
sealed class EntryContentBlock {
    @Immutable
    data class Heading(
        val level: EntryHeadingLevel,
        val text: String
    ) : EntryContentBlock()

    @Immutable
    data class BulletList(
        val items: List<EntryBulletItem>
    ) : EntryContentBlock()

    @Immutable
    data class Body(
        val text: String
    ) : EntryContentBlock()
}

@Immutable
data class EntryHeadingStyles(
    val h1: TextStyle,
    val h2: TextStyle
)

object EntryMarkupFormatter {

    private const val MAX_BULLET_INDENT_LEVEL = 2

    /**
     * Parses a single line of entry content for supported markup:
     * - `# <text>` -> [EntryLineType.H1]
     * - `## <text>` -> [EntryLineType.H2]
     * - `+ <text>`, `- <text>`, `* <text>` (optionally indented) -> [EntryLineType.BULLET]
     * Any other line (including `### ...`, `#hashtag`, `+49`, `-5`, `*word*`, `---`, or empty markers)
     * is returned as [EntryLineType.BODY].
     */
    fun parseLine(rawLine: String): ParsedEntryLine {
        val line = rawLine.removeSuffix("\r")
        if (line.startsWith("##") && line.length > 2 && isHorizontalWhitespace(line[2])) {
            val headingText = line.substring(2).trimStart { isHorizontalWhitespace(it) }
            if (headingText.isNotBlank()) {
                return ParsedEntryLine(EntryLineType.H2, headingText)
            }
        } else if (line.startsWith("#") && line.length > 1 && isHorizontalWhitespace(line[1])) {
            val headingText = line.substring(1).trimStart { isHorizontalWhitespace(it) }
            if (headingText.isNotBlank()) {
                return ParsedEntryLine(EntryLineType.H1, headingText)
            }
        }

        var index = 0
        var indentSpaces = 0
        while (index < line.length && isHorizontalWhitespace(line[index])) {
            indentSpaces += if (line[index] == '\t') 2 else 1
            index++
        }
        if (index < line.length && isBulletMarker(line[index])) {
            val afterMarker = index + 1
            if (afterMarker < line.length && isHorizontalWhitespace(line[afterMarker])) {
                val itemText = line.substring(afterMarker).trimStart { isHorizontalWhitespace(it) }
                if (itemText.isNotBlank()) {
                    val indentLevel = (indentSpaces / 2).coerceAtMost(MAX_BULLET_INDENT_LEVEL)
                    return ParsedEntryLine(
                        type = EntryLineType.BULLET,
                        text = itemText,
                        indentLevel = indentLevel
                    )
                }
            }
        }

        return ParsedEntryLine(EntryLineType.BODY, line)
    }

    /**
     * Groups lines into contiguous [EntryContentBlock.Heading], [EntryContentBlock.BulletList],
     * and [EntryContentBlock.Body] blocks while preserving all line breaks and blank lines.
     */
    fun parseBlocks(content: String): List<EntryContentBlock> {
        val rawLines = content.split('\n')
        val blocks = mutableListOf<EntryContentBlock>()
        val bodyBuffer = mutableListOf<String>()
        val bulletBuffer = mutableListOf<EntryBulletItem>()

        fun flushBody() {
            if (bodyBuffer.isNotEmpty()) {
                blocks.add(EntryContentBlock.Body(bodyBuffer.joinToString("\n")))
                bodyBuffer.clear()
            }
        }

        fun flushBullets() {
            if (bulletBuffer.isNotEmpty()) {
                blocks.add(EntryContentBlock.BulletList(bulletBuffer.toList()))
                bulletBuffer.clear()
            }
        }

        for (rawLine in rawLines) {
            val parsed = parseLine(rawLine)
            when (parsed.type) {
                EntryLineType.H1 -> {
                    flushBody()
                    flushBullets()
                    blocks.add(EntryContentBlock.Heading(EntryHeadingLevel.H1, parsed.text))
                }

                EntryLineType.H2 -> {
                    flushBody()
                    flushBullets()
                    blocks.add(EntryContentBlock.Heading(EntryHeadingLevel.H2, parsed.text))
                }

                EntryLineType.BULLET -> {
                    flushBody()
                    bulletBuffer.add(EntryBulletItem(parsed.text, parsed.indentLevel))
                }

                EntryLineType.BODY -> {
                    flushBullets()
                    bodyBuffer.add(parsed.text)
                }
            }
        }
        flushBody()
        flushBullets()

        return blocks
    }

    fun hasMarkup(content: String): Boolean {
        if (
            !content.contains('#') &&
            !content.contains('-') &&
            !content.contains('+') &&
            !content.contains('*')
        ) {
            return false
        }
        return content.lineSequence().any { parseLine(it).type != EntryLineType.BODY }
    }

    fun bulletSymbolForIndent(indentLevel: Int): String = when (indentLevel) {
        0 -> "•"
        1 -> "◦"
        else -> "▪"
    }

    /**
     * Extracts a clean single-line display title from entry content by stripping
     * any leading heading (`# `, `## `) or list (`+ `, `- `, `* `) markup from the first non-blank line.
     */
    fun extractPlainTitle(content: String, maxLength: Int): String {
        return content
            .trim()
            .lineSequence()
            .firstOrNull { it.isNotBlank() }
            ?.let { parseLine(it.trim()).text }
            ?.take(maxLength)
            .orEmpty()
    }

    /**
     * Formats [content] into a single [AnnotatedString] with heading [SpanStyle]s and bullet markers applied.
     * Useful when rendering inside a single `Text` with `maxLines` / `TextOverflow.Ellipsis`.
     */
    fun formatAnnotated(
        content: String,
        h1SpanStyle: SpanStyle = DEFAULT_COMPACT_H1_SPAN,
        h2SpanStyle: SpanStyle = DEFAULT_COMPACT_H2_SPAN
    ): AnnotatedString {
        val rawLines = content.split('\n')
        return buildAnnotatedString {
            rawLines.forEachIndexed { index, rawLine ->
                if (index > 0) {
                    append('\n')
                }
                val parsed = parseLine(rawLine)
                when (parsed.type) {
                    EntryLineType.H1 -> withStyle(h1SpanStyle) { append(parsed.text) }
                    EntryLineType.H2 -> withStyle(h2SpanStyle) { append(parsed.text) }
                    EntryLineType.BULLET -> {
                        if (parsed.indentLevel > 0) {
                            append("  ".repeat(parsed.indentLevel))
                        }
                        append(bulletSymbolForIndent(parsed.indentLevel))
                        append(' ')
                        append(parsed.text)
                    }

                    EntryLineType.BODY -> append(parsed.text)
                }
            }
        }
    }

    val DEFAULT_COMPACT_H1_SPAN: SpanStyle = SpanStyle(
        fontSize = 17.sp,
        fontWeight = FontWeight.Bold
    )

    val DEFAULT_COMPACT_H2_SPAN: SpanStyle = SpanStyle(
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold
    )

    private fun isHorizontalWhitespace(c: Char): Boolean = c == ' ' || c == '\t'

    private fun isBulletMarker(c: Char): Boolean = c == '+' || c == '-' || c == '*'
}
