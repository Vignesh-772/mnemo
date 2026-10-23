package `in`.vickyapp.mnemo.ui.components

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable

/** Top bars sit on the page itself, not on a lighter slab: calm and paper-like (spec §7). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun mnemoTopBarColors(): TopAppBarColors = TopAppBarDefaults.topAppBarColors(
    containerColor = MaterialTheme.colorScheme.background,
    scrolledContainerColor = MaterialTheme.colorScheme.background,
)
