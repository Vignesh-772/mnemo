package `in`.vickyapp.mnemo.platform.ads

import android.app.Activity
import android.content.Context
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdLoader
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.nativead.NativeAd
import com.google.android.gms.ads.nativead.NativeAdOptions
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import `in`.vickyapp.mnemo.data.settings.SettingsRepository
import `in`.vickyapp.mnemo.domain.AdsPolicy
import `in`.vickyapp.mnemo.domain.Entitlements
import `in`.vickyapp.mnemo.domain.RemoteValues
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.lang.ref.WeakReference
import java.time.Clock
import kotlin.coroutines.resume

/**
 * Consent, native ads and the rewarded ad (spec M5.6). Nothing here runs unless [AdsPolicy] allows it: ads are
 * on in Remote Config, the person is not Pro and the grace period is over. The Mobile Ads SDK is not even
 * initialised before the UMP consent flow has finished, and the consent flow itself is only started when ads
 * would otherwise show, after the onboarding gate and never while the lock cover is up.
 */
class AdsService(
    private val context: Context,
    settings: SettingsRepository,
    private val config: StateFlow<RemoteValues>,
    private val entitlements: StateFlow<Entitlements>,
    foregrounds: Flow<Int>,
    private val clock: Clock,
    private val scope: CoroutineScope,
) {
    private val _consentDone = MutableStateFlow(false)

    /** The UMP consent flow has finished and ads may be requested. */
    val consentDone: StateFlow<Boolean> = _consentDone.asStateFlow()

    private val _nativeAds = MutableStateFlow<List<NativeAd>>(emptyList())

    /** Loaded native ads, one per slot in the Timeline. Each may be shown in one place only. */
    val nativeAds: StateFlow<List<NativeAd>> = _nativeAds.asStateFlow()

    private val _rewardedReady = MutableStateFlow(false)
    val rewardedReady: StateFlow<Boolean> = _rewardedReady.asStateFlow()

    private val _privacyOptionsRequired = MutableStateFlow(false)

    /**
     * Google's UMP says people here must be able to revisit their ad choice (EEA and UK). Settings shows an
     * "Ad privacy settings" row while this is true, which is only ever so once the consent flow has run.
     */
    val privacyOptionsRequired: StateFlow<Boolean> = _privacyOptionsRequired.asStateFlow()

    /** Whether ad cards and the rewarded offer may show right now. */
    val shouldShowAds: StateFlow<Boolean>

    /** True while the diary itself is on screen: after onboarding, and not behind the lock cover. */
    private val uiReady = MutableStateFlow(false)
    private var activity: WeakReference<Activity>? = null
    private var consentRequested = false
    private var sdkStarted = false
    private var loadingNative = false
    private var nativeLoadedAt = 0L
    private var rewarded: RewardedAd? = null
    private var loadingRewarded = false

    private val firstLaunch: StateFlow<Long?> = settings.settings.map { it.firstLaunchAt }.distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, null)

    init {
        shouldShowAds = combine(config, entitlements, firstLaunch, _consentDone, foregrounds) { cfg, ent, first, consent, _ ->
            AdsPolicy.shouldShow(cfg.adsEnabled, ent.isPro, first, clock.millis(), cfg.adsGraceDays, consent)
        }.distinctUntilChanged().stateIn(scope, SharingStarted.Eagerly, false)

        // The SDK and its dialogs want the main thread, so the whole policy loop lives there. Coming back to the
        // front also re-evaluates, which retries a consent request that could not reach Google (offline at launch).
        scope.launch(Dispatchers.Main.immediate) {
            combine(shouldShowAds, config, entitlements, firstLaunch, uiReady, foregrounds) { }
                .collect { evaluate() }
        }
    }

    /** The activity ads and the consent form are shown from. Held weakly so it cannot be leaked. */
    fun attach(host: Activity) {
        activity = WeakReference(host)
        if (uiReady.value) scope.launch(Dispatchers.Main.immediate) { evaluate() }
    }

    fun detach(host: Activity) {
        if (activity?.get() === host) activity = null
    }

    /** Called by the UI as the diary comes on and off screen (onboarding finished and not locked). */
    fun setUiReady(ready: Boolean) {
        uiReady.value = ready
    }

    private suspend fun evaluate() {
        if (!uiReady.value) return
        val cfg = config.value
        val ent = entitlements.value
        val first = firstLaunch.value
        val now = clock.millis()

        if (!consentRequested &&
            AdsPolicy.shouldRequestConsent(cfg.adsEnabled, ent.isPro, first, now, cfg.adsGraceDays, _consentDone.value)
        ) {
            val host = activity?.get() ?: return // asked again as soon as an activity attaches
            consentRequested = true
            runConsent(host)
            return
        }
        if (shouldShowAds.value) {
            loadNativeAdsIfNeeded()
            if (rewarded == null) loadRewarded()
        } else {
            dropAds()
        }
    }

    // ---- consent ----

    private suspend fun runConsent(host: Activity) {
        val info = UserMessagingPlatform.getConsentInformation(host)
        val params = ConsentRequestParameters.Builder().build()
        var updateFailed = false
        suspendCancellableCoroutine { cont ->
            info.requestConsentInfoUpdate(
                host,
                params,
                {
                    UserMessagingPlatform.loadAndShowConsentFormIfRequired(host) { if (cont.isActive) cont.resume(Unit) }
                },
                // No consent information, no ads, unless an earlier answer is still on record.
                {
                    updateFailed = true
                    if (cont.isActive) cont.resume(Unit)
                },
            )
        }
        _privacyOptionsRequired.value =
            info.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
        if (!info.canRequestAds()) {
            // Offline is not a "no": ask again the next time the app comes to the front.
            if (updateFailed) consentRequested = false
            return
        }
        _consentDone.value = true
        startSdk()
    }

    /** Opens Google's privacy options form, where the person can change their ad choice. */
    fun showPrivacyOptions(host: Activity) {
        UserMessagingPlatform.showPrivacyOptionsForm(host) {
            // Withdrawn consent switches ads off at once; a changed one needs nothing more.
            val info = UserMessagingPlatform.getConsentInformation(host)
            _consentDone.value = info.canRequestAds()
        }
    }

    private suspend fun startSdk() {
        if (sdkStarted) return
        sdkStarted = true
        // MobileAds.initialize does real work; the SDK asks for it off the main thread.
        withContext(Dispatchers.IO) { MobileAds.initialize(context) }
    }

    // ---- native ads ----

    private fun loadNativeAdsIfNeeded() {
        val fresh = _nativeAds.value.isNotEmpty() && clock.millis() - nativeLoadedAt < AdsConfig.NATIVE_AD_LIFETIME_MS
        if (fresh || loadingNative) return
        loadingNative = true
        val received = mutableListOf<NativeAd>()
        lateinit var loader: AdLoader
        fun finish() {
            if (!loadingNative) return
            loadingNative = false
            if (received.isEmpty()) return
            val old = _nativeAds.value
            _nativeAds.value = received.toList()
            nativeLoadedAt = clock.millis()
            old.forEach { it.destroy() }
        }
        loader = AdLoader.Builder(context, AdsConfig.NATIVE_UNIT_ID)
            .forNativeAd {
                received += it
                if (!loader.isLoading) finish()
            }
            .withAdListener(
                object : AdListener() {
                    override fun onAdFailedToLoad(error: LoadAdError) {
                        if (!loader.isLoading) finish()
                    }
                },
            )
            .withNativeAdOptions(NativeAdOptions.Builder().setAdChoicesPlacement(NativeAdOptions.ADCHOICES_TOP_RIGHT).build())
            .build()
        loader.loadAds(AdRequest.Builder().build(), AdsConfig.NATIVE_ADS_TO_KEEP)
    }

    private fun dropAds() {
        // Pro was bought or ads were switched off: let go of what was loaded.
        if (_nativeAds.value.isNotEmpty()) {
            _nativeAds.value.forEach { it.destroy() }
            _nativeAds.value = emptyList()
        }
        rewarded = null
        _rewardedReady.value = false
    }

    // ---- rewarded ----

    private fun loadRewarded() {
        if (loadingRewarded || rewarded != null || !shouldShowAds.value) return
        loadingRewarded = true
        RewardedAd.load(
            context,
            AdsConfig.REWARDED_UNIT_ID,
            AdRequest.Builder().build(),
            object : RewardedAdLoadCallback() {
                override fun onAdLoaded(ad: RewardedAd) {
                    loadingRewarded = false
                    rewarded = ad
                    _rewardedReady.value = true
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    loadingRewarded = false
                    rewarded = null
                    _rewardedReady.value = false
                }
            },
        )
    }

    /** Makes sure a rewarded ad is loading, for when a screen that offers it opens. */
    fun prepareRewarded() {
        if (shouldShowAds.value) loadRewarded()
    }

    /**
     * Shows the rewarded ad and says whether the person earned the reward. False when no ad could be loaded in
     * time, or it was closed early.
     */
    suspend fun showRewarded(host: Activity): RewardOutcome {
        if (!shouldShowAds.value) return RewardOutcome.Unavailable
        if (rewarded == null) {
            loadRewarded()
            withTimeoutOrNull(AdsConfig.REWARDED_LOAD_TIMEOUT_MS) { rewardedReady.first { it } }
        }
        val ad = rewarded ?: return RewardOutcome.Unavailable
        rewarded = null
        _rewardedReady.value = false
        val earned = suspendCancellableCoroutine { cont ->
            var reward = false
            ad.fullScreenContentCallback = object : FullScreenContentCallback() {
                override fun onAdDismissedFullScreenContent() {
                    if (cont.isActive) cont.resume(reward)
                }

                override fun onAdFailedToShowFullScreenContent(error: AdError) {
                    if (cont.isActive) cont.resume(false)
                }
            }
            ad.show(host) { reward = true }
        }
        loadRewarded()
        return if (earned) RewardOutcome.Earned else RewardOutcome.NotEarned
    }
}

enum class RewardOutcome {
    Earned,

    /** The ad was closed before its reward. */
    NotEarned,

    /** No ad could be loaded, or ads may not show. */
    Unavailable,
}
