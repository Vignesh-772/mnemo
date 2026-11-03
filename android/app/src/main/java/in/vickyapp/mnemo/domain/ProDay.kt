package `in`.vickyapp.mnemo.domain

/** A day of Pro, paid for by watching one rewarded ad (spec M5.4). Stored as `pro_trial_until`. */
object ProDay {
    const val DURATION_MS = 24L * 60 * 60 * 1000

    fun endFrom(now: Long): Long = now + DURATION_MS

    /**
     * Running while [now] is before [until]. An end more than a day away can only mean the clock was set back
     * after the ad, which would otherwise stretch one ad into many days, so it counts as over.
     */
    fun isActive(now: Long, until: Long?): Boolean = until != null && now < until && until - now <= DURATION_MS

    /** Spec M5.4: offered exactly when an ad could show, which already rules out Pro and a running Pro day. */
    fun canOffer(adsWouldShow: Boolean): Boolean = adsWouldShow
}

/** The store's answer with a running Pro day folded in: Pro everywhere, and the day's end for "Pro until …". */
fun Entitlements.withProDay(until: Long?, now: Long): Entitlements =
    if (ProDay.isActive(now, until)) copy(isPro = true, proDayUntil = until) else this
