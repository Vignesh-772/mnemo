package `in`.vickyapp.mnemo.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.vickyapp.mnemo.R
import `in`.vickyapp.mnemo.domain.Entry
import `in`.vickyapp.mnemo.domain.EntryPreview
import `in`.vickyapp.mnemo.domain.Mood
import `in`.vickyapp.mnemo.domain.Place
import `in`.vickyapp.mnemo.ui.theme.cardSurfaceColor

/** What the long-press menu and the swipe gestures can do to an entry (spec §4.2). */
class EntryActions(val onToggleStar: () -> Unit, val onDelete: () -> Unit)

/** A place for display: the geocoded name, or plain coordinates when the geocoder had nothing. */
fun Place.displayLabel(): String = label ?: "%.2f, %.2f".format(lat, lng)

@Composable
fun PlaceChip(place: Place, modifier: Modifier = Modifier) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painterResource(R.drawable.ic_location_on),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(4.dp))
            Text(
                place.displayLabel(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * The card of spec §4.2: time, title (or first line), a two-line excerpt, mood, place chip, mic
 * and star. Emoji and glyphs are hidden from screen readers; the mood is spoken as "Mood: good".
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EntryCard(
    entry: Entry,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    dateText: String? = null,
    actions: EntryActions? = null,
) {
    val formatTime = rememberTimeFormatter()
    val preview = EntryPreview.of(entry.title, entry.body)
    val voiceNote = stringResource(R.string.voice_note)
    val title = preview.title.ifEmpty { if (entry.audio.isNotEmpty() && preview.excerpt.isEmpty()) voiceNote else "" }
    var menuOpen by remember { mutableStateOf(false) }
    val starLabel = stringResource(if (entry.starred) R.string.action_unstar else R.string.action_star)
    val deleteLabel = stringResource(R.string.action_delete)

    Box(modifier) {
        OutlinedCard(
            colors = CardDefaults.outlinedCardColors(containerColor = cardSurfaceColor()),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
            Column(
                modifier = Modifier
                    .combinedClickable(
                        onClick = onClick,
                        onLongClick = actions?.let { { menuOpen = true } },
                        onLongClickLabel = actions?.let { stringResource(R.string.entry_more_actions) },
                    )
                    .semantics(mergeDescendants = true) {
                        if (actions != null) {
                            customActions = listOf(
                                CustomAccessibilityAction(starLabel) { actions.onToggleStar(); true },
                                CustomAccessibilityAction(deleteLabel) { actions.onDelete(); true },
                            )
                        }
                    }
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = listOfNotNull(dateText, formatTime(entry.createdAt)).joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (entry.audio.isNotEmpty()) {
                        Icon(
                            painterResource(R.drawable.ic_mic),
                            contentDescription = stringResource(R.string.entry_has_audio),
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    if (entry.starred) {
                        Icon(
                            painterResource(R.drawable.ic_star_filled),
                            contentDescription = stringResource(R.string.entry_starred),
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.secondary,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Mood.fromValue(entry.mood)?.let { MoodEmoji(it) }
                }
                if (title.isNotEmpty()) {
                    Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (preview.excerpt.isNotEmpty()) {
                    Text(
                        preview.excerpt,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                entry.location?.let { PlaceChip(it) }
            }
        }
        if (actions != null) {
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text(starLabel) },
                    leadingIcon = {
                        Icon(
                            painterResource(if (entry.starred) R.drawable.ic_star_filled else R.drawable.ic_star),
                            contentDescription = null,
                        )
                    },
                    onClick = { menuOpen = false; actions.onToggleStar() },
                )
                DropdownMenuItem(
                    text = { Text(deleteLabel) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_delete), contentDescription = null) },
                    onClick = { menuOpen = false; actions.onDelete() },
                )
            }
        }
    }
}

/** A read-only `#tag` pill, as shown on the detail screen. */
@Composable
fun TagChip(tag: String, modifier: Modifier = Modifier) {
    Surface(
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier,
    ) {
        Text(
            "#$tag",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}
