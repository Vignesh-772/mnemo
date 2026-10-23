package `in`.vickyapp.mnemo.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.math.pow
import kotlin.math.roundToInt

/** Free themes ship with the app, Pro ones are locked until M5, "paid" ones are single purchases. */
enum class ThemeTier(val wire: String) {
    Free("free"),
    Pro("pro"),
    Paid("paid");

    companion object {
        fun fromWire(value: String): ThemeTier? = entries.firstOrNull { it.wire == value }
    }
}

/** A resolved colour set. Colours are plain ARGB ints so this file stays free of Android and Compose. */
data class Palette(
    val background: Int,
    val surface: Int,
    val surfaceVariant: Int,
    val primary: Int,
    val onPrimary: Int,
    val text: Int,
    val textSecondary: Int,
    val outline: Int,
    val accent: Int,
) {
    /** Material 3 wants container roles the JSON does not carry; they are tints of existing tokens. */
    val primaryContainer: Int get() = ColorMath.blend(surface, primary, 0.18f)
    val secondaryContainer: Int get() = ColorMath.blend(surface, accent, 0.28f)
    val tertiaryContainer: Int get() = ColorMath.blend(surfaceVariant, accent, 0.22f)
    val onAccent: Int get() = ColorMath.readableOn(accent)
    val surfaceContainerLow: Int get() = ColorMath.blend(surface, surfaceVariant, 0.4f)
    val surfaceContainer: Int get() = ColorMath.blend(surface, surfaceVariant, 0.7f)
    val surfaceContainerHighest: Int get() = ColorMath.blend(surfaceVariant, outline, 0.4f)
}

data class ThemeSpec(
    val id: String,
    val name: String,
    val tier: ThemeTier,
    val productId: String?,
    val displayFont: String,
    val bodyFont: String,
    val light: Palette,
    val dark: Palette,
    val wallpaper: String?,
    val sound: String?,
) {
    fun palette(dark: Boolean): Palette = if (dark) this.dark else light
}

object ColorMath {
    private val hex = Regex("^#[0-9A-Fa-f]{6}$")

    /** `#RRGGBB` to an opaque ARGB int. Anything else is a broken theme file, which must fail loudly. */
    fun parseHex(value: String): Int {
        require(hex.matches(value)) { "Theme colours must look like #RRGGBB" }
        return (0xFF shl 24) or value.substring(1).toInt(16)
    }

    private fun channel(c: Int): Double {
        val s = c / 255.0
        return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
    }

    /** WCAG 2.x relative luminance. */
    fun luminance(argb: Int): Double =
        0.2126 * channel((argb shr 16) and 0xFF) + 0.7152 * channel((argb shr 8) and 0xFF) + 0.0722 * channel(argb and 0xFF)

    /** WCAG contrast ratio, 1.0 (identical) to 21.0 (black on white). */
    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    /** [amount] of [to] mixed into [from], per channel. */
    fun blend(from: Int, to: Int, amount: Float): Int {
        fun mix(shift: Int): Int {
            val a = (from shr shift) and 0xFF
            val b = (to shr shift) and 0xFF
            return (a + (b - a) * amount).roundToInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }

    private const val BLACK = 0xFF000000.toInt()
    private const val WHITE = 0xFFFFFFFF.toInt()

    /** Black or white, whichever reads better on [background]. */
    fun readableOn(background: Int): Int = if (contrast(WHITE, background) >= contrast(BLACK, background)) WHITE else BLACK
}

@Serializable
private data class TokensJson(
    val background: String,
    val surface: String,
    val surfaceVariant: String,
    val primary: String,
    val onPrimary: String,
    val text: String,
    val textSecondary: String,
    val outline: String,
    val accent: String,
) {
    fun toPalette() = Palette(
        background = ColorMath.parseHex(background),
        surface = ColorMath.parseHex(surface),
        surfaceVariant = ColorMath.parseHex(surfaceVariant),
        primary = ColorMath.parseHex(primary),
        onPrimary = ColorMath.parseHex(onPrimary),
        text = ColorMath.parseHex(text),
        textSecondary = ColorMath.parseHex(textSecondary),
        outline = ColorMath.parseHex(outline),
        accent = ColorMath.parseHex(accent),
    )
}

@Serializable
private data class FontsJson(val display: String, val body: String)

@Serializable
private data class ThemeJson(
    val id: String,
    val name: String,
    val tier: String,
    val productId: String? = null,
    val font: FontsJson,
    val light: TokensJson,
    val dark: TokensJson,
    val wallpaper: String? = null,
    val sound: String? = null,
)

@Serializable
private data class ThemeFileJson(val version: Int = 1, val themes: List<ThemeJson>)

/** The themes of `shared-assets/themes.json` (spec §7). Themes are data: adding one needs no code. */
class ThemeCatalog(val themes: List<ThemeSpec>) {
    fun find(id: String): ThemeSpec? = themes.firstOrNull { it.id == id }

    /** An unknown id (an old settings file, a removed theme) falls back to the default instead of failing. */
    fun resolve(id: String): ThemeSpec = find(id) ?: themes.first { it.id == DEFAULT_ID }

    companion object {
        const val DEFAULT_ID = "paper"

        private val json = Json { ignoreUnknownKeys = true }

        /** @throws IllegalArgumentException when any theme is malformed; the shipped file is expected to be valid. */
        fun parse(text: String): ThemeCatalog {
            val file = json.decodeFromString<ThemeFileJson>(text)
            val themes = file.themes.map { t ->
                ThemeSpec(
                    id = t.id,
                    name = t.name,
                    tier = requireNotNull(ThemeTier.fromWire(t.tier)) { "Theme ${t.id} has an unknown tier" },
                    productId = t.productId,
                    displayFont = t.font.display,
                    bodyFont = t.font.body,
                    light = t.light.toPalette(),
                    dark = t.dark.toPalette(),
                    wallpaper = t.wallpaper,
                    sound = t.sound,
                )
            }
            require(themes.map { it.id }.toSet().size == themes.size) { "Theme ids must be unique" }
            require(themes.any { it.id == DEFAULT_ID }) { "The default theme '$DEFAULT_ID' is missing" }
            return ThemeCatalog(themes)
        }

        /** Last resort if the asset cannot be read or parsed: the app must still open. */
        val BUILT_IN: ThemeCatalog = ThemeCatalog(
            listOf(
                ThemeSpec(
                    id = DEFAULT_ID, name = "Paper", tier = ThemeTier.Free, productId = null,
                    displayFont = "lora", bodyFont = "system",
                    light = Palette(
                        0xFFFBF7F1.toInt(), 0xFFFFFFFF.toInt(), 0xFFF2ECE3.toInt(), 0xFF8B5E3C.toInt(), 0xFFFFFFFF.toInt(),
                        0xFF2A241F.toInt(), 0xFF6E655C.toInt(), 0xFFE3DACD.toInt(), 0xFFC9805F.toInt(),
                    ),
                    dark = Palette(
                        0xFF1A1714.toInt(), 0xFF23201C.toInt(), 0xFF2E2A25.toInt(), 0xFFD9A47E.toInt(), 0xFF2A1A0F.toInt(),
                        0xFFF1EBE3.toInt(), 0xFFB5AA9D.toInt(), 0xFF3A352F.toInt(), 0xFFE0A184.toInt(),
                    ),
                    wallpaper = null, sound = null,
                ),
            ),
        )
    }
}

/**
 * Font ids of spec §7 and §M5.2. `system`, `lora` and `atkinson` ship in `fonts/`; the Pro journal fonts ship
 * in `fonts-pro/`. Anything else is drawn in the system font.
 */
object FontIds {
    const val SYSTEM = "system"
    const val LORA = "lora"
    const val ATKINSON = "atkinson"

    /** The Pro journal fonts of `shared-assets/fonts-pro/`, in the order the picker lists them. */
    val pro: List<String> = listOf("fraunces", "literata", "ebgaramond", "nunito", "caveat", "kalam", "patrickhand", "courierprime")

    val bundled: Set<String> = setOf(SYSTEM, LORA, ATKINSON) + pro

    fun resolve(id: String): String = if (id in bundled) id else SYSTEM

    /**
     * The display and body fonts to draw with. `system` as the user's font means "use whatever the
     * theme asks for"; any other choice replaces both, which is what the accessibility font needs.
     */
    fun effective(themeDisplay: String, themeBody: String, userFontId: String): Pair<String, String> =
        if (userFontId == SYSTEM) {
            resolve(themeDisplay) to resolve(themeBody)
        } else {
            val chosen = resolve(userFontId)
            chosen to chosen
        }
}

object ThemeIds {
    /** Android 12+ only, built from the wallpaper; not part of themes.json (spec §7). */
    const val DYNAMIC = "dynamic"
}
