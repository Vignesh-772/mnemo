package `in`.vickyapp.mnemo.voice

import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Carries the captured PCM to the speech recognizer through a file-descriptor pipe (spec §4.4).
 *
 * Capture must never wait on the recognizer: the AAC file is the safety net that guarantees
 * nothing is lost. So the capture thread only drops chunks on a queue, and this class's own
 * writer thread pushes them down whichever pipe is currently attached. Chunks that arrive
 * while no recognizer session is attached (between two sessions) wait in the queue.
 */
internal class PcmPipe {
    private val queue = LinkedBlockingQueue<ByteArray>()
    private val lock = ReentrantLock()
    private val sinkChanged = lock.newCondition()
    private var sink: OutputStream? = null
    @Volatile private var closed = false

    /** The most recent audio already handed to the current sink, so a replacement recognizer can be caught up. */
    private val history = ArrayDeque<ByteArray>()
    private var historyBytes = 0
    private var pendingReplay: List<ByteArray>? = null

    private val writer = Thread(::pump, "mnemo-pcm-pipe").apply { isDaemon = true }

    fun start() = writer.start()

    fun offer(chunk: ByteArray) {
        if (!closed) queue.offer(chunk)
    }

    /**
     * Points the feed at a new recognizer session; the previous pipe, if any, is closed (EOF for it).
     * With [replayRecent] the new session is first played the last few seconds that the old one was
     * given, which is how a failed on-device recognizer is replaced without losing the opening words.
     */
    fun attach(stream: OutputStream?, replayRecent: Boolean = false) {
        lock.withLock {
            sink?.let { runCatching { it.close() } }
            sink = stream
            pendingReplay = if (replayRecent && stream != null) history.toList() else null
            history.clear()
            historyBytes = 0
            sinkChanged.signalAll()
        }
    }

    /** No more audio will come. Whatever is queued is still delivered, then the pipe is closed (EOF). */
    fun finish() {
        closed = true
        queue.offer(END)
    }

    private fun pump() {
        while (true) {
            val chunk = queue.take()
            if (chunk === END) break
            val (out, replay) = lock.withLock {
                while (sink == null && !closed) sinkChanged.await(WAIT_MS, TimeUnit.MILLISECONDS)
                val current = sink
                val catchUp = pendingReplay
                pendingReplay = null
                current to catchUp
            }
            if (out == null) continue
            try {
                replay?.forEach { out.write(it) }
                out.write(chunk)
                remember(chunk)
            } catch (_: IOException) {
                // The recognizer closed its end. Capture goes on; this session just stops listening.
                lock.withLock {
                    if (sink === out) {
                        runCatching { out.close() }
                        sink = null
                    }
                }
            }
        }
        attach(null)
    }

    private fun remember(chunk: ByteArray) {
        lock.withLock {
            history.addLast(chunk)
            historyBytes += chunk.size
            while (historyBytes > HISTORY_BYTES) historyBytes -= history.removeFirst().size
        }
    }

    private companion object {
        val END = ByteArray(0)
        const val WAIT_MS = 200L

        /** 20 seconds of 16 kHz mono PCM16. */
        const val HISTORY_BYTES = 20 * VoiceFormat.SAMPLE_RATE * VoiceFormat.BYTES_PER_SAMPLE
    }
}
