package com.example.voicejournal

import android.Manifest
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.example.voicejournal.ui.theme.VoicejournalTheme
import com.example.voicejournal.util.SpeechRecognitionManager
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds

/**
 * Privacy-isolated quick voice dictation activity that can run over the lock screen
 * (via Quick Settings tile or persistent notification) without exposing existing journal entries.
 */
class QuickRecordActivity : ComponentActivity() {

    private lateinit var speechRecognitionManager: SpeechRecognitionManager
    private var isCancelled: Boolean = false

    private val viewModel: QuickRecordViewModel by viewModels {
        QuickRecordViewModelFactory(applicationContext)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setShowWhenLocked(true)
        setTurnScreenOn(true)

        val keyguardManager = getSystemService(KeyguardManager::class.java)

        speechRecognitionManager = SpeechRecognitionManager(
            context = applicationContext,
            onTextRecognized = { text ->
                runOnUiThread {
                    if (!isCancelled && !isFinishing && !isDestroyed) {
                        viewModel.saveRecognizedText(text)
                    }
                }
            },
            scope = lifecycleScope,
            onError = { errorCode ->
                runOnUiThread {
                    if (!isCancelled && !isFinishing && !isDestroyed) {
                        viewModel.onRecognitionError(
                            SpeechRecognitionManager.errorMessageForCode(this, errorCode)
                        )
                    }
                }
            },
            onGoogleCloudNetworkFailure = { capturedAudio ->
                runOnUiThread {
                    if (!isCancelled && !isFinishing && !isDestroyed) {
                        viewModel.queueAudioForRetry(capturedAudio)
                    }
                }
            }
        )

        val restoredState = viewModel.uiState.value
        if (savedInstanceState == null ||
            restoredState is QuickRecordUiState.Listening ||
            (restoredState is QuickRecordUiState.Processing && !viewModel.isPersisting)
        ) {
            startRecordingIfPermitted()
        }

        setContent {
            VoicejournalTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                val isRecording by speechRecognitionManager.isRecording.collectAsStateWithLifecycle()
                val liveTranscript by speechRecognitionManager.liveTranscript.collectAsStateWithLifecycle()
                val audioLevel by speechRecognitionManager.audioLevel.collectAsStateWithLifecycle()
                var wasRecording by remember { mutableStateOf(false) }

                val recordAudioPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                    onResult = { granted ->
                        if (granted) {
                            startRecordingInternal()
                        } else {
                            viewModel.onPermissionRequired()
                        }
                    }
                )

                LaunchedEffect(isRecording) {
                    if (isRecording) {
                        wasRecording = true
                    } else if (wasRecording) {
                        wasRecording = false
                        if (!isCancelled) {
                            viewModel.onRecordingStoppedAwaitingResult()
                        }
                    }
                }

                LaunchedEffect(uiState) {
                    val keepScreenOn = uiState is QuickRecordUiState.Listening ||
                        uiState is QuickRecordUiState.Processing
                    if (keepScreenOn) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                    if (uiState is QuickRecordUiState.Saved) {
                        val locked = keyguardManager?.isKeyguardLocked == true
                        delay((if (locked) 1100 else 1500).milliseconds)
                        finishSafely()
                    } else if (uiState is QuickRecordUiState.QueuedOffline) {
                        val locked = keyguardManager?.isKeyguardLocked == true
                        delay((if (locked) 1600 else 2000).milliseconds)
                        finishSafely()
                    }
                }

                BackHandler {
                    cancelAndFinish()
                }

                QuickRecordScreen(
                    uiState = uiState,
                    isDeviceLocked = keyguardManager?.isKeyguardLocked == true,
                    liveTranscript = liveTranscript,
                    audioLevel = audioLevel,
                    onStopClicked = {
                        viewModel.onRecordingStoppedAwaitingResult()
                        speechRecognitionManager.stopListening()
                    },
                    onCancelClicked = {
                        cancelAndFinish()
                    },
                    onRetryClicked = {
                        startRecordingIfPermitted()
                    },
                    onCloseClicked = {
                        cancelAndFinish()
                    },
                    onGrantPermissionClicked = {
                        if (keyguardManager?.isKeyguardLocked == true) {
                            keyguardManager.requestDismissKeyguard(
                                this@QuickRecordActivity,
                                object : KeyguardManager.KeyguardDismissCallback() {
                                    override fun onDismissSucceeded() {
                                        if (!isFinishing && !isDestroyed) {
                                            recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    }
                                }
                            )
                        } else {
                            recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (viewModel.uiState.value is QuickRecordUiState.PermissionRequired &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            startRecordingInternal()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val currentState = viewModel.uiState.value
        if (currentState is QuickRecordUiState.Error ||
            currentState is QuickRecordUiState.Saved ||
            currentState is QuickRecordUiState.QueuedOffline ||
            currentState is QuickRecordUiState.PermissionRequired
        ) {
            startRecordingIfPermitted()
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && !isFinishing && viewModel.uiState.value is QuickRecordUiState.Listening) {
            cancelAndFinish()
        }
    }

    override fun onDestroy() {
        if (::speechRecognitionManager.isInitialized) {
            speechRecognitionManager.destroy()
        }
        super.onDestroy()
    }

    private fun startRecordingIfPermitted() {
        val hasMicPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (hasMicPermission) {
            startRecordingInternal()
        } else {
            viewModel.onPermissionRequired()
        }
    }

    private fun startRecordingInternal() {
        isCancelled = false
        val config = viewModel.currentSpeechConfig()
        viewModel.onStartListening()
        speechRecognitionManager.startListening(
            service = config.service,
            apiKey = config.apiKey,
            maxRecordingTimeSeconds = config.maxRecordingTimeSeconds,
            silenceThreshold = config.silenceThreshold,
            silenceTimeRequired = config.silenceTimeRequired
        )
    }

    private fun cancelAndFinish() {
        isCancelled = true
        if (::speechRecognitionManager.isInitialized) {
            speechRecognitionManager.cancelListening()
        }
        finishSafely()
    }

    private fun finishSafely() {
        finishAndRemoveTask()
    }

    companion object {
        const val ACTION_QUICK_RECORD = "com.example.voicejournal.ACTION_QUICK_RECORD"

        fun newIntent(context: Context): Intent =
            Intent(context, QuickRecordActivity::class.java).apply {
                action = ACTION_QUICK_RECORD
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
    }
}

@Composable
internal fun QuickRecordScreen(
    uiState: QuickRecordUiState,
    isDeviceLocked: Boolean,
    liveTranscript: String = "",
    audioLevel: Float = 0f,
    onStopClicked: () -> Unit,
    onCancelClicked: () -> Unit,
    onRetryClicked: () -> Unit,
    onCloseClicked: () -> Unit,
    onGrantPermissionClicked: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.72f)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            ElevatedCard(
                modifier = Modifier
                    .widthIn(max = 400.dp)
                    .fillMaxWidth(),
                shape = RoundedCornerShape(28.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    when (uiState) {
                        QuickRecordUiState.Listening -> {
                            PulsingMicIndicator(audioLevel = audioLevel)
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = stringResource(R.string.quick_record_listening_title),
                                style = MaterialTheme.typography.headlineSmall,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            if (liveTranscript.isNotBlank()) {
                                LiveTranscriptPreview(transcript = liveTranscript)
                            } else {
                                Text(
                                    text = stringResource(R.string.quick_record_listening_subtitle),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                            Spacer(modifier = Modifier.height(18.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onCancelClicked,
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.quick_record_action_cancel),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Button(
                                    onClick = onStopClicked,
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.error,
                                        contentColor = MaterialTheme.colorScheme.onError
                                    )
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Stop,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text(
                                        text = stringResource(R.string.quick_record_action_stop),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        QuickRecordUiState.Processing -> {
                            Box(
                                modifier = Modifier.size(84.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(56.dp),
                                    strokeWidth = 4.dp
                                )
                            }
                            Spacer(modifier = Modifier.height(20.dp))
                            Text(
                                text = stringResource(R.string.quick_record_processing_title),
                                style = MaterialTheme.typography.headlineSmall,
                                textAlign = TextAlign.Center
                            )
                            if (liveTranscript.isNotBlank()) {
                                Spacer(modifier = Modifier.height(10.dp))
                                LiveTranscriptPreview(transcript = liveTranscript)
                            }
                            Spacer(modifier = Modifier.height(20.dp))
                            OutlinedButton(onClick = onCancelClicked) {
                                Text(stringResource(R.string.quick_record_action_cancel))
                            }
                        }

                        is QuickRecordUiState.Saved -> {
                            Box(
                                modifier = Modifier
                                    .size(84.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(40.dp),
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            Spacer(modifier = Modifier.height(20.dp))
                            Text(
                                text = stringResource(R.string.quick_record_saved_title),
                                style = MaterialTheme.typography.headlineSmall,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            if (isDeviceLocked) {
                                Text(
                                    text = stringResource(R.string.quick_record_saved_locked_subtitle),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            } else {
                                Text(
                                    text = stringResource(
                                        R.string.quick_record_saved_category_label,
                                        uiState.categoryName
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = uiState.previewText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        QuickRecordUiState.QueuedOffline -> {
                            Box(
                                modifier = Modifier
                                    .size(84.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.secondaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CloudOff,
                                    contentDescription = null,
                                    modifier = Modifier.size(38.dp),
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                            Spacer(modifier = Modifier.height(20.dp))
                            Text(
                                text = stringResource(R.string.quick_record_queued_offline_title),
                                style = MaterialTheme.typography.headlineSmall,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = stringResource(R.string.quick_record_queued_offline_subtitle),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }

                        is QuickRecordUiState.Error -> {
                            Box(
                                modifier = Modifier
                                    .size(84.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.errorContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ErrorOutline,
                                    contentDescription = null,
                                    modifier = Modifier.size(40.dp),
                                    tint = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                            Spacer(modifier = Modifier.height(20.dp))
                            Text(
                                text = stringResource(R.string.quick_record_error_title),
                                style = MaterialTheme.typography.headlineSmall,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            val errorText = when {
                                uiState.isEmptyContent -> stringResource(R.string.quick_record_error_empty)
                                !uiState.message.isNullOrBlank() -> uiState.message
                                else -> stringResource(R.string.quick_record_error_generic)
                            }
                            Text(
                                text = errorText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(24.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onCloseClicked,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(stringResource(R.string.quick_record_action_close))
                                }
                                Button(
                                    onClick = onRetryClicked,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(stringResource(R.string.quick_record_action_retry))
                                }
                            }
                        }

                        QuickRecordUiState.PermissionRequired -> {
                            Box(
                                modifier = Modifier
                                    .size(84.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.secondaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Lock,
                                    contentDescription = null,
                                    modifier = Modifier.size(36.dp),
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                            Spacer(modifier = Modifier.height(20.dp))
                            Text(
                                text = stringResource(R.string.quick_record_permission_title),
                                style = MaterialTheme.typography.headlineSmall,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = stringResource(R.string.quick_record_permission_body),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(24.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onCloseClicked,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(stringResource(R.string.quick_record_action_close))
                                }
                                FilledTonalButton(
                                    onClick = onGrantPermissionClicked,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(stringResource(R.string.quick_record_action_grant_permission))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveTranscriptPreview(transcript: String) {
    val scrollState = rememberScrollState()
    LaunchedEffect(transcript) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 120.dp)
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = transcript,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun PulsingMicIndicator(audioLevel: Float = 0f) {
    val transition = rememberInfiniteTransition(label = "micPulse")
    val idlePulseScale by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "micPulseScale"
    )
    val animatedLevel by animateFloatAsState(
        targetValue = audioLevel.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 120),
        label = "micAudioLevel"
    )
    val haloScale = idlePulseScale + (animatedLevel * 0.28f)
    val haloAlpha = 0.18f + (animatedLevel * 0.28f)

    Box(
        modifier = Modifier.size(96.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .scale(haloScale)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.error.copy(alpha = haloAlpha))
        )
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.error),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(id = R.drawable.ic_quick_record_mic),
                contentDescription = null,
                modifier = Modifier.size(32.dp),
                tint = MaterialTheme.colorScheme.onError
            )
        }
    }
}

@Preview(name = "Listening State")
@Composable
private fun QuickRecordListeningPreview() {
    VoicejournalTheme {
        QuickRecordScreen(
            uiState = QuickRecordUiState.Listening,
            isDeviceLocked = true,
            onStopClicked = {},
            onCancelClicked = {},
            onRetryClicked = {},
            onCloseClicked = {},
            onGrantPermissionClicked = {}
        )
    }
}

@Preview(name = "Listening Live Transcript", locale = "de")
@Composable
private fun QuickRecordListeningLivePreview() {
    VoicejournalTheme {
        QuickRecordScreen(
            uiState = QuickRecordUiState.Listening,
            isDeviceLocked = false,
            liveTranscript = "Einkaufen Milch, Haferflocken und frische Äpfel für morgen früh",
            audioLevel = 0.72f,
            onStopClicked = {},
            onCancelClicked = {},
            onRetryClicked = {},
            onCloseClicked = {},
            onGrantPermissionClicked = {}
        )
    }
}

@Preview(name = "Saved Locked State")
@Composable
private fun QuickRecordSavedLockedPreview() {
    VoicejournalTheme {
        QuickRecordScreen(
            uiState = QuickRecordUiState.Saved(
                categoryName = "kaufen",
                previewText = "Milch und Brot"
            ),
            isDeviceLocked = true,
            onStopClicked = {},
            onCancelClicked = {},
            onRetryClicked = {},
            onCloseClicked = {},
            onGrantPermissionClicked = {}
        )
    }
}

@Preview(name = "Queued Offline State")
@Composable
private fun QuickRecordQueuedOfflinePreview() {
    VoicejournalTheme {
        QuickRecordScreen(
            uiState = QuickRecordUiState.QueuedOffline,
            isDeviceLocked = true,
            onStopClicked = {},
            onCancelClicked = {},
            onRetryClicked = {},
            onCloseClicked = {},
            onGrantPermissionClicked = {}
        )
    }
}
