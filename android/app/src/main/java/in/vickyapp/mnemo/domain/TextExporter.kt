package `in`.vickyapp.mnemo.domain

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** "Export as text" (spec §4.8): one plain `.txt` with every entry, oldest first, always free. */
object TextExporter {
    private const val RULE = "────────────────────────────────"

    fun format(entries: List<Entry>, exportedAt: Instant, zone: ZoneId, locale: Locale): String {
        val dayFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale)
        val timeFormat = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
        val exportDay = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
            .format(exportedAt.atZone(zone))

        val sorted = entries.sortedWith(compareBy<Entry> { it.entryDate }.thenBy { it.createdAt })
        return buildString {
            appendLine("Mnemo export · $exportDay")
            appendLine("${sorted.size} ${if (sorted.size == 1) "memory" else "memories"}")
            for (entry in sorted) {
                appendLine()
                appendLine(RULE)
                appendEntry(entry, dayFormat, timeFormat, zone)
            }
        }
    }

    /** One entry as shareable text (spec §4.5), laid out exactly like an entry in the full export. */
    fun formatEntry(entry: Entry, zone: ZoneId, locale: Locale): String {
        val dayFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale)
        val timeFormat = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
        return buildString { appendEntry(entry, dayFormat, timeFormat, zone) }.trimEnd() + "\n"
    }

    private fun StringBuilder.appendEntry(
        entry: Entry,
        dayFormat: DateTimeFormatter,
        timeFormat: DateTimeFormatter,
        zone: ZoneId,
    ) {
        val time = timeFormat.format(Instant.ofEpochMilli(entry.createdAt).atZone(zone))
        appendLine("${dayFormat.format(entry.entryDate)} · $time")
        entry.title?.trim()?.takeIf { it.isNotEmpty() }?.let { appendLine(it) }
        val facts = buildList {
            Mood.fromValue(entry.mood)?.let { add("Mood: ${it.name.lowercase()}") }
            entry.location?.label?.let { add("Place: $it") }
            if (entry.tags.isNotEmpty()) add(entry.tags.joinToString(" ") { "#$it" })
            if (entry.starred) add("Starred")
        }
        if (facts.isNotEmpty()) appendLine(facts.joinToString(" · "))
        if (entry.audio.isNotEmpty()) {
            appendLine("Voice notes: ${entry.audio.size} (audio is not part of this file)")
        }
        val body = entry.body.trim()
        if (body.isNotEmpty()) {
            appendLine()
            appendLine(body)
        }
    }
}
