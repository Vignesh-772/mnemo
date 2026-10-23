package `in`.vickyapp.mnemo.domain

/** When ads may show (spec M5.6). */
object AdsPolicy {
    private const val DAY_MS = 24L * 60 * 60 * 1000

    /**
     * All of these must hold: ads are on in Remote Config, the person is not Pro, the grace period since first
     * launch is over, and the UMP consent flow is complete.
     */
    fun shouldShow(
        adsEnabled: Boolean,
        isPro: Boolean,
        firstLaunchAt: Long?,
        now: Long,
        graceDays: Int,
        consentDone: Boolean,
    ): Boolean = adsEnabled && !isPro && graceHasPassed(firstLaunchAt, now, graceDays) && consentDone

    /**
     * Whether to start the consent flow: every condition but the consent itself holds. With ads off, in the
     * grace period or for a Pro subscriber, nobody is asked.
     */
    fun shouldRequestConsent(
        adsEnabled: Boolean,
        isPro: Boolean,
        firstLaunchAt: Long?,
        now: Long,
        graceDays: Int,
        consentDone: Boolean,
    ): Boolean = !consentDone &&
        shouldShow(adsEnabled, isPro, firstLaunchAt, now, graceDays, consentDone = true)

    /** An unknown first launch cannot prove the grace period is over, so it counts as not passed. */
    fun graceHasPassed(firstLaunchAt: Long?, now: Long, graceDays: Int): Boolean =
        firstLaunchAt != null && now - firstLaunchAt >= maxOf(graceDays, 0) * DAY_MS
}

/** Where native ad cards sit in the Timeline. */
object AdFeed {
    /**
     * If an ad card follows the entry at [index] (0-based, newest first), its ordinal (0 for the first ad, 1 for
     * the second, ...); otherwise null. An ad comes after every [interval] entries, never first, and only when
     * another entry follows, so the feed never begins or ends with one.
     */
    fun adOrdinal(afterEntryAt: Int, entryCount: Int, interval: Int): Int? {
        if (interval <= 0 || afterEntryAt < 0 || afterEntryAt + 1 >= entryCount) return null
        val entriesSoFar = afterEntryAt + 1
        if (entriesSoFar % interval != 0) return null
        return entriesSoFar / interval - 1
    }

    /**
     * The ad that follows each entry, group by group (a group is one day of the Timeline): for every entry, the
     * ordinal of the ad card placed after it, or null. [groupSizes] are the entry counts of the groups in order.
     * Only [availableAds] ordinals are handed out, because one loaded ad can be on screen in one place only.
     */
    fun slots(groupSizes: List<Int>, interval: Int, availableAds: Int): List<List<Int?>> {
        val total = groupSizes.sum()
        var before = 0
        return groupSizes.map { size ->
            val start = before
            before += size
            List(size) { i -> adOrdinal(start + i, total, interval)?.takeIf { it < availableAds } }
        }
    }

    /** Indexes into the combined list of entries and ads where ad cards sit. */
    fun positions(entryCount: Int, interval: Int): List<Int> {
        val result = mutableListOf<Int>()
        for (index in 0 until maxOf(entryCount, 0)) {
            if (adOrdinal(index, entryCount, interval) != null) result += index + 1 + result.size
        }
        return result
    }

    fun adCount(entryCount: Int, interval: Int): Int = positions(entryCount, interval).size
}
