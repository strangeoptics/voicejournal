package com.example.voicejournal

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.voicejournal.data.Category
import com.example.voicejournal.data.EntryWithCategories
import com.example.voicejournal.data.GeminiProvider
import com.example.voicejournal.data.GlossaryEntry
import com.example.voicejournal.data.GlossaryUtils
import com.example.voicejournal.data.JournalConstants
import com.example.voicejournal.data.JournalEntry
import com.example.voicejournal.data.JournalRepository
import com.example.voicejournal.data.SettingsRepository
import com.example.voicejournal.data.SpeechService
import com.example.voicejournal.util.DescriptionSource
import com.example.voicejournal.util.GeminiDescriptionGenerator
import com.example.voicejournal.util.GeminiDescriptionResult
import com.example.voicejournal.util.GeminiErrorKind
import com.example.voicejournal.util.GeminiPromptBuilder
import com.example.voicejournal.util.HybridGeminiDescriptionGenerator
import com.example.voicejournal.util.TimeZoneUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

sealed interface GeminiDescriptionUiState {
    data object Idle : GeminiDescriptionUiState

    data class Loading(
        val selectedText: String,
        val selectionRange: TextRange,
        val surroundingContext: String?
    ) : GeminiDescriptionUiState

    data class Editing(
        val selectedText: String,
        val selectionRange: TextRange,
        val surroundingContext: String?,
        val draftText: String,
        val source: DescriptionSource
    ) : GeminiDescriptionUiState

    data class Placing(
        val selectedText: String,
        val selectionRange: TextRange,
        val surroundingContext: String?,
        val textToInsert: String,
        val source: DescriptionSource
    ) : GeminiDescriptionUiState

    data class Error(
        val selectedText: String,
        val selectionRange: TextRange,
        val surroundingContext: String?,
        val kind: GeminiErrorKind,
        val detail: String? = null
    ) : GeminiDescriptionUiState
}

internal class GeminiInsertionUndoBuffer {
    private var snapshot: TextFieldValue? = null
    private var token: Long = 0L

    val hasSnapshot: Boolean
        get() = snapshot != null

    fun currentTokenOrNull(): Long? = if (snapshot != null) token else null

    fun record(previousContent: TextFieldValue): Long {
        snapshot = previousContent
        token += 1L
        return token
    }

    fun consume(): TextFieldValue? {
        val previous = snapshot ?: return null
        snapshot = null
        return previous
    }

    fun clearIfMatches(expectedToken: Long): Boolean {
        if (snapshot != null && token == expectedToken) {
            snapshot = null
            return true
        }
        return false
    }

    fun clear() {
        snapshot = null
    }
}

class EditEntryViewModel(
    private val repository: JournalRepository,
    private val settingsRepository: SettingsRepository,
    private val entryId: UUID?,
    private val initialCategoryId: Int?,
    private val descriptionGenerator: GeminiDescriptionGenerator = HybridGeminiDescriptionGenerator()
) : ViewModel() {

    companion object {
        private val NO_LEADING_SPACE_AFTER = setOf('(', '[', '{', '"', '„', '‚', '«', '\'', '/', '-')
        private val NO_TRAILING_SPACE_BEFORE = setOf('.', ',', ';', ':', '!', '?', ')', ']', '}', '"', '“', '‘', '»', '\'')

        internal fun mergeDictatedText(
            current: TextFieldValue,
            recognizedText: String
        ): TextFieldValue {
            if (recognizedText.isEmpty()) return current

            val originalText = current.text
            val selMin = current.selection.min.coerceIn(0, originalText.length)
            val selMax = current.selection.max.coerceIn(selMin, originalText.length)

            val newText: String
            val newCursorPos: Int

            if (selMax > selMin) {
                // 1. Selection exists (including reverse selection): replace selected range
                newText = originalText.replaceRange(selMin, selMax, recognizedText)
                newCursorPos = selMin + recognizedText.length
            } else if (selMin >= originalText.length) {
                // 2. Cursor at the very end: append on a new line
                newText = if (originalText.isNotEmpty()) {
                    originalText + "\n" + recognizedText
                } else {
                    recognizedText
                }
                newCursorPos = newText.length
            } else {
                // 3. Cursor is in the middle or at the start: insert at cursor
                newText = originalText.replaceRange(selMin, selMax, recognizedText)
                newCursorPos = selMin + recognizedText.length
            }

            return TextFieldValue(text = newText, selection = TextRange(newCursorPos))
        }

        internal fun insertDescriptionAtSelection(
            current: TextFieldValue,
            description: String
        ): TextFieldValue {
            val trimmed = description.trim()
            if (trimmed.isEmpty()) return current

            val originalText = current.text
            val selMin = current.selection.min.coerceIn(0, originalText.length)
            val selMax = current.selection.max.coerceIn(selMin, originalText.length)

            val charBefore = if (selMin > 0) originalText[selMin - 1] else null
            val charAfter = if (selMax < originalText.length) originalText[selMax] else null

            val needsLeadingSpace = charBefore != null &&
                !charBefore.isWhitespace() &&
                charBefore !in NO_LEADING_SPACE_AFTER

            val needsTrailingSpace = charAfter != null &&
                !charAfter.isWhitespace() &&
                charAfter !in NO_TRAILING_SPACE_BEFORE

            val prefix = if (needsLeadingSpace) " " else ""
            val suffix = if (needsTrailingSpace) " " else ""
            val insertion = "$prefix$trimmed$suffix"

            val newText = originalText.replaceRange(selMin, selMax, insertion)
            val newCursorPos = selMin + prefix.length + trimmed.length
            return TextFieldValue(text = newText, selection = TextRange(newCursorPos))
        }

        internal fun insertDescriptionAfterRange(
            current: TextFieldValue,
            originalSelection: TextRange,
            description: String
        ): TextFieldValue {
            val trimmed = description.trim()
            if (trimmed.isEmpty()) return current

            val originalText = current.text
            val insertPos = originalSelection.max.coerceIn(0, originalText.length)
            val atEndOfLine = insertPos == originalText.length || originalText[insertPos] == '\n'

            return if (atEndOfLine) {
                val prefix = if (insertPos > 0 && originalText[insertPos - 1] != '\n') "\n" else ""
                val insertion = "$prefix$trimmed"
                val newText = originalText.replaceRange(insertPos, insertPos, insertion)
                TextFieldValue(
                    text = newText,
                    selection = TextRange(insertPos + insertion.length)
                )
            } else {
                insertDescriptionAtSelection(
                    current = current.copy(selection = TextRange(insertPos)),
                    description = trimmed
                )
            }
        }

        internal fun replaceSelectionWithGlossaryMarkup(
            current: TextFieldValue,
            targetRange: TextRange,
            markupToken: String
        ): TextFieldValue {
            val token = markupToken.trim()
            if (token.isEmpty()) return current

            val originalText = current.text
            val rawMin = targetRange.min.coerceIn(0, originalText.length)
            val rawMax = targetRange.max.coerceIn(rawMin, originalText.length)

            var innerStart = rawMin
            while (innerStart < rawMax && originalText[innerStart].isWhitespace()) {
                innerStart++
            }
            var innerEnd = rawMax
            while (innerEnd > innerStart && originalText[innerEnd - 1].isWhitespace()) {
                innerEnd--
            }

            if (innerStart == innerEnd) {
                // Collapsed cursor or whitespace-only selection: insert token with smart spacing
                val replaceStart = if (rawMin > 0 && originalText[rawMin - 1] == '?') rawMin - 1 else rawMin
                val charBefore = if (replaceStart > 0) originalText[replaceStart - 1] else null
                val charAfter = if (rawMax < originalText.length) originalText[rawMax] else null

                val needsLeadingSpace = charBefore != null &&
                    !charBefore.isWhitespace() &&
                    charBefore !in NO_LEADING_SPACE_AFTER
                val needsTrailingSpace = charAfter != null &&
                    !charAfter.isWhitespace() &&
                    charAfter !in NO_TRAILING_SPACE_BEFORE

                val prefix = if (needsLeadingSpace) " " else ""
                val suffix = if (needsTrailingSpace) " " else ""
                val insertion = "$prefix$token$suffix"
                val newText = originalText.replaceRange(replaceStart, rawMax, insertion)
                val newCursorPos = replaceStart + prefix.length + token.length
                return TextFieldValue(text = newText, selection = TextRange(newCursorPos))
            }

            // Non-empty selection: keep outer whitespace intact, avoid duplicate leading '?'
            val replaceStart = if (innerStart > 0 && originalText[innerStart - 1] == '?') {
                innerStart - 1
            } else {
                innerStart
            }
            val charBefore = if (replaceStart > 0) originalText[replaceStart - 1] else null
            val needsLeadingSpace = charBefore != null &&
                !charBefore.isWhitespace() &&
                charBefore !in NO_LEADING_SPACE_AFTER

            val prefix = if (needsLeadingSpace) " " else ""
            val replacement = "$prefix$token"
            val newText = originalText.replaceRange(replaceStart, innerEnd, replacement)
            val newCursorPos = replaceStart + replacement.length
            return TextFieldValue(text = newText, selection = TextRange(newCursorPos))
        }
    }

    private val _entry = MutableStateFlow<EntryWithCategories?>(null)
    val entry: StateFlow<EntryWithCategories?> = _entry.asStateFlow()

    val allCategories: StateFlow<List<Category>> = repository.realCategories
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val glossaryEntries: StateFlow<List<GlossaryEntry>> = repository.allGlossaryEntries
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val speechService: StateFlow<SpeechService> = settingsRepository.speechService
    val googleCloudApiKey: StateFlow<String> = settingsRepository.googleCloudApiKey
    val maxRecordingTime: StateFlow<Int> = settingsRepository.maxRecordingTime
    val silenceThreshold: StateFlow<Int> = settingsRepository.silenceThreshold
    val silenceTimeRequired: StateFlow<Int> = settingsRepository.silenceTimeRequired
    val geminiProvider: StateFlow<GeminiProvider> = settingsRepository.geminiProvider

    // Form States
    private val _entryContent = MutableStateFlow(TextFieldValue(""))
    val entryContent: StateFlow<TextFieldValue> = _entryContent.asStateFlow()

    private val _geminiDescriptionState = MutableStateFlow<GeminiDescriptionUiState>(
        GeminiDescriptionUiState.Idle
    )
    val geminiDescriptionState: StateFlow<GeminiDescriptionUiState> =
        _geminiDescriptionState.asStateFlow()

    private val geminiInsertionUndoBuffer = GeminiInsertionUndoBuffer()
    private val _hasGeminiInsertionUndo = MutableStateFlow(false)
    val hasGeminiInsertionUndo: StateFlow<Boolean> = _hasGeminiInsertionUndo.asStateFlow()

    private var geminiDescriptionJob: Job? = null

    private val _hasImage = MutableStateFlow(false)
    val hasImage: StateFlow<Boolean> = _hasImage.asStateFlow()

    private val _startDateTime = MutableStateFlow(Instant.now().toEpochMilli())
    val startDateTime: StateFlow<Long> = _startDateTime.asStateFlow()

    private val _stopDateTime = MutableStateFlow<Long?>(null)
    val stopDateTime: StateFlow<Long?> = _stopDateTime.asStateFlow()

    private val _zoneId = MutableStateFlow<String?>(
        if (entryId == null) ZoneId.systemDefault().id else null
    )
    val zoneId: StateFlow<String?> = _zoneId.asStateFlow()

    private val _selectedCategoryIds = MutableStateFlow<Set<Int>>(emptySet())
    val selectedCategoryIds: StateFlow<Set<Int>> = _selectedCategoryIds.asStateFlow()

    private val _isSaving = MutableStateFlow(false)
    val isSaving: StateFlow<Boolean> = _isSaving.asStateFlow()

    private val _saveCompleted = MutableStateFlow(false)
    val saveCompleted: StateFlow<Boolean> = _saveCompleted.asStateFlow()

    private val _createdEntryId = MutableStateFlow<UUID?>(null)
    val createdEntryId: StateFlow<UUID?> = _createdEntryId.asStateFlow()

    private val _saveError = MutableStateFlow<String?>(null)
    val saveError: StateFlow<String?> = _saveError.asStateFlow()

    init {
        viewModelScope.launch {
            if (entryId != null) {
                val dbEntry = repository.getEntryById(entryId)
                _entry.value = dbEntry
                dbEntry?.let {
                    _entryContent.value = TextFieldValue(
                        it.entry.content,
                        selection = TextRange(it.entry.content.length)
                    )
                    _startDateTime.value = it.entry.start_datetime
                    _stopDateTime.value = it.entry.stop_datetime
                    _zoneId.value = it.entry.zoneId
                    _hasImage.value = it.entry.hasImage
                    _selectedCategoryIds.value = it.categories
                        .filterNot { cat -> JournalConstants.isVirtualDeletedCategory(cat) }
                        .map { cat -> cat.id }
                        .filter { id -> id > 0 }
                        .toSet()
                }
            } else {
                val realCategories = repository.getRealCategoriesList()
                val initialCategories = when {
                    initialCategoryId != null && initialCategoryId > 0 -> {
                        val matched = realCategories.find { it.id == initialCategoryId }
                        listOfNotNull(matched ?: realCategories.firstOrNull())
                    }
                    else -> {
                        listOfNotNull(realCategories.firstOrNull())
                    }
                }
                val currentZoneId = ZoneId.systemDefault().id
                val newEntry = EntryWithCategories(
                    entry = JournalEntry(
                        id = UUID.randomUUID(),
                        content = "",
                        start_datetime = Instant.now().toEpochMilli(),
                        stop_datetime = null,
                        hasImage = false,
                        zoneId = currentZoneId
                    ),
                    categories = initialCategories
                )
                _entry.value = newEntry
                _entryContent.value = TextFieldValue(newEntry.entry.content)
                _startDateTime.value = newEntry.entry.start_datetime
                _stopDateTime.value = newEntry.entry.stop_datetime
                _zoneId.value = newEntry.entry.zoneId
                _hasImage.value = newEntry.entry.hasImage
                _selectedCategoryIds.value = newEntry.categories
                    .map { cat -> cat.id }
                    .filter { id -> id > 0 }
                    .toSet()
            }
        }
    }

    fun updateContent(newContent: TextFieldValue) {
        if (newContent.text != _entryContent.value.text) {
            clearGeminiInsertionUndoInternal()
        }
        _entryContent.value = newContent
    }

    fun insertDictatedText(recognizedText: String) {
        clearGeminiInsertionUndoInternal()
        _entryContent.value = mergeDictatedText(_entryContent.value, recognizedText)
    }

    fun requestGeminiDescription() {
        val current = _entryContent.value
        val fullText = current.text
        val selMin = current.selection.min.coerceIn(0, fullText.length)
        val selMax = current.selection.max.coerceIn(selMin, fullText.length)
        if (selMax <= selMin) return

        val selectedText = fullText.substring(selMin, selMax).trim()
        if (selectedText.isEmpty()) return

        val selectionRange = TextRange(selMin, selMax)
        val surroundingContext = if (settingsRepository.geminiIncludeContext.value) {
            GeminiPromptBuilder.extractSurroundingContext(
                fullText = fullText,
                selectionStart = selMin,
                selectionEnd = selMax
            )
        } else {
            null
        }

        launchGeminiDescription(
            selectedText = selectedText,
            selectionRange = selectionRange,
            surroundingContext = surroundingContext
        )
    }

    fun regenerateGeminiDescription() {
        val currentState = _geminiDescriptionState.value
        val (selectedText, selectionRange, surroundingContext) = when (currentState) {
            is GeminiDescriptionUiState.Editing -> Triple(
                currentState.selectedText,
                currentState.selectionRange,
                currentState.surroundingContext
            )
            is GeminiDescriptionUiState.Error -> Triple(
                currentState.selectedText,
                currentState.selectionRange,
                currentState.surroundingContext
            )
            is GeminiDescriptionUiState.Placing -> Triple(
                currentState.selectedText,
                currentState.selectionRange,
                currentState.surroundingContext
            )
            else -> return
        }
        launchGeminiDescription(
            selectedText = selectedText,
            selectionRange = selectionRange,
            surroundingContext = surroundingContext
        )
    }

    private fun launchGeminiDescription(
        selectedText: String,
        selectionRange: TextRange,
        surroundingContext: String?
    ) {
        geminiDescriptionJob?.cancel()
        _geminiDescriptionState.value = GeminiDescriptionUiState.Loading(
            selectedText = selectedText,
            selectionRange = selectionRange,
            surroundingContext = surroundingContext
        )

        val provider = settingsRepository.geminiProvider.value
        val apiKey = settingsRepository.geminiApiKey.value
        val systemInstruction = GeminiPromptBuilder.resolveSystemInstruction(
            settingsRepository.geminiSystemPrompt.value
        )

        geminiDescriptionJob = viewModelScope.launch {
            try {
                val result = descriptionGenerator.generateDescription(
                    selectedText = selectedText,
                    surroundingContext = surroundingContext,
                    provider = provider,
                    apiKey = apiKey,
                    systemInstruction = systemInstruction
                )
                _geminiDescriptionState.value = when (result) {
                    is GeminiDescriptionResult.Success -> GeminiDescriptionUiState.Editing(
                        selectedText = selectedText,
                        selectionRange = selectionRange,
                        surroundingContext = surroundingContext,
                        draftText = result.text,
                        source = result.source
                    )
                    is GeminiDescriptionResult.Error -> GeminiDescriptionUiState.Error(
                        selectedText = selectedText,
                        selectionRange = selectionRange,
                        surroundingContext = surroundingContext,
                        kind = result.kind,
                        detail = result.detail
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _geminiDescriptionState.value = GeminiDescriptionUiState.Error(
                    selectedText = selectedText,
                    selectionRange = selectionRange,
                    surroundingContext = surroundingContext,
                    kind = GeminiErrorKind.GENERIC,
                    detail = e.localizedMessage
                )
            }
        }
    }

    fun updateGeminiDraft(newDraft: String) {
        val currentState = _geminiDescriptionState.value
        if (currentState is GeminiDescriptionUiState.Editing) {
            _geminiDescriptionState.value = currentState.copy(draftText = newDraft)
        }
    }

    fun enterGeminiPlacementMode() {
        val currentState = _geminiDescriptionState.value
        if (currentState is GeminiDescriptionUiState.Editing && currentState.draftText.isNotBlank()) {
            _geminiDescriptionState.value = GeminiDescriptionUiState.Placing(
                selectedText = currentState.selectedText,
                selectionRange = currentState.selectionRange,
                surroundingContext = currentState.surroundingContext,
                textToInsert = currentState.draftText,
                source = currentState.source
            )
            // Collapse selection to end of the originally highlighted phrase so the user can
            // either tap immediately on a new target position or insert right away.
            val currentContent = _entryContent.value
            val cursorPos = currentState.selectionRange.max.coerceIn(0, currentContent.text.length)
            _entryContent.value = currentContent.copy(selection = TextRange(cursorPos))
        }
    }

    fun returnToEditingGeminiDescription() {
        val currentState = _geminiDescriptionState.value
        if (currentState is GeminiDescriptionUiState.Placing) {
            _geminiDescriptionState.value = GeminiDescriptionUiState.Editing(
                selectedText = currentState.selectedText,
                selectionRange = currentState.selectionRange,
                surroundingContext = currentState.surroundingContext,
                draftText = currentState.textToInsert,
                source = currentState.source
            )
        }
    }

    fun insertGeminiDescriptionAfterSelection(): Boolean {
        val currentState = _geminiDescriptionState.value
        if (currentState !is GeminiDescriptionUiState.Editing) return false
        if (currentState.draftText.isBlank()) return false

        val previous = _entryContent.value
        geminiInsertionUndoBuffer.record(previous)
        _hasGeminiInsertionUndo.value = true
        _entryContent.value = insertDescriptionAfterRange(
            current = previous,
            originalSelection = currentState.selectionRange,
            description = currentState.draftText
        )
        _geminiDescriptionState.value = GeminiDescriptionUiState.Idle
        return true
    }

    fun insertGeminiDescriptionAtCurrentSelection(): Boolean {
        val currentState = _geminiDescriptionState.value
        if (currentState !is GeminiDescriptionUiState.Placing) return false
        if (currentState.textToInsert.isBlank()) return false

        val previous = _entryContent.value
        geminiInsertionUndoBuffer.record(previous)
        _hasGeminiInsertionUndo.value = true
        _entryContent.value = insertDescriptionAtSelection(
            current = previous,
            description = currentState.textToInsert
        )
        _geminiDescriptionState.value = GeminiDescriptionUiState.Idle
        return true
    }

    fun currentGeminiInsertionUndoToken(): Long? = geminiInsertionUndoBuffer.currentTokenOrNull()

    fun undoLastGeminiInsertion(): Boolean {
        val restored = geminiInsertionUndoBuffer.consume() ?: return false
        _hasGeminiInsertionUndo.value = false
        _entryContent.value = restored
        return true
    }

    fun clearGeminiInsertionUndo(token: Long) {
        if (geminiInsertionUndoBuffer.clearIfMatches(token)) {
            _hasGeminiInsertionUndo.value = false
        }
    }

    private fun clearGeminiInsertionUndoInternal() {
        if (geminiInsertionUndoBuffer.hasSnapshot) {
            geminiInsertionUndoBuffer.clear()
            _hasGeminiInsertionUndo.value = false
        }
    }

    fun dismissGeminiDescription() {
        geminiDescriptionJob?.cancel()
        geminiDescriptionJob = null
        _geminiDescriptionState.value = GeminiDescriptionUiState.Idle
    }

    suspend fun saveGeminiDescriptionToGlossaryAndLink(): Boolean {
        val currentState = _geminiDescriptionState.value
        if (currentState !is GeminiDescriptionUiState.Editing) return false
        val draft = currentState.draftText.trim()
        if (draft.isEmpty()) return false

        val cleanTerm = GlossaryUtils.displayTerm(currentState.selectedText)
        if (cleanTerm.isEmpty()) return false

        val existing = repository.resolveGlossaryEntry(cleanTerm)
        val aliasesToUse = if (existing != null &&
            existing.normalizedTerm != GlossaryUtils.normalizeKey(cleanTerm)
        ) {
            GlossaryUtils.mergeAliases(existing.aliases, cleanTerm)
        } else {
            existing?.aliases ?: ""
        }
        val targetTerm = existing?.term ?: cleanTerm

        repository.saveGlossaryEntry(
            term = targetTerm,
            description = draft,
            aliases = aliasesToUse,
            existingId = existing?.id
        )

        val markup = GlossaryUtils.formatAsMarkup(cleanTerm)
        if (markup.isNotEmpty()) {
            clearGeminiInsertionUndoInternal()
            _entryContent.value = replaceSelectionWithGlossaryMarkup(
                current = _entryContent.value,
                targetRange = currentState.selectionRange,
                markupToken = markup
            )
        }
        _geminiDescriptionState.value = GeminiDescriptionUiState.Idle
        return true
    }

    suspend fun linkSelectionToExistingGlossaryEntry(targetEntry: GlossaryEntry): Boolean {
        val current = _entryContent.value
        val fullText = current.text
        val selMin = current.selection.min.coerceIn(0, fullText.length)
        val selMax = current.selection.max.coerceIn(selMin, fullText.length)
        val selectedRaw = if (selMax > selMin) fullText.substring(selMin, selMax) else ""
        val cleanSelection = GlossaryUtils.displayTerm(selectedRaw)

        val markup = if (cleanSelection.isNotEmpty()) {
            if (GlossaryUtils.normalizeKey(cleanSelection) != targetEntry.normalizedTerm) {
                repository.addAliasToGlossaryEntry(targetEntry.id, cleanSelection)
            }
            GlossaryUtils.formatAsMarkup(cleanSelection)
        } else {
            GlossaryUtils.formatAsMarkup(targetEntry.term)
        }
        if (markup.isEmpty()) return false

        clearGeminiInsertionUndoInternal()
        _entryContent.value = replaceSelectionWithGlossaryMarkup(
            current = current,
            targetRange = TextRange(selMin, selMax),
            markupToken = markup
        )
        return true
    }

    suspend fun createGlossaryEntryAndLinkSelection(
        term: String,
        description: String,
        aliases: String
    ): Boolean {
        val current = _entryContent.value
        val fullText = current.text
        val selMin = current.selection.min.coerceIn(0, fullText.length)
        val selMax = current.selection.max.coerceIn(selMin, fullText.length)
        val selectedRaw = if (selMax > selMin) fullText.substring(selMin, selMax) else ""
        val cleanSelection = GlossaryUtils.displayTerm(selectedRaw)
        val cleanTerm = GlossaryUtils.displayTerm(term)
        if (cleanTerm.isEmpty()) return false

        val effectiveAliases = if (cleanSelection.isNotEmpty() &&
            GlossaryUtils.normalizeKey(cleanSelection) != GlossaryUtils.normalizeKey(cleanTerm)
        ) {
            GlossaryUtils.mergeAliases(aliases, cleanSelection)
        } else {
            aliases
        }

        val saved = repository.saveGlossaryEntry(
            term = cleanTerm,
            description = description,
            aliases = effectiveAliases
        )

        val markup = if (cleanSelection.isNotEmpty()) {
            GlossaryUtils.formatAsMarkup(cleanSelection)
        } else {
            GlossaryUtils.formatAsMarkup(saved.term)
        }
        if (markup.isEmpty()) return false

        clearGeminiInsertionUndoInternal()
        _entryContent.value = replaceSelectionWithGlossaryMarkup(
            current = current,
            targetRange = TextRange(selMin, selMax),
            markupToken = markup
        )
        return true
    }

    suspend fun generateGlossarySuggestion(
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

    fun getSurroundingContextForCurrentSelection(): String? {
        if (!settingsRepository.geminiIncludeContext.value) return null
        val current = _entryContent.value
        val fullText = current.text
        if (fullText.isBlank()) return null
        val selMin = current.selection.min.coerceIn(0, fullText.length)
        val selMax = current.selection.max.coerceIn(selMin, fullText.length)
        return GeminiPromptBuilder.extractSurroundingContext(
            fullText = fullText,
            selectionStart = selMin,
            selectionEnd = selMax
        )
    }

    fun updateHasImage(hasImage: Boolean) {
        _hasImage.value = hasImage
    }

    fun updateStartDateTime(timeInMillis: Long) {
        _startDateTime.value = timeInMillis
    }

    fun updateStopDateTime(timeInMillis: Long?) {
        _stopDateTime.value = timeInMillis
    }

    fun updateZoneId(newZoneId: String?) {
        _zoneId.value = TimeZoneUtils.sanitizeZoneId(newZoneId)
    }

    fun toggleCategory(categoryId: Int, isSelected: Boolean) {
        if (categoryId <= 0) return
        _selectedCategoryIds.value = _selectedCategoryIds.value.toMutableSet().apply {
            if (isSelected) add(categoryId) else remove(categoryId)
        }
    }

    fun clearSaveError() {
        _saveError.value = null
    }

    fun saveEntry() {
        if (_isSaving.value || _saveCompleted.value) return
        val currentEntrySnapshot = _entry.value ?: return

        val selectedIds = _selectedCategoryIds.value.filter { it > 0 }
        val updatedContent = _entryContent.value.text
        val updatedStartDatetime = _startDateTime.value
        val updatedStopDatetime = _stopDateTime.value
        val updatedZoneId = TimeZoneUtils.sanitizeZoneId(_zoneId.value)
        val currentHasImage = _hasImage.value

        _isSaving.value = true
        _saveError.value = null

        viewModelScope.launch {
            try {
                withContext(NonCancellable) {
                    val categories = repository.getCategoriesByIds(selectedIds)
                    val entryToPersist = currentEntrySnapshot.entry.copy(
                        content = updatedContent,
                        start_datetime = updatedStartDatetime,
                        stop_datetime = updatedStopDatetime,
                        hasImage = currentHasImage,
                        zoneId = updatedZoneId
                    )
                    if (entryId == null) {
                        repository.insert(entryToPersist, categories)
                        _createdEntryId.value = entryToPersist.id
                    } else {
                        repository.update(entryToPersist, categories)
                    }
                }
                _saveCompleted.value = true
            } catch (e: Exception) {
                _isSaving.value = false
                _saveError.value = e.localizedMessage ?: "Failed to save entry"
            }
        }
    }

    override fun onCleared() {
        geminiDescriptionJob?.cancel()
        descriptionGenerator.close()
        super.onCleared()
    }
}

class EditEntryViewModelFactory(
    private val repository: JournalRepository,
    private val settingsRepository: SettingsRepository,
    private val entryId: UUID?,
    private val initialCategoryId: Int?,
    private val descriptionGenerator: GeminiDescriptionGenerator = HybridGeminiDescriptionGenerator()
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(EditEntryViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return EditEntryViewModel(
                repository = repository,
                settingsRepository = settingsRepository,
                entryId = entryId,
                initialCategoryId = initialCategoryId,
                descriptionGenerator = descriptionGenerator
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
