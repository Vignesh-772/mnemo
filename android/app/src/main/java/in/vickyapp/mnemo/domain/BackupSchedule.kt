package `in`.vickyapp.mnemo.domain

/** How often the backup runs by itself (spec M6). Weekly is the default. */
enum class BackupFrequency(val wire: String, val intervalMs: Long?) {
    Daily("daily", 24L * HOUR_MS),
    Weekly("weekly", 7L * 24 * HOUR_MS),
    Off("off", null);

    companion object {
        val DEFAULT = Weekly

        fun fromWire(value: String?): BackupFrequency = entries.firstOrNull { it.wire == value } ?: DEFAULT
    }
}

private const val HOUR_MS = 60L * 60 * 1000

/** When a backup is due. Pure, so the rules are tested without a clock or a network. */
object BackupSchedule {
    /** After a failed attempt the app waits this long before trying again, so an offline phone does not retry at every chance. */
    const val RETRY_DELAY_MS = 30L * 60 * 1000

    /** The earliest the periodic job is asked to start after it is (re)scheduled. */
    const val MINIMUM_LEAD_MS = 15L * 60 * 1000

    fun isDue(frequency: BackupFrequency, lastSuccessAt: Long?, lastFailureAt: Long?, now: Long): Boolean {
        val interval = frequency.intervalMs ?: return false
        if (lastFailureAt != null && now - lastFailureAt < RETRY_DELAY_MS) return false
        if (lastSuccessAt == null) return true
        return now - lastSuccessAt >= interval
    }

    /** How long to wait before the periodic job first runs, or null when backups are off. */
    fun initialDelayMs(frequency: BackupFrequency, lastSuccessAt: Long?, now: Long): Long? {
        val interval = frequency.intervalMs ?: return null
        val due = lastSuccessAt?.plus(interval) ?: now
        return maxOf(due - now, MINIMUM_LEAD_MS)
    }
}
