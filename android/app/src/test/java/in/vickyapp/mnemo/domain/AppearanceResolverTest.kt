package `in`.vickyapp.mnemo.domain

import `in`.vickyapp.mnemo.TestCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val T0 = 1_800_000_000_000L
private const val DAY_LONG = 24L * 60 * 60 * 1000

class AppearanceResolverTest {
    private val catalog = TestCatalog.shipped

    private fun resolve(
        theme: String = "paper",
        font: String = "system",
        wallpaper: String? = null,
        sound: String? = null,
        trial: ThemeTrial? = null,
        entitlements: Entitlements = Entitlements.FREE,
        now: Long = T0,
        photo: Boolean = false,
    ) = AppearanceResolver.resolve(theme, font, wallpaper, sound, trial, entitlements, catalog, now, photo, dynamicAvailable = true)

    private val vintageOwner = Entitlements(false, setOf("theme_vintage"), T0)
    private val pro = Entitlements(true, setOf(ProductIds.PRO_MONTHLY), T0)

    @Test
    fun `a free person gets the free default look, the system font and the chime`() {
        val look = resolve()
        assertEquals("paper", look.themeId)
        assertEquals("system", look.fontId)
        assertNull("the free theme has no wallpaper", look.wallpaper)
        assertEquals("chime", look.soundId)
    }

    @Test
    fun `an owned exclusive theme brings its own wallpaper and sound without Pro`() {
        val look = resolve(theme = "vintage", entitlements = vintageOwner)
        assertEquals("vintage", look.themeId)
        assertEquals(Wallpaper.Bundled("kraft"), look.wallpaper)
        assertEquals("piano", look.soundId)
    }

    @Test
    fun `a trial shows the theme and its wallpaper but not its sound, which is still locked`() {
        val look = resolve(theme = "paper", trial = ThemeTrial.start("vintage", T0), now = T0 + 1)
        assertEquals("vintage", look.themeId)
        assertEquals(Wallpaper.Bundled("kraft"), look.wallpaper)
        assertEquals("a trial does not unlock the theme's sound", "chime", look.soundId)
        assertEquals("the running trial is reported", "vintage", look.trial?.themeId)
    }

    @Test
    fun `when the trial ends everything goes back`() {
        val trial = ThemeTrial.start("vintage", T0)
        val look = resolve(theme = "ink", trial = trial, now = T0 + DAY_LONG)
        assertEquals("ink", look.themeId)
        assertNull("no wallpaper", look.wallpaper)
        assertNull("an ended trial is not reported", look.trial)
    }

    @Test
    fun `Pro lapsing resets the font, wallpaper and sound to what free allows`() {
        val look = resolve(font = "fraunces", wallpaper = "ocean", sound = "bell", entitlements = Entitlements.FREE)
        assertEquals("system", look.fontId)
        assertNull("the chosen wallpaper needs Pro", look.wallpaper)
        assertEquals("chime", look.soundId)
    }

    @Test
    fun `a Pro person keeps their choices`() {
        val look = resolve(font = "fraunces", wallpaper = "ocean", sound = "bell", entitlements = pro)
        assertEquals("fraunces", look.fontId)
        assertEquals(Wallpaper.Bundled("ocean"), look.wallpaper)
        assertEquals("bell", look.soundId)
    }

    @Test
    fun `their own photo is used only with Pro and a photo on disk`() {
        assertEquals(Wallpaper.Custom, resolve(wallpaper = WallpaperPolicy.CUSTOM, entitlements = pro, photo = true).wallpaper)
        assertNull(resolve(wallpaper = WallpaperPolicy.CUSTOM, entitlements = pro, photo = false).wallpaper)
    }

    @Test
    fun `a Pro theme selected before Pro lapsed falls back to the free default`() {
        assertEquals("paper", resolve(theme = "rose", entitlements = Entitlements.FREE).themeId)
    }
}
