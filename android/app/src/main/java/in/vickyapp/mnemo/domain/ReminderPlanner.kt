package `in`.vickyapp.mnemo.domain

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.random.Random

object ReminderPlanner {
    /** Inexact alarms are windowed to 10 minutes: the shortest the OS honours without the exact-alarm permission. */
    const val WINDOW_MS = 10L * 60 * 1000

    private const val HORIZON_DAYS = 400L

    /**
     * The next moment [time] occurs strictly after [now]. Built from a local date and time so
     * a daylight-saving change moves the alarm with the wall clock instead of drifting an hour.
     */
    fun nextOccurrence(now: Instant, zone: ZoneId, time: LocalTime): ZonedDateTime {
        val today = now.atZone(zone).toLocalDate()
        val candidate = ZonedDateTime.of(today, time, zone)
        return if (candidate.toInstant().isAfter(now)) candidate else ZonedDateTime.of(today.plusDays(1), time, zone)
    }

    /** Spec §5: a day that already has an entry dated that day gets no reminder. */
    fun isSkipped(day: LocalDate, datesWithEntries: Set<LocalDate>): Boolean = day in datesWithEntries

    /** The next reminder worth arming: [nextOccurrence], pushed past every day the user already wrote. */
    fun nextReminder(
        now: Instant,
        zone: ZoneId,
        time: LocalTime,
        datesWithEntries: Set<LocalDate>,
    ): ZonedDateTime {
        var candidate = nextOccurrence(now, zone, time)
        var guard = 0L
        while (isSkipped(candidate.toLocalDate(), datesWithEntries) && guard++ < HORIZON_DAYS) {
            candidate = ZonedDateTime.of(candidate.toLocalDate().plusDays(1), time, zone)
        }
        return candidate
    }

    /** A random item from the configured messages, or from the built-in list when there are none. */
    fun pickMessage(messages: List<String>, random: Random = Random.Default): String {
        val pool = messages.filter { it.isNotBlank() }.ifEmpty { ReminderMessages.FALLBACK }
        return pool[random.nextInt(pool.size)]
    }
}
