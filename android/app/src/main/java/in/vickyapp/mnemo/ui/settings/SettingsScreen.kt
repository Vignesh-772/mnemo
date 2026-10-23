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
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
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
import `in`.vickyapp.mnemo.ui.theme.FontIds
import `in`.vickyapp.mnemo.ui.theme.Palette
import `in`.vickyapp.mnemo.ui.theme.ThemeIds
import `in`.vickyapp.mnemo.ui.theme.ThemeTier
import `in`.vickyapp.mnemo.ui.theme.isAppDark
import `in`.vickyapp.mnemo.voice.SupportedLocales
import kotlinx.coroutines.launch

private val AppLockTimeouts = listOf(0, 60, 300)

private data class FontChoice(val id: String, val name: String, val free: Boolean)

// Spec §4.8: only System and Atkinson Hyperlegible are free; the rest arrive with Pro in M5.
private val FontChoices = listOf(
    FontChoice(FontIds.SYSTEM, "", free = true),
    FontChoice(FontIds.ATKINSON, "Atkinson Hyperlegible", free = true),
    FontChoice("fraunces", "Fraunces", free = false),
    FontChoice("literata", "Literata", free = false),
    FontChoice("ebgaramond", "EB Garamond", free = false),
    FontChoice("nunito", "Nunito", free = false),
    FontChoice("caveat", "Caveat", free = false),
    FontChoice("kalam", "Kalam", free = false),
    FontChoice("patrickhand", "Patrick Hand", free = false),
    FontChoice("courierprime", "Courier Prime", free = false),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onOpenPaywall: () -> Unit,
    onOpenLicenses: () -> Unit,
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val paywallEnabled by viewModel.paywallEnabled.collectAsStateWithLifecycle()
    val locales by viewModel.locales.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = LocalActivity.current
    val container = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val formatClock = rememberClockFormatter()

    var timeDialog by remember { mutableStateOf(false) }
    var fontDialog by remember { mutableStateOf(false) }
    var languageDialog by remember { mutableStateOf(false) }
    var lockTimeoutDialog by remember { mutableStateOf(false) }
    var comingSoon by remember { mutableStateOf(false) }

    val notificationsBlocked = stringResource(R.string.settings_notifications_blocked)
    val lockNotSetUp = stringResource(R.string.settings_lock_not_set_up)
    val lockUnavailable = stringResource(R.string.settings_lock_unavailable)
    val locationDenied = stringResource(R.string.location_permission_denied)
    val lockTitle = stringResource(R.string.lock_enable_title)

    // Pro-locked controls open the paywall when it is switched on, otherwise a small "coming soon" sheet (spec §4.9).
    val openProFeature = { if (paywallEnabled) onOpenPaywall() else comingSoon = true }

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
            item { LockedRow(stringResource(R.string.settings_notification_sound), R.drawable.ic_music_note, openProFeature) }

            // ---- Appearance ----
            section(R.string.settings_appearance)
            item { AppearanceRow(settings.appearance, viewModel::setAppearance) }
            item {
                ThemeGrid(
                    selectedId = settings.themeId,
                    onSelect = { id -> viewModel.set(SettingKeys.ThemeId, id) },
                    onLocked = openProFeature,
                )
            }
            item {
                ClickRow(
                    title = stringResource(R.string.settings_font),
                    subtitle = fontLabel(settings.fontId),
                    icon = R.drawable.ic_format_size,
                    onClick = { fontDialog = true },
                )
            }
            item { LockedRow(stringResource(R.string.settings_wallpaper), R.drawable.ic_wallpaper, openProFeature) }

            // ---- Voice ----
            section(R.string.settings_voice)
            item {
                val canKeep = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                SwitchRow(
                    title = stringResource(R.string.settings_keep_audio),
                    subtitle = stringResource(if (canKeep) R.string.settings_keep_audio_hint else R.string.voice_keep_needs_13),
                    icon = R.drawable.ic_mic,
                    checked = settings.keepAudioDefault && canKeep,
                    enabled = canKeep,
                    onCheckedChange = { viewModel.set(SettingKeys.KeepAudioDefault, it) },
                )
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
                    subtitle = stringResource(R.string.settings_coming_soon),
                    icon = R.drawable.ic_cloud,
                    enabled = false,
                    onClick = {},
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
                    subtitle = stringResource(R.string.settings_pro_hint),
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
    if (fontDialog) {
        FontDialog(
            selectedId = settings.fontId,
            onSelect = { viewModel.set(SettingKeys.FontId, it); fontDialog = false },
            onLocked = { fontDialog = false; openProFeature() },
            onDismiss = { fontDialog = false },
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
    if (comingSoon) ProComingSoonSheet(onDismiss = { comingSoon = false })
}

@Composable
private fun fontLabel(id: String): String =
    FontChoices.firstOrNull { it.id == id }?.let { if (it.id == FontIds.SYSTEM) stringResource(R.string.font_system) else it.name }
        ?: stringResource(R.string.font_system)

@Composable
private fun lockTimeoutLabel(seconds: Int): String = stringResource(
    when (seconds) {
        0 -> R.string.lock_after_immediately
        60 -> R.string.lock_after_1_min
        else -> R.string.lock_after_5_min
    },
)

private fun LazyListScope.section(titleRes: Int) {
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
private fun SwitchRow(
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
private fun ClickRow(title: String, subtitle: String?, icon: Int, onClick: () -> Unit, enabled: Boolean = true) {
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

/** A Pro-only control: visible, labelled, and opening the paywall (or the "coming soon" sheet). */
@Composable
private fun LockedRow(title: String, icon: Int, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(stringResource(R.string.pro_label)) },
        leadingContent = { Icon(painterResource(icon), contentDescription = null) },
        trailingContent = { Icon(painterResource(R.drawable.ic_lock), contentDescription = stringResource(R.string.pro_locked)) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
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

private class Swatch(val id: String, val name: String, val background: Color, val surface: Color, val primary: Color, val accent: Color, val locked: Boolean)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThemeGrid(selectedId: String, onSelect: (String) -> Unit, onLocked: () -> Unit) {
    val container = LocalAppContainer.current
    val context = LocalContext.current
    val dark = isAppDark(container.settingsState.value?.appearance ?: Appearance.System)
    val swatches = remember(dark) {
        buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val scheme = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
                add(Swatch(ThemeIds.DYNAMIC, "", scheme.background, scheme.surface, scheme.primary, scheme.tertiary, locked = false))
            }
            container.themes.themes.forEach { t ->
                val p: Palette = t.palette(dark)
                add(Swatch(t.id, t.name, Color(p.background), Color(p.surface), Color(p.primary), Color(p.accent), locked = t.tier != ThemeTier.Free))
            }
        }
    }
    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            swatches.forEach { s ->
                val name = if (s.id == ThemeIds.DYNAMIC) stringResource(R.string.theme_dynamic) else s.name
                ThemeSwatch(
                    name = name,
                    swatch = s,
                    selected = s.id == selectedId,
                    onClick = { if (s.locked) onLocked() else onSelect(s.id) },
                )
            }
        }
    }
}

@Composable
private fun ThemeSwatch(name: String, swatch: Swatch, selected: Boolean, onClick: () -> Unit) {
    val outline = MaterialTheme.colorScheme.outline
    val ring = MaterialTheme.colorScheme.primary
    val description = if (swatch.locked) stringResource(R.string.theme_locked_description, name) else name
    Column(
        modifier = Modifier
            .width(76.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = description },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(76.dp, 56.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(swatch.background),
        ) {
            // A tiny preview card: surface, primary line, accent dot.
            Box(
                Modifier
                    .padding(10.dp)
                    .fillMaxSize()
                    .clip(RoundedCornerShape(8.dp))
                    .background(swatch.surface),
            ) {
                Box(Modifier.padding(start = 8.dp, top = 8.dp).size(30.dp, 6.dp).clip(CircleShape).background(swatch.primary))
                Box(Modifier.align(Alignment.BottomEnd).padding(6.dp).size(10.dp).clip(CircleShape).background(swatch.accent))
            }
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                drawRoundRect(
                    color = if (selected) ring else outline,
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(12.dp.toPx()),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = (if (selected) 3.dp else 1.dp).toPx()),
                )
            }
            if (swatch.locked) {
                Icon(
                    painterResource(R.drawable.ic_lock),
                    contentDescription = null,
                    tint = swatch.primary,
                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(14.dp),
                )
            }
        }
        Text(
            name,
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun FontDialog(selectedId: String, onSelect: (String) -> Unit, onLocked: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_font)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FontChoices.forEach { choice ->
                    val label = if (choice.id == FontIds.SYSTEM) stringResource(R.string.font_system) else choice.name
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = choice.id == selectedId, role = Role.RadioButton) {
                                if (choice.free) onSelect(choice.id) else onLocked()
                            }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = choice.id == selectedId, onClick = null)
                        Text(label, modifier = Modifier.weight(1f).padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
                        if (!choice.free) {
                            Icon(painterResource(R.drawable.ic_lock), contentDescription = stringResource(R.string.pro_locked), modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun <T> ChoiceDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                options.forEach { (value, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = value == selected, role = Role.RadioButton) { onSelect(value) }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = value == selected, onClick = null)
                        Text(label, modifier = Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** What a Pro-locked control shows while the paywall is still switched off (spec §4.9). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProComingSoonSheet(onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(painterResource(R.drawable.ic_workspace_premium), contentDescription = null, modifier = Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.pro_coming_soon_title), style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(R.string.pro_coming_soon_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_ok)) }
        }
    }
}
