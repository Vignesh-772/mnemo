package `in`.vickyapp.mnemo.domain

import `in`.vickyapp.mnemo.TestCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val NOW = 1_800_000_000_000L
private const val DAY = 24L * 60 * 60 * 1000

private fun entitlements(pro: Boolean = false, vararg owned: String, checkedAt: Long? = NOW) =
    Entitlements(isPro = pro, ownedProducts = owned.toSet(), checkedAt = checkedAt)

private fun purchase(productId: String, state: PurchaseState = PurchaseState.Purchased, acknowledged: Boolean = true) =
    PurchaseRecord(productId, state, acknowledged, token = "token-$productId")

class EntitlementsTest {
    @Test
    fun `an active subscription makes the person Pro`() {
        val resolved = EntitlementResolver.resolve(listOf(purchase(ProductIds.PRO_MONTHLY)), NOW)
        assertTrue("pro_monthly purchased means Pro", resolved.isPro)
        assertEquals("the check time is recorded for the 7-day cache", NOW, resolved.checkedAt)
    }

    @Test
    fun `a pending purchase grants nothing`() {
        val resolved = EntitlementResolver.resolve(
            listOf(purchase(ProductIds.PRO_MONTHLY, PurchaseState.Pending), purchase("theme_vintage", PurchaseState.Pending)),
            NOW,
        )
        assertFalse("a pending subscription is not Pro yet", resolved.isPro)
        assertTrue("a pending theme is not owned yet", resolved.ownedProducts.isEmpty())
    }

    @Test
    fun `an exclusive theme purchase is owned without Pro`() {
        val resolved = EntitlementResolver.resolve(listOf(purchase("theme_vintage")), NOW)
        assertFalse("a theme is not a subscription", resolved.isPro)
        assertTrue("the product is owned", resolved.owns("theme_vintage"))
    }

    @Test
    fun `an exclusive theme needs its own product even with Pro`() {
        val vintage = TestCatalog.shipped.find("vintage")!!
        assertFalse("Pro alone does not unlock a paid theme", ProGate.isThemeUnlocked(vintage, entitlements(pro = true)))
        assertTrue("owning the product does", ProGate.isThemeUnlocked(vintage, entitlements(false, "theme_vintage")))
    }

    @Test
    fun `only completed unacknowledged purchases need acknowledging`() {
        val records = listOf(
            purchase("theme_vintage", acknowledged = false),
            purchase("theme_starlight", acknowledged = true),
            purchase(ProductIds.PRO_MONTHLY, PurchaseState.Pending, acknowledged = false),
        )
        assertEquals(
            "Play refunds an unacknowledged purchase after three days; a pending one cannot be acknowledged yet",
            listOf("theme_vintage"),
            EntitlementResolver.needsAcknowledgement(records).map { it.productId },
        )
    }

    @Test
    fun `the cache is trusted for seven days since the last check`() {
        val cached = entitlements(pro = true, ProductIds.PRO_MONTHLY, checkedAt = NOW)
        assertTrue("fresh", cached.trusted(NOW).isPro)
        assertTrue("six days later", cached.trusted(NOW + 6 * DAY).isPro)
        assertTrue("exactly seven days later", cached.trusted(NOW + 7 * DAY).isPro)
    }

    @Test
    fun `after seven days the cache lapses to free until the store answers`() {
        val cached = entitlements(pro = true, "theme_vintage", checkedAt = NOW)
        val later = cached.trusted(NOW + 7 * DAY + 1)
        assertFalse("Pro lapses", later.isPro)
        assertTrue("so does ownership", later.ownedProducts.isEmpty())
    }

    @Test
    fun `a clock set back before the last check does not extend trust`() {
        val cached = entitlements(pro = true, checkedAt = NOW)
        assertFalse("a last check in the future cannot be trusted", cached.trusted(NOW - DAY).isPro)
    }

    @Test
    fun `an answer that was never recorded is not trusted`() {
        assertFalse("no check time means free", entitlements(pro = true, checkedAt = null).trusted(NOW).isPro)
    }

    @Test
    fun `pretending in a debug build adds Pro and ownership on top of the real answer`() {
        val pretend = Entitlements.FREE.withPretend(pretendPro = true, pretendOwned = setOf("theme_starlight"))
        assertTrue("pretend Pro", pretend.isPro)
        assertTrue("pretend owns the theme", pretend.owns("theme_starlight"))
        assertEquals("no pretending leaves it untouched", Entitlements.FREE, Entitlements.FREE.withPretend(false, emptySet()))
    }

    @Test
    fun `every exclusive theme in themes json maps to a play product`() {
        val products = ProductIds.exclusiveThemeProducts(TestCatalog.shipped)
        assertEquals(
            "the four exclusive themes of spec M5.4",
            setOf("theme_vintage", "theme_starlight", "theme_watercolor", "theme_notebook"),
            products.toSet(),
        )
        assertEquals("vintage", ProductIds.themeFor("theme_vintage", TestCatalog.shipped)?.id)
        assertNull("a free theme is not sold", ProductIds.forTheme(TestCatalog.shipped.find("paper")!!))
    }
}

class ProGateTest {
    private val catalog = TestCatalog.shipped
    private fun theme(id: String) = catalog.find(id)!!

    @Test
    fun `free themes are free and pro themes need Pro`() {
        assertTrue("paper is free", ProGate.isThemeUnlocked(theme("paper"), Entitlements.FREE))
        assertFalse("rose is Pro", ProGate.isThemeUnlocked(theme("rose"), Entitlements.FREE))
        assertTrue("rose with Pro", ProGate.isThemeUnlocked(theme("rose"), entitlements(pro = true)))
    }

    @Test
    fun `system and atkinson are the only free fonts`() {
        assertTrue("system", ProGate.isFontUnlocked("system", isPro = false))
        assertTrue("atkinson hyperlegible is the accessibility font", ProGate.isFontUnlocked("atkinson", isPro = false))
        FontIds.pro.forEach {
            assertFalse("$it needs Pro", ProGate.isFontUnlocked(it, isPro = false))
            assertTrue("$it with Pro", ProGate.isFontUnlocked(it, isPro = true))
        }
    }

    @Test
    fun `a saved Pro font falls back to the theme's fonts when Pro lapses`() {
        assertEquals("fraunces", ProGate.effectiveFontId("fraunces", isPro = true))
        assertEquals("system", ProGate.effectiveFontId("fraunces", isPro = false))
        assertEquals("a font id nobody bundles", "system", ProGate.effectiveFontId("comic-sans", isPro = true))
        assertEquals("atkinson", ProGate.effectiveFontId("atkinson", isPro = false))
    }

    @Test
    fun `chime is the only free sound and Pro unlocks the other six`() {
        assertEquals(listOf("chime", "bell", "harp", "marimba", "wind", "piano", "drop"), ProGate.allSounds)
        assertTrue(ProGate.isSoundUnlocked("chime", Entitlements.FREE, catalog))
        ProGate.proSounds.forEach {
            assertFalse("$it is Pro", ProGate.isSoundUnlocked(it, Entitlements.FREE, catalog))
            assertTrue("$it with Pro", ProGate.isSoundUnlocked(it, entitlements(pro = true), catalog))
        }
    }

    @Test
    fun `owning an exclusive theme unlocks its sound without Pro`() {
        // vintage comes with the piano.
        assertTrue(
            "the piano is part of the Vintage Letter purchase",
            ProGate.isSoundUnlocked("piano", entitlements(false, "theme_vintage"), catalog),
        )
        assertFalse(
            "but not the other themes' sounds",
            ProGate.isSoundUnlocked("wind", entitlements(false, "theme_vintage"), catalog),
        )
    }

    @Test
    fun `wallpapers are Pro`() {
        assertFalse(ProGate.isWallpaperUnlocked(isPro = false))
        assertTrue(ProGate.isWallpaperUnlocked(isPro = true))
    }

    @Test
    fun `voice notes are three minutes free and thirty with Pro`() {
        assertEquals(3 * 60_000L, ProGate.recordingLimitMs(isPro = false))
        assertEquals(30 * 60_000L, ProGate.recordingLimitMs(isPro = true))
    }
}

class WallpaperPolicyTest {
    private fun resolve(stored: String?, theme: String? = null, pro: Boolean = true, photo: Boolean = true) =
        WallpaperPolicy.resolve(stored, theme, pro, photo)

    @Test
    fun `no choice follows the theme's own wallpaper`() {
        assertEquals(Wallpaper.Bundled("kraft"), resolve(null, theme = "kraft", pro = false))
        assertNull("a theme without one has none", resolve(null, theme = null))
    }

    @Test
    fun `none turns the wallpaper off even when the theme has one`() {
        assertNull(resolve(WallpaperPolicy.NONE, theme = "kraft"))
    }

    @Test
    fun `a bundled choice needs Pro and falls back to the theme's wallpaper without it`() {
        assertEquals(Wallpaper.Bundled("ocean"), resolve("ocean", theme = "kraft", pro = true))
        assertEquals("Pro lapsed", Wallpaper.Bundled("kraft"), resolve("ocean", theme = "kraft", pro = false))
        assertNull("Pro lapsed and the theme has none", resolve("ocean", theme = null, pro = false))
    }

    @Test
    fun `the person's own photo needs Pro and an actual photo`() {
        assertEquals(Wallpaper.Custom, resolve(WallpaperPolicy.CUSTOM, pro = true, photo = true))
        assertNull("no file on disk", resolve(WallpaperPolicy.CUSTOM, pro = true, photo = false))
        assertNull("not Pro", resolve(WallpaperPolicy.CUSTOM, pro = false, photo = true))
    }

    @Test
    fun `an unknown wallpaper id is ignored`() {
        assertEquals(Wallpaper.Bundled("kraft"), resolve("no-such-wallpaper", theme = "kraft"))
    }

    @Test
    fun `bundled wallpapers are named from their file ids`() {
        assertEquals("Kraft", WallpaperPolicy.displayName("kraft"))
        assertEquals("a hyphen becomes a space", "Dot grid", WallpaperPolicy.displayName("dot-grid"))
    }

    @Test
    fun `every bundled wallpaper ships its picture and its thumbnail`() {
        // The module directory is android/app when unit tests run.
        WallpaperPolicy.bundledIds.forEach {
            assertTrue("shared-assets/wallpapers/$it.webp", java.io.File("../../shared-assets/wallpapers/$it.webp").isFile)
            assertTrue("shared-assets/wallpapers/$it-thumb.webp", java.io.File("../../shared-assets/wallpapers/$it-thumb.webp").isFile)
        }
    }

    @Test
    fun `every wallpaper a theme names is one the build bundles`() {
        TestCatalog.shipped.themes.mapNotNull { it.wallpaper }.forEach {
            assertTrue("wallpaper '$it' is in WallpaperPolicy.bundledIds", it in WallpaperPolicy.bundledIds)
        }
    }
}

class SoundPolicyTest {
    private val catalog = TestCatalog.shipped

    @Test
    fun `the person's choice wins when it is unlocked`() {
        assertEquals("harp", SoundPolicy.effectiveSound("harp", themeSound = "piano", entitlements(pro = true), catalog))
    }

    @Test
    fun `without a choice the theme's own sound is used, else the chime`() {
        val owner = entitlements(false, "theme_vintage")
        assertEquals("piano", SoundPolicy.effectiveSound(null, themeSound = "piano", owner, catalog))
        assertEquals("chime", SoundPolicy.effectiveSound(null, themeSound = null, Entitlements.FREE, catalog))
    }

    @Test
    fun `a sound that is not unlocked plays as the chime`() {
        assertEquals("a Pro choice after Pro lapsed", "chime", SoundPolicy.effectiveSound("bell", null, Entitlements.FREE, catalog))
        assertEquals("a theme's sound on a trial that does not own it", "chime", SoundPolicy.effectiveSound(null, "piano", Entitlements.FREE, catalog))
    }

    @Test
    fun `an unknown sound id plays as the chime`() {
        assertEquals("chime", SoundPolicy.effectiveSound("kazoo", null, entitlements(pro = true), catalog))
    }

    @Test
    fun `every sound a theme names exists`() {
        TestCatalog.shipped.themes.mapNotNull { it.sound }.forEach {
            assertTrue("sound '$it' is one of ProGate.allSounds", it in ProGate.allSounds)
        }
    }
}

class ThemeSelectionTest {
    private val catalog = TestCatalog.shipped
    private fun effective(selected: String, trial: ThemeTrial? = null, e: Entitlements = Entitlements.FREE, now: Long = NOW, dynamic: Boolean = true) =
        ThemeSelection.effectiveThemeId(selected, trial, e, catalog, now, dynamic)

    @Test
    fun `a running trial beats the selection`() {
        val trial = ThemeTrial.start("rose", NOW)
        assertEquals("rose", effective("paper", trial, now = NOW + DAY - 1))
    }

    @Test
    fun `a trial lasts exactly twenty four hours`() {
        val trial = ThemeTrial.start("rose", NOW)
        assertTrue("one millisecond before the end", trial.isActive(NOW + DAY - 1))
        assertFalse("at the end", trial.isActive(NOW + DAY))
        assertEquals("the trial length", DAY, ThemeTrial.DURATION_MS)
    }

    @Test
    fun `when the trial ends the app is back on the last theme the person owned`() {
        val trial = ThemeTrial.start("rose", NOW)
        assertEquals("ink was selected before the trial and is free", "ink", effective("ink", trial, now = NOW + DAY))
    }

    @Test
    fun `a selected theme that is no longer unlocked falls back to the free default`() {
        assertEquals("Pro lapsed", "paper", effective("rose", e = Entitlements.FREE))
        assertEquals("still Pro", "rose", effective("rose", e = entitlements(pro = true)))
        assertEquals("a paid theme needs its product", "paper", effective("vintage", e = entitlements(pro = true)))
        assertEquals("an unknown id", "paper", effective("no-such-theme"))
    }

    @Test
    fun `a trial of a theme that does not exist is ignored`() {
        assertEquals("ink", effective("ink", ThemeTrial("ghost", NOW + DAY)))
    }

    @Test
    fun `the Dynamic theme is free where the OS has it and falls back elsewhere`() {
        assertEquals(ThemeIds.DYNAMIC, effective(ThemeIds.DYNAMIC, dynamic = true))
        assertEquals("paper", effective(ThemeIds.DYNAMIC, dynamic = false))
    }

    @Test
    fun `a theme is on trial only while the trial runs and the theme is still locked`() {
        val trial = ThemeTrial.start("rose", NOW)
        assertTrue(ThemeSelection.isOnTrial("rose", trial, Entitlements.FREE, catalog, NOW + 1))
        assertFalse("trial over", ThemeSelection.isOnTrial("rose", trial, Entitlements.FREE, catalog, NOW + DAY))
        assertFalse("bought Pro meanwhile", ThemeSelection.isOnTrial("rose", trial, entitlements(pro = true), catalog, NOW + 1))
        assertFalse("another theme", ThemeSelection.isOnTrial("ink", trial, Entitlements.FREE, catalog, NOW + 1))
    }

    @Test
    fun `a trial from settings needs both of its parts`() {
        assertNotNull(ThemeTrial.of("rose", NOW))
        assertNull(ThemeTrial.of("rose", null))
        assertNull(ThemeTrial.of(null, NOW))
    }
}
