package `in`.vickyapp.mnemo.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import `in`.vickyapp.mnemo.data.settings.Appearance
import `in`.vickyapp.mnemo.domain.FontIds
import `in`.vickyapp.mnemo.domain.Palette
import `in`.vickyapp.mnemo.domain.ThemeCatalog
import `in`.vickyapp.mnemo.domain.ThemeIds

/** Spec §7: card radius 16, chip radius 12, a 1 px outline border instead of shadows. */
val MnemoShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** Values the Material scheme has no slot for. */
@Immutable
data class MnemoExtras(
    val dark: Boolean,
    val moodColors: Map<Int, Color>,
    val outline: Color,
)

val LocalMnemoExtras = compositionLocalOf {
    MnemoExtras(dark = false, moodColors = MoodColors.light, outline = Color.LightGray)
}

object MnemoTheme {
    val extras: MnemoExtras
        @Composable @ReadOnlyComposable get() = LocalMnemoExtras.current
}

/** The five mood colours (spec §7: "moods bring the rest of the colour"), tuned for both surfaces. */
object MoodColors {
    val light: Map<Int, Color> = mapOf(
        5 to Color(0xFF4FA672),
        4 to Color(0xFF86B34F),
        3 to Color(0xFFD9AD2E),
        2 to Color(0xFFDB8643),
        1 to Color(0xFFD25B58),
    )
    val dark: Map<Int, Color> = mapOf(
        5 to Color(0xFF6FCF97),
        4 to Color(0xFFA5D46B),
        3 to Color(0xFFF0CC5B),
        2 to Color(0xFFF2A56A),
        1 to Color(0xFFF28782),
    )
}

private fun Int.c() = Color(this)

private fun Palette.toColorScheme(dark: Boolean): ColorScheme {
    val onAccent = onAccent.c()
    return if (dark) {
        darkColorScheme(
            primary = primary.c(), onPrimary = onPrimary.c(),
            primaryContainer = primaryContainer.c(), onPrimaryContainer = text.c(),
            secondary = accent.c(), onSecondary = onAccent,
            secondaryContainer = secondaryContainer.c(), onSecondaryContainer = text.c(),
            tertiary = accent.c(), onTertiary = onAccent,
            tertiaryContainer = tertiaryContainer.c(), onTertiaryContainer = text.c(),
            background = background.c(), onBackground = text.c(),
            surface = surface.c(), onSurface = text.c(),
            surfaceVariant = surfaceVariant.c(), onSurfaceVariant = textSecondary.c(),
            surfaceTint = primary.c(),
            outline = outline.c(), outlineVariant = outline.c(),
            surfaceContainerLowest = surface.c(), surfaceContainerLow = surfaceContainerLow.c(),
            surfaceContainer = surfaceContainer.c(), surfaceContainerHigh = surfaceVariant.c(),
            surfaceContainerHighest = surfaceContainerHighest.c(),
            surfaceDim = background.c(), surfaceBright = surfaceVariant.c(),
            inverseSurface = text.c(), inverseOnSurface = background.c(), inversePrimary = primary.c(),
        )
    } else {
        lightColorScheme(
            primary = primary.c(), onPrimary = onPrimary.c(),
            primaryContainer = primaryContainer.c(), onPrimaryContainer = text.c(),
            secondary = accent.c(), onSecondary = onAccent,
            secondaryContainer = secondaryContainer.c(), onSecondaryContainer = text.c(),
            tertiary = accent.c(), onTertiary = onAccent,
            tertiaryContainer = tertiaryContainer.c(), onTertiaryContainer = text.c(),
            background = background.c(), onBackground = text.c(),
            surface = surface.c(), onSurface = text.c(),
            surfaceVariant = surfaceVariant.c(), onSurfaceVariant = textSecondary.c(),
            surfaceTint = primary.c(),
            outline = outline.c(), outlineVariant = outline.c(),
            surfaceContainerLowest = surface.c(), surfaceContainerLow = surfaceContainerLow.c(),
            surfaceContainer = surfaceContainer.c(), surfaceContainerHigh = surfaceVariant.c(),
            surfaceContainerHighest = surfaceContainerHighest.c(),
            surfaceDim = background.c(), surfaceBright = surface.c(),
            inverseSurface = text.c(), inverseOnSurface = background.c(), inversePrimary = primary.c(),
        )
    }
}

/** Whether the app is drawing dark, given the user's Appearance setting (spec §3). */
@Composable
@ReadOnlyComposable
fun isAppDark(appearance: Appearance): Boolean = when (appearance) {
    Appearance.System -> isSystemInDarkTheme()
    Appearance.Light -> false
    Appearance.Dark -> true
}

@Composable
fun MnemoTheme(
    catalog: ThemeCatalog,
    fonts: MnemoFonts,
    themeId: String,
    fontId: String,
    dark: Boolean,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val dynamic = themeId == ThemeIds.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val spec = remember(catalog, themeId) { catalog.resolve(if (dynamic) ThemeCatalog.DEFAULT_ID else themeId) }

    val colorScheme = if (dynamic) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        remember(spec, dark) { spec.palette(dark).toColorScheme(dark) }
    }
    val (displayId, bodyId) = remember(spec, fontId) { FontIds.effective(spec.displayFont, spec.bodyFont, fontId) }
    val typography = remember(displayId, bodyId) { mnemoTypography(fonts.family(displayId), fonts.family(bodyId)) }
    val extras = remember(colorScheme, dark) {
        MnemoExtras(dark = dark, moodColors = if (dark) MoodColors.dark else MoodColors.light, outline = colorScheme.outline)
    }

    CompositionLocalProvider(LocalMnemoExtras provides extras) {
        MaterialTheme(colorScheme = colorScheme, typography = typography, shapes = MnemoShapes, content = content)
    }
}
