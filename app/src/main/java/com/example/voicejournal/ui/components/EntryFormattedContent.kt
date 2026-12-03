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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.voicejournal.ui.theme.VoicejournalTheme
import com.example.voicejournal.util.EntryContentBlock
import com.example.voicejournal.util.EntryHeadingLevel
import com.example.voicejournal.util.EntryHeadingStyles
import com.example.voicejournal.util.EntryLineType
import com.example.voicejournal.util.EntryMarkupFormatter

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
    headingStyles: EntryHeadingStyles = rememberEntryHeadingStyles()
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
                    Text(
                        text = block.text,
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
                                indentLevel = item.indentLevel
                            )
                        }
                    }
                }

                is EntryContentBlock.Body -> {
                    Text(text = block.text)
                }
            }
        }
    }
}

@Composable
fun EntryFormattedLineText(
    lineText: String,
    modifier: Modifier = Modifier,
    headingStyles: EntryHeadingStyles = rememberEntryHeadingStyles()
) {
    val parsed = remember(lineText) { EntryMarkupFormatter.parseLine(lineText) }
    when (parsed.type) {
        EntryLineType.H1 -> {
            Text(
                text = parsed.text,
                style = headingStyles.h1,
                modifier = modifier.semantics { heading() }
            )
        }

        EntryLineType.H2 -> {
            Text(
                text = parsed.text,
                style = headingStyles.h2,
                modifier = modifier.semantics { heading() }
            )
        }

        EntryLineType.BULLET -> {
            BulletListItemRow(
                text = parsed.text,
                indentLevel = parsed.indentLevel,
                modifier = modifier
            )
        }

        EntryLineType.BODY -> {
            Text(
                text = parsed.text,
                modifier = modifier
            )
        }
    }
}

@Composable
private fun BulletListItemRow(
    text: String,
    indentLevel: Int,
    modifier: Modifier = Modifier
) {
    val startIndent = 6.dp + (indentLevel * 16).dp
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
            text = text,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun SampleEntryFormattedPreviewContent() {
    val sample = """
        # Wochenrückblick
        Diese Woche war produktiv und ruhig.
        ## Einkaufsliste
        - Milch und ein etwas längerer Text der sauber eingerückt umbricht
        + Vollkornbrot
        * Äpfel
          - Boskoop oder Elstar
            + Bio-Qualität
        
        ## Hinweise
        Kontakt: +49 170 123456 (#erinnerung)
        ### Keine Überschrift mit drei Rauten
    """.trimIndent()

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
