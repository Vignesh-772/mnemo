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
import android.util.Log
import `in`.vickyapp.mnemo.BuildConfig
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import `in`.vickyapp.mnemo.data.audio.AudioStore
import `in`.vickyapp.mnemo.domain.AudioClip
import `in`.vickyapp.mnemo.domain.Uuid7
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
 *  - **Record, then Whisper** (below API 33, keeping the audio): only our own capture runs, with no live text and
 *    no beeps; the clip is written down on the phone after Stop ([Result.transcribeLater], spec §12).
 *  - **Dictation** (below API 33, not keeping the audio): the recognizer opens the microphone itself; there is no
 *    audio to keep. If the recognizer gives up, the rest of the take is recorded instead.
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
    /** Debug menu: take the below-API-33 path on a newer phone, so it can be tried on the emulator. */
    private val forceLegacyPath: () -> Boolean = { false },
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
        /** The clip has no text yet: queue it for Whisper, and its text follows into the body (spec §4.4). */
        val transcribeLater: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val running = AtomicBoolean(false)
    @Volatile private var stopSignal = CompletableDeferred<Unit>()

    /** When each locale's offline language pack was last found missing; such a locale goes straight online for a while. */
    private val offlineMisses = context.getSharedPreferences("voice_offline_misses", Context.MODE_PRIVATE)

    private val beepMute = BeepMute(context)

    /**
     * API 33+ can feed one capture to both the file and the recognizer. Below that the recognizer only hears the
     * live microphone, and our own capture next to it makes the speech service hear silence (seen on Android 11),
     * so keeping the audio means recording first and transcribing afterwards (spec §4.4).
     */
    private val teeSupported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !forceLegacyPath()

    /** With "Keep recording" on, the text only arrives after Stop; the sheet says so. */
    val transcribesAfterStop: Boolean get() = !teeSupported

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
        var ticker: Job? = null
        var mutedBeeps = false
        var adopted = false

        // Our own capture into a scratch AAC file, also feeding the recognizer when there is a pipe.
        // [offsetMs] is how much of the take ran before it, so the timer and the limit carry on.
        fun newCapture(record: AudioRecord, offsetMs: Long): CaptureThread {
            val file = File(context.cacheDir, "rec-${Uuid7.generate()}.m4a").also { scratch = it }
            val writer = runCatching { AacFileWriter(file) }.onFailure { trace("aac writer failed: ${it.javaClass.simpleName}") }.getOrNull()
            if (writer == null) notices += Notice.AudioUnavailable
            return CaptureThread(
                record, writer, pipe, offsetMs, config.maxDurationMs,
                onProgress = { elapsed, level -> _state.update { it.copy(elapsedMs = elapsed, level = level) } },
                onLimit = {
                    notices += Notice.LimitReached
                    stopSignal.complete(Unit)
                },
                onFailure = { stopSignal.complete(Unit) },
            )
        }

        try {
            val tee = teeSupported
            // Below API 33, keeping the audio leaves the recognizer out entirely: Whisper writes it down after Stop.
            val recordThenTranscribe = !tee && config.keepAudio
            val recognitionAvailable = !recordThenTranscribe && SpeechRecognizer.isRecognitionAvailable(context)
            if (!recognitionAvailable && !recordThenTranscribe) notices += Notice.TranscriptionUnavailable
            trace("record api=${Build.VERSION.SDK_INT} tee=$tee recognizer=$recognitionAvailable keep=${config.keepAudio} later=$recordThenTranscribe")

            // Tee, record-then-transcribe and record-only all need our own AudioRecord; dictation does not.
            val wantsCapture = tee || !recognitionAvailable
            val record = if (wantsCapture) createAudioRecord() else null
            if (wantsCapture && record == null) {
                trace("AudioRecord unavailable")
                // Spec §12: if the tee cannot start, fall back to plain dictation on every API level.
                notices += Notice.AudioUnavailable
                if (!recognitionAvailable) throw IllegalStateException("No way to capture or transcribe audio")
            }

            if (record != null) {
                if (recognitionAvailable) pipe = PcmPipe().also { it.start() }
                capture = newCapture(record, offsetMs = 0)
            }

            if (recognitionAvailable) {
                val locale = config.localeTag
                speech = SpeechSession(
                    context = context,
                    localeTag = locale,
                    pipe = pipe,
                    preferOffline = clock.millis() - offlineMisses.getLong(locale, 0L) > OFFLINE_RETRY_MS,
                    onText = { committed, partial ->
                        _state.update { it.copy(transcript = listOf(committed, partial).filter(String::isNotBlank).joinToString(" ")) }
                    },
                    onRms = { level -> _state.update { it.copy(level = max(level, it.level * 0.8f)) } },
                    onOfflineUnavailable = { offlineMisses.edit { putLong(locale, clock.millis()) } },
                    onFailed = {
                        // Dictation has no audio of its own, and its recognizer has just let go of the microphone:
                        // record the rest of the take, so what is said next is not lost (spec §4.4).
                        if (capture == null && !stopSignal.isCompleted) {
                            createAudioRecord()?.let {
                                ticker?.cancel()
                                capture = newCapture(it, offsetMs = _state.value.elapsedMs).apply { start() }
                            }
                        }
                        trace("transcription failed, recording=${capture != null}")
                        _state.update { it.copy(notice = if (capture != null) Notice.TranscriptionFailed else Notice.AudioUnavailable) }
                    },
                )
            }

            _state.value = State(phase = Phase.Recording, notice = notices.firstOrNull())
            // Without a pipe the speech service opens the microphone itself, and beeps at every pause.
            if (speech != null && pipe == null) {
                mutedBeeps = beepMute.mute()
                trace("beeps muted=$mutedBeeps")
            }
            capture?.start()
            speech?.start()

            // Dictation has no PCM to count, so time and the limit come from the clock.
            val dictationStart = SystemClock.elapsedRealtime()
            if (capture == null) {
                ticker = launch {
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
            // Captured by the callbacks above, so read once into vals the compiler can smart-cast.
            val finalCapture = capture
            val session = speech
            if (finalCapture != null) {
                finalCapture.stopRequested = true
                withContext(Dispatchers.IO) { finalCapture.done.await() }
                durationMs = finalCapture.durationMs
                captureFailed = finalCapture.failure != null || finalCapture.writerFailed
            }
            val text = session?.finish(if (pipe != null) 4_000 else 3_000).orEmpty()
            trace(
                "finished capture=${finalCapture != null} durationMs=$durationMs captureFailed=$captureFailed " +
                    "(${finalCapture?.failure?.javaClass?.simpleName}) speechFailedWith=${session?.failedWith} textChars=${text.length}",
            )
            val transcriptionFailed = !recordThenTranscribe && (session == null || session.failedWith != null)
            if (session != null && session.failedWith != null) notices += Notice.TranscriptionFailed

            val file = scratch
            val audioReady = finalCapture != null && !captureFailed && durationMs >= MIN_CLIP_MS && file != null && file.length() > 0
            val keep = audioReady && (config.keepAudio || transcriptionFailed || text.isBlank())
            val later = recordThenTranscribe && keep
            var clip: AudioClip? = null
            if (keep) {
                val clipId = Uuid7.generate()
                audioStore.adopt(checkNotNull(file), clipId)
                adopted = true
                clip = AudioClip(clipId, audioStore.fileNameFor(clipId), durationMs, clock.millis())
            }
            val body = when {
                text.isNotBlank() -> text
                // The text is on its way; a placeholder would only have to be taken out again.
                later -> ""
                clip != null -> config.placeholder
                else -> ""
            }
            Result(body, clip, notices, transcribeLater = later)
        } finally {
            withContext(NonCancellable) {
                runCatching { speech?.destroy() }
                capture?.let {
                    it.stopRequested = true
                    withContext(Dispatchers.IO) { runCatching { it.done.await() } }
                }
                if (!adopted) scratch?.delete()
                if (mutedBeeps) beepMute.unmuteSoon()
                _state.value = State()
                running.set(false)
            }
        }
    }

    /** Debug builds only, and only events and codes: what was said is diary content and is never logged (spec §9). */
    private fun trace(event: String) {
        if (BuildConfig.DEBUG) Log.d("MnemoSpeech", event)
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
        /** How much of the take ran before this capture started (dictation, until its recognizer gave up). */
        private val offsetMs: Long,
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

                    val elapsed = offsetMs + samples * 1000 / VoiceFormat.SAMPLE_RATE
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

        /** Trying offline again costs a failed session and two beeps, so a missing pack is believed for a week. */
        private const val OFFLINE_RETRY_MS = 7 * 24 * 60 * 60 * 1000L
    }
}
