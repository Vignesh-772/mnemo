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
import android.util.Log
import `in`.vickyapp.mnemo.BuildConfig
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
 *
 * Offline first: the on-device recognizer when there is one, else the default recognizer asked to stay
 * offline. When offline can't work, usually because the language pack was never downloaded, the take
 * carries on online ([RecognizerFallback]).
 */
internal class SpeechSession(
    private val context: Context,
    private val localeTag: String,
    private val pipe: PcmPipe?,
    /** False when this locale already failed offline in this app run, so each take doesn't fail offline first. */
    private var preferOffline: Boolean,
    private val onText: (committed: String, partial: String) -> Unit,
    private val onRms: (Float) -> Unit,
    /** The offline recognizer has no language pack for [localeTag]. */
    private val onOfflineUnavailable: () -> Unit,
    /** Transcription has stopped for good; [failedWith] says why. */
    private val onFailed: () -> Unit,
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

    /** Spec §4.4: the on-device recognizer whenever one exists (API 31+), until it proves unusable. */
    private var useOnDevice = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
    private var replayOnNextStart = false
    private var rebuilds = 0

    /** Bumped for every recognizer. A destroyed recognizer can still call back; those calls must not count. */
    private var generation = 0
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
        generation++
        main.removeCallbacksAndMessages(null)
        runCatching { recognizer?.destroy() }
        recognizer = null
        closeReadEnd()
        pipe?.attach(null)
    }

    /** Debug builds only, and only events and codes: what was heard is diary content and is never logged (spec §9). */
    private fun trace(event: String) {
        if (BuildConfig.DEBUG) Log.d("MnemoSpeech", event)
    }

    private fun startSession() {
        if (destroyed || stopping) return
        closeReadEnd()
        committedInThisSession = false
        sessionEnded = CompletableDeferred()

        // A recognizer is reusable once its session is over, and tearing one down only to bind a new one
        // straight away is what makes the Google service report "server disconnected".
        val next = recognizer ?: createRecognizer().also {
            it.setRecognitionListener(Listener(++generation))
            recognizer = it
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            // The extra means offline only, so it is dropped once offline has failed (RecognizerFallback.GoOnline).
            if (preferOffline) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY)
                // A diary is not a chat room; do not star out what the user actually said.
                putExtra(RecognizerIntent.EXTRA_MASK_OFFENSIVE_WORDS, false)
            }
        }
        if (pipe != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val (read, write) = ParcelFileDescriptor.createPipe().let { it[0] to it[1] }
            readEnd = read
            pipe.attach(ParcelFileDescriptor.AutoCloseOutputStream(write), replayRecent = replayOnNextStart)
            replayOnNextStart = false
            intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, read)
            intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, VoiceFormat.SAMPLE_RATE)
            intent.putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, true)
        }
        sessionActive = true
        trace("session start pipe=${pipe != null} onDevice=$useOnDevice offline=$preferOffline")
        next.startListening(intent)
    }

    // The spec asks for the on-device recognizer whenever one is installed (API 31+).
    private fun createRecognizer(): SpeechRecognizer =
        if (useOnDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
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
            fail(SpeechRecognizer.ERROR_CLIENT)
            return
        }
        val delay = minOf(RESTART_DELAY_MS shl minOf(emptyStreak, 4), MAX_RESTART_DELAY_MS)
        main.postDelayed(::startSession, delay)
    }

    /**
     * Listens again after an error that a fresh connection, another recognizer or going online may not
     * hit, catching the new session up on the last seconds of audio. Only when nothing has been
     * transcribed yet, otherwise the replay would repeat words. [rebind] builds a new recognizer (a dropped
     * connection, or leaving the on-device one); otherwise the finished one is reused.
     */
    private fun retry(error: Int, rebind: Boolean) {
        trace("recognizer failed with $error, retrying (rebind=$rebind onDevice=$useOnDevice offline=$preferOffline)")
        replayOnNextStart = pipe != null && committed.isEmpty()
        sessionActive = false
        if (rebind) {
            generation++
            runCatching { recognizer?.destroy() }
            recognizer = null
        } else {
            // Google's service can carry on with a session it has already failed (it opens the microphone
            // after reporting 13); cancel it. Its late callbacks are ignored until the next session starts.
            runCatching { recognizer?.cancel() }
        }
        closeReadEnd()
        main.postDelayed(::startSession, REBUILD_DELAY_MS)
    }

    private fun fail(error: Int) {
        failedWith = error
        sessionActive = false
        generation++
        sessionEnded.complete(Unit)
        runCatching { recognizer?.destroy() }
        recognizer = null
        closeReadEnd()
        // Stop feeding the dead session; capture and the saved audio carry on without a transcript.
        pipe?.attach(null)
        onFailed()
    }

    private fun closeReadEnd() {
        runCatching { readEnd?.close() }
        readEnd = null
    }

    private fun Bundle?.firstResult(): String? =
        this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()

    private inner class Listener(private val gen: Int) : RecognitionListener {
        /** Calls for a finished or replaced session (Google's can still report after an error) don't count. */
        private val current: Boolean get() = gen == generation && sessionActive

        override fun onReadyForSpeech(params: Bundle?) { if (current) trace("ready for speech") }
        override fun onBeginningOfSpeech() { if (current) trace("beginning of speech") }
        // Google's service never calls this (checked on Android 11), so it can't be a source of audio to keep.
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        override fun onRmsChanged(rmsdB: Float) {
            if (!current) return
            // Only dictation has no PCM of its own to measure; the recognizer's figure runs about -2..10 dB.
            if (pipe == null) onRms(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (!current) return
            partialResults.firstResult()?.let {
                partial = it
                publish()
            }
        }

        override fun onSegmentResults(segmentResults: Bundle) {
            if (current) commit(segmentResults.firstResult())
        }

        override fun onEndOfSegmentedSession() {
            if (!current) return
            trace("end of segmented session")
            endSession()
        }

        override fun onResults(results: Bundle?) {
            if (!current) return
            trace("results")
            commit(results.firstResult())
            endSession()
        }

        override fun onError(error: Int) {
            if (!current) return
            trace("error code=$error")
            if (destroyed) return
            when (RecognizerFallback.after(error, useOnDevice, preferOffline, stopping, rebuilds)) {
                RecognizerFallback.Step.EndSession -> endSession()
                RecognizerFallback.Step.Rebind -> {
                    rebuilds++
                    retry(error, rebind = true)
                }
                RecognizerFallback.Step.UseDefaultRecognizer -> {
                    useOnDevice = false
                    retry(error, rebind = true)
                }
                RecognizerFallback.Step.GoOnline -> {
                    preferOffline = false
                    if (RecognizerFallback.isMissingLanguage(error)) onOfflineUnavailable()
                    retry(error, rebind = false)
                }
                RecognizerFallback.Step.Fail -> fail(error)
            }
        }
    }

    private companion object {
        const val MAX_RESTARTS = 400
        const val REBUILD_DELAY_MS = 300L
        const val RESTART_DELAY_MS = 250L
        const val MAX_RESTART_DELAY_MS = 4_000L
    }
}
