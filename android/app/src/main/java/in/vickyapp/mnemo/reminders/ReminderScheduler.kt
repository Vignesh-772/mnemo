package `in`.vickyapp.mnemo.reminders

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import `in`.vickyapp.mnemo.data.EntryRepository
import `in`.vickyapp.mnemo.data.settings.SettingsRepository
import `in`.vickyapp.mnemo.domain.OnThisDay
import `in`.vickyapp.mnemo.domain.RemoteValues
import `in`.vickyapp.mnemo.domain.ReminderPlanner
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Daily reminder and "On this day" on AlarmManager (spec §5). Alarms are inexact `setWindow`
 * alarms, so the app needs no exact-alarm permission. Each firing checks the database, posts or
 * skips, then arms the next one; boot, time and zone changes re-arm everything.
 */
class ReminderScheduler(
    private val context: Context,
    private val settings: SettingsRepository,
    private val entries: EntryRepository,
    private val config: StateFlow<RemoteValues>,
    private val notifier: Notifier,
    private val clock: Clock,
    /** The reminder sound to use right now, after the Pro and theme rules (spec M5.5). */
    private val soundId: suspend () -> String,
) {
    private val alarms = context.getSystemService(AlarmManager::class.java)

    enum class Kind(val action: String, val requestCode: Int) {
        Reminder("in.vickyapp.mnemo.action.REMINDER", 3001),
        OnThisDay("in.vickyapp.mnemo.action.ON_THIS_DAY", 3002),
    }

    /** Aligns both alarms with the current settings and entries. Safe to call as often as needed. */
    suspend fun rescheduleAll() {
        scheduleReminder()
        scheduleOnThisDay()
    }

    suspend fun scheduleReminder(notBefore: Instant = clock.instant()) {
        val s = settings.settings.first()
        if (!s.reminderEnabled) {
            cancel(Kind.Reminder)
            return
        }
        val zone = ZoneId.systemDefault()
        val from = maxOf(notBefore, clock.instant())
        val dates = entries.datesWithEntriesFrom(from.atZone(zone).toLocalDate())
        val next = ReminderPlanner.nextReminder(from, zone, s.reminderTime, dates)
        arm(Kind.Reminder, next.toInstant())
    }

    suspend fun scheduleOnThisDay(notBefore: Instant = clock.instant()) {
        val s = settings.settings.first()
        if (!s.onThisDayEnabled) {
            cancel(Kind.OnThisDay)
            return
        }
        val from = maxOf(notBefore, clock.instant())
        val next = ReminderPlanner.nextOccurrence(from, ZoneId.systemDefault(), LocalTime.of(OnThisDay.NOTIFY_HOUR, 0))
        arm(Kind.OnThisDay, next.toInstant())
    }

    /** The reminder alarm went off. [plannedFor] guards against an alarm that fires slightly early. */
    suspend fun onReminderFired(plannedFor: Instant) {
        val s = settings.settings.first()
        if (s.reminderEnabled) {
            val today = LocalDate.now(clock)
            // The database is the truth at fire time: the user may have written since the alarm was armed.
            if (!ReminderPlanner.isSkipped(today, entries.datesWithEntriesFrom(today))) {
                notifier.postReminder(today, ReminderPlanner.pickMessage(config.value.reminderMessages), soundId())
            }
        }
        scheduleReminder(notBefore = plannedFor.plusSeconds(1))
    }

    suspend fun onOnThisDayFired(plannedFor: Instant) {
        val s = settings.settings.first()
        val today = LocalDate.now(clock)
        val matches = if (s.onThisDayEnabled) entries.onThisDay(today) else emptyList()
        if (OnThisDay.shouldNotify(s.onThisDayEnabled, matches.size)) notifier.postOnThisDay(today, matches.size, soundId())
        scheduleOnThisDay(notBefore = plannedFor.plusSeconds(1))
    }

    /** Whether an alarm of this kind is currently registered with the system (for the Debug menu). */
    fun isArmed(kind: Kind): Boolean = pendingIntent(kind, 0L, PendingIntent.FLAG_NO_CREATE) != null

    private fun arm(kind: Kind, at: Instant) {
        val operation = pendingIntent(kind, at.toEpochMilli(), PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        // setWindow with ReminderPlanner.WINDOW_MS: inexact, battery friendly, no special permission.
        alarms.setWindow(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), ReminderPlanner.WINDOW_MS, operation)
    }

    private fun cancel(kind: Kind) {
        pendingIntent(kind, 0L, PendingIntent.FLAG_NO_CREATE)?.let {
            alarms.cancel(it)
            it.cancel()
        }
    }

    private fun pendingIntent(kind: Kind, plannedForMs: Long, flag: Int): PendingIntent? {
        val intent = Intent(context, ReminderReceiver::class.java)
            .setAction(kind.action)
            .putExtra(ReminderReceiver.EXTRA_PLANNED_FOR, plannedForMs)
        return PendingIntent.getBroadcast(context, kind.requestCode, intent, flag or PendingIntent.FLAG_IMMUTABLE)
    }
}
