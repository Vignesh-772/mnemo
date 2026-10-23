package `in`.vickyapp.mnemo.domain

object PlaceNames {
    /** Open Location Codes ("plus codes") such as `37JJ+GGW`: the geocoder falls back to one when it knows no name. */
    private val plusCode = Regex("^[0-9A-Z]{2,8}\\+[0-9A-Z]{0,4}$")

    /** Two letters in a row: rules out house numbers like "15/7" and "12A". */
    private val word = Regex("\\p{L}{2,}")

    /** Whether a geocoder's name for a spot reads as a place a person would say, not a number or a code. */
    fun isUsable(name: String?): Boolean {
        val trimmed = name?.trim().orEmpty()
        return trimmed.isNotEmpty() && !plusCode.matches(trimmed) && word.containsMatchIn(trimmed)
    }

    /** The first usable candidate that does not just repeat [locality], or null. */
    fun pick(candidates: List<String?>, locality: String?): String? =
        candidates.firstOrNull { isUsable(it) && it?.trim() != locality?.trim() }?.trim()
}
