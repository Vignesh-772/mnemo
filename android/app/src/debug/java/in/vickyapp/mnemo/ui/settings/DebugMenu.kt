package `in`.vickyapp.mnemo.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import `in`.vickyapp.mnemo.AppContainer
import `in`.vickyapp.mnemo.BuildConfig
import `in`.vickyapp.mnemo.data.settings.AppSettings
import `in`.vickyapp.mnemo.data.settings.SettingKeys
import `in`.vickyapp.mnemo.domain.DebugOverrides
import `in`.vickyapp.mnemo.domain.ReminderPlanner
import `in`.vickyapp.mnemo.domain.SampleData
import `in`.vickyapp.mnemo.reminders.ReminderScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalTime
import java.time.ZoneId

/** The Debug menu of spec §4.8. It exists only in debug builds: this file lives in the debug source set. */
fun LazyListScope.debugSection(container: AppContainer, settings: AppSettings) {
    item {
        Column(Modifier.fillMaxWidth()) {
            HorizontalDivider(Modifier.padding(top = 24.dp))
            Text(
                "Debug",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp).semantics { heading() },
            )
        }
    }
    item { RemoteConfigOverrides(container, settings) }
    item { DebugActions(container, settings) }
}

@Composable
private fun RemoteConfigOverrides(container: AppContainer, settings: AppSettings) {
    val scope = rememberCoroutineScope()
    val effective by container.config.collectAsState()
    val current = settings.debugOverrides ?: DebugOverrides()
    var min by remember(current) { mutableStateOf(current.minVersion?.toString().orEmpty()) }
    var recommended by remember(current) { mutableStateOf(current.recommendedVersion?.toString().orEmpty()) }
    var paywall by remember(current) { mutableStateOf(current.paywallEnabled) }

    fun save(overrides: DebugOverrides?) {
        scope.launch { container.settings.setDebugOverrides(overrides) }
    }

    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Remote Config overrides", style = MaterialTheme.typography.titleSmall)
        Text(
            "Effective now: min=${effective.minVersionAndroid}, recommended=${effective.recommendedVersionAndroid}, " +
                "paywall_enabled=${effective.paywallEnabled}. This build's versionCode is ${BuildConfig.VERSION_CODE}.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = min,
            onValueChange = { min = it.filter(Char::isDigit) },
            label = { Text("min_version_android (blank = remote)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = recommended,
            onValueChange = { recommended = it.filter(Char::isDigit) },
            label = { Text("recommended_version_android (blank = remote)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
        val options = listOf<Pair<Boolean?, String>>(null to "Remote", true to "On", false to "Off")
        Text("paywall_enabled", style = MaterialTheme.typography.bodySmall)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, (value, label) ->
                SegmentedButton(
                    selected = paywall == value,
                    onClick = { paywall = value },
                    shape = SegmentedButtonDefaults.itemShape(index, options.size),
                ) { Text(label) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                save(DebugOverrides(min.toIntOrNull(), recommended.toIntOrNull(), paywall).takeIf { it != DebugOverrides() })
            }) { Text("Apply") }
            OutlinedButton(onClick = { save(null) }) { Text("Clear") }
        }
        OutlinedButton(onClick = { min = "999"; save(DebugOverrides(999, recommended.toIntOrNull(), paywall)) }) {
            Text("Set min = 999 (forced update)")
        }
    }
}

@Composable
private fun DebugActions(container: AppContainer, settings: AppSettings) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var showPending by remember { mutableStateOf(false) }

    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { throw RuntimeException("Crash triggered from the Debug menu") }, modifier = Modifier.fillMaxWidth()) {
            Text("Crash now")
        }
        OutlinedButton(
            onClick = {
                scope.launch {
                    container.settings.set(SettingKeys.OnboardingCompleted, false)
                    container.settings.set(SettingKeys.CoachSpeakShown, false)
                    container.settings.set(SettingKeys.Restored, false)
                    status = "Onboarding reset. It shows on the next launch if the diary has no entries."
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Reset onboarding") }
        OutlinedButton(
            onClick = {
                scope.launch {
                    val samples = SampleData.generate(container.clock.instant(), ZoneId.systemDefault())
                    withContext(Dispatchers.IO) { container.entries.insertAll(samples) }
                    status = "Seeded ${samples.size} sample entries over the last 400 days."
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Seed 30 sample entries") }
        OutlinedButton(onClick = { showPending = true }, modifier = Modifier.fillMaxWidth()) { Text("Show pending notifications") }
        OutlinedButton(
            onClick = {
                scope.launch(Dispatchers.IO) { container.reminders.onReminderFired(container.clock.instant()) }
                status = "Fired the daily reminder (skipped if today already has an entry)."
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Fire daily reminder now") }
        OutlinedButton(
            onClick = {
                scope.launch(Dispatchers.IO) { container.reminders.onOnThisDayFired(container.clock.instant()) }
                status = "Fired On this day (silent when nothing matches today's date)."
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Fire On this day now") }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }

    if (showPending) {
        val report by produceState("Checking…") {
            value = withContext(Dispatchers.IO) { pendingReport(container, settings) }
        }
        AlertDialog(
            onDismissRequest = { showPending = false },
            title = { Text("Pending notifications") },
            text = { Text(report, style = MaterialTheme.typography.bodyMedium) },
            confirmButton = { TextButton(onClick = { showPending = false }) { Text("Close") } },
        )
    }
}

private suspend fun pendingReport(container: AppContainer, settings: AppSettings): String {
    val zone = ZoneId.systemDefault()
    val now = container.clock.instant()
    val dates = container.entries.datesWithEntriesFrom(now.atZone(zone).toLocalDate())
    val reminder = if (settings.reminderEnabled) {
        ReminderPlanner.nextReminder(now, zone, settings.reminderTime, dates).toString()
    } else {
        "off"
    }
    val onThisDay = if (settings.onThisDayEnabled) {
        ReminderPlanner.nextOccurrence(now, zone, LocalTime.of(9, 0)).toString()
    } else {
        "off"
    }
    val reminderArmed = container.reminders.isArmed(ReminderScheduler.Kind.Reminder)
    val onThisDayArmed = container.reminders.isArmed(ReminderScheduler.Kind.OnThisDay)
    val showing = container.notifier.activeTags().ifEmpty { listOf("none") }.joinToString()
    return buildString {
        appendLine("Daily reminder: next $reminder (alarm registered: $reminderArmed)")
        appendLine()
        appendLine("On this day: next $onThisDay (alarm registered: $onThisDayArmed)")
        appendLine()
        append("Currently showing: $showing")
    }
}
