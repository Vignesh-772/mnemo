package `in`.vickyapp.mnemo.platform.billing

import android.app.Activity
import `in`.vickyapp.mnemo.domain.Entitlements
import `in`.vickyapp.mnemo.domain.PurchaseRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** A BillingGateway whose answers the test sets, and which remembers what it was asked. */
class FakeBillingGateway : BillingGateway {
    var purchases: Result<List<PurchaseRecord>> = Result.success(emptyList())
    var products: Result<Map<String, ProductInfo>> = Result.success(emptyMap())
    var launchOutcome: PurchaseOutcome = PurchaseOutcome.Cancelled

    /** What Play lists after a successful purchase: set by tests to mimic the purchase landing. */
    var purchasesAfterLaunch: List<PurchaseRecord>? = null

    val acknowledged = mutableListOf<String>()
    val launched = mutableListOf<String>()
    var purchaseQueries = 0
        private set
    val updates = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    override val purchaseUpdates: Flow<Unit> = updates

    override suspend fun queryProducts(subscriptionIds: List<String>, oneTimeIds: List<String>) = products

    override suspend fun queryPurchases(): Result<List<PurchaseRecord>> {
        purchaseQueries++
        return purchases
    }

    override suspend fun acknowledge(token: String): Boolean {
        acknowledged += token
        return true
    }

    override suspend fun launchPurchase(activity: Activity, productId: String): PurchaseOutcome {
        launched += productId
        purchasesAfterLaunch?.let { purchases = Result.success(it) }
        return launchOutcome
    }
}

class InMemoryEntitlementCache(initial: Entitlements = Entitlements.FREE) : EntitlementCache {
    private val state = MutableStateFlow(initial)
    override val cached: Flow<Entitlements> = state
    var saves = 0
        private set

    override suspend fun save(entitlements: Entitlements) {
        saves++
        state.value = entitlements
    }
}

/** A clock the test moves. */
class MutableClock(var nowMs: Long) : Clock() {
    override fun getZone() = ZoneOffset.UTC

    override fun withZone(zone: java.time.ZoneId?): Clock = this

    override fun instant(): Instant = Instant.ofEpochMilli(nowMs)
}
