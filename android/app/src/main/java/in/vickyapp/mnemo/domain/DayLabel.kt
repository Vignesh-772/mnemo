package `in`.vickyapp.mnemo.domain

import java.time.LocalDate

/** The sticky-header label of spec §4.2, kept free of strings so the UI can localise it. */
sealed interface DayLabel {
    data object Today : DayLabel
    data object Yesterday : DayLabel

    /** "Thu, 23 Oct"; the year is added for other years so old memories are not ambiguous. */
    data class On(val date: LocalDate, val showYear: Boolean) : DayLabel

    companion object {
        fun of(date: LocalDate, today: LocalDate): DayLabel = when (date) {
            today -> Today
            today.minusDays(1) -> Yesterday
            else -> On(date, showYear = date.year != today.year)
        }
    }
}
