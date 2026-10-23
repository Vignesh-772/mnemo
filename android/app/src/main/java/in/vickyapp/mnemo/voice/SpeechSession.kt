package `in`.vickyapp.mnemo.voice

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One continuous transcription, built from as many SpeechRecognizer sessions as it takes. A
 * recognizer ends its session at a long pause or a timeout; a diary entry has pauses, so the
 * session is restarted until the user stops (with a back-off, so a silent room is not a busy loop).
 *
 * With a [pipe] the recognizer reads the app's own PCM stream (API 33+, `EXTRA_AUDIO_SOURCE`), so
 * one microphone capture feeds both the transcript and the saved audio. Without one it opens the
 * microphone itself (plain dictation, below API 33). Everything here runs on the main thread.
 */
internal class SpeechSession(
    private val context: Context,
    private val localeTag: String,
    private val pipe: PcmPipe?,
    private val onText: (committed: String, partial: String) -> Unit,
    private val onRms: (Float) -> Unit,
) {
    /** The error code that ended transcription for good, or null while it works or when it simply heard nothing. */
    var failedWith: Int? = null
        private set

    private val main = Handler(Looper.getMainLooper())
    private val committed = StringBuilder()
    private var partial = ""
    private var recognizer: SpeechRecognizer? = null
    private var readEnd: ParcelFileDescriptor? = null
    private var sessionActive = false
    private var stopping = false
    private var destroyed = false
    private var restarts = 0
    private var emptyStreak = 0
    private var committedInThisSession = false
    private var sessionEnded = CompletableDeferred<Unit>()

    fun start() = startSession()

    /**
     * Ends the transcription and returns the text. In pipe mode the caller has already closed the audio
     * (EOF), which is what makes the recognizer finalise; in dictation mode we ask it to stop.
     */
    suspend fun finish(timeoutMs: Long): String {
        stopping = true
        if (sessionActive) {
            if (pipe == null) recognizer?.stopListening()
            withTimeoutOrNull(timeoutMs) { sessionEnded.await() }
        }
        val text = snapshot()
        destroy()
        return text
    }

    fun destroy() {
        if (destroyed) return
        destroyed = true
        main.removeCallbacksAndMessages(null)
        runCatching { recognizer?.destroy() }
        recognizer = null
        closeReadEnd()
        pipe?.attach(null)
    }

    private fun startSession() {
        if (destroyed || stopping) return
        runCatching { recognizer?.destroy() }
        closeReadEnd()
        committedInThisSession = false
        sessionEnded = CompletableDeferred()

        val next = createRecognizer().also {
            it.setRecognitionListener(listener)
            recognizer = it
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY)
                // A diary is not a chat room; do not star out what the user actually said.
                putExtra(RecognizerIntent.EXTRA_MASK_OFFENSIVE_WORDS, false)
            }
        }
        if (pipe != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val (read, write) = ParcelFileDescriptor.createPipe().let { it[0] to it[1] }
            readEnd = read
            pipe.attach(ParcelFileDescriptor.AutoCloseOutputStream(write))
            intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, read)
            intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, VoiceFormat.SAMPLE_RATE)
            intent.putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, true)
        }
        sessionActive = true
        next.startListening(intent)
    }

    // The spec asks for the on-device recognizer whenever one is installed (API 31+).
    private fun createRecognizer(): SpeechRecognizer =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else {
            SpeechRecognizer.createSpeechRecognizer(context)
        }

    private fun commit(text: String?) {
        val clean = text?.trim().orEmpty()
        if (clean.isNotEmpty()) {
            if (committed.isNotEmpty()) committed.append(' ')
            committed.append(clean)
            committedInThisSession = true
        }
        partial = ""
        publish()
    }

    private fun snapshot(): String =
        listOf(committed.toString(), partial).filter { it.isNotBlank() }.joinToString(" ").trim()

    private fun publish() = onText(committed.toString(), partial)

    /** The current session is over, normally or after a benign error. Decide whether to listen again. */
    private fun endSession() {
        if (!sessionActive) return
        sessionActive = false
        // Words heard but never finalised still belong in the entry.
        if (partial.isNotBlank()) commit(partial)
        sessionEnded.complete(Unit)
        if (stopping || destroyed) return

        emptyStreak = if (committedInThisSession) 0 else emptyStreak + 1
        if (++restarts > MAX_RESTARTS) {
            failedWith = SpeechRecognizer.ERROR_CLIENT
            return
        }
        val delay = minOf(RESTART_DELAY_MS shl minOf(emptyStreak, 4), MAX_RESTART_DELAY_MS)
        main.postDelayed(::startSession, delay)
    }

    private fun fail(error: Int) {
        failedWith = error
        sessionActive = false
        sessionEnded.complete(Unit)
        runCatching { recognizer?.destroy() }
        recognizer = null
        closeReadEnd()
        // Stop feeding the dead session; capture and the saved audio carry on without a transcript.
        pipe?.attach(null)
    }

    private fun closeReadEnd() {
        runCatching { readEnd?.close() }
        readEnd = null
    }

    private fun Bundle?.firstResult(): String? =
        this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        override fun onRmsChanged(rmsdB: Float) {
            // Only dictation has no PCM of its own to measure; the recognizer's figure runs about -2..10 dB.
            if (pipe == null) onRms(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
        }

        override fun onPartialResults(partialResults: Bundle?) {
            partialResults.firstResult()?.let {
                partial = it
                publish()
            }
        }

        override fun onSegmentResults(segmentResults: Bundle) = commit(segmentResults.firstResult())

        override fun onEndOfSegmentedSession() = endSession()

        override fun onResults(results: Bundle?) {
            commit(results.firstResult())
            endSession()
        }

        override fun onError(error: Int) {
            if (destroyed) return
            when (error) {
                // "Heard nothing" is not a failure; it is how a quiet stretch ends a session.
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> endSession()
                else -> fail(error)
            }
        }
    }

    private companion object {
        const val MAX_RESTARTS = 400
        const val RESTART_DELAY_MS = 250L
        const val MAX_RESTART_DELAY_MS = 4_000L
    }
}
