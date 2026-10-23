package `in`.vickyapp.mnemo.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewPolicyTest {
    private val day = 24L * 60 * 60 * 1000
    private val cfg = ReviewConfig(minEntries = 5, minDays = 3, cooldownDays = 60)
    private val now = 1_000 * day
    private val installedLongAgo = now - 10 * day

    private fun should(
        entries: Int = 5,
        firstLaunchAt: Long? = installedLongAgo,
        lastPromptAt: Long? = null,
        crashed: Boolean = false,
    ) = ReviewPolicy.shouldPrompt(now, entries, firstLaunchAt, lastPromptAt, crashed, cfg)

    @Test
    fun `prompts when every condition holds`() {
        assertTrue("5 entries, 10 days in, never prompted, no crash", should())
    }

    @Test
    fun `needs at least the configured number of entries`() {
        assertFalse("4 entries is below review_min_entries=5", should(entries = 4))
        assertTrue("exactly 5 entries meets the minimum", should(entries = 5))
    }

    @Test
    fun `needs the configured number of days since first launch`() {
        assertFalse("just under 3 days must not prompt", should(firstLaunchAt = now - 3 * day + 1))
        assertTrue("exactly 3 days meets the minimum", should(firstLaunchAt = now - 3 * day))
    }

    @Test
    fun `waits out the cooldown after a previous prompt`() {
        assertFalse("59 days after the last prompt is inside the 60-day cooldown", should(lastPromptAt = now - 59 * day))
        assertTrue("exactly 60 days after the last prompt is allowed", should(lastPromptAt = now - 60 * day))
    }

    @Test
    fun `a never-prompted user is not held back by the cooldown`() {
        assertTrue("lastPromptAt=null means no cooldown applies", should(lastPromptAt = null))
    }

    @Test
    fun `never prompts in a session that crashed`() {
        assertFalse("crashedThisSession blocks the prompt whatever else holds", should(crashed = true))
    }

    @Test
    fun `does not prompt when the first launch time is unknown`() {
        assertFalse("without first_launch_at the day count cannot be proven", should(firstLaunchAt = null))
    }
}
