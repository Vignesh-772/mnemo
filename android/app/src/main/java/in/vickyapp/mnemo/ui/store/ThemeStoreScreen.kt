package `in`.vickyapp.mnemo.ui.store

import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import `in`.vickyapp.mnemo.R
import `in`.vickyapp.mnemo.data.settings.Appearance
import `in`.vickyapp.mnemo.domain.FontIds
import `in`.vickyapp.mnemo.domain.ThemeSpec
import `in`.vickyapp.mnemo.domain.ThemeTier
import `in`.vickyapp.mnemo.domain.Wallpaper
import `in`.vickyapp.mnemo.ui.LocalAppContainer
import `in`.vickyapp.mnemo.ui.components.mnemoTopBarColors
import `in`.vickyapp.mnemo.ui.components.rememberWeekdayTimeFormatter
import `in`.vickyapp.mnemo.ui.theme.isAppDark
import `in`.vickyapp.mnemo.ui.theme.rememberWallpaperImage

/**
 * Settings → Appearance → Theme Store (spec M5.4): every theme in three sections, Free, Pro and Exclusive.
 * Locked themes open a live preview; exclusives can be bought on the card; with ads on, a locked theme can be
 * tried for 24 hours.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemeStoreScreen(
    viewModel: ThemeStoreViewModel,
    onBack: () -> Unit,
    onPreview: (themeId: String) -> Unit,
    onUnlock: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val activity = LocalActivity.current
    val container = LocalAppContainer.current

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = mnemoTopBarColors(),
                title = { Text(stringResource(R.string.store_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            state.trial?.let { trial ->
                val tried = container.themes.find(trial.themeId)
                if (tried != null) TrialBanner(tried.name, trial.untilMs)
            }
            state.note?.let {
                Text(
                    if (it.arg != null) stringResource(it.res, it.arg) else stringResource(it.res),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Section(R.string.store_section_free, state.free, null, state, viewModel, activity, onPreview, onUnlock)
            Section(
                R.string.store_section_pro, state.pro,
                if (state.isPro) null else R.string.store_footer_pro, state, viewModel, activity, onPreview, onUnlock,
            )
            Section(R.string.store_section_exclusive, state.exclusive, R.string.store_footer_exclusive, state, viewModel, activity, onPreview, onUnlock)
        }
    }
}

@Composable
private fun Section(
    title: Int,
    cards: List<ThemeCard>,
    footer: Int?,
    state: ThemeStoreState,
    viewModel: ThemeStoreViewModel,
    activity: android.app.Activity?,
    onPreview: (String) -> Unit,
    onUnlock: () -> Unit,
) {
    if (cards.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        cards.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                row.forEach { card ->
                    ThemeCardView(
                        card = card,
                        state = state,
                        onTap = { if (card.unlocked) viewModel.select(card) else onPreview(card.id) },
                        onBuy = { activity?.let { viewModel.buy(it, card, onUnlock) } },
                        onTry = { activity?.let { viewModel.tryForADay(it, card) } },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        footer?.let {
            Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TrialBanner(name: String, untilMs: Long) {
    val formatTime = rememberWeekdayTimeFormatter()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(12.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_schedule), contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.store_trying, name, formatTime(untilMs)), style = MaterialTheme.typography.labelLarge)
    }
}

/** The colours a card paints with: a theme's own palette, or the wallpaper-derived one for Dynamic. */
private class Swatch(
    val background: Color,
    val surface: Color,
    val text: Color,
    val primary: Color,
    val accent: Color,
    val secondary: Color,
    val display: FontFamily,
)

@Composable
private fun swatchFor(card: ThemeCard, dark: Boolean): Swatch {
    val container = LocalAppContainer.current
    val context = LocalContext.current
    // Dynamic colour is Android 12+; the Dynamic card is only listed there, so the app's own colours are just a safe fallback.
    val own = MaterialTheme.colorScheme
    return remember(card.id, dark) {
        val theme = card.theme
        if (theme == null) {
            val scheme = when {
                Build.VERSION.SDK_INT < Build.VERSION_CODES.S -> own
                dark -> dynamicDarkColorScheme(context)
                else -> dynamicLightColorScheme(context)
            }
            Swatch(scheme.background, scheme.surface, scheme.onBackground, scheme.primary, scheme.tertiary, scheme.onSurfaceVariant, container.fonts.family(FontIds.LORA))
        } else {
            val p = theme.palette(dark)
            Swatch(Color(p.background), Color(p.surface), Color(p.text), Color(p.primary), Color(p.accent), Color(p.textSecondary), container.fonts.family(FontIds.resolve(theme.displayFont)))
        }
    }
}

@Composable
private fun ThemeCardView(
    card: ThemeCard,
    state: ThemeStoreState,
    onTap: () -> Unit,
    onBuy: () -> Unit,
    onTry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val appearance = LocalAppContainer.current.settingsState.value?.appearance ?: Appearance.System
    val swatch = swatchFor(card, isAppDark(appearance))
    val name = card.theme?.name ?: stringResource(R.string.theme_dynamic)
    val busy = state.busyId == card.id
    val thumb by rememberWallpaperImage(card.theme?.wallpaper?.let(Wallpaper::Bundled), thumbnail = true)

    val status = when {
        card.inUse -> stringResource(R.string.store_state_in_use)
        card.unlocked && card.theme?.tier == ThemeTier.Paid -> stringResource(R.string.store_badge_owned)
        card.unlocked -> ""
        card.theme?.tier == ThemeTier.Paid ->
            card.price?.let { stringResource(R.string.store_state_exclusive, it) } ?: stringResource(R.string.store_badge_exclusive)
        else -> stringResource(R.string.store_state_pro_locked)
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(112.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(swatch.background)
                .border(
                    width = if (card.inUse) 2.5.dp else 1.dp,
                    color = if (card.inUse) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    shape = RoundedCornerShape(16.dp),
                )
                .clickable(role = Role.Button, onClick = onTap)
                .semantics(mergeDescendants = true) {
                    contentDescription = listOf(name, status).filter { it.isNotEmpty() }.joinToString(", ")
                    selected = card.inUse
                },
        ) {
            thumb?.let {
                Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
            }
            // The "Aa" and the palette dots sit on a surface chip at 92% over a wallpaper, as cards do in the app.
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(10.dp)
                    .then(
                        if (thumb != null) {
                            Modifier.background(swatch.surface.copy(alpha = 0.92f), RoundedCornerShape(10.dp)).padding(8.dp)
                        } else {
                            Modifier
                        },
                    ),
            ) {
                Text("Aa", fontFamily = swatch.display, fontWeight = FontWeight.SemiBold, fontSize = 30.sp, color = swatch.text)
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(swatch.primary, swatch.accent, swatch.secondary).forEach {
                        Box(Modifier.size(14.dp).background(it, CircleShape).border(0.5.dp, swatch.text.copy(alpha = 0.15f), CircleShape))
                    }
                    Spacer(Modifier.weight(1f))
                    if (card.inUse) {
                        Icon(painterResource(R.drawable.ic_check_circle), contentDescription = null, tint = swatch.primary, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 2, modifier = Modifier.weight(1f))
            Badge(card)
        }
        Actions(card, state.canTry, busy, onBuy, onTry)
    }
}

@Composable
private fun Badge(card: ThemeCard) {
    val tier = card.theme?.tier
    val (text, filled) = when {
        tier == ThemeTier.Pro -> stringResource(R.string.pro_label) to !card.unlocked
        tier == ThemeTier.Paid && card.unlocked -> stringResource(R.string.store_badge_owned) to false
        tier == ThemeTier.Paid -> (card.price ?: stringResource(R.string.store_badge_exclusive)) to true
        else -> return
    }
    Surface(
        shape = CircleShape,
        color = if (filled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (filled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Text(text, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
    }
}

@Composable
private fun Actions(card: ThemeCard, canTry: Boolean, busy: Boolean, onBuy: () -> Unit, onTry: () -> Unit) {
    if (card.onTrial) {
        Text(stringResource(R.string.store_on_trial), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
        return
    }
    if (card.unlocked) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (card.theme?.tier == ThemeTier.Paid) {
            Button(onClick = onBuy, enabled = !busy) {
                Text(if (busy) "…" else stringResource(R.string.store_buy), style = MaterialTheme.typography.labelMedium)
            }
        }
        if (canTry) {
            FilledTonalButton(onClick = onTry, enabled = !busy) {
                Text(stringResource(R.string.store_try), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
