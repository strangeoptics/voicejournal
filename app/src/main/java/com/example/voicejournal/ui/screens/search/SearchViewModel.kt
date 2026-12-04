package com.example.voicejournal.ui.screens.search

import android.os.Bundle
import androidx.lifecycle.AbstractSavedStateViewModelFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.savedstate.SavedStateRegistryOwner
import com.example.voicejournal.data.EntryWithCategories
import com.example.voicejournal.data.GlossaryEntry
import com.example.voicejournal.data.GlossaryIndex
import com.example.voicejournal.data.JournalRepository
import com.example.voicejournal.data.SettingsRepository
import com.example.voicejournal.util.GeminiDescriptionGenerator
import com.example.voicejournal.util.GeminiDescriptionResult
import com.example.voicejournal.util.GeminiPromptBuilder
import com.example.voicejournal.util.HybridGeminiDescriptionGenerator
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import java.util.UUID

class SearchViewModel(
    private val repository: JournalRepository,
    private val savedStateHandle: SavedStateHandle,
    private val settingsRepository: SettingsRepository? = null,
    private val descriptionGenerator: GeminiDescriptionGenerator = HybridGeminiDescriptionGenerator()
) : ViewModel() {

    // This StateFlow holds the current text in the search field.
    val searchQuery: StateFlow<String> = savedStateHandle.getStateFlow(SEARCH_QUERY_KEY, "")

    // This holds the query that has been submitted. We initialize it from the saved state.
    private val _submittedQuery = MutableStateFlow(savedStateHandle.get<String>(SUBMITTED_QUERY_KEY) ?: "")

    // When the ViewModel is created (or restored), if there was a submitted query,
    // ensure the search text field is updated to match it.
    init {
        if (_submittedQuery.value.isNotBlank() && searchQuery.value.isBlank()) {
            savedStateHandle[SEARCH_QUERY_KEY] = _submittedQuery.value
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val searchResults: StateFlow<List<EntryWithCategories>> = _submittedQuery
        .flatMapLatest { query ->
            if (query.isBlank()) {
                flowOf(emptyList())
            } else {
                repository.searchEntries(query)
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val glossaryIndex: StateFlow<GlossaryIndex> = repository.glossaryIndex
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = GlossaryIndex.EMPTY
        )

    fun onSearchQueryChange(query: String) {
        savedStateHandle[SEARCH_QUERY_KEY] = query
    }

    fun onSearchClicked() {
        val currentQuery = searchQuery.value
        _submittedQuery.value = currentQuery
        savedStateHandle[SUBMITTED_QUERY_KEY] = currentQuery
    }

    fun submitQuery(query: String) {
        savedStateHandle[SEARCH_QUERY_KEY] = query
        _submittedQuery.value = query
        savedStateHandle[SUBMITTED_QUERY_KEY] = query
    }

    suspend fun saveGlossaryEntry(
        term: String,
        description: String,
        aliases: String = "",
        existingId: UUID? = null
    ): GlossaryEntry {
        return repository.saveGlossaryEntry(
            term = term,
            description = description,
            aliases = aliases,
            existingId = existingId
        )
    }

    suspend fun addAliasToGlossaryEntry(entryId: UUID, alias: String): GlossaryEntry? {
        return repository.addAliasToGlossaryEntry(entryId, alias)
    }

    suspend fun deleteGlossaryEntry(id: UUID) {
        repository.deleteGlossaryEntry(id)
    }

    suspend fun generateGlossaryDescription(
        term: String,
        surroundingContext: String? = null
    ): GeminiDescriptionResult {
        val settings = settingsRepository
            ?: return GeminiDescriptionResult.Error(com.example.voicejournal.util.GeminiErrorKind.GENERIC)
        val provider = settings.geminiProvider.value
        val apiKey = settings.geminiApiKey.value
        val systemInstruction = GeminiPromptBuilder.resolveSystemInstruction(
            settings.geminiSystemPrompt.value
        )
        return descriptionGenerator.generateDescription(
            selectedText = term,
            surroundingContext = surroundingContext,
            provider = provider,
            apiKey = apiKey,
            systemInstruction = systemInstruction
        )
    }

    override fun onCleared() {
        descriptionGenerator.close()
        super.onCleared()
    }

    companion object {
        internal const val SEARCH_QUERY_KEY = "searchQuery"
        internal const val SUBMITTED_QUERY_KEY = "submittedQuery"
    }
}

class SearchViewModelFactory(
    owner: SavedStateRegistryOwner,
    private val repository: JournalRepository,
    private val settingsRepository: SettingsRepository? = null,
    private val descriptionGenerator: GeminiDescriptionGenerator = HybridGeminiDescriptionGenerator(),
    defaultArgs: Bundle? = null
) : AbstractSavedStateViewModelFactory(owner, defaultArgs) {
    override fun <T : ViewModel> create(
        key: String,
        modelClass: Class<T>,
        handle: SavedStateHandle
    ): T {
        if (modelClass.isAssignableFrom(SearchViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return SearchViewModel(repository, handle, settingsRepository, descriptionGenerator) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
