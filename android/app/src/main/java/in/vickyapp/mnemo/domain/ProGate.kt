package `in`.vickyapp.mnemo.domain

/** What is free and what needs Pro or a purchase (spec M5.2). Pure, so both sides of every rule are tested. */
object ProGate {
    // ---- themes ----

    /** `free` themes are free, `pro` themes need Pro, `paid` themes need their own product even with Pro. */
    fun isThemeUnlocked(theme: ThemeSpec, entitlements: Entitlements): Boolean = when (theme.tier) {
        ThemeTier.Free -> true
        ThemeTier.Pro -> entitlements.isPro
        ThemeTier.Paid -> entitlements.owns(theme)
    }

    // ---- journal fonts ----

    /** "System" leaves the theme's own pairing alone; Atkinson Hyperlegible is the accessibility font, free always (spec §8). */
    val freeFontIds: Set<String> = setOf(FontIds.SYSTEM, FontIds.ATKINSON)

    fun isFontUnlocked(fontId: String, isPro: Boolean): Boolean = fontId in freeFontIds || isPro

    /** A saved font choice that is no longer unlocked (Pro lapsed) means "system", i.e. the theme's own fonts. */
    fun effectiveFontId(stored: String, isPro: Boolean): String =
        if (isFontUnlocked(stored, isPro) && stored in FontIds.bundled) stored else FontIds.SYSTEM

    // ---- notification sounds ----

    const val FREE_SOUND = "chime"
    val proSounds: List<String> = listOf("bell", "harp", "marimba", "wind", "piano", "drop")
    val allSounds: List<String> = listOf(FREE_SOUND) + proSounds

    /**
     * Pro unlocks every sound. An exclusive theme brings its own sound with it, so someone who bought one
     * can use that sound without Pro.
     */
    fun isSoundUnlocked(soundId: String, entitlements: Entitlements, catalog: ThemeCatalog): Boolean {
        if (soundId == FREE_SOUND || entitlements.isPro) return true
        return catalog.themes.any { it.tier == ThemeTier.Paid && it.sound == soundId && entitlements.owns(it) }
    }

    // ---- wallpapers ----

    /** Wallpapers are Pro, as is the person's own photo. An exclusive theme's own wallpaper comes with the theme. */
    fun isWallpaperUnlocked(isPro: Boolean): Boolean = isPro

    // ---- voice notes ----

    /** 3 minutes free, 30 with Pro. */
    fun recordingLimitMs(isPro: Boolean): Long = VoiceLimits.maxDurationMs(isPro)
}

/** The picture behind the Timeline and the Editor. */
sealed interface Wallpaper {
    data class Bundled(val id: String) : Wallpaper

    /** The person's own photo, kept app-private. */
    data object Custom : Wallpaper
}

object WallpaperPolicy {
    /** File names in `shared-assets/wallpapers/` (each also has a `-thumb` twin). */
    val bundledIds: List<String> = listOf("paper", "dot-grid", "lined", "kraft", "dusk", "ocean", "starry", "watercolor")

    const val NONE = "none"
    const val CUSTOM = "custom"

    /** "dot-grid" is shown as "Dot grid": the bundled pictures are named by their file. */
    fun displayName(id: String): String = id.replace('-', ' ').replaceFirstChar { it.titlecase() }

    /**
     * [stored] is the `wallpaper_id` setting: null follows the theme, `"none"` turns the wallpaper off,
     * `"custom"` is the person's photo, anything else a bundled id. A choice that needs Pro falls back to
     * the theme's own wallpaper without it.
     */
    fun resolve(stored: String?, themeWallpaper: String?, isPro: Boolean, hasCustomPhoto: Boolean): Wallpaper? {
        val fromTheme = themeWallpaper?.takeIf { it in bundledIds }?.let(Wallpaper::Bundled)
        return when {
            stored == null -> fromTheme
            stored == NONE -> null
            stored == CUSTOM -> if (ProGate.isWallpaperUnlocked(isPro) && hasCustomPhoto) Wallpaper.Custom else fromTheme
            stored in bundledIds -> if (ProGate.isWallpaperUnlocked(isPro)) Wallpaper.Bundled(stored) else fromTheme
            else -> fromTheme
        }
    }
}

object SoundPolicy {
    /**
     * The reminder sound: the person's choice, else the theme's own, else the chime, and the chime again
     * whenever the candidate is not unlocked.
     */
    fun effectiveSound(stored: String?, themeSound: String?, entitlements: Entitlements, catalog: ThemeCatalog): String {
        val candidate = stored ?: themeSound ?: ProGate.FREE_SOUND
        if (candidate !in ProGate.allSounds || !ProGate.isSoundUnlocked(candidate, entitlements, catalog)) return ProGate.FREE_SOUND
        return candidate
    }
}
