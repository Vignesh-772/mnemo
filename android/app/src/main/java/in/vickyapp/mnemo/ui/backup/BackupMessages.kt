package `in`.vickyapp.mnemo.ui.backup

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import `in`.vickyapp.mnemo.R
import `in`.vickyapp.mnemo.backup.BackupCrypto
import `in`.vickyapp.mnemo.backup.BackupError

/** The words for a backup failure. None of them can contain a key, a password or diary text, because the errors carry none. */
@Composable
fun BackupError.text(): String = when (this) {
    BackupError.NotConfigured -> stringResource(R.string.backup_error_not_configured)
    BackupError.NotSignedIn -> stringResource(R.string.backup_error_not_signed_in)
    BackupError.DriveAccessNotGranted -> stringResource(R.string.backup_error_drive_access)
    BackupError.PasswordTooShort -> stringResource(R.string.backup_error_password_too_short, BackupCrypto.MINIMUM_PASSWORD_LENGTH)
    BackupError.PasswordsDoNotMatch -> stringResource(R.string.backup_error_passwords_differ)
    BackupError.InvalidKey -> stringResource(R.string.backup_error_invalid_key)
    BackupError.WrongSecret -> stringResource(R.string.backup_error_wrong_secret)
    BackupError.NoBackup -> stringResource(R.string.backup_error_no_backup)
    is BackupError.UnsupportedVersion -> stringResource(R.string.backup_error_unsupported_version)
    BackupError.Corrupt -> stringResource(R.string.backup_error_corrupt)
    BackupError.ChecksumMismatch -> stringResource(R.string.backup_error_checksum)
    BackupError.ForeignBackup -> stringResource(R.string.backup_error_foreign)
    BackupError.WifiRequired -> stringResource(R.string.backup_error_wifi)
    BackupError.Network -> stringResource(R.string.backup_error_network)
    is BackupError.Drive -> stringResource(R.string.backup_error_drive, status)
    BackupError.Cancelled -> stringResource(R.string.backup_error_cancelled)
    BackupError.CryptoFailure -> stringResource(R.string.backup_error_crypto)
}

/** Anything that is not a [BackupError] (which only a bug could produce) is shown without detail. */
fun Throwable.asBackupError(): BackupError = this as? BackupError ?: BackupError.Corrupt
