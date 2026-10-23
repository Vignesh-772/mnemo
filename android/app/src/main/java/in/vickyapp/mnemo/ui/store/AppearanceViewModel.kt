package `in`.vickyapp.mnemo.ui.store

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.vickyapp.mnemo.AppContainer
import `in`.vickyapp.mnemo.data.settings.SettingKeys
import `in`.vickyapp.mnemo.domain.AppearanceState
import `in`.vickyapp.mnemo.domain.Entitlements
import `in`.vickyapp.mnemo.domain.ProGate
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PickerState(
    val storedFontId: String = "system",
    val storedWallpaperId: String? = null,
    val storedSoundId: String? = null,
    val entitlements: Entitlements = Entitlements.FREE,
    val hasPhoto: Boolean = false,
    val effective: AppearanceState? = null,
) {
    val isPro: Boolean get() = entitlements.isPro
}

/** Feeds the font, wallpaper and sound pickers, and writes what they choose. */
class AppearanceViewModel(private val container: AppContainer) : ViewModel() {
    val state: StateFlow<PickerState> = combine(
        container.settings.settings,
        container.entitlements.entitlements,
        container.wallpapers.version,
        container.appearance,
    ) { settings, entitlements, photoVersion, appearance ->
        PickerState(
            storedFontId = settings.fontId,
            storedWallpaperId = settings.wallpaperId,
            storedSoundId = settings.notificationSoundId,
            entitlements = entitlements,
            hasPhoto = photoVersion != 0L,
            effective = appearance,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PickerState())

    fun isSoundUnlocked(id: String): Boolean = ProGate.isSoundUnlocked(id, state.value.entitlements, container.themes)

    fun setFont(id: String) {
        viewModelScope.launch { container.settings.set(SettingKeys.FontId, id) }
    }

    /** `null` follows the theme's own wallpaper. */
    fun setWallpaper(id: String?) {
        viewModelScope.launch { container.settings.set(SettingKeys.WallpaperId, id) }
    }

    /** `null` follows the theme's own sound, then the chime. */
    fun setSound(id: String?) {
        viewModelScope.launch { container.settings.set(SettingKeys.NotificationSoundId, id) }
    }

    suspend fun importPhoto(uri: Uri): Boolean = container.wallpapers.import(uri)

    fun removePhoto(wasSelected: Boolean) {
        container.wallpapers.remove()
        if (wasSelected) setWallpaper(null)
    }
}
