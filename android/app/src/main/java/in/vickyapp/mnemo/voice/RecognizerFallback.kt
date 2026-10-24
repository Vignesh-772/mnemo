package `in`.vickyapp.mnemo.voice

import android.annotation.SuppressLint
import android.speech.SpeechRecognizer

/**
 * What a transcription does after a recognizer error (spec §4.4). It falls back from the on-device
 * recognizer to the default one offline, then to the default one online, and only then gives up.
 * Pure, so the order is unit-tested; [SpeechSession] carries it out.
 */
internal object RecognizerFallback {
    enum class Step { EndSession, Rebind, UseDefaultRecognizer, GoOnline, Fail }

    /** How often one take retries a dropped connection to the speech service. */
    const val MAX_REBINDS = 3

    fun after(error: Int, onDevice: Boolean, preferOffline: Boolean, stopping: Boolean, rebinds: Int): Step = when {
        // "Heard nothing" is not a failure; it is how a quiet stretch ends a session.
        error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> Step.EndSession
        // The user pressed stop: what was heard so far is the transcript.
        stopping -> Step.Fail
        error == SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> if (rebinds < MAX_REBINDS) Step.Rebind else Step.Fail
        // A missing language pack or a fault in the on-device service says nothing about the default one.
        onDevice -> Step.UseDefaultRecognizer
        // Offline only, and offline can't do it: Google's service answers 13 when the pack was never downloaded.
        preferOffline -> Step.GoOnline
        else -> Step.Fail
    }

    /** The recognizer lacks the language (12) or its pack isn't downloaded (13), which stays true for the locale. */
    // The codes are plain ints compiled in; a service on an older platform simply never sends them.
    @SuppressLint("InlinedApi")
    fun isMissingLanguage(error: Int): Boolean =
        error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED || error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE
}
