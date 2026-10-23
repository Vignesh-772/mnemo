package `in`.vickyapp.mnemo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class EntryDraftTest {
    private val blank = EntryDraft(entryDate = LocalDate.parse("2026-10-24"))
    private val place = Place(13.08, 80.27, 500f, "Marina Beach", "Chennai", "India")

    @Test
    fun `an untouched draft is empty and is discarded silently`() {
        assertTrue("nothing typed, nothing chosen", blank.isEmpty)
        assertTrue("whitespace is not content", blank.copy(title = "  ", body = "\n \t").isEmpty)
    }

    @Test
    fun `auto-filled location alone never makes a draft worth saving`() {
        assertTrue("auto_location fills the place on open; that must not create entries", blank.copy(location = place).isEmpty)
    }

    @Test
    fun `any real content makes a draft non-empty`() {
        assertFalse("title", blank.copy(title = "Hi").isEmpty)
        assertFalse("body", blank.copy(body = "Hi").isEmpty)
        assertFalse("tag", blank.copy(tags = listOf("a")).isEmpty)
        assertFalse("mood", blank.copy(mood = 3).isEmpty)
        assertFalse("audio", blank.copy(audio = listOf(AudioClip("c", "c.m4a", 1000, 0))).isEmpty)
    }
}

class TagsTest {
    @Test
    fun `tags are lowercase and carry no hash`() {
        assertEquals("gratitude", Tags.normalize("#Gratitude"))
        assertEquals("a", Tags.normalize("##A"))
    }

    @Test
    fun `inner whitespace becomes a dash so stored tags never contain spaces`() {
        assertEquals("road-trip", Tags.normalize("  Road   Trip "))
    }

    @Test
    fun `input with nothing usable yields no tag`() {
        assertNull("only punctuation", Tags.normalize("#!?"))
        assertNull("blank", Tags.normalize("   "))
    }

    @Test
    fun `keeps non-latin tags intact`() {
        assertEquals("தமிழ்", Tags.normalize("தமிழ்"))
        assertEquals("परिवार", Tags.normalize("#परिवार"))
    }

    @Test
    fun `adding an existing tag keeps one copy in insertion order`() {
        assertEquals(listOf("a", "b"), Tags.add(Tags.add(emptyList(), "A"), "b").let { Tags.add(it, "#a") })
    }

    @Test
    fun `tags are capped in length`() {
        assertEquals("long input is cut", Tags.MAX_LENGTH, Tags.normalize("x".repeat(100))!!.length)
    }
}

class EntryPreviewTest {
    @Test
    fun `uses the title and the whole body as the excerpt`() {
        val preview = EntryPreview.of("My day", "Line one\nLine two")
        assertEquals("My day", preview.title)
        assertEquals("Line one\nLine two", preview.excerpt)
    }

    @Test
    fun `without a title the first line becomes the title and is not repeated in the excerpt`() {
        val preview = EntryPreview.of(null, "\n  First line \nSecond line\nThird")
        assertEquals("First line", preview.title)
        assertEquals("Second line\nThird", preview.excerpt)
    }

    @Test
    fun `a blank title counts as no title`() {
        assertEquals("Only line", EntryPreview.of("   ", "Only line").title)
    }

    @Test
    fun `an empty entry previews as empty`() {
        assertEquals(EntryPreview("", ""), EntryPreview.of(null, " \n "))
    }
}

class MoodTest {
    @Test
    fun `mood values follow the spec scale from bad to great`() {
        assertEquals(listOf(5, 4, 3, 2, 1), Mood.entries.map { it.value })
        assertEquals("😄", Mood.fromValue(5)?.emoji)
        assertEquals("😢", Mood.fromValue(1)?.emoji)
    }

    @Test
    fun `an unknown mood value maps to nothing`() {
        assertNull(Mood.fromValue(0))
        assertNull(Mood.fromValue(6))
        assertNull(Mood.fromValue(null))
    }

    @Test
    fun `a calendar day takes the rounded average of its moods and ignores entries without one`() {
        assertEquals(Mood.Good, Mood.average(listOf(5, 4, null, 3, 4)))
        assertNull("no moods at all", Mood.average(listOf(null, null)))
    }
}

class Uuid7Test {
    private val pattern = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")

    @Test
    fun `ids are well formed version 7 uuids`() {
        repeat(200) { assertTrue("format of ${Uuid7.generate()}", pattern.matches(Uuid7.generate())) }
    }

    @Test
    fun `the first 48 bits are the millisecond timestamp`() {
        val ms = 1_761_300_000_123L
        val id = Uuid7.generate(ms).replace("-", "")
        assertEquals("timestamp prefix", "%012x".format(ms), id.substring(0, 12))
    }

    @Test
    fun `ids sort by creation time`() {
        val ids = (1L..50L).map { Uuid7.generate(1_700_000_000_000L + it * 1000) }
        assertEquals("lexicographic order equals creation order", ids, ids.sorted())
    }

    @Test
    fun `ids do not repeat`() {
        assertEquals("1000 ids in the same millisecond are distinct", 1000, (1..1000).map { Uuid7.generate(5L) }.toSet().size)
    }
}

class DayLabelTest {
    private val today = LocalDate.parse("2026-10-24")

    @Test
    fun `today and yesterday get their names`() {
        assertEquals(DayLabel.Today, DayLabel.of(today, today))
        assertEquals(DayLabel.Yesterday, DayLabel.of(today.minusDays(1), today))
    }

    @Test
    fun `other days in this year show weekday, day and month only`() {
        assertEquals(DayLabel.On(LocalDate.parse("2026-10-23").minusDays(1), showYear = false), DayLabel.of(LocalDate.parse("2026-10-22"), today))
    }

    @Test
    fun `days in other years add the year so old memories are not ambiguous`() {
        assertEquals(DayLabel.On(LocalDate.parse("2025-10-23"), showYear = true), DayLabel.of(LocalDate.parse("2025-10-23"), today))
    }
}

class SearchQueryTest {
    @Test
    fun `nothing searchable gives no match expression`() {
        assertNull(SearchQuery.toMatch(""))
        assertNull("only punctuation", SearchQuery.toMatch(" !?\" () "))
    }

    @Test
    fun `each word becomes a quoted prefix phrase`() {
        assertEquals("\"coffee*\"", SearchQuery.toMatch("coffee"))
        assertEquals("case is left to the FTS tokenizer, which folds it", "\"Marina*\" \"Beach*\"", SearchQuery.toMatch("Marina  Beach"))
    }

    @Test
    fun `FTS operators and quotes in the input cannot break the query`() {
        assertEquals("OR is quoted, so it is a word, not an operator", "\"or*\"", SearchQuery.toMatch("or"))
        assertEquals("\"he*\" \"llo*\" \"x*\"", SearchQuery.toMatch("he\"llo (x)"))
        assertEquals("a column filter like title:x cannot be injected", "\"title*\" \"x*\"", SearchQuery.toMatch("title:x"))
    }

    @Test
    fun `words in Tamil and Hindi are not cut inside a syllable`() {
        assertEquals("\"நன்றி*\"", SearchQuery.toMatch("நன்றி"))
        assertEquals("\"धन्यवाद*\"", SearchQuery.toMatch("धन्यवाद"))
    }
}

class PlaceNamesTest {
    @Test
    fun `house numbers are not place names`() {
        assertFalse("15/7", PlaceNames.isUsable("15/7"))
        assertFalse("12A", PlaceNames.isUsable("12A"))
        assertFalse("digits only", PlaceNames.isUsable("42"))
    }

    @Test
    fun `plus codes are not place names`() {
        assertFalse("the geocoder's last resort for an unnamed spot", PlaceNames.isUsable("37JJ+GGW"))
        assertFalse("a short code", PlaceNames.isUsable("7JJ+"))
    }

    @Test
    fun `real names are kept, in any script`() {
        assertTrue(PlaceNames.isUsable("Marina Beach"))
        assertTrue(PlaceNames.isUsable("Cubbon Park"))
        assertTrue(PlaceNames.isUsable("மெரினா கடற்கரை"))
        assertTrue("a name that merely contains digits", PlaceNames.isUsable("Sector 21 Market"))
    }

    @Test
    fun `blank and missing names are unusable`() {
        assertFalse(PlaceNames.isUsable(null))
        assertFalse(PlaceNames.isUsable("  "))
    }

    @Test
    fun `picks the first usable candidate and never repeats the locality`() {
        assertEquals("Marina Beach", PlaceNames.pick(listOf("15/7", "Marina Beach", "Mylapore"), "Chennai"))
        assertEquals("Mylapore", PlaceNames.pick(listOf("Chennai", "37JJ+GGW", "Mylapore"), "Chennai"))
        assertNull("nothing usable means no place name, the locality alone will show", PlaceNames.pick(listOf("15/7", "37JJ+GGW", null), "Chennai"))
    }
}
