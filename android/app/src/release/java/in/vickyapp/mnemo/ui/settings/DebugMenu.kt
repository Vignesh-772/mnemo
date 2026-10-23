package `in`.vickyapp.mnemo.ui.settings

import androidx.compose.foundation.lazy.LazyListScope
import `in`.vickyapp.mnemo.AppContainer
import `in`.vickyapp.mnemo.data.settings.AppSettings

/** Release builds have no Debug menu (spec §4.8); the settings list simply ends without it. */
@Suppress("UNUSED_PARAMETER")
fun LazyListScope.debugSection(container: AppContainer, settings: AppSettings) = Unit
