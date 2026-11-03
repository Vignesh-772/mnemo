package `in`.vickyapp.mnemo.voice.whisper

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** The pure parts of on-device transcription (spec §12), kept apart so they are unit tested. */
object WhisperText {
    /**
     * Whisper's own markers for what isn't speech, such as `[BLANK_AUDIO]`, `[Music]` or `(silence)`. A diary
     * entry should hold what was said, not a caption of the room.
     */
    private val marker = Regex("""\s*(\[[^\]]{1,40}]|\([^)]{1,40}\)|\*[^*]{1,40}\*)\s*""")

    /** Joins the segments of one or more chunks into a paragraph, without the markers or doubled spaces. */
    fun clean(segments: List<String>): String =
        segments.joinToString(" ") { it.replace(marker, " ") }
            .replace(Regex("""\s+"""), " ")
            .trim()

    /** Decodes the native side's NUL-separated UTF-8, replacing a character split across a segment boundary. */
    fun segmentsFrom(bytes: ByteArray): List<String> {
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE)
        return decoder.decode(ByteBuffer.wrap(bytes)).toString().split('\u0000')
    }

    /**
     * The Whisper language code for a `voice_locale` tag: its language part (`en-IN` → `en`), with the old Java
     * codes Android still reports mapped to the ones Whisper knows. [known] says whether Whisper has that language;
     * anything it lacks is left for Whisper to detect.
     */
    fun languageFor(localeTag: String, known: (String) -> Boolean): String {
        val language = localeTag.substringBefore('-').substringBefore('_').lowercase()
        val mapped = when (language) {
            "iw" -> "he"
            "in" -> "id"
            "ji" -> "yi"
            "fil" -> "tl"
            "nb", "nn" -> "no"
            else -> language
        }
        return if (mapped.isNotEmpty() && known(mapped)) mapped else "auto"
    }
}

/** Whether a stretch of audio has anything speech-like in it at all. */
object SpeechGate {
    /**
     * About −45 dBFS RMS over 100 ms. A quiet room sits well below; normal talking at arm's length well above.
     * Whisper is never shown a chunk with nothing louder, because on silence it makes words up.
     */
    const val MIN_WINDOW_RMS = 180.0

    fun hasSpeechLevel(samples: ShortArray, from: Int = 0, to: Int = samples.size): Boolean {
        val window = ChunkPlanner.SAMPLE_RATE / 10
        var start = from
        while (start < to) {
            val end = minOf(start + window, to)
            var sum = 0.0
            for (i in start until end) sum += samples[i].toDouble() * samples[i]
            if (end > start && Math.sqrt(sum / (end - start)) >= MIN_WINDOW_RMS) return true
            start = end
        }
        return false
    }
}

/** Where a long recording is cut into pieces small enough to transcribe one at a time. */
object ChunkPlanner {
    const val SAMPLE_RATE = 16_000

    /** Two minutes: about 7.7 MB of floats, and a fresh start for Whisper's context every few windows. */
    const val TARGET_SAMPLES = 120 * SAMPLE_RATE

    /** The cut is moved back by up to this much to land in the quietest moment, so a word is not split. */
    const val SEARCH_SAMPLES = 5 * SAMPLE_RATE

    private const val WINDOW = SAMPLE_RATE / 10

    /**
     * Start indexes of every chunk after the first, in order. Each cut sits in the quietest 100 ms window of the
     * few seconds before the [target] mark; a recording shorter than [target] is one chunk.
     */
    fun cuts(samples: ShortArray, target: Int = TARGET_SAMPLES, search: Int = SEARCH_SAMPLES): List<Int> {
        val result = mutableListOf<Int>()
        var start = 0
        while (samples.size - start > target) {
            val ideal = start + target
            var best = ideal
            var bestEnergy = Long.MAX_VALUE
            var windowStart = ideal - WINDOW
            val earliest = maxOf(start + WINDOW, ideal - search)
            while (windowStart >= earliest) {
                var energy = 0L
                for (i in windowStart until windowStart + WINDOW) energy += samples[i].toLong() * samples[i]
                if (energy < bestEnergy) {
                    bestEnergy = energy
                    best = windowStart + WINDOW / 2
                }
                windowStart -= WINDOW / 2
            }
            result += best
            start = best
        }
        return result
    }
}
