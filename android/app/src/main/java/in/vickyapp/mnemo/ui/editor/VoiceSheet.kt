package `in`.vickyapp.mnemo.ui.editor

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import `in`.vickyapp.mnemo.ui.components.ChoiceDialog
import `in`.vickyapp.mnemo.voice.SupportedLocales
import androidx.compose.foundation.clickable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.animation.core.animateFloatAsState
import `in`.vickyapp.mnemo.R
import `in`.vickyapp.mnemo.domain.VoiceLimits
import `in`.vickyapp.mnemo.ui.components.formatDuration
import `in`.vickyapp.mnemo.voice.VoiceRecorder
import `in`.vickyapp.mnemo.voice.whisper.WhisperModel
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs
import kotlin.math.max

/**
 * The bottom sheet of spec §4.4: a big record button that pulses while it listens, a level meter, the
 * live transcript, a timer, and the "Keep recording" switch.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceSheet(
    voiceState: StateFlow<VoiceRecorder.State>,
    /** Below API 33 a kept recording is written down after Stop, not live (spec §4.4). */
    transcribesAfterStop: Boolean,
    whisperModel: StateFlow<WhisperModel.State>,
    onDownloadModel: () -> Unit,
    keepAudioInitially: Boolean,
    busy: Boolean,
    limitMs: Long,
    voiceLocale: String,
    voiceLocales: List<String>,
    onLoadLocales: () -> Unit,
    onLocaleChange: (String) -> Unit,
    onStart: (keepAudio: Boolean, placeholder: String) -> Unit,
    onStop: () -> Unit,
    onDismiss: () -> Unit,
) {
    val state by voiceState.collectAsState()
    val model by whisperModel.collectAsState()
    var keepAudio by rememberSaveable { mutableStateOf(keepAudioInitially) }
    val textLater = transcribesAfterStop && keepAudio
    val placeholder = stringResource(R.string.voice_note)
    val recording = state.phase == VoiceRecorder.Phase.Recording
    val finishing = state.phase == VoiceRecorder.Phase.Finishing || (busy && !recording)

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) onStart(keepAudio, placeholder)
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    fun begin() {
        val granted = androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (granted) onStart(keepAudio, placeholder) else permission.launch(Manifest.permission.RECORD_AUDIO)
    }

    // The microphone belongs to the foreground (Android 11+ silences background capture), so leaving the app ends the take.
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentStop = rememberUpdatedState(onStop)
    val isRecording = rememberUpdatedState(recording)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && isRecording.value) currentStop.value()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.voice_title), style = MaterialTheme.typography.titleLarge)

            var languageDialog by rememberSaveable { mutableStateOf(false) }
            AssistChip(
                onClick = {
                    onLoadLocales()
                    languageDialog = true
                },
                enabled = !recording && !finishing,
                label = { Text(SupportedLocales.displayName(voiceLocale)) },
                leadingIcon = {
                    Icon(
                        painterResource(R.drawable.ic_translate),
                        contentDescription = stringResource(R.string.voice_language),
                        modifier = Modifier.size(AssistChipDefaults.IconSize),
                    )
                },
                trailingIcon = { Icon(painterResource(R.drawable.ic_expand_more), contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize)) },
            )
            if (languageDialog) {
                // Until the recognizer answers, offer the spec's languages so the picker is never empty.
                val options = voiceLocales.ifEmpty { (listOf(voiceLocale) + SupportedLocales.FALLBACK).distinct() }
                ChoiceDialog(
                    title = stringResource(R.string.voice_language),
                    options = options.map { it to SupportedLocales.displayName(it) },
                    selected = voiceLocale.replace('_', '-'),
                    onSelect = {
                        onLocaleChange(it)
                        languageDialog = false
                    },
                    onDismiss = { languageDialog = false },
                )
            }

            val limit = formatDuration(limitMs)
            Text(
                stringResource(R.string.voice_timer, formatDuration(state.elapsedMs), limit),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            LevelMeter(level = if (recording) state.level else 0f)

            // The transcript fills in as words are recognised.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 72.dp, max = 140.dp)
                    .verticalScroll(rememberScrollState()),
                contentAlignment = Alignment.TopStart,
            ) {
                Text(
                    text = when {
                        state.transcript.isNotBlank() -> state.transcript
                        recording && textLater -> stringResource(R.string.voice_recording_later)
                        recording -> stringResource(R.string.voice_listening)
                        else -> stringResource(R.string.voice_idle_hint)
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (state.transcript.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    textAlign = if (state.transcript.isBlank()) TextAlign.Center else TextAlign.Start,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            state.notice?.let { Text(noticeText(it, limitMs), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }

            RecordButton(
                recording = recording,
                finishing = finishing,
                onClick = { if (recording) onStop() else if (!finishing) begin() },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.voice_keep), style = MaterialTheme.typography.bodyLarge)
                    if (transcribesAfterStop) {
                        Text(
                            stringResource(if (keepAudio) R.string.voice_keep_after_stop else R.string.voice_keep_off_live),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Switch(
                    checked = keepAudio,
                    onCheckedChange = { keepAudio = it },
                    enabled = !recording && !finishing,
                )
            }
            if (textLater) WhisperModelPrompt(model, onDownloadModel)
        }
    }
}

@Composable
private fun noticeText(notice: VoiceRecorder.Notice, limitMs: Long): String = stringResource(
    when (notice) {
        VoiceRecorder.Notice.LimitReached ->
            if (limitMs > VoiceLimits.FREE_MS) R.string.voice_limit_reached_pro else R.string.voice_limit_reached
        VoiceRecorder.Notice.TranscriptionUnavailable -> R.string.voice_transcription_unavailable
        VoiceRecorder.Notice.TranscriptionFailed -> R.string.voice_transcription_failed
        VoiceRecorder.Notice.AudioUnavailable -> R.string.voice_audio_unavailable
    },
)

/** The big round button. It pulses gently while recording: the one animation the design allows (spec §7). */
@Composable
private fun RecordButton(recording: Boolean, finishing: Boolean, onClick: () -> Unit) {
    val pulse = rememberInfiniteTransition(label = "record-pulse")
    val scale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = if (recording) 1.1f else 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "record-scale",
    )
    val label = stringResource(if (recording) R.string.voice_stop else R.string.voice_record)
    Surface(
        shape = CircleShape,
        color = if (recording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        contentColor = if (recording) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary,
        modifier = Modifier
            .size(88.dp)
            .scale(scale)
            .semantics { contentDescription = label }
            .clickable(enabled = !finishing, role = Role.Button, onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (finishing) {
                CircularProgressIndicator(Modifier.size(36.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 3.dp)
            } else {
                Icon(
                    painterResource(if (recording) R.drawable.ic_stop else R.drawable.ic_mic),
                    contentDescription = null,
                    modifier = Modifier.size(40.dp),
                )
            }
        }
    }
}

/** A row of bars that swell with the voice, tallest in the middle. */
@Composable
private fun LevelMeter(level: Float) {
    val animated by animateFloatAsState(level, label = "level")
    val color = MaterialTheme.colorScheme.primary
    val idle = MaterialTheme.colorScheme.outline
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .semantics { contentDescription = "" },
    ) {
        val bars = 25
        val gap = 6.dp.toPx()
        val barWidth = (size.width - gap * (bars - 1)) / bars
        val mid = bars / 2f
        for (i in 0 until bars) {
            // A bell shape so the meter looks like a waveform, not a staircase.
            val shape = 1f - abs(i - mid) / (mid + 1f)
            val height = max(4.dp.toPx(), size.height * (0.1f + 0.9f * animated * shape))
            drawRoundRect(
                color = if (animated > 0.02f) color else idle,
                topLeft = Offset(i * (barWidth + gap), (size.height - height) / 2f),
                size = Size(barWidth, height),
                cornerRadius = CornerRadius(barWidth / 2f),
            )
        }
    }
}
