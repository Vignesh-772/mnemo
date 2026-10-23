package `in`.vickyapp.mnemo.ui.search

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import `in`.vickyapp.mnemo.R
import `in`.vickyapp.mnemo.ui.components.mnemoTopBarColors
import `in`.vickyapp.mnemo.domain.DayLabel
import `in`.vickyapp.mnemo.domain.Mood
import `in`.vickyapp.mnemo.ui.components.EntryCard
import `in`.vickyapp.mnemo.ui.components.labelRes
import `in`.vickyapp.mnemo.ui.components.rememberDayFormatter
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun SearchScreen(viewModel: SearchViewModel, onOpenEntry: (String) -> Unit) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val mood by viewModel.mood.collectAsStateWithLifecycle()
    val hasAudio by viewModel.hasAudio.collectAsStateWithLifecycle()
    val starred by viewModel.starred.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    val formatDay = rememberDayFormatter()

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(colors = mnemoTopBarColors(), title = { Text(stringResource(R.string.nav_search), style = MaterialTheme.typography.titleLarge) })
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = query,
                onValueChange = { viewModel.query.value = it },
                singleLine = true,
                placeholder = { Text(stringResource(R.string.search_hint)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { viewModel.query.value = "" }) {
                            Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.search_clear))
                        }
                    }
                },
                shape = MaterialTheme.shapes.large,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            )

            FilterRow(
                mood = mood,
                onMood = { viewModel.mood.value = it },
                hasAudio = hasAudio,
                onHasAudio = { viewModel.hasAudio.value = it },
                starred = starred,
                onStarred = { viewModel.starred.value = it },
            )

            when (val r = results) {
                SearchResults.Idle -> Hint(R.drawable.ic_search, stringResource(R.string.search_idle))
                is SearchResults.Found -> if (r.entries.isEmpty()) {
                    Hint(R.drawable.ic_search, stringResource(R.string.search_no_results))
                } else {
                    LazyColumn(
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(r.entries, key = { it.id }) { entry ->
                            EntryCard(
                                entry = entry,
                                onClick = { focus.clearFocus(); onOpenEntry(entry.id) },
                                dateText = formatDay(DayLabel.On(entry.entryDate, showYear = entry.entryDate.year != LocalDate.now().year)),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterRow(
    mood: Int?,
    onMood: (Int?) -> Unit,
    hasAudio: Boolean,
    onHasAudio: (Boolean) -> Unit,
    starred: Boolean,
    onStarred: (Boolean) -> Unit,
) {
    var moodMenu by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            val selectedMood = Mood.fromValue(mood)
            FilterChip(
                selected = selectedMood != null,
                onClick = { moodMenu = true },
                label = { Text(selectedMood?.emoji ?: stringResource(R.string.search_filter_mood)) },
                trailingIcon = {
                    Icon(painterResource(R.drawable.ic_expand_more), contentDescription = null, modifier = Modifier.size(18.dp))
                },
            )
            DropdownMenu(expanded = moodMenu, onDismissRequest = { moodMenu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.search_any_mood)) },
                    onClick = { moodMenu = false; onMood(null) },
                )
                Mood.entries.forEach { m ->
                    DropdownMenuItem(
                        text = { Text("${m.emoji}  ${stringResource(m.labelRes)}") },
                        onClick = { moodMenu = false; onMood(m.value) },
                    )
                }
            }
        }
        FilterChip(
            selected = hasAudio,
            onClick = { onHasAudio(!hasAudio) },
            label = { Text(stringResource(R.string.search_filter_audio)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_mic), contentDescription = null, modifier = Modifier.size(18.dp)) },
        )
        FilterChip(
            selected = starred,
            onClick = { onStarred(!starred) },
            label = { Text(stringResource(R.string.search_filter_starred)) },
            leadingIcon = {
                Icon(
                    painterResource(if (starred) R.drawable.ic_star_filled else R.drawable.ic_star),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            },
        )
    }
}

@Composable
private fun Hint(icon: Int, text: String) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}
