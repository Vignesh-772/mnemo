package `in`.vickyapp.mnemo.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import `in`.vickyapp.mnemo.AppContainer
import `in`.vickyapp.mnemo.R
import `in`.vickyapp.mnemo.domain.UpdateDecision
import `in`.vickyapp.mnemo.platform.openStoreListing
import `in`.vickyapp.mnemo.backup.RestoreSource
import `in`.vickyapp.mnemo.ui.backup.BackupScreen
import `in`.vickyapp.mnemo.ui.backup.BackupViewModel
import `in`.vickyapp.mnemo.ui.backup.RestoreFlowScreen
import `in`.vickyapp.mnemo.ui.calendar.CalendarScreen
import `in`.vickyapp.mnemo.ui.calendar.CalendarViewModel
import `in`.vickyapp.mnemo.ui.detail.DetailScreen
import `in`.vickyapp.mnemo.ui.detail.DetailViewModel
import `in`.vickyapp.mnemo.ui.editor.EditorScreen
import `in`.vickyapp.mnemo.ui.editor.EditorViewModel
import `in`.vickyapp.mnemo.ui.lock.LockScreen
import `in`.vickyapp.mnemo.ui.nav.PreviewKind
import `in`.vickyapp.mnemo.ui.nav.Route
import `in`.vickyapp.mnemo.ui.nav.TopLevel
import `in`.vickyapp.mnemo.ui.onboarding.OnboardingScreen
import `in`.vickyapp.mnemo.ui.paywall.PaywallScreen
import `in`.vickyapp.mnemo.ui.paywall.PaywallViewModel
import `in`.vickyapp.mnemo.ui.paywall.ProComingSoonSheet
import `in`.vickyapp.mnemo.ui.paywall.ProDaySheet
import `in`.vickyapp.mnemo.domain.ProDay
import `in`.vickyapp.mnemo.ui.search.SearchScreen
import `in`.vickyapp.mnemo.ui.search.SearchViewModel
import `in`.vickyapp.mnemo.ui.settings.LicensesScreen
import `in`.vickyapp.mnemo.ui.theme.LocalAppWallpaper
import `in`.vickyapp.mnemo.ui.settings.SettingsScreen
import `in`.vickyapp.mnemo.ui.settings.SettingsViewModel
import `in`.vickyapp.mnemo.ui.store.AppearanceViewModel
import `in`.vickyapp.mnemo.ui.store.FontPickerScreen
import `in`.vickyapp.mnemo.ui.store.ProPreviewScreen
import `in`.vickyapp.mnemo.ui.store.ProPreviewViewModel
import `in`.vickyapp.mnemo.ui.store.SoundPickerScreen
import `in`.vickyapp.mnemo.ui.store.ThemeStoreScreen
import `in`.vickyapp.mnemo.ui.store.ThemeStoreViewModel
import `in`.vickyapp.mnemo.ui.store.WallpaperPickerScreen
import `in`.vickyapp.mnemo.ui.timeline.TimelineScreen
import `in`.vickyapp.mnemo.ui.timeline.TimelineViewModel
import `in`.vickyapp.mnemo.ui.update.ForcedUpdateScreen
import `in`.vickyapp.mnemo.ui.update.SoftUpdateDialog
import kotlinx.coroutines.launch

@Composable
fun MnemoRoot(root: RootViewModel, state: RootState) {
    val container = LocalAppContainer.current
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()

    // Spec §4.10: IMMEDIATE in-app update first, then market://, then the https Play page.
    fun updateNow() {
        val host = activity ?: return
        scope.launch { if (!container.updater.startImmediate(host)) host.openStoreListing() }
    }

    // Spec M5.6: consent is requested after the onboarding gate and never behind the lock cover.
    LaunchedEffect(state.showOnboarding, state.locked, state.update) {
        container.ads.setUiReady(!state.showOnboarding && !state.locked && state.update != UpdateDecision.Force)
    }

    CompositionLocalProvider(LocalAppWallpaper provides state.appearance.wallpaper) {
    Box(Modifier.fillMaxSize()) {
        when {
            state.update == UpdateDecision.Force -> ForcedUpdateScreen(state.updateMessage, onUpdate = ::updateNow)
            state.showOnboarding -> OnboardingScreen(onFinish = root::finishOnboarding)
            else -> {
                MnemoNavigation(root)
                if (state.update == UpdateDecision.Soft) {
                    SoftUpdateDialog(
                        message = state.updateMessage,
                        onUpdate = {
                            // Snoozed at once too: whatever Play does next, this prompt should not nag again this session.
                            root.snoozeSoftUpdate()
                            val host = activity ?: return@SoftUpdateDialog
                            scope.launch { if (!container.updater.startFlexible(host)) host.openStoreListing() }
                        },
                        onLater = root::snoozeSoftUpdate,
                    )
                }
            }
        }
        if (state.locked) LockScreen(onUnlocked = root::unlock)
    }
    }
}

/** A view model factory that hands the app container to whatever needs it. */
@Composable
private inline fun <reified VM : ViewModel> containerViewModel(
    key: String? = null,
    crossinline create: (AppContainer) -> VM,
): VM {
    val container = LocalAppContainer.current
    return viewModel(key = key, factory = viewModelFactory { initializer { create(container) } })
}

@Composable
private fun MnemoNavigation(root: RootViewModel) {
    val navController = rememberNavController()
    val container = LocalAppContainer.current
    val activity = LocalActivity.current
    val snackbar = remember { SnackbarHostState() }
    val updateReady = stringResource(R.string.update_ready)
    val restart = stringResource(R.string.update_restart)

    // A locked item's "Unlock with Pro" opens the paywall when Remote Config has it on, else the Pro day sheet when a
    // rewarded ad could pay for one, else the "coming soon" sheet (spec §4.9, M5.3, M5.4).
    val config by container.config.collectAsStateWithLifecycle()
    val adsWouldShow by container.ads.shouldShowAds.collectAsStateWithLifecycle()
    var comingSoon by remember { mutableStateOf(false) }
    var proDaySheet by remember { mutableStateOf(false) }
    val unlock: () -> Unit = {
        when {
            config.paywallEnabled -> navController.navigate(Route.Paywall) { launchSingleTop = true }
            ProDay.canOffer(adsWouldShow) -> proDaySheet = true
            else -> comingSoon = true
        }
    }

    val backStack by navController.currentBackStackEntryAsState()
    val topLevel = TopLevel.entries.firstOrNull { backStack?.destination?.hasRoute(it.route::class) == true }

    // Notification taps and other requests from outside the UI.
    LaunchedEffect(root) { root.deepLinks.collect { navController.navigate(it) } }

    // A flexible update has finished downloading: offer the restart (spec §4.10).
    LaunchedEffect(container) {
        container.updater.downloaded.collect {
            val result = snackbar.showSnackbar(updateReady, actionLabel = restart, duration = SnackbarDuration.Indefinite)
            if (result == SnackbarResult.ActionPerformed) container.updater.completeFlexible()
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (topLevel != null) {
                NavigationBar {
                    TopLevel.entries.forEach { item ->
                        NavigationBarItem(
                            selected = item == topLevel,
                            onClick = {
                                navController.navigate(item.route) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(painterResource(item.icon), contentDescription = null) },
                            label = { Text(stringResource(item.label)) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = Route.Timeline,
            modifier = Modifier.padding(padding),
        ) {
            composable<Route.Timeline> {
                val vm = containerViewModel { TimelineViewModel(it) }
                TimelineScreen(
                    viewModel = vm,
                    onWrite = { navController.navigate(Route.Editor()) },
                    onSpeak = { navController.navigate(Route.Editor(speak = true)) },
                    onOpenEntry = { navController.navigate(Route.Detail(it)) },
                )
            }
            composable<Route.Calendar> {
                val vm = containerViewModel { CalendarViewModel(it) }
                CalendarScreen(
                    viewModel = vm,
                    onOpenEntry = { navController.navigate(Route.Detail(it)) },
                    onWriteForDay = { navController.navigate(Route.Editor(date = it.toString())) },
                )
            }
            composable<Route.Search> {
                val vm = containerViewModel { SearchViewModel(it) }
                SearchScreen(vm, onOpenEntry = { navController.navigate(Route.Detail(it)) })
            }
            composable<Route.Settings> {
                val vm = containerViewModel { SettingsViewModel(it) }
                SettingsScreen(
                    viewModel = vm,
                    onOpenPaywall = { navController.navigate(Route.Paywall) },
                    onOpenLicenses = { navController.navigate(Route.Licenses) },
                    onOpenThemeStore = { navController.navigate(Route.ThemeStore) },
                    onOpenFonts = { navController.navigate(Route.FontPicker) },
                    onOpenWallpapers = { navController.navigate(Route.WallpaperPicker) },
                    onOpenSounds = { navController.navigate(Route.SoundPicker) },
                    onOpenBackup = { navController.navigate(Route.Backup) },
                )
            }
            composable<Route.Editor> { entry ->
                val route = entry.toRoute<Route.Editor>()
                val vm = containerViewModel(key = "editor-${route.entryId}-${route.date}-${route.speak}") {
                    EditorViewModel(it, route)
                }
                EditorScreen(
                    viewModel = vm,
                    onClose = { navController.popBackStack() },
                    onSaved = {
                        navController.popBackStack()
                        // Spec §5: the review prompt is considered only right after a successful save.
                        val host = activity as? FragmentActivity
                        host?.lifecycleScope?.launch { container.review.maybePrompt(host) }
                    },
                )
            }
            composable<Route.Detail> { entry ->
                val route = entry.toRoute<Route.Detail>()
                val vm = containerViewModel(key = "detail-${route.entryId}") { DetailViewModel(it, route.entryId) }
                DetailScreen(
                    viewModel = vm,
                    onBack = { navController.popBackStack() },
                    onEdit = { navController.navigate(Route.Editor(entryId = it)) },
                )
            }
            composable<Route.Paywall> {
                val vm = containerViewModel { PaywallViewModel(it) }
                PaywallScreen(viewModel = vm, onClose = { navController.popBackStack() })
            }
            composable<Route.Licenses> { LicensesScreen(onBack = { navController.popBackStack() }) }
            composable<Route.Backup> {
                val vm = containerViewModel { BackupViewModel(it) }
                BackupScreen(viewModel = vm, onBack = { navController.popBackStack() }, onRestore = { navController.navigate(Route.Restore) })
            }
            composable<Route.Restore> {
                RestoreFlowScreen(
                    source = RestoreSource.Drive,
                    onClose = { navController.popBackStack() },
                    onFinished = { navController.popBackStack() },
                )
            }

            composable<Route.ThemeStore> {
                val vm = containerViewModel { ThemeStoreViewModel(it) }
                ThemeStoreScreen(
                    viewModel = vm,
                    onBack = { navController.popBackStack() },
                    onPreview = { navController.navigate(Route.ProPreview(PreviewKind.THEME, it)) },
                    onUnlock = unlock,
                )
            }
            composable<Route.FontPicker> {
                val vm = containerViewModel { AppearanceViewModel(it) }
                FontPickerScreen(
                    viewModel = vm,
                    onBack = { navController.popBackStack() },
                    onPreview = { navController.navigate(Route.ProPreview(PreviewKind.FONT, it)) },
                )
            }
            composable<Route.WallpaperPicker> {
                val vm = containerViewModel { AppearanceViewModel(it) }
                WallpaperPickerScreen(
                    viewModel = vm,
                    onBack = { navController.popBackStack() },
                    onPreview = { navController.navigate(Route.ProPreview(PreviewKind.WALLPAPER, it)) },
                    onUnlock = unlock,
                )
            }
            composable<Route.SoundPicker> {
                val vm = containerViewModel { AppearanceViewModel(it) }
                SoundPickerScreen(
                    viewModel = vm,
                    onBack = { navController.popBackStack() },
                    onPreview = { navController.navigate(Route.ProPreview(PreviewKind.SOUND, it)) },
                )
            }
            composable<Route.ProPreview> { entry ->
                val route = entry.toRoute<Route.ProPreview>()
                val vm = containerViewModel(key = "preview-${route.kind}-${route.id}") { ProPreviewViewModel(it, route.kind, route.id) }
                ProPreviewScreen(
                    viewModel = vm,
                    kind = route.kind,
                    id = route.id,
                    onBack = { navController.popBackStack() },
                    onUnlock = unlock,
                )
            }
        }
    }

    if (comingSoon) ProComingSoonSheet(onDismiss = { comingSoon = false })
    if (proDaySheet) ProDaySheet(onDismiss = { proDaySheet = false })
}
