package `in`.vickyapp.mnemo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val DAY_MS = 24L * 60 * 60 * 1000
private const val LAUNCH = 1_800_000_000_000L

class AdsPolicyTest {
    private fun show(
        enabled: Boolean = true,
        pro: Boolean = false,
        firstLaunch: Long? = LAUNCH,
        now: Long = LAUNCH + 10 * DAY_MS,
        grace: Int = 3,
        consent: Boolean = true,
    ) = AdsPolicy.shouldShow(enabled, pro, firstLaunch, now, grace, consent)

    @Test
    fun `ads show when every condition holds`() {
        assertTrue("on, not Pro, grace over, consent done", show())
    }

    @Test
    fun `ads stay off when Remote Config says so`() {
        assertFalse("ads_enabled=false", show(enabled = false))
    }

    @Test
    fun `a Pro subscriber never sees ads`() {
        assertFalse("Pro", show(pro = true))
    }

    @Test
    fun `no ads during the grace period after first launch`() {
        assertFalse("just under 3 days", show(now = LAUNCH + 3 * DAY_MS - 1))
        assertTrue("exactly 3 days", show(now = LAUNCH + 3 * DAY_MS))
    }

    @Test
    fun `a grace period of zero means ads from the first day`() {
        assertTrue("the debug override ads_grace_days=0", show(grace = 0, now = LAUNCH))
    }

    @Test
    fun `a negative grace period behaves like zero`() {
        assertTrue(show(grace = -5, now = LAUNCH))
    }

    @Test
    fun `an unknown first launch cannot prove the grace period is over`() {
        assertFalse(show(firstLaunch = null))
    }

    @Test
    fun `ads wait for the consent flow to finish`() {
        assertFalse("consent not done", show(consent = false))
    }

    private fun askConsent(
        enabled: Boolean = true,
        pro: Boolean = false,
        now: Long = LAUNCH + 10 * DAY_MS,
        grace: Int = 3,
        consentDone: Boolean = false,
    ) = AdsPolicy.shouldRequestConsent(enabled, pro, LAUNCH, now, grace, consentDone)

    @Test
    fun `consent is asked only when ads would otherwise show`() {
        assertTrue("every condition but consent holds", askConsent())
    }

    @Test
    fun `nobody is asked for consent when ads are off, in the grace period, or Pro`() {
        assertFalse("ads off", askConsent(enabled = false))
        assertFalse("grace period", askConsent(now = LAUNCH + DAY_MS))
        assertFalse("Pro", askConsent(pro = true))
    }

    @Test
    fun `consent is not asked twice`() {
        assertFalse(askConsent(consentDone = true))
    }
}

class AdFeedTest {
    private fun ordinals(entries: Int, interval: Int) = (0 until entries).map { AdFeed.adOrdinal(it, entries, interval) }

    @Test
    fun `an ad follows every interval entries`() {
        val ordinals = ordinals(entries = 20, interval = 8)
        assertEquals("after the 8th entry (index 7) comes the first ad", 0, ordinals[7])
        assertEquals("after the 16th entry (index 15) comes the second", 1, ordinals[15])
        assertEquals("nothing elsewhere", 2, ordinals.filterNotNull().size)
    }

    @Test
    fun `an ad is never first`() {
        assertNull("before any entry", AdFeed.adOrdinal(-1, 10, 1))
        assertNull("interval 1 still starts with an entry", AdFeed.positions(entryCount = 10, interval = 1).firstOrNull()?.takeIf { it == 0 })
        assertTrue("the first ad sits after the first entry at the earliest", AdFeed.positions(10, 1).first() >= 1)
    }

    @Test
    fun `an ad is never last`() {
        assertNull("the 8th entry is the last one, so no ad follows it", AdFeed.adOrdinal(7, entryCount = 8, interval = 8))
        assertEquals("with a 9th entry the ad is allowed", 0, AdFeed.adOrdinal(7, entryCount = 9, interval = 8))
        val positions = AdFeed.positions(entryCount = 24, interval = 8)
        assertEquals("24 entries and an interval of 8 give 2 ads, not 3 (the third would end the feed)", 2, positions.size)
    }

    @Test
    fun `positions index into the combined list of entries and ads`() {
        // entries 0..8 with an interval of 4: [e0 e1 e2 e3 AD e4 e5 e6 e7 AD e8]
        assertEquals(listOf(4, 9), AdFeed.positions(entryCount = 9, interval = 4))
    }

    @Test
    fun `ad counts follow from the positions`() {
        assertEquals(0, AdFeed.adCount(entryCount = 0, interval = 8))
        assertEquals(0, AdFeed.adCount(entryCount = 8, interval = 8))
        assertEquals(1, AdFeed.adCount(entryCount = 9, interval = 8))
        assertEquals(3, AdFeed.adCount(entryCount = 30, interval = 8))
    }

    @Test
    fun `a missing or broken interval means no ads rather than a crash`() {
        assertEquals(0, AdFeed.adCount(entryCount = 50, interval = 0))
        assertEquals(0, AdFeed.adCount(entryCount = 50, interval = -3))
        assertEquals(0, AdFeed.adCount(entryCount = -1, interval = 8))
    }

    @Test
    fun `slots lay the ads across the days of the Timeline by the same rule`() {
        // Three days of 3 entries each, an ad after every 4 entries: after entry 4 (day 2's 1st) and entry 8 (day 3's 2nd).
        val slots = AdFeed.slots(groupSizes = listOf(3, 3, 3), interval = 4, availableAds = 5)
        assertEquals("one slot per entry, in day order", listOf(3, 3, 3), slots.map { it.size })
        assertEquals("day 1 has no ad", listOf(null, null, null), slots[0])
        assertEquals("the 4th entry overall is day 2's first", listOf(0, null, null), slots[1])
        assertEquals("the 8th entry overall is day 3's second", listOf(null, 1, null), slots[2])
    }

    @Test
    fun `slots never put an ad after the last entry of the feed`() {
        val slots = AdFeed.slots(groupSizes = listOf(2, 2), interval = 4, availableAds = 3)
        assertEquals("the 4th and last entry would end the feed with an ad", listOf(listOf(null, null), listOf(null, null)), slots)
    }

    @Test
    fun `slots hand out only as many ads as are loaded`() {
        val slots = AdFeed.slots(groupSizes = listOf(10), interval = 2, availableAds = 2)
        assertEquals("a third ad would reuse a loaded ad, which can sit in one place only", 2, slots[0].filterNotNull().size)
        assertEquals(listOf(0, 1), slots[0].filterNotNull())
    }

    @Test
    fun `slots without any loaded ad stay empty`() {
        val slots = AdFeed.slots(groupSizes = listOf(5, 5), interval = 2, availableAds = 0)
        assertTrue("nothing to show", slots.flatten().all { it == null })
    }

    @Test
    fun `slots agree with positions on how many ads there are`() {
        val groups = listOf(4, 1, 7, 3)
        val total = groups.sum()
        for (interval in 1..9) {
            val placed = AdFeed.slots(groups, interval, availableAds = 99).flatten().filterNotNull().size
            assertEquals("interval $interval over $total entries", AdFeed.adCount(total, interval), placed)
        }
    }
}
