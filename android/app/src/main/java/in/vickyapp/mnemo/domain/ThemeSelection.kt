package `in`.vickyapp.mnemo.domain

/** A 24-hour try-out of a locked theme, earned by watching a rewarded ad (spec M5.4). */
data class ThemeTrial(val themeId: String, val untilMs: Long) {
    fun isActive(now: Long): Boolean = now < untilMs

    companion object {
        const val DURATION_MS = 24L * 60 * 60 * 1000

        fun start(themeId: String, now: Long) = ThemeTrial(themeId, now + DURATION_MS)

        /** The trial as stored in settings, or null when there is none. */
        fun of(themeId: String?, untilMs: Long?): ThemeTrial? =
            if (themeId != null && untilMs != null) ThemeTrial(themeId, untilMs) else null
    }
}

object ThemeSelection {
    /**
     * The theme to draw right now. An active trial wins. Otherwise it is the selected theme, if the person
     * can still have it, and otherwise the free default. A trial never changes the selection, so when it ends
     * the app is back on the last theme the person owned (spec M5.4). The Dynamic theme is free where it exists.
     */
    fun effectiveThemeId(
        selectedId: String,
        trial: ThemeTrial?,
        entitlements: Entitlements,
        catalog: ThemeCatalog,
        now: Long,
        dynamicAvailable: Boolean,
    ): String {
        if (trial != null && trial.isActive(now) && catalog.find(trial.themeId) != null) return trial.themeId
        if (selectedId == ThemeIds.DYNAMIC && dynamicAvailable) return selectedId
        val selected = catalog.find(selectedId)
        if (selected != null && ProGate.isThemeUnlocked(selected, entitlements)) return selected.id
        return ThemeCatalog.DEFAULT_ID
    }

    /** Whether [themeId] is only on screen because a trial is running. */
    fun isOnTrial(themeId: String, trial: ThemeTrial?, entitlements: Entitlements, catalog: ThemeCatalog, now: Long): Boolean {
        if (trial == null || !trial.isActive(now) || trial.themeId != themeId) return false
        val theme = catalog.find(themeId) ?: return false
        return !ProGate.isThemeUnlocked(theme, entitlements)
    }
}
