package `in`.vickyapp.mnemo.domain

object SearchQuery {
    private val separators = Regex("[^\\p{L}\\p{N}\\p{M}]+")

    /**
     * Turns what the user typed into an FTS4 MATCH expression, or null when there is nothing
     * to match. Each word becomes its own quoted prefix phrase: quoting stops words like
     * "or" or "near" being read as FTS operators, and dropping every other character means
     * no input can produce a syntax error. Marks (\p{M}) are kept so Tamil and Hindi words
     * are not cut in the middle of a syllable.
     */
    fun toMatch(raw: String): String? {
        val words = raw.split(separators).filter { it.isNotEmpty() }
        if (words.isEmpty()) return null
        return words.joinToString(" ") { "\"$it*\"" }
    }
}
