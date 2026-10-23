package `in`.vickyapp.mnemo.ui.theme

import android.content.res.AssetManager
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight

/**
 * Builds the bundled font families from `assets/fonts` (spec §7). Families are created once
 * per process: loading a variable font is not free, and the theme is recomposed often.
 */
class MnemoFonts(private val assets: AssetManager) {
    private val families = mutableMapOf<String, FontFamily>()

    fun family(id: String): FontFamily = synchronized(families) {
        families.getOrPut(FontIds.resolve(id)) {
            when (FontIds.resolve(id)) {
                FontIds.LORA -> lora()
                FontIds.ATKINSON -> atkinson()
                else -> FontFamily.Default
            }
        }
    }

    // Lora ships as one variable file; each weight is the same file with a different wght axis value.
    private fun lora() = FontFamily(
        listOf(
            FontWeight.Normal to 400,
            FontWeight.Medium to 500,
            FontWeight.SemiBold to 600,
            FontWeight.Bold to 700,
        ).map { (weight, axis) ->
            Font(
                path = "fonts/Lora[wght].ttf",
                assetManager = assets,
                weight = weight,
                style = FontStyle.Normal,
                variationSettings = FontVariation.Settings(FontVariation.weight(axis)),
            )
        },
    )

    private fun atkinson() = FontFamily(
        Font("fonts/AtkinsonHyperlegible-Regular.ttf", assets, FontWeight.Normal),
        Font("fonts/AtkinsonHyperlegible-Regular.ttf", assets, FontWeight.Medium),
        Font("fonts/AtkinsonHyperlegible-Bold.ttf", assets, FontWeight.SemiBold),
        Font("fonts/AtkinsonHyperlegible-Bold.ttf", assets, FontWeight.Bold),
    )
}
