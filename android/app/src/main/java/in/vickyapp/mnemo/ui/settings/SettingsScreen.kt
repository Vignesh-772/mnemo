package `in`.vickyapp.mnemo.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import `in`.vickyapp.mnemo.BuildConfig
import `in`.vickyapp.mnemo.R
import `in`.vickyapp.mnemo.voice.whisper.WhisperModel
import `in`.vickyapp.mnemo.ui.components.rememberWeekdayTimeFormatter
import `in`.vickyapp.mnemo.ui.components.mnemoTopBarColors
import `in`.vickyapp.mnemo.data.settings.AppSettings
import `in`.vickyapp.mnemo.data.settings.Appearance
import `in`.vickyapp.mnemo.data.settings.SettingKeys
import `in`.vickyapp.mnemo.platform.AppLinks
import `in`.vickyapp.mnemo.platform.BiometricGate
import `in`.vickyapp.mnemo.platform.openStoreListing
import `in`.vickyapp.mnemo.platform.openUrl
import `in`.vickyapp.mnemo.ui.LocalAppContainer
import `in`.vickyapp.mnemo.ui.components.TimePickerDialog
import `in`.vickyapp.mnemo.ui.components.rememberClockFormatter
import `in`.vickyapp.mnemo.domain.FontFiles
import `in`.vickyapp.mnemo.domain.FontIds
import `in`.vickyapp.mnemo.domain.WallpaperPolicy
import `in`.vickyapp.mnemo.reminders.SoundFiles
import `in`.vickyapp.mnemo.ui.components.ChoiceDialog
import `in`.vickyapp.mnemo.voice.SupportedLocales
import kotlinx.coroutines.launch

private val AppLockTimeouts = listOf(0, 60, 300)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onOpenPaywall: () -> Unit,
    onOpenLicenses: () -> Unit,
    onOpenThemeStore: () -> Unit,
    onOpenFonts: () -> Unit,
    onOpenWallpapers: () -> Unit,
    onOpenSounds: () -> Unit,
    onOpenBackup: () -> Unit,
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val appearance by viewModel.appearance.collectAsStateWithLifecycle()
    val isPro by viewModel.isPro.collectAsStateWithLifecycle()
    val proDayUntil by viewModel.proDayUntil.collectAsStateWithLifecycle()
    val formatWeekdayTime = rememberWeekdayTimeFormatter()
    val adPrivacyOptions by viewModel.adPrivacyOptionsRequired.collectAsStateWithLifecycle()
    val locales by viewModel.locales.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = LocalActivity.current
    val container = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val formatClock = rememberClockFormatter()

    var timeDialog by remember { mutableStateOf(false) }
    var languageDialog by remember { mutableStateOf(false) }
    var whisperRemoveDialog by remember { mutableStateOf(false) }
    var lockTimeoutDialog by remember { mutableStateOf(false) }

    val notificationsBlocked = stringResource(R.string.settings_notifications_blocked)
    val lockNotSetUp = stringResource(R.string.settings_lock_not_set_up)
    val lockUnavailable = stringResource(R.string.settings_lock_unavailable)
    val locationDenied = stringResource(R.string.location_permission_denied)
    val lockTitle = stringResource(R.string.lock_enable_title)

    // The notification and location permissions are asked for at the moment a switch needs them.
    var afterNotificationPermission by remember { mutableStateOf<(() -> Unit)?>(null) }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val next = afterNotificationPermission
        afterNotificationPermission = null
        if (granted) next?.invoke() else scope.launch { snackbar.showSnackbar(notificationsBlocked) }
    }
    fun withNotificationPermission(action: () -> Unit) {
        val needed = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needed) {
            afterNotificationPermission = action
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            action()
        }
    }
    val locationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.set(SettingKeys.AutoLocation, true) else scope.launch { snackbar.showSnackbar(locationDenied) }
    }

    fun toggleAppLock(enable: Boolean) {
        if (!enable) {
            viewModel.set(SettingKeys.AppLockEnabled, false)
            return
        }
        when (BiometricGate.availability(context)) {
            BiometricGate.Availability.Available -> {
                val host = activity as? FragmentActivity ?: return
                // Prove it works before relying on it, so a broken setup can never lock the owner out of their own diary.
                BiometricGate.authenticate(
                    activity = host,
                    title = lockTitle,
                    subtitle = null,
                    onSuccess = { viewModel.set(SettingKeys.AppLockEnabled, true) },
                    onFailure = { _, message -> if (message != null) scope.launch { snackbar.showSnackbar(message.toString()) } },
                )
            }
            BiometricGate.Availability.NotSetUp -> scope.launch { snackbar.showSnackbar(lockNotSetUp) }
            BiometricGate.Availability.Unavailable -> scope.launch { snackbar.showSnackbar(lockUnavailable) }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            CenterAlignedTopAppBar(colors = mnemoTopBarColors(), title = { Text(stringResource(R.string.nav_settings), style = MaterialTheme.typography.titleLarge) })
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            // ---- Reminders ----
            section(R.string.settings_reminders)
            item {
                SwitchRow(
                    title = stringResource(R.string.settings_daily_reminder),
                    subtitle = stringResource(R.string.settings_daily_reminder_hint),
                    icon = R.drawable.ic_notifications,
                    checked = settings.reminderEnabled,
                    onCheckedChange = { on ->
                        if (on) withNotificationPermission { viewModel.set(SettingKeys.ReminderEnabled, true) }
                        else viewModel.set(SettingKeys.ReminderEnabled, false)
                    },
                )
            }
            item {
                ClickRow(
                    title = stringResource(R.string.settings_reminder_time),
                    subtitle = formatClock(settings.reminderTime),
                    icon = R.drawable.ic_schedule,
                    enabled = settings.reminderEnabled,
                    onClick = { timeDialog = true },
                )
            }
            item {
                SwitchRow(
                    title = stringResource(R.string.settings_on_this_day),
                    subtitle = stringResource(R.string.settings_on_this_day_hint),
                    icon = R.drawable.ic_history,
                    checked = settings.onThisDayEnabled,
                    onCheckedChange = { on ->
                        if (on) withNotificationPermission { viewModel.set(SettingKeys.OnThisDayEnabled, true) }
                        else viewModel.set(SettingKeys.OnThisDayEnabled, false)
                    },
                )
            }
            item {
                ClickRow(
                    title = stringResource(R.string.settings_notification_sound),
                    subtitle = appearance?.let { stringResource(SoundFiles.nameRes(it.soundId)) },
                    icon = R.drawable.ic_music_note,
                    onClick = onOpenSounds,
                )
            }

            // ---- Appearance ----
            section(R.string.settings_appearance)
            item { AppearanceRow(settings.appearance, viewModel::setAppearance) }
            item {
                ClickRow(
                    title = stringResource(R.string.store_title),
                    subtitle = themeLabel(appearance?.themeId),
                    icon = R.drawable.ic_palette,
                    onClick = onOpenThemeStore,
                )
            }
            item {
                ClickRow(
                    title = stringResource(R.string.settings_font),
                    subtitle = fontLabel(appearance?.fontId),
                    icon = R.drawable.ic_format_size,
                    onClick = onOpenFonts,
                )
            }
            item {
                ClickRow(
                    title = stringResource(R.string.settings_wallpaper),
                    subtitle = wallpaperLabel(settings.wallpaperId, appearance?.wallpaper != null),
                    icon = R.drawable.ic_wallpaper,
                    onClick = onOpenWallpapers,
                )
            }

            // ---- Voice ----
            section(R.string.settings_voice)
            item {
                SwitchRow(
                    title = stringResource(R.string.settings_keep_audio),
                    subtitle = stringResource(if (viewModel.transcribesAfterStop) R.string.voice_keep_after_stop else R.string.settings_keep_audio_hint),
                    icon = R.drawable.ic_mic,
                    checked = settings.keepAudioDefault,
                    onCheckedChange = { viewModel.set(SettingKeys.KeepAudioDefault, it) },
                )
            }
            if (viewModel.transcribesAfterStop) {
                item {
                    val model by viewModel.whisperModel.collectAsStateWithLifecycle()
                    ClickRow(
                        title = stringResource(R.string.settings_whisper),
                        subtitle = when (val m = model) {
                            WhisperModel.State.Ready -> stringResource(R.string.settings_whisper_ready)
                            is WhisperModel.State.Downloading ->
                                m.percent?.let { stringResource(R.string.whisper_downloading, it) } ?: stringResource(R.string.whisper_downloading_unknown)
                            WhisperModel.State.Failed -> stringResource(R.string.whisper_failed)
                            WhisperModel.State.Missing -> stringResource(R.string.settings_whisper_missing, WhisperModel.SIZE_LABEL_MB)
                        },
                        icon = R.drawable.ic_translate,
                        onClick = {
                            when (model) {
                                WhisperModel.State.Ready -> whisperRemoveDialog = true
                                is WhisperModel.State.Downloading -> Unit
                                else -> viewModel.downloadWhisperModel()
                            }
                        },
                    )
                }
            }
            item {
                ClickRow(
                    title = stringResource(R.string.settings_voice_language),
                    subtitle = SupportedLocales.displayName(settings.voiceLocale),
                    icon = R.drawable.ic_translate,
                    onClick = {
                        viewModel.loadLocales(context)
                        languageDialog = true
                    },
                )
            }

            // ---- Privacy & security ----
            section(R.string.settings_privacy)
            item {
                SwitchRow(
                    title = stringResource(R.string.settings_app_lock),
                    subtitle = stringResource(R.string.settings_app_lock_hint),
                    icon = R.drawable.ic_lock,
                    checked = settings.appLockEnabled,
                    onCheckedChange = ::toggleAppLock,
                )
            }
            if (settings.appLockEnabled) {
                item {
                    ClickRow(
                        title = stringResource(R.string.settings_lock_after),
                        subtitle = lockTimeoutLabel(settings.appLockTimeoutS),
                        icon = R.drawable.ic_schedule,
                        onClick = { lockTimeoutDialog = true },
                    )
                }
            }
            item {
                SwitchRow(
                    title = stringResource(R.string.settings_hide_in_recents),
                    subtitle = stringResource(R.string.settings_hide_in_recents_hint),
                    icon = R.drawable.ic_visibility_off,
                    checked = settings.hideInRecents,
                    onCheckedChange = { viewModel.set(SettingKeys.HideInRecents, it) },
                )
            }
            item {
                SwitchRow(
                    title = stringResource(R.string.settings_auto_location),
                    subtitle = stringResource(R.string.settings_auto_location_hint),
                    icon = R.drawable.ic_location_on,
                    checked = settings.autoLocation,
                    onCheckedChange = { on ->
                        when {
                            !on -> viewModel.set(SettingKeys.AutoLocation, false)
                            container.location.hasPermission() -> viewModel.set(SettingKeys.AutoLocation, true)
                            else -> locationPermission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                        }
                    },
                )
            }
            if (adPrivacyOptions && !isPro) {
                item {
                    ClickRow(
                        title = stringResource(R.string.settings_ad_privacy),
                        subtitle = stringResource(R.string.settings_ad_privacy_hint),
                        icon = R.drawable.ic_privacy_tip,
                        onClick = { activity?.let(container.ads::showPrivacyOptions) },
                    )
                }
            }
            item {
                SwitchRow(
                    title = stringResource(R.string.settings_crash_reports),
                    subtitle = stringResource(R.string.settings_crash_reports_hint),
                    icon = R.drawable.ic_shield,
                    checked = settings.crashReportsEnabled,
                    onCheckedChange = { viewModel.set(SettingKeys.CrashReportsEnabled, it) },
                )
            }

            // ---- Backup & export ----
            section(R.string.settings_backup)
            item {
                ClickRow(
                    title = stringResource(R.string.settings_drive_backup),
                    subtitle = stringResource(R.string.settings_drive_backup_hint),
                    icon = R.drawable.ic_cloud,
                    onClick = onOpenBackup,
                )
            }
            item {
                ClickRow(
                    title = stringResource(R.string.settings_export),
                    subtitle = stringResource(R.string.settings_export_hint),
                    icon = R.drawable.ic_ios_share,
                    onClick = { viewModel.exportText(context) },
                )
            }

            // ---- Pro ----
            section(R.string.settings_pro_section)
            item {
                ClickRow(
                    title = stringResource(R.string.settings_pro),
                    subtitle = proDayUntil?.let { stringResource(R.string.pro_day_until, formatWeekdayTime(it)) }
                        ?: stringResource(if (isPro) R.string.settings_pro_active else R.string.settings_pro_hint),
                    icon = R.drawable.ic_workspace_premium,
                    onClick = onOpenPaywall,
                )
            }

            // ---- About ----
            section(R.string.settings_about)
            item {
                ClickRow(
                    title = stringResource(R.string.settings_version),
                    subtitle = stringResource(R.string.settings_version_value, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE),
                    icon = R.drawable.ic_info,
                    enabled = false,
                    onClick = {},
                )
            }
            item {
                ClickRow(
                    title = stringResource(R.string.settings_rate),
                    subtitle = null,
                    icon = R.drawable.ic_rate_review,
                    onClick = { context.openStoreListing() },
                )
            }
            item {
                ClickRow(
                    title = stringResource(R.string.settings_privacy_policy),
                    subtitle = null,
                    icon = R.drawable.ic_privacy_tip,
                    onClick = { context.openUrl(AppLinks.PRIVACY_POLICY_URL) },
                )
            }
            item {
                ClickRow(
                    title = stringResource(R.string.settings_licenses),
                    subtitle = null,
                    icon = R.drawable.ic_description,
                    onClick = onOpenLicenses,
                )
            }

            // ---- Debug (debug builds only; a no-op in release) ----
            debugSection(container, settings)

            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    if (timeDialog) {
        TimePickerDialog(
            initial = settings.reminderTime,
            onConfirm = { viewModel.setReminderTime(it); timeDialog = false },
            onDismiss = { timeDialog = false },
        )
    }
    if (whisperRemoveDialog) {
        AlertDialog(
            onDismissRequest = { whisperRemoveDialog = false },
            title = { Text(stringResource(R.string.settings_whisper_remove_title)) },
            text = { Text(stringResource(R.string.settings_whisper_remove_body)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteWhisperModel()
                    whisperRemoveDialog = false
                }) { Text(stringResource(R.string.settings_whisper_remove)) }
            },
            dismissButton = { TextButton(onClick = { whisperRemoveDialog = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }

    if (languageDialog) {
        ChoiceDialog(
            title = stringResource(R.string.settings_voice_language),
            options = locales.map { it to SupportedLocales.displayName(it) },
            selected = settings.voiceLocale.replace('_', '-'),
            onSelect = { viewModel.set(SettingKeys.VoiceLocale, it); languageDialog = false },
            onDismiss = { languageDialog = false },
        )
    }
    if (lockTimeoutDialog) {
        ChoiceDialog(
            title = stringResource(R.string.settings_lock_after),
            options = AppLockTimeouts.map { it to lockTimeoutLabel(it) },
            selected = settings.appLockTimeoutS,
            onSelect = { viewModel.set(SettingKeys.AppLockTimeoutS, it); lockTimeoutDialog = false },
            onDismiss = { lockTimeoutDialog = false },
        )
    }
}

/** The name of the theme in use, for the Theme Store row. */
@Composable
private fun themeLabel(themeId: String?): String? {
    val id = themeId ?: return null
    return LocalAppContainer.current.themes.find(id)?.name ?: stringResource(R.string.theme_dynamic)
}

@Composable
private fun fontLabel(fontId: String?): String? = when (fontId) {
    null -> null
    FontIds.SYSTEM -> stringResource(R.string.font_system)
    else -> FontFiles.displayNames[fontId] ?: stringResource(R.string.font_system)
}

/** "Theme default" follows the theme; a saved choice that Pro no longer backs shows what is really drawn. */
@Composable
private fun wallpaperLabel(storedId: String?, showing: Boolean): String = when {
    storedId == null -> stringResource(R.string.wallpaper_theme_default)
    storedId == WallpaperPolicy.NONE || !showing -> stringResource(R.string.wallpaper_none)
    storedId == WallpaperPolicy.CUSTOM -> stringResource(R.string.wallpaper_my_photo)
    else -> WallpaperPolicy.displayName(storedId)
}

@Composable
private fun lockTimeoutLabel(seconds: Int): String = stringResource(
    when (seconds) {
        0 -> R.string.lock_after_immediately
        60 -> R.string.lock_after_1_min
        else -> R.string.lock_after_5_min
    },
)

internal fun LazyListScope.section(titleRes: Int) {
    item {
        Text(
            stringResource(titleRes),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 4.dp)
                .semantics { heading() },
        )
    }
}

@Composable
internal fun SwitchRow(
    title: String,
    subtitle: String?,
    icon: Int,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { { Text(it) } },
        leadingContent = { Icon(painterResource(icon), contentDescription = null) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange),
    )
}

@Composable
internal fun ClickRow(title: String, subtitle: String?, icon: Int, onClick: () -> Unit, enabled: Boolean = true) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { { Text(it) } },
        leadingContent = { Icon(painterResource(icon), contentDescription = null) },
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            headlineColor = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
        ),
        modifier = Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    )
}

@Composable
private fun AppearanceRow(current: Appearance, onSelect: (Appearance) -> Unit) {
    val options = listOf(
        Appearance.System to R.string.appearance_system,
        Appearance.Light to R.string.appearance_light,
        Appearance.Dark to R.string.appearance_dark,
    )
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        options.forEachIndexed { index, (value, label) ->
            SegmentedButton(
                selected = current == value,
                onClick = { onSelect(value) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
            ) { Text(stringResource(label)) }
        }
    }
}

