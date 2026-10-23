package `in`.vickyapp.mnemo.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import `in`.vickyapp.mnemo.R
import `in`.vickyapp.mnemo.domain.Mood
import `in`.vickyapp.mnemo.ui.theme.MnemoTheme

@get:StringRes
val Mood.labelRes: Int
    get() = when (this) {
        Mood.Great -> R.string.mood_great
        Mood.Good -> R.string.mood_good
        Mood.Okay -> R.string.mood_okay
        Mood.Low -> R.string.mood_low
        Mood.Bad -> R.string.mood_bad
    }

@Composable
fun moodColor(mood: Int?): Color? = mood?.let { MnemoTheme.extras.moodColors[it] }

/** The mood as emoji for sighted users and as "Mood: good" for screen readers (spec §7). */
@Composable
fun MoodEmoji(mood: Mood, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.mood_description, stringResource(mood.labelRes))
    Text(
        text = mood.emoji,
        style = MaterialTheme.typography.titleMedium,
        modifier = modifier.clearAndSetSemantics { contentDescription = description },
    )
}

/** Five tappable emoji. Tapping the chosen one again clears the mood. */
@Composable
fun MoodRow(selected: Int?, onSelect: (Int?) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .selectableGroup(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Ordered bad to great, left to right, so "better" reads as "further along".
        Mood.entries.reversed().forEach { mood ->
            val isSelected = selected == mood.value
            val label = stringResource(R.string.mood_description, stringResource(mood.labelRes))
            val color = moodColor(mood.value) ?: MaterialTheme.colorScheme.primary
            Surface(
                shape = CircleShape,
                color = if (isSelected) color.copy(alpha = 0.22f) else Color.Transparent,
                border = if (isSelected) BorderStroke(2.dp, color) else BorderStroke(1.dp, MnemoTheme.extras.outline),
                modifier = Modifier
                    .size(52.dp)
                    .selectable(
                        selected = isSelected,
                        role = Role.RadioButton,
                        onClick = { onSelect(if (isSelected) null else mood.value) },
                    )
                    .semantics { contentDescription = label },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(mood.emoji, style = MaterialTheme.typography.titleLarge, modifier = Modifier.clearAndSetSemantics { })
                }
            }
        }
    }
}
