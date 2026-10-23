package `in`.vickyapp.mnemo

import `in`.vickyapp.mnemo.ui.theme.ColorMath
import `in`.vickyapp.mnemo.ui.theme.FontIds
import `in`.vickyapp.mnemo.ui.theme.Palette
import `in`.vickyapp.mnemo.ui.theme.ThemeCatalog
import `in`.vickyapp.mnemo.ui.theme.ThemeTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ThemeCatalogTest {
    /** The very file the app ships: the build puts shared-assets/ on the unit-test classpath. */
    private val shipped: ThemeCatalog by lazy {
        val text = checkNotNull(javaClass.classLoader?.getResourceAsStream("themes.json")) { "themes.json not on the test classpath" }
            .bufferedReader().use { it.readText() }
        ThemeCatalog.parse(text)
    }

    private fun allPalettes(): List<Triple<String, String, Palette>> =
        shipped.themes.flatMap { listOf(Triple(it.id, "light", it.light), Triple(it.id, "dark", it.dark)) }

    @Test
    fun `every theme in themes json parses with valid colour tokens`() {
        assertTrue("themes.json should define several themes", shipped.themes.size >= 4)
        shipped.themes.forEach { assertNotNull("theme ${it.id} needs a name", it.name.takeIf(String::isNotBlank)) }
    }

    @Test
    fun `theme ids are unique and the default theme is free`() {
        assertEquals("ids must be unique", shipped.themes.size, shipped.themes.map { it.id }.toSet().size)
        assertEquals("paper is the default and must be free", ThemeTier.Free, shipped.find("paper")?.tier)
    }

    @Test
    fun `there are enough free themes to choose from`() {
        assertTrue("at least four free themes", shipped.themes.count { it.tier == ThemeTier.Free } >= 4)
    }

    @Test
    fun `body text is readable on background, surface and surface variant in light and dark`() {
        for ((id, mode, p) in allPalettes()) {
            assertTrue("$id/$mode text on background >= 4.5, was ${ColorMath.contrast(p.text, p.background)}", ColorMath.contrast(p.text, p.background) >= 4.5)
            assertTrue("$id/$mode text on surface >= 4.5, was ${ColorMath.contrast(p.text, p.surface)}", ColorMath.contrast(p.text, p.surface) >= 4.5)
            assertTrue("$id/$mode text on surfaceVariant >= 4.5, was ${ColorMath.contrast(p.text, p.surfaceVariant)}", ColorMath.contrast(p.text, p.surfaceVariant) >= 4.5)
        }
    }

    @Test
    fun `secondary text is readable on every surface`() {
        for ((id, mode, p) in allPalettes()) {
            listOf("background" to p.background, "surface" to p.surface, "surfaceVariant" to p.surfaceVariant).forEach { (name, bg) ->
                val ratio = ColorMath.contrast(p.textSecondary, bg)
                assertTrue("$id/$mode textSecondary on $name >= 4.5, was $ratio", ratio >= 4.5)
            }
        }
    }

    @Test
    fun `button text is readable on the primary colour of every free theme`() {
        for (theme in shipped.themes.filter { it.tier == ThemeTier.Free }) {
            for ((mode, p) in listOf("light" to theme.light, "dark" to theme.dark)) {
                val ratio = ColorMath.contrast(p.onPrimary, p.primary)
                assertTrue("${theme.id}/$mode onPrimary on primary >= 4.5, was $ratio", ratio >= 4.5)
            }
        }
    }

    @Test
    fun `button text stays at least large-text readable even in the Pro themes`() {
        // Two Pro themes sit at about 4.1 to 4.2 (below the 4.5 body-text bar); 3.0 is the large-text floor.
        for ((id, mode, p) in allPalettes()) {
            val ratio = ColorMath.contrast(p.onPrimary, p.primary)
            assertTrue("$id/$mode onPrimary on primary >= 3.0, was $ratio", ratio >= 3.0)
        }
    }

    @Test
    fun `derived Material containers keep the text readable`() {
        for ((id, mode, p) in allPalettes()) {
            assertTrue("$id/$mode text on primaryContainer", ColorMath.contrast(p.text, p.primaryContainer) >= 4.5)
            assertTrue("$id/$mode text on secondaryContainer", ColorMath.contrast(p.text, p.secondaryContainer) >= 4.5)
            assertTrue("$id/$mode text on tertiaryContainer", ColorMath.contrast(p.text, p.tertiaryContainer) >= 4.5)
            assertTrue("$id/$mode text on surfaceContainer", ColorMath.contrast(p.text, p.surfaceContainer) >= 4.5)
            assertTrue("$id/$mode text on surfaceContainerHighest", ColorMath.contrast(p.text, p.surfaceContainerHighest) >= 4.5)
        }
    }

    @Test
    fun `contrast maths agrees with the WCAG reference values`() {
        assertEquals("black on white is 21:1", 21.0, ColorMath.contrast(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), 0.01)
        assertEquals("identical colours are 1:1", 1.0, ColorMath.contrast(0xFF336699.toInt(), 0xFF336699.toInt()), 0.0001)
    }

    @Test
    fun `a malformed colour is rejected instead of silently drawn`() {
        listOf("FBF7F1", "#FBF7F", "#GGGGGG", "rgb(1,2,3)", "").forEach {
            try {
                ColorMath.parseHex(it)
                fail("'$it' must not parse")
            } catch (expected: IllegalArgumentException) {
                // expected
            }
        }
        assertEquals("a valid colour is opaque", 0xFFFBF7F1.toInt(), ColorMath.parseHex("#FBF7F1"))
    }

    @Test
    fun `an unknown tier or duplicate ids make the whole file invalid`() {
        val bad = """{"version":1,"themes":[{"id":"paper","name":"P","tier":"gold","font":{"display":"lora","body":"system"},"light":{"background":"#FFFFFF","surface":"#FFFFFF","surfaceVariant":"#FFFFFF","primary":"#000000","onPrimary":"#FFFFFF","text":"#000000","textSecondary":"#000000","outline":"#000000","accent":"#000000"},"dark":{"background":"#FFFFFF","surface":"#FFFFFF","surfaceVariant":"#FFFFFF","primary":"#000000","onPrimary":"#FFFFFF","text":"#000000","textSecondary":"#000000","outline":"#000000","accent":"#000000"}}]}"""
        try {
            ThemeCatalog.parse(bad)
            fail("tier 'gold' is not free, pro or paid")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun `an unknown theme id resolves to the default theme`() {
        assertEquals("fallback keeps the app usable", "paper", shipped.resolve("no-such-theme").id)
    }

    @Test
    fun `the built-in fallback theme is itself readable`() {
        val p = ThemeCatalog.BUILT_IN.resolve("paper")
        assertTrue(ColorMath.contrast(p.light.text, p.light.background) >= 4.5)
        assertTrue(ColorMath.contrast(p.dark.text, p.dark.background) >= 4.5)
    }

    @Test
    fun `fonts the build does not bundle fall back to the system font`() {
        assertEquals("fraunces is a Pro font that arrives in M5", FontIds.SYSTEM, FontIds.resolve("fraunces"))
        assertEquals("lora is bundled", FontIds.LORA, FontIds.resolve("lora"))
        assertEquals("atkinson is bundled", FontIds.ATKINSON, FontIds.resolve("atkinson"))
    }

    @Test
    fun `every font any theme names resolves to something the build can draw`() {
        shipped.themes.forEach {
            assertTrue("${it.id} display font", FontIds.resolve(it.displayFont) in FontIds.bundled)
            assertTrue("${it.id} body font", FontIds.resolve(it.bodyFont) in FontIds.bundled)
        }
    }

    @Test
    fun `choosing the accessibility font replaces both theme fonts, system keeps the theme's`() {
        assertEquals("atkinson everywhere", FontIds.ATKINSON to FontIds.ATKINSON, FontIds.effective("lora", "system", "atkinson"))
        assertEquals("theme decides when the user picked system", FontIds.LORA to FontIds.SYSTEM, FontIds.effective("lora", "system", "system"))
        assertEquals("an unbundled theme font degrades to system", FontIds.SYSTEM to FontIds.SYSTEM, FontIds.effective("fraunces", "nunito", "system"))
    }
}
