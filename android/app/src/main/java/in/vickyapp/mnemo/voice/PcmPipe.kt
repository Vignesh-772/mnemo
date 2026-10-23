package `in`.vickyapp.mnemo.voice

import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.LinkedBlockingQueue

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
    private val lock = Object()
    private var sink: OutputStream? = null
    @Volatile private var closed = false

    private val writer = Thread(::pump, "mnemo-pcm-pipe").apply { isDaemon = true }

    fun start() = writer.start()

    fun offer(chunk: ByteArray) {
        if (!closed) queue.offer(chunk)
    }

    /** Points the feed at a new recognizer session; the previous pipe, if any, is closed (EOF for it). */
    fun attach(stream: OutputStream?) {
        synchronized(lock) {
            sink?.let { runCatching { it.close() } }
            sink = stream
            lock.notifyAll()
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
            val out = synchronized(lock) {
                while (sink == null && !closed) lock.wait(WAIT_MS)
                sink
            } ?: continue
            try {
                out.write(chunk)
            } catch (_: IOException) {
                // The recognizer closed its end. Capture goes on; this session just stops listening.
                synchronized(lock) {
                    if (sink === out) {
                        runCatching { out.close() }
                        sink = null
                    }
                }
            }
        }
        attach(null)
    }

    private companion object {
        val END = ByteArray(0)
        const val WAIT_MS = 200L
    }
}
