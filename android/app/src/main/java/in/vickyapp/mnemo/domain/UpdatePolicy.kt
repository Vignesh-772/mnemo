package `in`.vickyapp.mnemo.domain

enum class UpdateDecision { Force, Soft, None }

object UpdatePolicy {
    const val SOFT_SNOOZE_MS = 3L * 24 * 60 * 60 * 1000

    /**
     * Spec §5. A threshold of 0 (or less) means "off", which is also what a missing or
     * broken Remote Config produces, so a bad config can never lock anyone out.
     */
    fun decide(
        current: Int,
        min: Int,
        recommended: Int,
        softPromptAt: Long?,
        now: Long,
    ): UpdateDecision {
        if (min > 0 && current < min) return UpdateDecision.Force
        val snoozed = softPromptAt != null && now - softPromptAt < SOFT_SNOOZE_MS
        if (recommended > 0 && current < recommended && !snoozed) return UpdateDecision.Soft
        return UpdateDecision.None
    }
}
