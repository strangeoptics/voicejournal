package com.example.voicejournal.util

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import com.example.voicejournal.data.GlossaryIndex
import com.example.voicejournal.data.GlossaryUtils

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
data class GlossaryReferenceMatch(
    val rawToken: String,
    val displayText: String,
    val normalizedKey: String,
    val startIndex: Int,
    val endIndex: Int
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
     * Matches inline glossary markup `?Wort` and `?Wort_Wort` (also supporting hyphens like `?Beta-Blocker`
     * and German umlauts/ß). Requires start-of-string, whitespace, or opening delimiter immediately
     * before `?` so URLs (`https://host/?id=1`, `host/a?b=1`) and normal questions (`Warum?`) never match.
     */
    private val GLOSSARY_TOKEN_REGEX = Regex(
        """(?<=^|[\s(\[{"„‚'«»“])\?([\p{L}](?:[\p{L}\p{N}]|[_-][\p{L}\p{N}])*)"""
    )

    /**
     * Parses a single line of entry content for supported block markup:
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

    fun findGlossaryMatches(text: String): List<GlossaryReferenceMatch> {
        if (!text.contains('?')) return emptyList()
        val matches = ArrayList<GlossaryReferenceMatch>()
        for (match in GLOSSARY_TOKEN_REGEX.findAll(text)) {
            val rawTermBody = match.groupValues[1]
            val display = GlossaryUtils.displayTerm(rawTermBody)
            val normalized = GlossaryUtils.normalizeKey(rawTermBody)
            if (display.isNotEmpty() && normalized.isNotEmpty()) {
                matches.add(
                    GlossaryReferenceMatch(
                        rawToken = match.value,
                        displayText = display,
                        normalizedKey = normalized,
                        startIndex = match.range.first,
                        endIndex = match.range.last + 1
                    )
                )
            }
        }
        return matches
    }

    fun extractGlossaryKeys(content: String): Set<String> {
        if (!content.contains('?')) return emptySet()
        return findGlossaryMatches(content)
            .mapTo(LinkedHashSet()) { it.normalizedKey }
    }

    fun hasGlossaryMarkup(content: String): Boolean {
        if (!content.contains('?')) return false
        return GLOSSARY_TOKEN_REGEX.containsMatchIn(content)
    }

    fun stripGlossaryMarkup(text: String): String {
        if (!text.contains('?')) return text
        val matches = findGlossaryMatches(text)
        if (matches.isEmpty()) return text
        return buildString(text.length) {
            var cursor = 0
            for (match in matches) {
                append(text, cursor, match.startIndex)
                append(match.displayText)
                cursor = match.endIndex
            }
            append(text, cursor, text.length)
        }
    }

    fun visibleTextLength(content: String): Int = stripGlossaryMarkup(content).length

    /**
     * Truncates [content] to at most [maxVisibleChars] visible characters without cutting
     * inside a `?Wort_Wort` token.
     */
    fun truncatePreservingMarkup(content: String, maxVisibleChars: Int): String {
        if (maxVisibleChars <= 0) return content
        if (!content.contains('?')) {
            return if (content.length > maxVisibleChars) {
                "${content.take(maxVisibleChars)}..."
            } else {
                content
            }
        }

        val matches = findGlossaryMatches(content)
        if (matches.isEmpty()) {
            return if (content.length > maxVisibleChars) {
                "${content.take(maxVisibleChars)}..."
            } else {
                content
            }
        }

        var visibleCount = 0
        var rawIndex = 0
        var matchIdx = 0

        while (rawIndex < content.length) {
            val currentMatch = matches.getOrNull(matchIdx)
            if (currentMatch != null && rawIndex == currentMatch.startIndex) {
                val nextVisible = visibleCount + currentMatch.displayText.length
                if (nextVisible > maxVisibleChars) {
                    val cutIndex = if (visibleCount == 0) currentMatch.endIndex else currentMatch.startIndex
                    val prefix = content.substring(0, cutIndex).trimEnd()
                    return "$prefix..."
                }
                visibleCount = nextVisible
                rawIndex = currentMatch.endIndex
                matchIdx++
            } else {
                if (visibleCount >= maxVisibleChars) {
                    return "${content.substring(0, rawIndex)}..."
                }
                visibleCount++
                rawIndex++
            }
        }

        return content
    }

    fun hasMarkup(content: String): Boolean {
        if (hasGlossaryMarkup(content)) return true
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
     * any leading heading (`# `, `## `) or list (`+ `, `- `, `* `) markup and inline `?` markers
     * from the first non-blank line.
     */
    fun extractPlainTitle(content: String, maxLength: Int): String {
        return content
            .trim()
            .lineSequence()
            .firstOrNull { it.isNotBlank() }
            ?.let { stripGlossaryMarkup(parseLine(it.trim()).text) }
            ?.take(maxLength)
            .orEmpty()
    }

    fun formatInlineText(
        text: String,
        glossaryIndex: GlossaryIndex = GlossaryIndex.EMPTY,
        knownLinkStyle: TextLinkStyles? = null,
        unknownLinkStyle: TextLinkStyles? = null,
        onGlossaryTermClick: ((GlossaryReferenceMatch) -> Unit)? = null
    ): AnnotatedString {
        val matches = findGlossaryMatches(text)
        if (matches.isEmpty()) {
            return AnnotatedString(text)
        }
        return buildAnnotatedString {
            appendInlineSegment(
                text = text,
                matches = matches,
                glossaryIndex = glossaryIndex,
                knownLinkStyle = knownLinkStyle,
                unknownLinkStyle = unknownLinkStyle,
                onGlossaryTermClick = onGlossaryTermClick
            )
        }
    }

    private fun AnnotatedString.Builder.appendInlineSegment(
        text: String,
        matches: List<GlossaryReferenceMatch>,
        glossaryIndex: GlossaryIndex,
        knownLinkStyle: TextLinkStyles?,
        unknownLinkStyle: TextLinkStyles?,
        onGlossaryTermClick: ((GlossaryReferenceMatch) -> Unit)?
    ) {
        if (matches.isEmpty()) {
            append(text)
            return
        }
        var cursor = 0
        for (match in matches) {
            if (match.startIndex > cursor) {
                append(text.substring(cursor, match.startIndex))
            }
            val isKnown = glossaryIndex.contains(match.normalizedKey)
            val linkStyle = if (isKnown) knownLinkStyle else unknownLinkStyle
            if (onGlossaryTermClick != null) {
                withLink(
                    LinkAnnotation.Clickable(
                        tag = "glossary:${match.normalizedKey}",
                        styles = linkStyle,
                        linkInteractionListener = { onGlossaryTermClick(match) }
                    )
                ) {
                    append(match.displayText)
                }
            } else {
                val spanStyle = linkStyle?.style
                if (spanStyle != null) {
                    withStyle(spanStyle) {
                        append(match.displayText)
                    }
                } else {
                    append(match.displayText)
                }
            }
            cursor = match.endIndex
        }
        if (cursor < text.length) {
            append(text.substring(cursor))
        }
    }

    /**
     * Formats [content] into a single [AnnotatedString] with heading [SpanStyle]s, bullet markers,
     * and cleaned inline glossary terms applied.
     * Useful when rendering inside a single `Text` with `maxLines` / `TextOverflow.Ellipsis`.
     */
    fun formatAnnotated(
        content: String,
        h1SpanStyle: SpanStyle = DEFAULT_COMPACT_H1_SPAN,
        h2SpanStyle: SpanStyle = DEFAULT_COMPACT_H2_SPAN,
        glossaryIndex: GlossaryIndex = GlossaryIndex.EMPTY,
        knownGlossarySpanStyle: SpanStyle? = null,
        unknownGlossarySpanStyle: SpanStyle? = null
    ): AnnotatedString {
        val rawLines = content.split('\n')
        val knownLinkStyle = knownGlossarySpanStyle?.let { TextLinkStyles(style = it) }
        val unknownLinkStyle = unknownGlossarySpanStyle?.let { TextLinkStyles(style = it) }
        return buildAnnotatedString {
            rawLines.forEachIndexed { index, rawLine ->
                if (index > 0) {
                    append('\n')
                }
                val parsed = parseLine(rawLine)
                val inlineMatches = findGlossaryMatches(parsed.text)
                when (parsed.type) {
                    EntryLineType.H1 -> withStyle(h1SpanStyle) {
                        appendInlineSegment(
                            parsed.text,
                            inlineMatches,
                            glossaryIndex,
                            knownLinkStyle,
                            unknownLinkStyle,
                            onGlossaryTermClick = null
                        )
                    }

                    EntryLineType.H2 -> withStyle(h2SpanStyle) {
                        appendInlineSegment(
                            parsed.text,
                            inlineMatches,
                            glossaryIndex,
                            knownLinkStyle,
                            unknownLinkStyle,
                            onGlossaryTermClick = null
                        )
                    }

                    EntryLineType.BULLET -> {
                        if (parsed.indentLevel > 0) {
                            append("  ".repeat(parsed.indentLevel))
                        }
                        append(bulletSymbolForIndent(parsed.indentLevel))
                        append(' ')
                        appendInlineSegment(
                            parsed.text,
                            inlineMatches,
                            glossaryIndex,
                            knownLinkStyle,
                            unknownLinkStyle,
                            onGlossaryTermClick = null
                        )
                    }

                    EntryLineType.BODY -> appendInlineSegment(
                        parsed.text,
                        inlineMatches,
                        glossaryIndex,
                        knownLinkStyle,
                        unknownLinkStyle,
                        onGlossaryTermClick = null
                    )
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
