package `in`.vickyapp.mnemo.ui.settings

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.vickyapp.mnemo.AppContainer
import `in`.vickyapp.mnemo.data.settings.AppSettings
import `in`.vickyapp.mnemo.data.settings.Appearance
import `in`.vickyapp.mnemo.domain.AppearanceState
import `in`.vickyapp.mnemo.platform.Sharing
import `in`.vickyapp.mnemo.voice.SupportedLocales
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalTime

class SettingsViewModel(private val container: AppContainer) : ViewModel() {
    val settings: StateFlow<AppSettings> = container.settings.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), container.settingsState.value ?: AppSettings())

    /** How the app looks and sounds right now: the Appearance rows show these names rather than raw settings. */
    val appearance: StateFlow<AppearanceState?> = container.appearance

    /** Google's consent rules ask for a way back into the ad choice, in the regions where a form was shown. */
    val adPrivacyOptionsRequired: StateFlow<Boolean> = container.ads.privacyOptionsRequired

    val isPro: StateFlow<Boolean> = container.entitlements.entitlements.map { it.isPro }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Below API 33 a kept recording is written down by Whisper after Stop (spec §4.4, §12). */
    val transcribesAfterStop: Boolean get() = container.voice.transcribesAfterStop
    val whisperModel = container.whisperModel.state

    fun downloadWhisperModel() = container.whisperModel.download()

    fun deleteWhisperModel() = container.whisperModel.delete()

    /** The end of a running Pro day, for "Pro until …" (spec M5.4). */
    val proDayUntil: StateFlow<Long?> = container.entitlements.entitlements.map { it.proDayUntil }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _locales = MutableStateFlow<List<String>>(emptyList())
    val locales: StateFlow<List<String>> = _locales.asStateFlow()

    fun <T> set(key: Preferences.Key<T>, value: T?) {
        viewModelScope.launch { container.settings.set(key, value) }
    }

    fun setReminderTime(time: LocalTime) {
        viewModelScope.launch { container.settings.setReminderTime(time) }
    }

    fun setAppearance(value: Appearance) {
        viewModelScope.launch { container.settings.setAppearance(value) }
    }

    fun loadLocales(context: Context) {
        viewModelScope.launch { _locales.value = SupportedLocales.load(context, settings.value.voiceLocale) }
    }

    /** "Export as text": always free (spec §4.8). */
    fun exportText(context: Context) {
        viewModelScope.launch { Sharing.exportAsText(context, container.entries.all(), container.clock) }
    }
}
