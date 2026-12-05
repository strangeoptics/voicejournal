package com.example.voicejournal

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloseFullscreen
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.toColorInt
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.example.voicejournal.data.Category
import com.example.voicejournal.di.Injector
import com.example.voicejournal.ui.components.GeminiDescriptionBottomSheet
import com.example.voicejournal.ui.components.GeminiPlacementBanner
import com.example.voicejournal.ui.components.GlossaryEditorLinkBottomSheet
import com.example.voicejournal.ui.components.PublicIcon
import com.example.voicejournal.ui.components.TimeZonePickerDialog
import com.example.voicejournal.ui.theme.VoicejournalTheme
import com.example.voicejournal.util.DateFormatters
import com.example.voicejournal.util.SpeechRecognitionManager
import com.example.voicejournal.util.TimeZoneUtils
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import kotlin.math.abs

class EditEntryActivity : ComponentActivity() {

    private val entryId: UUID? by lazy {
        intent.getStringExtra(EXTRA_ENTRY_ID)?.let { UUID.fromString(it) }
    }

    private val initialCategoryId: Int? by lazy {
        intent.takeIf { it.hasExtra(EXTRA_CATEGORY_ID) }
            ?.getIntExtra(EXTRA_CATEGORY_ID, -1)
            ?.takeIf { it > 0 }
    }

    private val viewModel: EditEntryViewModel by viewModels {
        EditEntryViewModelFactory(
            Injector.provideJournalRepository(this),
            Injector.provideSettingsRepository(this),
            entryId,
            initialCategoryId,
            Injector.provideGeminiDescriptionGenerator()
        )
    }

    private lateinit var speechRecognitionManager: SpeechRecognitionManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        speechRecognitionManager = SpeechRecognitionManager(
            context = applicationContext,
            onTextRecognized = viewModel::insertDictatedText,
            scope = lifecycleScope,
            onError = { error ->
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        Toast.makeText(
                            this,
                            SpeechRecognitionManager.errorMessageForCode(this, error),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        )

        setContent {
            VoicejournalTheme {
                val entry by viewModel.entry.collectAsStateWithLifecycle()
                val allCategories by viewModel.allCategories.collectAsStateWithLifecycle()

                entry?.let {
                    EditEntryScreen(
                        isNewEntry = entryId == null,
                        allCategories = allCategories,
                        onNavigateUp = { finish() },
                        onSaveCompleted = { createdId ->
                            if (createdId != null) {
                                setResult(
                                    RESULT_OK,
                                    Intent().putExtra(MainActivity.EXTRA_ENTRY_ID, createdId.toString())
                                )
                            } else {
                                setResult(RESULT_OK)
                            }
                            finish()
                        },
                        speechRecognitionManager = speechRecognitionManager,
                        viewModel = viewModel
                    )
                } ?: run {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::speechRecognitionManager.isInitialized) {
            speechRecognitionManager.warmup(viewModel.speechService.value)
        }
    }

    override fun onStop() {
        super.onStop()
        if (::speechRecognitionManager.isInitialized) {
            speechRecognitionManager.stopListening()
        }
    }

    override fun onDestroy() {
        if (::speechRecognitionManager.isInitialized) {
            speechRecognitionManager.destroy()
        }
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_ENTRY_ID = "extra_entry_id"
        private const val EXTRA_CATEGORY_ID = "extra_category_id"

        fun newIntent(context: Context, entryId: UUID): Intent {
            return Intent(context, EditEntryActivity::class.java).apply {
                putExtra(EXTRA_ENTRY_ID, entryId.toString())
            }
        }

        fun newIntentForNewEntry(context: Context, categoryId: Int? = null): Intent {
            return Intent(context, EditEntryActivity::class.java).apply {
                if (categoryId != null && categoryId > 0) {
                    putExtra(EXTRA_CATEGORY_ID, categoryId)
                }
            }
        }
    }
}

private enum class ActiveEntryPicker {
    START_DATE,
    START_TIME,
    STOP_DATE,
    STOP_TIME,
    TIME_ZONE
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditEntryScreen(
    isNewEntry: Boolean,
    allCategories: List<Category>,
    onNavigateUp: () -> Unit,
    onSaveCompleted: (UUID?) -> Unit = { onNavigateUp() },
    speechRecognitionManager: SpeechRecognitionManager,
    viewModel: EditEntryViewModel
) {
    val entryContent by viewModel.entryContent.collectAsStateWithLifecycle()
    val geminiDescriptionState by viewModel.geminiDescriptionState.collectAsStateWithLifecycle()
    val hasGeminiInsertionUndo by viewModel.hasGeminiInsertionUndo.collectAsStateWithLifecycle()
    val glossaryEntries by viewModel.glossaryEntries.collectAsStateWithLifecycle()
    val hasImage by viewModel.hasImage.collectAsStateWithLifecycle()
    val startDateTimeMillis by viewModel.startDateTime.collectAsStateWithLifecycle()
    val stopDateTimeMillis by viewModel.stopDateTime.collectAsStateWithLifecycle()
    val zoneId by viewModel.zoneId.collectAsStateWithLifecycle()
    val selectedCategoryIds by viewModel.selectedCategoryIds.collectAsStateWithLifecycle()
    val isSaving by viewModel.isSaving.collectAsStateWithLifecycle()
    val saveCompleted by viewModel.saveCompleted.collectAsStateWithLifecycle()
    val createdEntryId by viewModel.createdEntryId.collectAsStateWithLifecycle()
    val saveError by viewModel.saveError.collectAsStateWithLifecycle()

    val activeZone = remember(zoneId) {
        TimeZoneUtils.resolveZoneId(zoneId)
    }

    val startDateTime = remember(startDateTimeMillis, activeZone) {
        LocalDateTime.ofInstant(Instant.ofEpochMilli(startDateTimeMillis), activeZone)
    }

    val stopDateTime = remember(stopDateTimeMillis, activeZone) {
        stopDateTimeMillis?.let {
            LocalDateTime.ofInstant(Instant.ofEpochMilli(it), activeZone)
        }
    }

    var activePicker by rememberSaveable { mutableStateOf<ActiveEntryPicker?>(null) }
    var isAdditionalOptionsExpanded by rememberSaveable {
        mutableStateOf(stopDateTimeMillis != null)
    }
    var isContentExpanded by rememberSaveable { mutableStateOf(false) }
    var showGlossaryLinkSheet by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(hasGeminiInsertionUndo) {
        if (!hasGeminiInsertionUndo) {
            snackbarHostState.currentSnackbarData?.dismiss()
        }
    }

    EntryPickerDialogs(
        activePicker = activePicker,
        startDateTime = startDateTime,
        stopDateTime = stopDateTime,
        activeZone = activeZone,
        zoneId = zoneId,
        referenceMillis = startDateTimeMillis,
        onUpdateStartMillis = viewModel::updateStartDateTime,
        onUpdateStopMillis = viewModel::updateStopDateTime,
        onUpdateZoneId = viewModel::updateZoneId,
        onDismiss = { activePicker = null }
    )

    val context = LocalContext.current
    val isRecording by speechRecognitionManager.isRecording.collectAsStateWithLifecycle()

    LaunchedEffect(saveCompleted) {
        if (saveCompleted) {
            onSaveCompleted(createdEntryId)
        }
    }

    LaunchedEffect(saveError) {
        saveError?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            viewModel.clearSaveError()
        }
    }

    val speechService by viewModel.speechService.collectAsStateWithLifecycle()
    val googleCloudApiKey by viewModel.googleCloudApiKey.collectAsStateWithLifecycle()
    val maxRecordingTime by viewModel.maxRecordingTime.collectAsStateWithLifecycle()
    val silenceThreshold by viewModel.silenceThreshold.collectAsStateWithLifecycle()
    val silenceTimeRequired by viewModel.silenceTimeRequired.collectAsStateWithLifecycle()

    val startDictation = {
        speechRecognitionManager.startListening(
            service = speechService,
            apiKey = googleCloudApiKey,
            maxRecordingTimeSeconds = maxRecordingTime,
            silenceThreshold = silenceThreshold,
            silenceTimeRequired = silenceTimeRequired
        )
    }

    val recordAudioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { isGranted ->
            if (isGranted) {
                startDictation()
            }
        }
    )

    val hasNonBlankSelection = remember(entryContent) {
        val sel = entryContent.selection
        if (sel.collapsed) {
            false
        } else {
            val min = sel.min.coerceIn(0, entryContent.text.length)
            val max = sel.max.coerceIn(min, entryContent.text.length)
            max > min && entryContent.text.substring(min, max).isNotBlank()
        }
    }

    val copyDescriptionToClipboard: (String) -> Unit = { textToCopy ->
        val trimmed = textToCopy.trim()
        if (trimmed.isNotEmpty()) {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText("Gemini Description", trimmed))
            Toast.makeText(
                context,
                context.getString(R.string.gemini_copied_toast),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    val showGeminiInsertedUndoSnackbar: () -> Unit = {
        val undoToken = viewModel.currentGeminiInsertionUndoToken()
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            val result = snackbarHostState.showSnackbar(
                message = context.getString(R.string.gemini_inserted_toast),
                actionLabel = context.getString(R.string.action_undo),
                withDismissAction = true,
                duration = SnackbarDuration.Long
            )
            if (result == SnackbarResult.ActionPerformed) {
                viewModel.undoLastGeminiInsertion()
            } else if (undoToken != null) {
                viewModel.clearGeminiInsertionUndo(undoToken)
            }
        }
    }

    GeminiDescriptionBottomSheet(
        state = geminiDescriptionState,
        onDraftChanged = viewModel::updateGeminiDraft,
        onRegenerate = viewModel::regenerateGeminiDescription,
        onCopy = copyDescriptionToClipboard,
        onInsertAfterSelection = {
            if (viewModel.insertGeminiDescriptionAfterSelection()) {
                showGeminiInsertedUndoSnackbar()
            }
        },
        onChoosePosition = viewModel::enterGeminiPlacementMode,
        onSaveToGlossaryAndLink = {
            scope.launch {
                if (viewModel.saveGeminiDescriptionToGlossaryAndLink()) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.glossary_saved_and_linked_toast),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        },
        onOpenSettings = {
            viewModel.dismissGeminiDescription()
            context.startActivity(Intent(context, SettingsActivity::class.java))
        },
        onDismiss = viewModel::dismissGeminiDescription
    )

    if (showGlossaryLinkSheet) {
        val selMin = entryContent.selection.min.coerceIn(0, entryContent.text.length)
        val selMax = entryContent.selection.max.coerceIn(selMin, entryContent.text.length)
        val currentSelection = if (selMax > selMin) {
            entryContent.text.substring(selMin, selMax)
        } else {
            ""
        }
        val surroundingContext = remember(showGlossaryLinkSheet, entryContent) {
            viewModel.getSurroundingContextForCurrentSelection()
        }

        GlossaryEditorLinkBottomSheet(
            selectedText = currentSelection,
            surroundingContext = surroundingContext,
            entries = glossaryEntries,
            onLinkExistingEntry = { entry ->
                if (viewModel.linkSelectionToExistingGlossaryEntry(entry)) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.glossary_link_inserted_toast),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onCreateAndLinkEntry = { term, description, aliases ->
                if (viewModel.createGlossaryEntryAndLinkSelection(term, description, aliases)) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.glossary_saved_and_linked_toast),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onSuggestWithGemini = viewModel::generateGlossarySuggestion,
            onOpenSettings = {
                showGlossaryLinkSheet = false
                context.startActivity(Intent(context, SettingsActivity::class.java))
            },
            onDismiss = { showGlossaryLinkSheet = false }
        )
    }

    Scaffold(
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.imePadding()
            )
        },
        topBar = {
            TopAppBar(
                title = { Text(if (isNewEntry) "New Entry" else "Edit Entry") },
                navigationIcon = {
                    IconButton(onClick = onNavigateUp, enabled = !isSaving) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (hasNonBlankSelection && geminiDescriptionState is GeminiDescriptionUiState.Idle) {
                        IconButton(onClick = viewModel::requestGeminiDescription) {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = stringResource(R.string.gemini_describe_action),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    IconButton(onClick = { showGlossaryLinkSheet = true }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.MenuBook,
                            contentDescription = stringResource(R.string.glossary_link_in_editor_action),
                            tint = if (hasNonBlankSelection) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                    IconButton(onClick = { isContentExpanded = !isContentExpanded }) {
                        Icon(
                            imageVector = if (isContentExpanded) {
                                Icons.Default.CloseFullscreen
                            } else {
                                Icons.Default.OpenInFull
                            },
                            contentDescription = stringResource(
                                if (isContentExpanded) {
                                    R.string.edit_entry_collapse_content
                                } else {
                                    R.string.edit_entry_expand_content
                                }
                            )
                        )
                    }
                    IconButton(onClick = {
                        if (isRecording) {
                            speechRecognitionManager.stopListening()
                        } else {
                            when (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)) {
                                PackageManager.PERMISSION_GRANTED -> startDictation()
                                else -> recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }
                    }) {
                        Icon(
                            imageVector = if (isRecording) Icons.Default.Stop else Icons.Default.Mic,
                            contentDescription = if (isRecording) "Stop Recording" else "Start Recording"
                        )
                    }
                    IconButton(
                        onClick = { viewModel.saveEntry() },
                        enabled = !isSaving
                    ) {
                        Icon(Icons.Default.Done, contentDescription = "Save Entry")
                    }
                }
            )
        }
    ) { padding ->
        val scrollState = rememberScrollState()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 16.dp)
                .then(
                    if (isContentExpanded) Modifier else Modifier.verticalScroll(scrollState)
                )
        ) {
            val configuration = LocalConfiguration.current
            val screenHeight = configuration.screenHeightDp.dp

            val placingState = geminiDescriptionState as? GeminiDescriptionUiState.Placing
            AnimatedVisibility(
                visible = placingState != null,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                placingState?.let { state ->
                    GeminiPlacementBanner(
                        state = state,
                        onInsertHere = {
                            if (viewModel.insertGeminiDescriptionAtCurrentSelection()) {
                                showGeminiInsertedUndoSnackbar()
                            }
                        },
                        onCopy = copyDescriptionToClipboard,
                        onEdit = viewModel::returnToEditingGeminiDescription,
                        onCancel = viewModel::dismissGeminiDescription,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
            }

            OutlinedTextField(
                value = entryContent,
                onValueChange = { viewModel.updateContent(it) },
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (isContentExpanded) {
                            Modifier.weight(1f)
                        } else {
                            Modifier.height(screenHeight / 3)
                        }
                    ),
                label = { Text("Content") }
            )

            if (!isContentExpanded) {
                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ReadOnlyPickerField(
                        value = startDateTime.format(DateFormatters.ISO_DATE),
                        label = "Start Date",
                        trailingIcon = Icons.Default.DateRange,
                        trailingIconContentDescription = "Select Start Date",
                        onClick = { activePicker = ActiveEntryPicker.START_DATE },
                        modifier = Modifier.weight(1f)
                    )
                    ReadOnlyPickerField(
                        value = startDateTime.format(DateFormatters.TIME_HM),
                        label = "Start Time",
                        trailingIcon = Icons.Default.Schedule,
                        trailingIconContentDescription = "Select Start Time",
                        onClick = { activePicker = ActiveEntryPicker.START_TIME },
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))

                val zoneDisplayText = remember(zoneId, activeZone, startDateTimeMillis) {
                    val formatted = TimeZoneUtils.formatZoneLabel(activeZone, startDateTimeMillis)
                    if (zoneId == null) "System ($formatted)" else formatted
                }
                val hasImageSummaryLabel = stringResource(R.string.edit_entry_has_image_summary)
                val additionalOptionsSummary = remember(
                    startDateTime,
                    stopDateTime,
                    zoneDisplayText,
                    hasImage,
                    hasImageSummaryLabel
                ) {
                    buildList {
                        if (stopDateTime != null) {
                            val formattedStop = if (stopDateTime.toLocalDate() == startDateTime.toLocalDate()) {
                                stopDateTime.format(DateFormatters.TIME_HM)
                            } else {
                                "${stopDateTime.format(DateFormatters.ISO_DATE)} ${stopDateTime.format(DateFormatters.TIME_HM)}"
                            }
                            add(formattedStop)
                        }
                        add(zoneDisplayText)
                        if (hasImage) {
                            add(hasImageSummaryLabel)
                        }
                    }.joinToString(" · ")
                }

                AdditionalEntryOptionsSection(
                    expanded = isAdditionalOptionsExpanded,
                    summary = additionalOptionsSummary,
                    stopDateText = stopDateTime?.format(DateFormatters.ISO_DATE) ?: "",
                    stopTimeText = stopDateTime?.format(DateFormatters.TIME_HM) ?: "",
                    zoneDisplayText = zoneDisplayText,
                    hasImage = hasImage,
                    onToggleExpanded = { isAdditionalOptionsExpanded = !isAdditionalOptionsExpanded },
                    onSelectStopDate = { activePicker = ActiveEntryPicker.STOP_DATE },
                    onSelectStopTime = { activePicker = ActiveEntryPicker.STOP_TIME },
                    onClearStopDateTime = { viewModel.updateStopDateTime(null) },
                    onSelectTimeZone = { activePicker = ActiveEntryPicker.TIME_ZONE },
                    onHasImageChange = { viewModel.updateHasImage(it) },
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(8.dp))

                EntryCategoriesSection(
                    categories = allCategories,
                    selectedCategoryIds = selectedCategoryIds,
                    onToggleCategory = viewModel::toggleCategory,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun EntryCategoriesSection(
    categories: List<Category>,
    selectedCategoryIds: Set<Int>,
    onToggleCategory: (Int, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val surfaceColor = MaterialTheme.colorScheme.surface
    val outlineColor = MaterialTheme.colorScheme.outlineVariant

    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        categories.forEach { category ->
            val isSelected = category.id in selectedCategoryIds
            val dotColor = remember(category.color) {
                parseCategoryDotColor(category.color)
            }
            val needsDotBorder = dotColor != null &&
                abs(dotColor.luminance() - surfaceColor.luminance()) < 0.12f

            FilterChip(
                selected = isSelected,
                onClick = { onToggleCategory(category.id, !isSelected) },
                label = {
                    Text(
                        text = category.category,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = when {
                    isSelected -> {
                        {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                modifier = Modifier.size(FilterChipDefaults.IconSize)
                            )
                        }
                    }
                    dotColor != null -> {
                        {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                                    .then(
                                        if (needsDotBorder) {
                                            Modifier.border(0.75.dp, outlineColor, CircleShape)
                                        } else {
                                            Modifier
                                        }
                                    )
                            )
                        }
                    }
                    else -> null
                }
            )
        }
    }
}

private fun parseCategoryDotColor(colorHex: String): Color? {
    if (colorHex.isBlank()) return null
    return runCatching { Color(colorHex.trim().toColorInt()) }.getOrNull()
}

@Composable
private fun AdditionalEntryOptionsSection(
    expanded: Boolean,
    summary: String,
    stopDateText: String,
    stopTimeText: String,
    zoneDisplayText: String,
    hasImage: Boolean,
    onToggleExpanded: () -> Unit,
    onSelectStopDate: () -> Unit,
    onSelectStopTime: () -> Unit,
    onClearStopDateTime: () -> Unit,
    onSelectTimeZone: () -> Unit,
    onHasImageChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        label = "AdditionalOptionsChevronRotation"
    )

    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onToggleExpanded)
                .defaultMinSize(minHeight = 48.dp)
                .padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.edit_entry_additional_options),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                if (!expanded) {
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Icon(
                imageVector = Icons.Default.ExpandMore,
                contentDescription = stringResource(
                    if (expanded) {
                        R.string.edit_entry_collapse_options
                    } else {
                        R.string.edit_entry_expand_options
                    }
                ),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.rotate(chevronRotation)
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ReadOnlyPickerField(
                        value = stopDateText,
                        label = "Stop Date",
                        trailingIcon = Icons.Default.DateRange,
                        trailingIconContentDescription = "Select Stop Date",
                        onClick = onSelectStopDate,
                        modifier = Modifier.weight(1f)
                    )
                    ReadOnlyPickerField(
                        value = stopTimeText,
                        label = "Stop Time",
                        trailingIcon = Icons.Default.Schedule,
                        trailingIconContentDescription = "Select Stop Time",
                        onClick = onSelectStopTime,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onClearStopDateTime) {
                        Icon(Icons.Default.Clear, contentDescription = "Clear Stop Time")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ReadOnlyPickerField(
                        value = zoneDisplayText,
                        label = "Time Zone",
                        trailingIcon = PublicIcon,
                        trailingIconContentDescription = "Select Time Zone",
                        onClick = onSelectTimeZone,
                        modifier = Modifier.weight(1f)
                    )
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onHasImageChange(!hasImage) }
                            .padding(top = 2.dp, bottom = 2.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = hasImage,
                            onCheckedChange = onHasImageChange
                        )
                        Text(
                            text = "Has Image",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReadOnlyPickerField(
    value: String,
    label: String,
    trailingIcon: ImageVector,
    trailingIconContentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val currentOnClick by rememberUpdatedState(onClick)
    LaunchedEffect(interactionSource) {
        interactionSource.interactions.collect { interaction ->
            if (interaction is PressInteraction.Release) {
                currentOnClick()
            }
        }
    }
    OutlinedTextField(
        value = value,
        onValueChange = {},
        label = { Text(label) },
        readOnly = true,
        singleLine = true,
        modifier = modifier,
        interactionSource = interactionSource,
        trailingIcon = { Icon(trailingIcon, contentDescription = trailingIconContentDescription) }
    )
}

@Composable
private fun EntryPickerDialogs(
    activePicker: ActiveEntryPicker?,
    startDateTime: LocalDateTime,
    stopDateTime: LocalDateTime?,
    activeZone: ZoneId,
    zoneId: String?,
    referenceMillis: Long,
    onUpdateStartMillis: (Long) -> Unit,
    onUpdateStopMillis: (Long?) -> Unit,
    onUpdateZoneId: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    when (activePicker) {
        ActiveEntryPicker.START_DATE -> {
            EntryDatePickerDialog(
                initialDate = startDateTime.toLocalDate(),
                onDateSelected = { selectedDate ->
                    onUpdateStartMillis(startDateTime.with(selectedDate).atZone(activeZone).toInstant().toEpochMilli())
                    onDismiss()
                },
                onDismiss = onDismiss
            )
        }
        ActiveEntryPicker.START_TIME -> {
            EntryTimePickerDialog(
                initialHour = startDateTime.hour,
                initialMinute = startDateTime.minute,
                onTimeSelected = { hour, minute ->
                    val updated = startDateTime.withHour(hour).withMinute(minute)
                    onUpdateStartMillis(updated.atZone(activeZone).toInstant().toEpochMilli())
                    onDismiss()
                },
                onDismiss = onDismiss
            )
        }
        ActiveEntryPicker.STOP_DATE -> {
            val baseDateTime = stopDateTime ?: LocalDateTime.now(activeZone)
            EntryDatePickerDialog(
                initialDate = baseDateTime.toLocalDate(),
                onDateSelected = { selectedDate ->
                    val updated = (stopDateTime ?: LocalDateTime.now(activeZone)).with(selectedDate)
                    onUpdateStopMillis(updated.atZone(activeZone).toInstant().toEpochMilli())
                    onDismiss()
                },
                onDismiss = onDismiss
            )
        }
        ActiveEntryPicker.STOP_TIME -> {
            val baseDateTime = stopDateTime ?: LocalDateTime.now(activeZone)
            EntryTimePickerDialog(
                initialHour = baseDateTime.hour,
                initialMinute = baseDateTime.minute,
                onTimeSelected = { hour, minute ->
                    val updated = (stopDateTime ?: LocalDateTime.now(activeZone))
                        .withHour(hour)
                        .withMinute(minute)
                    onUpdateStopMillis(updated.atZone(activeZone).toInstant().toEpochMilli())
                    onDismiss()
                },
                onDismiss = onDismiss
            )
        }
        ActiveEntryPicker.TIME_ZONE -> {
            TimeZonePickerDialog(
                selectedZoneId = zoneId,
                referenceMillis = referenceMillis,
                onZoneSelected = { selected ->
                    onUpdateZoneId(selected)
                    onDismiss()
                },
                onDismiss = onDismiss
            )
        }
        null -> Unit
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EntryDatePickerDialog(
    initialDate: LocalDate,
    onDateSelected: (LocalDate) -> Unit,
    onDismiss: () -> Unit
) {
    val datePickerState = rememberDatePickerState(
        initialSelectedDateMillis = TimeZoneUtils.localDateToDatePickerMillis(initialDate)
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                val selectedMillis = datePickerState.selectedDateMillis
                if (selectedMillis != null) {
                    onDateSelected(TimeZoneUtils.datePickerMillisToLocalDate(selectedMillis))
                } else {
                    onDismiss()
                }
            }) { Text("OK") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    ) {
        DatePicker(state = datePickerState)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EntryTimePickerDialog(
    initialHour: Int,
    initialMinute: Int,
    onTimeSelected: (Int, Int) -> Unit,
    onDismiss: () -> Unit
) {
    val timePickerState = rememberTimePickerState(
        initialHour = initialHour,
        initialMinute = initialMinute,
        is24Hour = true
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select Time") },
        text = {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                TimePicker(state = timePickerState)
            }
        },
        confirmButton = {
            TextButton(onClick = { onTimeSelected(timePickerState.hour, timePickerState.minute) }) {
                Text("OK")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Preview(showBackground = true, name = "Additional Options Collapsed")
@Composable
private fun AdditionalEntryOptionsCollapsedPreview() {
    VoicejournalTheme(dynamicColor = false) {
        Surface {
            AdditionalEntryOptionsSection(
                expanded = false,
                summary = "System (Europe/Berlin (UTC+1)) · Has Image",
                stopDateText = "",
                stopTimeText = "",
                zoneDisplayText = "System (Europe/Berlin (UTC+1))",
                hasImage = true,
                onToggleExpanded = {},
                onSelectStopDate = {},
                onSelectStopTime = {},
                onClearStopDateTime = {},
                onSelectTimeZone = {},
                onHasImageChange = {},
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            )
        }
    }
}

@Preview(showBackground = true, name = "Categories FlowRow")
@Composable
private fun EntryCategoriesSectionPreview() {
    val sampleCategories = listOf(
        Category(id = 1, category = "Tagebuch", aliases = "", color = "#4CAF50"),
        Category(id = 2, category = "Termine", aliases = "", color = "#2196F3"),
        Category(id = 3, category = "Aufgaben", aliases = "", color = "#FF9800"),
        Category(id = 4, category = "Einkauf", aliases = "", color = "#9C27B0"),
        Category(id = 5, category = "Arbeit", aliases = "", color = "#3F51B5"),
        Category(id = 6, category = "Ideen", aliases = "", color = "#FFC107"),
        Category(id = 7, category = "Sport", aliases = "", color = "#E91E63"),
        Category(id = 8, category = "Arzt", aliases = "", color = "#F44336"),
        Category(id = 9, category = "Reisen", aliases = "", color = "#00BCD4"),
        Category(id = 10, category = "Notizen", aliases = "", color = "#FFFFFF")
    )
    VoicejournalTheme(dynamicColor = false) {
        Surface {
            EntryCategoriesSection(
                categories = sampleCategories,
                selectedCategoryIds = setOf(1, 5),
                onToggleCategory = { _, _ -> },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            )
        }
    }
}

@Preview(showBackground = true, name = "Additional Options Expanded")
@Composable
private fun AdditionalEntryOptionsExpandedPreview() {
    VoicejournalTheme(dynamicColor = false) {
        Surface {
            AdditionalEntryOptionsSection(
                expanded = true,
                summary = "15:00 · Europe/Berlin (UTC+1)",
                stopDateText = "2026-12-04",
                stopTimeText = "15:00",
                zoneDisplayText = "Europe/Berlin (UTC+1)",
                hasImage = true,
                onToggleExpanded = {},
                onSelectStopDate = {},
                onSelectStopTime = {},
                onClearStopDateTime = {},
                onSelectTimeZone = {},
                onHasImageChange = {},
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            )
        }
    }
}

