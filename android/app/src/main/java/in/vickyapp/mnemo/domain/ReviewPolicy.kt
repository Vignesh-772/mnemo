package `in`.vickyapp.mnemo.domain

data class ReviewConfig(
    val minEntries: Int,
    val minDays: Int,
    val cooldownDays: Int,
)

object ReviewPolicy {
    private const val DAY_MS = 24L * 60 * 60 * 1000

    /**
     * Spec §5. Evaluated only right after a successful save. Callers store
     * `lastPromptAt = now` before calling the native API, because the store decides whether
     * a dialog actually appears and never tells the app.
     */
    fun shouldPrompt(
        now: Long,
        entryCount: Int,
        firstLaunchAt: Long?,
        lastPromptAt: Long?,
        crashedThisSession: Boolean,
        cfg: ReviewConfig,
    ): Boolean {
        if (crashedThisSession) return false
        if (entryCount < cfg.minEntries) return false
        if (firstLaunchAt == null || now - firstLaunchAt < cfg.minDays * DAY_MS) return false
        if (lastPromptAt != null && now - lastPromptAt < cfg.cooldownDays * DAY_MS) return false
        return true
    }
}
