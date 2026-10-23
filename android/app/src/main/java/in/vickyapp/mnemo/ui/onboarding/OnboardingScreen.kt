package `in`.vickyapp.mnemo.ui.onboarding

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import `in`.vickyapp.mnemo.R
import `in`.vickyapp.mnemo.backup.RestoreSource
import `in`.vickyapp.mnemo.data.settings.AppSettings
import `in`.vickyapp.mnemo.ui.backup.RestoreFlowScreen
import `in`.vickyapp.mnemo.ui.components.TimePickerDialog
import `in`.vickyapp.mnemo.ui.components.rememberClockFormatter
import kotlinx.coroutines.launch
import java.time.LocalTime

private const val PAGE_COUNT = 4
private const val REMINDER_PAGE = 2

/**
 * First-run pager (spec §4.1). Every page can be skipped; finishing or skipping both complete onboarding.
 * [onFinish] receives the reminder time if the user opted in on the third page, otherwise null.
 */
@Composable
fun OnboardingScreen(onFinish: (reminderTime: LocalTime?) -> Unit) {
    val pager = rememberPagerState { PAGE_COUNT }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val formatClock = rememberClockFormatter()

    var minuteOfDay by rememberSaveable { mutableIntStateOf(AppSettings.DEFAULT_REMINDER_TIME.toSecondOfDay() / 60) }
    var reminderOn by rememberSaveable { mutableStateOf(false) }
    var reminderDenied by rememberSaveable { mutableStateOf(false) }
    var pickingTime by remember { mutableStateOf(false) }
    var restoring by rememberSaveable { mutableStateOf(false) }
    val reminderTime = LocalTime.of(minuteOfDay / 60, minuteOfDay % 60)

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        reminderOn = granted
        reminderDenied = !granted
    }
    fun turnOnReminders() {
        val needed = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needed) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            reminderOn = true
            reminderDenied = false
        }
    }

    fun finish() = onFinish(reminderTime.takeIf { reminderOn })

    // Spec M6: a person with an encrypted backup can bring the diary back instead of starting empty.
    if (restoring) {
        BackHandler { restoring = false }
        RestoreFlowScreen(source = RestoreSource.Drive, onClose = { restoring = false }, onFinished = { onFinish(null) })
        return
    }
    val isLast = pager.currentPage == PAGE_COUNT - 1

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.safeDrawingPadding().fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = ::finish) { Text(stringResource(R.string.onboarding_skip)) }
            }
            HorizontalPager(state = pager, modifier = Modifier.weight(1f)) { page ->
                Column(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val (icon, title, body) = pageContent(page)
                    Box(
                        Modifier.size(120.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                    Spacer(Modifier.height(32.dp))
                    Text(
                        stringResource(title),
                        style = MaterialTheme.typography.headlineMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.semantics { heading() },
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        stringResource(body),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    if (page == 0) {
                        Spacer(Modifier.height(24.dp))
                        TextButton(onClick = { restoring = true }) { Text(stringResource(R.string.onboarding_restore)) }
                    }
                    if (page == REMINDER_PAGE) {
                        Spacer(Modifier.height(24.dp))
                        OutlinedButton(onClick = { pickingTime = true }) {
                            Icon(painterResource(R.drawable.ic_schedule), contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text(formatClock(reminderTime))
                        }
                        Spacer(Modifier.height(12.dp))
                        if (reminderOn) {
                            Text(
                                stringResource(R.string.onboarding_reminders_on, formatClock(reminderTime)),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        } else {
                            FilledTonalButton(onClick = ::turnOnReminders) { Text(stringResource(R.string.onboarding_turn_on_reminders)) }
                            if (reminderDenied) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    stringResource(R.string.onboarding_reminders_denied),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                            TextButton(onClick = { scope.launch { pager.animateScrollToPage(page + 1) } }) {
                                Text(stringResource(R.string.onboarding_not_now))
                            }
                        }
                    }
                }
            }
            PageDots(current = pager.currentPage)
            Button(
                onClick = {
                    if (isLast) finish() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp).height(52.dp),
            ) {
                Text(stringResource(if (isLast) R.string.onboarding_start_writing else R.string.onboarding_continue))
            }
        }
    }

    if (pickingTime) {
        TimePickerDialog(
            initial = reminderTime,
            onConfirm = {
                minuteOfDay = it.hour * 60 + it.minute
                pickingTime = false
            },
            onDismiss = { pickingTime = false },
        )
    }
}

@Composable
private fun PageDots(current: Int) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.Center,
    ) {
        repeat(PAGE_COUNT) { index ->
            val active = index == current
            Box(
                Modifier
                    .padding(horizontal = 4.dp)
                    .size(if (active) 10.dp else 8.dp)
                    .background(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, CircleShape),
            )
        }
    }
}

private data class PageContent(val icon: Int, val title: Int, val body: Int)

private fun pageContent(page: Int): PageContent = when (page) {
    0 -> PageContent(R.drawable.ic_lock, R.string.onboarding_1_title, R.string.onboarding_1_body)
    1 -> PageContent(R.drawable.ic_mic, R.string.onboarding_2_title, R.string.onboarding_2_body)
    2 -> PageContent(R.drawable.ic_notifications, R.string.onboarding_3_title, R.string.onboarding_3_body)
    else -> PageContent(R.drawable.ic_shield, R.string.onboarding_4_title, R.string.onboarding_4_body)
}
