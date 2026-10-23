package `in`.vickyapp.mnemo.ui.timeline

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import `in`.vickyapp.mnemo.R
import `in`.vickyapp.mnemo.ui.components.mnemoTopBarColors
import `in`.vickyapp.mnemo.domain.DayLabel
import `in`.vickyapp.mnemo.domain.Entry
import `in`.vickyapp.mnemo.domain.EntryPreview
import `in`.vickyapp.mnemo.ui.components.EntryActions
import `in`.vickyapp.mnemo.ui.components.EntryCard
import `in`.vickyapp.mnemo.ui.components.rememberDayFormatter

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun TimelineScreen(
    viewModel: TimelineViewModel,
    onWrite: () -> Unit,
    onSpeak: () -> Unit,
    onOpenEntry: (String) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val showCoachMark by viewModel.showSpeakCoachMark.collectAsStateWithLifecycle()
    var pendingDelete by remember { mutableStateOf<Entry?>(null) }
    val formatDay = rememberDayFormatter()

    Scaffold(
        // The root scaffold already pads for the navigation bar.
        contentWindowInsets = WindowInsets(0),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                colors = mnemoTopBarColors(),
                title = { Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge) },
            )
        },
        floatingActionButton = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SpeakFab(onSpeak, showCoachMark, viewModel::coachMarkShown)
                val writeLabel = stringResource(R.string.timeline_write)
                ExtendedFloatingActionButton(
                    onClick = onWrite,
                    // An explicit name: without it the button reaches screen readers as an unlabelled "button".
                    modifier = Modifier.semantics { contentDescription = writeLabel },
                    icon = { Icon(painterResource(R.drawable.ic_edit_note), contentDescription = null) },
                    text = { Text(stringResource(R.string.timeline_write)) },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                )
            }
        },
    ) { padding ->
        when {
            !state.loaded -> Box(Modifier.fillMaxSize().padding(padding))
            state.groups.isEmpty() -> EmptyTimeline(Modifier.padding(padding), onWrite)
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (state.onThisDay.isNotEmpty()) {
                    item(key = "on-this-day") {
                        OnThisDayCard(
                            memories = state.onThisDay,
                            thisYear = state.today.year,
                            onOpen = onOpenEntry,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                        )
                    }
                }
                state.groups.forEach { group ->
                    stickyHeader(key = "header-${group.date}") {
                        DayHeader(
                            text = when (val label = group.label) {
                                DayLabel.Today -> stringResource(R.string.day_today)
                                DayLabel.Yesterday -> stringResource(R.string.day_yesterday)
                                is DayLabel.On -> formatDay(label)
                            },
                        )
                    }
                    items(group.entries, key = { it.id }) { entry ->
                        SwipeableEntry(
                            entry = entry,
                            onClick = { onOpenEntry(entry.id) },
                            onToggleStar = { viewModel.toggleStar(entry) },
                            onRequestDelete = { pendingDelete = entry },
                            modifier = Modifier.padding(horizontal = 20.dp),
                        )
                    }
                }
                // Room for the two buttons, so the last card is never hidden behind them.
                item { Spacer(Modifier.height(168.dp)) }
            }
        }
    }

    pendingDelete?.let { entry ->
        DeleteEntryDialog(
            onConfirm = {
                viewModel.delete(entry)
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null },
        )
    }
}

@Composable
private fun DayHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .semantics { heading() },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpeakFab(onSpeak: () -> Unit, showCoachMark: Boolean, onCoachMarkShown: () -> Unit) {
    val tooltip = rememberTooltipState(isPersistent = true)
    // Marking the hint as shown flips `showCoachMark` back to false. Keying the tooltip on that flag
    // would cancel it the instant it appeared, so the request is latched in local state first.
    var requested by remember { mutableStateOf(false) }
    LaunchedEffect(showCoachMark) {
        if (showCoachMark && !requested) {
            requested = true
            // Marked first: the hint is a one-time nudge even if the user leaves before dismissing it.
            onCoachMarkShown()
        }
    }
    LaunchedEffect(requested) { if (requested) tooltip.show() }
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(stringResource(R.string.coach_speak)) } },
        state = tooltip,
    ) {
        SmallFloatingActionButton(
            onClick = onSpeak,
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ) {
            Icon(painterResource(R.drawable.ic_mic), contentDescription = stringResource(R.string.timeline_speak))
        }
    }
}

@Composable
private fun EmptyTimeline(modifier: Modifier, onWrite: () -> Unit) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .clickable(onClick = onWrite)
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painterResource(R.drawable.ic_menu_book),
            contentDescription = null,
            modifier = Modifier.size(72.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.timeline_empty),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun OnThisDayCard(memories: List<Entry>, thisYear: Int, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.ic_history), contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.on_this_day),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() },
                )
            }
            memories.take(3).forEach { entry ->
                val years = thisYear - entry.entryDate.year
                val preview = EntryPreview.of(entry.title, entry.body)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpen(entry.id) }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(
                        pluralStringResource(R.plurals.on_this_day_years_ago, years, years),
                        style = MaterialTheme.typography.labelMedium,
                    )
                    val line = preview.title.ifEmpty { stringResource(R.string.voice_note) }
                    Text(line, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/**
 * A card that can be swiped right to star and left to delete (spec §4.2). Either swipe is only a shortcut: the
 * action fires once when the finger lifts past the threshold, and the card always springs back, because delete
 * asks first. Written by hand rather than with SwipeToDismissBox, whose veto callback can fire repeatedly for one
 * gesture and so cannot drive an action that toggles.
 */
@Composable
private fun SwipeableEntry(
    entry: Entry,
    onClick: () -> Unit,
    onToggleStar: () -> Unit,
    onRequestDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var width by remember { mutableIntStateOf(0) }
    val latestToggleStar by rememberUpdatedState(onToggleStar)
    val latestRequestDelete by rememberUpdatedState(onRequestDelete)

    Box(modifier.onSizeChanged { width = it.width }) {
        val toStar = offset.value > 0f
        val toDelete = offset.value < 0f
        if (toStar || toDelete) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        if (toStar) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer,
                        MaterialTheme.shapes.medium,
                    )
                    .padding(horizontal = 24.dp),
                contentAlignment = if (toStar) Alignment.CenterStart else Alignment.CenterEnd,
            ) {
                Icon(
                    painterResource(if (toStar) R.drawable.ic_star_filled else R.drawable.ic_delete),
                    contentDescription = null,
                    tint = if (toStar) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
        Box(
            Modifier
                .offset { IntOffset(offset.value.roundToInt(), 0) }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            val travelled = offset.value
                            val threshold = width * SWIPE_THRESHOLD
                            scope.launch {
                                when {
                                    travelled > threshold -> latestToggleStar()
                                    travelled < -threshold -> latestRequestDelete()
                                }
                                offset.animateTo(0f)
                            }
                        },
                        onDragCancel = { scope.launch { offset.animateTo(0f) } },
                    ) { change, dragAmount ->
                        change.consume()
                        scope.launch { offset.snapTo(offset.value + dragAmount) }
                    }
                },
        ) {
            EntryCard(entry, onClick, actions = EntryActions(onToggleStar, onRequestDelete))
        }
    }
}

/** How far, as a share of the card's width, a swipe must travel before lifting the finger counts. */
private const val SWIPE_THRESHOLD = 0.3f

@Composable
fun DeleteEntryDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.delete_entry_title)) },
        text = { Text(stringResource(R.string.delete_entry_message)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
