package `in`.vickyapp.mnemo.ui.paywall

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import `in`.vickyapp.mnemo.R
import `in`.vickyapp.mnemo.platform.ads.RewardOutcome
import `in`.vickyapp.mnemo.ui.LocalAppContainer
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What a Pro-locked control shows while the paywall is still switched off in Remote Config (spec M5.3): the
 * small "Pro is coming soon" sheet of M2.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProComingSoonSheet(onDismiss: () -> Unit) {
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

/**
 * What a Pro-locked control shows while the paywall is off but a rewarded ad can pay for a Pro day (spec §4.9,
 * M5.4).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProDaySheet(onDismiss: () -> Unit) {
    val container = LocalAppContainer.current
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var noAd by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { container.ads.prepareRewarded() }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(painterResource(R.drawable.ic_workspace_premium), contentDescription = null, modifier = Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.pro_day_title), style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(R.string.pro_day_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (noAd) {
                Text(
                    stringResource(R.string.store_note_no_ad),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
            }
            Button(
                onClick = {
                    val host = activity ?: return@Button
                    busy = true
                    noAd = false
                    scope.launch {
                        // The reward must be recorded even if the sheet goes away while the ad is on screen.
                        val outcome = withContext(NonCancellable) { container.earnProDay(host) }
                        busy = false
                        when (outcome) {
                            RewardOutcome.Earned -> onDismiss()
                            RewardOutcome.NotEarned -> Unit
                            RewardOutcome.Unavailable -> noAd = true
                        }
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                if (busy) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                } else {
                    Text(stringResource(R.string.pro_day_watch))
                }
            }
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.pro_day_not_now)) }
        }
    }
}
