package `in`.vickyapp.mnemo.backup

import android.accounts.Account
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import `in`.vickyapp.mnemo.data.settings.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

/** Where the sign-in stands after asking Google: done, or waiting for the person on Google's consent screen. */
sealed interface AuthStep {
    data class Granted(val email: String?) : AuthStep

    /** Google needs the person: launch [pendingIntent] and hand its result to [DriveAuthorizer.finish]. */
    class NeedsConsent(val pendingIntent: PendingIntent) : AuthStep
}

/** What the backup needs of the Google account, so the controller can be tested without Google Play services. */
interface DriveAccount : DriveTokenProvider {
    suspend fun begin(): AuthStep

    suspend fun finish(data: Intent?): AuthStep.Granted

    suspend fun disconnect()
}

/**
 * The Google authorization of spec M6: `Identity.getAuthorizationClient(…).authorize(…)` for the scope
 * `drive.appdata`, with the consent screen's PendingIntent handled by the caller. Only the account's email is
 * remembered; access tokens are asked for when needed and never stored by this app.
 */
class DriveAuthorizer(private val context: Context, private val settings: SettingsRepository) : DriveAccount {
    private val client get() = Identity.getAuthorizationClient(context)

    private suspend fun request(): AuthorizationRequest {
        val builder = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SCOPE)))
        // Once connected, the same account is used every time, with no chooser.
        settings.settings.first().backupAccountEmail?.let { builder.setAccount(Account(it, "com.google")) }
        return builder.build()
    }

    /** Starts connecting: straight to [AuthStep.Granted] if Google already has the person's consent, else [AuthStep.NeedsConsent]. */
    override suspend fun begin(): AuthStep = try {
        val result = client.authorize(request()).await()
        if (result.hasResolution()) AuthStep.NeedsConsent(requireNotNull(result.pendingIntent)) else granted(result)
    } catch (e: ApiException) {
        throw map(e)
    }

    /** The result of Google's consent screen. A cancelled screen ends the attempt without an error to show. */
    override suspend fun finish(data: Intent?): AuthStep.Granted = try {
        granted(client.getAuthorizationResultFromIntent(data ?: throw BackupError.Cancelled))
    } catch (e: ApiException) {
        throw map(e)
    }

    private suspend fun granted(result: AuthorizationResult): AuthStep.Granted {
        // Google's consent screen lets the person untick a permission, so what was granted is checked, not assumed.
        if (result.accessToken == null || SCOPE !in result.grantedScopes) throw BackupError.DriveAccessNotGranted
        val email = result.toGoogleSignInAccount()?.email
        settings.setBackupAccount(connected = true, email = email ?: settings.settings.first().backupAccountEmail)
        return AuthStep.Granted(email)
    }

    /** An access token for the connected account, without any screen. Needing the person again means [BackupError.NotSignedIn]. */
    override suspend fun token(forceRefresh: Boolean): String = try {
        if (!settings.settings.first().backupConnected) throw BackupError.NotSignedIn
        var result = client.authorize(request()).await()
        val stale = result.accessToken
        if (forceRefresh && stale != null) {
            client.clearToken(ClearTokenRequest.builder().setToken(stale).build()).await()
            result = client.authorize(request()).await()
        }
        if (result.hasResolution()) throw BackupError.NotSignedIn
        result.accessToken?.takeIf { SCOPE in result.grantedScopes } ?: throw BackupError.DriveAccessNotGranted
    } catch (e: ApiException) {
        throw map(e)
    }

    /** Forgets the connection here and, best effort, takes Google's permission back. The backup key on this phone is left alone. */
    override suspend fun disconnect() {
        val email = settings.settings.first().backupAccountEmail
        settings.setBackupAccount(connected = false, email = null)
        if (email != null) {
            runCatching {
                withContext(Dispatchers.Main) {
                    client.revokeAccess(RevokeAccessRequest.builder().setAccount(Account(email, "com.google")).setScopes(listOf(Scope(SCOPE))).build()).await()
                }
            }
        }
    }

    private fun map(e: ApiException): BackupError = when (e.statusCode) {
        CommonStatusCodes.NETWORK_ERROR, CommonStatusCodes.TIMEOUT -> BackupError.Network
        CommonStatusCodes.CANCELED -> BackupError.Cancelled
        else -> BackupError.Drive(e.statusCode)
    }

    companion object {
        const val SCOPE = "https://www.googleapis.com/auth/drive.appdata"
    }
}
