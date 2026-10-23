package `in`.vickyapp.mnemo.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import `in`.vickyapp.mnemo.R
import `in`.vickyapp.mnemo.domain.Entry
import `in`.vickyapp.mnemo.domain.Mood
import `in`.vickyapp.mnemo.ui.components.EntryCard
import `in`.vickyapp.mnemo.ui.components.moodColor
import `in`.vickyapp.mnemo.ui.components.rememberLocale
import android.text.format.DateFormat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.WeekFields

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarScreen(
    viewModel: CalendarViewModel,
    onOpenEntry: (String) -> Unit,
    onWriteForDay: (LocalDate) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val locale = rememberLocale()
    val firstDayOfWeek = remember(locale) { WeekFields.of(locale).firstDayOfWeek }
    val monthTitle = remember(locale) {
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "MMMMy"), locale)
    }
    val dayTitle = remember(locale) {
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale)
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(title = { Text(stringResource(R.string.nav_calendar), style = MaterialTheme.typography.titleLarge) })
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState()),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = viewModel::previousMonth) {
                    Icon(painterResource(R.drawable.ic_chevron_left), contentDescription = stringResource(R.string.calendar_previous_month))
                }
                Text(
                    monthTitle.format(state.month),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                IconButton(onClick = viewModel::nextMonth, enabled = state.canGoForward) {
                    Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = stringResource(R.string.calendar_next_month))
                }
            }

            WeekdayHeader(firstDayOfWeek, locale)
            MonthGrid(state, firstDayOfWeek, onSelect = viewModel::select)

            val selected = state.selected
            if (selected != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        dayTitle.format(selected),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f).semantics { heading() },
                    )
                    TextButton(onClick = { onWriteForDay(selected) }) { Text(stringResource(R.string.calendar_write_for_day)) }
                }
                val entries = state.entriesByDay[selected].orEmpty()
                if (entries.isEmpty()) {
                    Text(
                        stringResource(R.string.calendar_no_entries),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                } else {
                    Column(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        entries.forEach { entry -> EntryCard(entry, onClick = { onOpenEntry(entry.id) }) }
                    }
                }
            }
            Spacer(Modifier.padding(bottom = 24.dp))
        }
    }
}

@Composable
private fun WeekdayHeader(first: DayOfWeek, locale: java.util.Locale) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        for (i in 0 until 7) {
            Text(
                first.plus(i.toLong()).getDisplayName(TextStyle.NARROW, locale),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).padding(vertical = 8.dp).clearSemantics(),
            )
        }
    }
}

private fun Modifier.clearSemantics(): Modifier = semantics(mergeDescendants = false) { }

@Composable
private fun MonthGrid(state: CalendarState, firstDayOfWeek: DayOfWeek, onSelect: (LocalDate) -> Unit) {
    val first = state.month.atDay(1)
    val leading = (first.dayOfWeek.value - firstDayOfWeek.value + 7) % 7
    val days = state.month.lengthOfMonth()
    val rows = (leading + days + 6) / 7

    Column(Modifier.padding(horizontal = 8.dp)) {
        for (row in 0 until rows) {
            Row(Modifier.fillMaxWidth()) {
                for (col in 0 until 7) {
                    val dayNumber = row * 7 + col - leading + 1
                    if (dayNumber in 1..days) {
                        val date = state.month.atDay(dayNumber)
                        DayCell(
                            date = date,
                            entries = state.entriesByDay[date].orEmpty(),
                            isToday = date == state.today,
                            isSelected = date == state.selected,
                            enabled = date <= state.today,
                            onClick = { onSelect(date) },
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Box(Modifier.weight(1f).heightIn(min = 52.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun DayCell(
    date: LocalDate,
    entries: List<Entry>,
    isToday: Boolean,
    isSelected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val average = Mood.average(entries.map { it.mood })
    val dotColor = if (entries.isEmpty()) null else moodColor(average?.value) ?: colors.onSurfaceVariant
    val description = buildString {
        append(date.dayOfMonth)
        if (entries.isNotEmpty()) append(", ").append(pluralStringResource(R.plurals.calendar_memories, entries.size, entries.size))
    }
    Column(
        modifier = modifier
            .heightIn(min = 52.dp)
            .padding(2.dp)
            .clip(CircleShape)
            .then(if (isSelected) Modifier.background(colors.primaryContainer) else Modifier)
            .then(if (isToday) Modifier.border(1.5.dp, colors.primary, CircleShape) else Modifier)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = description
                this.selected = isSelected
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            date.dayOfMonth.toString(),
            style = MaterialTheme.typography.bodyMedium,
            color = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.38f),
        )
        Box(
            Modifier
                .padding(top = 2.dp)
                .size(6.dp)
                .background(dotColor ?: androidx.compose.ui.graphics.Color.Transparent, CircleShape),
        )
    }
}

/** Month length helper kept here so the grid maths reads in one place. */
@Suppress("unused")
private fun YearMonth.weeksFor(first: DayOfWeek): Int = (((atDay(1).dayOfWeek.value - first.value + 7) % 7) + lengthOfMonth() + 6) / 7
