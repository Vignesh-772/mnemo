package `in`.vickyapp.mnemo.reminders

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import `in`.vickyapp.mnemo.MainActivity
import `in`.vickyapp.mnemo.R
import java.time.LocalDate

/**
 * Posts the two notifications of spec §5. Neither ever contains diary text: a lock-screen
 * notification is readable by anyone holding the phone, so they only say that something is
 * waiting, and the public version is deliberately blank.
 */
class Notifier(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    fun createChannels() {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_REMINDER, context.getString(R.string.channel_reminder), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = context.getString(R.string.channel_reminder_description)
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ON_THIS_DAY, context.getString(R.string.channel_on_this_day), NotificationManager.IMPORTANCE_LOW).apply {
                description = context.getString(R.string.channel_on_this_day_description)
            },
        )
    }

    /** Whether the OS would show a notification right now (permission granted on Android 13+, channel not blocked). */
    fun canPost(): Boolean {
        val permitted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return permitted && manager.areNotificationsEnabled()
    }

    fun postReminder(day: LocalDate, message: String) {
        post(
            tag = "reminder-$day",
            id = ID_REMINDER,
            notification = build(CHANNEL_REMINDER, context.getString(R.string.notification_reminder_title), message, openEditor = true),
        )
    }

    fun postOnThisDay(day: LocalDate, count: Int) {
        val text = context.resources.getQuantityString(R.plurals.notification_on_this_day_text, count, count)
        post(
            tag = "onthisday-$day",
            id = ID_ON_THIS_DAY,
            notification = build(CHANNEL_ON_THIS_DAY, context.getString(R.string.notification_on_this_day_title), text, openEditor = false),
        )
    }

    /** What is currently showing, for the Debug menu. */
    fun activeTags(): List<String> = manager.activeNotifications.mapNotNull { it.tag }

    private fun post(tag: String, id: Int, notification: Notification) {
        if (!canPost()) return
        manager.notify(tag, id, notification)
    }

    private fun build(channel: String, title: String, text: String, openEditor: Boolean): Notification {
        val open = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            if (openEditor) putExtra(MainActivity.EXTRA_OPEN_EDITOR, true)
        }
        val tap = PendingIntent.getActivity(
            context,
            if (openEditor) REQUEST_OPEN_EDITOR else REQUEST_OPEN_TIMELINE,
            open,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val public = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_mnemo)
            .setContentTitle(context.getString(R.string.app_name))
            .build()
        return NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_mnemo)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(tap)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .build()
    }

    companion object {
        const val CHANNEL_REMINDER = "reminder"
        const val CHANNEL_ON_THIS_DAY = "on_this_day"
        private const val ID_REMINDER = 1001
        private const val ID_ON_THIS_DAY = 1002
        private const val REQUEST_OPEN_EDITOR = 2001
        private const val REQUEST_OPEN_TIMELINE = 2002
    }
}
