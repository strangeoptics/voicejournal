package com.example.voicejournal

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.voicejournal.data.GlossaryEntry
import com.example.voicejournal.data.GlossaryIndex
import com.example.voicejournal.data.GlossaryUtils
import com.example.voicejournal.di.Injector
import com.example.voicejournal.ui.components.EntryFormattedText
import com.example.voicejournal.ui.components.GlossaryEditBottomSheet
import com.example.voicejournal.ui.components.GlossaryLookupBottomSheet
import com.example.voicejournal.ui.components.GlossaryLookupRequest
import com.example.voicejournal.ui.screens.search.SearchActivity
import com.example.voicejournal.ui.theme.VoicejournalTheme
import com.example.voicejournal.util.GlossaryReferenceMatch
import kotlinx.coroutines.launch

class GlossaryActivity : ComponentActivity() {

    private val viewModel: GlossaryViewModel by viewModels {
        GlossaryViewModelFactory(
            Injector.provideJournalRepository(this),
            Injector.provideSettingsRepository(this),
            Injector.provideGeminiDescriptionGenerator()
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            VoicejournalTheme {
                GlossaryScreen(
                    viewModel = viewModel,
                    onNavigateUp = { finish() }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlossaryScreen(
    viewModel: GlossaryViewModel,
    onNavigateUp: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val allEntries by viewModel.allEntries.collectAsStateWithLifecycle()
    val filteredEntries by viewModel.filteredEntries.collectAsStateWithLifecycle()
    val glossaryIndex by viewModel.glossaryIndex.collectAsStateWithLifecycle()

    var showCreateSheet by remember { mutableStateOf(false) }
    var editingEntry by remember { mutableStateOf<GlossaryEntry?>(null) }
    var activeLookupRequest by remember { mutableStateOf<GlossaryLookupRequest?>(null) }
    var entryToDelete by remember { mutableStateOf<GlossaryEntry?>(null) }

    if (showCreateSheet) {
        GlossaryEditBottomSheet(
            title = stringResource(R.string.glossary_add_action),
            initialTerm = searchQuery.trim(),
            onSave = { term, description, aliases, existingId ->
                viewModel.saveGlossaryEntry(term, description, aliases, existingId)
                Toast.makeText(
                    context,
                    context.getString(R.string.glossary_saved_toast),
                    Toast.LENGTH_SHORT
                ).show()
            },
            onSuggestWithGemini = viewModel::generateGlossaryDescription,
            onOpenSettings = {
                showCreateSheet = false
                context.startActivity(Intent(context, SettingsActivity::class.java))
            },
            onDismiss = { showCreateSheet = false }
        )
    }

    editingEntry?.let { target ->
        GlossaryEditBottomSheet(
            title = stringResource(R.string.glossary_edit_action),
            initialTerm = target.term,
            initialAliases = target.aliases,
            initialDescription = target.description,
            existingId = target.id,
            onSave = { term, description, aliases, existingId ->
                viewModel.saveGlossaryEntry(term, description, aliases, existingId)
                Toast.makeText(
                    context,
                    context.getString(R.string.glossary_saved_toast),
                    Toast.LENGTH_SHORT
                ).show()
            },
            onSuggestWithGemini = viewModel::generateGlossaryDescription,
            onOpenSettings = {
                editingEntry = null
                context.startActivity(Intent(context, SettingsActivity::class.java))
            },
            onDismiss = { editingEntry = null }
        )
    }

    activeLookupRequest?.let { request ->
        GlossaryLookupBottomSheet(
            request = request,
            glossaryIndex = glossaryIndex,
            onSaveEntry = { term, description, aliases, existingId ->
                val saved = viewModel.saveGlossaryEntry(term, description, aliases, existingId)
                Toast.makeText(
                    context,
                    context.getString(R.string.glossary_saved_toast),
                    Toast.LENGTH_SHORT
                ).show()
                saved
            },
            onLinkAsAlias = { targetId, alias ->
                val updated = viewModel.addAliasToGlossaryEntry(targetId, alias)
                if (updated != null) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.glossary_alias_linked_toast, alias, updated.term),
                        Toast.LENGTH_SHORT
                    ).show()
                }
                updated
            },
            onDeleteEntry = { id ->
                viewModel.deleteGlossaryEntry(id)
            },
            onSuggestWithGemini = viewModel::generateGlossaryDescription,
            onSearchEntries = { term ->
                activeLookupRequest = null
                context.startActivity(SearchActivity.newIntent(context, term))
            },
            onOpenSettings = {
                activeLookupRequest = null
                context.startActivity(Intent(context, SettingsActivity::class.java))
            },
            onNavigateToTerm = { nextRequest ->
                activeLookupRequest = nextRequest
            },
            onDismiss = { activeLookupRequest = null }
        )
    }

    entryToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { entryToDelete = null },
            title = { Text(stringResource(R.string.glossary_delete_confirm_title)) },
            text = { Text(stringResource(R.string.glossary_delete_confirm_message, target.term)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val id = target.id
                        entryToDelete = null
                        scope.launch {
                            viewModel.deleteGlossaryEntry(id)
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
                TextButton(onClick = { entryToDelete = null }) {
                    Text(stringResource(R.string.glossary_cancel_action))
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.title_activity_glossary)) },
                navigationIcon = {
                    IconButton(onClick = onNavigateUp) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.nav_back)
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showCreateSheet = true }) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = stringResource(R.string.glossary_add_action)
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (allEntries.isNotEmpty() || searchQuery.isNotEmpty()) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = viewModel::updateSearchQuery,
                    placeholder = { Text(stringResource(R.string.glossary_search_hint)) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = if (searchQuery.isNotEmpty()) {
                        {
                            IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = stringResource(R.string.calendar_close)
                                )
                            }
                        }
                    } else {
                        null
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }

            when {
                allEntries.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.MenuBook,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(48.dp)
                            )
                            Text(
                                text = stringResource(R.string.glossary_empty_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = stringResource(R.string.glossary_empty_subtitle),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                filteredEntries.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = stringResource(R.string.glossary_no_search_results),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 4.dp,
                            bottom = 88.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(filteredEntries, key = { it.id }) { entry ->
                            GlossaryEntryCard(
                                entry = entry,
                                glossaryIndex = glossaryIndex,
                                onClick = {
                                    activeLookupRequest = GlossaryLookupRequest(
                                        displayTerm = entry.term,
                                        normalizedKey = entry.normalizedTerm,
                                        surroundingContext = entry.description
                                    )
                                },
                                onGlossaryTermClick = { match ->
                                    activeLookupRequest = GlossaryLookupRequest(
                                        displayTerm = match.displayText,
                                        normalizedKey = match.normalizedKey,
                                        surroundingContext = entry.description
                                    )
                                },
                                onSearchEntries = {
                                    context.startActivity(SearchActivity.newIntent(context, entry.term))
                                },
                                onEdit = { editingEntry = entry },
                                onDelete = { entryToDelete = entry }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GlossaryEntryCard(
    entry: GlossaryEntry,
    glossaryIndex: GlossaryIndex,
    onClick: () -> Unit,
    onGlossaryTermClick: (GlossaryReferenceMatch) -> Unit,
    onSearchEntries: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val aliasesList = remember(entry.aliases) { GlossaryUtils.parseAliases(entry.aliases) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.term,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (aliasesList.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            shape = MaterialTheme.shapes.extraSmall
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.glossary_aliases_prefix,
                                    aliasesList.joinToString(", ")
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.width(4.dp))
                IconButton(onClick = onSearchEntries, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = stringResource(R.string.glossary_search_entries_with_term),
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = onEdit, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = stringResource(R.string.glossary_edit_action),
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = stringResource(R.string.glossary_delete_action),
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) {
                EntryFormattedText(
                    content = entry.description,
                    glossaryIndex = glossaryIndex,
                    onGlossaryTermClick = onGlossaryTermClick,
                    modifier = Modifier.padding(end = 8.dp)
                )
            }
        }
    }
}
