package `in`.vickyapp.mnemo.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import `in`.vickyapp.mnemo.data.audio.AudioStore
import `in`.vickyapp.mnemo.domain.AudioClip
import `in`.vickyapp.mnemo.domain.Uuid7
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Clock
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.sqrt

/**
 * The voice sheet's engine (spec §4.4). One microphone capture, up to two consumers:
 *
 *  - **Tee** (API 33+ with a recognizer): `AudioRecord` PCM goes to an AAC file and, through a pipe, to
 *    the recognizer.
 *  - **Dictation** (below API 33): the recognizer opens the microphone itself; there is no audio to keep.
 *  - **Record only** (no recognizer on the device, or the tee fell over): the audio is kept, there is no transcript.
 *
 * The AAC file is always written while the capture runs, even when "Keep recording" is off. That is
 * the "nothing is ever lost" guarantee: only after the transcript is in can we tell whether it
 * worked, and a failure must not leave the user with neither text nor audio.
 */
class VoiceRecorder(
    private val context: Context,
    private val audioStore: AudioStore,
    private val clock: Clock,
) {
    enum class Phase { Idle, Recording, Finishing }

    enum class Notice { LimitReached, TranscriptionUnavailable, TranscriptionFailed, AudioUnavailable }

    data class State(
        val phase: Phase = Phase.Idle,
        val elapsedMs: Long = 0,
        /** 0..1, smoothed, for the level meter. */
        val level: Float = 0f,
        /** What has been heard so far, final and in-progress words together. */
        val transcript: String = "",
        val notice: Notice? = null,
    )

    data class Config(
        val localeTag: String,
        val keepAudio: Boolean,
        val maxDurationMs: Long,
        /** Body text for a recording that produced no transcript (spec §4.4). Passed in so it stays translatable. */
        val placeholder: String,
    )

    data class Result(
        val transcript: String,
        val clip: AudioClip?,
        val notices: Set<Notice>,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val running = AtomicBoolean(false)
    @Volatile private var stopSignal = CompletableDeferred<Unit>()

    /** Below API 33 the recognizer owns the microphone, so there is nothing to save (spec §4.4). */
    val canKeepAudio: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    fun requestStop() {
        stopSignal.complete(Unit)
    }

    /**
     * Records until [requestStop], the time limit, or a capture failure, then returns what was heard and
     * saved. Needs the RECORD_AUDIO permission to be granted already. Cancelling throws everything away.
     */
    suspend fun record(config: Config): Result = withContext(Dispatchers.Main.immediate) {
        check(running.compareAndSet(false, true)) { "A recording is already in progress" }
        stopSignal = CompletableDeferred()
        val notices = linkedSetOf<Notice>()
        var capture: CaptureThread? = null
        var scratch: File? = null
        var speech: SpeechSession? = null
        var pipe: PcmPipe? = null
        var adopted = false
        try {
            val recognitionAvailable = SpeechRecognizer.isRecognitionAvailable(context)
            if (!recognitionAvailable) notices += Notice.TranscriptionUnavailable

            // Tee and record-only both need our own AudioRecord; dictation does not.
            val wantsCapture = canKeepAudio || !recognitionAvailable
            val record = if (wantsCapture) createAudioRecord() else null
            if (wantsCapture && record == null) {
                // Spec §12: if the tee cannot start, fall back to plain dictation on every API level.
                notices += Notice.AudioUnavailable
                if (!recognitionAvailable) throw IllegalStateException("No way to capture or transcribe audio")
            }

            if (record != null) {
                scratch = File(context.cacheDir, "rec-${Uuid7.generate()}.m4a")
                val writer = runCatching { AacFileWriter(scratch) }.getOrNull()
                if (writer == null) notices += Notice.AudioUnavailable
                if (recognitionAvailable) pipe = PcmPipe().also { it.start() }
                capture = CaptureThread(
                    record, writer, pipe, config.maxDurationMs,
                    onProgress = { elapsed, level -> _state.update { it.copy(elapsedMs = elapsed, level = level) } },
                    onLimit = {
                        notices += Notice.LimitReached
                        stopSignal.complete(Unit)
                    },
                    onFailure = { stopSignal.complete(Unit) },
                )
            }

            if (recognitionAvailable) {
                speech = SpeechSession(
                    context = context,
                    localeTag = config.localeTag,
                    pipe = pipe,
                    onText = { committed, partial ->
                        _state.update { it.copy(transcript = listOf(committed, partial).filter(String::isNotBlank).joinToString(" ")) }
                    },
                    onRms = { level -> _state.update { it.copy(level = max(level, it.level * 0.8f)) } },
                )
            }

            _state.value = State(phase = Phase.Recording, notice = notices.firstOrNull())
            capture?.start()
            speech?.start()

            // Dictation has no PCM to count, so time and the limit come from the clock.
            val dictationStart = SystemClock.elapsedRealtime()
            val ticker = if (capture == null) {
                launch {
                    while (isActive) {
                        delay(200)
                        val elapsed = SystemClock.elapsedRealtime() - dictationStart
                        _state.update { it.copy(elapsedMs = elapsed) }
                        if (elapsed >= config.maxDurationMs) {
                            notices += Notice.LimitReached
                            stopSignal.complete(Unit)
                        }
                    }
                }
            } else {
                null
            }
            try {
                stopSignal.await()
            } finally {
                ticker?.cancel()
            }

            // ---- finalise ----
            _state.update { it.copy(phase = Phase.Finishing) }
            var durationMs = 0L
            var captureFailed = false
            if (capture != null) {
                capture.stopRequested = true
                withContext(Dispatchers.IO) { capture.done.await() }
                durationMs = capture.durationMs
                captureFailed = capture.failure != null || capture.writerFailed
            }
            val text = speech?.finish(if (pipe != null) 4_000 else 3_000).orEmpty()
            val transcriptionFailed = speech == null || speech.failedWith != null
            if (speech != null && speech.failedWith != null) notices += Notice.TranscriptionFailed

            val audioReady = capture != null && !captureFailed && durationMs >= MIN_CLIP_MS && scratch?.length().let { it != null && it > 0 }
            val keep = audioReady && (config.keepAudio || transcriptionFailed || text.isBlank())
            var clip: AudioClip? = null
            if (keep) {
                val clipId = Uuid7.generate()
                audioStore.adopt(checkNotNull(scratch), clipId)
                adopted = true
                clip = AudioClip(clipId, audioStore.fileNameFor(clipId), durationMs, clock.millis())
            }
            val body = when {
                text.isNotBlank() -> text
                clip != null -> config.placeholder
                else -> ""
            }
            Result(body, clip, notices)
        } finally {
            withContext(NonCancellable) {
                runCatching { speech?.destroy() }
                capture?.let {
                    it.stopRequested = true
                    withContext(Dispatchers.IO) { runCatching { it.done.await() } }
                }
                if (!adopted) scratch?.delete()
                _state.value = State()
                running.set(false)
            }
        }
    }

    private fun createAudioRecord(): AudioRecord? {
        // The sheet asks for the permission before recording; this guard makes the engine safe on its own.
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return null
        val minBuffer = AudioRecord.getMinBufferSize(VoiceFormat.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuffer <= 0) return null
        return runCatching {
            AudioRecord.Builder()
                .setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(VoiceFormat.SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(max(minBuffer * 2, CHUNK_SAMPLES * VoiceFormat.BYTES_PER_SAMPLE * 4))
                .build()
        }.getOrNull()?.takeIf { it.state == AudioRecord.STATE_INITIALIZED }
    }

    /** Reads the microphone and hands each chunk to the encoder and the recognizer pipe. */
    private class CaptureThread(
        private val record: AudioRecord,
        private val writer: AacFileWriter?,
        private val pipe: PcmPipe?,
        private val maxDurationMs: Long,
        private val onProgress: (elapsedMs: Long, level: Float) -> Unit,
        private val onLimit: () -> Unit,
        private val onFailure: () -> Unit,
    ) : Thread("mnemo-capture") {
        @Volatile var stopRequested = false
        @Volatile var failure: Throwable? = null
        @Volatile var writerFailed = false
        @Volatile var durationMs = 0L
        val done = CompletableDeferred<Unit>()

        // The AudioRecord cannot exist without RECORD_AUDIO: createAudioRecord() returns null when the
        // permission is missing, and the caller only builds this thread around a real AudioRecord.
        @SuppressLint("MissingPermission")
        override fun run() {
            try {
                record.startRecording()
                val shorts = ShortArray(CHUNK_SAMPLES)
                var samples = 0L
                var level = 0f
                while (!stopRequested) {
                    val read = record.read(shorts, 0, shorts.size)
                    if (read < 0) {
                        failure = IllegalStateException("AudioRecord.read returned $read")
                        onFailure()
                        break
                    }
                    if (read == 0) continue

                    val bytes = ByteArray(read * VoiceFormat.BYTES_PER_SAMPLE)
                    ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(shorts, 0, read)
                    samples += read
                    if (writer != null && !writerFailed) {
                        try {
                            writer.write(bytes)
                        } catch (_: Exception) {
                            writerFailed = true
                        }
                    }
                    pipe?.offer(bytes)

                    var sum = 0.0
                    for (i in 0 until read) sum += shorts[i].toDouble() * shorts[i]
                    val rms = sqrt(sum / read) / Short.MAX_VALUE
                    // Speech sits low on a 16-bit scale; the gain makes the meter move for normal talking.
                    level = max((rms * 6.0).toFloat().coerceIn(0f, 1f), level * 0.8f)

                    val elapsed = samples * 1000 / VoiceFormat.SAMPLE_RATE
                    onProgress(elapsed, level)
                    if (elapsed >= maxDurationMs) {
                        onLimit()
                        break
                    }
                }
            } catch (t: Throwable) {
                failure = t
                onFailure()
            } finally {
                runCatching { record.stop() }
                record.release()
                pipe?.finish()
                durationMs = writer?.let { runCatching { it.finish() }.getOrElse { writerFailed = true; 0L } } ?: 0L
                done.complete(Unit)
            }
        }
    }

    companion object {
        /** 100 ms of audio per read. */
        private const val CHUNK_SAMPLES = VoiceFormat.SAMPLE_RATE / 10
        private const val MIN_CLIP_MS = 300L
    }
}
