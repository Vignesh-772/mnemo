package `in`.vickyapp.mnemo.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.vickyapp.mnemo.AppContainer
import `in`.vickyapp.mnemo.domain.Entry
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DetailState(val loaded: Boolean = false, val entry: Entry? = null)

class DetailViewModel(private val container: AppContainer, private val entryId: String) : ViewModel() {
    val state: StateFlow<DetailState> = container.entries.observe(entryId)
        .map { DetailState(loaded = true, entry = it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DetailState())

    fun audioFile(fileName: String) = container.audioStore.file(fileName)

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
