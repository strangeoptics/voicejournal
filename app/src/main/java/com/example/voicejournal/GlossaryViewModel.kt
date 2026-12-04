package com.example.voicejournal

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.voicejournal.data.GlossaryEntry
import com.example.voicejournal.data.GlossaryIndex
import com.example.voicejournal.data.GlossaryUtils
import com.example.voicejournal.data.JournalRepository
import com.example.voicejournal.data.SettingsRepository
import com.example.voicejournal.util.GeminiDescriptionGenerator
import com.example.voicejournal.util.GeminiDescriptionResult
import com.example.voicejournal.util.GeminiPromptBuilder
import com.example.voicejournal.util.HybridGeminiDescriptionGenerator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.util.UUID

class GlossaryViewModel(
    private val repository: JournalRepository,
    private val settingsRepository: SettingsRepository,
    private val descriptionGenerator: GeminiDescriptionGenerator = HybridGeminiDescriptionGenerator()
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    val allEntries: StateFlow<List<GlossaryEntry>> = repository.allGlossaryEntries
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val glossaryIndex: StateFlow<GlossaryIndex> = repository.glossaryIndex
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), GlossaryIndex.EMPTY)

    val filteredEntries: StateFlow<List<GlossaryEntry>> = combine(
        allEntries,
        _searchQuery
    ) { entries, query ->
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            entries
        } else {
            val normalizedQuery = GlossaryUtils.normalizeKey(trimmed)
            val lowercaseQuery = trimmed.lowercase()
            entries.filter { entry ->
                entry.normalizedTerm.contains(normalizedQuery) ||
                    entry.term.lowercase().contains(lowercaseQuery) ||
                    GlossaryUtils.normalizeKey(entry.aliases).contains(normalizedQuery) ||
                    entry.aliases.lowercase().contains(lowercaseQuery) ||
                    entry.description.lowercase().contains(lowercaseQuery)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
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
        surroundingContext: String?
    ): GeminiDescriptionResult {
        val provider = settingsRepository.geminiProvider.value
        val apiKey = settingsRepository.geminiApiKey.value
        val systemInstruction = GeminiPromptBuilder.resolveSystemInstruction(
            settingsRepository.geminiSystemPrompt.value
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
}

class GlossaryViewModelFactory(
    private val repository: JournalRepository,
    private val settingsRepository: SettingsRepository,
    private val descriptionGenerator: GeminiDescriptionGenerator = HybridGeminiDescriptionGenerator()
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(GlossaryViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return GlossaryViewModel(
                repository = repository,
                settingsRepository = settingsRepository,
                descriptionGenerator = descriptionGenerator
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
