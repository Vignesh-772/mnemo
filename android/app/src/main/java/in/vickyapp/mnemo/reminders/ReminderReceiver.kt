package `in`.vickyapp.mnemo.reminders

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import `in`.vickyapp.mnemo.MnemoApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * One receiver for both alarms and for the events that wipe or skew them: reboot, an app update,
 * a clock change and a time-zone change (spec §5). Work runs under goAsync so the process
 * survives long enough to open the database.
 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val container = (context.applicationContext as MnemoApp).container
        val pending = goAsync()
        container.applicationScope.launch(Dispatchers.IO) {
            try {
                val plannedFor = Instant.ofEpochMilli(intent.getLongExtra(EXTRA_PLANNED_FOR, 0L))
                when (intent.action) {
                    ReminderScheduler.Kind.Reminder.action -> container.reminders.onReminderFired(plannedFor)
                    ReminderScheduler.Kind.OnThisDay.action -> container.reminders.onOnThisDayFired(plannedFor)
                    Intent.ACTION_BOOT_COMPLETED,
                    Intent.ACTION_TIME_CHANGED,
                    Intent.ACTION_TIMEZONE_CHANGED,
                    Intent.ACTION_MY_PACKAGE_REPLACED,
                    -> container.reminders.rescheduleAll()
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val EXTRA_PLANNED_FOR = "planned_for"
    }
}
