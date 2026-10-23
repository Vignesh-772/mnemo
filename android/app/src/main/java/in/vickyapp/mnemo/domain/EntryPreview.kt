package `in`.vickyapp.mnemo.domain

/** What a timeline card shows: a title and an excerpt that never repeat each other. */
data class EntryPreview(val title: String, val excerpt: String) {
    companion object {
        /**
         * "Title (or the first line)" from spec §4.2. When there is no title the first non-blank
         * line is promoted to the title and removed from the excerpt, so the card does not say
         * the same thing twice.
         */
        fun of(title: String?, body: String): EntryPreview {
            val explicit = title?.trim().orEmpty()
            if (explicit.isNotEmpty()) return EntryPreview(explicit, body.trim())

            val lines = body.lines()
            val firstIndex = lines.indexOfFirst { it.isNotBlank() }
            if (firstIndex < 0) return EntryPreview("", "")
            val rest = lines.drop(firstIndex + 1).joinToString("\n").trim()
            return EntryPreview(lines[firstIndex].trim(), rest)
        }
    }
}
