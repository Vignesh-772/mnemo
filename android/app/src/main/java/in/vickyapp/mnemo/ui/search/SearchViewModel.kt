package `in`.vickyapp.mnemo.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.vickyapp.mnemo.AppContainer
import `in`.vickyapp.mnemo.domain.Entry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

sealed interface SearchResults {
    /** Nothing typed and no filter set: show the invitation to search, not the whole diary. */
    data object Idle : SearchResults
    data class Found(val entries: List<Entry>) : SearchResults
}

private data class Params(val query: String, val mood: Int?, val hasAudio: Boolean, val starred: Boolean) {
    val isIdle: Boolean get() = query.isBlank() && mood == null && !hasAudio && !starred
}

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class SearchViewModel(container: AppContainer) : ViewModel() {
    val query = MutableStateFlow("")
    val mood = MutableStateFlow<Int?>(null)
    val hasAudio = MutableStateFlow(false)
    val starred = MutableStateFlow(false)

    val results: StateFlow<SearchResults> = combine(
        // Typing is debounced; toggling a filter is a deliberate tap and should feel instant, so only the text waits.
        query.debounce(200).distinctUntilChanged(), mood, hasAudio, starred,
    ) { q, m, a, s -> Params(q.trim(), m, a, s) }
        .distinctUntilChanged()
        .flatMapLatest { p ->
            if (p.isIdle) flowOf(SearchResults.Idle)
            else container.entries.search(p.query, p.mood, p.hasAudio, p.starred).map { SearchResults.Found(it) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchResults.Idle)

    fun clearAll() {
        query.value = ""
        mood.value = null
        hasAudio.value = false
        starred.value = false
    }
}
