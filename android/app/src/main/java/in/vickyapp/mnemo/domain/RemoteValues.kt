package `in`.vickyapp.mnemo.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

object RemoteKeys {
    const val MIN_VERSION_ANDROID = "min_version_android"
    const val RECOMMENDED_VERSION_ANDROID = "recommended_version_android"
    const val MIN_BUILD_IOS = "min_build_ios"
    const val RECOMMENDED_BUILD_IOS = "recommended_build_ios"
    const val UPDATE_MESSAGE = "update_message"
    const val REVIEW_MIN_ENTRIES = "review_min_entries"
    const val REVIEW_MIN_DAYS = "review_min_days"
    const val REVIEW_COOLDOWN_DAYS = "review_cooldown_days"
    const val PAYWALL_ENABLED = "paywall_enabled"
    const val ADS_ENABLED = "ads_enabled"
    const val ADS_FEED_INTERVAL = "ads_feed_interval"
    const val ADS_GRACE_DAYS = "ads_grace_days"
    const val INSIGHTS_ENABLED = "insights_enabled"
    const val REMINDER_MESSAGES = "reminder_messages"
}

object ReminderMessages {
    /** Equal to the Remote Config template default (spec §6), so offline looks the same as online. */
    val FALLBACK: List<String> = listOf(
        "How was today? A line or two is enough.",
        "What made you smile today?",
        "Before the day fades, save a memory.",
        "Tell Mnemo one thing you want to remember.",
        "A quiet minute for today's story?",
    )

    /** A JSON string array; anything else (broken, empty, wrong shape) yields the built-in list. */
    fun parse(json: String?): List<String> {
        if (json.isNullOrBlank()) return FALLBACK
        val parsed = runCatching { Json.decodeFromString<List<String>>(json) }.getOrNull()
        return parsed?.map { it.trim() }?.filter { it.isNotEmpty() }?.ifEmpty { null } ?: FALLBACK
    }
}

/**
 * The Remote Config values (spec §6) with their safe defaults: every feature off, every
 * version 0. A missing or broken config therefore degrades to "nothing changes".
 */
data class RemoteValues(
    val minVersionAndroid: Int = 0,
    val recommendedVersionAndroid: Int = 0,
    val minBuildIos: Int = 0,
    val recommendedBuildIos: Int = 0,
    val updateMessage: String = "",
    val reviewMinEntries: Int = 5,
    val reviewMinDays: Int = 3,
    val reviewCooldownDays: Int = 60,
    val paywallEnabled: Boolean = false,
    val adsEnabled: Boolean = false,
    val adsFeedInterval: Int = 8,
    val adsGraceDays: Int = 3,
    val insightsEnabled: Boolean = false,
    val reminderMessages: List<String> = ReminderMessages.FALLBACK,
) {
    val reviewConfig: ReviewConfig
        get() = ReviewConfig(reviewMinEntries, reviewMinDays, reviewCooldownDays)

    /** Debug builds only (spec §6): an override beats whatever Remote Config says. */
    fun withOverrides(overrides: DebugOverrides?): RemoteValues {
        if (overrides == null) return this
        return copy(
            minVersionAndroid = overrides.minVersion ?: minVersionAndroid,
            recommendedVersionAndroid = overrides.recommendedVersion ?: recommendedVersionAndroid,
            paywallEnabled = overrides.paywallEnabled ?: paywallEnabled,
            adsEnabled = overrides.adsEnabled ?: adsEnabled,
            adsGraceDays = overrides.adsGraceDays ?: adsGraceDays,
            adsFeedInterval = overrides.adsFeedInterval ?: adsFeedInterval,
        )
    }

    companion object {
        /** The in-app defaults as raw strings: res/xml/remote_config_defaults.xml must match exactly. */
        val DEFAULT_RAW: Map<String, String> = linkedMapOf(
            RemoteKeys.MIN_VERSION_ANDROID to "0",
            RemoteKeys.RECOMMENDED_VERSION_ANDROID to "0",
            RemoteKeys.MIN_BUILD_IOS to "0",
            RemoteKeys.RECOMMENDED_BUILD_IOS to "0",
            RemoteKeys.UPDATE_MESSAGE to "",
            RemoteKeys.REVIEW_MIN_ENTRIES to "5",
            RemoteKeys.REVIEW_MIN_DAYS to "3",
            RemoteKeys.REVIEW_COOLDOWN_DAYS to "60",
            RemoteKeys.PAYWALL_ENABLED to "false",
            RemoteKeys.ADS_ENABLED to "false",
            RemoteKeys.ADS_FEED_INTERVAL to "8",
            RemoteKeys.ADS_GRACE_DAYS to "3",
            RemoteKeys.INSIGHTS_ENABLED to "false",
            RemoteKeys.REMINDER_MESSAGES to Json.encodeToString(ReminderMessages.FALLBACK),
        )

        /** Reads every key through [raw]; a value that does not parse falls back to its default, it never throws. */
        fun parse(raw: (String) -> String?): RemoteValues {
            val d = RemoteValues()
            fun int(key: String, default: Int): Int =
                raw(key)?.trim()?.toLongOrNull()?.coerceIn(0L, Int.MAX_VALUE.toLong())?.toInt() ?: default
            fun bool(key: String, default: Boolean): Boolean = when (raw(key)?.trim()?.lowercase()) {
                "1", "true", "t", "yes", "y", "on" -> true
                "0", "false", "f", "no", "n", "off" -> false
                else -> default
            }
            return RemoteValues(
                minVersionAndroid = int(RemoteKeys.MIN_VERSION_ANDROID, d.minVersionAndroid),
                recommendedVersionAndroid = int(RemoteKeys.RECOMMENDED_VERSION_ANDROID, d.recommendedVersionAndroid),
                minBuildIos = int(RemoteKeys.MIN_BUILD_IOS, d.minBuildIos),
                recommendedBuildIos = int(RemoteKeys.RECOMMENDED_BUILD_IOS, d.recommendedBuildIos),
                updateMessage = raw(RemoteKeys.UPDATE_MESSAGE)?.trim().orEmpty(),
                reviewMinEntries = int(RemoteKeys.REVIEW_MIN_ENTRIES, d.reviewMinEntries),
                reviewMinDays = int(RemoteKeys.REVIEW_MIN_DAYS, d.reviewMinDays),
                reviewCooldownDays = int(RemoteKeys.REVIEW_COOLDOWN_DAYS, d.reviewCooldownDays),
                paywallEnabled = bool(RemoteKeys.PAYWALL_ENABLED, d.paywallEnabled),
                adsEnabled = bool(RemoteKeys.ADS_ENABLED, d.adsEnabled),
                adsFeedInterval = int(RemoteKeys.ADS_FEED_INTERVAL, d.adsFeedInterval),
                adsGraceDays = int(RemoteKeys.ADS_GRACE_DAYS, d.adsGraceDays),
                insightsEnabled = bool(RemoteKeys.INSIGHTS_ENABLED, d.insightsEnabled),
                reminderMessages = ReminderMessages.parse(raw(RemoteKeys.REMINDER_MESSAGES)),
            )
        }
    }
}

/**
 * The Debug menu's overrides (spec §4.8); null means "leave Remote Config alone". The last two pretend to be
 * Pro and to own exclusive themes, so the gating can be smoke-tested without a store.
 */
@Serializable
data class DebugOverrides(
    val minVersion: Int? = null,
    val recommendedVersion: Int? = null,
    val paywallEnabled: Boolean? = null,
    val adsEnabled: Boolean? = null,
    val adsGraceDays: Int? = null,
    val adsFeedInterval: Int? = null,
    val pretendPro: Boolean = false,
    val pretendOwned: List<String> = emptyList(),
    /** Spec §12: take the below-API-33 voice path (record, then Whisper) on a newer phone. */
    val legacyVoicePath: Boolean = false,
) {
    fun encode(): String = Json.encodeToString(serializer(), this)

    companion object {
        fun decode(json: String?): DebugOverrides? =
            if (json.isNullOrBlank()) null else runCatching { Json.decodeFromString<DebugOverrides>(json) }.getOrNull()
    }
}
