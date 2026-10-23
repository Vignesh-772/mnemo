package `in`.vickyapp.mnemo.ui.calendar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.vickyapp.mnemo.AppContainer
import `in`.vickyapp.mnemo.domain.Entry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.time.LocalDate
import java.time.YearMonth

data class CalendarState(
    val month: YearMonth,
    val today: LocalDate,
    val selected: LocalDate?,
    val entriesByDay: Map<LocalDate, List<Entry>> = emptyMap(),
) {
    /** A memory cannot belong to a future day, so there is nothing to browse beyond this month. */
    val canGoForward: Boolean get() = month < YearMonth.from(today)
}

@OptIn(ExperimentalCoroutinesApi::class)
class CalendarViewModel(private val container: AppContainer) : ViewModel() {
    private val month = MutableStateFlow(YearMonth.from(container.today.value))
    private val selected = MutableStateFlow<LocalDate?>(container.today.value)

    val state: StateFlow<CalendarState> = combine(
        month,
        selected,
        container.today,
        month.flatMapLatest { container.entries.observeBetween(it.atDay(1), it.atEndOfMonth()) },
    ) { m, sel, today, entries ->
        CalendarState(m, today, sel, entries.groupBy { it.entryDate })
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        CalendarState(month.value, container.today.value, selected.value),
    )

    fun previousMonth() = month.update { it.minusMonths(1) }

    fun nextMonth() = month.update { if (it < YearMonth.from(container.today.value)) it.plusMonths(1) else it }

    fun select(date: LocalDate) {
        selected.value = date
    }

    fun goToToday() {
        month.value = YearMonth.from(container.today.value)
        selected.value = container.today.value
    }
}
