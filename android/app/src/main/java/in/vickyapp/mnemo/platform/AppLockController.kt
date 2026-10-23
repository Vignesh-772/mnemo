package `in`.vickyapp.mnemo.platform

import `in`.vickyapp.mnemo.domain.AppLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Tracks whether the lock cover is up (spec §4.11). The decision itself is [AppLock.shouldLock];
 * this class only supplies its inputs: cold start, and how long the app was in the background.
 */
class AppLockController(private val elapsedRealtimeMs: () -> Long) {
    /** `null` until the first settings read, so the UI never flashes content it should have covered. */
    private val _locked = MutableStateFlow<Boolean?>(null)
    val locked: StateFlow<Boolean?> = _locked.asStateFlow()

    private var coldStart = true
    private var backgroundedAt: Long? = null

    /** The first time settings are known, and every later one: turning the lock off clears the cover. */
    fun onSettingsChanged(enabled: Boolean, timeoutS: Int) {
        if (!enabled) {
            _locked.value = false
            coldStart = false
        } else if (_locked.value == null) {
            _locked.value = AppLock.shouldLock(enabled = true, coldStart = coldStart, backgroundMs = 0, timeoutS = timeoutS)
            coldStart = false
        }
    }

    fun onBackground() {
        backgroundedAt = elapsedRealtimeMs()
    }

    fun onForeground(enabled: Boolean, timeoutS: Int) {
        val since = backgroundedAt ?: return
        backgroundedAt = null
        val awayMs = elapsedRealtimeMs() - since
        if (AppLock.shouldLock(enabled, coldStart = false, backgroundMs = awayMs, timeoutS = timeoutS)) {
            _locked.value = true
        }
    }

    fun unlock() {
        _locked.value = false
    }
}
