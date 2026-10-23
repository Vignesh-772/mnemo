package `in`.vickyapp.mnemo.ui.update

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import `in`.vickyapp.mnemo.ui.LocalAppContainer
import kotlinx.coroutines.launch

/**
 * The forced-update screen covers the Settings screen that holds the Debug menu, so a "min = 999"
 * override would lock a developer out of switching it off again. Debug builds get this way out.
 */
@Composable
fun DebugUpdateEscape() {
    val container = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    TextButton(onClick = { scope.launch { container.settings.setDebugOverrides(null) } }) {
        Text("Debug: clear the min-version override")
    }
}
