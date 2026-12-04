package com.example.voicejournal.ui.screens.importexport

import android.content.ContentResolver
import android.content.Context
import android.content.res.AssetFileDescriptor
import android.net.Uri
import android.system.Os
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.voicejournal.data.Category
import com.example.voicejournal.data.GlossaryEntry
import com.example.voicejournal.data.GlossaryIndex
import com.example.voicejournal.data.JournalBackupManager
import com.example.voicejournal.data.JournalConstants
import com.example.voicejournal.data.JournalEntry
import com.example.voicejournal.data.JournalRepository
import com.example.voicejournal.data.SharedEntriesExport
import com.example.voicejournal.di.Injector
import com.example.voicejournal.util.EntryMarkupFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import java.io.File
import java.io.IOException
import java.io.PushbackInputStream

internal data class DecodedSharedImportPayload(
    val entries: List<JournalEntry>,
    val glossary: List<GlossaryEntry> = emptyList()
)

class ImportViewModel(
    private val repository: JournalRepository,
    private val context: Context
) : ViewModel() {
    private val _entries = MutableStateFlow<List<JournalEntry>>(emptyList())
    val entries: StateFlow<List<JournalEntry>> = _entries.asStateFlow()

    private val _glossaryEntries = MutableStateFlow<List<GlossaryEntry>>(emptyList())
    val glossaryEntries: StateFlow<List<GlossaryEntry>> = _glossaryEntries.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    val categories: StateFlow<List<Category>> = repository.realCategories
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _selectedCategory = MutableStateFlow<Category?>(null)
    val selectedCategory: StateFlow<Category?> = _selectedCategory.asStateFlow()

    private val jsonFormat = Json { ignoreUnknownKeys = true }
    private var loadedUri: Uri? = null

    fun selectCategory(category: Category) {
        if (!JournalConstants.isVirtualDeletedCategory(category)) {
            _selectedCategory.value = category
        }
    }

    fun loadFile(uri: Uri, forceReload: Boolean = false) {
        if (!forceReload && loadedUri == uri && (_entries.value.isNotEmpty() || _isLoading.value)) {
            return
        }
        loadedUri = uri
        viewModelScope.launch {
            _isLoading.value = true
            _error.value = null
            try {
                val payload = withContext(Dispatchers.IO) {
                    validateAndDecodeStream(uri)
                }
                _entries.value = payload.entries
                _glossaryEntries.value = payload.glossary
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                Log.e("SECURITY_ERROR", "Blocked unauthorized URI access in ImportViewModel: $uri", e)
                _entries.value = emptyList()
                _glossaryEntries.value = emptyList()
                _error.value = "Zugriff verweigert: Die gewählte Dateiquelle ist nicht zulässig."
            } catch (e: JournalBackupManager.FileTooLargeException) {
                Log.w("ImportViewModel", "Rejected oversized import file", e)
                _entries.value = emptyList()
                _glossaryEntries.value = emptyList()
                _error.value = "Die ausgewählte Datei ist zu groß (maximal 10 MB erlaubt)."
            } catch (e: SerializationException) {
                // Do not expose raw parser snippets (which may contain file fragments) in UI
                Log.w("ImportViewModel", "Invalid .vj JSON format during import", e)
                _entries.value = emptyList()
                _glossaryEntries.value = emptyList()
                _error.value = "Ungültiges Dateiformat. Bitte wähle eine gültige .vj-Exportdatei aus."
            } catch (e: Exception) {
                Log.e("ImportViewModel", "Failed to read import file", e)
                _entries.value = emptyList()
                _glossaryEntries.value = emptyList()
                _error.value = "Die Datei konnte nicht gelesen werden."
            } finally {
                _isLoading.value = false
            }
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun validateAndDecodeStream(uri: Uri): DecodedSharedImportPayload {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) {
            throw SecurityException("Only content:// URIs are permitted for import.")
        }

        val afd = context.contentResolver.openAssetFileDescriptor(uri, "r")
            ?: throw IOException("AssetFileDescriptor is null")

        return afd.use { descriptor ->
            verifyNotInternalAppFile(descriptor)

            val declaredLength = descriptor.declaredLength
            if (declaredLength != AssetFileDescriptor.UNKNOWN_LENGTH && declaredLength > MAX_IMPORT_BYTES) {
                throw JournalBackupManager.FileTooLargeException(
                    "Declared length $declaredLength exceeds limit $MAX_IMPORT_BYTES"
                )
            }
            val statSize = descriptor.parcelFileDescriptor.statSize
            if (statSize > MAX_IMPORT_BYTES) {
                throw JournalBackupManager.FileTooLargeException(
                    "Stat size $statSize exceeds limit $MAX_IMPORT_BYTES"
                )
            }

            descriptor.createInputStream().use { rawStream ->
                val bounded = JournalBackupManager.BoundedInputStream(rawStream, maxBytes = MAX_IMPORT_BYTES)
                decodeSharedPayloadStream(bounded, jsonFormat)
            }
        }
    }

    private fun verifyNotInternalAppFile(descriptor: AssetFileDescriptor) {
        val fdPath = runCatching {
            Os.readlink("/proc/self/fd/${descriptor.parcelFileDescriptor.fd}")
        }.getOrNull() ?: return

        if (!fdPath.startsWith("/")) {
            // Non-filesystem descriptor (e.g. pipe/socket from a remote DocumentProvider)
            return
        }

        val canonicalTarget = File(fdPath).canonicalPath
        if (canonicalTarget.startsWith("/proc/") || canonicalTarget.startsWith("/sys/")) {
            throw SecurityException("Blocked system pseudo-filesystem path")
        }

        val appDataRoot = context.dataDir.canonicalPath
        val allowedExportDir = File(context.cacheDir, "shared_exports").canonicalPath

        val isInsideAppData = canonicalTarget == appDataRoot ||
            canonicalTarget.startsWith("$appDataRoot${File.separator}")
        val isInsideAllowedExportDir = canonicalTarget == allowedExportDir ||
            canonicalTarget.startsWith("$allowedExportDir${File.separator}")

        if (isInsideAppData && !isInsideAllowedExportDir) {
            throw SecurityException("Blocked confused-deputy access to private app file")
        }
    }

    fun removeEntry(entry: JournalEntry) {
        _entries.value = _entries.value.filter { it.id != entry.id }
    }

    fun saveEntries(onComplete: () -> Unit) {
        if (_isLoading.value) return
        val category = _selectedCategory.value ?: return
        val entriesToImport = _entries.value
        val referencedGlossary = filterReferencedGlossaryEntries(entriesToImport, _glossaryEntries.value)
        viewModelScope.launch {
            _isLoading.value = true
            _error.value = null
            try {
                withContext(NonCancellable) {
                    repository.importEntriesToCategory(entriesToImport, category, referencedGlossary)
                }
                onComplete()
            } catch (e: Exception) {
                Log.e("ImportViewModel", "Error saving imported entries", e)
                _error.value = "Fehler beim Speichern der importierten Einträge."
                _isLoading.value = false
            }
        }
    }

    companion object {
        private const val MAX_IMPORT_BYTES = JournalBackupManager.MAX_SHARED_IMPORT_BYTES

        @OptIn(ExperimentalSerializationApi::class)
        internal fun decodeSharedPayloadStream(
            stream: java.io.InputStream,
            jsonFormat: Json = Json { ignoreUnknownKeys = true }
        ): DecodedSharedImportPayload {
            val pushback = PushbackInputStream(stream, 4)
            val bom = ByteArray(3)
            var bomRead = 0
            while (bomRead < 3) {
                val r = pushback.read(bom, bomRead, 3 - bomRead)
                if (r == -1) break
                bomRead += r
            }
            val isUtf8Bom = bomRead == 3 &&
                bom[0] == 0xEF.toByte() &&
                bom[1] == 0xBB.toByte() &&
                bom[2] == 0xBF.toByte()
            if (!isUtf8Bom && bomRead > 0) {
                pushback.unread(bom, 0, bomRead)
            }

            var firstNonWs: Int
            do {
                firstNonWs = pushback.read()
            } while (firstNonWs != -1 && (firstNonWs == ' '.code || firstNonWs == '\t'.code || firstNonWs == '\n'.code || firstNonWs == '\r'.code))

            if (firstNonWs == -1) {
                throw SerializationException("Empty JSON payload")
            }
            pushback.unread(firstNonWs)

            return when (firstNonWs.toChar()) {
                '{' -> {
                    val shared = jsonFormat.decodeFromStream<SharedEntriesExport>(pushback)
                    DecodedSharedImportPayload(
                        entries = shared.entries,
                        glossary = shared.glossary
                    )
                }
                '[' -> {
                    val list = jsonFormat.decodeFromStream<List<JournalEntry>>(pushback)
                    DecodedSharedImportPayload(entries = list)
                }
                else -> throw SerializationException("Unexpected JSON root token: ${firstNonWs.toChar()}")
            }
        }

        internal fun filterReferencedGlossaryEntries(
            entries: List<JournalEntry>,
            glossary: List<GlossaryEntry>
        ): List<GlossaryEntry> {
            if (glossary.isEmpty() || entries.isEmpty()) return emptyList()
            val referencedKeys = entries
                .flatMapTo(LinkedHashSet()) { EntryMarkupFormatter.extractGlossaryKeys(it.content) }
            if (referencedKeys.isEmpty()) return glossary
            val index = GlossaryIndex.fromEntries(glossary)
            val matchedIds = referencedKeys.mapNotNullTo(HashSet()) { index.resolve(it)?.id }
            return if (matchedIds.isEmpty()) glossary else glossary.filter { it.id in matchedIds }
        }
    }
}

class ImportViewModelFactory(private val context: Context) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(ImportViewModel::class.java)) {
            val repository = Injector.provideJournalRepository(context)
            @Suppress("UNCHECKED_CAST")
            return ImportViewModel(repository, context.applicationContext) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
