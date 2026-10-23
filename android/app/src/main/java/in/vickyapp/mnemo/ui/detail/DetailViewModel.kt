package `in`.vickyapp.mnemo.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.vickyapp.mnemo.AppContainer
import `in`.vickyapp.mnemo.domain.Entry
import `in`.vickyapp.mnemo.backup.BackupError
import `in`.vickyapp.mnemo.domain.AudioClip
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DetailState(val loaded: Boolean = false, val entry: Entry? = null)

/** A recording that came with a restore and is being (or failed to be) downloaded (spec M6: audio is restored lazily). */
sealed interface ClipDownload {
    data object Busy : ClipDownload
    data class Failed(val error: BackupError) : ClipDownload
}

class DetailViewModel(private val container: AppContainer, private val entryId: String) : ViewModel() {
    val state: StateFlow<DetailState> = container.entries.observe(entryId)
        .map { DetailState(loaded = true, entry = it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailState())

    fun audioFile(fileName: String) = container.audioStore.file(fileName)

    /** Whether a missing recording can be fetched: a backup key is set and Drive is connected. */
    val canDownloadAudio: StateFlow<Boolean> = combine(container.backup.vault, container.settings.settings.map { it.backupConnected }) { vault, connected ->
        vault != null && connected
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Bumped when a recording arrives, so its player is made again. */
    val audioVersion: StateFlow<Int> = container.backup.audioVersion

    private val _downloads = MutableStateFlow<Map<String, ClipDownload>>(emptyMap())
    val downloads: StateFlow<Map<String, ClipDownload>> = _downloads.asStateFlow()

    fun downloadClip(clip: AudioClip) {
        if (_downloads.value[clip.id] == ClipDownload.Busy) return
        _downloads.update { it + (clip.id to ClipDownload.Busy) }
        viewModelScope.launch {
            try {
                container.backup.fetchAudio(clip)
                _downloads.update { it - clip.id }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _downloads.update { it + (clip.id to ClipDownload.Failed(e as? BackupError ?: BackupError.Network)) }
            }
        }
    }

    fun toggleStar() {
        val entry = state.value.entry ?: return
        viewModelScope.launch { container.entries.setStarred(entry.id, !entry.starred) }
    }

    fun delete(onDone: () -> Unit) {
        viewModelScope.launch {
            container.entries.delete(entryId)
            onDone()
        }
    }
}
