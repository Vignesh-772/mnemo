package `in`.vickyapp.mnemo.voice

import android.app.Activity
import android.app.Application
import android.content.Context
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.content.edit

/**
 * Silences the beeps Google's speech service plays each time it starts and stops listening. In
 * dictation (below API 33) that is at every pause, so the notification stream it plays them on is
 * muted while a take runs (spec §4.4). The mute is Mnemo's to undo and never outlives the app on
 * screen: it is lifted when the take ends, as soon as the app is paused (some phones freeze
 * background apps at once), and at the next launch after a crash. Main thread only.
 */
internal class BeepMute(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val prefs = context.getSharedPreferences("voice_beep_mute", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val lift = Runnable(::unmute)

    init {
        unmute()
        (context.applicationContext as Application).registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityPaused(activity: Activity) = unmute()
                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
                override fun onActivityStarted(activity: Activity) = Unit
                override fun onActivityResumed(activity: Activity) = Unit
                override fun onActivityStopped(activity: Activity) = Unit
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
                override fun onActivityDestroyed(activity: Activity) = Unit
            },
        )
    }

    /** Returns whether the stream is now muted by us. */
    fun mute(): Boolean {
        main.removeCallbacks(lift)
        if (ours) return true
        // A stream the user muted is not ours to unmute later.
        if (audio.isStreamMute(STREAM)) return false
        // Written before muting, so a crash in between still leaves the note to undo it.
        prefs.edit(commit = true) { putBoolean(KEY_MUTED, true) }
        return runCatching { audio.adjustStreamVolume(STREAM, AudioManager.ADJUST_MUTE, 0) }
            // Muting would have changed Do Not Disturb, which needs a permission Mnemo doesn't ask for.
            .onFailure { prefs.edit(commit = true) { remove(KEY_MUTED) } }
            .isSuccess
    }

    /** Lifts the mute once the service's closing beep has played into it. */
    fun unmuteSoon() {
        main.removeCallbacks(lift)
        main.postDelayed(lift, TAIL_MS)
    }

    private val ours: Boolean get() = prefs.getBoolean(KEY_MUTED, false)

    private fun unmute() {
        main.removeCallbacks(lift)
        if (!ours) return
        runCatching { audio.adjustStreamVolume(STREAM, AudioManager.ADJUST_UNMUTE, 0) }
        prefs.edit(commit = true) { remove(KEY_MUTED) }
    }

    private companion object {
        /** Google's service plays its beeps as notification events (seen on an Android 11 Oppo's logs). */
        const val STREAM = AudioManager.STREAM_NOTIFICATION
        const val KEY_MUTED = "muted"
        const val TAIL_MS = 1_000L
    }
}
