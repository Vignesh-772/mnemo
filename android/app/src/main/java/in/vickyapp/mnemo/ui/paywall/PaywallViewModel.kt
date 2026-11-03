package `in`.vickyapp.mnemo.ui.paywall

import android.app.Activity
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.vickyapp.mnemo.AppContainer
import `in`.vickyapp.mnemo.R
import `in`.vickyapp.mnemo.domain.ProDay
import `in`.vickyapp.mnemo.domain.ProductIds
import `in`.vickyapp.mnemo.platform.ads.RewardOutcome
import `in`.vickyapp.mnemo.platform.billing.ProductsState
import `in`.vickyapp.mnemo.platform.billing.PurchaseOutcome
import `in`.vickyapp.mnemo.platform.billing.RestoreResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PaywallState(
    val isPro: Boolean = false,
    /** Remote Config `paywall_enabled`: while false the paywall only says Pro is coming soon (spec M5.3). */
    val paywallEnabled: Boolean = false,
    val products: ProductsState = ProductsState.Loading,
    /** The end of a running Pro day (spec M5.4); [isPro] is then true without a subscription. */
    val proDayUntil: Long? = null,
    /** A rewarded ad could pay for a Pro day right now. */
    val canEarnProDay: Boolean = false,
    val busy: Boolean = false,
    @StringRes val message: Int? = null,
)

class PaywallViewModel(private val container: AppContainer) : ViewModel() {
    private val store = container.entitlements
    private val busy = MutableStateFlow(false)
    private val message = MutableStateFlow<Int?>(null)

    val state: StateFlow<PaywallState> = combine(
        combine(store.entitlements, container.ads.shouldShowAds, ::Pair),
        container.config.map { it.paywallEnabled },
        store.products,
        busy,
        message,
    ) { (entitlements, ads), enabled, products, isBusy, note ->
        PaywallState(
            isPro = entitlements.isPro,
            paywallEnabled = enabled,
            products = products,
            proDayUntil = entitlements.proDayUntil,
            canEarnProDay = ProDay.canOffer(ads),
            busy = isBusy,
            message = note,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PaywallState())

    init {
        load()
        container.ads.prepareRewarded()
    }

    /** "Watch an ad · Pro free for 24 h" (spec M5.4). */
    fun earnProDay(activity: Activity) {
        if (busy.value) return
        viewModelScope.launch {
            busy.value = true
            message.value = when (container.earnProDay(activity)) {
                RewardOutcome.Earned -> R.string.paywall_msg_pro_day
                RewardOutcome.NotEarned -> null
                RewardOutcome.Unavailable -> R.string.store_note_no_ad
            }
            busy.value = false
        }
    }

    fun load() {
        viewModelScope.launch { store.loadProducts() }
    }

    fun subscribe(activity: Activity) {
        if (busy.value) return
        viewModelScope.launch {
            busy.value = true
            message.value = when (store.purchase(activity, ProductIds.PRO_MONTHLY)) {
                PurchaseOutcome.Purchased -> R.string.paywall_msg_thanks
                PurchaseOutcome.Pending -> R.string.paywall_msg_pending
                PurchaseOutcome.Cancelled -> null
                is PurchaseOutcome.Failed -> R.string.paywall_msg_failed
            }
            busy.value = false
        }
    }

    fun restore() {
        if (busy.value) return
        viewModelScope.launch {
            busy.value = true
            message.value = when (store.restore()) {
                RestoreResult.Restored -> R.string.paywall_msg_restored
                RestoreResult.NothingToRestore -> R.string.paywall_msg_nothing_to_restore
                RestoreResult.Failed -> R.string.paywall_msg_restore_failed
            }
            busy.value = false
        }
    }
}
