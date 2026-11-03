package `in`.vickyapp.mnemo.platform.billing

import android.app.Activity
import `in`.vickyapp.mnemo.TestCatalog
import `in`.vickyapp.mnemo.domain.DebugOverrides
import `in`.vickyapp.mnemo.domain.Entitlements
import `in`.vickyapp.mnemo.domain.PaywallOffer
import `in`.vickyapp.mnemo.domain.ProDay
import `in`.vickyapp.mnemo.domain.ProductIds
import `in`.vickyapp.mnemo.domain.PurchaseRecord
import `in`.vickyapp.mnemo.domain.PurchaseState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val NOW = 1_800_000_000_000L
private const val DAY = 24L * 60 * 60 * 1000

@OptIn(ExperimentalCoroutinesApi::class)
class EntitlementStoreTest {
    private val gateway = FakeBillingGateway()
    private val clock = MutableClock(NOW)
    private val overrides = MutableStateFlow<DebugOverrides?>(null)
    private val ticks = MutableStateFlow(0)

    private fun purchase(id: String, state: PurchaseState = PurchaseState.Purchased, acknowledged: Boolean = true) =
        PurchaseRecord(id, state, acknowledged, "token-$id")

    private val proDayUntil = MutableStateFlow<Long?>(null)

    private fun TestScope.store(cache: InMemoryEntitlementCache = InMemoryEntitlementCache(), allowPretend: Boolean = false) =
        EntitlementStore(
            gateway, cache, overrides, TestCatalog.shipped, clock, allowPretend,
            scope = TestScope(UnconfinedTestDispatcher(testScheduler)).backgroundScope,
            ticks = ticks,
            proDayUntil = proDayUntil,
        )

    @Test
    fun `a subscription found at launch makes the person Pro and is remembered`() = runTest {
        gateway.purchases = Result.success(listOf(purchase(ProductIds.PRO_MONTHLY)))
        val cache = InMemoryEntitlementCache()
        val store = store(cache)

        assertTrue("the refresh succeeded", store.refresh())

        assertTrue("Pro", store.entitlements.value.isPro)
        assertEquals("the answer is cached with its check time", NOW, cacheValue(cache).checkedAt)
    }

    @Test
    fun `a pending purchase grants nothing`() = runTest {
        gateway.purchases = Result.success(listOf(purchase(ProductIds.PRO_MONTHLY, PurchaseState.Pending)))
        val store = store()
        store.refresh()
        assertFalse("pending is not Pro", store.entitlements.value.isPro)
    }

    @Test
    fun `new completed purchases are acknowledged and old ones are not asked again`() = runTest {
        gateway.purchases = Result.success(
            listOf(
                purchase("theme_vintage", acknowledged = false),
                purchase("theme_starlight", acknowledged = true),
                purchase(ProductIds.PRO_MONTHLY, PurchaseState.Pending, acknowledged = false),
            ),
        )
        store().refresh()
        assertEquals("only the completed, unacknowledged purchase", listOf("token-theme_vintage"), gateway.acknowledged)
    }

    @Test
    fun `when the store cannot be reached the cached answer keeps working for seven days`() = runTest {
        val cache = InMemoryEntitlementCache(Entitlements(true, setOf(ProductIds.PRO_MONTHLY), checkedAt = NOW))
        gateway.purchases = Result.failure(IllegalStateException("offline"))
        val store = store(cache)

        clock.nowMs = NOW + 6 * DAY
        ticks.value++
        assertFalse("the failed refresh reports it", store.refresh())
        assertTrue("six days offline is still Pro", store.entitlements.value.isPro)
        assertEquals("a failed refresh never touches the cache", 0, cache.saves)
    }

    @Test
    fun `after seven days offline Pro lapses until the store answers`() = runTest {
        val cache = InMemoryEntitlementCache(Entitlements(true, setOf(ProductIds.PRO_MONTHLY, "theme_vintage"), checkedAt = NOW))
        gateway.purchases = Result.failure(IllegalStateException("offline"))
        val store = store(cache)

        clock.nowMs = NOW + 7 * DAY + 1
        ticks.value++
        assertFalse("Pro lapses", store.entitlements.value.isPro)
        assertFalse("so does ownership", store.entitlements.value.owns("theme_vintage"))
    }

    @Test
    fun `an empty list from the store means the subscription ended`() = runTest {
        val cache = InMemoryEntitlementCache(Entitlements(true, setOf(ProductIds.PRO_MONTHLY), checkedAt = NOW))
        gateway.purchases = Result.success(emptyList())
        val store = store(cache)

        clock.nowMs = NOW + DAY
        store.refresh()
        assertFalse("the store's word beats the cache", store.entitlements.value.isPro)
    }

    @Test
    fun `buying a theme refreshes from the store and grants it`() = runTest {
        gateway.launchOutcome = PurchaseOutcome.Purchased
        gateway.purchasesAfterLaunch = listOf(purchase("theme_starlight", acknowledged = false))
        val store = store()

        val outcome = store.purchase(Activity(), "theme_starlight")

        assertEquals(PurchaseOutcome.Purchased, outcome)
        assertEquals("the purchase was started for that product", listOf("theme_starlight"), gateway.launched)
        assertTrue("granted from Play's list", store.entitlements.value.owns("theme_starlight"))
        assertEquals("and acknowledged", listOf("token-theme_starlight"), gateway.acknowledged)
    }

    @Test
    fun `a cancelled purchase grants nothing and does not even ask the store`() = runTest {
        gateway.launchOutcome = PurchaseOutcome.Cancelled
        val store = store()
        store.purchase(Activity(), ProductIds.PRO_MONTHLY)
        assertEquals("no refresh needed", 0, gateway.purchaseQueries)
        assertFalse(store.entitlements.value.isPro)
    }

    @Test
    fun `a pending purchase is reported as pending and grants nothing yet`() = runTest {
        gateway.launchOutcome = PurchaseOutcome.Pending
        gateway.purchasesAfterLaunch = listOf(purchase(ProductIds.PRO_MONTHLY, PurchaseState.Pending))
        val store = store()
        assertEquals(PurchaseOutcome.Pending, store.purchase(Activity(), ProductIds.PRO_MONTHLY))
        assertFalse(store.entitlements.value.isPro)
    }

    @Test
    fun `restore grants what Play lists and says so`() = runTest {
        gateway.purchases = Result.success(listOf(purchase(ProductIds.PRO_MONTHLY)))
        val store = store()
        assertEquals(RestoreResult.Restored, store.restore())
        assertTrue(store.entitlements.value.isPro)
    }

    @Test
    fun `restore says so when there is nothing to restore and when the store fails`() = runTest {
        val store = store()
        assertEquals(RestoreResult.NothingToRestore, store.restore())
        gateway.purchases = Result.failure(IllegalStateException("no Play"))
        assertEquals(RestoreResult.Failed, store.restore())
    }

    @Test
    fun `products are unavailable when Play knows none of them`() = runTest {
        val store = store()
        gateway.products = Result.success(emptyMap())
        store.loadProducts()
        assertEquals("not a Play install, or not created yet", ProductsState.Unavailable, store.products.value)

        gateway.products = Result.failure(IllegalStateException("no Play"))
        store.loadProducts()
        assertEquals("a billing failure is the same state", ProductsState.Unavailable, store.products.value)
    }

    @Test
    fun `products are ready once Play sells them`() = runTest {
        val pro = ProductInfo(ProductIds.PRO_MONTHLY, ProductKind.Subscription, "Mnemo Pro", "₹149.00", PaywallOffer(7, "₹149.00"))
        gateway.products = Result.success(mapOf(pro.id to pro))
        val store = store()
        store.loadProducts()
        assertEquals(ProductsState.Ready(mapOf(pro.id to pro)), store.products.value)
        assertEquals("looked up by id", pro, store.product(ProductIds.PRO_MONTHLY))
    }

    @Test
    fun `pretending to be Pro works in a debug build only`() = runTest {
        overrides.value = DebugOverrides(pretendPro = true, pretendOwned = listOf("theme_vintage"))

        val debug = store(allowPretend = true)
        assertTrue("debug build: pretend Pro", debug.entitlements.value.isPro)
        assertTrue("debug build: pretend owns the theme", debug.entitlements.value.owns("theme_vintage"))

        val release = store(allowPretend = false)
        assertFalse("release build: the override is ignored", release.entitlements.value.isPro)
        assertFalse("release build: ownership too", release.entitlements.value.owns("theme_vintage"))
    }

    @Test
    fun `a Pro day makes a free person Pro until it ends, then Pro switches off on time`() = runTest {
        val cache = InMemoryEntitlementCache()
        val store = store(cache)
        proDayUntil.value = ProDay.endFrom(NOW)

        assertTrue("Pro during the day", store.entitlements.value.isPro)
        assertEquals("the end is known for 'Pro until'", NOW + DAY, store.entitlements.value.proDayUntil)
        assertTrue("current() agrees, for a cold-started reminder", store.current().isPro)
        assertFalse("a Pro day is never written into the store's cached answer", cacheValue(cache).isPro)

        clock.nowMs = NOW + DAY + 1
        advanceTimeBy(DAY + 100)
        assertFalse("free again the moment the day is over, without a foreground tick", store.entitlements.value.isPro)
    }

    @Test
    fun `a subscriber's entitlements show no Pro day`() = runTest {
        val cache = InMemoryEntitlementCache(Entitlements(true, setOf(ProductIds.PRO_MONTHLY), checkedAt = NOW))
        val store = store(cache)
        proDayUntil.value = ProDay.endFrom(NOW)
        assertTrue("still Pro", store.entitlements.value.isPro)
        assertEquals("no 'Pro until' for a subscriber", null, store.entitlements.value.proDayUntil)
    }

    private suspend fun cacheValue(cache: InMemoryEntitlementCache): Entitlements = cache.cached.first()
}
