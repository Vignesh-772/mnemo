package `in`.vickyapp.mnemo

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import `in`.vickyapp.mnemo.ui.LocalAppContainer
import `in`.vickyapp.mnemo.ui.MnemoRoot
import `in`.vickyapp.mnemo.ui.RootViewModel
import `in`.vickyapp.mnemo.ui.theme.MnemoTheme
import `in`.vickyapp.mnemo.ui.theme.isAppDark
import kotlinx.coroutines.launch

/**
 * The only activity (spec §2). It extends FragmentActivity because BiometricPrompt requires one;
 * everything it shows is Compose.
 */
class MainActivity : FragmentActivity() {
    private val container: AppContainer get() = (application as MnemoApp).container

    private val root: RootViewModel by viewModels {
        viewModelFactory { initializer { RootViewModel(container) } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        // Hold the splash until settings, the database and the lock decision are known, so the UI
        // never flashes diary content that should be covered.
        splash.setKeepOnScreenCondition { root.state.value == null }
        enableEdgeToEdge()
        handleIntent(intent)

        setContent {
            val state by root.state.collectAsStateWithLifecycle()
            val current = state ?: return@setContent
            val settings = current.settings
            val dark = isAppDark(settings.appearance)

            // The status and navigation bar icons must follow the app's own light/dark choice, not just the system's.
            DisposableEffect(dark) {
                val style = if (dark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            // Spec §4.8: "Hide content in app switcher" is FLAG_SECURE on Android.
            LaunchedEffect(settings.hideInRecents) {
                if (settings.hideInRecents) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            CompositionLocalProvider(LocalAppContainer provides container) {
                MnemoTheme(
                    catalog = container.themes,
                    fonts = container.fonts,
                    themeId = current.appearance.themeId,
                    fontId = current.appearance.fontId,
                    dark = dark,
                ) {
                    MnemoRoot(root, current)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        container.ads.attach(this)
        // Picks an interrupted in-app update back up, or reports one that finished while we were away.
        lifecycleScope.launch { container.updater.resume(this@MainActivity) }
    }

    override fun onPause() {
        container.ads.detach(this)
        super.onPause()
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_EDITOR, false) == true) {
            intent.removeExtra(EXTRA_OPEN_EDITOR)
            root.openEditor()
        }
    }

    companion object {
        /** Set by the daily-reminder notification: open straight into a new entry. */
        const val EXTRA_OPEN_EDITOR = "in.vickyapp.mnemo.extra.OPEN_EDITOR"
    }
}
