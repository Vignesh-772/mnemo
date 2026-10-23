package `in`.vickyapp.mnemo.domain

import java.time.LocalDate

/** The editor's working copy of an entry. */
data class EntryDraft(
    val id: String? = null,
    val createdAt: Long? = null,
    val entryDate: LocalDate,
    val title: String = "",
    val body: String = "",
    val mood: Int? = null,
    val tags: List<String> = emptyList(),
    val location: Place? = null,
    val audio: List<AudioClip> = emptyList(),
    val source: EntrySource = EntrySource.Typed,
    val starred: Boolean = false,
) {
    /**
     * Spec §4.3: back "silently discards an empty one". Location is deliberately not
     * counted: auto-location fills it the moment the editor opens, and that alone must
     * never turn an untouched editor into a saved entry.
     */
    val isEmpty: Boolean
        get() = title.isBlank() && body.isBlank() && tags.isEmpty() && mood == null && audio.isEmpty()

    companion object {
        fun from(entry: Entry) = EntryDraft(
            id = entry.id,
            createdAt = entry.createdAt,
            entryDate = entry.entryDate,
            title = entry.title.orEmpty(),
            body = entry.body,
            mood = entry.mood,
            tags = entry.tags,
            location = entry.location,
            audio = entry.audio,
            source = entry.source,
            starred = entry.starred,
        )
    }
}

object Paragraphs {
    /** Spec §4.4: a dictated transcript is appended to the body as a new paragraph. */
    fun append(body: String, text: String): String {
        val addition = text.trim()
        if (addition.isEmpty()) return body
        return if (body.isBlank()) addition else body.trimEnd() + "\n\n" + addition
    }
}

/** Recording length limits (spec §4.4): 3 minutes free, 30 with Pro (M5). */
object VoiceLimits {
    const val FREE_MS = 3L * 60 * 1000
    const val PRO_MS = 30L * 60 * 1000

    fun maxDurationMs(isPro: Boolean): Long = if (isPro) PRO_MS else FREE_MS
}
