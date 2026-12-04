package com.example.voicejournal.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.voicejournal.GeminiDescriptionUiState
import com.example.voicejournal.R
import com.example.voicejournal.ui.theme.VoicejournalTheme
import com.example.voicejournal.util.DescriptionSource
import com.example.voicejournal.util.GeminiErrorKind

@Composable
fun GeminiPlacementBanner(
    state: GeminiDescriptionUiState.Placing,
    onInsertHere: () -> Unit,
    onCopy: (String) -> Unit,
    onEdit: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = MaterialTheme.shapes.medium,
        tonalElevation = 2.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.Place,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.gemini_placement_banner_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onCancel,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.gemini_placement_cancel),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Text(
                text = state.textToInsert,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = onInsertHere,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.gemini_placement_insert_here),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = { onCopy(state.textToInsert) }) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = stringResource(R.string.gemini_copy)
                    )
                }
                IconButton(onClick = onEdit) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = stringResource(R.string.gemini_placement_edit)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GeminiDescriptionBottomSheet(
    state: GeminiDescriptionUiState,
    onDraftChanged: (String) -> Unit,
    onRegenerate: () -> Unit,
    onCopy: (String) -> Unit,
    onInsertAfterSelection: () -> Unit,
    onChoosePosition: () -> Unit,
    onSaveToGlossaryAndLink: (() -> Unit)? = null,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    if (state !is GeminiDescriptionUiState.Loading &&
        state !is GeminiDescriptionUiState.Editing &&
        state !is GeminiDescriptionUiState.Error
    ) {
        return
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        GeminiDescriptionSheetContent(
            state = state,
            onDraftChanged = onDraftChanged,
            onRegenerate = onRegenerate,
            onCopy = onCopy,
            onInsertAfterSelection = onInsertAfterSelection,
            onChoosePosition = onChoosePosition,
            onSaveToGlossaryAndLink = onSaveToGlossaryAndLink,
            onOpenSettings = onOpenSettings,
            onDismiss = onDismiss
        )
    }
}

@Composable
internal fun GeminiDescriptionSheetContent(
    state: GeminiDescriptionUiState,
    onDraftChanged: (String) -> Unit,
    onRegenerate: () -> Unit,
    onCopy: (String) -> Unit,
    onInsertAfterSelection: () -> Unit,
    onChoosePosition: () -> Unit,
    onSaveToGlossaryAndLink: (() -> Unit)? = null,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val selectedText = when (state) {
        is GeminiDescriptionUiState.Loading -> state.selectedText
        is GeminiDescriptionUiState.Editing -> state.selectedText
        is GeminiDescriptionUiState.Error -> state.selectedText
        else -> ""
    }
    val source = (state as? GeminiDescriptionUiState.Editing)?.source

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.Default.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.gemini_sheet_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            if (source != null) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    shape = MaterialTheme.shapes.small
                ) {
                    Text(
                        text = when (source) {
                            DescriptionSource.ON_DEVICE -> stringResource(R.string.gemini_source_on_device)
                            DescriptionSource.CLOUD -> stringResource(R.string.gemini_source_cloud)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.calendar_close)
                )
            }
        }

        if (selectedText.isNotBlank()) {
            Text(
                text = stringResource(R.string.gemini_sheet_selection_label, selectedText),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        when (state) {
            is GeminiDescriptionUiState.Loading -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                    Text(
                        text = stringResource(R.string.gemini_loading_message),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            is GeminiDescriptionUiState.Editing -> {
                OutlinedTextField(
                    value = state.draftText,
                    onValueChange = onDraftChanged,
                    label = { Text(stringResource(R.string.gemini_draft_label)) },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = { onCopy(state.draftText) },
                        enabled = state.draftText.isNotBlank(),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.gemini_copy),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    TextButton(
                        onClick = onRegenerate,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.gemini_regenerate),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Button(
                    onClick = onChoosePosition,
                    enabled = state.draftText.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.Place,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.gemini_choose_position))
                }

                FilledTonalButton(
                    onClick = onInsertAfterSelection,
                    enabled = state.draftText.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.gemini_insert_after_selection))
                }

                if (onSaveToGlossaryAndLink != null) {
                    FilledTonalButton(
                        onClick = onSaveToGlossaryAndLink,
                        enabled = state.draftText.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.MenuBook,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.glossary_save_and_link_action))
                    }
                }
            }

            is GeminiDescriptionUiState.Error -> {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = geminiErrorText(state.kind),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        if (!state.detail.isNullOrBlank() && state.kind == GeminiErrorKind.GENERIC) {
                            Text(
                                text = state.detail,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }

                val showSettingsAction = state.kind == GeminiErrorKind.MISSING_API_KEY ||
                    state.kind == GeminiErrorKind.INVALID_API_KEY ||
                    state.kind == GeminiErrorKind.ON_DEVICE_UNAVAILABLE ||
                    state.kind == GeminiErrorKind.ON_DEVICE_DOWNLOADABLE

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Button(
                        onClick = onRegenerate,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.gemini_regenerate))
                    }
                    if (showSettingsAction) {
                        OutlinedButton(
                            onClick = onOpenSettings,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.gemini_open_settings),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            else -> Unit
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun geminiErrorText(kind: GeminiErrorKind): String {
    return when (kind) {
        GeminiErrorKind.EMPTY_SELECTION -> stringResource(R.string.gemini_error_empty_selection)
        GeminiErrorKind.MISSING_API_KEY -> stringResource(R.string.gemini_error_missing_api_key)
        GeminiErrorKind.ON_DEVICE_UNAVAILABLE -> stringResource(R.string.gemini_error_on_device_unavailable)
        GeminiErrorKind.ON_DEVICE_DOWNLOADABLE -> stringResource(R.string.gemini_error_on_device_downloadable)
        GeminiErrorKind.ON_DEVICE_DOWNLOADING -> stringResource(R.string.gemini_error_on_device_downloading)
        GeminiErrorKind.ON_DEVICE_QUOTA_EXCEEDED -> stringResource(R.string.gemini_error_on_device_quota)
        GeminiErrorKind.NETWORK_ERROR -> stringResource(R.string.gemini_error_network)
        GeminiErrorKind.INVALID_API_KEY -> stringResource(R.string.gemini_error_invalid_api_key)
        GeminiErrorKind.RATE_LIMITED -> stringResource(R.string.gemini_error_rate_limited)
        GeminiErrorKind.EMPTY_RESPONSE -> stringResource(R.string.gemini_error_empty_response)
        GeminiErrorKind.GENERIC -> stringResource(R.string.gemini_error_generic)
    }
}

@Preview(showBackground = true, name = "Gemini Sheet - Editing", locale = "de")
@Composable
private fun GeminiSheetEditingPreview() {
    VoicejournalTheme(dynamicColor = false) {
        Surface {
            GeminiDescriptionSheetContent(
                state = GeminiDescriptionUiState.Editing(
                    selectedText = "Photosynthese",
                    selectionRange = TextRange(0, 13),
                    surroundingContext = null,
                    draftText = "Photosynthese ist der biologische Prozess, bei dem Pflanzen mithilfe von Sonnenlicht aus Wasser und Kohlendioxid Zucker und Sauerstoff herstellen. Sie bildet die Grundlage für das meiste Leben auf der Erde.",
                    source = DescriptionSource.ON_DEVICE
                ),
                onDraftChanged = {},
                onRegenerate = {},
                onCopy = {},
                onInsertAfterSelection = {},
                onChoosePosition = {},
                onOpenSettings = {},
                onDismiss = {}
            )
        }
    }
}

@Preview(showBackground = true, name = "Gemini Placement Banner", locale = "de")
@Composable
private fun GeminiPlacementBannerPreview() {
    VoicejournalTheme(dynamicColor = false) {
        Surface {
            GeminiPlacementBanner(
                state = GeminiDescriptionUiState.Placing(
                    selectedText = "Photosynthese",
                    selectionRange = TextRange(0, 13),
                    surroundingContext = null,
                    textToInsert = "Photosynthese ist der Prozess, bei dem Pflanzen Sonnenlicht in chemische Energie umwandeln.",
                    source = DescriptionSource.CLOUD
                ),
                onInsertHere = {},
                onCopy = {},
                onEdit = {},
                onCancel = {},
                modifier = Modifier.padding(16.dp)
            )
        }
    }
}
