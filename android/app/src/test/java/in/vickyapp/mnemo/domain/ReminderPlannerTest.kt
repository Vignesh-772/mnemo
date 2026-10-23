package `in`.vickyapp.mnemo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.random.Random

class ReminderPlannerTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val ninepm = LocalTime.of(21, 0)

    private fun at(date: String, time: String): Instant =
        ZonedDateTime.of(LocalDate.parse(date), LocalTime.parse(time), zone).toInstant()

    @Test
    fun `plans today when the reminder time is still ahead`() {
        val next = ReminderPlanner.nextOccurrence(at("2026-10-24", "08:00"), zone, ninepm)
        assertEquals("21:00 has not passed yet", LocalDate.parse("2026-10-24"), next.toLocalDate())
        assertEquals("the planned time is the configured one", ninepm, next.toLocalTime())
    }

    @Test
    fun `plans tomorrow once the reminder time has passed`() {
        val next = ReminderPlanner.nextOccurrence(at("2026-10-24", "21:30"), zone, ninepm)
        assertEquals("21:00 already passed today", LocalDate.parse("2026-10-25"), next.toLocalDate())
    }

    @Test
    fun `a reminder due this very instant is planned for tomorrow, not fired twice`() {
        val next = ReminderPlanner.nextOccurrence(at("2026-10-24", "21:00"), zone, ninepm)
        assertEquals("next occurrence is strictly after now", LocalDate.parse("2026-10-25"), next.toLocalDate())
    }

    @Test
    fun `skips a day that already has an entry`() {
        val entries = setOf(LocalDate.parse("2026-10-24"))
        val next = ReminderPlanner.nextReminder(at("2026-10-24", "08:00"), zone, ninepm, entries)
        assertEquals("today has an entry, so the next reminder is tomorrow", LocalDate.parse("2026-10-25"), next.toLocalDate())
    }

    @Test
    fun `skips every consecutive day that has an entry`() {
        val entries = setOf("2026-10-24", "2026-10-25", "2026-10-26").map(LocalDate::parse).toSet()
        val next = ReminderPlanner.nextReminder(at("2026-10-24", "08:00"), zone, ninepm, entries)
        assertEquals("three written days in a row are all skipped", LocalDate.parse("2026-10-27"), next.toLocalDate())
    }

    @Test
    fun `does not skip a day only because an entry exists on another day`() {
        val entries = setOf(LocalDate.parse("2026-10-20"))
        val next = ReminderPlanner.nextReminder(at("2026-10-24", "08:00"), zone, ninepm, entries)
        assertEquals("an old entry does not suppress today's reminder", LocalDate.parse("2026-10-24"), next.toLocalDate())
    }

    @Test
    fun `isSkipped is true exactly for days that have an entry`() {
        val entries = setOf(LocalDate.parse("2026-10-24"))
        assertTrue("entry day", ReminderPlanner.isSkipped(LocalDate.parse("2026-10-24"), entries))
        assertFalse("other day", ReminderPlanner.isSkipped(LocalDate.parse("2026-10-25"), entries))
    }

    @Test
    fun `follows the wall clock across a daylight saving gap`() {
        val newYork = ZoneId.of("America/New_York")
        // 2026-03-08 02:30 does not exist in New York; the alarm must land on the same local day.
        val before = ZonedDateTime.of(LocalDate.parse("2026-03-08"), LocalTime.of(1, 0), newYork).toInstant()
        val next = ReminderPlanner.nextOccurrence(before, newYork, LocalTime.of(2, 30))
        assertEquals("the day does not change", LocalDate.parse("2026-03-08"), next.toLocalDate())
        assertEquals("a time inside the gap moves forward to 03:30", LocalTime.of(3, 30), next.toLocalTime())
    }

    @Test
    fun `picks only from the configured messages`() {
        val messages = listOf("a", "b", "c")
        repeat(50) { assertTrue("every pick comes from the list", ReminderPlanner.pickMessage(messages, Random(it)) in messages) }
    }

    @Test
    fun `falls back to the built-in messages when none are configured`() {
        assertTrue("empty list", ReminderPlanner.pickMessage(emptyList()) in ReminderMessages.FALLBACK)
        assertTrue("only blank entries", ReminderPlanner.pickMessage(listOf(" ", "")) in ReminderMessages.FALLBACK)
    }

    @Test
    fun `the alarm window is ten minutes`() {
        assertEquals("setWindow needs 10 minutes to stay inexact without the exact-alarm permission", 600_000L, ReminderPlanner.WINDOW_MS)
    }
}
