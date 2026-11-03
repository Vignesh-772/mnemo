package `in`.vickyapp.mnemo.domain

/** Play product ids (spec M5.1). `themes.json` holds the Play id of every exclusive theme. */
object ProductIds {
    const val PRO_MONTHLY = "pro_monthly"
    const val PRO_BASE_PLAN = "monthly"
    const val PRO_TRIAL_OFFER = "trial-7d"

    /** The product an exclusive theme is sold as, or null for a theme that is not sold. */
    fun forTheme(theme: ThemeSpec): String? =
        theme.productId?.takeIf { theme.tier == ThemeTier.Paid && it.isNotBlank() }

    fun exclusiveThemeProducts(catalog: ThemeCatalog): List<String> = catalog.themes.mapNotNull(::forTheme)

    /** The theme a product unlocks, if any. */
    fun themeFor(productId: String, catalog: ThemeCatalog): ThemeSpec? = catalog.themes.firstOrNull { forTheme(it) == productId }
}

/** What the person has paid for (spec M5.1). */
data class Entitlements(
    /** True while subscribed or in the free trial (Play keeps a grace period in its purchase list too). */
    val isPro: Boolean,
    val ownedProducts: Set<String>,
    /** When the store was last asked, in epoch milliseconds. */
    val checkedAt: Long?,
    /**
     * The end of a running Pro day (spec M5.4), when that is the reason [isPro] is true. Never saved with the
     * store's answer: only the effective entitlements carry it.
     */
    val proDayUntil: Long? = null,
) {
    fun owns(productId: String): Boolean = productId in ownedProducts

    /** An exclusive theme needs its own product, even with Pro. */
    fun owns(theme: ThemeSpec): Boolean = ProductIds.forTheme(theme)?.let(::owns) ?: false

    /**
     * The cached answer is trusted for seven days after [checkedAt] so Pro keeps working offline; after
     * that it lapses to free until the store answers again (spec M5.1). A last check that lies in the
     * future means the clock was set back, which cannot be told apart from a stale cache, so that lapses too.
     */
    fun trusted(now: Long): Entitlements {
        val checked = checkedAt ?: return FREE
        val age = now - checked
        return if (age in 0..TRUST_MS) this else FREE
    }

    /** Debug builds only: pretend to be Pro and to own some products, to test gating without a store. */
    fun withPretend(pretendPro: Boolean, pretendOwned: Set<String>): Entitlements =
        if (!pretendPro && pretendOwned.isEmpty()) {
            this
        } else {
            copy(
                isPro = isPro || pretendPro,
                ownedProducts = ownedProducts + pretendOwned + if (pretendPro) setOf(ProductIds.PRO_MONTHLY) else emptySet(),
            )
        }

    companion object {
        val FREE = Entitlements(isPro = false, ownedProducts = emptySet(), checkedAt = null)

        const val TRUST_MS = 7L * 24 * 60 * 60 * 1000
    }
}

enum class PurchaseState { Purchased, Pending, Other }

/** One purchase from Play, reduced to what the rules need, so they run without BillingClient. */
data class PurchaseRecord(
    val productId: String,
    val state: PurchaseState,
    val acknowledged: Boolean,
    val token: String,
)

object EntitlementResolver {
    /** Spec M5.1: only a completed purchase grants anything; a pending one grants nothing. */
    fun resolve(records: List<PurchaseRecord>, now: Long): Entitlements {
        val owned = records.filter { it.state == PurchaseState.Purchased }.map { it.productId }.toSet()
        return Entitlements(isPro = ProductIds.PRO_MONTHLY in owned, ownedProducts = owned, checkedAt = now)
    }

    /** Play refunds a purchase that is not acknowledged within three days, so every completed one must be. */
    fun needsAcknowledgement(records: List<PurchaseRecord>): List<PurchaseRecord> =
        records.filter { it.state == PurchaseState.Purchased && !it.acknowledged }
}
