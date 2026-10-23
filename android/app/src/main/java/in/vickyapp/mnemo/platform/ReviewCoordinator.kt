package `in`.vickyapp.mnemo.platform

import android.app.Activity
import android.content.Context
import com.google.android.play.core.review.ReviewManagerFactory
import com.google.android.play.core.ktx.launchReview
import com.google.android.play.core.ktx.requestReview
import `in`.vickyapp.mnemo.data.EntryRepository
import `in`.vickyapp.mnemo.data.settings.SettingKeys
import `in`.vickyapp.mnemo.data.settings.SettingsRepository
import `in`.vickyapp.mnemo.domain.RemoteValues
import `in`.vickyapp.mnemo.domain.ReviewPolicy
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import java.time.Clock

/**
 * The native in-app review prompt (spec §5), never a custom "rate us" screen: App Store
 * guideline 5.6.1 and the Play policy both forbid pre-screening users. Call it right after a
 * successful save, and only then.
 */
class ReviewCoordinator(
    private val context: Context,
    private val settings: SettingsRepository,
    private val entries: EntryRepository,
    private val config: StateFlow<RemoteValues>,
    private val crashMarker: CrashMarker,
    private val clock: Clock,
) {
    suspend fun maybePrompt(activity: Activity) {
        val current = settings.settings.first()
        val now = clock.millis()
        val due = ReviewPolicy.shouldPrompt(
            now = now,
            entryCount = entries.count(),
            firstLaunchAt = current.firstLaunchAt,
            lastPromptAt = current.reviewLastPromptAt,
            crashedThisSession = crashMarker.crashedLastRun,
            cfg = config.value.reviewConfig,
        )
        if (!due) return

        // Stored before the call: Play decides whether a dialog appears and never says, so the
        // cooldown has to start now or a quota-limited prompt would be retried on every save.
        settings.set(SettingKeys.ReviewLastPromptAt, now)
        runCatching {
            val manager = ReviewManagerFactory.create(context)
            val info = manager.requestReview()
            manager.launchReview(activity, info)
        }
    }
}
