package `in`.vickyapp.mnemo.platform.ads

/**
 * Every ad id in one place (spec M5.6). These are Google's sample ids, which only ever show test ads; the real
 * ones replace them once the AdMob app exists. The application id is also in the manifest
 * (`com.google.android.gms.ads.APPLICATION_ID`), and a unit test keeps the two equal.
 */
object AdsConfig {
    const val APPLICATION_ID = "ca-app-pub-3940256099942544~3347511713"
    const val NATIVE_UNIT_ID = "ca-app-pub-3940256099942544/2247696110"
    const val REWARDED_UNIT_ID = "ca-app-pub-3940256099942544/5224354917"

    /** Native ads kept ready for the Timeline; one ad object may be on screen only once. */
    const val NATIVE_ADS_TO_KEEP = 3

    /** Native ads expire after about an hour; ask for fresh ones a little before that. */
    const val NATIVE_AD_LIFETIME_MS = 50L * 60 * 1000

    /** How long "Try for 24 h" waits for a rewarded ad to load before saying none is available. */
    const val REWARDED_LOAD_TIMEOUT_MS = 10_000L
}
