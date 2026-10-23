package `in`.vickyapp.mnemo.ui.detail

import androidx.compose.foundation.layout.Arrangement
import `in`.vickyapp.mnemo.ui.backup.text
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import `in`.vickyapp.mnemo.R
import `in`.vickyapp.mnemo.ui.components.mnemoTopBarColors
import `in`.vickyapp.mnemo.domain.AudioClip
import `in`.vickyapp.mnemo.domain.Entry
import `in`.vickyapp.mnemo.domain.Mood
import `in`.vickyapp.mnemo.domain.TextExporter
import `in`.vickyapp.mnemo.platform.Sharing
import `in`.vickyapp.mnemo.ui.components.MoodEmoji
import `in`.vickyapp.mnemo.ui.components.PlaceChip
import `in`.vickyapp.mnemo.ui.components.TagChip
import `in`.vickyapp.mnemo.ui.components.formatDuration
import `in`.vickyapp.mnemo.ui.components.labelRes
import `in`.vickyapp.mnemo.ui.components.rememberLocale
import `in`.vickyapp.mnemo.ui.components.rememberLongDateFormatter
import `in`.vickyapp.mnemo.ui.components.rememberTimeFormatter
import `in`.vickyapp.mnemo.ui.timeline.DeleteEntryDialog
import kotlinx.coroutines.delay
import java.time.ZoneId

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DetailScreen(
    viewModel: DetailViewModel,
    onBack: () -> Unit,
    onEdit: (String) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val canDownload by viewModel.canDownloadAudio.collectAsStateWithLifecycle()
    val audioVersion by viewModel.audioVersion.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val entry = state.entry
    val context = LocalContext.current
    val locale = rememberLocale()
    var confirmDelete by remember { mutableStateOf(false) }
    // Only one clip plays at a time: starting one pauses the others.
    val players = remember { mutableMapOf<String, ClipPlayer>() }

    // An entry that vanished (deleted elsewhere) has nothing left to show.
    LaunchedEffect(state.loaded, entry) { if (state.loaded && entry == null) onBack() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = mnemoTopBarColors(),
                title = {},
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    if (entry != null) {
                        IconButton(onClick = { onEdit(entry.id) }) {
                            Icon(painterResource(R.drawable.ic_edit), contentDescription = stringResource(R.string.action_edit))
                        }
                        IconButton(onClick = viewModel::toggleStar) {
                            Icon(
                                painterResource(if (entry.starred) R.drawable.ic_star_filled else R.drawable.ic_star),
                                contentDescription = stringResource(if (entry.starred) R.string.action_unstar else R.string.action_star),
                            )
                        }
                        IconButton(onClick = {
                            Sharing.shareText(context, TextExporter.formatEntry(entry, ZoneId.systemDefault(), locale))
                        }) {
                            Icon(painterResource(R.drawable.ic_share), contentDescription = stringResource(R.string.action_share))
                        }
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(painterResource(R.drawable.ic_delete), contentDescription = stringResource(R.string.action_delete))
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (entry == null) return@Scaffold
        val formatDate = rememberLongDateFormatter()
        val formatTime = rememberTimeFormatter()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${formatDate(entry.entryDate)} · ${formatTime(entry.createdAt)}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Mood.fromValue(entry.mood)?.let { mood ->
                    MoodEmoji(mood)
                    Text(
                        " " + stringResource(mood.labelRes),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            entry.location?.let { PlaceChip(it) }
            entry.title?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
            }
            if (entry.body.isNotBlank()) {
                SelectionContainer { Text(entry.body, style = MaterialTheme.typography.bodyLarge) }
            }
            entry.audio.forEach { clip ->
                // Made again when a download lands, so a recording that was missing starts to play.
                val player = remember(clip.id, audioVersion) { ClipPlayer(viewModel.audioFile(clip.fileName), clip.durationMs).also { players[clip.id] = it } }
                DisposableEffect(clip.id, audioVersion) { onDispose { player.release(); players.remove(clip.id) } }
                AudioPlayerCard(
                    clip = clip,
                    player = player,
                    onPlay = { players.forEach { (id, other) -> if (id != clip.id) other.pause() } },
                    canDownload = canDownload,
                    download = downloads[clip.id],
                    onDownload = { viewModel.downloadClip(clip) },
                )
            }
            if (entry.tags.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    entry.tags.forEach { TagChip(it) }
                }
            }
        }
    }

    if (confirmDelete) {
        DeleteEntryDialog(
            onConfirm = {
                confirmDelete = false
                viewModel.delete(onDone = onBack)
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

@Composable
private fun AudioPlayerCard(
    clip: AudioClip,
    player: ClipPlayer,
    onPlay: () -> Unit,
    canDownload: Boolean,
    download: ClipDownload?,
    onDownload: () -> Unit,
) {
    LaunchedEffect(player.playing) {
        while (player.playing) {
            player.refresh()
            delay(200)
        }
    }
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        if (player.failed) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(if (canDownload) R.string.audio_not_here else R.string.audio_unavailable),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (canDownload) {
                    val busy = download == ClipDownload.Busy
                    OutlinedButton(onClick = onDownload, enabled = !busy) {
                        if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Icon(painterResource(R.drawable.ic_cloud_download), contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(if (busy) R.string.audio_downloading else R.string.audio_download))
                    }
                    (download as? ClipDownload.Failed)?.let {
                        Text(it.error.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            return@OutlinedCard
        }
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = {
                if (!player.playing) onPlay()
                player.toggle()
            }) {
                Icon(
                    painterResource(if (player.playing) R.drawable.ic_pause else R.drawable.ic_play_arrow),
                    contentDescription = stringResource(if (player.playing) R.string.audio_pause else R.string.audio_play),
                )
            }
            val duration = player.durationMs.coerceAtLeast(1L)
            Slider(
                value = player.positionMs.toFloat().coerceIn(0f, duration.toFloat()),
                onValueChange = { player.seekTo(it.toLong()) },
                valueRange = 0f..duration.toFloat(),
                modifier = Modifier.weight(1f),
            )
            Text(
                "${formatDuration(player.positionMs)} / ${formatDuration(clip.durationMs)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        }
    }
}
