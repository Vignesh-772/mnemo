package `in`.vickyapp.mnemo.ui.detail

import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File

/**
 * Plays one recorded clip. State is Compose state so the controls and the scrubber follow it directly.
 * The MediaPlayer is created on first play and released as soon as the screen is left.
 */
@Stable
class ClipPlayer(private val file: File, private val knownDurationMs: Long) {
    var playing by mutableStateOf(false)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var failed by mutableStateOf(!file.isFile)
        private set

    val durationMs: Long get() = player?.duration?.toLong()?.takeIf { it > 0 } ?: knownDurationMs

    private var player: MediaPlayer? = null

    fun toggle() = if (playing) pause() else play()

    fun play() {
        val p = player ?: create() ?: return
        p.start()
        playing = true
    }

    fun pause() {
        player?.takeIf { it.isPlaying }?.pause()
        playing = false
        refresh()
    }

    fun seekTo(ms: Long) {
        val p = player ?: create() ?: return
        p.seekTo(ms.toInt().coerceIn(0, durationMs.toInt()))
        positionMs = ms
    }

    /** Called by a ticker while playing. */
    fun refresh() {
        player?.let { positionMs = it.currentPosition.toLong() }
    }

    fun release() {
        player?.release()
        player = null
        playing = false
    }

    private fun create(): MediaPlayer? = runCatching {
        MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            setDataSource(file.path)
            prepare()
            setOnCompletionListener {
                playing = false
                positionMs = 0
                seekTo(0)
            }
        }.also { player = it }
    }.getOrElse {
        failed = true
        null
    }
}
