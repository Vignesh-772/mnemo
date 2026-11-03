package `in`.vickyapp.mnemo.voice.whisper

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import `in`.vickyapp.mnemo.BuildConfig
import `in`.vickyapp.mnemo.data.audio.AudioStore
import `in`.vickyapp.mnemo.domain.AudioClip
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Turns kept clips into text on the phone, one at a time, after Stop (spec §4.4 below API 33, §12).
 *
 * The queue is kept in SharedPreferences, so a clip recorded just before the process died is still written down
 * later. A clip waits for the model; with it, it runs on a background thread. The text goes to whoever holds the
 * clip: an open editor that [claim]ed it, otherwise the saved entry that contains it ([saveToEntry]).
 */
class ClipTranscriber(
    context: Context,
    private val audioStore: AudioStore,
    private val model: WhisperModel,
    /** Appends text to the saved entry holding the clip; false when no entry holds it (discarded or deleted). */
    private val saveToEntry: suspend (clipId: String, text: String) -> Boolean,
    private val scope: CoroutineScope,
) {
    /** What a clip waiting for text needs: its file and the Whisper language. */
    private data class Job(val clipId: String, val fileName: String, val language: String)

    private val prefs = context.getSharedPreferences("whisper_queue", Context.MODE_PRIVATE)
    private val claims = ConcurrentHashMap<String, (String) -> Unit>()
    private val wake = Channel<Unit>(Channel.CONFLATED)

    private val _pending = MutableStateFlow(readQueue().map { it.clipId }.toSet())

    /** Clips still waiting for their text, including the one being transcribed. */
    val pending: StateFlow<Set<String>> = _pending.asStateFlow()

    private val _progress = MutableStateFlow<Pair<String, Int>?>(null)

    /** The clip being transcribed and how far along it is, 0..100. */
    val progress: StateFlow<Pair<String, Int>?> = _progress.asStateFlow()

    /** Whether this phone can run Whisper at all (the native library loads). */
    val supported: Boolean get() = WhisperNative.available

    init {
        scope.launch(Dispatchers.Default) {
            wake.send(Unit)
            launch { model.state.collect { if (it == WhisperModel.State.Ready) wake.send(Unit) } }
            for (signal in wake) runQueue()
        }
    }

    /** Queues a clip recorded in [localeTag] for transcription. */
    fun enqueue(clip: AudioClip, localeTag: String) {
        val language = if (supported) WhisperText.languageFor(localeTag, WhisperNative::isLanguage) else "auto"
        prefs.edit { putString(clip.id, "${clip.fileName}|$language") }
        _pending.update { it + clip.id }
        wake.trySend(Unit)
    }

    /** The clip was removed from its entry: its text is no longer wanted. */
    fun cancel(clipId: String) {
        prefs.edit { remove(clipId) }
        _pending.update { it - clipId }
        claims.remove(clipId)
    }

    /** An open editor holds [clipId]: its text goes to [onText] on the main thread rather than into the database. */
    fun claim(clipId: String, onText: (String) -> Unit) {
        claims[clipId] = onText
    }

    fun release(clipId: String) {
        claims.remove(clipId)
    }

    private fun readQueue(): List<Job> = prefs.all.mapNotNull { (clipId, value) ->
        val parts = (value as? String)?.split('|') ?: return@mapNotNull null
        if (parts.size != 2) null else Job(clipId, parts[0], parts[1])
    }

    private suspend fun runQueue() {
        if (model.state.value != WhisperModel.State.Ready || !supported) return
        var handle = 0L
        try {
            while (true) {
                val job = readQueue().firstOrNull() ?: break
                val file = audioStore.file(job.fileName)
                if (!file.isFile) {
                    trace("clip file gone, dropped")
                    finish(job.clipId)
                    continue
                }
                if (handle == 0L) {
                    handle = WhisperNative.load(model.file.path)
                    if (handle == 0L) {
                        trace("model failed to load")
                        return
                    }
                }
                val text = runCatching { transcribe(handle, job) }
                    .onFailure { trace("transcription failed: ${it.javaClass.simpleName}") }
                    .getOrNull()
                if (text == null) {
                    // A clip that cannot be decoded will not decode next time either; keep the audio, drop the job.
                    finish(job.clipId)
                    continue
                }
                deliver(job.clipId, text)
                finish(job.clipId)
            }
        } finally {
            _progress.value = null
            // About 150 MB while loaded; give it back as soon as the queue is empty.
            if (handle != 0L) WhisperNative.free(handle)
        }
    }

    private fun transcribe(handle: Long, job: Job): String? {
        val pcm = AudioDecoder.decode(audioStore.file(job.fileName))
        val bounds = listOf(0) + ChunkPlanner.cuts(pcm) + pcm.size
        val segments = mutableListOf<String>()
        val threads = WhisperNative.suggestedThreads()
        for (i in 0 until bounds.size - 1) {
            val from = bounds[i]
            val to = bounds[i + 1]
            if (to - from < ChunkPlanner.SAMPLE_RATE / 4) continue
            if (!SpeechGate.hasSpeechLevel(pcm, from, to)) continue
            val chunk = Resampler.toFloats(pcm, from, to)
            val listener = WhisperNative.ProgressListener { percent ->
                val overall = ((from + (to - from) * percent / 100.0) * 100 / pcm.size).toInt()
                _progress.value = job.clipId to overall.coerceIn(0, 100)
            }
            val bytes = WhisperNative.transcribe(handle, chunk, job.language, threads, listener) ?: return null
            segments += WhisperText.segmentsFrom(bytes)
        }
        return WhisperText.clean(segments)
    }

    private suspend fun deliver(clipId: String, text: String) {
        if (text.isBlank()) return
        // An editor lets go of its clips just before its save reaches the database, so a new entry can be briefly
        // in neither place; look again a few times before deciding the entry was thrown away.
        repeat(DELIVERY_ATTEMPTS) { attempt ->
            val claimed = withContext(Dispatchers.Main) {
                claims[clipId]?.let {
                    it(text)
                    true
                } ?: false
            }
            if (claimed || saveToEntry(clipId, text)) return
            if (attempt < DELIVERY_ATTEMPTS - 1) delay(DELIVERY_RETRY_MS)
        }
        trace("no entry holds the clip, text dropped")
    }

    private companion object {
        const val DELIVERY_ATTEMPTS = 4
        const val DELIVERY_RETRY_MS = 750L
    }

    private fun finish(clipId: String) {
        prefs.edit { remove(clipId) }
        _pending.update { it - clipId }
        _progress.value = null
    }

    /** Debug builds only, and only events: transcripts are diary content and never logged (spec §9). */
    private fun trace(event: String) {
        if (BuildConfig.DEBUG) Log.d("MnemoSpeech", "whisper: $event")
    }
}
