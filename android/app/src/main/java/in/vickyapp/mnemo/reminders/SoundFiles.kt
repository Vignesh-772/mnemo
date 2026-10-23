package `in`.vickyapp.mnemo.reminders

import android.content.Context
import android.media.MediaPlayer
import androidx.annotation.RawRes
import androidx.annotation.StringRes
import `in`.vickyapp.mnemo.R

/**
 * The notification sounds (spec M5.5): `shared-assets/sounds/<id>.wav`, copied to `res/raw` by the build. Naming
 * `R.raw.*` here, rather than building URIs from strings, keeps resource shrinking from dropping the files.
 */
object SoundFiles {
    @RawRes
    fun rawRes(soundId: String): Int? = when (soundId) {
        "chime" -> R.raw.chime
        "bell" -> R.raw.bell
        "harp" -> R.raw.harp
        "marimba" -> R.raw.marimba
        "wind" -> R.raw.wind
        "piano" -> R.raw.piano
        "drop" -> R.raw.drop
        else -> null
    }

    @StringRes
    fun nameRes(soundId: String): Int = when (soundId) {
        "bell" -> R.string.sound_bell
        "harp" -> R.string.sound_harp
        "marimba" -> R.string.sound_marimba
        "wind" -> R.string.sound_wind
        "piano" -> R.string.sound_piano
        "drop" -> R.string.sound_drop
        else -> R.string.sound_chime
    }
}

/** Plays one sound at a time, for the picker and the preview. */
class SoundPlayer(private val context: Context) {
    private var player: MediaPlayer? = null

    fun play(soundId: String) {
        release()
        val res = SoundFiles.rawRes(soundId) ?: return
        player = MediaPlayer.create(context, res)?.apply {
            setOnCompletionListener {
                it.release()
                if (player === it) player = null
            }
            start()
        }
    }

    fun release() {
        player?.release()
        player = null
    }
}
