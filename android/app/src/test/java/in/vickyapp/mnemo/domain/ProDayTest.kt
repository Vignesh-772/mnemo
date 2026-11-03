package `in`.vickyapp.mnemo.domain

import `in`.vickyapp.mnemo.TestCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val NOW = 1_800_000_000_000L
private const val HOUR = 60L * 60 * 1000

class ProDayTest {
    @Test
    fun `a Pro day lasts exactly twenty-four hours from the reward`() {
        val until = ProDay.endFrom(NOW)
        assertEquals("ends 24 h after the reward", NOW + 24 * HOUR, until)
        assertTrue("running right after the reward", ProDay.isActive(NOW, until))
        assertTrue("running a minute before the end", ProDay.isActive(until - 60_000, until))
        assertFalse("over at the end", ProDay.isActive(until, until))
        assertFalse("over after the end", ProDay.isActive(until + 1, until))
    }

    @Test
    fun `no Pro day was ever earned means none is running`() {
        assertFalse("null end", ProDay.isActive(NOW, null))
    }

    @Test
    fun `setting the clock back cannot stretch one ad into many days`() {
        val until = ProDay.endFrom(NOW)
        assertFalse("clock moved back 2 h: the end is more than a day away, so it counts as over", ProDay.isActive(NOW - 2 * HOUR, until))
    }

    @Test
    fun `a Pro day is offered exactly when an ad could show`() {
        assertTrue("ads could show: offered", ProDay.canOffer(adsWouldShow = true))
        assertFalse("ads off, grace period, Pro or no consent: not offered", ProDay.canOffer(adsWouldShow = false))
    }

    @Test
    fun `a running Pro day makes the person Pro and carries its end`() {
        val until = ProDay.endFrom(NOW)
        val e = Entitlements.FREE.withProDay(until, NOW + HOUR)
        assertTrue("Pro during the day", e.isPro)
        assertEquals("the end is carried for 'Pro until'", until, e.proDayUntil)
        assertTrue("no products are invented", e.ownedProducts.isEmpty())
    }

    @Test
    fun `a finished Pro day leaves the store's answer alone`() {
        val until = ProDay.endFrom(NOW)
        val e = Entitlements.FREE.withProDay(until, until + 1)
        assertFalse("free again after the day", e.isPro)
        assertNull("no end once it is over", e.proDayUntil)
    }

    @Test
    fun `a Pro day unlocks Pro themes but not exclusive ones`() {
        val e = Entitlements.FREE.withProDay(ProDay.endFrom(NOW), NOW)
        val pro = TestCatalog.shipped.themes.first { it.tier == ThemeTier.Pro }
        val paid = TestCatalog.shipped.themes.first { it.tier == ThemeTier.Paid }
        assertTrue("Pro theme unlocked by the day", ProGate.isThemeUnlocked(pro, e))
        assertFalse("exclusive theme still needs its product", ProGate.isThemeUnlocked(paid, e))
        assertEquals("30-minute voice notes during the day", VoiceLimits.maxDurationMs(true), ProGate.recordingLimitMs(e.isPro))
    }
}
