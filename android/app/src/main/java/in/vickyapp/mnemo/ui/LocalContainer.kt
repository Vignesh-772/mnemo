package `in`.vickyapp.mnemo.ui

import androidx.compose.runtime.staticCompositionLocalOf
import `in`.vickyapp.mnemo.AppContainer

/** The app's service container, for composables that need a service rather than a view model. */
val LocalAppContainer = staticCompositionLocalOf<AppContainer> { error("No AppContainer provided") }
