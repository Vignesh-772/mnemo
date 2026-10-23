package `in`.vickyapp.mnemo.ui.components

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import `in`.vickyapp.mnemo.ui.theme.pageBandColor

/**
 * Top bars sit on the page itself, not on a lighter slab: calm and paper-like (spec §7). Over a wallpaper the
 * bar takes the card surface at 92%, like every other panel there.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun mnemoTopBarColors(): TopAppBarColors {
    val container = pageBandColor()
    return TopAppBarDefaults.topAppBarColors(containerColor = container, scrolledContainerColor = container)
}
