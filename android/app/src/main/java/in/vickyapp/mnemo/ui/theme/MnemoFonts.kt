package `in`.vickyapp.mnemo.ui.theme

import android.content.res.AssetManager
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import `in`.vickyapp.mnemo.domain.FontFiles
import `in`.vickyapp.mnemo.domain.FontIds
import `in`.vickyapp.mnemo.domain.FontSource

/**
 * Builds the bundled font families from `assets/fonts` and `assets/fonts-pro` (spec §7, M5.2). Families are
 * created once per process: loading a variable font is not free, and the theme is recomposed often.
 */
class MnemoFonts(private val assets: AssetManager) {
    private val families = mutableMapOf<String, FontFamily>()

    fun family(id: String): FontFamily = synchronized(families) {
        val resolved = FontIds.resolve(id)
        families.getOrPut(resolved) {
            when (val source = FontFiles.sources[resolved]) {
                null -> FontFamily.Default
                is FontSource.Variable -> variable(source)
                is FontSource.Static -> static(source)
            }
        }
    }

    // A variable font is one file; each weight is the same file with a different wght axis value.
    private fun variable(source: FontSource.Variable) = FontFamily(
        source.weights.map { axis ->
            Font(
                path = source.path,
                assetManager = assets,
                weight = FontWeight(axis),
                style = FontStyle.Normal,
                variationSettings = FontVariation.Settings(FontVariation.weight(axis)),
            )
        },
    )

    private fun static(source: FontSource.Static) = FontFamily(
        source.files.map { Font(it.path, assets, FontWeight(it.weight)) },
    )
}
