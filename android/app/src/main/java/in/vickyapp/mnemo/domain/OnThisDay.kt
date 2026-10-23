package `in`.vickyapp.mnemo.domain

import java.time.LocalDate

object OnThisDay {
    /** The morning notification fires at 09:00 local time (spec §5). */
    const val NOTIFY_HOUR = 9

    /** Same month and day, an earlier year. A 29 Feb memory therefore only returns on 29 Feb. */
    fun matches(entryDate: LocalDate, today: LocalDate): Boolean =
        entryDate.monthValue == today.monthValue &&
            entryDate.dayOfMonth == today.dayOfMonth &&
            entryDate.year < today.year

    fun select(entries: List<Entry>, today: LocalDate): List<Entry> =
        entries.filter { matches(it.entryDate, today) }
            .sortedWith(compareByDescending<Entry> { it.entryDate }.thenByDescending { it.createdAt })

    /** `MM-dd`, the key the database filters on before [matches] has the last word. */
    fun monthDay(date: LocalDate): String = "%02d-%02d".format(date.monthValue, date.dayOfMonth)

    fun shouldNotify(enabled: Boolean, matchCount: Int): Boolean = enabled && matchCount > 0
}
