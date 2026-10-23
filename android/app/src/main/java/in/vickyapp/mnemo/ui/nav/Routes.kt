package `in`.vickyapp.mnemo.ui.nav

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import `in`.vickyapp.mnemo.R
import kotlinx.serialization.Serializable

/** Type-safe Navigation Compose destinations. */
@Serializable
sealed interface Route {
    @Serializable data object Timeline : Route
    @Serializable data object Calendar : Route
    @Serializable data object Search : Route
    @Serializable data object Settings : Route

    /** [entryId] null means a new entry; [date] pre-sets its day; [speak] opens the voice sheet at once. */
    @Serializable data class Editor(val entryId: String? = null, val date: String? = null, val speak: Boolean = false) : Route

    @Serializable data class Detail(val entryId: String) : Route
    @Serializable data object Paywall : Route
    @Serializable data object Licenses : Route

    // M6: the encrypted Drive backup, and restoring from it.
    @Serializable data object Backup : Route
    @Serializable data object Restore : Route

    // M5: the store, the pickers, and the live preview of whatever is locked.
    @Serializable data object ThemeStore : Route
    @Serializable data object FontPicker : Route
    @Serializable data object WallpaperPicker : Route
    @Serializable data object SoundPicker : Route

    /** What a locked item looks like applied to a sample entry. [kind] is one of [PreviewKind]. */
    @Serializable data class ProPreview(val kind: String, val id: String) : Route
}

/** The four bottom-navigation destinations of spec §4. */
enum class TopLevel(val route: Route, @StringRes val label: Int, @DrawableRes val icon: Int) {
    Timeline(Route.Timeline, R.string.nav_timeline, R.drawable.ic_menu_book),
    Calendar(Route.Calendar, R.string.nav_calendar, R.drawable.ic_calendar_month),
    Search(Route.Search, R.string.nav_search, R.drawable.ic_search),
    Settings(Route.Settings, R.string.nav_settings, R.drawable.ic_settings),
}

/** The kinds of locked item a [Route.ProPreview] can show (spec M5.2). */
object PreviewKind {
    const val THEME = "theme"
    const val FONT = "font"
    const val WALLPAPER = "wallpaper"
    const val SOUND = "sound"
}
