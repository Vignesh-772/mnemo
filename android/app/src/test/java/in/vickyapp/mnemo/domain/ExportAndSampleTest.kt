package `in`.vickyapp.mnemo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.random.Random

class TextExporterTest {
    private val zone = ZoneId.of("UTC")
    private val exportedAt = Instant.parse("2026-10-24T10:00:00Z")

    private fun entry(date: String, body: String, title: String? = null, createdAt: Long = 0, audio: Int = 0) = Entry(
        id = "id-$date-$createdAt", createdAt = createdAt, updatedAt = createdAt, entryDate = LocalDate.parse(date),
        title = title, body = body, mood = 4, tags = listOf("family", "food"),
        location = Place(1.0, 2.0, null, "Marina Beach", "Chennai", "India"),
        audio = List(audio) { AudioClip("c$it", "c$it.m4a", 1000, 0) },
        source = EntrySource.Typed, starred = true,
    )

    @Test
    fun `lists entries oldest first so the file reads like a diary`() {
        val text = TextExporter.format(
            listOf(entry("2026-10-24", "newer"), entry("2025-01-02", "older")),
            exportedAt, zone, Locale.ENGLISH,
        )
        assertTrue("older entry comes first", text.indexOf("older") in 0 until text.indexOf("newer"))
        assertTrue("count line is present", text.contains("2 memories"))
    }

    @Test
    fun `includes title, mood, place, tags and body`() {
        val text = TextExporter.format(listOf(entry("2026-10-24", "Body text", title = "Title")), exportedAt, zone, Locale.ENGLISH)
        listOf("Title", "Mood: good", "Place: Marina Beach · Chennai", "#family #food", "Body text", "Starred").forEach {
            assertTrue("export should contain \"$it\"", text.contains(it))
        }
    }

    @Test
    fun `says how many voice notes an entry has without pretending to include audio`() {
        val text = TextExporter.format(listOf(entry("2026-10-24", "x", audio = 2)), exportedAt, zone, Locale.ENGLISH)
        assertTrue("voice note count", text.contains("Voice notes: 2"))
        assertFalse("no file names leak into a text export", text.contains(".m4a"))
    }

    @Test
    fun `an empty diary still exports a valid file`() {
        val text = TextExporter.format(emptyList(), exportedAt, zone, Locale.ENGLISH)
        assertTrue("header only", text.startsWith("Mnemo export") && text.contains("0 memories"))
    }
}

class SampleDataTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val now = Instant.parse("2026-10-24T06:00:00Z")
    private val today = now.atZone(zone).toLocalDate()

    @Test
    fun `seeds exactly the requested number of entries`() {
        assertEquals("spec §4.8 says 30", 30, SampleData.generate(now, zone, random = Random(1)).size)
    }

    @Test
    fun `spreads entries over the last 400 days and never into the future`() {
        val entries = SampleData.generate(now, zone, random = Random(2))
        assertTrue("no entry older than 400 days", entries.all { it.entryDate >= today.minusDays(400) })
        assertTrue("no entry after today", entries.all { it.entryDate <= today })
    }

    @Test
    fun `includes a memory from exactly a year ago so On this day has something to show`() {
        val entries = SampleData.generate(now, zone, random = Random(3))
        assertTrue("one entry on today's month and day last year", entries.any { OnThisDay.matches(it.entryDate, today) })
    }

    @Test
    fun `every sample has a unique id and plausible content`() {
        val entries = SampleData.generate(now, zone, random = Random(4))
        assertEquals("ids are unique", entries.size, entries.map { it.id }.toSet().size)
        assertTrue("moods stay in 1..5 or absent", entries.all { it.mood == null || it.mood in 1..5 })
        assertTrue("every sample has some text", entries.all { it.body.isNotBlank() })
    }
}

class SingleEntryShareTest {
    @Test
    fun `sharing one entry gives the same layout as the full export, without the file header`() {
        val entry = Entry(
            id = "1", createdAt = 0, updatedAt = 0, entryDate = LocalDate.parse("2026-10-24"), title = "Title", body = "Body",
            mood = 5, tags = listOf("a"), location = null, audio = emptyList(), source = EntrySource.Typed, starred = false,
        )
        val text = TextExporter.formatEntry(entry, ZoneId.of("UTC"), Locale.ENGLISH)
        assertTrue("title and body are present", text.contains("Title") && text.contains("Body"))
        assertTrue("mood and tags are present", text.contains("Mood: great") && text.contains("#a"))
        assertFalse("no export header in a single share", text.contains("Mnemo export"))
        assertTrue("ends with exactly one newline", text.endsWith("Body\n"))
    }
}

class ParagraphsTest {
    @Test
    fun `a transcript is appended as a new paragraph`() {
        assertEquals("First.\n\nSecond.", Paragraphs.append("First.", "Second."))
        assertEquals("trailing blank space in the body does not pile up", "First.\n\nSecond.", Paragraphs.append("First.\n\n  ", " Second. "))
    }

    @Test
    fun `an empty body takes the transcript as is, and an empty transcript changes nothing`() {
        assertEquals("Hello", Paragraphs.append("", "Hello"))
        assertEquals("keeps the body untouched", "Body", Paragraphs.append("Body", "   "))
    }

    @Test
    fun `the free recording limit is three minutes and Pro raises it to thirty`() {
        assertEquals(180_000L, VoiceLimits.maxDurationMs(isPro = false))
        assertEquals(1_800_000L, VoiceLimits.maxDurationMs(isPro = true))
    }
}
