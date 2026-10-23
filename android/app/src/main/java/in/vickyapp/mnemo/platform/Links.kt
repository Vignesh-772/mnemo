package `in`.vickyapp.mnemo.platform

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri

object AppLinks {
    const val PACKAGE = "in.vickyapp.mnemo"

    /** Kept in one place on purpose: the final URL comes from M3 (spec §4.8). */
    const val PRIVACY_POLICY_URL = "https://mnemo-vickyapp.web.app/privacy"

    /**
     * The paywall's terms link. Mnemo has no terms of its own, so it points at Google Play's, which cover
     * subscriptions bought through it (iOS does the same with Apple's standard agreement).
     */
    const val TERMS_URL = "https://play.google.com/about/play-terms/"

    /** Cancelling, pausing or changing the subscription happens in the Play subscription centre (spec M5.3). */
    const val MANAGE_SUBSCRIPTION_URL = "https://play.google.com/store/account/subscriptions?sku=pro_monthly&package=$PACKAGE"

    const val MARKET_URL = "market://details?id=$PACKAGE"
    const val PLAY_URL = "https://play.google.com/store/apps/details?id=$PACKAGE"
}

/** Opens the Play listing: the Play app first, then the web page (spec §4.10). */
fun Context.openStoreListing() {
    if (!tryStart(AppLinks.MARKET_URL)) tryStart(AppLinks.PLAY_URL)
}

fun Context.openUrl(url: String) {
    tryStart(url)
}

private fun Context.tryStart(url: String): Boolean = try {
    startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (_: ActivityNotFoundException) {
    false
}
