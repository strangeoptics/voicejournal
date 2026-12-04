package com.example.voicejournal.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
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
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    isGpsTrackingEnabled: Boolean,
    isWebServerEnabled: Boolean,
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
    var apiKey by remember(currentApiKey) { mutableStateOf(currentApiKey) }
    var isApiKeyVisible by rememberSaveable { mutableStateOf(false) }
    var geminiApiKey by remember(currentGeminiApiKey) { mutableStateOf(currentGeminiApiKey) }
    var isGeminiApiKeyVisible by rememberSaveable { mutableStateOf(false) }
    var geminiSystemPrompt by remember(currentGeminiSystemPrompt) {
        mutableStateOf(currentGeminiSystemPrompt)
    }
    var truncationLengthState by rememberSaveable(truncationLength) { mutableStateOf(truncationLength.toString()) }

    val minGpsMinutes = SettingsRepository.MIN_GPS_INTERVAL_MINUTES
    val maxGpsMinutes = SettingsRepository.MAX_GPS_INTERVAL_MINUTES
    val clampedGpsInterval = gpsInterval.coerceIn(minGpsMinutes, maxGpsMinutes)
    var gpsSliderValue by remember(clampedGpsInterval) { mutableFloatStateOf(clampedGpsInterval.toFloat()) }
    val selectedGpsMinutes = gpsSliderValue.roundToInt()
    val isIntensiveGpsMode = selectedGpsMinutes < LocationWorker.MIN_INTERVAL_MINUTES
    var maxRecordingSliderValue by remember(maxRecordingTime) { mutableFloatStateOf(maxRecordingTime.coerceIn(5, 60).toFloat()) }
    var silenceThresholdSliderValue by remember(silenceThreshold) { mutableFloatStateOf(silenceThreshold.coerceIn(100, 2000).toFloat()) }
    var silenceTimeSliderValue by remember(silenceTimeRequired) { mutableFloatStateOf(silenceTimeRequired.coerceIn(500, 5000).toFloat()) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Einstellungen") },
                navigationIcon = {
                    IconButton(onClick = onBackPressed) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        content = { paddingValues ->
            Column(
                modifier = Modifier
                    .padding(paddingValues)
                    .imePadding()
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Textlänge für Vorschau")
                    TextField(
                        value = truncationLengthState,
                        onValueChange = {
                            truncationLengthState = it
                            it.toIntOrNull()?.takeIf { len -> len > 0 }?.let(onTruncationLengthChanged)
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(80.dp)
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("GPS-Tracking aktivieren", modifier = Modifier.weight(1f))
                    Switch(
                        checked = isGpsTrackingEnabled,
                        onCheckedChange = onGpsEnableChanged
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(if (isGpsTrackingEnabled) 1f else 0.6f)
                ) {
                    Text(
                        text = stringResource(R.string.gps_interval_label, selectedGpsMinutes),
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        color = if (isIntensiveGpsMode) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        },
                        contentColor = if (isIntensiveGpsMode) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        },
                        shape = MaterialTheme.shapes.small
                    ) {
                        Text(
                            text = if (isIntensiveGpsMode) {
                                stringResource(R.string.gps_mode_badge_intensive)
                            } else {
                                stringResource(R.string.gps_mode_badge_eco)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
                Slider(
                    value = gpsSliderValue,
                    onValueChange = { gpsSliderValue = it },
                    onValueChangeFinished = {
                        onGpsIntervalChanged(
                            gpsSliderValue.roundToInt().coerceIn(minGpsMinutes, maxGpsMinutes)
                        )
                    },
                    valueRange = minGpsMinutes.toFloat()..maxGpsMinutes.toFloat(),
                    steps = maxGpsMinutes - minGpsMinutes - 1,
                    enabled = isGpsTrackingEnabled,
                    colors = if (isIntensiveGpsMode) {
                        SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.error,
                            activeTrackColor = MaterialTheme.colorScheme.error
                        )
                    } else {
                        SliderDefaults.colors()
                    }
                )
                AnimatedVisibility(visible = isIntensiveGpsMode) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .alpha(if (isGpsTrackingEnabled) 1f else 0.6f)
                    ) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(12.dp)
                        ) {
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
                AnimatedVisibility(visible = !isIntensiveGpsMode) {
                    Text(
                        text = stringResource(R.string.gps_eco_mode_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(top = 4.dp)
                            .alpha(if (isGpsTrackingEnabled) 1f else 0.6f)
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Webserver aktivieren", modifier = Modifier.weight(1f))
                    Switch(
                        checked = isWebServerEnabled,
                        onCheckedChange = onWebServerEnableChanged
                    )
                }
                if (isWebServerEnabled) {
                    Text(
                        text = "Server running at: http://$ipAddress:8080",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = 16.dp, top = 4.dp)
                    )
                    if (dnsName.isNotBlank()) {
                        Text(
                            text = "or http://$dnsName:8080",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(start = 16.dp, top = 4.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))

                Text(
                    text = stringResource(R.string.settings_quick_record_section),
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onShowNotificationClicked,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Filled.Notifications,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.settings_show_notification))
                }
                AnimatedVisibility(visible = !isQuickSettingsTileAdded) {
                    Column {
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = onAddQuickSettingsTileClicked,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_quick_record_mic),
                                contentDescription = null
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.settings_add_qs_tile))
                        }
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Developer-Mode aktivieren", modifier = Modifier.weight(1f))
                    Switch(
                        checked = isDeveloperModeEnabled,
                        onCheckedChange = onDeveloperModeEnableChanged
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))
                Text("Spracherkennung Dienst", style = MaterialTheme.typography.titleMedium)
                Column(Modifier.selectableGroup()) {
                    SpeechService.entries.forEach { service ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .selectable(
                                    selected = (currentSpeechService == service),
                                    onClick = { onSpeechServiceChanged(service) },
                                    role = Role.RadioButton
                                )
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = (currentSpeechService == service),
                                onClick = null
                            )
                            Text(
                                text = service.displayLabel,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.padding(start = 16.dp)
                            )
                        }
                    }
                }

                if (currentSpeechService == SpeechService.MLKIT_GENAI) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "ML Kit GenAI Offline-Modell",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            when (mlKitModelUiState) {
                                MlKitModelUiState.Checking -> {
                                    Text(
                                        text = "Modellstatus wird geprüft…",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }
                                MlKitModelUiState.Available -> {
                                    Text(
                                        text = "Bereit für Offline-Spracherkennung (On-Device über AICore).",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                MlKitModelUiState.Downloadable -> {
                                    Text(
                                        text = "Das On-Device-Sprachmodell muss einmalig per WLAN heruntergeladen werden.",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                                is MlKitModelUiState.Downloading -> {
                                    val progressText = formatMlKitDownloadProgress(
                                        bytesDownloaded = mlKitModelUiState.bytesDownloaded,
                                        totalBytes = mlKitModelUiState.totalBytes
                                    )
                                    Text(
                                        text = progressText,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    if (mlKitModelUiState.totalBytes > 0L) {
                                        val progress = (mlKitModelUiState.bytesDownloaded.toFloat() /
                                            mlKitModelUiState.totalBytes.toFloat()).coerceIn(0f, 1f)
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
                                        text = "ML Kit GenAI wird auf diesem Gerät oder für diese Sprache nicht unterstützt.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                                is MlKitModelUiState.Error -> {
                                    Text(
                                        text = mlKitModelUiState.message,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }

                            if (mlKitModelUiState !is MlKitModelUiState.Checking) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (mlKitModelUiState is MlKitModelUiState.Downloadable ||
                                        mlKitModelUiState is MlKitModelUiState.Error
                                    ) {
                                        Button(onClick = onDownloadMlKitModel) {
                                            Text("Modell herunterladen")
                                        }
                                    }
                                    OutlinedButton(onClick = onRefreshMlKitStatus) {
                                        Text("Status prüfen")
                                    }
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("Maximale Aufnahmedauer: ${maxRecordingSliderValue.roundToInt()} Sekunden")
                    Slider(
                        value = maxRecordingSliderValue,
                        onValueChange = { maxRecordingSliderValue = it },
                        onValueChangeFinished = {
                            onMaxRecordingTimeChanged(maxRecordingSliderValue.roundToInt())
                        },
                        valueRange = 5f..60f,
                        steps = 54
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("Automatisch stoppen nach Stille: ${silenceTimeSliderValue.roundToInt()} ms")
                    Text(
                        text = "Aktiv erst nach dem ersten gesprochenen Wort — kurze Denkpausen unterbrechen nicht.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = silenceTimeSliderValue,
                        onValueChange = { silenceTimeSliderValue = it },
                        onValueChangeFinished = {
                            onSilenceTimeRequiredChanged(silenceTimeSliderValue.roundToInt())
                        },
                        valueRange = 500f..5000f,
                        steps = 89
                    )
                }

                if (currentSpeechService == SpeechService.GOOGLE_CLOUD) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Google Cloud API Key")
                    TextField(
                        value = apiKey,
                        onValueChange = {
                            apiKey = it
                            onApiKeyChanged(it)
                        },
                        singleLine = true,
                        visualTransformation = if (isApiKeyVisible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false
                        ),
                        trailingIcon = {
                            TextButton(onClick = { isApiKeyVisible = !isApiKeyVisible }) {
                                Text(if (isApiKeyVisible) "Verbergen" else "Anzeigen")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("Maximale Aufnahmedauer: ${maxRecordingSliderValue.roundToInt()} Sekunden")
                    Slider(
                        value = maxRecordingSliderValue,
                        onValueChange = { maxRecordingSliderValue = it },
                        onValueChangeFinished = {
                            onMaxRecordingTimeChanged(maxRecordingSliderValue.roundToInt())
                        },
                        valueRange = 5f..60f,
                        steps = 54
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("Stille-Schwellenwert: ${silenceThresholdSliderValue.roundToInt()}")
                    Slider(
                        value = silenceThresholdSliderValue,
                        onValueChange = { silenceThresholdSliderValue = it },
                        onValueChangeFinished = {
                            onSilenceThresholdChanged(silenceThresholdSliderValue.roundToInt())
                        },
                        valueRange = 100f..2000f,
                        steps = 189
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("Benötigte Stille: ${silenceTimeSliderValue.roundToInt()} ms")
                    Slider(
                        value = silenceTimeSliderValue,
                        onValueChange = { silenceTimeSliderValue = it },
                        onValueChangeFinished = {
                            onSilenceTimeRequiredChanged(silenceTimeSliderValue.roundToInt())
                        },
                        valueRange = 500f..5000f,
                        steps = 89
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                Text(
                    text = stringResource(R.string.settings_gemini_section),
                    style = MaterialTheme.typography.titleMedium
                )
                Column(Modifier.selectableGroup()) {
                    GeminiProvider.entries.forEach { provider ->
                        val providerLabel = when (provider) {
                            GeminiProvider.AUTO -> stringResource(R.string.settings_gemini_provider_auto)
                            GeminiProvider.ON_DEVICE -> stringResource(R.string.settings_gemini_provider_on_device)
                            GeminiProvider.CLOUD -> stringResource(R.string.settings_gemini_provider_cloud)
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .selectable(
                                    selected = (currentGeminiProvider == provider),
                                    onClick = { onGeminiProviderChanged(provider) },
                                    role = Role.RadioButton
                                )
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = (currentGeminiProvider == provider),
                                onClick = null
                            )
                            Text(
                                text = providerLabel,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.padding(start = 16.dp)
                            )
                        }
                    }
                }

                if (currentGeminiProvider == GeminiProvider.AUTO ||
                    currentGeminiProvider == GeminiProvider.ON_DEVICE
                ) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.settings_gemini_nano_card_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            when (geminiNanoModelUiState) {
                                MlKitModelUiState.Checking -> {
                                    Text(
                                        text = "Modellstatus wird geprüft…",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }
                                MlKitModelUiState.Available -> {
                                    Text(
                                        text = stringResource(R.string.settings_gemini_nano_ready),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                MlKitModelUiState.Downloadable -> {
                                    Text(
                                        text = stringResource(R.string.settings_gemini_nano_downloadable),
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                                is MlKitModelUiState.Downloading -> {
                                    val progressText = formatMlKitDownloadProgress(
                                        bytesDownloaded = geminiNanoModelUiState.bytesDownloaded,
                                        totalBytes = geminiNanoModelUiState.totalBytes
                                    )
                                    Text(
                                        text = progressText,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    if (geminiNanoModelUiState.totalBytes > 0L) {
                                        val progress = (geminiNanoModelUiState.bytesDownloaded.toFloat() /
                                            geminiNanoModelUiState.totalBytes.toFloat()).coerceIn(0f, 1f)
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
                                        text = stringResource(R.string.settings_gemini_nano_unavailable),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                                is MlKitModelUiState.Error -> {
                                    Text(
                                        text = geminiNanoModelUiState.message,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }

                            if (geminiNanoModelUiState !is MlKitModelUiState.Checking) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (geminiNanoModelUiState is MlKitModelUiState.Downloadable ||
                                        geminiNanoModelUiState is MlKitModelUiState.Error
                                    ) {
                                        Button(onClick = onDownloadGeminiNanoModel) {
                                            Text("Modell herunterladen")
                                        }
                                    }
                                    OutlinedButton(onClick = onRefreshGeminiNanoStatus) {
                                        Text("Status prüfen")
                                    }
                                }
                            }
                        }
                    }
                }

                if (currentGeminiProvider == GeminiProvider.AUTO ||
                    currentGeminiProvider == GeminiProvider.CLOUD
                ) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(stringResource(R.string.settings_gemini_api_key_label))
                    if (currentGeminiProvider == GeminiProvider.AUTO) {
                        Text(
                            text = stringResource(R.string.settings_gemini_api_key_auto_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp, bottom = 4.dp)
                        )
                    }
                    TextField(
                        value = geminiApiKey,
                        onValueChange = {
                            geminiApiKey = it
                            onGeminiApiKeyChanged(it)
                        },
                        singleLine = true,
                        visualTransformation = if (isGeminiApiKeyVisible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            autoCorrectEnabled = false
                        ),
                        trailingIcon = {
                            TextButton(onClick = { isGeminiApiKeyVisible = !isGeminiApiKeyVisible }) {
                                Text(if (isGeminiApiKeyVisible) "Verbergen" else "Anzeigen")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(stringResource(R.string.settings_gemini_include_context_title))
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

                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.settings_gemini_system_prompt_label),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    TextButton(
                        onClick = {
                            geminiSystemPrompt = GeminiPromptBuilder.DEFAULT_SYSTEM_INSTRUCTION
                            onResetGeminiSystemPrompt()
                        },
                        enabled = geminiSystemPrompt.trim() != GeminiPromptBuilder.DEFAULT_SYSTEM_INSTRUCTION
                    ) {
                        Text(stringResource(R.string.settings_gemini_system_prompt_reset))
                    }
                }
                Text(
                    text = stringResource(R.string.settings_gemini_system_prompt_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                OutlinedTextField(
                    value = geminiSystemPrompt,
                    onValueChange = {
                        geminiSystemPrompt = it
                        onGeminiSystemPromptChanged(it)
                    },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    )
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

@Preview(name = "Settings - GPS Intensiv (5 Min.)", locale = "de")
@Composable
private fun SettingsScreenIntensiveGpsPreview() {
    VoicejournalTheme {
        SettingsScreen(
            isGpsTrackingEnabled = true,
            isWebServerEnabled = false,
            ipAddress = "192.168.1.10",
            dnsName = "pixel",
            gpsInterval = 5,
            currentSpeechService = SpeechService.ANDROID,
            currentApiKey = "",
            maxRecordingTime = 15,
            silenceThreshold = 500,
            silenceTimeRequired = 2000,
            truncationLength = 160,
            isDeveloperModeEnabled = false,
            isQuickSettingsTileAdded = false,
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

@Preview(name = "Settings - GPS Akkuschonend (15 Min.)", locale = "de")
@Composable
private fun SettingsScreenEcoGpsPreview() {
    VoicejournalTheme {
        SettingsScreen(
            isGpsTrackingEnabled = true,
            isWebServerEnabled = false,
            ipAddress = "192.168.1.10",
            dnsName = "pixel",
            gpsInterval = 15,
            currentSpeechService = SpeechService.ANDROID,
            currentApiKey = "",
            maxRecordingTime = 15,
            silenceThreshold = 500,
            silenceTimeRequired = 2000,
            truncationLength = 160,
            isDeveloperModeEnabled = false,
            isQuickSettingsTileAdded = true,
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
