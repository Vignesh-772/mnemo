package `in`.vickyapp.mnemo.platform.billing

import android.app.Activity
import `in`.vickyapp.mnemo.domain.PaywallOffer
import `in`.vickyapp.mnemo.domain.PurchaseRecord
import kotlinx.coroutines.flow.Flow

enum class ProductKind { Subscription, OneTime }

/** A product Play can sell right now, with the price text the person should see. */
data class ProductInfo(
    val id: String,
    val kind: ProductKind,
    val title: String,
    /** The price to show: the recurring price of a subscription, the price of a one-time product. */
    val formattedPrice: String,
    /** For a subscription: the trial and recurring price of the offer that would be bought. */
    val offer: PaywallOffer? = null,
)

sealed interface PurchaseOutcome {
    data object Purchased : PurchaseOutcome

    /** Waiting for approval or payment. Nothing is granted until Play reports it completed (spec M5.1). */
    data object Pending : PurchaseOutcome

    data object Cancelled : PurchaseOutcome

    data class Failed(val reason: String? = null) : PurchaseOutcome
}

/**
 * Everything Mnemo asks of Google Play Billing, behind one seam (spec M5.1). The real one is
 * [PlayBillingGateway]; tests use a fake, because BillingClient needs a Play install to do anything.
 */
interface BillingGateway {
    /**
     * Products Play can sell, by id. A failure, or an empty map, means "not available": the app was not
     * installed from Play, or the products have not been created yet.
     */
    suspend fun queryProducts(subscriptionIds: List<String>, oneTimeIds: List<String>): Result<Map<String, ProductInfo>>

    /** Every purchase the person holds, subscriptions and one-time products. A failure leaves the cache alone. */
    suspend fun queryPurchases(): Result<List<PurchaseRecord>>

    suspend fun acknowledge(token: String): Boolean

    /** Opens Play's purchase sheet and returns how it ended. [queryProducts] must have found the product. */
    suspend fun launchPurchase(activity: Activity, productId: String): PurchaseOutcome

    /** Fires when Play says purchases changed outside a launch, such as a pending purchase being approved. */
    val purchaseUpdates: Flow<Unit>
}
