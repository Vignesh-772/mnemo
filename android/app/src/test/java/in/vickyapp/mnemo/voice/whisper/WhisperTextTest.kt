package `in`.vickyapp.mnemo.voice.whisper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WhisperTextTest {
    @Test
    fun `segments join into one paragraph without Whisper's non-speech markers`() {
        val text = WhisperText.clean(listOf(" Went to the beach today.", " [BLANK_AUDIO]", " (wind blowing) It was cold.", "  [Music] "))
        assertEquals("markers dropped, one space between sentences", "Went to the beach today. It was cold.", text)
    }

    @Test
    fun `silence that Whisper only labels adds nothing`() {
        assertEquals("only markers: empty", "", WhisperText.clean(listOf(" [BLANK_AUDIO]", " (silence)", "*music*")))
        assertEquals("no segments: empty", "", WhisperText.clean(emptyList()))
    }

    @Test
    fun `text the native side splits at NULs comes back as segments, with a split character replaced not lost`() {
        val bytes = "first".toByteArray() + 0 + "second".toByteArray() + 0 + byteArrayOf(0xE0.toByte(), 0xAE.toByte())
        val segments = WhisperText.segmentsFrom(bytes)
        assertEquals("three segments", 3, segments.size)
        assertEquals("first", segments[0])
        assertEquals("second", segments[1])
        assertTrue("a truncated UTF-8 sequence becomes the replacement character", segments[2].contains('�'))
        assertEquals("Tamil survives intact", "வணக்கம்", WhisperText.segmentsFrom("வணக்கம்".toByteArray()).single())
    }

    @Test
    fun `the voice locale's language is the Whisper language`() {
        val known = setOf("en", "ta", "hi", "he", "id", "no")::contains
        assertEquals("en-IN", "en", WhisperText.languageFor("en-IN", known))
        assertEquals("ta-IN", "ta", WhisperText.languageFor("ta-IN", known))
        assertEquals("underscore tags", "hi", WhisperText.languageFor("hi_IN", known))
        assertEquals("Android's old Hebrew code", "he", WhisperText.languageFor("iw-IL", known))
        assertEquals("Android's old Indonesian code", "id", WhisperText.languageFor("in-ID", known))
        assertEquals("Norwegian Bokmål", "no", WhisperText.languageFor("nb-NO", known))
    }

    @Test
    fun `a language Whisper lacks is left for Whisper to detect`() {
        assertEquals("unknown language", "auto", WhisperText.languageFor("xx-YY") { false })
        assertEquals("empty tag", "auto", WhisperText.languageFor("") { true })
    }
}

class ChunkPlannerTest {
    private val rate = ChunkPlanner.SAMPLE_RATE

    private fun loud(seconds: Int) = ShortArray(seconds * rate) { if (it % 2 == 0) 8000 else -8000 }

    @Test
    fun `a recording shorter than a chunk is transcribed in one piece`() {
        assertEquals("no cuts", emptyList<Int>(), ChunkPlanner.cuts(loud(119)))
    }

    @Test
    fun `a long recording is cut in its quietest moment just before each mark`() {
        val samples = loud(300)
        // A pause 3 s before the two-minute mark.
        val pauseStart = 117 * rate
        for (i in pauseStart until pauseStart + rate / 2) samples[i] = 0
        val cuts = ChunkPlanner.cuts(samples)
        assertTrue("first cut inside the pause, got ${cuts.first()}", cuts.first() in pauseStart until pauseStart + rate / 2)
        assertTrue("300 s needs three chunks", cuts.size == 2)
    }

    @Test
    fun `cuts always move forward and every chunk stays within the target`() {
        val samples = loud(30 * 60)
        val cuts = ChunkPlanner.cuts(samples)
        val bounds = listOf(0) + cuts + samples.size
        for (i in 0 until bounds.size - 1) {
            val size = bounds[i + 1] - bounds[i]
            assertTrue("chunk $i is not empty", size > 0)
            assertTrue("chunk $i is at most the target ($size samples)", size <= ChunkPlanner.TARGET_SAMPLES)
        }
        assertTrue("30 minutes needs at least 15 chunks", bounds.size - 1 >= 15)
    }
}

class ResamplerTest {
    @Test
    fun `16 kHz audio passes through untouched`() {
        val samples = shortArrayOf(1, 2, 3)
        assertTrue("same array", Resampler.toTarget(samples, 16_000) === samples)
    }

    @Test
    fun `44_1 kHz audio is resampled to the length 16 kHz needs`() {
        val out = Resampler.toTarget(ShortArray(44_100) { 1000 }, 44_100)
        assertEquals("one second", 16_000, out.size)
        assertTrue("a constant stays constant", out.all { it.toInt() == 1000 })
    }

    @Test
    fun `samples become floats between -1 and 1`() {
        val floats = Resampler.toFloats(shortArrayOf(Short.MIN_VALUE, 0, 16384), 0, 3)
        assertEquals(-1f, floats[0])
        assertEquals(0f, floats[1])
        assertEquals(0.5f, floats[2])
    }
}

class SpeechGateTest {
    private val rate = ChunkPlanner.SAMPLE_RATE

    @Test
    fun `digital silence and a quiet room are not shown to Whisper`() {
        assertEquals("silence", false, SpeechGate.hasSpeechLevel(ShortArray(rate * 5)))
        val hiss = ShortArray(rate * 5) { ((it * 7919) % 61 - 30).toShort() } // about ±30, roughly −60 dBFS
        assertEquals("room noise", false, SpeechGate.hasSpeechLevel(hiss))
    }

    @Test
    fun `one spoken moment in a long quiet stretch is enough`() {
        val samples = ShortArray(rate * 10)
        for (i in 4 * rate until 4 * rate + rate / 5) samples[i] = if (i % 2 == 0) 3000 else -3000
        assertEquals("200 ms of speech-level sound", true, SpeechGate.hasSpeechLevel(samples))
        assertEquals("only the quiet part", false, SpeechGate.hasSpeechLevel(samples, 0, 3 * rate))
    }
}
