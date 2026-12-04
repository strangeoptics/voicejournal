package com.example.voicejournal.ui.screens.search

import android.app.Activity
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.voicejournal.EditEntryActivity
import com.example.voicejournal.MainActivity
import com.example.voicejournal.R
import com.example.voicejournal.SettingsActivity
import com.example.voicejournal.data.EntryWithCategories
import com.example.voicejournal.data.GlossaryIndex
import com.example.voicejournal.data.localDate
import com.example.voicejournal.ui.components.GlossaryLookupBottomSheet
import com.example.voicejournal.ui.components.GlossaryLookupRequest
import com.example.voicejournal.ui.components.JournalEntryItem
import com.example.voicejournal.util.DateFormatters
import com.example.voicejournal.util.GlossaryReferenceMatch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    onNavigateUp: () -> Unit = {}
) {
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val glossaryIndex by viewModel.glossaryIndex.collectAsStateWithLifecycle()
    val keyboardController = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    var activeGlossaryLookup by remember { mutableStateOf<GlossaryLookupRequest?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.title_activity_search)) },
                navigationIcon = {
                    IconButton(onClick = onNavigateUp) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.nav_back))
                    }
                }
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .imePadding()
                .padding(16.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = viewModel::onSearchQueryChange,
                label = { Text(stringResource(R.string.drawer_search)) },
                modifier = Modifier.fillMaxWidth(),
                trailingIcon = {
                    IconButton(onClick = {
                        viewModel.onSearchClicked()
                        keyboardController?.hide()
                    }) {
                        Icon(Icons.Default.Search, contentDescription = stringResource(R.string.drawer_search))
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    viewModel.onSearchClicked()
                    keyboardController?.hide()
                })
            )

            SearchResultsList(
                entries = searchResults,
                glossaryIndex = glossaryIndex,
                onGlossaryTermClick = { match, entryContent ->
                    activeGlossaryLookup = GlossaryLookupRequest(
                        displayTerm = match.displayText,
                        normalizedKey = match.normalizedKey,
                        surroundingContext = entryContent
                    )
                }
            )
        }
    }

    val lookupRequest = activeGlossaryLookup
    if (lookupRequest != null) {
        GlossaryLookupBottomSheet(
            request = lookupRequest,
            glossaryIndex = glossaryIndex,
            onSaveEntry = { term, description, aliases, existingId ->
                viewModel.saveGlossaryEntry(term, description, aliases, existingId).also {
                    Toast.makeText(
                        context,
                        context.getString(R.string.glossary_saved_toast),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onLinkAsAlias = { targetId, alias ->
                viewModel.addAliasToGlossaryEntry(targetId, alias)?.also { updated ->
                    Toast.makeText(
                        context,
                        context.getString(R.string.glossary_alias_linked_toast, alias, updated.term),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onDeleteEntry = viewModel::deleteGlossaryEntry,
            onSuggestWithGemini = viewModel::generateGlossaryDescription,
            onSearchEntries = { term -> viewModel.submitQuery(term) },
            onOpenSettings = {
                context.startActivity(Intent(context, SettingsActivity::class.java))
            },
            onNavigateToTerm = { next -> activeGlossaryLookup = next },
            onDismiss = { activeGlossaryLookup = null }
        )
    }
}

@Composable
fun SearchResultsList(
    entries: List<EntryWithCategories>,
    glossaryIndex: GlossaryIndex = GlossaryIndex.EMPTY,
    onGlossaryTermClick: ((GlossaryReferenceMatch, String) -> Unit)? = null
) {
    val groupedEntries = entries.groupBy {
        it.entry.localDate()
    }
    val context = LocalContext.current

    LazyColumn {
        groupedEntries.forEach { (date, entriesOnDate) ->
            item(key = "header_$date") {
                Text(
                    text = date.format(DateFormatters.DAY_HEADER_GERMAN),
                    modifier = Modifier.padding(8.dp)
                )
            }
            items(
                items = entriesOnDate,
                key = { it.entry.id }
            ) { entry ->
                JournalEntryItem(
                    entryWithCategories = entry,
                    showCheckbox = false,
                    expandOnClick = false,
                    truncationLength = 200,
                    glossaryIndex = glossaryIndex,
                    onGlossaryTermClick = onGlossaryTermClick,
                    onEntrySelected = {
                        val intent = EditEntryActivity.newIntent(context, it.entry.id)
                        context.startActivity(intent)
                    },
                    onLongClickEntry = {
                        val intent = EditEntryActivity.newIntent(context, it.entry.id)
                        context.startActivity(intent)
                    },
                    onGoToEntryClicked = {
                        val intent = Intent(context, MainActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                            putExtra(MainActivity.EXTRA_ENTRY_ID, it.entry.id.toString())
                        }
                        context.startActivity(intent)
                        (context as? Activity)?.finish()
                    }
                )
            }
        }
    }
}
