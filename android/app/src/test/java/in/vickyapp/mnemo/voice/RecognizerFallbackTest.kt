package `in`.vickyapp.mnemo.voice

import android.speech.SpeechRecognizer
import `in`.vickyapp.mnemo.voice.RecognizerFallback.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecognizerFallbackTest {
    private fun after(error: Int, onDevice: Boolean = false, preferOffline: Boolean = false, stopping: Boolean = false, rebinds: Int = 0) =
        RecognizerFallback.after(error, onDevice, preferOffline, stopping, rebinds)

    @Test
    fun `a missing offline language pack goes online instead of failing the take`() {
        // What Google's service did on an Android 11 Oppo with no en-GB pack: error 13 straight after "ready".
        assertEquals("offline-only error 13 must retry online", Step.GoOnline, after(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE, preferOffline = true))
        assertEquals("any offline-only failure gets one online try", Step.GoOnline, after(SpeechRecognizer.ERROR_SERVER, preferOffline = true))
    }

    @Test
    fun `online is the last resort, so failing there fails the take`() {
        assertEquals(Step.Fail, after(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE, preferOffline = false))
        assertEquals(Step.Fail, after(SpeechRecognizer.ERROR_NETWORK, preferOffline = false))
    }

    @Test
    fun `the on-device recognizer falls back to the default one before going online`() {
        assertEquals(
            "on-device failure must try the default recognizer (still offline) first",
            Step.UseDefaultRecognizer,
            after(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE, onDevice = true, preferOffline = true),
        )
    }

    @Test
    fun `silence ends a session but never the transcription`() {
        for (error in listOf(SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT)) {
            assertEquals("error $error is a quiet stretch", Step.EndSession, after(error, preferOffline = true))
            assertEquals("error $error while stopping is still just the end", Step.EndSession, after(error, stopping = true))
        }
    }

    @Test
    fun `nothing is retried after the user pressed stop`() {
        assertEquals(Step.Fail, after(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE, onDevice = true, preferOffline = true, stopping = true))
        assertEquals(Step.Fail, after(SpeechRecognizer.ERROR_SERVER_DISCONNECTED, stopping = true))
    }

    @Test
    fun `a dropped speech service connection is retried three times, then given up`() {
        for (rebinds in 0 until RecognizerFallback.MAX_REBINDS) {
            assertEquals("rebind #${rebinds + 1}", Step.Rebind, after(SpeechRecognizer.ERROR_SERVER_DISCONNECTED, rebinds = rebinds))
        }
        assertEquals(Step.Fail, after(SpeechRecognizer.ERROR_SERVER_DISCONNECTED, rebinds = RecognizerFallback.MAX_REBINDS))
    }

    @Test
    fun `only language errors are remembered for the locale`() {
        assertTrue(RecognizerFallback.isMissingLanguage(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE))
        assertTrue(RecognizerFallback.isMissingLanguage(SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED))
        assertFalse("a busy recognizer says nothing lasting about offline support", RecognizerFallback.isMissingLanguage(SpeechRecognizer.ERROR_RECOGNIZER_BUSY))
    }
}
