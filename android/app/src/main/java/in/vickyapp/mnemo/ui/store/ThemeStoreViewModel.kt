package `in`.vickyapp.mnemo.ui.store

import android.app.Activity
import android.os.Build
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.vickyapp.mnemo.AppContainer
import `in`.vickyapp.mnemo.R
import `in`.vickyapp.mnemo.data.settings.SettingKeys
import `in`.vickyapp.mnemo.domain.ProGate
import `in`.vickyapp.mnemo.domain.ProductIds
import `in`.vickyapp.mnemo.domain.ThemeIds
import `in`.vickyapp.mnemo.domain.ThemeSelection
import `in`.vickyapp.mnemo.domain.ThemeSpec
import `in`.vickyapp.mnemo.domain.ThemeTier
import `in`.vickyapp.mnemo.domain.ThemeTrial
import `in`.vickyapp.mnemo.platform.billing.ProductsState
import `in`.vickyapp.mnemo.platform.billing.PurchaseOutcome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One theme in the store. [theme] is null for the Android-only Dynamic theme, which is not in themes.json. */
data class ThemeCard(
    val id: String,
    val theme: ThemeSpec?,
    val unlocked: Boolean,
    val inUse: Boolean,
    val onTrial: Boolean,
    /** The price of an exclusive theme that Play can sell right now. */
    val price: String?,
)

data class StoreNote(@StringRes val res: Int, val arg: String? = null)

data class ThemeStoreState(
    val free: List<ThemeCard> = emptyList(),
    val pro: List<ThemeCard> = emptyList(),
    val exclusive: List<ThemeCard> = emptyList(),
    val isPro: Boolean = false,
    /** "Try for 24 h" is offered: ads are on and the person is not Pro (spec M5.4). */
    val canTry: Boolean = false,
    val trial: ThemeTrial? = null,
    val busyId: String? = null,
    val note: StoreNote? = null,
)

class ThemeStoreViewModel(private val container: AppContainer) : ViewModel() {
    private val catalog = container.themes
    private val busy = MutableStateFlow<String?>(null)
    private val note = MutableStateFlow<StoreNote?>(null)

    val state: StateFlow<ThemeStoreState> = combine(
        container.settings.settings,
        container.entitlements.entitlements,
        container.entitlements.products,
        container.ads.shouldShowAds,
        combine(busy, note) { b, n -> b to n },
    ) { settings, entitlements, products, ads, (busyId, currentNote) ->
        val now = container.clock.millis()
        val effectiveId = ThemeSelection.effectiveThemeId(
            settings.themeId, settings.themeTrial, entitlements, catalog, now, dynamicAvailable(),
        )

        fun card(theme: ThemeSpec): ThemeCard {
            val unlocked = ProGate.isThemeUnlocked(theme, entitlements)
            val price = ProductIds.forTheme(theme)?.let { (products as? ProductsState.Ready)?.products?.get(it)?.formattedPrice }
            return ThemeCard(
                id = theme.id,
                theme = theme,
                unlocked = unlocked,
                inUse = effectiveId == theme.id,
                onTrial = ThemeSelection.isOnTrial(theme.id, settings.themeTrial, entitlements, catalog, now),
                price = price,
            )
        }

        val dynamic = if (dynamicAvailable()) {
            listOf(ThemeCard(ThemeIds.DYNAMIC, null, unlocked = true, inUse = effectiveId == ThemeIds.DYNAMIC, onTrial = false, price = null))
        } else {
            emptyList()
        }
        ThemeStoreState(
            free = dynamic + catalog.themes.filter { it.tier == ThemeTier.Free }.map(::card),
            pro = catalog.themes.filter { it.tier == ThemeTier.Pro }.map(::card),
            exclusive = catalog.themes.filter { it.tier == ThemeTier.Paid }.map(::card),
            isPro = entitlements.isPro,
            canTry = ads && !entitlements.isPro,
            trial = settings.themeTrial?.takeIf { it.isActive(now) },
            busyId = busyId,
            note = currentNote,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ThemeStoreState())

    init {
        viewModelScope.launch { container.entitlements.loadProducts() }
        container.ads.prepareRewarded()
    }

    private fun dynamicAvailable() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    fun select(card: ThemeCard) {
        viewModelScope.launch { container.settings.set(SettingKeys.ThemeId, card.id) }
    }

    /** Buying goes through Play; while the paywall is off, or Play cannot sell it yet, it is the "coming soon" sheet. */
    fun buy(activity: Activity, card: ThemeCard, onUnavailable: () -> Unit) {
        val theme = card.theme ?: return
        val productId = ProductIds.forTheme(theme)
        val sellable = productId != null && container.entitlements.product(productId) != null
        if (!container.config.value.paywallEnabled || !sellable) {
            onUnavailable()
            return
        }
        viewModelScope.launch {
            busy.value = card.id
            when (container.entitlements.purchase(activity, productId!!)) {
                PurchaseOutcome.Purchased -> {
                    select(card)
                    note.value = StoreNote(R.string.store_note_owned, theme.name)
                }
                PurchaseOutcome.Pending -> note.value = StoreNote(R.string.store_note_pending)
                PurchaseOutcome.Cancelled -> Unit
                is PurchaseOutcome.Failed -> note.value = StoreNote(R.string.store_note_failed)
            }
            busy.value = null
        }
    }

    /** The rewarded ad pays for a day with the theme (spec M5.4). */
    fun tryForADay(activity: Activity, card: ThemeCard) {
        viewModelScope.launch {
            busy.value = card.id
            if (container.ads.showRewarded(activity)) {
                container.settings.startThemeTrial(ThemeTrial.start(card.id, container.clock.millis()))
                note.value = null
            } else {
                note.value = StoreNote(R.string.store_note_no_ad)
            }
            busy.value = null
        }
    }
}
