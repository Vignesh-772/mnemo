package `in`.vickyapp.mnemo.ui.backup

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import `in`.vickyapp.mnemo.AppContainer
import `in`.vickyapp.mnemo.R
import `in`.vickyapp.mnemo.backup.AuthStep
import `in`.vickyapp.mnemo.backup.BackupError
import `in`.vickyapp.mnemo.backup.BackupHeader
import `in`.vickyapp.mnemo.backup.MergeSummary
import `in`.vickyapp.mnemo.backup.RestoreSource
import `in`.vickyapp.mnemo.ui.LocalAppContainer
import `in`.vickyapp.mnemo.ui.components.mnemoTopBarColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The steps of a restore (spec M6): sign in, read the header, ask for the password or key, and only then write anything. */
class RestoreViewModel(private val container: AppContainer, val source: RestoreSource) : ViewModel() {
    sealed interface Step {
        data object Start : Step
        data class Secret(val isKey: Boolean) : Step
        data class Done(val summary: MergeSummary) : Step
    }

    var step: Step by mutableStateOf(Step.Start)
        private set
    var working by mutableStateOf(false)
        private set
    var failure: BackupError? by mutableStateOf(null)
        private set

    private val controller = container.backup

    /** The first button. Returns Google's consent screen when the person has to be asked, else goes on to the header. */
    suspend fun begin(): PendingIntent? {
        working = true
        failure = null
        try {
            val connected = container.settings.settings.first().backupConnected
            if (source is RestoreSource.Drive && !connected) {
                when (val auth = controller.beginConnect()) {
                    is AuthStep.NeedsConsent -> return auth.pendingIntent
                    is AuthStep.Granted -> Unit
                }
            }
            peek()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failFrom(e)
        } finally {
            working = false
        }
        return null
    }

    /** Google's consent screen came back with [data]. */
    suspend fun afterConsent(data: Intent?) {
        working = true
        failure = null
        try {
            controller.finishConnect(data)
            peek()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failFrom(e)
        } finally {
            working = false
        }
    }

    fun consentCancelled() {
        working = false
    }

    private suspend fun peek() {
        val header = controller.peekHeader(source)
        step = Step.Secret(isKey = header.kdf.name == BackupHeader.Kdf.RAW)
    }

    /** Opens the backup with what was typed. A wrong password fails here, before anything is written. */
    suspend fun restore(text: String) {
        if (text.isEmpty() || working) return
        working = true
        failure = null
        try {
            step = Step.Done(controller.restore(source, text))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failFrom(e)
        } finally {
            working = false
        }
    }

    private fun failFrom(e: Exception) {
        // Closing Google's screen leaves the person where they were.
        if (e != BackupError.Cancelled) failure = e.asBackupError()
    }
}

/**
 * Restore from Google Drive, from onboarding page 1 and from Settings (spec M6). In a debug build the same flow can read
 * a folder instead. [onFinished] is called when the person taps Done after a restore.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RestoreFlowScreen(source: RestoreSource, onClose: () -> Unit, onFinished: () -> Unit) {
    val container = LocalAppContainer.current
    val vm: RestoreViewModel = viewModel(
        key = "restore-${if (source is RestoreSource.Drive) "drive" else "folder"}",
        factory = viewModelFactory { initializer { RestoreViewModel(container, source) } },
    )
    val scope = rememberCoroutineScope()
    var secret by rememberSaveable { mutableStateOf("") }
    val step = vm.step

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) scope.launch { vm.afterConsent(result.data) } else vm.consentCancelled()
    }

    fun begin() {
        scope.launch { vm.begin()?.let { consent.launch(IntentSenderRequest.Builder(it).build()) } }
    }

    fun restore() {
        scope.launch {
            vm.restore(secret)
            if (vm.step is RestoreViewModel.Step.Done) secret = ""
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = mnemoTopBarColors(),
                title = {},
                navigationIcon = {
                    if (step !is RestoreViewModel.Step.Done) {
                        IconButton(onClick = onClose, enabled = !vm.working) {
                            Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.action_cancel))
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                painterResource(if (step is RestoreViewModel.Step.Done) R.drawable.ic_check_circle else R.drawable.ic_cloud_download),
                contentDescription = null,
                modifier = Modifier.size(64.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                stringResource(
                    when (step) {
                        RestoreViewModel.Step.Start -> R.string.restore_title_start
                        is RestoreViewModel.Step.Secret -> if (step.isKey) R.string.restore_title_key else R.string.restore_title_password
                        is RestoreViewModel.Step.Done -> R.string.restore_title_done
                    },
                ),
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                when (step) {
                    RestoreViewModel.Step.Start ->
                        stringResource(if (source is RestoreSource.Drive) R.string.restore_message_start else R.string.restore_message_folder)
                    is RestoreViewModel.Step.Secret ->
                        stringResource(if (step.isKey) R.string.restore_message_key else R.string.restore_message_password)
                    is RestoreViewModel.Step.Done ->
                        if (step.summary.changed == 0) {
                            stringResource(R.string.restore_done_nothing)
                        } else {
                            pluralStringResource(R.plurals.restore_done_count, step.summary.changed, step.summary.changed)
                        }
                },
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )

            if (step is RestoreViewModel.Step.Secret) {
                val isKey = step.isKey
                OutlinedTextField(
                    value = secret,
                    onValueChange = { secret = it },
                    label = { Text(stringResource(if (isKey) R.string.restore_field_key else R.string.restore_field_password)) },
                    singleLine = !isKey,
                    textStyle = if (isKey) MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace) else MaterialTheme.typography.bodyLarge,
                    visualTransformation = if (isKey) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        keyboardType = if (isKey) KeyboardType.Ascii else KeyboardType.Password,
                        imeAction = ImeAction.Go,
                    ),
                    keyboardActions = KeyboardActions(onGo = { restore() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            vm.failure?.let {
                Text(it.text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(8.dp))
            when (step) {
                RestoreViewModel.Step.Start -> PrimaryAction(
                    text = stringResource(if (source is RestoreSource.Drive) R.string.restore_continue_google else R.string.restore_read_backup),
                    working = vm.working,
                    enabled = !vm.working,
                    onClick = ::begin,
                )
                is RestoreViewModel.Step.Secret -> PrimaryAction(
                    text = stringResource(R.string.restore_action),
                    working = vm.working,
                    enabled = !vm.working && secret.isNotEmpty(),
                    onClick = ::restore,
                )
                is RestoreViewModel.Step.Done -> PrimaryAction(stringResource(R.string.restore_done_button), working = false, enabled = true, onClick = onFinished)
            }
        }
    }
}

@Composable
private fun PrimaryAction(text: String, working: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().height(52.dp)) {
        if (working) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary) else Text(text)
    }
}
