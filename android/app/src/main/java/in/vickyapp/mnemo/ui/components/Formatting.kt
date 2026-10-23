package `in`.vickyapp.mnemo.ui.components

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import `in`.vickyapp.mnemo.domain.DayLabel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun rememberLocale(): Locale {
    val configuration = LocalConfiguration.current
    return remember(configuration) { configuration.locales[0] ?: Locale.getDefault() }
}

/** Formats a clock time the way the user's phone is set: 21:14 on a 24-hour phone, 9:14 pm on a 12-hour one. */
@Composable
fun rememberTimeFormatter(): (Long) -> String {
    val context = LocalContext.current
    val locale = rememberLocale()
    return remember(locale, context) {
        val formatter = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, if (DateFormat.is24HourFormat(context)) "Hm" else "hm"), locale)
        val format: (Long) -> String = { millis -> formatter.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())) }
        format
    }
}

/** A moment a day or so ahead, weekday first: "Sun 3:08 am". For the end of a 24-hour trial, which a bare time would leave ambiguous. */
@Composable
fun rememberWeekdayTimeFormatter(): (Long) -> String {
    val context = LocalContext.current
    val locale = rememberLocale()
    return remember(locale, context) {
        val formatter = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, if (DateFormat.is24HourFormat(context)) "EEEHm" else "EEEhm"), locale)
        val format: (Long) -> String = { millis -> formatter.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())) }
        format
    }
}

/** "Thu, 23 Oct", or with the year for other years; today and yesterday are named by the caller. */
@Composable
fun rememberDayFormatter(): (DayLabel.On) -> String {
    val locale = rememberLocale()
    return remember(locale) {
        val withYear = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEdMMMy"), locale)
        val withoutYear = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEdMMM"), locale)
        val format: (DayLabel.On) -> String = { label -> (if (label.showYear) withYear else withoutYear).format(label.date) }
        format
    }
}

/** A full date for detail and editor headers: "Thursday, 23 October 2025". */
@Composable
fun rememberLongDateFormatter(): (LocalDate) -> String {
    val locale = rememberLocale()
    return remember(locale) {
        val formatter = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMMy"), locale)
        val format: (LocalDate) -> String = { date -> formatter.format(date) }
        format
    }
}

/** 0:07, 12:45: the clock face of a recording. */
fun formatDuration(millis: Long): String {
    val totalSeconds = (millis / 1000).coerceAtLeast(0)
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}
