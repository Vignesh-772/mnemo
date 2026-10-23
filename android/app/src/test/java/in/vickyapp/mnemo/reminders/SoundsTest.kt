package `in`.vickyapp.mnemo.reminders

import `in`.vickyapp.mnemo.domain.ProGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SoundsTest {
    @Test
    fun `every sound has its own channel id`() {
        assertEquals("reminders_harp", Notifier.channelId("harp"))
        val ids = ProGate.allSounds.map(Notifier::channelId)
        assertEquals("one channel per sound, none shared", ids.size, ids.toSet().size)
    }

    @Test
    fun `every sound has a raw resource and a name`() {
        ProGate.allSounds.forEach { id ->
            assertNotNull("res/raw file for $id", SoundFiles.rawRes(id))
            assertTrue("a display name for $id", SoundFiles.nameRes(id) != 0)
        }
    }

    @Test
    fun `the shared sound files are exactly the sounds the app knows`() {
        val shipped = File("../../shared-assets/sounds").listFiles { f -> f.extension == "wav" }
            ?.map { it.nameWithoutExtension }?.sorted()
        assertEquals("shared-assets/sounds/*.wav against ProGate.allSounds", ProGate.allSounds.sorted(), shipped)
    }
}
