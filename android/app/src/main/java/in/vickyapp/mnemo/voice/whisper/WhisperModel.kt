package `in`.vickyapp.mnemo.voice.whisper

import android.app.DownloadManager
import android.content.Context
import androidx.core.content.edit
import androidx.core.net.toUri
import `in`.vickyapp.mnemo.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.security.MessageDigest

/**
 * The speech model Whisper needs (spec §12): downloaded once, on a tap, from a pinned Hugging Face revision and
 * checked against its SHA-256 before it is used. The request carries nothing but the file's address.
 */
class WhisperModel(private val context: Context, private val scope: CoroutineScope) {
    sealed interface State {
        data object Missing : State

        /** [percent] is null while the size is not known yet. */
        data class Downloading(val percent: Int?) : State

        data object Ready : State

        /** The last download failed or did not match its checksum; offering it again is safe. */
        data object Failed : State
    }

    val file: File = File(context.filesDir, "whisper/$FILE_NAME")

    private val prefs = context.getSharedPreferences("whisper_model", Context.MODE_PRIVATE)
    private val downloads get() = context.getSystemService(DownloadManager::class.java)
    private val _state = MutableStateFlow<State>(if (file.isFile && file.length() == SIZE_BYTES) State.Ready else State.Missing)
    val state: StateFlow<State> = _state.asStateFlow()
    private var watcher: Job? = null

    init {
        // A download that was running when the process ended carries on in DownloadManager; pick it up again.
        if (_state.value != State.Ready && prefs.getLong(KEY_DOWNLOAD, -1L) >= 0) watch()
    }

    fun download() {
        if (_state.value == State.Ready || _state.value is State.Downloading) return
        val partial = partialFile()
        partial.delete()
        val request = DownloadManager.Request(URL.toUri())
            .setTitle(context.getString(R.string.whisper_download_title))
            .setDestinationInExternalFilesDir(context, null, partial.name)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
        val id = downloads.enqueue(request)
        prefs.edit { putLong(KEY_DOWNLOAD, id) }
        _state.value = State.Downloading(null)
        watch()
    }

    fun delete() {
        cancelDownload()
        file.delete()
        _state.value = State.Missing
    }

    private fun cancelDownload() {
        watcher?.cancel()
        val id = prefs.getLong(KEY_DOWNLOAD, -1L)
        if (id >= 0) runCatching { downloads.remove(id) }
        prefs.edit { remove(KEY_DOWNLOAD) }
        partialFile().delete()
    }

    /** DownloadManager can only write to shared or app-specific external storage, never to filesDir. */
    private fun partialFile(): File = File(context.getExternalFilesDir(null) ?: context.cacheDir, "$FILE_NAME.part")

    private fun watch() {
        watcher?.cancel()
        watcher = scope.launch(Dispatchers.IO) {
            while (isActive) {
                val id = prefs.getLong(KEY_DOWNLOAD, -1L)
                if (id < 0) return@launch
                val cursor = downloads.query(DownloadManager.Query().setFilterById(id))
                val row = cursor?.use {
                    if (!it.moveToFirst()) {
                        null
                    } else {
                        Triple(
                            it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                            it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),
                            it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)),
                        )
                    }
                }
                when (row?.first) {
                    null, DownloadManager.STATUS_FAILED -> {
                        finishWith(State.Failed, id)
                        return@launch
                    }
                    DownloadManager.STATUS_SUCCESSFUL -> {
                        finishWith(install(), id)
                        return@launch
                    }
                    else -> {
                        val (_, done, total) = row
                        _state.value = State.Downloading(if (total > 0) (done * 100 / total).toInt() else null)
                    }
                }
                delay(POLL_MS)
            }
        }
    }

    private fun finishWith(result: State, id: Long) {
        prefs.edit { remove(KEY_DOWNLOAD) }
        if (result != State.Ready) runCatching { downloads.remove(id) }
        partialFile().delete()
        _state.value = result
    }

    /** Moves a finished download into app-private storage, but only a byte-for-byte match of the pinned file. */
    private fun install(): State {
        val partial = partialFile()
        if (!partial.isFile || partial.length() != SIZE_BYTES || sha256(partial) != SHA256) return State.Failed
        file.parentFile?.mkdirs()
        val staging = File(file.parentFile, "$FILE_NAME.tmp")
        partial.copyTo(staging, overwrite = true)
        if (!staging.renameTo(file)) return State.Failed
        return State.Ready
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val FILE_NAME = "ggml-base-q5_1.bin"
        const val SIZE_BYTES = 59_707_625L
        const val SHA256 = "422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898"

        /** Pinned to one revision of the repo, so the file behind the address cannot change under the checksum. */
        const val URL = "https://huggingface.co/ggerganov/whisper.cpp/resolve/5359861c739e955e79d9a303bcbc70fb988958b1/$FILE_NAME"

        /** For the download prompt: "59.7 MB". */
        const val SIZE_LABEL_MB = "59.7"

        private const val KEY_DOWNLOAD = "download_id"
        private const val POLL_MS = 700L
    }
}
