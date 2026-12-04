package com.example.voicejournal.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.voicejournal.data.GlossaryEntry
import com.example.voicejournal.data.GlossaryIndex
import com.example.voicejournal.ui.theme.VoicejournalTheme
import com.example.voicejournal.util.EntryContentBlock
import com.example.voicejournal.util.EntryHeadingLevel
import com.example.voicejournal.util.EntryHeadingStyles
import com.example.voicejournal.util.EntryLineType
import com.example.voicejournal.util.EntryMarkupFormatter
import com.example.voicejournal.util.GlossaryReferenceMatch

@Immutable
data class EntryGlossaryStyles(
    val knownLinkStyle: TextLinkStyles,
    val unknownLinkStyle: TextLinkStyles
)

@Composable
fun rememberEntryGlossaryStyles(): EntryGlossaryStyles {
    val colorScheme = MaterialTheme.colorScheme
    return remember(colorScheme) {
        EntryGlossaryStyles(
            knownLinkStyle = TextLinkStyles(
                style = SpanStyle(
                    color = colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                    textDecoration = TextDecoration.Underline
                ),
                pressedStyle = SpanStyle(
                    color = colorScheme.primary,
                    background = colorScheme.primaryContainer.copy(alpha = 0.5f),
                    fontWeight = FontWeight.Medium,
                    textDecoration = TextDecoration.Underline
                )
            ),
            unknownLinkStyle = TextLinkStyles(
                style = SpanStyle(
                    color = colorScheme.tertiary,
                    background = colorScheme.tertiaryContainer.copy(alpha = 0.45f),
                    fontWeight = FontWeight.Medium,
                    textDecoration = TextDecoration.Underline
                ),
                pressedStyle = SpanStyle(
                    color = colorScheme.onTertiaryContainer,
                    background = colorScheme.tertiaryContainer.copy(alpha = 0.8f),
                    fontWeight = FontWeight.Medium,
                    textDecoration = TextDecoration.Underline
                )
            )
        )
    }
}

@Composable
fun rememberEntryHeadingStyles(): EntryHeadingStyles {
    val typography = MaterialTheme.typography
    return remember(typography) {
        EntryHeadingStyles(
            h1 = typography.titleLarge.copy(
                fontWeight = FontWeight.Bold
            ),
            h2 = typography.titleMedium.copy(
                fontSize = 18.sp,
                lineHeight = 24.sp,
                fontWeight = FontWeight.SemiBold
            )
        )
    }
}

@Composable
fun EntryFormattedText(
    content: String,
    modifier: Modifier = Modifier,
    headingStyles: EntryHeadingStyles = rememberEntryHeadingStyles(),
    glossaryIndex: GlossaryIndex = GlossaryIndex.EMPTY,
    glossaryStyles: EntryGlossaryStyles = rememberEntryGlossaryStyles(),
    onGlossaryTermClick: ((GlossaryReferenceMatch) -> Unit)? = null
) {
    val hasMarkup = remember(content) { EntryMarkupFormatter.hasMarkup(content) }
    if (!hasMarkup) {
        Text(
            text = content,
            modifier = modifier
        )
        return
    }

    val blocks = remember(content) { EntryMarkupFormatter.parseBlocks(content) }
    Column(modifier = modifier) {
        blocks.forEachIndexed { index, block ->
            when (block) {
                is EntryContentBlock.Heading -> {
                    val previousBlock = blocks.getOrNull(index - 1)
                    val previousEndedWithBlankLine = previousBlock is EntryContentBlock.Body &&
                        (previousBlock.text.isEmpty() || previousBlock.text.endsWith('\n'))
                    val topPadding = when {
                        index == 0 || previousEndedWithBlankLine -> 0.dp
                        block.level == EntryHeadingLevel.H1 -> 6.dp
                        else -> 4.dp
                    }
                    val style = when (block.level) {
                        EntryHeadingLevel.H1 -> headingStyles.h1
                        EntryHeadingLevel.H2 -> headingStyles.h2
                    }
                    val formattedText = remember(
                        block.text,
                        glossaryIndex,
                        glossaryStyles,
                        onGlossaryTermClick
                    ) {
                        EntryMarkupFormatter.formatInlineText(
                            text = block.text,
                            glossaryIndex = glossaryIndex,
                            knownLinkStyle = glossaryStyles.knownLinkStyle,
                            unknownLinkStyle = glossaryStyles.unknownLinkStyle,
                            onGlossaryTermClick = onGlossaryTermClick
                        )
                    }
                    Text(
                        text = formattedText,
                        style = style,
                        modifier = Modifier
                            .padding(top = topPadding, bottom = 2.dp)
                            .semantics { heading() }
                    )
                }

                is EntryContentBlock.BulletList -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        block.items.forEach { item ->
                            BulletListItemRow(
                                text = item.text,
                                indentLevel = item.indentLevel,
                                glossaryIndex = glossaryIndex,
                                glossaryStyles = glossaryStyles,
                                onGlossaryTermClick = onGlossaryTermClick
                            )
                        }
                    }
                }

                is EntryContentBlock.Body -> {
                    val formattedText = remember(
                        block.text,
                        glossaryIndex,
                        glossaryStyles,
                        onGlossaryTermClick
                    ) {
                        EntryMarkupFormatter.formatInlineText(
                            text = block.text,
                            glossaryIndex = glossaryIndex,
                            knownLinkStyle = glossaryStyles.knownLinkStyle,
                            unknownLinkStyle = glossaryStyles.unknownLinkStyle,
                            onGlossaryTermClick = onGlossaryTermClick
                        )
                    }
                    Text(text = formattedText)
                }
            }
        }
    }
}

@Composable
fun EntryFormattedLineText(
    lineText: String,
    modifier: Modifier = Modifier,
    headingStyles: EntryHeadingStyles = rememberEntryHeadingStyles(),
    glossaryIndex: GlossaryIndex = GlossaryIndex.EMPTY,
    glossaryStyles: EntryGlossaryStyles = rememberEntryGlossaryStyles(),
    onGlossaryTermClick: ((GlossaryReferenceMatch) -> Unit)? = null
) {
    val parsed = remember(lineText) { EntryMarkupFormatter.parseLine(lineText) }
    when (parsed.type) {
        EntryLineType.H1 -> {
            val formattedText = remember(
                parsed.text,
                glossaryIndex,
                glossaryStyles,
                onGlossaryTermClick
            ) {
                EntryMarkupFormatter.formatInlineText(
                    text = parsed.text,
                    glossaryIndex = glossaryIndex,
                    knownLinkStyle = glossaryStyles.knownLinkStyle,
                    unknownLinkStyle = glossaryStyles.unknownLinkStyle,
                    onGlossaryTermClick = onGlossaryTermClick
                )
            }
            Text(
                text = formattedText,
                style = headingStyles.h1,
                modifier = modifier.semantics { heading() }
            )
        }

        EntryLineType.H2 -> {
            val formattedText = remember(
                parsed.text,
                glossaryIndex,
                glossaryStyles,
                onGlossaryTermClick
            ) {
                EntryMarkupFormatter.formatInlineText(
                    text = parsed.text,
                    glossaryIndex = glossaryIndex,
                    knownLinkStyle = glossaryStyles.knownLinkStyle,
                    unknownLinkStyle = glossaryStyles.unknownLinkStyle,
                    onGlossaryTermClick = onGlossaryTermClick
                )
            }
            Text(
                text = formattedText,
                style = headingStyles.h2,
                modifier = modifier.semantics { heading() }
            )
        }

        EntryLineType.BULLET -> {
            BulletListItemRow(
                text = parsed.text,
                indentLevel = parsed.indentLevel,
                glossaryIndex = glossaryIndex,
                glossaryStyles = glossaryStyles,
                onGlossaryTermClick = onGlossaryTermClick,
                modifier = modifier
            )
        }

        EntryLineType.BODY -> {
            val formattedText = remember(
                parsed.text,
                glossaryIndex,
                glossaryStyles,
                onGlossaryTermClick
            ) {
                EntryMarkupFormatter.formatInlineText(
                    text = parsed.text,
                    glossaryIndex = glossaryIndex,
                    knownLinkStyle = glossaryStyles.knownLinkStyle,
                    unknownLinkStyle = glossaryStyles.unknownLinkStyle,
                    onGlossaryTermClick = onGlossaryTermClick
                )
            }
            Text(
                text = formattedText,
                modifier = modifier
            )
        }
    }
}

@Composable
private fun BulletListItemRow(
    text: String,
    indentLevel: Int,
    glossaryIndex: GlossaryIndex,
    glossaryStyles: EntryGlossaryStyles,
    onGlossaryTermClick: ((GlossaryReferenceMatch) -> Unit)?,
    modifier: Modifier = Modifier
) {
    val startIndent = 6.dp + (indentLevel * 16).dp
    val formattedText = remember(text, glossaryIndex, glossaryStyles, onGlossaryTermClick) {
        EntryMarkupFormatter.formatInlineText(
            text = text,
            glossaryIndex = glossaryIndex,
            knownLinkStyle = glossaryStyles.knownLinkStyle,
            unknownLinkStyle = glossaryStyles.unknownLinkStyle,
            onGlossaryTermClick = onGlossaryTermClick
        )
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = startIndent)
    ) {
        Text(
            text = EntryMarkupFormatter.bulletSymbolForIndent(indentLevel),
            modifier = Modifier.width(16.dp)
        )
        Text(
            text = formattedText,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun SampleEntryFormattedPreviewContent() {
    val sample = """
        # Wochenrückblick
        Termin beim ?Kardiologen wegen ?Morbus_Crohn und neuem ?Unbekannter_Begriff.
        ## Einkaufsliste
        - Milch und ?Vollkornbrot
        + ?Äpfel
    """.trimIndent()
    val sampleGlossary = GlossaryIndex.fromEntries(
        listOf(
            GlossaryEntry(
                term = "Kardiologe",
                normalizedTerm = "kardiologe",
                aliases = "Kardiologen",
                description = "Facharzt für Herz-Kreislauf-Erkrankungen."
            ),
            GlossaryEntry(
                term = "Morbus Crohn",
                normalizedTerm = "morbus crohn",
                description = "Chronisch-entzündliche Darmerkrankung."
            )
        )
    )

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        EntryFormattedText(
            content = sample,
            glossaryIndex = sampleGlossary,
            onGlossaryTermClick = {},
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
        )
    }
}

@Preview(name = "Entry Markup (Light)", widthDp = 360)
@Composable
private fun EntryFormattedTextLightPreview() {
    VoicejournalTheme(darkTheme = false, dynamicColor = false) {
        SampleEntryFormattedPreviewContent()
    }
}

@Preview(
    name = "Entry Markup (Dark)",
    widthDp = 360,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun EntryFormattedTextDarkPreview() {
    VoicejournalTheme(darkTheme = true, dynamicColor = false) {
        SampleEntryFormattedPreviewContent()
    }
}
