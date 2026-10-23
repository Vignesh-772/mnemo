package `in`.vickyapp.mnemo.domain

object Tags {
    const val MAX_LENGTH = 32

    /**
     * Spec §3: tags are lowercase with no '#'. Inner whitespace becomes '-' so the stored
     * form never contains a space, which lets the search index join tags with spaces and
     * split them back without loss. Returns null for input with nothing left.
     */
    fun normalize(raw: String): String? {
        val cleaned = raw.trim()
            .trimStart('#')
            .trim()
            .lowercase()
            .replace(Regex("\\s+"), "-")
            .replace(Regex("[^\\p{L}\\p{N}\\p{M}_-]"), "")
            .trim('-')
            .take(MAX_LENGTH)
            .trim('-')
        return cleaned.ifEmpty { null }
    }

    /** Adds [raw] to [tags] when it normalises to something new; keeps insertion order. */
    fun add(tags: List<String>, raw: String): List<String> {
        val tag = normalize(raw) ?: return tags
        return if (tag in tags) tags else tags + tag
    }

    /** Several tags typed at once, separated by commas: "family, food" adds both. */
    fun addAll(tags: List<String>, raw: String): List<String> =
        raw.split(',').fold(tags) { acc, part -> add(acc, part) }
}
