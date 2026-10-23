package `in`.vickyapp.mnemo.backup

import `in`.vickyapp.mnemo.data.audio.AudioStore
import `in`.vickyapp.mnemo.data.settings.AppSettings
import `in`.vickyapp.mnemo.data.settings.Appearance
import `in`.vickyapp.mnemo.data.settings.SettingKeys
import `in`.vickyapp.mnemo.data.settings.SettingsRepository
import `in`.vickyapp.mnemo.domain.AudioClip
import `in`.vickyapp.mnemo.domain.Entry
import `in`.vickyapp.mnemo.domain.EntrySource
import `in`.vickyapp.mnemo.domain.Place
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** What a restore did to the diary. */
data class MergeSummary(val added: Int = 0, val updated: Int = 0, val kept: Int = 0) {
    val changed: Int get() = added + updated
}

/** The result of merging a backup into the diary, worked out before anything is written. */
class MergePlan(
    /** Entries to write, in backup order: new ones, and existing ones the backup has a newer copy of. */
    val toSave: List<Entry>,
    val summary: MergeSummary,
    /** Audio files of clips the backup's newer copy no longer has. */
    val filesToDelete: List<String>,
)

/** Between the diary and the backup's JSON model. Pure, so every rule is tested without a database. */
object BackupMapper {
    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm")

    // ---- out ----

    fun document(entries: List<Entry>, settings: AppSettings): BackupDocument = BackupDocument(
        entries = entries.map(::backupEntry),
        settings = BackupSettings(
            themeId = settings.themeId,
            fontId = settings.fontId,
            appearance = settings.appearance.wire,
            reminderEnabled = settings.reminderEnabled,
            reminderTime = settings.reminderTime.format(timeFormat),
            onThisDayEnabled = settings.onThisDayEnabled,
        ),
    )

    fun snapshot(entries: List<Entry>, settings: AppSettings, audio: AudioStore): BackupSnapshot {
        val files = buildMap {
            entries.forEach { entry -> entry.audio.filter { audio.exists(it.fileName) }.forEach { put(it.id, audio.file(it.fileName)) } }
        }
        return BackupSnapshot(document(entries, settings), files)
    }

    fun backupEntry(entry: Entry) = BackupEntry(
        id = entry.id,
        createdAt = entry.createdAt,
        updatedAt = entry.updatedAt,
        entryDate = entry.entryDate.toString(),
        title = entry.title,
        body = entry.body,
        mood = entry.mood,
        tags = entry.tags,
        location = entry.location?.let { BackupLocation(it.lat, it.lng, it.accuracyM, it.placeName, it.locality, it.country) },
        audio = entry.audio.map { BackupClip(it.id, it.fileName, it.durationMs, it.createdAt) },
        source = entry.source.wire,
        starred = entry.starred,
    )

    // ---- in ----

    /**
     * Merges a restored backup into the diary by entry id: an entry that is new is added, and one that exists is
     * replaced only when the backup's `updatedAt` is newer (spec M6). Nothing is written here; the caller saves
     * [MergePlan.toSave] in one transaction, so a failure part-way leaves the diary as it was.
     */
    fun merge(document: BackupDocument, existing: List<Entry>, zone: ZoneId = ZoneId.systemDefault()): MergePlan {
        val byId = existing.associateBy { it.id }.toMutableMap()
        // Which entry owns each clip, so a clip id is never claimed by two entries.
        val clipOwners = HashMap<String, String>()
        existing.forEach { e -> e.audio.forEach { clipOwners[it.id] = e.id } }

        val toSave = mutableListOf<Entry>()
        val filesToDelete = mutableListOf<String>()
        var added = 0
        var updated = 0
        var kept = 0
        for (incoming in document.entries) {
            if (!isUsable(incoming.id)) continue
            val local = byId[incoming.id]
            val updatedAt = incoming.updatedAt ?: incoming.createdAt
            if (local != null && updatedAt <= local.updatedAt) {
                kept++
                continue
            }
            val entry = toEntry(incoming, local, clipOwners, zone)
            if (local != null) {
                val keptIds = entry.audio.map { it.id }.toSet()
                local.audio.filter { it.id !in keptIds }.forEach {
                    filesToDelete += it.fileName
                    clipOwners.remove(it.id)
                }
                updated++
            } else {
                added++
            }
            byId[entry.id] = entry
            toSave += entry
        }
        return MergePlan(toSave, MergeSummary(added, updated, kept), filesToDelete)
    }

    private fun toEntry(incoming: BackupEntry, local: Entry?, clipOwners: MutableMap<String, String>, zone: ZoneId): Entry {
        val clips = incoming.audio.filter { isUsable(it.id) && BackupFiles.isSafeClipId(it.id) }.distinctBy { it.id }
        val audio = clips.mapNotNull { clip ->
            val owner = clipOwners[clip.id]
            if (owner != null && owner != incoming.id) return@mapNotNull null
            clipOwners[clip.id] = incoming.id
            // A clip already here keeps its file name: that is where its audio is, or will be fetched to.
            val fileName = local?.audio?.firstOrNull { it.id == clip.id }?.fileName ?: safeFileName(clip)
            AudioClip(clip.id, fileName, clip.durationMs, clip.createdAt)
        }
        return Entry(
            id = incoming.id,
            createdAt = incoming.createdAt,
            updatedAt = incoming.updatedAt ?: incoming.createdAt,
            entryDate = parseDate(incoming.entryDate) ?: Instant.ofEpochMilli(incoming.createdAt).atZone(zone).toLocalDate(),
            title = incoming.title?.ifBlank { null },
            body = incoming.body,
            mood = incoming.mood?.takeIf { it in 1..5 },
            tags = incoming.tags.filter { it.isNotBlank() }.distinct(),
            location = incoming.location?.let { Place(it.lat, it.lng, it.accuracyM, it.placeName, it.locality, it.country) },
            audio = audio,
            source = EntrySource.fromWire(incoming.source),
            starred = incoming.starred,
        )
    }

    private fun parseDate(text: String): LocalDate? = runCatching { LocalDate.parse(text) }.getOrNull()

    /** A clip's file name is used to build a path, so only a bare name is accepted from a backup. */
    fun safeFileName(clip: BackupClip): String {
        val name = clip.fileName
        val bare = name.isNotEmpty() && name.length <= 128 && '/' !in name && '\\' !in name && !name.startsWith(".")
        return if (bare) name else "${clip.id}.m4a"
    }

    private fun isUsable(id: String) = id.isNotEmpty() && id.length <= 64

    // ---- settings ----

    /**
     * Puts the backup's settings back. Each is optional, so a backup without one leaves it alone. A reminder is
     * switched on only when [allowReminders] says notifications are allowed on this phone, because the setting
     * alone would promise reminders Android would never deliver.
     */
    suspend fun apply(backed: BackupSettings, settings: SettingsRepository, allowReminders: Boolean) {
        backed.themeId?.takeIf { it.isNotBlank() }?.let { settings.set(SettingKeys.ThemeId, it) }
        backed.fontId?.takeIf { it.isNotBlank() }?.let { settings.set(SettingKeys.FontId, it) }
        backed.appearance?.let { raw -> Appearance.entries.firstOrNull { it.wire == raw } }?.let { settings.setAppearance(it) }
        backed.reminderTime?.let(SettingsRepository::parseTime)?.let { settings.setReminderTime(it) }
        backed.onThisDayEnabled?.let { settings.set(SettingKeys.OnThisDayEnabled, it) }
        backed.reminderEnabled?.let { on ->
            if (!on) settings.set(SettingKeys.ReminderEnabled, false)
            else if (allowReminders) settings.set(SettingKeys.ReminderEnabled, true)
        }
    }
}
