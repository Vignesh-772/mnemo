package `in`.vickyapp.mnemo.reminders

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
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

    /** Version 1 had one channel per notification; sounds now live in per-sound channels (spec M5.5). */
    fun removeLegacyChannels() {
        manager.deleteNotificationChannel(LEGACY_CHANNEL_REMINDER)
        manager.deleteNotificationChannel(LEGACY_CHANNEL_ON_THIS_DAY)
    }

    /**
     * The channel that plays [soundId], created the first time it is needed. A channel's sound is fixed once it
     * exists (only the person can change it, in system settings), which is why every sound has a channel of its
     * own instead of one channel being edited.
     */
    private fun channelFor(soundId: String): String {
        val id = channelId(soundId)
        if (manager.getNotificationChannel(id) != null) return id
        val channel = NotificationChannel(
            id,
            context.getString(R.string.channel_reminders_named, context.getString(SoundFiles.nameRes(soundId))),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.channel_reminders_description)
            SoundFiles.rawRes(soundId)?.let { res ->
                val uri = "${ContentResolver.SCHEME_ANDROID_RESOURCE}://${context.packageName}/$res".toUri()
                val attributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                setSound(uri, attributes)
            }
        }
        manager.createNotificationChannel(channel)
        return id
    }

    /** Whether the OS would show a notification right now (permission granted on Android 13+, channel not blocked). */
    fun canPost(): Boolean {
        val permitted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return permitted && manager.areNotificationsEnabled()
    }

    fun postReminder(day: LocalDate, message: String, soundId: String) {
        if (!canPost()) return
        post(
            tag = "reminder-$day",
            id = ID_REMINDER,
            notification = build(channelFor(soundId), context.getString(R.string.notification_reminder_title), message, openEditor = true),
        )
    }

    fun postOnThisDay(day: LocalDate, count: Int, soundId: String) {
        if (!canPost()) return
        val text = context.resources.getQuantityString(R.plurals.notification_on_this_day_text, count, count)
        post(
            tag = "onthisday-$day",
            id = ID_ON_THIS_DAY,
            notification = build(channelFor(soundId), context.getString(R.string.notification_on_this_day_title), text, openEditor = false),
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
        /** `reminders_chime`, `reminders_harp`, ... (spec M5.5). */
        fun channelId(soundId: String) = "reminders_$soundId"

        private const val LEGACY_CHANNEL_REMINDER = "reminder"
        private const val LEGACY_CHANNEL_ON_THIS_DAY = "on_this_day"
        private const val ID_REMINDER = 1001
        private const val ID_ON_THIS_DAY = 1002
        private const val REQUEST_OPEN_EDITOR = 2001
        private const val REQUEST_OPEN_TIMELINE = 2002
    }
}
