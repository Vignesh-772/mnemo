package `in`.vickyapp.mnemo.ui.backup

import android.content.ClipData
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import `in`.vickyapp.mnemo.R
import `in`.vickyapp.mnemo.backup.BackupCrypto
import `in`.vickyapp.mnemo.backup.BackupError
import `in`.vickyapp.mnemo.backup.BackupSecret
import `in`.vickyapp.mnemo.backup.BackupSecretRules
import kotlinx.coroutines.launch

private enum class SecretKind { Password, Key }

/**
 * Sets or changes what protects the backup: a password typed twice, or a 64-digit key shown once and typed back (spec
 * M6). Either way Mnemo keeps neither: the wrapped backup key is all that is stored, so a forgotten secret cannot be
 * recovered. Nothing here is written to a log, and the key shown is made fresh each time the sheet opens.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupSecretSheet(configured: Boolean, onSave: suspend (BackupSecret) -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var kind by rememberSaveable { mutableStateOf(SecretKind.Password) }
    var password by rememberSaveable { mutableStateOf("") }
    var confirmation by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    // A key that survives rotation, so it cannot change under the person while they copy it down.
    val key = rememberSaveable { BackupCrypto.makeKey() }
    var typedKey by rememberSaveable { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<BackupError?>(null) }
    val clipboard = LocalClipboard.current
    var copied by remember { mutableStateOf(false) }

    val canSave = !working && when (kind) {
        SecretKind.Password -> BackupSecretRules.passwordIsValid(password, confirmation)
        SecretKind.Key -> BackupSecretRules.keyMatches(typedKey, key)
    }

    fun save() {
        working = true
        failure = null
        scope.launch {
            try {
                onSave(if (kind == SecretKind.Password) BackupSecret.Password(password) else BackupSecret.Key(key))
                onDismiss()
            } catch (e: BackupError) {
                failure = e
            } finally {
                working = false
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!working) onDismiss() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.secret_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.secret_protect_with), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf(SecretKind.Password to R.string.secret_kind_password, SecretKind.Key to R.string.secret_kind_key).forEachIndexed { index, (value, label) ->
                    SegmentedButton(selected = kind == value, onClick = { kind = value }, shape = SegmentedButtonDefaults.itemShape(index, 2)) {
                        Text(stringResource(label))
                    }
                }
            }

            when (kind) {
                SecretKind.Password -> {
                    PasswordField(stringResource(R.string.secret_password), password, showPassword, { password = it }, { showPassword = !showPassword })
                    PasswordField(stringResource(R.string.secret_password_again), confirmation, showPassword, { confirmation = it }, null)
                    BackupSecretRules.passwordProblem(password, confirmation)?.let { Problem(it) }
                    Text(
                        stringResource(R.string.secret_password_footer, BackupCrypto.MINIMUM_PASSWORD_LENGTH),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                SecretKind.Key -> {
                    val shown = BackupCrypto.displayKey(key)
                    val spoken = stringResource(R.string.secret_key_description, shown.replace(" ", ", "))
                    Text(stringResource(R.string.secret_key_header), style = MaterialTheme.typography.titleSmall)
                    SelectionContainer {
                        Text(
                            shown,
                            style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                            modifier = Modifier.semantics { contentDescription = spoken }.testTag("backup-key"),
                        )
                    }
                    OutlinedButton(onClick = {
                        scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Mnemo backup key", shown))) }
                        copied = true
                    }) {
                        Icon(painterResource(R.drawable.ic_content_copy), contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                        Text(stringResource(if (copied) R.string.secret_key_copied else R.string.secret_key_copy))
                    }
                    OutlinedTextField(
                        value = typedKey,
                        onValueChange = { typedKey = it },
                        label = { Text(stringResource(R.string.secret_key_again)) },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (BackupSecretRules.keyIsWrong(typedKey, key)) {
                        Text(stringResource(R.string.secret_key_mismatch), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    Text(stringResource(R.string.secret_key_footer), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            failure?.let { Problem(it) }
            Button(onClick = ::save, enabled = canSave, modifier = Modifier.fillMaxWidth()) {
                if (working) {
                    CircularProgressIndicator(Modifier.padding(2.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                } else {
                    Text(stringResource(if (configured) R.string.secret_save else R.string.secret_turn_on))
                }
            }
        }
    }
}

@Composable
private fun Problem(error: BackupError) {
    Text(error.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
}

@Composable
private fun PasswordField(label: String, value: String, visible: Boolean, onChange: (String) -> Unit, onToggle: (() -> Unit)?) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
        trailingIcon = onToggle?.let {
            {
                IconButton(onClick = it) {
                    Icon(
                        painterResource(if (visible) R.drawable.ic_visibility_off else R.drawable.ic_visibility),
                        contentDescription = stringResource(if (visible) R.string.secret_hide_password else R.string.secret_show_password),
                    )
                }
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}
