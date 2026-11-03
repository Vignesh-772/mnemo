package `in`.vickyapp.mnemo.ui.store

import android.app.Activity
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.vickyapp.mnemo.AppContainer
import `in`.vickyapp.mnemo.R
import `in`.vickyapp.mnemo.data.settings.SettingKeys
import `in`.vickyapp.mnemo.domain.Entitlements
import `in`.vickyapp.mnemo.domain.ProGate
import `in`.vickyapp.mnemo.domain.ProductIds
import `in`.vickyapp.mnemo.domain.ThemeIds
import `in`.vickyapp.mnemo.domain.ThemeTier
import `in`.vickyapp.mnemo.domain.ProDay
import `in`.vickyapp.mnemo.platform.ads.RewardOutcome
import `in`.vickyapp.mnemo.domain.WallpaperPolicy
import `in`.vickyapp.mnemo.platform.billing.PurchaseOutcome
import `in`.vickyapp.mnemo.ui.nav.PreviewKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PreviewState(
    val unlocked: Boolean = false,
    /** An exclusive theme is bought on its own, so it offers a price instead of "Unlock with Pro". */
    val exclusive: Boolean = false,
    val price: String? = null,
    /** "Try for 24 h" (a Pro day, spec M5.4) is offered: ads could show, so the person is not Pro. */
    val canTry: Boolean = false,
    val busy: Boolean = false,
    @StringRes val note: Int? = null,
)

/** The "live preview, then Unlock with Pro" sheet of spec M5.2, for a theme, a font, a wallpaper or a sound. */
class ProPreviewViewModel(
    private val container: AppContainer,
    private val kind: String,
    private val id: String,
) : ViewModel() {
    private val busy = MutableStateFlow(false)
    private val note = MutableStateFlow<Int?>(null)

    val state: StateFlow<PreviewState> = combine(
        container.entitlements.entitlements,
        container.entitlements.products,
        container.ads.shouldShowAds,
        busy,
        note,
    ) { entitlements, _, ads, isBusy, currentNote ->
        val theme = if (kind == PreviewKind.THEME) container.themes.find(id) else null
        val exclusive = theme?.tier == ThemeTier.Paid
        PreviewState(
            unlocked = isUnlocked(entitlements),
            exclusive = exclusive,
            price = theme?.let(ProductIds::forTheme)?.let { container.entitlements.product(it)?.formattedPrice },
            // A Pro day unlocks fonts, wallpapers and sounds as well as themes; ads only show to someone without Pro.
            canTry = ProDay.canOffer(ads),
            busy = isBusy,
            note = currentNote,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PreviewState())

    init {
        viewModelScope.launch { container.entitlements.loadProducts() }
        container.ads.prepareRewarded()
    }

    private fun isUnlocked(e: Entitlements): Boolean = when (kind) {
        PreviewKind.THEME -> id == ThemeIds.DYNAMIC || container.themes.find(id)?.let { ProGate.isThemeUnlocked(it, e) } ?: false
        PreviewKind.FONT -> ProGate.isFontUnlocked(id, e.isPro)
        PreviewKind.WALLPAPER -> ProGate.isWallpaperUnlocked(e.isPro)
        PreviewKind.SOUND -> ProGate.isSoundUnlocked(id, e, container.themes)
        else -> false
    }

    /** Makes the previewed item the active choice. Only called once it is unlocked. */
    fun apply() {
        viewModelScope.launch {
            val settings = container.settings
            when (kind) {
                PreviewKind.THEME -> settings.selectTheme(id)
                PreviewKind.FONT -> settings.set(SettingKeys.FontId, id)
                PreviewKind.WALLPAPER -> settings.set(SettingKeys.WallpaperId, id.takeIf { it in WallpaperPolicy.bundledIds || it == WallpaperPolicy.CUSTOM })
                PreviewKind.SOUND -> settings.set(SettingKeys.NotificationSoundId, id)
            }
        }
    }

    fun buy(activity: Activity, onUnavailable: () -> Unit, onDone: () -> Unit) {
        val theme = container.themes.find(id) ?: return
        val productId = ProductIds.forTheme(theme)
        val sellable = productId != null && container.entitlements.product(productId) != null
        if (!container.config.value.paywallEnabled || !sellable) {
            onUnavailable()
            return
        }
        viewModelScope.launch {
            busy.value = true
            when (container.entitlements.purchase(activity, productId!!)) {
                PurchaseOutcome.Purchased -> {
                    apply()
                    onDone()
                }
                PurchaseOutcome.Pending -> note.value = R.string.store_note_pending
                PurchaseOutcome.Cancelled -> Unit
                is PurchaseOutcome.Failed -> note.value = R.string.store_note_failed
            }
            busy.value = false
        }
    }

    /** The rewarded ad pays for a Pro day; a previewed theme is worn for that day, other items are applied. */
    fun tryForADay(activity: Activity, onDone: () -> Unit) {
        viewModelScope.launch {
            busy.value = true
            val themeId = id.takeIf { kind == PreviewKind.THEME }
            when (container.earnProDay(activity, themeId)) {
                RewardOutcome.Earned -> {
                    if (themeId == null) apply()
                    onDone()
                }
                RewardOutcome.NotEarned -> Unit
                RewardOutcome.Unavailable -> note.value = R.string.store_note_no_ad
            }
            busy.value = false
        }
    }
}
