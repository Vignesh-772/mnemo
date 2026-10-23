package `in`.vickyapp.mnemo.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.vickyapp.mnemo.AppContainer
import `in`.vickyapp.mnemo.BuildConfig
import `in`.vickyapp.mnemo.data.settings.AppSettings
import `in`.vickyapp.mnemo.data.settings.SettingKeys
import `in`.vickyapp.mnemo.domain.OnboardingDecider
import `in`.vickyapp.mnemo.domain.UpdateDecision
import `in`.vickyapp.mnemo.domain.UpdatePolicy
import `in`.vickyapp.mnemo.ui.nav.Route
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalTime

/** Everything the root of the UI decides between: onboarding, the diary, the lock cover, an update gate. */
data class RootState(
    val settings: AppSettings,
    val showOnboarding: Boolean,
    val locked: Boolean,
    val update: UpdateDecision,
    val updateMessage: String,
)

class RootViewModel(private val container: AppContainer) : ViewModel() {
    /** `null` until settings, the database and the lock decision are all known: the splash screen waits for it. */
    val state: StateFlow<RootState?> = combine(
        container.settings.settings,
        container.entries.observeCount(),
        container.config,
        container.appLock.locked,
        container.foregrounds,
    ) { settings, entryCount, config, locked, _ ->
        if (locked == null) {
            null
        } else {
            RootState(
                settings = settings,
                showOnboarding = OnboardingDecider.shouldShow(settings.onboardingCompleted, entryCount, settings.restored),
                locked = locked,
                update = UpdatePolicy.decide(
                    current = BuildConfig.VERSION_CODE,
                    min = config.minVersionAndroid,
                    recommended = config.recommendedVersionAndroid,
                    softPromptAt = settings.updateSoftPromptAt,
                    now = container.clock.millis(),
                ),
                updateMessage = config.updateMessage,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val deepLinkChannel = Channel<Route>(Channel.BUFFERED)

    /** Destinations requested from outside the UI, such as a tap on the reminder notification. */
    val deepLinks = deepLinkChannel.receiveAsFlow()

    fun openEditor() {
        deepLinkChannel.trySend(Route.Editor())
    }

    /** Both Skip and the last button end here (spec §4.1); [reminderTime] is set only if the user opted in. */
    fun finishOnboarding(reminderTime: LocalTime?) {
        viewModelScope.launch {
            if (reminderTime != null) {
                container.settings.set(SettingKeys.ReminderEnabled, true)
                container.settings.setReminderTime(reminderTime)
            }
            container.settings.set(SettingKeys.OnboardingCompleted, true)
        }
    }

    /** "Later" on the soft-update prompt: ask again in three days (spec §4.10). */
    fun snoozeSoftUpdate() {
        viewModelScope.launch { container.settings.set(SettingKeys.UpdateSoftPromptAt, container.clock.millis()) }
    }

    fun unlock() = container.appLock.unlock()
}
