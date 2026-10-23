package `in`.vickyapp.mnemo.domain

/** One pricing phase of a Play subscription offer, as the billing library reports it. */
data class PricingPhase(
    val priceMicros: Long,
    val formattedPrice: String,
    /** ISO 8601, for example `P1W` or `P1M`. */
    val billingPeriod: String,
)

/** What the paywall's button says (spec M5.3): a free trial then the price, or just the price. */
data class PaywallOffer(val trialDays: Int?, val recurringPrice: String) {
    val hasTrial: Boolean get() = trialDays != null
}

object PaywallOffers {
    /**
     * The phases of the best offer, in order. A leading free phase is the trial; the last phase is the price
     * that recurs. Null when there is nothing sensible to show, which the paywall treats as "not available".
     */
    fun from(phases: List<PricingPhase>): PaywallOffer? {
        val recurring = phases.lastOrNull()?.takeIf { it.priceMicros > 0 && it.formattedPrice.isNotBlank() } ?: return null
        val trial = phases.firstOrNull { it.priceMicros == 0L }
        val trialDays = trial?.let { Iso8601Period.days(it.billingPeriod) }?.takeIf { it > 0 }
        return PaywallOffer(trialDays, recurring.formattedPrice)
    }
}

object Iso8601Period {
    private val pattern = Regex("^P(?:(\\d+)Y)?(?:(\\d+)M)?(?:(\\d+)W)?(?:(\\d+)D)?$")

    /** Whole days in a period such as `P1W` (7), `P3D` (3) or `P1M` (30); null if it does not parse. */
    fun days(period: String): Int? {
        val m = pattern.matchEntire(period) ?: return null
        val (years, months, weeks, days) = m.destructured
        if (years.isEmpty() && months.isEmpty() && weeks.isEmpty() && days.isEmpty()) return null
        return (years.toIntOrNull() ?: 0) * 365 + (months.toIntOrNull() ?: 0) * 30 + (weeks.toIntOrNull() ?: 0) * 7 + (days.toIntOrNull() ?: 0)
    }
}
