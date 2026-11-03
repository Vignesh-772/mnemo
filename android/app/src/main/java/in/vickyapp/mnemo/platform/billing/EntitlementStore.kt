package `in`.vickyapp.mnemo.platform.billing

import android.app.Activity
import `in`.vickyapp.mnemo.domain.DebugOverrides
import `in`.vickyapp.mnemo.domain.EntitlementResolver
import `in`.vickyapp.mnemo.domain.Entitlements
import `in`.vickyapp.mnemo.domain.ProductIds
import `in`.vickyapp.mnemo.domain.ProDay
import `in`.vickyapp.mnemo.domain.ThemeCatalog
import `in`.vickyapp.mnemo.domain.withProDay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import java.time.Clock

/** Where the last store answer is kept between launches. DataStore in the app, memory in tests. */
interface EntitlementCache {
    val cached: Flow<Entitlements>

    suspend fun save(entitlements: Entitlements)
}

sealed interface ProductsState {
    data object Loading : ProductsState

    /** Not a Play install, or the products do not exist (yet): the paywall says Pro is not available. */
    data object Unavailable : ProductsState

    data class Ready(val products: Map<String, ProductInfo>) : ProductsState
}

sealed interface RestoreResult {
    /** Play lists at least one purchase; they are granted. */
    data object Restored : RestoreResult

    data object NothingToRestore : RestoreResult

    data object Failed : RestoreResult
}

/**
 * What the person has paid for, as the rest of the app sees it (spec M5.1). It asks Play at launch and on
 * foreground, acknowledges new purchases, and keeps the answer so Pro works offline for seven days.
 *
 * [allowPretend] is true in debug builds only: it lets the Debug menu pretend to be Pro or to own a theme.
 * A running Pro day (spec M5.4) counts as Pro on top of whatever the store said.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EntitlementStore(
    private val gateway: BillingGateway,
    private val cache: EntitlementCache,
    private val debugOverrides: Flow<DebugOverrides?>,
    private val catalog: ThemeCatalog,
    private val clock: Clock,
    private val allowPretend: Boolean,
    scope: CoroutineScope,
    /** Ticks when the app returns to the foreground, so the 7-day trust window is re-checked even without a store answer. */
    ticks: Flow<Int>,
    /** `pro_trial_until`: the end of the last Pro day a rewarded ad paid for, or null. */
    private val proDayUntil: Flow<Long?> = flowOf(null),
) {
    /**
     * The Pro day's end, emitted again the moment it passes, so Pro switches off on time even if nothing
     * else changes while the app is open.
     */
    private val proDay: Flow<Long?> = proDayUntil.distinctUntilChanged().flatMapLatest { until ->
        flow {
            emit(until)
            val left = if (until != null && ProDay.isActive(clock.millis(), until)) until - clock.millis() else 0L
            if (left > 0) {
                delay(left + 50)
                emit(until)
            }
        }
    }

    /** The effective entitlements: the cached store answer while it is trusted, a running Pro day, and debug pretending. */
    val entitlements: StateFlow<Entitlements> = combine(cache.cached, debugOverrides, ticks, proDay) { cached, overrides, _, until ->
        effective(cached, overrides, until)
    }.stateIn(scope, SharingStarted.Eagerly, Entitlements.FREE)

    private fun effective(cached: Entitlements, overrides: DebugOverrides?, proDayUntil: Long?): Entitlements {
        val now = clock.millis()
        val trusted = cached.trusted(now)
        val pretended = if (allowPretend && overrides != null) trusted.withPretend(overrides.pretendPro, overrides.pretendOwned.toSet()) else trusted
        // A subscriber gains nothing from a Pro day, and "Pro until …" would be wrong for them.
        return if (pretended.isPro) pretended else pretended.withProDay(proDayUntil, now)
    }

    /**
     * The effective entitlements, once the saved answer has really been read. [entitlements] starts as "free"
     * until storage answers, which is wrong for a reminder that wakes a cold process for a Pro subscriber.
     */
    suspend fun current(): Entitlements =
        combine(cache.cached, debugOverrides, proDayUntil) { cached, overrides, until -> effective(cached, overrides, until) }.first()

    private val _products = MutableStateFlow<ProductsState>(ProductsState.Loading)
    val products: StateFlow<ProductsState> = _products.asStateFlow()

    /**
     * Asks Play what the person holds, saves the answer and acknowledges whatever is new. Null on a failure
     * (offline, no Play), which changes nothing: the cache keeps vouching for the last answer until it is
     * seven days old.
     */
    private suspend fun sync(): Entitlements? {
        val records = gateway.queryPurchases().getOrNull() ?: return null
        val answer = EntitlementResolver.resolve(records, clock.millis())
        cache.save(answer)
        // Play refunds a purchase that is not acknowledged within three days, so retry on every sync until each has been.
        EntitlementResolver.needsAcknowledgement(records).forEach { gateway.acknowledge(it.token) }
        return answer
    }

    suspend fun refresh(): Boolean = sync() != null

    /** Looks up prices and checks that the products exist. Safe to call again, for example on "Try again". */
    suspend fun loadProducts() {
        _products.value = ProductsState.Loading
        val ids = ProductIds.exclusiveThemeProducts(catalog)
        val found = gateway.queryProducts(listOf(ProductIds.PRO_MONTHLY), ids).getOrNull().orEmpty()
        _products.value = if (found.isEmpty()) ProductsState.Unavailable else ProductsState.Ready(found)
    }

    fun product(id: String): ProductInfo? = (products.value as? ProductsState.Ready)?.products?.get(id)

    suspend fun purchase(activity: Activity, productId: String): PurchaseOutcome {
        val outcome = gateway.launchPurchase(activity, productId)
        // A completed purchase is granted from Play's own list, never from the callback alone.
        if (outcome is PurchaseOutcome.Purchased || outcome is PurchaseOutcome.Pending) refresh()
        return outcome
    }

    /** "Restore purchases": Play remembers them per account, so this is a fresh look at the list. */
    suspend fun restore(): RestoreResult {
        val answer = sync() ?: return RestoreResult.Failed
        return if (answer.isPro || answer.ownedProducts.isNotEmpty()) RestoreResult.Restored else RestoreResult.NothingToRestore
    }

    /** Re-reads the cache once, for callers that need the latest persisted answer right now. */
    suspend fun cachedNow(): Entitlements = cache.cached.first()
}
