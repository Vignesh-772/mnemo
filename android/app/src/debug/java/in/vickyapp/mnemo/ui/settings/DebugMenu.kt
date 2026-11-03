package `in`.vickyapp.mnemo.ui.settings

import `in`.vickyapp.mnemo.domain.Uuid7
import `in`.vickyapp.mnemo.domain.EntrySource
import `in`.vickyapp.mnemo.domain.EntryDraft
import `in`.vickyapp.mnemo.domain.AudioClip
import `in`.vickyapp.mnemo.domain.ProDay
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.material3.Switch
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import `in`.vickyapp.mnemo.AppContainer
import `in`.vickyapp.mnemo.backup.BackupCrypto
import `in`.vickyapp.mnemo.backup.BackupError
import `in`.vickyapp.mnemo.backup.BackupFiles
import `in`.vickyapp.mnemo.backup.RestoreSource
import `in`.vickyapp.mnemo.ui.backup.RestoreFlowScreen
import java.io.File
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import `in`.vickyapp.mnemo.BuildConfig
import `in`.vickyapp.mnemo.data.settings.AppSettings
import `in`.vickyapp.mnemo.data.settings.SettingKeys
import `in`.vickyapp.mnemo.domain.DebugOverrides
import `in`.vickyapp.mnemo.domain.ProductIds
import `in`.vickyapp.mnemo.domain.ThemeTier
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
    item { ProOverrides(container, settings) }
    item { BackupDebug(container) }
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
    var ads by remember(current) { mutableStateOf(current.adsEnabled) }
    var graceDays by remember(current) { mutableStateOf(current.adsGraceDays?.toString().orEmpty()) }
    var feedInterval by remember(current) { mutableStateOf(current.adsFeedInterval?.toString().orEmpty()) }

    // The Pro pretending below lives in the same stored object, so every save starts from what is stored.
    fun save(overrides: DebugOverrides) {
        scope.launch { container.settings.setDebugOverrides(overrides.takeIf { it != DebugOverrides() }) }
    }
    fun applied() = current.copy(
        minVersion = min.toIntOrNull(),
        recommendedVersion = recommended.toIntOrNull(),
        paywallEnabled = paywall,
        adsEnabled = ads,
        adsGraceDays = graceDays.toIntOrNull(),
        adsFeedInterval = feedInterval.toIntOrNull(),
    )

    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Remote Config overrides", style = MaterialTheme.typography.titleSmall)
        Text(
            "Effective now: min=${effective.minVersionAndroid}, recommended=${effective.recommendedVersionAndroid}, " +
                "paywall_enabled=${effective.paywallEnabled}, ads_enabled=${effective.adsEnabled}, " +
                "ads_grace_days=${effective.adsGraceDays}, ads_feed_interval=${effective.adsFeedInterval}. " +
                "This build's versionCode is ${BuildConfig.VERSION_CODE}.",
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
        TriState("paywall_enabled", paywall) { paywall = it }
        TriState("ads_enabled", ads) { ads = it }
        OutlinedTextField(
            value = graceDays,
            onValueChange = { graceDays = it.filter(Char::isDigit) },
            label = { Text("ads_grace_days (blank = remote)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = feedInterval,
            onValueChange = { feedInterval = it.filter(Char::isDigit) },
            label = { Text("ads_feed_interval (blank = remote)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { save(applied()) }) { Text("Apply") }
            OutlinedButton(
                onClick = {
                    save(
                        current.copy(
                            minVersion = null, recommendedVersion = null, paywallEnabled = null,
                            adsEnabled = null, adsGraceDays = null, adsFeedInterval = null,
                        ),
                    )
                },
            ) { Text("Clear") }
        }
        OutlinedButton(onClick = { min = "999"; save(applied().copy(minVersion = 999)) }) {
            Text("Set min = 999 (forced update)")
        }
        OutlinedButton(onClick = { ads = true; graceDays = "0"; save(applied().copy(adsEnabled = true, adsGraceDays = 0)) }) {
            Text("Ads on, no grace period")
        }
    }
}

/** Remote (null), On or Off, for a Remote Config boolean. */
@Composable
private fun TriState(label: String, value: Boolean?, onChange: (Boolean?) -> Unit) {
    val options = listOf<Pair<Boolean?, String>>(null to "Remote", true to "On", false to "Off")
    Text(label, style = MaterialTheme.typography.bodySmall)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, (option, text) ->
            SegmentedButton(
                selected = value == option,
                onClick = { onChange(option) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
            ) { Text(text) }
        }
    }
}

/** M5: pretend to be Pro or to own an exclusive theme, and look at the ads and trial state. Debug builds only. */
@Composable
private fun ProOverrides(container: AppContainer, settings: AppSettings) {
    val scope = rememberCoroutineScope()
    val current = settings.debugOverrides ?: DebugOverrides()
    val entitlements by container.entitlements.entitlements.collectAsState()
    val showAds by container.ads.shouldShowAds.collectAsState()
    val consentDone by container.ads.consentDone.collectAsState()
    val nativeAds by container.ads.nativeAds.collectAsState()
    val rewardedReady by container.ads.rewardedReady.collectAsState()

    fun save(overrides: DebugOverrides) {
        scope.launch { container.settings.setDebugOverrides(overrides.takeIf { it != DebugOverrides() }) }
    }

    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Pro and ads", style = MaterialTheme.typography.titleSmall)
        Text(
            "Effective: pro=${entitlements.isPro}, owned=${entitlements.ownedProducts.sorted().ifEmpty { listOf("none") }.joinToString()}. " +
                "Ads: show=$showAds, consent=$consentDone, native loaded=${nativeAds.size}, rewarded ready=$rewardedReady. " +
                "Theme trial: ${settings.themeTrial?.let { "${it.themeId} until ${it.untilMs}" } ?: "none"}. " +
                "Pro day until: ${entitlements.proDayUntil ?: "none"}.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        DebugSwitch("Pretend Pro", current.pretendPro) { save(current.copy(pretendPro = it)) }
        container.themes.themes.filter { it.tier == ThemeTier.Paid }.forEach { theme ->
            val productId = ProductIds.forTheme(theme) ?: return@forEach
            DebugSwitch("Pretend owns ${theme.name}", productId in current.pretendOwned) { owned ->
                save(current.copy(pretendOwned = if (owned) current.pretendOwned + productId else current.pretendOwned - productId))
            }
        }
        OutlinedButton(
            onClick = { scope.launch { container.settings.clearThemeTrial() } },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("End the 24 h theme trial") }
        OutlinedButton(
            onClick = { scope.launch { container.settings.startProDay(ProDay.endFrom(container.clock.millis()), null) } },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Start a Pro day without an ad") }
        OutlinedButton(
            onClick = { scope.launch { container.settings.set(SettingKeys.ProTrialUntil, null) } },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("End the Pro day") }
        // Spec §12: the below-API-33 voice path (record, then Whisper) on a newer phone or the emulator.
        DebugSwitch("Use the Android 12 voice path", current.legacyVoicePath) { save(current.copy(legacyVoicePath = it)) }
    }
}

@Composable
private fun DebugSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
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
        WhisperDebug(container, settings) { status = it }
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

/**
 * M6: the backup's pipeline without Google. "Export" writes the same files Drive would hold into an app folder,
 * "Import" restores from that folder through the same screens, and "Delete all entries" makes the round trip visible.
 * Debug builds only (this file lives in the debug source set).
 */
@Composable
private fun BackupDebug(container: AppContainer) {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var importing by remember { mutableStateOf(false) }

    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Backup", style = MaterialTheme.typography.titleSmall)
        OutlinedButton(
            onClick = {
                scope.launch {
                    status = try {
                        container.backup.debugExport()
                        "Exported to the debug folder (header ${File(container.backup.debugFolder, BackupFiles.HEADER).length()} bytes)."
                    } catch (e: BackupError) {
                        "Export failed: ${e::class.simpleName}. Set a backup password first."
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Export backup to file") }
        OutlinedButton(onClick = { importing = true }, modifier = Modifier.fillMaxWidth()) { Text("Import backup from file") }
        OutlinedButton(
            onClick = {
                scope.launch(Dispatchers.IO) {
                    val all = container.entries.all()
                    all.forEach { container.entries.delete(it.id) }
                    status = "Deleted ${all.size} entries."
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Delete all entries") }
        OutlinedButton(
            onClick = {
                scope.launch(Dispatchers.Default) {
                    val salt = ByteArray(16) { (it * 7).toByte() }
                    val password = "Ninaivu-நினைவு-✓ 2026"
                    val platform = BackupCrypto.deriveKey(password, salt, 1000)
                    val reference = referencePbkdf2(password.toByteArray(Charsets.UTF_8), salt, 1000)
                    status = "PBKDF2 on this device matches the reference over UTF-8: ${platform.contentEquals(reference)}"
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Backup crypto self-test") }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }

    if (importing) {
        Dialog(onDismissRequest = { importing = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize()) {
                RestoreFlowScreen(
                    source = RestoreSource.Folder(container.backup.debugFolder),
                    onClose = { importing = false },
                    onFinished = { importing = false },
                )
            }
        }
    }
}

/** PBKDF2-HMAC-SHA256 spelled out with a plain HMAC, to check what this device's SecretKeyFactory does with non-ASCII passwords. */
private fun referencePbkdf2(password: ByteArray, salt: ByteArray, iterations: Int): ByteArray {
    val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(password, "HmacSHA256")) }
    mac.update(salt)
    mac.update(byteArrayOf(0, 0, 0, 1))
    var u = mac.doFinal()
    val t = u.copyOf()
    repeat(iterations - 1) {
        u = mac.doFinal(u)
        for (i in t.indices) t[i] = (t[i].toInt() xor u[i].toInt()).toByte()
    }
    return t
}

/**
 * Spec §12 on the emulator: `adb push clip.m4a /sdcard/Android/data/in.vickyapp.mnemo/files/whisper-test.m4a`, then
 * this makes a voice entry from it and queues it, so the model download, Whisper and the delivery into a saved
 * entry all run as they would after a real recording.
 */
@Composable
private fun WhisperDebug(container: AppContainer, settings: AppSettings, onStatus: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val model by container.whisperModel.state.collectAsState()
    val pending by container.transcriber.pending.collectAsState()
    val progress by container.transcriber.progress.collectAsState()
    Text(
        "Whisper: model=$model, supported=${container.transcriber.supported}, pending=${pending.size}, " +
            "progress=${progress?.second ?: "-"}, voice path=${if (container.voice.transcribesAfterStop) "record then Whisper" else "tee"}.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedButton(onClick = { container.whisperModel.download() }, modifier = Modifier.fillMaxWidth()) { Text("Whisper: download the model") }
    OutlinedButton(
        onClick = {
            scope.launch(Dispatchers.IO) {
                val source = File(context.getExternalFilesDir(null), "whisper-test.m4a")
                if (!source.isFile) {
                    onStatus("Push a clip to ${source.path} first.")
                    return@launch
                }
                val scratch = File(context.cacheDir, "whisper-test-${System.nanoTime()}.m4a")
                source.copyTo(scratch, overwrite = true)
                // Not `use`: MediaMetadataRetriever is only AutoCloseable from API 29.
                val retriever = android.media.MediaMetadataRetriever()
                val durationMs = runCatching {
                    retriever.setDataSource(scratch.path)
                    retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong()
                }.getOrNull() ?: 0L
                retriever.release()
                val clipId = Uuid7.generate()
                container.audioStore.adopt(scratch, clipId)
                val clip = AudioClip(clipId, container.audioStore.fileNameFor(clipId), durationMs, container.clock.millis())
                container.entries.save(
                    EntryDraft(entryDate = java.time.LocalDate.now(container.clock), audio = listOf(clip), source = EntrySource.Voice),
                )
                container.transcriber.enqueue(clip, settings.voiceLocale)
                onStatus("Queued a ${durationMs / 1000} s voice entry for Whisper (${settings.voiceLocale}).")
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Whisper: voice entry from whisper-test.m4a") }
}
