package `in`.vickyapp.mnemo.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/**
 * The type scale of spec §7: headings and entry titles in the display font, everything else
 * in the body font. Sizes are in sp, so they follow the user's font scale.
 */
fun mnemoTypography(display: FontFamily, body: FontFamily): Typography {
    fun style(family: FontFamily, size: Int, line: Int, weight: FontWeight = FontWeight.Normal, tracking: TextUnit = 0.sp) =
        TextStyle(fontFamily = family, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = tracking)

    return Typography(
        displayLarge = style(display, 44, 52),
        displayMedium = style(display, 36, 44),
        displaySmall = style(display, 30, 38),
        headlineLarge = style(display, 28, 36, FontWeight.SemiBold),
        headlineMedium = style(display, 24, 32, FontWeight.SemiBold),
        headlineSmall = style(display, 21, 28, FontWeight.SemiBold),
        titleLarge = style(display, 20, 28, FontWeight.SemiBold),
        titleMedium = style(display, 17, 24, FontWeight.SemiBold),
        titleSmall = style(body, 14, 20, FontWeight.Medium, 0.1.sp),
        // 17 sp on a 1.5 line height (26 sp), the reading size of spec §7.
        bodyLarge = style(body, 17, 26),
        bodyMedium = style(body, 15, 22),
        bodySmall = style(body, 13, 18),
        labelLarge = style(body, 14, 20, FontWeight.Medium, 0.1.sp),
        labelMedium = style(body, 12, 16, FontWeight.Medium, 0.5.sp),
        labelSmall = style(body, 11, 16, FontWeight.Medium, 0.5.sp),
    )
}
