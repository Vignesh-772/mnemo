package `in`.vickyapp.mnemo.ui.timeline

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.ads.nativead.NativeAd
import `in`.vickyapp.mnemo.AppContainer
import `in`.vickyapp.mnemo.data.settings.SettingKeys
import `in`.vickyapp.mnemo.domain.DayLabel
import `in`.vickyapp.mnemo.domain.Entry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

data class DayGroup(val date: LocalDate, val label: DayLabel, val entries: List<Entry>)

/** The native ads the Timeline may weave in, and how often (spec M5.6). Empty whenever ads must not show. */
data class TimelineAds(val interval: Int = 0, val ads: List<NativeAd> = emptyList())

data class TimelineState(
    val loaded: Boolean = false,
    val groups: List<DayGroup> = emptyList(),
    val onThisDay: List<Entry> = emptyList(),
    val today: LocalDate = LocalDate.now(),
)

@OptIn(ExperimentalCoroutinesApi::class)
class TimelineViewModel(private val container: AppContainer) : ViewModel() {
    private val entries = container.entries

    val state: StateFlow<TimelineState> = container.today.flatMapLatest { today ->
        combine(entries.observeAll(), entries.observeOnThisDay(today)) { all, memories ->
            TimelineState(
                loaded = true,
                // Entries arrive newest-first, so grouping keeps the days in reverse-chronological order.
                groups = all.groupBy { it.entryDate }.map { (date, items) -> DayGroup(date, DayLabel.of(date, today), items) },
                onThisDay = memories,
                today = today,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TimelineState())

    val ads: StateFlow<TimelineAds> = combine(
        container.ads.shouldShowAds,
        container.ads.nativeAds,
        container.config.map { it.adsFeedInterval }.distinctUntilChanged(),
    ) { show, ads, interval -> if (show) TimelineAds(interval, ads) else TimelineAds() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TimelineAds())

    /** The one-time "Tap to speak your first memory" hint, shown once onboarding is over (spec §4.1). */
    val showSpeakCoachMark: StateFlow<Boolean> = container.settings.settings
        .map { it.onboardingCompleted && !it.coachSpeakShown }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun coachMarkShown() {
        viewModelScope.launch { container.settings.set(SettingKeys.CoachSpeakShown, true) }
    }

    /** Reads the stored state rather than trusting the caller's copy, which a long-lived gesture callback may hold stale. */
    fun toggleStar(entry: Entry) {
        viewModelScope.launch {
            val current = entries.get(entry.id) ?: return@launch
            entries.setStarred(current.id, !current.starred)
        }
    }

    fun delete(entry: Entry) {
        viewModelScope.launch { entries.delete(entry.id) }
    }
}
