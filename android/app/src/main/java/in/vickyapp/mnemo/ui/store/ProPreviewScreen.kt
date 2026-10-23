package `in`.vickyapp.mnemo.ui.store

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import `in`.vickyapp.mnemo.R
import `in`.vickyapp.mnemo.domain.Entry
import `in`.vickyapp.mnemo.domain.EntrySource
import `in`.vickyapp.mnemo.domain.FontFiles
import `in`.vickyapp.mnemo.domain.Place
import `in`.vickyapp.mnemo.domain.Wallpaper
import `in`.vickyapp.mnemo.domain.WallpaperPolicy
import `in`.vickyapp.mnemo.reminders.SoundFiles
import `in`.vickyapp.mnemo.reminders.SoundPlayer
import `in`.vickyapp.mnemo.ui.LocalAppContainer
import `in`.vickyapp.mnemo.ui.components.EntryCard
import `in`.vickyapp.mnemo.ui.components.mnemoTopBarColors
import `in`.vickyapp.mnemo.ui.nav.PreviewKind
import `in`.vickyapp.mnemo.ui.theme.LocalWallpaper
import `in`.vickyapp.mnemo.ui.theme.MnemoTheme
import `in`.vickyapp.mnemo.ui.theme.WallpaperBackground
import `in`.vickyapp.mnemo.ui.theme.isAppDark
import `in`.vickyapp.mnemo.ui.theme.wallpaperPanel
import java.time.LocalDate

/**
 * A locked item, applied live to a sample entry (spec M5.2). The part inside [MnemoTheme] is drawn with the
 * previewed theme, font or wallpaper; the bars around it stay in the app's own look. "Unlock with Pro" opens
 * the paywall (or the "coming soon" sheet); an exclusive theme offers its price instead.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProPreviewScreen(
    viewModel: ProPreviewViewModel,
    kind: String,
    id: String,
    onBack: () -> Unit,
    onUnlock: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val container = LocalAppContainer.current
    val activity = LocalActivity.current
    val current by container.appearance.collectAsStateWithLifecycle()
    val settings by container.settingsState.collectAsStateWithLifecycle()
    val dark = isAppDark(settings?.appearance ?: `in`.vickyapp.mnemo.data.settings.Appearance.System)

    val title = when (kind) {
        PreviewKind.THEME -> container.themes.find(id)?.name ?: stringResource(R.string.theme_dynamic)
        PreviewKind.FONT -> FontFiles.displayNames[id] ?: stringResource(R.string.font_system)
        PreviewKind.WALLPAPER -> wallpaperName(id)
        else -> stringResource(SoundFiles.nameRes(id))
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = mnemoTopBarColors(),
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.action_close))
                    }
                },
            )
        },
        bottomBar = {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                state.note?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                when {
                    state.unlocked -> Button(
                        onClick = {
                            viewModel.apply()
                            onBack()
                        },
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                    ) { Text(stringResource(R.string.preview_apply)) }

                    state.exclusive -> Button(
                        onClick = { activity?.let { viewModel.buy(it, onUnlock, onBack) } },
                        enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                    ) { Text(state.price?.let { stringResource(R.string.preview_buy_price, it) } ?: stringResource(R.string.store_buy)) }

                    else -> Button(onClick = onUnlock, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                        Text(stringResource(R.string.preview_unlock))
                    }
                }
                if (!state.unlocked && state.canTry) {
                    FilledTonalButton(
                        onClick = { activity?.let { viewModel.tryForADay(it, onBack) } },
                        enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) { Text(stringResource(R.string.store_try)) }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (kind == PreviewKind.SOUND) {
                SoundSample(id)
            } else {
                // The previewed look: the theme being tried, or today's theme with just the font or wallpaper swapped.
                val theme = if (kind == PreviewKind.THEME) id else current?.themeId ?: `in`.vickyapp.mnemo.domain.ThemeCatalog.DEFAULT_ID
                val font = if (kind == PreviewKind.FONT) id else if (kind == PreviewKind.THEME) "system" else current?.fontId ?: "system"
                val wallpaper: Wallpaper? = when (kind) {
                    PreviewKind.THEME -> container.themes.find(id)?.wallpaper?.let(Wallpaper::Bundled)
                    PreviewKind.WALLPAPER -> if (id == WallpaperPolicy.CUSTOM) Wallpaper.Custom else Wallpaper.Bundled(id)
                    else -> current?.wallpaper
                }
                MnemoTheme(catalog = container.themes, fonts = container.fonts, themeId = theme, fontId = font, dark = dark) {
                    CompositionLocalProvider(LocalWallpaper provides wallpaper) {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                            WallpaperBackground()
                            SampleEntries()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SampleEntries() {
    val now = remember { System.currentTimeMillis() }
    val titles = listOf(stringResource(R.string.preview_sample_title_1), stringResource(R.string.preview_sample_title_2))
    val bodies = listOf(stringResource(R.string.preview_sample_body_1), stringResource(R.string.preview_sample_body_2))
    val samples = remember(titles, bodies) {
        listOf(
            sample("sample-1", now, titles[0], bodies[0], mood = 4, place = true),
            sample("sample-2", now - 3_600_000, titles[1], bodies[1], mood = 5, place = false),
        )
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Text that is not on a card sits on a panel over a wallpaper, as it does in the real Timeline.
        Text(
            stringResource(R.string.day_today),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.semantics { heading() }.wallpaperPanel(MaterialTheme.shapes.small, padding = 8.dp),
        )
        samples.forEach { EntryCard(it, onClick = {}) }
        Text(
            stringResource(R.string.preview_your_words),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(top = 8.dp).wallpaperPanel(MaterialTheme.shapes.small, padding = 8.dp),
        )
    }
}

/** An entry that exists only for this screen: it is never stored. */
private fun sample(id: String, createdAt: Long, title: String, body: String, mood: Int, place: Boolean) = Entry(
    id = id, createdAt = createdAt, updatedAt = createdAt, entryDate = LocalDate.now(),
    title = title, body = body, mood = mood, tags = emptyList(),
    location = if (place) Place(0.0, 0.0, null, "Marina Beach", "Chennai", null) else null,
    audio = emptyList(), source = EntrySource.Typed, starred = false,
)

@Composable
private fun wallpaperName(id: String): String = when (id) {
    WallpaperPolicy.CUSTOM -> stringResource(R.string.wallpaper_my_photo)
    else -> WallpaperPolicy.displayName(id)
}

/** A sound preview has no page to show: a big play button and the name. */
@Composable
private fun SoundSample(id: String) {
    val context = LocalContext.current
    val player = remember { SoundPlayer(context) }
    DisposableEffect(Unit) { onDispose { player.release() } }
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        FilledTonalIconButton(onClick = { player.play(id) }, modifier = Modifier.size(96.dp)) {
            Icon(painterResource(R.drawable.ic_volume_up), contentDescription = stringResource(R.string.sound_play), modifier = Modifier.size(44.dp))
        }
        Text(
            stringResource(SoundFiles.nameRes(id)),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(top = 16.dp),
        )
        Text(
            stringResource(R.string.sound_preview_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp),
        )
        TextButton(onClick = { player.play(id) }) { Text(stringResource(R.string.sound_play)) }
    }
}
