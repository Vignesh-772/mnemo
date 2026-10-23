package `in`.vickyapp.mnemo.ui.backup

import android.app.Activity
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import `in`.vickyapp.mnemo.R
import `in`.vickyapp.mnemo.backup.AuthStep
import `in`.vickyapp.mnemo.backup.BackupError
import `in`.vickyapp.mnemo.backup.BackupPhase
import `in`.vickyapp.mnemo.domain.BackupFrequency
import `in`.vickyapp.mnemo.ui.components.mnemoTopBarColors
import `in`.vickyapp.mnemo.ui.settings.ClickRow
import `in`.vickyapp.mnemo.ui.settings.SwitchRow
import `in`.vickyapp.mnemo.ui.settings.section
import kotlinx.coroutines.launch

/**
 * Settings → Backup (spec M6): the encrypted Google Drive backup. Three things have to be true before it runs: a
 * password or key is set, Google Drive is connected, and the schedule is not off. Restoring lives here too.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupScreen(viewModel: BackupViewModel, onBack: () -> Unit, onRestore: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var showSecret by rememberSaveable { mutableStateOf(false) }
    var connecting by remember { mutableStateOf(false) }
    var connectError by remember { mutableStateOf<BackupError?>(null) }
    var confirmReplace by rememberSaveable { mutableStateOf(false) }

    // Google's consent screen comes back here. Closing it is not an error, so a cancelled result says nothing.
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            scope.launch {
                try {
                    viewModel.finishConnect(result.data)
                } catch (e: Exception) {
                    if (e != BackupError.Cancelled) connectError = e.asBackupError()
                } finally {
                    connecting = false
                }
            }
        } else {
            connecting = false
        }
    }

    fun connect() {
        connectError = null
        connecting = true
        scope.launch {
            try {
                when (val step = viewModel.beginConnect()) {
                    is AuthStep.Granted -> connecting = false
                    is AuthStep.NeedsConsent -> consent.launch(IntentSenderRequest.Builder(step.pendingIntent).build())
                }
            } catch (e: Exception) {
                connecting = false
                if (e != BackupError.Cancelled) connectError = e.asBackupError()
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = mnemoTopBarColors(),
                title = { Text(stringResource(R.string.backup_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            // ---- Encryption ----
            section(R.string.backup_section_encryption)
            item {
                if (state.configured) {
                    ClickRow(
                        title = stringResource(if (state.usesRawKey) R.string.backup_protected_key else R.string.backup_protected_password),
                        subtitle = null,
                        icon = R.drawable.ic_lock,
                        onClick = {},
                        enabled = false,
                    )
                    ClickRow(stringResource(R.string.backup_change_secret), null, R.drawable.ic_key, onClick = { showSecret = true })
                } else {
                    ClickRow(stringResource(R.string.backup_set_password), null, R.drawable.ic_key, onClick = { showSecret = true })
                }
                Footer(stringResource(R.string.backup_encryption_footer))
            }

            // ---- Google Drive ----
            section(R.string.backup_section_drive)
            item {
                if (state.connected) {
                    ClickRow(
                        title = stringResource(R.string.backup_connected),
                        subtitle = state.email ?: stringResource(R.string.backup_connected_unknown_account),
                        icon = R.drawable.ic_cloud,
                        onClick = {},
                        enabled = false,
                    )
                    ClickRow(stringResource(R.string.backup_disconnect), null, R.drawable.ic_close, onClick = viewModel::disconnect)
                } else {
                    ClickRow(
                        title = stringResource(if (connecting) R.string.backup_connecting else R.string.backup_connect),
                        subtitle = null,
                        icon = R.drawable.ic_cloud,
                        enabled = !connecting,
                        onClick = ::connect,
                    )
                }
                connectError?.let { Problem(it.text()) }
                Footer(stringResource(R.string.backup_drive_footer))
            }

            // ---- Automatic backup ----
            section(R.string.backup_section_automatic)
            item {
                FrequencyRow(state.frequency, viewModel::setFrequency)
                SwitchRow(
                    title = stringResource(R.string.backup_wifi_only),
                    subtitle = null,
                    icon = R.drawable.ic_schedule,
                    checked = state.wifiOnly,
                    onCheckedChange = viewModel::setWifiOnly,
                )
                SwitchRow(
                    title = stringResource(R.string.backup_include_audio),
                    subtitle = null,
                    icon = R.drawable.ic_mic,
                    checked = state.includeAudio,
                    onCheckedChange = viewModel::setIncludeAudio,
                )
            }

            // ---- Back up now ----
            section(R.string.backup_section_backup)
            item {
                val canRun = state.configured && state.connected && !state.busy
                ListItem(
                    headlineContent = { Text(stringResource(R.string.backup_now)) },
                    leadingContent = { Icon(painterResource(R.drawable.ic_ios_share), contentDescription = null) },
                    trailingContent = { if (state.busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent, headlineColor = if (canRun) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)),
                    modifier = Modifier.clickableIf(canRun) { viewModel.backUpNow() },
                )
                ClickRow(
                    title = stringResource(R.string.backup_last),
                    subtitle = lastBackupText(state.lastAt, state.lastSizeBytes),
                    icon = R.drawable.ic_history,
                    onClick = {},
                    enabled = false,
                )
                when (val phase = state.phase) {
                    BackupPhase.Idle -> Unit
                    is BackupPhase.Working -> Footer(
                        stringResource(
                            when (phase.kind) {
                                BackupPhase.Working.Kind.BackingUp -> R.string.backup_working_backing_up
                                BackupPhase.Working.Kind.Restoring -> R.string.backup_working_restoring
                                BackupPhase.Working.Kind.Exporting -> R.string.backup_working_exporting
                            },
                        ),
                    )
                    is BackupPhase.Failed -> Problem(phase.error.text())
                }
                if (state.foreignBackupFound) {
                    ClickRow(stringResource(R.string.backup_foreign_restore), null, R.drawable.ic_cloud_download, onClick = onRestore)
                    ClickRow(stringResource(R.string.backup_foreign_replace), null, R.drawable.ic_delete, onClick = { confirmReplace = true })
                }
                when {
                    !state.configured -> Footer(stringResource(R.string.backup_footer_no_key))
                    !state.connected -> Footer(stringResource(R.string.backup_footer_not_connected))
                }
            }

            // ---- Restore ----
            item {
                Spacer(Modifier.height(8.dp))
                ClickRow(stringResource(R.string.backup_restore), null, R.drawable.ic_cloud_download, onClick = onRestore)
                Footer(stringResource(R.string.backup_restore_footer))
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (showSecret) {
        BackupSecretSheet(configured = state.configured, onSave = { viewModel.setSecret(it) }, onDismiss = { showSecret = false })
    }
    if (confirmReplace) {
        AlertDialog(
            onDismissRequest = { confirmReplace = false },
            title = { Text(stringResource(R.string.backup_replace_title)) },
            text = { Text(stringResource(R.string.backup_replace_body)) },
            confirmButton = {
                TextButton(onClick = { confirmReplace = false; viewModel.backUpNow(replaceForeign = true) }) {
                    Text(stringResource(R.string.backup_replace_confirm), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmReplace = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    // The failure message belongs to this visit: leaving the screen takes it away.
    DisposableEffect(Unit) { onDispose { viewModel.dismissFailure() } }
}

@Composable
private fun FrequencyRow(current: BackupFrequency, onSelect: (BackupFrequency) -> Unit) {
    val options = listOf(
        BackupFrequency.Daily to R.string.backup_frequency_daily,
        BackupFrequency.Weekly to R.string.backup_frequency_weekly,
        BackupFrequency.Off to R.string.backup_frequency_off,
    )
    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
        Text(stringResource(R.string.backup_frequency_label), style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(8.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, (value, label) ->
                SegmentedButton(
                    selected = current == value,
                    onClick = { onSelect(value) },
                    shape = SegmentedButtonDefaults.itemShape(index, options.size),
                ) { Text(stringResource(label)) }
            }
        }
    }
}

@Composable
private fun Footer(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
    )
}

@Composable
private fun Problem(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
        textAlign = TextAlign.Start,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
    )
}

@Composable
private fun lastBackupText(at: Long?, sizeBytes: Long?): String {
    if (at == null) return stringResource(R.string.backup_never)
    val context = LocalContext.current
    val whenText = DateUtils.formatDateTime(context, at, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME)
    return if (sizeBytes != null) {
        stringResource(R.string.backup_last_value, whenText, Formatter.formatShortFileSize(context, sizeBytes))
    } else {
        whenText
    }
}

private fun Modifier.clickableIf(enabled: Boolean, onClick: () -> Unit): Modifier =
    if (enabled) this.then(Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)) else this
