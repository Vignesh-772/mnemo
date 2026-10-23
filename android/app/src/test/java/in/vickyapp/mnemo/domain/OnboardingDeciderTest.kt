package `in`.vickyapp.mnemo.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingDeciderTest {
    @Test
    fun `a new user with no entries and no restore sees onboarding`() {
        assertTrue(
            "completed=false, entryCount=0, restored=false is the only new-user state",
            OnboardingDecider.shouldShow(completed = false, entryCount = 0, restored = false),
        )
    }

    @Test
    fun `finished onboarding is never shown again`() {
        assertFalse(
            "completed=true must hide onboarding",
            OnboardingDecider.shouldShow(completed = true, entryCount = 0, restored = false),
        )
    }

    @Test
    fun `existing entries hide onboarding even when the completed flag was lost`() {
        assertFalse(
            "a user with a diary is not a new user",
            OnboardingDecider.shouldShow(completed = false, entryCount = 1, restored = false),
        )
    }

    @Test
    fun `a restored backup hides onboarding even before any entry is loaded`() {
        assertFalse(
            "restored=true marks a returning user",
            OnboardingDecider.shouldShow(completed = false, entryCount = 0, restored = true),
        )
    }

    @Test
    fun `exactly one of the eight input combinations shows onboarding`() {
        val shown = buildList {
            for (completed in listOf(false, true)) for (count in listOf(0, 3)) for (restored in listOf(false, true)) {
                if (OnboardingDecider.shouldShow(completed, count, restored)) add(Triple(completed, count, restored))
            }
        }
        assertEquals("only (false, 0, false) may show onboarding", listOf(Triple(false, 0, false)), shown)
    }
}
