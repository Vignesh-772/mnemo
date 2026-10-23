package `in`.vickyapp.mnemo.domain

object OnboardingDecider {
    /**
     * New users only (spec §4.1, §5). An existing diary or a restored backup means this is
     * not a new user, even when the completed flag was lost with the settings.
     */
    fun shouldShow(completed: Boolean, entryCount: Int, restored: Boolean): Boolean =
        !completed && entryCount == 0 && !restored
}
