package `in`.vickyapp.mnemo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class OnThisDayTest {
    private val today = LocalDate.parse("2026-10-24")

    private fun entry(date: String, createdAt: Long = 0) = Entry(
        id = "id-$date-$createdAt", createdAt = createdAt, updatedAt = createdAt, entryDate = LocalDate.parse(date),
        title = null, body = "", mood = null, tags = emptyList(), location = null, audio = emptyList(),
        source = EntrySource.Typed, starred = false,
    )

    @Test
    fun `matches the same month and day in an earlier year`() {
        assertTrue("one year ago", OnThisDay.matches(LocalDate.parse("2025-10-24"), today))
        assertTrue("many years ago", OnThisDay.matches(LocalDate.parse("2019-10-24"), today))
    }

    @Test
    fun `does not match today's own year`() {
        assertFalse("an entry from earlier today is not a memory from a past year", OnThisDay.matches(today, today))
    }

    @Test
    fun `does not match other days or months`() {
        assertFalse("different day", OnThisDay.matches(LocalDate.parse("2025-10-23"), today))
        assertFalse("different month", OnThisDay.matches(LocalDate.parse("2025-09-24"), today))
    }

    @Test
    fun `does not match a future year`() {
        assertFalse("a future-dated entry is not 'earlier years'", OnThisDay.matches(LocalDate.parse("2027-10-24"), today))
    }

    @Test
    fun `a leap day only returns on a leap day`() {
        val leapEntry = LocalDate.parse("2024-02-29")
        assertFalse("28 Feb 2025 is not 29 Feb", OnThisDay.matches(leapEntry, LocalDate.parse("2025-02-28")))
        assertTrue("29 Feb 2028 is", OnThisDay.matches(leapEntry, LocalDate.parse("2028-02-29")))
    }

    @Test
    fun `select keeps only matches, newest year first`() {
        val picked = OnThisDay.select(
            listOf(entry("2021-10-24"), entry("2025-10-24"), entry("2025-10-25"), entry("2026-10-24")),
            today,
        )
        assertEquals("matches are 2025 then 2021", listOf("2025-10-24", "2021-10-24"), picked.map { it.entryDate.toString() })
    }

    @Test
    fun `notifies only when enabled and something matches`() {
        assertTrue("enabled with matches", OnThisDay.shouldNotify(enabled = true, matchCount = 2))
        assertFalse("enabled but nothing to show", OnThisDay.shouldNotify(enabled = true, matchCount = 0))
        assertFalse("matches but switched off", OnThisDay.shouldNotify(enabled = false, matchCount = 2))
    }

    @Test
    fun `month-day key is zero padded to line up with the stored dates`() {
        assertEquals("03-07", OnThisDay.monthDay(LocalDate.parse("2026-03-07")))
        assertEquals("12-31", OnThisDay.monthDay(LocalDate.parse("2026-12-31")))
    }

    @Test
    fun `the morning notification is at nine`() {
        assertEquals("spec §5 says 09:00", 9, OnThisDay.NOTIFY_HOUR)
    }
}
