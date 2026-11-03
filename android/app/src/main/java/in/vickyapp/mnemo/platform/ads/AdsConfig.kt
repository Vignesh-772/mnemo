package `in`.vickyapp.mnemo.platform.ads

import `in`.vickyapp.mnemo.BuildConfig

/** One build's set of AdMob ids. */
data class AdIds(val applicationId: String, val nativeUnitId: String, val rewardedUnitId: String)

/**
 * Every ad id in one place (spec M5.6). Release builds use Mnemo's own AdMob units; debug builds keep Google's
 * sample ids, because tapping a real ad from a development build counts as invalid traffic and can get the
 * AdMob account suspended. The application id also goes into the manifest through the `admobAppId`
 * placeholder in `build.gradle.kts`; a unit test keeps the two equal.
 */
object AdsConfig {
    /** Mnemo (Android) in AdMob account pub-9895139429144805, created 3 Nov 2026. */
    val RELEASE = AdIds(
        applicationId = "ca-app-pub-9895139429144805~3202001458",
        nativeUnitId = "ca-app-pub-9895139429144805/9192694731",
        rewardedUnitId = "ca-app-pub-9895139429144805/5911925270",
    )

    /** Google's samples: they only ever serve test ads. */
    val TEST = AdIds(
        applicationId = "ca-app-pub-3940256099942544~3347511713",
        nativeUnitId = "ca-app-pub-3940256099942544/2247696110",
        rewardedUnitId = "ca-app-pub-3940256099942544/5224354917",
    )

    val current: AdIds get() = if (BuildConfig.DEBUG) TEST else RELEASE

    val NATIVE_UNIT_ID: String get() = current.nativeUnitId
    val REWARDED_UNIT_ID: String get() = current.rewardedUnitId

    /** Native ads kept ready for the Timeline; one ad object may be on screen only once. */
    const val NATIVE_ADS_TO_KEEP = 3

    /** Native ads expire after about an hour; ask for fresh ones a little before that. */
    const val NATIVE_AD_LIFETIME_MS = 50L * 60 * 1000

    /** How long "Try for 24 h" waits for a rewarded ad to load before saying none is available. */
    const val REWARDED_LOAD_TIMEOUT_MS = 10_000L
}
