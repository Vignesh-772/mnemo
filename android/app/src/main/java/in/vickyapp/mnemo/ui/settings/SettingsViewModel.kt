package `in`.vickyapp.mnemo.ui.settings

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.vickyapp.mnemo.AppContainer
import `in`.vickyapp.mnemo.data.settings.AppSettings
import `in`.vickyapp.mnemo.data.settings.Appearance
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

    /** Whether locked controls open the paywall (true) or a "coming soon" sheet (false), per Remote Config. */
    val paywallEnabled: StateFlow<Boolean> = container.config.map { it.paywallEnabled }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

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
