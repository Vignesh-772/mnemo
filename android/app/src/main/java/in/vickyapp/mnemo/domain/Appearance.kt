package `in`.vickyapp.mnemo.domain

/** How the app looks and sounds right now, after every Pro and trial rule has had its say. */
data class AppearanceState(
    /** The theme to draw: a catalog id, or `dynamic`. Never one the person cannot have. */
    val themeId: String,
    /** The journal font choice: `system` (the theme's own pairing) or a font the person may use. */
    val fontId: String,
    val wallpaper: Wallpaper?,
    /** The sound id of the reminder channel to post to. */
    val soundId: String,
    /** The 24-hour trial that is running, if any. */
    val trial: ThemeTrial?,
)

object AppearanceResolver {
    fun resolve(
        selectedThemeId: String,
        storedFontId: String,
        storedWallpaperId: String?,
        storedSoundId: String?,
        trial: ThemeTrial?,
        entitlements: Entitlements,
        catalog: ThemeCatalog,
        now: Long,
        hasCustomPhoto: Boolean,
        dynamicAvailable: Boolean,
    ): AppearanceState {
        val themeId = ThemeSelection.effectiveThemeId(selectedThemeId, trial, entitlements, catalog, now, dynamicAvailable)
        val theme = catalog.find(themeId)
        return AppearanceState(
            themeId = themeId,
            fontId = ProGate.effectiveFontId(storedFontId, entitlements.isPro),
            wallpaper = WallpaperPolicy.resolve(storedWallpaperId, theme?.wallpaper, entitlements.isPro, hasCustomPhoto),
            soundId = SoundPolicy.effectiveSound(storedSoundId, theme?.sound, entitlements, catalog),
            trial = trial?.takeIf { it.isActive(now) },
        )
    }
}
