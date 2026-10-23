package `in`.vickyapp.mnemo.platform.billing

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.acknowledgePurchase
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import `in`.vickyapp.mnemo.domain.PaywallOffers
import `in`.vickyapp.mnemo.domain.PricingPhase
import `in`.vickyapp.mnemo.domain.ProductIds
import `in`.vickyapp.mnemo.domain.PurchaseRecord
import `in`.vickyapp.mnemo.domain.PurchaseState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/**
 * Google Play Billing (spec M5.1). Only a Play install can query the products, so on a sideloaded or emulator
 * build every call ends in "not available", which the paywall shows as such.
 */
class PlayBillingGateway(context: Context) : BillingGateway {
    private val updates = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override val purchaseUpdates: Flow<Unit> = updates.asSharedFlow()

    private val connecting = Mutex()
    // Written by whichever screen asks for the products, read when a purchase starts.
    private val details = ConcurrentHashMap<String, ProductDetails>()
    private val offerTokens = ConcurrentHashMap<String, String>()
    @Volatile private var launched: CompletableDeferred<PurchaseOutcome>? = null

    private val client: BillingClient = BillingClient.newBuilder(context.applicationContext)
        .setListener { result, purchases -> onPurchasesUpdated(result, purchases.orEmpty()) }
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    private suspend fun connected(): Boolean = connecting.withLock {
        if (client.isReady) return@withLock true
        suspendCancellableCoroutine { cont ->
            client.startConnection(
                object : BillingClientStateListener {
                    override fun onBillingSetupFinished(result: BillingResult) {
                        if (cont.isActive) cont.resume(result.responseCode == BillingResponseCode.OK)
                    }

                    // Auto-reconnection is on; the next call finds the client ready or reconnects.
                    override fun onBillingServiceDisconnected() = Unit
                },
            )
        }
    }

    override suspend fun queryProducts(subscriptionIds: List<String>, oneTimeIds: List<String>): Result<Map<String, ProductInfo>> {
        if (!connected()) return Result.failure(IllegalStateException("Play Billing is not available"))
        val found = mutableMapOf<String, ProductInfo>()
        for ((ids, type) in listOf(subscriptionIds to BillingClient.ProductType.SUBS, oneTimeIds to BillingClient.ProductType.INAPP)) {
            if (ids.isEmpty()) continue
            val params = QueryProductDetailsParams.newBuilder()
                .setProductList(ids.map { QueryProductDetailsParams.Product.newBuilder().setProductId(it).setProductType(type).build() })
                .build()
            val result = client.queryProductDetails(params)
            // An unknown product is not an error: until the console agent creates them, Play just returns none.
            if (result.billingResult.responseCode != BillingResponseCode.OK) continue
            result.productDetailsList.orEmpty().forEach { product ->
                details[product.productId] = product
                toInfo(product)?.let { found[product.productId] = it }
            }
        }
        return Result.success(found)
    }

    private fun toInfo(product: ProductDetails): ProductInfo? {
        if (product.productType == BillingClient.ProductType.SUBS) {
            val offer = bestOffer(product) ?: return null
            offerTokens[product.productId] = offer.offerToken
            val phases = offer.pricingPhases.pricingPhaseList.map {
                PricingPhase(it.priceAmountMicros, it.formattedPrice, it.billingPeriod)
            }
            val paywall = PaywallOffers.from(phases) ?: return null
            return ProductInfo(product.productId, ProductKind.Subscription, product.name, paywall.recurringPrice, paywall)
        }
        val purchase = product.oneTimePurchaseOfferDetailsList?.firstOrNull() ?: product.oneTimePurchaseOfferDetails ?: return null
        purchase.offerToken?.let { offerTokens[product.productId] = it }
        return ProductInfo(product.productId, ProductKind.OneTime, product.name, purchase.formattedPrice)
    }

    /**
     * The 7-day trial of the `monthly` base plan when Play offers it (it only does to people who are eligible),
     * else the plain base plan, else whatever Play lists first.
     */
    private fun bestOffer(product: ProductDetails): ProductDetails.SubscriptionOfferDetails? {
        val offers = product.subscriptionOfferDetails.orEmpty()
        return offers.firstOrNull { it.basePlanId == ProductIds.PRO_BASE_PLAN && it.offerId == ProductIds.PRO_TRIAL_OFFER }
            ?: offers.firstOrNull { it.basePlanId == ProductIds.PRO_BASE_PLAN && it.offerId == null }
            ?: offers.firstOrNull()
    }

    override suspend fun queryPurchases(): Result<List<PurchaseRecord>> {
        if (!connected()) return Result.failure(IllegalStateException("Play Billing is not available"))
        val records = mutableListOf<PurchaseRecord>()
        for (type in listOf(BillingClient.ProductType.SUBS, BillingClient.ProductType.INAPP)) {
            val result = client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(type).build())
            if (result.billingResult.responseCode != BillingResponseCode.OK) {
                return Result.failure(IllegalStateException("Play could not list purchases (${result.billingResult.responseCode})"))
            }
            result.purchasesList.forEach { purchase -> records += purchase.toRecords() }
        }
        return Result.success(records)
    }

    private fun Purchase.toRecords(): List<PurchaseRecord> {
        val state = when (purchaseState) {
            Purchase.PurchaseState.PURCHASED -> PurchaseState.Purchased
            Purchase.PurchaseState.PENDING -> PurchaseState.Pending
            else -> PurchaseState.Other
        }
        return products.map { PurchaseRecord(it, state, isAcknowledged, purchaseToken) }
    }

    override suspend fun acknowledge(token: String): Boolean {
        if (!connected()) return false
        val result = client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(token).build())
        return result.responseCode == BillingResponseCode.OK
    }

    override suspend fun launchPurchase(activity: Activity, productId: String): PurchaseOutcome {
        if (!connected()) return PurchaseOutcome.Failed("Play Billing is not available")
        val product = details[productId] ?: return PurchaseOutcome.Failed("This product is not available yet")
        val productParams = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(product)
            .apply { offerTokens[productId]?.let(::setOfferToken) }
            .build()
        val outcome = CompletableDeferred<PurchaseOutcome>()
        launched = outcome
        val started = client.launchBillingFlow(
            activity,
            BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(productParams)).build(),
        )
        if (started.responseCode != BillingResponseCode.OK) {
            launched = null
            return if (started.responseCode == BillingResponseCode.USER_CANCELED) {
                PurchaseOutcome.Cancelled
            } else {
                PurchaseOutcome.Failed(started.debugMessage.ifBlank { null })
            }
        }
        return outcome.await()
    }

    private fun onPurchasesUpdated(result: BillingResult, purchases: List<Purchase>) {
        val outcome = when (result.responseCode) {
            BillingResponseCode.OK -> when {
                purchases.any { it.purchaseState == Purchase.PurchaseState.PURCHASED } -> PurchaseOutcome.Purchased
                purchases.any { it.purchaseState == Purchase.PurchaseState.PENDING } -> PurchaseOutcome.Pending
                else -> PurchaseOutcome.Failed()
            }
            BillingResponseCode.USER_CANCELED -> PurchaseOutcome.Cancelled
            // Already owned: nothing to buy, the next refresh will grant it.
            BillingResponseCode.ITEM_ALREADY_OWNED -> PurchaseOutcome.Purchased
            else -> PurchaseOutcome.Failed(result.debugMessage.ifBlank { null })
        }
        launched?.complete(outcome)
        launched = null
        updates.tryEmit(Unit)
    }
}
