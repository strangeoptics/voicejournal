package com.example.voicejournal

import android.Manifest
import android.app.StatusBarManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.voicejournal.data.GeminiProvider
import com.example.voicejournal.data.SpeechService
import com.example.voicejournal.ui.screens.SettingsScreen
import com.example.voicejournal.ui.theme.VoicejournalTheme
import com.example.voicejournal.util.NotificationHelper
import java.net.Inet4Address
import java.net.NetworkInterface

class SettingsActivity : ComponentActivity() {

    private val viewModel: SettingsViewModel by viewModels {
        SettingsViewModelFactory(applicationContext)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            VoicejournalTheme {
                val isGpsTrackingEnabled by viewModel.isGpsTrackingEnabled.collectAsStateWithLifecycle()
                val isWebServerEnabled by viewModel.isWebServerEnabled.collectAsStateWithLifecycle()
                val isWebServerGeminiProxyEnabled by viewModel.isWebServerGeminiProxyEnabled.collectAsStateWithLifecycle()
                val gpsInterval by viewModel.gpsInterval.collectAsStateWithLifecycle()
                val speechService by viewModel.speechService.collectAsStateWithLifecycle()
                val googleCloudApiKey by viewModel.googleCloudApiKey.collectAsStateWithLifecycle()
                val maxRecordingTime by viewModel.maxRecordingTime.collectAsStateWithLifecycle()
                val silenceThreshold by viewModel.silenceThreshold.collectAsStateWithLifecycle()
                val silenceTimeRequired by viewModel.silenceTimeRequired.collectAsStateWithLifecycle()
                val truncationLength by viewModel.truncationLength.collectAsStateWithLifecycle()
                val isDeveloperModeEnabled by viewModel.isDeveloperModeEnabled.collectAsStateWithLifecycle()
                val isQuickSettingsTileAdded by viewModel.isQuickSettingsTileAdded.collectAsStateWithLifecycle()
                val mlKitModelUiState by viewModel.mlKitModelUiState.collectAsStateWithLifecycle()
                val geminiProvider by viewModel.geminiProvider.collectAsStateWithLifecycle()
                val geminiApiKey by viewModel.geminiApiKey.collectAsStateWithLifecycle()
                val geminiIncludeContext by viewModel.geminiIncludeContext.collectAsStateWithLifecycle()
                val geminiSystemPrompt by viewModel.geminiSystemPrompt.collectAsStateWithLifecycle()
                val geminiNanoModelUiState by viewModel.geminiNanoModelUiState.collectAsStateWithLifecycle()

                val ipAddress = remember(isWebServerEnabled) {
                    getIpAddress(applicationContext) ?: "Unavailable"
                }
                val dnsName = remember { getDnsName(applicationContext) }

                val backgroundLocationLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                    onResult = { isGranted ->
                        if (!isGranted) {
                            Toast.makeText(
                                this,
                                "Hintergrund-Standort wird für GPS-Tracking bei geschlossener App empfohlen.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                )

                val locationPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions(),
                    onResult = { permissions ->
                        val granted = (permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true) ||
                            (permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true)
                        if (granted) {
                            viewModel.saveGpsTrackingEnabled(true)
                            if (ContextCompat.checkSelfPermission(
                                    this,
                                    Manifest.permission.ACCESS_BACKGROUND_LOCATION
                                ) != PackageManager.PERMISSION_GRANTED
                            ) {
                                backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                            }
                        } else {
                            viewModel.saveGpsTrackingEnabled(false)
                            Toast.makeText(
                                this,
                                "Standort-Berechtigung wird für GPS-Tracking benötigt.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                )

                val notificationPermissions = remember {
                    arrayOf(
                        Manifest.permission.POST_NOTIFICATIONS,
                        Manifest.permission.RECORD_AUDIO
                    )
                }

                val notificationPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions(),
                    onResult = { permissionsMap ->
                        if (permissionsMap.values.all { it }) {
                            NotificationHelper.showNotification(this)
                        }
                    }
                )

                SettingsScreen(
                    isGpsTrackingEnabled = isGpsTrackingEnabled,
                    isWebServerEnabled = isWebServerEnabled,
                    isWebServerGeminiProxyEnabled = isWebServerGeminiProxyEnabled,
                    ipAddress = ipAddress,
                    dnsName = dnsName,
                    gpsInterval = gpsInterval,
                    currentSpeechService = speechService,
                    currentApiKey = googleCloudApiKey,
                    maxRecordingTime = maxRecordingTime,
                    silenceThreshold = silenceThreshold,
                    silenceTimeRequired = silenceTimeRequired,
                    truncationLength = truncationLength,
                    isDeveloperModeEnabled = isDeveloperModeEnabled,
                    isQuickSettingsTileAdded = isQuickSettingsTileAdded,
                    mlKitModelUiState = mlKitModelUiState,
                    currentGeminiProvider = geminiProvider,
                    currentGeminiApiKey = geminiApiKey,
                    geminiIncludeContext = geminiIncludeContext,
                    currentGeminiSystemPrompt = geminiSystemPrompt,
                    geminiNanoModelUiState = geminiNanoModelUiState,
                    onGpsEnableChanged = { enabled ->
                        if (!enabled) {
                            viewModel.saveGpsTrackingEnabled(false)
                        } else {
                            val hasForegroundLocation = ContextCompat.checkSelfPermission(
                                this,
                                Manifest.permission.ACCESS_FINE_LOCATION
                            ) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(
                                this,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            ) == PackageManager.PERMISSION_GRANTED

                            if (hasForegroundLocation) {
                                viewModel.saveGpsTrackingEnabled(true)
                                if (ContextCompat.checkSelfPermission(
                                        this,
                                        Manifest.permission.ACCESS_BACKGROUND_LOCATION
                                    ) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                                }
                            } else {
                                locationPermissionLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            }
                        }
                    },
                    onWebServerEnableChanged = viewModel::saveWebServerEnabled,
                    onWebServerGeminiProxyEnableChanged = viewModel::saveWebServerGeminiProxyEnabled,
                    onGpsIntervalChanged = viewModel::saveGpsInterval,
                    onSpeechServiceChanged = viewModel::saveSpeechService,
                    onApiKeyChanged = viewModel::saveApiKey,
                    onMaxRecordingTimeChanged = viewModel::saveMaxRecordingTime,
                    onSilenceThresholdChanged = viewModel::saveSilenceThreshold,
                    onSilenceTimeRequiredChanged = viewModel::saveSilenceTimeRequired,
                    onTruncationLengthChanged = viewModel::saveTruncationLength,
                    onDeveloperModeEnableChanged = viewModel::saveDeveloperModeEnabled,
                    onShowNotificationClicked = {
                        val allPermissionsGranted = notificationPermissions.all {
                            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
                        }
                        if (allPermissionsGranted) {
                            NotificationHelper.showNotification(this)
                        } else {
                            notificationPermissionLauncher.launch(notificationPermissions)
                        }
                    },
                    onAddQuickSettingsTileClicked = {
                        QuickRecordTileService.requestAddTile(this) { resultCode ->
                            when (resultCode) {
                                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> {
                                    viewModel.setQuickSettingsTileAdded(true)
                                    Toast.makeText(
                                        this,
                                        getString(R.string.qs_tile_added),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> {
                                    viewModel.setQuickSettingsTileAdded(true)
                                    Toast.makeText(
                                        this,
                                        getString(R.string.qs_tile_already_added),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> Unit
                                else -> {
                                    Toast.makeText(
                                        this,
                                        getString(R.string.qs_tile_add_failed),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        }
                    },
                    onRefreshMlKitStatus = { viewModel.refreshMlKitModelStatus(force = true) },
                    onDownloadMlKitModel = viewModel::downloadMlKitModel,
                    onGeminiProviderChanged = viewModel::saveGeminiProvider,
                    onGeminiApiKeyChanged = viewModel::saveGeminiApiKey,
                    onGeminiIncludeContextChanged = viewModel::saveGeminiIncludeContext,
                    onGeminiSystemPromptChanged = viewModel::saveGeminiSystemPrompt,
                    onResetGeminiSystemPrompt = viewModel::resetGeminiSystemPrompt,
                    onRefreshGeminiNanoStatus = { viewModel.refreshGeminiNanoModelStatus(force = true) },
                    onDownloadGeminiNanoModel = viewModel::downloadGeminiNanoModel,
                    onBackPressed = { finish() }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (viewModel.speechService.value == SpeechService.MLKIT_GENAI) {
            viewModel.refreshMlKitModelStatus(force = false)
        }
        val provider = viewModel.geminiProvider.value
        if (provider == GeminiProvider.AUTO || provider == GeminiProvider.ON_DEVICE) {
            viewModel.refreshGeminiNanoModelStatus(force = false)
        }
    }

    private fun getIpAddress(context: Context): String? {
        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val activeNetwork = connectivityManager?.activeNetwork
        val linkProperties = activeNetwork?.let { connectivityManager.getLinkProperties(it) }
        val activeIpv4 = linkProperties?.linkAddresses
            ?.map { it.address }
            ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
            ?.hostAddress
        if (!activeIpv4.isNullOrBlank()) {
            return activeIpv4
        }

        return runCatching {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .asSequence()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList().asSequence() }
                .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                ?.hostAddress
        }.getOrNull()
    }

    private fun getDnsName(context: Context): String {
        return runCatching {
            Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: Build.MODEL
    }
}
