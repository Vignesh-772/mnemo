package `in`.vickyapp.mnemo.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class UpdatePolicyTest {
    private val now = 10_000_000_000L
    private val threeDays = 3L * 24 * 60 * 60 * 1000

    private fun decide(current: Int, min: Int, recommended: Int, softPromptAt: Long? = null) =
        UpdatePolicy.decide(current, min, recommended, softPromptAt, now)

    @Test
    fun `a minimum of zero never forces an update`() {
        assertEquals("min=0 is the safe default and means off", UpdateDecision.None, decide(current = 1, min = 0, recommended = 0))
    }

    @Test
    fun `forces an update below the minimum version`() {
        assertEquals("current 5 < min 6", UpdateDecision.Force, decide(current = 5, min = 6, recommended = 0))
        assertEquals("the debug override min=999 forces any real build", UpdateDecision.Force, decide(current = 1, min = 999, recommended = 0))
    }

    @Test
    fun `does not force when the build equals or exceeds the minimum`() {
        assertEquals("current == min is supported", UpdateDecision.None, decide(current = 6, min = 6, recommended = 0))
        assertEquals("current > min is supported", UpdateDecision.None, decide(current = 7, min = 6, recommended = 0))
    }

    @Test
    fun `force wins over a soft prompt`() {
        assertEquals("below both thresholds the stricter one applies", UpdateDecision.Force, decide(current = 2, min = 3, recommended = 9))
    }

    @Test
    fun `suggests a soft update below the recommended version`() {
        assertEquals("current 5 < recommended 6, never prompted", UpdateDecision.Soft, decide(current = 5, min = 0, recommended = 6))
    }

    @Test
    fun `a recommended version of zero never prompts`() {
        assertEquals("recommended=0 means off", UpdateDecision.None, decide(current = 1, min = 0, recommended = 0))
    }

    @Test
    fun `does not suggest anything once the build meets the recommended version`() {
        assertEquals("current == recommended", UpdateDecision.None, decide(current = 6, min = 0, recommended = 6))
    }

    @Test
    fun `Later snoozes the soft prompt for three days`() {
        assertEquals(
            "one millisecond short of 3 days is still snoozed",
            UpdateDecision.None,
            decide(current = 5, min = 0, recommended = 6, softPromptAt = now - threeDays + 1),
        )
        assertEquals(
            "exactly 3 days later the prompt returns",
            UpdateDecision.Soft,
            decide(current = 5, min = 0, recommended = 6, softPromptAt = now - threeDays),
        )
    }

    @Test
    fun `a snooze never softens a forced update`() {
        assertEquals(
            "a recent Later must not let an unsupported build through",
            UpdateDecision.Force,
            decide(current = 1, min = 5, recommended = 6, softPromptAt = now),
        )
    }
}
