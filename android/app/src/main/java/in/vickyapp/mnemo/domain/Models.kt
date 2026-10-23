package `in`.vickyapp.mnemo.domain

import java.time.LocalDate

enum class EntrySource(val wire: String) {
    Typed("typed"),
    Voice("voice");

    companion object {
        fun fromWire(value: String?): EntrySource = entries.firstOrNull { it.wire == value } ?: Typed
    }
}

/** The five moods of spec §3. [value] is what is stored; the emoji is only ever decoration. */
enum class Mood(val value: Int, val emoji: String) {
    Great(5, "😄"),
    Good(4, "🙂"),
    Okay(3, "😐"),
    Low(2, "😔"),
    Bad(1, "😢");

    companion object {
        fun fromValue(value: Int?): Mood? = entries.firstOrNull { it.value == value }

        /** Average of several entries' moods, e.g. for a calendar day, or null when none has one. */
        fun average(values: List<Int?>): Mood? {
            val present = values.filterNotNull()
            if (present.isEmpty()) return null
            return fromValue(Math.round(present.average()).toInt().coerceIn(1, 5))
        }
    }
}

data class Place(
    val lat: Double,
    val lng: Double,
    val accuracyM: Float? = null,
    val placeName: String? = null,
    val locality: String? = null,
    val country: String? = null,
) {
    /** "placeName · locality" as the chip shows it; whichever part exists when only one does. */
    val label: String?
        get() = listOfNotNull(placeName, locality)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(" · ")
            .ifEmpty { null }
}

data class AudioClip(
    val id: String,
    val fileName: String,
    val durationMs: Long,
    val createdAt: Long,
)

data class Entry(
    val id: String,
    val createdAt: Long,
    val updatedAt: Long,
    val entryDate: LocalDate,
    val title: String?,
    val body: String,
    val mood: Int?,
    val tags: List<String>,
    val location: Place?,
    val audio: List<AudioClip>,
    val source: EntrySource,
    val starred: Boolean,
)
