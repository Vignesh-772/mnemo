package `in`.vickyapp.mnemo.domain

import `in`.vickyapp.mnemo.TestCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PaywallOfferTest {
    private val trial = PricingPhase(priceMicros = 0, formattedPrice = "Free", billingPeriod = "P1W")
    private val monthly = PricingPhase(priceMicros = 149_000_000, formattedPrice = "₹149.00", billingPeriod = "P1M")

    @Test
    fun `a free week then the monthly price reads as a trial offer`() {
        val offer = PaywallOffers.from(listOf(trial, monthly))
        assertNotNull(offer)
        assertEquals("7-day free trial", 7, offer!!.trialDays)
        assertEquals("then the recurring price", "₹149.00", offer.recurringPrice)
        assertTrue(offer.hasTrial)
    }

    @Test
    fun `without a trial phase the paywall just shows the price`() {
        val offer = PaywallOffers.from(listOf(monthly))!!
        assertFalse(offer.hasTrial)
        assertEquals("₹149.00", offer.recurringPrice)
    }

    @Test
    fun `no phases or a free recurring phase is not a sensible offer`() {
        assertNull("nothing to show", PaywallOffers.from(emptyList()))
        assertNull("a recurring price of zero", PaywallOffers.from(listOf(trial)))
    }

    @Test
    fun `trial lengths in days, weeks and months are read from ISO 8601`() {
        assertEquals(7, Iso8601Period.days("P1W"))
        assertEquals(7, Iso8601Period.days("P7D"))
        assertEquals(3, Iso8601Period.days("P3D"))
        assertEquals(30, Iso8601Period.days("P1M"))
        assertEquals(14, Iso8601Period.days("P2W"))
        assertNull("not a period", Iso8601Period.days("soon"))
        assertNull("an empty period", Iso8601Period.days("P"))
    }
}

class FontFilesTest {
    private fun resourceExists(path: String) = FontFilesTest::class.java.classLoader?.getResource(path) != null

    @Test
    fun `every bundled font id except system has a source`() {
        (FontIds.bundled - FontIds.SYSTEM).forEach {
            assertNotNull("font '$it' needs an entry in FontFiles.sources", FontFiles.sources[it])
        }
    }

    @Test
    fun `every font file the build refers to exists in shared-assets`() {
        FontFiles.paths().forEach { path ->
            assertTrue("shared-assets must contain $path (the build copies it into assets/)", resourceExists(path))
        }
    }

    @Test
    fun `every font any theme names has a source or is the system font`() {
        TestCatalog.shipped.themes.flatMap { listOf(it.displayFont, it.bodyFont) }.distinct().forEach {
            assertTrue("theme font '$it' resolves to a bundled font", FontIds.resolve(it) == it)
        }
    }

    @Test
    fun `every picker font has a display name`() {
        (FontIds.pro + FontIds.ATKINSON).forEach { assertNotNull("name for $it", FontFiles.displayNames[it]) }
    }

    @Test
    fun `the licence text of every Pro font ships with it`() {
        val licences = File("../../shared-assets/fonts-pro").listFiles { f -> f.name.endsWith("-OFL.txt") }.orEmpty().map { it.name }
        FontIds.pro.forEach {
            assertTrue("fonts-pro must hold $it-OFL.txt", "$it-OFL.txt" in licences)
        }
    }
}
