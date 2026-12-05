package com.example.voicejournal.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.voicejournal.MlKitModelUiState
import com.example.voicejournal.R
import com.example.voicejournal.data.GeminiProvider
import com.example.voicejournal.data.SettingsRepository
import com.example.voicejournal.data.SpeechService
import com.example.voicejournal.ui.theme.VoicejournalTheme
import com.example.voicejournal.util.GeminiPromptBuilder
import com.example.voicejournal.worker.LocationWorker
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

private val TopGroupShape = RoundedCornerShape(
    topStart = 22.dp,
    topEnd = 22.dp,
    bottomStart = 4.dp,
    bottomEnd = 4.dp
)
private val MiddleGroupShape = RoundedCornerShape(4.dp)
private val BottomGroupShape = RoundedCornerShape(
    topStart = 4.dp,
    topEnd = 4.dp,
    bottomStart = 22.dp,
    bottomEnd = 22.dp
)
private val SingleGroupShape = RoundedCornerShape(22.dp)
private val InputFieldShape = RoundedCornerShape(14.dp)

private val TruncationPresets = listOf(80, 160, 300, 500)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    isGpsTrackingEnabled: Boolean,
    isWebServerEnabled: Boolean,
    isWebServerGeminiProxyEnabled: Boolean = true,
    ipAddress: String,
    dnsName: String,
    gpsInterval: Int,
    currentSpeechService: SpeechService,
    currentApiKey: String,
    maxRecordingTime: Int,
    silenceThreshold: Int,
    silenceTimeRequired: Int,
    truncationLength: Int,
    isDeveloperModeEnabled: Boolean,
    isQuickSettingsTileAdded: Boolean = false,
    mlKitModelUiState: MlKitModelUiState = MlKitModelUiState.Checking,
    currentGeminiProvider: GeminiProvider = GeminiProvider.AUTO,
    currentGeminiApiKey: String = "",
    geminiIncludeContext: Boolean = true,
    currentGeminiSystemPrompt: String = GeminiPromptBuilder.DEFAULT_SYSTEM_INSTRUCTION,
    geminiNanoModelUiState: MlKitModelUiState = MlKitModelUiState.Checking,
    onGpsEnableChanged: (Boolean) -> Unit,
    onWebServerEnableChanged: (Boolean) -> Unit,
    onWebServerGeminiProxyEnableChanged: (Boolean) -> Unit = {},
    onGpsIntervalChanged: (Int) -> Unit,
    onSpeechServiceChanged: (SpeechService) -> Unit,
    onApiKeyChanged: (String) -> Unit,
    onMaxRecordingTimeChanged: (Int) -> Unit,
    onSilenceThresholdChanged: (Int) -> Unit,
    onSilenceTimeRequiredChanged: (Int) -> Unit,
    onTruncationLengthChanged: (Int) -> Unit,
    onDeveloperModeEnableChanged: (Boolean) -> Unit,
    onShowNotificationClicked: () -> Unit = {},
    onAddQuickSettingsTileClicked: () -> Unit = {},
    onRefreshMlKitStatus: () -> Unit = {},
    onDownloadMlKitModel: () -> Unit = {},
    onGeminiProviderChanged: (GeminiProvider) -> Unit = {},
    onGeminiApiKeyChanged: (String) -> Unit = {},
    onGeminiIncludeContextChanged: (Boolean) -> Unit = {},
    onGeminiSystemPromptChanged: (String) -> Unit = {},
    onResetGeminiSystemPrompt: () -> Unit = {},
    onRefreshGeminiNanoStatus: () -> Unit = {},
    onDownloadGeminiNanoModel: () -> Unit = {},
    onBackPressed: () -> Unit
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    var apiKey by remember(currentApiKey) { mutableStateOf(currentApiKey) }
    var isApiKeyVisible by rememberSaveable { mutableStateOf(false) }
    var geminiApiKey by remember(currentGeminiApiKey) { mutableStateOf(currentGeminiApiKey) }
    var isGeminiApiKeyVisible by rememberSaveable { mutableStateOf(false) }
    var truncationLengthState by rememberSaveable(truncationLength) {
        mutableStateOf(truncationLength.toString())
    }
    var showCustomTruncationInput by rememberSaveable {
        mutableStateOf(truncationLength !in TruncationPresets)
    }

    var isSpeechAdvancedExpanded by rememberSaveable {
        mutableStateOf(currentSpeechService == SpeechService.GOOGLE_CLOUD && currentApiKey.isBlank())
    }
    var isGeminiApiKeyExpanded by rememberSaveable {
        mutableStateOf(currentGeminiProvider == GeminiProvider.CLOUD && currentGeminiApiKey.isBlank())
    }
    var isSystemPromptSheetOpen by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(currentSpeechService) {
        if (currentSpeechService == SpeechService.GOOGLE_CLOUD && apiKey.isBlank()) {
            isSpeechAdvancedExpanded = true
        }
    }
    LaunchedEffect(currentGeminiProvider) {
        if (currentGeminiProvider == GeminiProvider.CLOUD && geminiApiKey.isBlank()) {
            isGeminiApiKeyExpanded = true
        }
    }

    val minGpsMinutes = SettingsRepository.MIN_GPS_INTERVAL_MINUTES
    val maxGpsMinutes = SettingsRepository.MAX_GPS_INTERVAL_MINUTES
    val clampedGpsInterval = gpsInterval.coerceIn(minGpsMinutes, maxGpsMinutes)
    var gpsSliderValue by remember(clampedGpsInterval) {
        mutableFloatStateOf(clampedGpsInterval.toFloat())
    }
    val selectedGpsMinutes = gpsSliderValue.roundToInt()
    val isIntensiveGpsMode = selectedGpsMinutes < LocationWorker.MIN_INTERVAL_MINUTES

    var maxRecordingSliderValue by remember(maxRecordingTime) {
        mutableFloatStateOf(maxRecordingTime.coerceIn(5, 60).toFloat())
    }
    var silenceThresholdSliderValue by remember(silenceThreshold) {
        mutableFloatStateOf(silenceThreshold.coerceIn(100, 2000).toFloat())
    }
    var silenceTimeSliderValue by remember(silenceTimeRequired) {
        mutableFloatStateOf(silenceTimeRequired.coerceIn(500, 5000).toFloat())
    }

    val copyUrlToClipboard: (String) -> Unit = { url ->
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("VoiceJournal WebServer", url))
        coroutineScope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                context.getString(R.string.settings_webserver_url_copied, url)
            )
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            LargeTopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.title_activity_settings),
                        fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBackPressed) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.nav_back)
                        )
                    }
                },
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                )
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 680.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
            // ── 1. Sprache & Schnellaufnahme ───────────────────────────────────────────
            item(key = "section_speech") {
                SettingsSectionHeader(
                    title = stringResource(R.string.settings_section_speech),
                    isFirst = true
                )
            }

            item(key = "speech_service") {
                ExpressiveGroupCard(shape = TopGroupShape) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            TonalIconBadge(
                                icon = Icons.Rounded.Mic,
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.settings_speech_service_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = currentSpeechService.displayLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (currentSpeechService == SpeechService.MLKIT_GENAI) {
                                ModelStatusPill(state = mlKitModelUiState)
                            }
                        }

                        val speechSectionLabel = stringResource(R.string.settings_speech_service_title)
                        val speechServices = SpeechService.entries
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            speechServices.forEachIndexed { index, service ->
                                val segmentLabel = when (service) {
                                    SpeechService.ANDROID -> stringResource(R.string.settings_speech_segment_android)
                                    SpeechService.GOOGLE_CLOUD -> stringResource(R.string.settings_speech_segment_cloud)
                                    SpeechService.MLKIT_GENAI -> stringResource(R.string.settings_speech_segment_offline)
                                }
                                SegmentedButton(
                                    selected = currentSpeechService == service,
                                    onClick = { onSpeechServiceChanged(service) },
                                    shape = SegmentedButtonDefaults.itemShape(
                                        index = index,
                                        count = speechServices.size
                                    ),
                                    icon = {},
                                    modifier = Modifier.semantics {
                                        contentDescription = "$speechSectionLabel: ${service.displayLabel}"
                                    }
                                ) {
                                    Text(
                                        text = segmentLabel,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        AnimatedVisibility(
                            visible = currentSpeechService == SpeechService.MLKIT_GENAI,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            OfflineModelStatusBox(
                                title = stringResource(R.string.settings_model_mlkit_title),
                                state = mlKitModelUiState,
                                readyText = stringResource(R.string.settings_model_mlkit_ready),
                                downloadableText = stringResource(R.string.settings_model_mlkit_downloadable),
                                unavailableText = stringResource(R.string.settings_model_mlkit_unavailable),
                                onDownload = onDownloadMlKitModel,
                                onRefresh = onRefreshMlKitStatus
                            )
                        }
                    }
                }
            }

            if (currentSpeechService == SpeechService.MLKIT_GENAI ||
                currentSpeechService == SpeechService.GOOGLE_CLOUD
            ) {
                item(key = "speech_advanced") {
                    val isCloudKeyMissing = currentSpeechService == SpeechService.GOOGLE_CLOUD &&
                        apiKey.isBlank()
                    val chevronRotation by animateFloatAsState(
                        targetValue = if (isSpeechAdvancedExpanded) 180f else 0f,
                        label = "speechAdvancedChevron"
                    )
                    ExpressiveGroupCard(shape = MiddleGroupShape) {
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        isSpeechAdvancedExpanded = !isSpeechAdvancedExpanded
                                    }
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.GraphicEq,
                                    contentDescription = null,
                                    tint = if (isCloudKeyMissing) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.settings_speech_advanced_title),
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.settings_speech_advanced_summary,
                                            maxRecordingSliderValue.roundToInt(),
                                            silenceTimeSliderValue.roundToInt()
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (isCloudKeyMissing) {
                                    StatusTag(
                                        text = stringResource(R.string.settings_speech_api_key_missing),
                                        containerColor = MaterialTheme.colorScheme.errorContainer,
                                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Rounded.ExpandMore,
                                    contentDescription = stringResource(
                                        if (isSpeechAdvancedExpanded) {
                                            R.string.settings_action_collapse
                                        } else {
                                            R.string.settings_action_expand
                                        }
                                    ),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.rotate(chevronRotation)
                                )
                            }

                            AnimatedVisibility(
                                visible = isSpeechAdvancedExpanded,
                                enter = expandVertically() + fadeIn(),
                                exit = shrinkVertically() + fadeOut()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                    )

                                    if (currentSpeechService == SpeechService.GOOGLE_CLOUD) {
                                        ApiKeyOutlinedField(
                                            label = stringResource(R.string.settings_speech_api_key_label),
                                            value = apiKey,
                                            isVisible = isApiKeyVisible,
                                            onToggleVisibility = { isApiKeyVisible = !isApiKeyVisible },
                                            onValueChange = {
                                                apiKey = it
                                                onApiKeyChanged(it)
                                            }
                                        )
                                    }

                                    LabeledSliderSection(
                                        label = stringResource(R.string.settings_speech_max_recording_label),
                                        valueBadge = stringResource(
                                            R.string.settings_speech_seconds_value,
                                            maxRecordingSliderValue.roundToInt()
                                        ),
                                        value = maxRecordingSliderValue,
                                        onValueChange = { maxRecordingSliderValue = it },
                                        onValueChangeFinished = {
                                            onMaxRecordingTimeChanged(maxRecordingSliderValue.roundToInt())
                                        },
                                        valueRange = 5f..60f,
                                        steps = 54
                                    )

                                    if (currentSpeechService == SpeechService.GOOGLE_CLOUD) {
                                        LabeledSliderSection(
                                            label = stringResource(R.string.settings_speech_silence_threshold_label),
                                            valueBadge = silenceThresholdSliderValue.roundToInt().toString(),
                                            value = silenceThresholdSliderValue,
                                            onValueChange = { silenceThresholdSliderValue = it },
                                            onValueChangeFinished = {
                                                onSilenceThresholdChanged(silenceThresholdSliderValue.roundToInt())
                                            },
                                            valueRange = 100f..2000f,
                                            steps = 189
                                        )
                                    }

                                    LabeledSliderSection(
                                        label = stringResource(
                                            if (currentSpeechService == SpeechService.MLKIT_GENAI) {
                                                R.string.settings_speech_silence_time_label
                                            } else {
                                                R.string.settings_speech_silence_time_cloud_label
                                            }
                                        ),
                                        valueBadge = stringResource(
                                            R.string.settings_speech_ms_value,
                                            silenceTimeSliderValue.roundToInt()
                                        ),
                                        supportingText = if (currentSpeechService == SpeechService.MLKIT_GENAI) {
                                            stringResource(R.string.settings_speech_silence_mlkit_hint)
                                        } else {
                                            null
                                        },
                                        value = silenceTimeSliderValue,
                                        onValueChange = { silenceTimeSliderValue = it },
                                        onValueChangeFinished = {
                                            onSilenceTimeRequiredChanged(silenceTimeSliderValue.roundToInt())
                                        },
                                        valueRange = 500f..5000f,
                                        steps = 89
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "quick_record") {
                ExpressiveGroupCard(shape = BottomGroupShape) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.settings_quick_record_section),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = stringResource(R.string.settings_quick_record_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (isQuickSettingsTileAdded) {
                                Spacer(Modifier.width(8.dp))
                                StatusTag(
                                    text = stringResource(R.string.settings_quick_record_qs_tile_active),
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = onShowNotificationClicked,
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Notifications,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(
                                        if (isQuickSettingsTileAdded) {
                                            R.string.settings_show_notification
                                        } else {
                                            R.string.settings_quick_record_notification_short
                                        }
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (!isQuickSettingsTileAdded) {
                                FilledTonalButton(
                                    onClick = onAddQuickSettingsTileClicked,
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                                ) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.ic_quick_record_mic),
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.settings_quick_record_qs_tile_short),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // ── 2. Gemini KI-Assistent ─────────────────────────────────────────────────
            item(key = "section_ai") {
                SettingsSectionHeader(title = stringResource(R.string.settings_section_ai))
            }

            item(key = "gemini_provider") {
                val showGeminiNano = currentGeminiProvider == GeminiProvider.AUTO ||
                    currentGeminiProvider == GeminiProvider.ON_DEVICE
                val modeSubtitle = when (currentGeminiProvider) {
                    GeminiProvider.AUTO -> stringResource(R.string.settings_gemini_mode_auto_subtitle)
                    GeminiProvider.ON_DEVICE -> stringResource(R.string.settings_gemini_mode_on_device_subtitle)
                    GeminiProvider.CLOUD -> stringResource(R.string.settings_gemini_mode_cloud_subtitle)
                }

                ExpressiveGroupCard(shape = TopGroupShape) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            TonalIconBadge(
                                icon = Icons.Rounded.AutoAwesome,
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.settings_gemini_section),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = modeSubtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (showGeminiNano) {
                                ModelStatusPill(state = geminiNanoModelUiState)
                            }
                        }

                        val geminiSectionLabel = stringResource(R.string.settings_gemini_section)
                        val geminiProviders = GeminiProvider.entries
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            geminiProviders.forEachIndexed { index, provider ->
                                val label = when (provider) {
                                    GeminiProvider.AUTO -> stringResource(R.string.settings_gemini_segment_auto)
                                    GeminiProvider.ON_DEVICE -> stringResource(R.string.settings_gemini_segment_on_device)
                                    GeminiProvider.CLOUD -> stringResource(R.string.settings_gemini_segment_cloud)
                                }
                                SegmentedButton(
                                    selected = currentGeminiProvider == provider,
                                    onClick = { onGeminiProviderChanged(provider) },
                                    shape = SegmentedButtonDefaults.itemShape(
                                        index = index,
                                        count = geminiProviders.size
                                    ),
                                    icon = {},
                                    modifier = Modifier.semantics {
                                        contentDescription = "$geminiSectionLabel: $label"
                                    }
                                ) {
                                    Text(
                                        text = label,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        AnimatedVisibility(
                            visible = showGeminiNano,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            OfflineModelStatusBox(
                                title = stringResource(R.string.settings_gemini_nano_card_title),
                                state = geminiNanoModelUiState,
                                readyText = stringResource(R.string.settings_gemini_nano_ready),
                                downloadableText = stringResource(R.string.settings_gemini_nano_downloadable),
                                unavailableText = stringResource(R.string.settings_gemini_nano_unavailable),
                                onDownload = onDownloadGeminiNanoModel,
                                onRefresh = onRefreshGeminiNanoStatus
                            )
                        }
                    }
                }
            }

            item(key = "gemini_context") {
                ExpressiveGroupCard(shape = MiddleGroupShape) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onGeminiIncludeContextChanged(!geminiIncludeContext) }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_gemini_include_context_title),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = stringResource(R.string.settings_gemini_include_context_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = geminiIncludeContext,
                            onCheckedChange = onGeminiIncludeContextChanged
                        )
                    }
                }
            }

            if (currentGeminiProvider == GeminiProvider.AUTO ||
                currentGeminiProvider == GeminiProvider.CLOUD
            ) {
                item(key = "gemini_api_key") {
                    val isRequiredKeyMissing = currentGeminiProvider == GeminiProvider.CLOUD &&
                        geminiApiKey.isBlank()
                    val apiKeyStatusText = when {
                        geminiApiKey.isNotBlank() -> stringResource(R.string.settings_gemini_api_key_configured)
                        currentGeminiProvider == GeminiProvider.AUTO -> stringResource(R.string.settings_gemini_api_key_optional_unset)
                        else -> stringResource(R.string.settings_gemini_api_key_unset)
                    }
                    val chevronRotation by animateFloatAsState(
                        targetValue = if (isGeminiApiKeyExpanded) 180f else 0f,
                        label = "geminiKeyChevron"
                    )

                    ExpressiveGroupCard(shape = MiddleGroupShape) {
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        isGeminiApiKeyExpanded = !isGeminiApiKeyExpanded
                                    }
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Key,
                                    contentDescription = null,
                                    tint = if (isRequiredKeyMissing) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.settings_gemini_api_key_label),
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = apiKeyStatusText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (isRequiredKeyMissing) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Rounded.ExpandMore,
                                    contentDescription = stringResource(
                                        if (isGeminiApiKeyExpanded) {
                                            R.string.settings_action_collapse
                                        } else {
                                            R.string.settings_action_expand
                                        }
                                    ),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.rotate(chevronRotation)
                                )
                            }

                            AnimatedVisibility(
                                visible = isGeminiApiKeyExpanded,
                                enter = expandVertically() + fadeIn(),
                                exit = shrinkVertically() + fadeOut()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                    )
                                    if (currentGeminiProvider == GeminiProvider.AUTO) {
                                        Text(
                                            text = stringResource(R.string.settings_gemini_api_key_auto_hint),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    ApiKeyOutlinedField(
                                        label = stringResource(R.string.settings_gemini_api_key_label),
                                        value = geminiApiKey,
                                        isVisible = isGeminiApiKeyVisible,
                                        onToggleVisibility = {
                                            isGeminiApiKeyVisible = !isGeminiApiKeyVisible
                                        },
                                        onValueChange = {
                                            geminiApiKey = it
                                            onGeminiApiKeyChanged(it)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "gemini_system_prompt") {
                val trimmedPrompt = currentGeminiSystemPrompt.trim()
                val isDefaultPrompt = trimmedPrompt.isBlank() ||
                    trimmedPrompt == GeminiPromptBuilder.DEFAULT_SYSTEM_INSTRUCTION
                val promptSummary = if (isDefaultPrompt) {
                    stringResource(R.string.settings_gemini_prompt_default_summary)
                } else {
                    stringResource(
                        R.string.settings_gemini_prompt_custom_summary,
                        trimmedPrompt.replace('\n', ' ')
                    )
                }

                ExpressiveGroupCard(shape = BottomGroupShape) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { isSystemPromptSheetOpen = true }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_gemini_system_prompt_label),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = promptSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // ── 3. Standort & GPS ──────────────────────────────────────────────────────
            item(key = "section_location") {
                SettingsSectionHeader(title = stringResource(R.string.settings_section_location))
            }

            item(key = "gps_tracking") {
                val gpsModeBadgeText = if (isIntensiveGpsMode) {
                    stringResource(R.string.gps_mode_badge_intensive)
                } else {
                    stringResource(R.string.gps_mode_badge_eco)
                }
                val gpsSubtitle = if (isGpsTrackingEnabled) {
                    stringResource(
                        R.string.settings_gps_summary_active,
                        selectedGpsMinutes,
                        gpsModeBadgeText
                    )
                } else {
                    stringResource(R.string.settings_gps_disabled)
                }

                ExpressiveGroupCard(
                    shape = if (isGpsTrackingEnabled) TopGroupShape else SingleGroupShape
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onGpsEnableChanged(!isGpsTrackingEnabled) }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        TonalIconBadge(
                            icon = Icons.Rounded.LocationOn,
                            containerColor = if (isGpsTrackingEnabled && isIntensiveGpsMode) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            },
                            contentColor = if (isGpsTrackingEnabled && isIntensiveGpsMode) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_gps_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = gpsSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isGpsTrackingEnabled && isIntensiveGpsMode) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        Switch(
                            checked = isGpsTrackingEnabled,
                            onCheckedChange = onGpsEnableChanged
                        )
                    }
                }
            }

            if (isGpsTrackingEnabled) {
                item(key = "gps_interval") {
                    ExpressiveGroupCard(shape = BottomGroupShape) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.gps_interval_label,
                                        selectedGpsMinutes
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f)
                                )
                                StatusTag(
                                    text = if (isIntensiveGpsMode) {
                                        stringResource(R.string.gps_mode_badge_intensive)
                                    } else {
                                        stringResource(R.string.gps_mode_badge_eco)
                                    },
                                    containerColor = if (isIntensiveGpsMode) {
                                        MaterialTheme.colorScheme.errorContainer
                                    } else {
                                        MaterialTheme.colorScheme.secondaryContainer
                                    },
                                    contentColor = if (isIntensiveGpsMode) {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    }
                                )
                            }

                            Slider(
                                value = gpsSliderValue,
                                onValueChange = { gpsSliderValue = it },
                                onValueChangeFinished = {
                                    onGpsIntervalChanged(
                                        gpsSliderValue.roundToInt()
                                            .coerceIn(minGpsMinutes, maxGpsMinutes)
                                    )
                                },
                                valueRange = minGpsMinutes.toFloat()..maxGpsMinutes.toFloat(),
                                steps = maxGpsMinutes - minGpsMinutes - 1,
                                colors = if (isIntensiveGpsMode) {
                                    SliderDefaults.colors(
                                        thumbColor = MaterialTheme.colorScheme.error,
                                        activeTrackColor = MaterialTheme.colorScheme.error
                                    )
                                } else {
                                    SliderDefaults.colors()
                                }
                            )

                            AnimatedVisibility(
                                visible = isIntensiveGpsMode,
                                enter = expandVertically() + fadeIn(),
                                exit = shrinkVertically() + fadeOut()
                            ) {
                                Surface(
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.WarningAmber,
                                            contentDescription = null,
                                            modifier = Modifier
                                                .padding(top = 2.dp)
                                                .size(18.dp)
                                        )
                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = stringResource(R.string.gps_battery_warning_title),
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = stringResource(R.string.gps_battery_warning_body),
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                    }
                                }
                            }

                            AnimatedVisibility(
                                visible = !isIntensiveGpsMode,
                                enter = expandVertically() + fadeIn(),
                                exit = shrinkVertically() + fadeOut()
                            ) {
                                Text(
                                    text = stringResource(R.string.gps_eco_mode_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // ── 4. Darstellung ─────────────────────────────────────────────────────────
            item(key = "section_appearance") {
                SettingsSectionHeader(title = stringResource(R.string.settings_section_appearance))
            }

            item(key = "truncation_length") {
                val activeLength = truncationLengthState.toIntOrNull()?.takeIf { it > 0 }
                    ?: truncationLength
                val isCustomSelected = showCustomTruncationInput || activeLength !in TruncationPresets

                ExpressiveGroupCard(shape = SingleGroupShape) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            TonalIconBadge(
                                icon = Icons.Rounded.Tune,
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.settings_truncation_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = stringResource(
                                        R.string.settings_truncation_subtitle,
                                        activeLength
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            TruncationPresets.forEach { preset ->
                                FilterChip(
                                    selected = !showCustomTruncationInput && activeLength == preset,
                                    onClick = {
                                        showCustomTruncationInput = false
                                        truncationLengthState = preset.toString()
                                        onTruncationLengthChanged(preset)
                                    },
                                    label = { Text(preset.toString()) }
                                )
                            }
                            FilterChip(
                                selected = isCustomSelected,
                                onClick = { showCustomTruncationInput = !showCustomTruncationInput },
                                label = { Text(stringResource(R.string.settings_truncation_custom_label)) }
                            )
                        }

                        AnimatedVisibility(
                            visible = isCustomSelected,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            OutlinedTextField(
                                value = truncationLengthState,
                                onValueChange = { input ->
                                    val digitsOnly = input.filter { it.isDigit() }
                                    truncationLengthState = digitsOnly
                                    digitsOnly.toIntOrNull()?.takeIf { it > 0 }
                                        ?.let(onTruncationLengthChanged)
                                },
                                label = {
                                    Text(stringResource(R.string.settings_truncation_title))
                                },
                                singleLine = true,
                                shape = InputFieldShape,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            // ── 5. Netzwerk & System ───────────────────────────────────────────────────
            item(key = "section_system") {
                SettingsSectionHeader(title = stringResource(R.string.settings_section_system))
            }

            item(key = "webserver") {
                ExpressiveGroupCard(shape = TopGroupShape) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onWebServerEnableChanged(!isWebServerEnabled) },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            TonalIconBadge(
                                icon = Icons.Rounded.Dns,
                                containerColor = if (isWebServerEnabled) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHighest
                                },
                                contentColor = if (isWebServerEnabled) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.settings_webserver_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = stringResource(
                                        if (isWebServerEnabled) {
                                            R.string.settings_webserver_running
                                        } else {
                                            R.string.settings_webserver_disabled
                                        }
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isWebServerEnabled) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            Switch(
                                checked = isWebServerEnabled,
                                onCheckedChange = onWebServerEnableChanged
                            )
                        }

                        AnimatedVisibility(
                            visible = isWebServerEnabled,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                val ipUrl = "http://$ipAddress:8080"
                                CopyableAddressPill(
                                    url = ipUrl,
                                    onCopy = { copyUrlToClipboard(ipUrl) }
                                )
                                if (dnsName.isNotBlank()) {
                                    val dnsUrl = "http://$dnsName:8080"
                                    CopyableAddressPill(
                                        url = dnsUrl,
                                        onCopy = { copyUrlToClipboard(dnsUrl) }
                                    )
                                }
                                HorizontalDivider(
                                    modifier = Modifier.padding(vertical = 4.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            onWebServerGeminiProxyEnableChanged(!isWebServerGeminiProxyEnabled)
                                        },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.settings_webserver_gemini_proxy_title),
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            text = stringResource(R.string.settings_webserver_gemini_proxy_subtitle),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = isWebServerGeminiProxyEnabled,
                                        onCheckedChange = onWebServerGeminiProxyEnableChanged
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "developer_mode") {
                ExpressiveGroupCard(shape = BottomGroupShape) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onDeveloperModeEnableChanged(!isDeveloperModeEnabled) }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        TonalIconBadge(
                            icon = Icons.Rounded.Code,
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.settings_developer_mode_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = stringResource(R.string.settings_developer_mode_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = isDeveloperModeEnabled,
                            onCheckedChange = onDeveloperModeEnableChanged
                        )
                    }
                }
            }
        }
        }
    }

    if (isSystemPromptSheetOpen) {
        SystemPromptBottomSheet(
            initialPrompt = currentGeminiSystemPrompt,
            onDismiss = { isSystemPromptSheetOpen = false },
            onSave = { updatedPrompt ->
                val trimmed = updatedPrompt.trim()
                if (trimmed.isBlank() || trimmed == GeminiPromptBuilder.DEFAULT_SYSTEM_INSTRUCTION) {
                    onResetGeminiSystemPrompt()
                } else {
                    onGeminiSystemPromptChanged(updatedPrompt)
                }
                isSystemPromptSheetOpen = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SystemPromptBottomSheet(
    initialPrompt: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var promptDraft by rememberSaveable(initialPrompt) { mutableStateOf(initialPrompt) }
    val canReset = promptDraft.trim() != GeminiPromptBuilder.DEFAULT_SYSTEM_INSTRUCTION

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.settings_gemini_prompt_sheet_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                TextButton(
                    onClick = { promptDraft = GeminiPromptBuilder.DEFAULT_SYSTEM_INSTRUCTION },
                    enabled = canReset
                ) {
                    Text(stringResource(R.string.settings_gemini_system_prompt_reset))
                }
            }

            Text(
                text = stringResource(R.string.settings_gemini_system_prompt_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedTextField(
                value = promptDraft,
                onValueChange = { promptDraft = it },
                minLines = 5,
                maxLines = 10,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.settings_action_cancel))
                }
                Spacer(modifier = Modifier.width(8.dp))
                Button(onClick = { onSave(promptDraft) }) {
                    Text(stringResource(R.string.settings_action_apply))
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionHeader(
    title: String,
    isFirst: Boolean = false
) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(
            start = 12.dp,
            top = if (isFirst) 8.dp else 20.dp,
            bottom = 8.dp
        )
    )
}

@Composable
private fun ExpressiveGroupCard(
    shape: Shape,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth()
    ) {
        content()
    }
}

@Composable
private fun TonalIconBadge(
    icon: ImageVector,
    containerColor: Color,
    contentColor: Color
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(containerColor),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun StatusTag(
    text: String,
    containerColor: Color,
    contentColor: Color
) {
    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = RoundedCornerShape(50)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun ModelStatusPill(state: MlKitModelUiState) {
    val (label, icon, containerColor, contentColor) = when (state) {
        MlKitModelUiState.Available -> Quadruple(
            stringResource(R.string.settings_model_badge_ready),
            Icons.Rounded.CheckCircle,
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer
        )
        MlKitModelUiState.Downloadable -> Quadruple(
            stringResource(R.string.settings_model_badge_download),
            Icons.Rounded.Download,
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer
        )
        is MlKitModelUiState.Downloading -> Quadruple(
            stringResource(R.string.settings_model_badge_downloading),
            Icons.Rounded.Download,
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer
        )
        MlKitModelUiState.Checking -> Quadruple(
            stringResource(R.string.settings_model_badge_checking),
            Icons.Rounded.Refresh,
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
        MlKitModelUiState.Unavailable,
        is MlKitModelUiState.Error -> Quadruple(
            stringResource(R.string.settings_model_badge_unavailable),
            Icons.Rounded.ErrorOutline,
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer
        )
    }

    Surface(
        color = containerColor,
        contentColor = contentColor,
        shape = RoundedCornerShape(50)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

private data class Quadruple<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D
)

@Composable
private fun OfflineModelStatusBox(
    title: String,
    state: MlKitModelUiState,
    readyText: String,
    downloadableText: String,
    unavailableText: String,
    onDownload: () -> Unit,
    onRefresh: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )

            when (state) {
                MlKitModelUiState.Checking -> {
                    Text(
                        text = stringResource(R.string.settings_model_checking),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                MlKitModelUiState.Available -> {
                    Text(
                        text = readyText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                MlKitModelUiState.Downloadable -> {
                    Text(
                        text = downloadableText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                is MlKitModelUiState.Downloading -> {
                    val progressText = formatMlKitDownloadProgress(
                        bytesDownloaded = state.bytesDownloaded,
                        totalBytes = state.totalBytes
                    )
                    Text(
                        text = progressText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (state.totalBytes > 0L) {
                        val progress = (state.bytesDownloaded.toFloat() /
                            state.totalBytes.toFloat()).coerceIn(0f, 1f)
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
                MlKitModelUiState.Unavailable -> {
                    Text(
                        text = unavailableText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                is MlKitModelUiState.Error -> {
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            if (state !is MlKitModelUiState.Checking && state !is MlKitModelUiState.Downloading) {
                val downloadLabel = stringResource(R.string.settings_model_download_button)
                val refreshLabel = stringResource(R.string.settings_model_refresh_button)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (state is MlKitModelUiState.Downloadable || state is MlKitModelUiState.Error) {
                        Button(
                            onClick = onDownload,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier.semantics {
                                contentDescription = "$title: $downloadLabel"
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(downloadLabel)
                        }
                    }
                    OutlinedButton(
                        onClick = onRefresh,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier.semantics {
                            contentDescription = "$title: $refreshLabel"
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(refreshLabel)
                    }
                }
            }
        }
    }
}

@Composable
private fun ApiKeyOutlinedField(
    label: String,
    value: String,
    isVisible: Boolean,
    onToggleVisibility: () -> Unit,
    onValueChange: (String) -> Unit
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        shape = InputFieldShape,
        visualTransformation = if (isVisible) {
            VisualTransformation.None
        } else {
            PasswordVisualTransformation()
        },
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            autoCorrectEnabled = false
        ),
        trailingIcon = {
            IconButton(onClick = onToggleVisibility) {
                Icon(
                    imageVector = if (isVisible) {
                        Icons.Rounded.VisibilityOff
                    } else {
                        Icons.Rounded.Visibility
                    },
                    contentDescription = stringResource(
                        if (isVisible) {
                            R.string.settings_action_hide_key
                        } else {
                            R.string.settings_action_show_key
                        }
                    )
                )
            }
        },
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun LabeledSliderSection(
    label: String,
    valueBadge: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    supportingText: String? = null
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            StatusTag(
                text = valueBadge,
                containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = MaterialTheme.colorScheme.onSurface
            )
        }
        if (supportingText != null) {
            Text(
                text = supportingText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            steps = steps
        )
    }
}

@Composable
private fun CopyableAddressPill(
    url: String,
    onCopy: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onCopy)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = url,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = Icons.Rounded.ContentCopy,
                contentDescription = stringResource(R.string.settings_webserver_copy_url),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

internal fun formatMlKitDownloadProgress(
    bytesDownloaded: Long,
    totalBytes: Long,
    locale: Locale = Locale.GERMANY
): String {
    val bytesPerMb = 1024.0 * 1024.0
    val downloadedMb = bytesDownloaded.coerceAtLeast(0L) / bytesPerMb
    return when {
        totalBytes > 0L -> {
            val percent = ((bytesDownloaded.coerceAtLeast(0L) * 100L) / totalBytes).coerceIn(0L, 100L)
            val totalMb = totalBytes / bytesPerMb
            val mbText = String.format(locale, "%.1f / %.1f MB", downloadedMb, totalMb)
            "Modell wird heruntergeladen… $percent % ($mbText)"
        }
        bytesDownloaded > 0L -> {
            val mbText = String.format(locale, "%.1f MB", downloadedMb)
            "Modell wird heruntergeladen… ($mbText)"
        }
        else -> "Modell wird heruntergeladen…"
    }
}

@Preview(
    name = "Einstellungen – Expressive Hell",
    locale = "de",
    device = Devices.PHONE,
    showSystemUi = true
)
@Composable
private fun SettingsScreenExpressiveLightPreview() {
    VoicejournalTheme(darkTheme = false, dynamicColor = false) {
        SettingsScreen(
            isGpsTrackingEnabled = true,
            isWebServerEnabled = true,
            ipAddress = "192.168.1.42",
            dnsName = "pixel",
            gpsInterval = 15,
            currentSpeechService = SpeechService.MLKIT_GENAI,
            currentApiKey = "",
            maxRecordingTime = 15,
            silenceThreshold = 500,
            silenceTimeRequired = 2000,
            truncationLength = 160,
            isDeveloperModeEnabled = false,
            isQuickSettingsTileAdded = false,
            mlKitModelUiState = MlKitModelUiState.Available,
            currentGeminiProvider = GeminiProvider.AUTO,
            currentGeminiApiKey = "secret-key",
            geminiIncludeContext = true,
            geminiNanoModelUiState = MlKitModelUiState.Available,
            onGpsEnableChanged = {},
            onWebServerEnableChanged = {},
            onGpsIntervalChanged = {},
            onSpeechServiceChanged = {},
            onApiKeyChanged = {},
            onMaxRecordingTimeChanged = {},
            onSilenceThresholdChanged = {},
            onSilenceTimeRequiredChanged = {},
            onTruncationLengthChanged = {},
            onDeveloperModeEnableChanged = {},
            onBackPressed = {}
        )
    }
}

@Preview(
    name = "Einstellungen – Expressive Dunkel (GPS Intensiv)",
    locale = "de",
    device = Devices.PHONE,
    showSystemUi = true
)
@Composable
private fun SettingsScreenExpressiveDarkPreview() {
    VoicejournalTheme(darkTheme = true, dynamicColor = false) {
        SettingsScreen(
            isGpsTrackingEnabled = true,
            isWebServerEnabled = false,
            ipAddress = "192.168.1.42",
            dnsName = "pixel",
            gpsInterval = 5,
            currentSpeechService = SpeechService.GOOGLE_CLOUD,
            currentApiKey = "",
            maxRecordingTime = 20,
            silenceThreshold = 500,
            silenceTimeRequired = 2000,
            truncationLength = 160,
            isDeveloperModeEnabled = true,
            isQuickSettingsTileAdded = true,
            mlKitModelUiState = MlKitModelUiState.Downloadable,
            currentGeminiProvider = GeminiProvider.CLOUD,
            currentGeminiApiKey = "",
            geminiIncludeContext = true,
            geminiNanoModelUiState = MlKitModelUiState.Downloadable,
            onGpsEnableChanged = {},
            onWebServerEnableChanged = {},
            onGpsIntervalChanged = {},
            onSpeechServiceChanged = {},
            onApiKeyChanged = {},
            onMaxRecordingTimeChanged = {},
            onSilenceThresholdChanged = {},
            onSilenceTimeRequiredChanged = {},
            onTruncationLengthChanged = {},
            onDeveloperModeEnableChanged = {},
            onBackPressed = {}
        )
    }
}
