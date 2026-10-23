package `in`.vickyapp.mnemo.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** An OutputStream that records its bytes and says when it was closed (EOF for the recognizer). */
private class RecordingSink : ByteArrayOutputStream() {
    val closed = CountDownLatch(1)

    @Synchronized
    fun contents(): List<Byte> = toByteArray().toList()

    override fun close() {
        closed.countDown()
        super.close()
    }
}

private fun chunk(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

private fun eventually(what: String, timeoutMs: Long = 3_000, condition: () -> Boolean) {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (!condition()) {
        if (System.currentTimeMillis() > deadline) throw AssertionError("Timed out waiting for: $what")
        Thread.sleep(5)
    }
}

class PcmPipeTest {
    @Test
    fun `audio reaches the recognizer in the order it was captured`() {
        val pipe = PcmPipe().also { it.start() }
        val sink = RecordingSink()
        pipe.attach(sink)

        pipe.offer(chunk(1, 2))
        pipe.offer(chunk(3))
        pipe.offer(chunk(4, 5))
        eventually("all five bytes delivered") { sink.contents().size == 5 }

        assertEquals("capture order must be preserved", listOf<Byte>(1, 2, 3, 4, 5), sink.contents())
        pipe.finish()
    }

    @Test
    fun `audio captured while no recognizer is listening is held, not dropped`() {
        val pipe = PcmPipe().also { it.start() }
        pipe.offer(chunk(10, 11))
        pipe.offer(chunk(12))
        Thread.sleep(50) // the writer is waiting for a sink; nothing may be thrown away meanwhile

        val sink = RecordingSink()
        pipe.attach(sink)
        eventually("held audio delivered") { sink.contents().size == 3 }

        assertEquals("speech spoken between two recognizer sessions still counts", listOf<Byte>(10, 11, 12), sink.contents())
        pipe.finish()
    }

    @Test
    fun `finishing delivers everything still queued and then signals end of stream`() {
        val pipe = PcmPipe().also { it.start() }
        val sink = RecordingSink()
        pipe.attach(sink)

        pipe.offer(chunk(7, 8, 9))
        pipe.finish()

        assertTrue("the recognizer must see EOF so it can finalise its transcript", sink.closed.await(3, TimeUnit.SECONDS))
        assertEquals("nothing queued before finish() may be lost", listOf<Byte>(7, 8, 9), sink.contents())
    }

    @Test
    fun `a replacement recognizer is caught up on the audio the failed one was given`() {
        val pipe = PcmPipe().also { it.start() }
        val first = RecordingSink()
        pipe.attach(first)
        pipe.offer(chunk(1, 2))
        pipe.offer(chunk(3, 4))
        eventually("first sink received the audio") { first.contents().size == 4 }

        val second = RecordingSink()
        pipe.attach(second, replayRecent = true)
        pipe.offer(chunk(5, 6))
        eventually("second sink received replay plus live audio") { second.contents().size == 6 }

        assertEquals(
            "the replacement hears the opening words first, then the live stream",
            listOf<Byte>(1, 2, 3, 4, 5, 6),
            second.contents(),
        )
        assertTrue("the failed recognizer's pipe is closed", first.closed.await(1, TimeUnit.SECONDS))
        pipe.finish()
    }

    @Test
    fun `a replacement without replay only hears audio from now on`() {
        val pipe = PcmPipe().also { it.start() }
        val first = RecordingSink()
        pipe.attach(first)
        pipe.offer(chunk(1, 2))
        eventually("first sink received the audio") { first.contents().size == 2 }

        val second = RecordingSink()
        pipe.attach(second)
        pipe.offer(chunk(3))
        eventually("second sink received live audio") { second.contents().size == 1 }

        assertEquals("a normal restart must not repeat words that were already transcribed", listOf<Byte>(3), second.contents())
        pipe.finish()
    }

    @Test
    fun `a recognizer that closes its end does not stop capture from being delivered to the next one`() {
        val pipe = PcmPipe().also { it.start() }
        val broken = object : java.io.OutputStream() {
            override fun write(b: Int) = throw java.io.IOException("EPIPE")
        }
        pipe.attach(broken)
        pipe.offer(chunk(1))
        Thread.sleep(50)

        val next = RecordingSink()
        pipe.attach(next)
        pipe.offer(chunk(2, 3))
        eventually("audio reaches the next recognizer") { next.contents().size >= 2 }

        assertTrue("later audio is delivered", next.contents().containsAll(listOf<Byte>(2, 3)))
        pipe.finish()
    }
}
