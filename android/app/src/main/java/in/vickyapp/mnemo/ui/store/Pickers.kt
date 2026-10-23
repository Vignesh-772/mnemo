package `in`.vickyapp.mnemo.ui.store

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import `in`.vickyapp.mnemo.R
import `in`.vickyapp.mnemo.domain.FontFiles
import `in`.vickyapp.mnemo.domain.FontIds
import `in`.vickyapp.mnemo.domain.ProGate
import `in`.vickyapp.mnemo.domain.Wallpaper
import `in`.vickyapp.mnemo.domain.WallpaperPolicy
import `in`.vickyapp.mnemo.reminders.SoundFiles
import `in`.vickyapp.mnemo.reminders.SoundPlayer
import `in`.vickyapp.mnemo.ui.LocalAppContainer
import `in`.vickyapp.mnemo.ui.components.mnemoTopBarColors
import `in`.vickyapp.mnemo.ui.theme.rememberWallpaperImage
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PickerScaffold(title: Int, onBack: () -> Unit, snackbar: SnackbarHostState? = null, content: @Composable () -> Unit) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { snackbar?.let { SnackbarHost(it) } },
        topBar = {
            TopAppBar(
                colors = mnemoTopBarColors(),
                title = { Text(stringResource(title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding -> Box(Modifier.fillMaxSize().padding(padding)) { content() } }
}

/** One row of a single-choice list: a radio, a title in whatever font it needs, a lock if it is Pro. */
@Composable
private fun ChoiceRow(
    title: String,
    selected: Boolean,
    locked: Boolean,
    onClick: () -> Unit,
    subtitle: String? = null,
    titleFont: FontFamily? = null,
) {
    val label = if (locked) stringResource(R.string.pro_locked_item, title) else title
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp)
            .semantics(mergeDescendants = true) { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium.let { if (titleFont != null) it.copy(fontFamily = titleFont) else it })
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (locked) {
            Icon(painterResource(R.drawable.ic_lock), contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ---- fonts ----

@Composable
fun FontPickerScreen(viewModel: AppearanceViewModel, onBack: () -> Unit, onPreview: (fontId: String) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val fonts = LocalAppContainer.current.fonts
    // A saved choice that is no longer unlocked shows as the theme's own fonts, which is what is drawn.
    val shown = ProGate.effectiveFontId(state.storedFontId, state.isPro)
    val choices = listOf(FontIds.SYSTEM, FontIds.ATKINSON) + FontIds.pro

    PickerScaffold(R.string.settings_font, onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            choices.forEach { id ->
                val unlocked = ProGate.isFontUnlocked(id, state.isPro)
                ChoiceRow(
                    title = if (id == FontIds.SYSTEM) stringResource(R.string.font_system) else FontFiles.displayNames.getValue(id),
                    subtitle = if (id == FontIds.SYSTEM) stringResource(R.string.font_system_hint) else null,
                    titleFont = if (id == FontIds.SYSTEM) null else fonts.family(id),
                    selected = shown == id,
                    locked = !unlocked,
                    onClick = { if (unlocked) viewModel.setFont(id) else onPreview(id) },
                )
            }
            Text(
                stringResource(R.string.font_picker_footer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(20.dp),
            )
        }
    }
}

// ---- sounds ----

@Composable
fun SoundPickerScreen(viewModel: AppearanceViewModel, onBack: () -> Unit, onPreview: (soundId: String) -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val player = remember { SoundPlayer(context) }
    DisposableEffect(Unit) { onDispose { player.release() } }
    val automatic = stringResource(R.string.sound_automatic)
    val shownSound = state.storedSoundId?.takeIf { viewModel.isSoundUnlocked(it) }

    PickerScaffold(R.string.settings_notification_sound, onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            ChoiceRow(
                title = automatic,
                subtitle = stringResource(R.string.sound_automatic_hint, stringResource(SoundFiles.nameRes(ProGate.FREE_SOUND))),
                selected = shownSound == null,
                locked = false,
                onClick = {
                    viewModel.setSound(null)
                    state.effective?.soundId?.let(player::play)
                },
            )
            ProGate.allSounds.forEach { id ->
                val unlocked = viewModel.isSoundUnlocked(id)
                ChoiceRow(
                    title = stringResource(SoundFiles.nameRes(id)),
                    subtitle = if (id == ProGate.FREE_SOUND) stringResource(R.string.sound_free) else null,
                    selected = shownSound == id,
                    locked = !unlocked,
                    onClick = {
                        if (unlocked) {
                            viewModel.setSound(id)
                            player.play(id)
                        } else {
                            onPreview(id)
                        }
                    },
                )
            }
            Text(
                stringResource(R.string.sound_picker_footer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(20.dp),
            )
        }
    }
}

// ---- wallpapers ----

@Composable
fun WallpaperPickerScreen(
    viewModel: AppearanceViewModel,
    onBack: () -> Unit,
    onPreview: (wallpaperId: String) -> Unit,
    onUnlock: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val badPicture = stringResource(R.string.wallpaper_bad_picture)
    val stored = state.storedWallpaperId

    // The system Photo Picker hands over only the one picture chosen: no library permission, no library access.
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                if (viewModel.importPhoto(uri)) viewModel.setWallpaper(WallpaperPolicy.CUSTOM) else snackbar.showSnackbar(badPicture)
            }
        }
    }
    fun launchPicker() = pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

    PickerScaffold(R.string.settings_wallpaper, onBack, snackbar) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            val tiles: List<WallpaperTile> = buildList {
                add(WallpaperTile(null, stringResource(R.string.wallpaper_theme_default), null, locked = false))
                add(WallpaperTile(WallpaperPolicy.NONE, stringResource(R.string.wallpaper_none), null, locked = false))
                WallpaperPolicy.bundledIds.forEach {
                    add(WallpaperTile(it, WallpaperPolicy.displayName(it), Wallpaper.Bundled(it), locked = !state.isPro))
                }
                add(WallpaperTile(WallpaperPolicy.CUSTOM, stringResource(R.string.wallpaper_my_photo), if (state.hasPhoto) Wallpaper.Custom else null, locked = !state.isPro))
            }
            tiles.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    row.forEach { tile ->
                        val selected = if (tile.id == null) stored == null else stored == tile.id && !tile.locked
                        WallpaperTileView(
                            tile = tile,
                            selected = selected,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                when {
                                    tile.id == WallpaperPolicy.CUSTOM && tile.locked -> onUnlock()
                                    tile.id == WallpaperPolicy.CUSTOM && !state.hasPhoto -> launchPicker()
                                    tile.locked -> onPreview(tile.id!!)
                                    else -> viewModel.setWallpaper(tile.id)
                                }
                            },
                        )
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (state.isPro) {
                Row {
                    TextButton(onClick = ::launchPicker) {
                        Icon(painterResource(R.drawable.ic_add_photo_alternate), contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(if (state.hasPhoto) R.string.wallpaper_change_photo else R.string.wallpaper_choose_photo))
                    }
                    if (state.hasPhoto) {
                        TextButton(onClick = { viewModel.removePhoto(wasSelected = stored == WallpaperPolicy.CUSTOM) }) {
                            Text(stringResource(R.string.wallpaper_remove_photo))
                        }
                    }
                }
            }
            Text(
                stringResource(R.string.wallpaper_footer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private class WallpaperTile(val id: String?, val name: String, val image: Wallpaper?, val locked: Boolean)

@Composable
private fun WallpaperTileView(tile: WallpaperTile, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val image by rememberWallpaperImage(tile.image, thumbnail = true)
    val label = when {
        tile.locked -> stringResource(R.string.wallpaper_locked_description, tile.name)
        else -> stringResource(R.string.wallpaper_description, tile.name)
    }
    Column(
        modifier
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = label },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        OutlinedCard(
            border = BorderStroke(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth().aspectRatio(0.62f),
        ) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                image?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                if (tile.image == null) {
                    val icon = when (tile.id) {
                        null -> R.drawable.ic_auto_awesome
                        WallpaperPolicy.NONE -> R.drawable.ic_block
                        else -> R.drawable.ic_add_photo_alternate
                    }
                    Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(32.dp))
                }
                if (tile.locked) {
                    Icon(
                        painterResource(R.drawable.ic_lock),
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .background(Color.Black.copy(alpha = 0.45f), androidx.compose.foundation.shape.CircleShape)
                            .padding(4.dp)
                            .size(14.dp),
                    )
                }
            }
        }
        Text(tile.name, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}
