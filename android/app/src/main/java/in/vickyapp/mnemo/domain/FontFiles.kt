package `in`.vickyapp.mnemo.domain

/** How a journal font reaches the screen: one variable file driven by its weight axis, or static files. */
sealed interface FontSource {
    /** One `[wght]` file; each weight is the same file at a different axis value. */
    data class Variable(val path: String, val weights: List<Int> = listOf(400, 500, 600, 700)) : FontSource

    /** Separate files per weight. A font with only a regular file gets its bold synthesised by the platform. */
    data class Static(val files: List<StaticFile>) : FontSource
}

data class StaticFile(val path: String, val weight: Int)

/** Where every bundled font lives under `assets/` (they are copied from `shared-assets/fonts*` by the build). */
object FontFiles {
    private fun regularOnly(path: String) = FontSource.Static(listOf(StaticFile(path, 400)))

    val sources: Map<String, FontSource> = mapOf(
        FontIds.LORA to FontSource.Variable("fonts/Lora[wght].ttf"),
        FontIds.ATKINSON to FontSource.Static(
            listOf(
                StaticFile("fonts/AtkinsonHyperlegible-Regular.ttf", 400),
                StaticFile("fonts/AtkinsonHyperlegible-Bold.ttf", 700),
            ),
        ),
        "fraunces" to FontSource.Variable("fonts-pro/Fraunces[SOFT,WONK,opsz,wght].ttf"),
        "literata" to FontSource.Variable("fonts-pro/Literata[opsz,wght].ttf"),
        "ebgaramond" to FontSource.Variable("fonts-pro/EBGaramond[wght].ttf"),
        "nunito" to FontSource.Variable("fonts-pro/Nunito[wght].ttf"),
        "caveat" to FontSource.Variable("fonts-pro/Caveat[wght].ttf"),
        "kalam" to regularOnly("fonts-pro/Kalam-Regular.ttf"),
        "patrickhand" to regularOnly("fonts-pro/PatrickHand-Regular.ttf"),
        "courierprime" to FontSource.Static(
            listOf(StaticFile("fonts-pro/CourierPrime-Regular.ttf", 400), StaticFile("fonts-pro/CourierPrime-Bold.ttf", 700)),
        ),
    )

    /** Names for the pickers. `system` is named by a string resource, so it is not here. */
    val displayNames: Map<String, String> = mapOf(
        FontIds.LORA to "Lora",
        FontIds.ATKINSON to "Atkinson Hyperlegible",
        "fraunces" to "Fraunces",
        "literata" to "Literata",
        "ebgaramond" to "EB Garamond",
        "nunito" to "Nunito",
        "caveat" to "Caveat",
        "kalam" to "Kalam",
        "patrickhand" to "Patrick Hand",
        "courierprime" to "Courier Prime",
    )

    fun paths(): List<String> = sources.values.flatMap {
        when (it) {
            is FontSource.Variable -> listOf(it.path)
            is FontSource.Static -> it.files.map(StaticFile::path)
        }
    }
}
