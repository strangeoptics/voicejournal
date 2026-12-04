package com.example.voicejournal.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.voicejournal.R
import com.example.voicejournal.data.GlossaryEntry
import com.example.voicejournal.data.GlossaryIndex
import com.example.voicejournal.data.GlossaryUtils
import com.example.voicejournal.util.GeminiDescriptionResult
import com.example.voicejournal.util.GeminiErrorKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.UUID

data class GlossaryLookupRequest(
    val displayTerm: String,
    val normalizedKey: String,
    val surroundingContext: String? = null
)

private enum class GlossaryLookupMode {
    DETAIL,
    CREATE,
    EDIT,
    LINK_ALIAS
}

@Composable
internal fun glossaryGeminiErrorText(kind: GeminiErrorKind): String {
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlossaryLookupBottomSheet(
    request: GlossaryLookupRequest,
    glossaryIndex: GlossaryIndex,
    onSaveEntry: suspend (term: String, description: String, aliases: String, existingId: UUID?) -> GlossaryEntry,
    onLinkAsAlias: suspend (targetEntryId: UUID, alias: String) -> GlossaryEntry?,
    onDeleteEntry: suspend (UUID) -> Unit,
    onSuggestWithGemini: suspend (term: String, surroundingContext: String?) -> GeminiDescriptionResult,
    onSearchEntries: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onNavigateToTerm: (GlossaryLookupRequest) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()

    val resolvedEntry = remember(request.normalizedKey, glossaryIndex) {
        glossaryIndex.resolve(request.normalizedKey)
    }

    var mode by remember(request.normalizedKey, resolvedEntry?.id) {
        mutableStateOf(GlossaryLookupMode.DETAIL)
    }
    var showDeleteConfirm by remember(resolvedEntry?.id) { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        when (mode) {
            GlossaryLookupMode.DETAIL -> {
                if (resolvedEntry != null) {
                    GlossaryDetailSheetContent(
                        entry = resolvedEntry,
                        tappedDisplayTerm = request.displayTerm,
                        glossaryIndex = glossaryIndex,
                        onEdit = { mode = GlossaryLookupMode.EDIT },
                        onDelete = { showDeleteConfirm = true },
                        onSearchEntries = {
                            onDismiss()
                            onSearchEntries(resolvedEntry.term)
                        },
                        onCrossLinkClick = { match ->
                            onNavigateToTerm(
                                GlossaryLookupRequest(
                                    displayTerm = match.displayText,
                                    normalizedKey = match.normalizedKey,
                                    surroundingContext = resolvedEntry.description
                                )
                            )
                        },
                        onDismiss = onDismiss
                    )
                } else {
                    GlossaryUnknownTermSheetContent(
                        displayTerm = request.displayTerm,
                        hasExistingEntries = !glossaryIndex.isEmpty,
                        onCreateNew = { mode = GlossaryLookupMode.CREATE },
                        onLinkAsAlias = { mode = GlossaryLookupMode.LINK_ALIAS },
                        onSearchEntries = {
                            onDismiss()
                            onSearchEntries(request.displayTerm)
                        },
                        onDismiss = onDismiss
                    )
                }
            }

            GlossaryLookupMode.CREATE -> {
                GlossaryEditFormContent(
                    title = stringResource(R.string.glossary_create_new_for_term),
                    initialTerm = request.displayTerm,
                    initialAliases = "",
                    initialDescription = "",
                    existingId = null,
                    surroundingContext = request.surroundingContext,
                    onSave = { term, description, aliases, existingId ->
                        onSaveEntry(term, description, aliases, existingId)
                        mode = GlossaryLookupMode.DETAIL
                    },
                    onSuggestWithGemini = onSuggestWithGemini,
                    onOpenSettings = onOpenSettings,
                    onCancel = { mode = GlossaryLookupMode.DETAIL },
                    onDismiss = onDismiss
                )
            }

            GlossaryLookupMode.EDIT -> {
                val entryToEdit = resolvedEntry
                if (entryToEdit == null) {
                    mode = GlossaryLookupMode.DETAIL
                } else {
                    GlossaryEditFormContent(
                        title = stringResource(R.string.glossary_edit_action),
                        initialTerm = entryToEdit.term,
                        initialAliases = entryToEdit.aliases,
                        initialDescription = entryToEdit.description,
                        existingId = entryToEdit.id,
                        surroundingContext = request.surroundingContext,
                        onSave = { term, description, aliases, existingId ->
                            val saved = onSaveEntry(term, description, aliases, existingId)
                            if (saved.normalizedTerm != request.normalizedKey) {
                                onNavigateToTerm(
                                    GlossaryLookupRequest(
                                        displayTerm = saved.term,
                                        normalizedKey = saved.normalizedTerm,
                                        surroundingContext = request.surroundingContext
                                    )
                                )
                            }
                            mode = GlossaryLookupMode.DETAIL
                        },
                        onSuggestWithGemini = onSuggestWithGemini,
                        onOpenSettings = onOpenSettings,
                        onCancel = { mode = GlossaryLookupMode.DETAIL },
                        onDismiss = onDismiss
                    )
                }
            }

            GlossaryLookupMode.LINK_ALIAS -> {
                GlossaryAliasPickerContent(
                    aliasToLink = request.displayTerm,
                    entries = glossaryIndex.entries,
                    onSelectTarget = { target ->
                        scope.launch {
                            onLinkAsAlias(target.id, request.displayTerm)
                            mode = GlossaryLookupMode.DETAIL
                        }
                    },
                    onBack = { mode = GlossaryLookupMode.DETAIL },
                    onDismiss = onDismiss
                )
            }
        }
    }

    if (showDeleteConfirm && resolvedEntry != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(stringResource(R.string.glossary_delete_confirm_title)) },
            text = {
                Text(stringResource(R.string.glossary_delete_confirm_message, resolvedEntry.term))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        scope.launch {
                            onDeleteEntry(resolvedEntry.id)
                            onDismiss()
                        }
                    }
                ) {
                    Text(
                        text = stringResource(R.string.glossary_delete_action),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text(stringResource(R.string.glossary_cancel_action))
                }
            }
        )
    }
}

@Composable
private fun GlossaryDetailSheetContent(
    entry: GlossaryEntry,
    tappedDisplayTerm: String,
    glossaryIndex: GlossaryIndex,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onSearchEntries: () -> Unit,
    onCrossLinkClick: (com.example.voicejournal.util.GlossaryReferenceMatch) -> Unit,
    onDismiss: () -> Unit
) {
    val matchedViaAlias = GlossaryUtils.normalizeKey(tappedDisplayTerm) != entry.normalizedTerm
    Column(
        modifier = Modifier
            .fillMaxWidth()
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
                imageVector = Icons.AutoMirrored.Filled.MenuBook,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.term,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                if (matchedViaAlias) {
                    Text(
                        text = stringResource(R.string.glossary_matched_via_alias, tappedDisplayTerm),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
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

        if (entry.aliases.isNotBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                shape = MaterialTheme.shapes.small
            ) {
                Text(
                    text = stringResource(R.string.glossary_aliases_prefix, entry.aliases),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth()
        ) {
            EntryFormattedText(
                content = entry.description,
                glossaryIndex = glossaryIndex,
                onGlossaryTermClick = onCrossLinkClick,
                modifier = Modifier.padding(14.dp)
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            FilledTonalButton(
                onClick = onEdit,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.glossary_edit_action),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            OutlinedButton(
                onClick = onSearchEntries,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.glossary_search_entries_with_term),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = stringResource(R.string.glossary_delete_action),
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun GlossaryUnknownTermSheetContent(
    displayTerm: String,
    hasExistingEntries: Boolean,
    onCreateNew: () -> Unit,
    onLinkAsAlias: () -> Unit,
    onSearchEntries: () -> Unit,
    onDismiss: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.MenuBook,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = displayTerm,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.calendar_close)
                )
            }
        }

        Surface(
            color = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            shape = MaterialTheme.shapes.small
        ) {
            Text(
                text = stringResource(R.string.glossary_unknown_badge),
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }

        Text(
            text = stringResource(R.string.glossary_unknown_subtitle, displayTerm),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Button(
            onClick = onCreateNew,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.glossary_create_new_for_term))
        }

        if (hasExistingEntries) {
            FilledTonalButton(
                onClick = onLinkAsAlias,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.Link,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.glossary_link_as_alias))
            }
        }

        OutlinedButton(
            onClick = onSearchEntries,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.glossary_search_entries_with_term))
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

@Composable
private fun GlossaryAliasPickerContent(
    aliasToLink: String,
    entries: List<GlossaryEntry>,
    onSelectTarget: (GlossaryEntry) -> Unit,
    onBack: () -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filteredEntries = remember(entries, query) {
        val norm = GlossaryUtils.normalizeKey(query)
        if (norm.isEmpty()) {
            entries
        } else {
            entries.filter { entry ->
                entry.normalizedTerm.contains(norm) ||
                    GlossaryUtils.normalizeKey(entry.aliases).contains(norm) ||
                    entry.description.lowercase().contains(norm)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.Default.Link,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "${stringResource(R.string.glossary_link_as_alias)}: $aliasToLink",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.calendar_close)
                )
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text(stringResource(R.string.glossary_link_as_alias_search_hint)) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        if (filteredEntries.isEmpty()) {
            Text(
                text = stringResource(R.string.glossary_no_search_results),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 16.dp)
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
            ) {
                items(filteredEntries, key = { it.id }) { entry ->
                    ListItem(
                        headlineContent = {
                            Text(
                                text = entry.term,
                                fontWeight = FontWeight.Medium
                            )
                        },
                        supportingContent = {
                            Text(
                                text = entry.description,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        modifier = Modifier.clickable { onSelectTarget(entry) }
                    )
                    HorizontalDivider()
                }
            }
        }

        TextButton(onClick = onBack) {
            Text(stringResource(R.string.nav_back))
        }
        Spacer(modifier = Modifier.height(8.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlossaryEditBottomSheet(
    title: String,
    initialTerm: String = "",
    initialAliases: String = "",
    initialDescription: String = "",
    existingId: UUID? = null,
    surroundingContext: String? = null,
    onSave: suspend (term: String, description: String, aliases: String, existingId: UUID?) -> Unit,
    onSuggestWithGemini: suspend (term: String, surroundingContext: String?) -> GeminiDescriptionResult,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        GlossaryEditFormContent(
            title = title,
            initialTerm = initialTerm,
            initialAliases = initialAliases,
            initialDescription = initialDescription,
            existingId = existingId,
            surroundingContext = surroundingContext,
            onSave = { term, description, aliases, id ->
                onSave(term, description, aliases, id)
                onDismiss()
            },
            onSuggestWithGemini = onSuggestWithGemini,
            onOpenSettings = onOpenSettings,
            onCancel = onDismiss,
            onDismiss = onDismiss
        )
    }
}

@Composable
internal fun GlossaryEditFormContent(
    title: String,
    initialTerm: String,
    initialAliases: String,
    initialDescription: String,
    existingId: UUID?,
    surroundingContext: String?,
    onSave: suspend (term: String, description: String, aliases: String, existingId: UUID?) -> Unit,
    onSuggestWithGemini: suspend (term: String, surroundingContext: String?) -> GeminiDescriptionResult,
    onOpenSettings: () -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var term by remember(initialTerm, existingId) { mutableStateOf(initialTerm) }
    var aliases by remember(initialAliases, existingId) { mutableStateOf(initialAliases) }
    var description by remember(initialDescription, existingId) { mutableStateOf(initialDescription) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var geminiErrorKind by remember { mutableStateOf<GeminiErrorKind?>(null) }
    var geminiErrorDetail by remember { mutableStateOf<String?>(null) }
    var isGenerating by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }

    val termRequiredError = stringResource(R.string.glossary_term_required_error)
    val descriptionRequiredError = stringResource(R.string.glossary_description_required_error)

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
                imageVector = Icons.AutoMirrored.Filled.MenuBook,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.calendar_close)
                )
            }
        }

        OutlinedTextField(
            value = term,
            onValueChange = {
                term = it
                errorMessage = null
            },
            label = { Text(stringResource(R.string.glossary_term_label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = aliases,
            onValueChange = { aliases = it },
            label = { Text(stringResource(R.string.glossary_aliases_label)) },
            placeholder = { Text(stringResource(R.string.glossary_aliases_placeholder)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = description,
            onValueChange = {
                description = it
                errorMessage = null
            },
            label = { Text(stringResource(R.string.glossary_description_label)) },
            minLines = 3,
            maxLines = 8,
            modifier = Modifier.fillMaxWidth()
        )

        FilledTonalButton(
            onClick = {
                val cleanTerm = GlossaryUtils.displayTerm(term)
                if (cleanTerm.isEmpty()) {
                    errorMessage = termRequiredError
                    return@FilledTonalButton
                }
                isGenerating = true
                errorMessage = null
                geminiErrorKind = null
                geminiErrorDetail = null
                scope.launch {
                    try {
                        when (val result = onSuggestWithGemini(cleanTerm, surroundingContext)) {
                            is GeminiDescriptionResult.Success -> {
                                description = result.text
                            }
                            is GeminiDescriptionResult.Error -> {
                                geminiErrorKind = result.kind
                                geminiErrorDetail = result.detail
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        geminiErrorKind = GeminiErrorKind.GENERIC
                        geminiErrorDetail = e.localizedMessage
                    } finally {
                        isGenerating = false
                    }
                }
            },
            enabled = !isGenerating && !isSaving && term.isNotBlank(),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (isGenerating) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.glossary_suggesting_with_gemini))
            } else {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.glossary_suggest_with_gemini))
            }
        }

        if (geminiErrorKind != null) {
            val kind = geminiErrorKind!!
            val showSettingsAction = kind == GeminiErrorKind.MISSING_API_KEY ||
                kind == GeminiErrorKind.INVALID_API_KEY ||
                kind == GeminiErrorKind.ON_DEVICE_UNAVAILABLE ||
                kind == GeminiErrorKind.ON_DEVICE_DOWNLOADABLE

            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = glossaryGeminiErrorText(kind),
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (!geminiErrorDetail.isNullOrBlank() && kind == GeminiErrorKind.GENERIC) {
                        Text(
                            text = geminiErrorDetail!!,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (showSettingsAction) {
                        OutlinedButton(onClick = onOpenSettings) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.gemini_open_settings))
                        }
                    }
                }
            }
        }

        if (errorMessage != null) {
            Text(
                text = errorMessage!!,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            OutlinedButton(
                onClick = onCancel,
                enabled = !isSaving,
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(R.string.glossary_cancel_action))
            }
            Button(
                onClick = {
                    val cleanTerm = GlossaryUtils.displayTerm(term)
                    val cleanDesc = description.trim()
                    if (cleanTerm.isEmpty()) {
                        errorMessage = termRequiredError
                        return@Button
                    }
                    if (cleanDesc.isEmpty()) {
                        errorMessage = descriptionRequiredError
                        return@Button
                    }
                    isSaving = true
                    errorMessage = null
                    scope.launch {
                        try {
                            onSave(cleanTerm, cleanDesc, aliases, existingId)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            errorMessage = e.localizedMessage ?: "Speichern fehlgeschlagen."
                            isSaving = false
                        }
                    }
                },
                enabled = !isSaving && !isGenerating,
                modifier = Modifier.weight(1f)
            ) {
                Text(stringResource(R.string.glossary_save_action))
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

/**
 * Editor sheet for linking a selected word (or inserting a glossary reference at cursor):
 * allows choosing an existing glossary term (auto-adding selection as alias if different)
 * or creating a new glossary entry (with optional Gemini suggestion).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlossaryEditorLinkBottomSheet(
    selectedText: String,
    surroundingContext: String?,
    entries: List<GlossaryEntry>,
    onLinkExistingEntry: suspend (GlossaryEntry) -> Unit,
    onCreateAndLinkEntry: suspend (term: String, description: String, aliases: String) -> Unit,
    onSuggestWithGemini: suspend (term: String, surroundingContext: String?) -> GeminiDescriptionResult,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val cleanSelection = remember(selectedText) { GlossaryUtils.displayTerm(selectedText) }

    var createMode by remember(selectedText) { mutableStateOf(false) }
    var searchQuery by remember(selectedText) { mutableStateOf(cleanSelection) }

    val filteredEntries = remember(entries, searchQuery) {
        val norm = GlossaryUtils.normalizeKey(searchQuery)
        if (norm.isEmpty()) {
            entries
        } else {
            entries.filter { entry ->
                entry.normalizedTerm.contains(norm) ||
                    GlossaryUtils.normalizeKey(entry.aliases).contains(norm) ||
                    entry.description.lowercase().contains(norm)
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        if (createMode) {
            GlossaryEditFormContent(
                title = stringResource(R.string.glossary_create_new_for_term),
                initialTerm = cleanSelection.ifEmpty { searchQuery.trim() },
                initialAliases = "",
                initialDescription = "",
                existingId = null,
                surroundingContext = surroundingContext,
                onSave = { term, description, aliases, _ ->
                    onCreateAndLinkEntry(term, description, aliases)
                    onDismiss()
                },
                onSuggestWithGemini = onSuggestWithGemini,
                onOpenSettings = onOpenSettings,
                onCancel = { createMode = false },
                onDismiss = onDismiss
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.MenuBook,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.glossary_link_sheet_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.calendar_close)
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.glossary_link_existing_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(stringResource(R.string.glossary_search_hint)) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Button(
                    onClick = { createMode = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.glossary_create_new_for_term))
                }

                if (filteredEntries.isEmpty()) {
                    Text(
                        text = if (entries.isEmpty()) {
                            stringResource(R.string.glossary_no_existing_terms)
                        } else {
                            stringResource(R.string.glossary_no_search_results)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp)
                    ) {
                        items(filteredEntries, key = { it.id }) { entry ->
                            ListItem(
                                headlineContent = {
                                    Text(
                                        text = entry.term,
                                        fontWeight = FontWeight.Medium
                                    )
                                },
                                supportingContent = {
                                    Column {
                                        if (entry.aliases.isNotBlank()) {
                                            Text(
                                                text = stringResource(R.string.glossary_aliases_prefix, entry.aliases),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Text(
                                            text = entry.description,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                },
                                modifier = Modifier.clickable {
                                    scope.launch {
                                        onLinkExistingEntry(entry)
                                        onDismiss()
                                    }
                                }
                            )
                            HorizontalDivider()
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}
