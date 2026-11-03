package `in`.vickyapp.mnemo.ui.editor

import `in`.vickyapp.mnemo.voice.whisper.WhisperModel
import androidx.compose.material3.LinearProgressIndicator
import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import `in`.vickyapp.mnemo.R
import `in`.vickyapp.mnemo.ui.components.mnemoTopBarColors
import `in`.vickyapp.mnemo.domain.AudioClip
import `in`.vickyapp.mnemo.domain.Entry
import `in`.vickyapp.mnemo.ui.components.MoodRow
import `in`.vickyapp.mnemo.ui.components.displayLabel
import `in`.vickyapp.mnemo.ui.components.formatDuration
import `in`.vickyapp.mnemo.ui.components.rememberLongDateFormatter
import `in`.vickyapp.mnemo.ui.theme.WallpaperScreen
import `in`.vickyapp.mnemo.ui.theme.wallpaperPanel
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * The full-screen editor of spec §4.3. Leaving it by Save or by Back does the same thing: a
 * non-empty entry is saved, an empty one is dropped silently.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    viewModel: EditorViewModel,
    onClose: () -> Unit,
    onSaved: (Entry) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val voiceLimitMs by viewModel.voiceLimitMs.collectAsStateWithLifecycle()
    val transcription by viewModel.transcription.collectAsStateWithLifecycle()
    val whisperModel by viewModel.whisperModel.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var datePickerOpen by rememberSaveable { mutableStateOf(false) }

    fun leave() {
        scope.launch {
            val saved = viewModel.saveOrDiscard()
            if (saved != null) onSaved(saved) else onClose()
        }
    }
    BackHandler(enabled = !state.voiceBusy) { leave() }

    val resources = LocalResources.current
    LaunchedEffect(viewModel) {
        // Resolved here so the view model never needs a Context.
        viewModel.messages.collect { snackbar.showSnackbar(resources.getString(it)) }
    }

    WallpaperScreen {
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = mnemoTopBarColors(),
                title = {},
                navigationIcon = {
                    IconButton(onClick = ::leave, enabled = !state.voiceBusy) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    TextButton(onClick = ::leave, enabled = state.loaded && !state.voiceBusy) {
                        Text(stringResource(R.string.action_save))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Over a wallpaper each group sits on a panel (spec M5.4); on the plain page these are just columns.
                Column(Modifier.wallpaperPanel(MaterialTheme.shapes.medium, padding = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    MetaRow(
                        state = state,
                        onPickDate = { datePickerOpen = true },
                        viewModel = viewModel,
                    )
                    MoodRow(selected = state.draft.mood, onSelect = viewModel::setMood)
                }

                Column(Modifier.wallpaperPanel(MaterialTheme.shapes.medium, padding = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    PlainField(
                        value = state.draft.title,
                        onValueChange = viewModel::setTitle,
                        placeholder = stringResource(R.string.editor_title_hint),
                        style = MaterialTheme.typography.headlineSmall,
                        singleLine = false,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                    )
                    PlainField(
                        value = state.draft.body,
                        onValueChange = viewModel::setBody,
                        placeholder = stringResource(R.string.editor_body_hint),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.heightIn(min = 220.dp),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    )
                    transcription?.let { status ->
                        TranscriptionRow(status, whisperModel, onDownload = viewModel::downloadModel)
                    }
                }

                Column(Modifier.wallpaperPanel(MaterialTheme.shapes.medium, padding = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    state.draft.audio.forEach { clip -> ClipRow(clip, onRemove = { viewModel.removeClip(clip) }) }

                    TagsSection(
                        tags = state.draft.tags,
                        onAdd = viewModel::addTags,
                        onRemove = viewModel::removeTag,
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .wallpaperPanel(RectangleShape)
                    .imePadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(onClick = viewModel::openVoiceSheet) {
                    Icon(painterResource(R.drawable.ic_mic), contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.editor_speak))
                }
            }
        }
    }

    }

    if (datePickerOpen) {
        DateDialog(
            initial = state.draft.entryDate,
            onPick = {
                viewModel.setDate(it)
                datePickerOpen = false
            },
            onDismiss = { datePickerOpen = false },
        )
    }

    if (state.voiceSheetOpen) {
        val context = LocalContext.current
        VoiceSheet(
            voiceState = viewModel.voice,
            transcribesAfterStop = viewModel.transcribesAfterStop,
            whisperModel = viewModel.whisperModel,
            onDownloadModel = viewModel::downloadModel,
            keepAudioInitially = state.keepAudioDefault,
            busy = state.voiceBusy,
            limitMs = voiceLimitMs,
            voiceLocale = state.voiceLocale,
            voiceLocales = state.voiceLocales,
            onLoadLocales = { viewModel.loadVoiceLocales(context) },
            onLocaleChange = viewModel::setVoiceLocale,
            onStart = viewModel::startRecording,
            onStop = viewModel::stopRecording,
            onDismiss = viewModel::closeVoiceSheet,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MetaRow(state: EditorState, onPickDate: () -> Unit, viewModel: EditorViewModel) {
    val formatDate = rememberLongDateFormatter()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AssistChip(
            onClick = onPickDate,
            label = { Text(formatDate(state.draft.entryDate)) },
            leadingIcon = {
                Icon(painterResource(R.drawable.ic_calendar_today), contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize))
            },
        )
        LocationChip(state, viewModel)
    }
}

@Composable
private fun LocationChip(state: EditorState, viewModel: EditorViewModel) {
    var menuOpen by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    val place = state.draft.location

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.fetchLocation() else viewModel.locationPermissionDenied()
    }
    val needsPermission = !viewModel.hasLocationPermission()

    Box {
        AssistChip(
            onClick = {
                when {
                    state.locating -> Unit
                    place != null -> menuOpen = true
                    needsPermission -> permission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                    else -> viewModel.fetchLocation()
                }
            },
            label = {
                Text(
                    when {
                        state.locating -> stringResource(R.string.editor_finding_place)
                        place != null -> place.displayLabel()
                        else -> stringResource(R.string.editor_add_place)
                    },
                )
            },
            leadingIcon = {
                if (state.locating) {
                    CircularProgressIndicator(Modifier.size(AssistChipDefaults.IconSize), strokeWidth = 2.dp)
                } else {
                    Icon(painterResource(R.drawable.ic_location_on), contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize))
                }
            },
        )
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.editor_place_rename)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_edit), contentDescription = null) },
                onClick = { menuOpen = false; renaming = true },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.editor_place_remove)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_close), contentDescription = null) },
                onClick = { menuOpen = false; viewModel.removeLocation() },
            )
        }
    }

    if (renaming && place != null) {
        var name by remember { mutableStateOf(place.placeName.orEmpty()) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text(stringResource(R.string.editor_place_rename)) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.editor_place_name)) },
                )
            },
            confirmButton = {
                TextButton(onClick = { viewModel.renameLocation(name); renaming = false }) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateDialog(initial: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    // The picker speaks UTC midnights; a memory cannot belong to a day that has not happened yet.
    val todayUtc = LocalDate.now().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= todayUtc
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    pickerState.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                    onDismiss()
                },
            ) { Text(stringResource(R.string.action_ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    ) {
        DatePicker(state = pickerState)
    }
}

@Composable
private fun ClipRow(clip: AudioClip, onRemove: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_mic), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            stringResource(R.string.editor_clip, formatDuration(clip.durationMs)),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f).padding(start = 12.dp),
        )
        IconButton(onClick = onRemove) {
            Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.editor_clip_remove))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagsSection(tags: List<String>, onAdd: (String) -> Unit, onRemove: (String) -> Unit) {
    var adding by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }

    fun commit() {
        if (draft.isNotBlank()) onAdd(draft)
        draft = ""
        adding = false
    }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        tags.forEach { tag ->
            InputChip(
                selected = false,
                onClick = { onRemove(tag) },
                label = { Text("#$tag") },
                trailingIcon = {
                    Icon(
                        painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.editor_tag_remove, tag),
                        modifier = Modifier.size(InputChipIconSize),
                    )
                },
            )
        }
        if (adding) {
            LaunchedEffect(Unit) { focus.requestFocus() }
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                singleLine = true,
                placeholder = { Text(stringResource(R.string.editor_tag_hint)) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { commit() }),
                modifier = Modifier.width(180.dp).focusRequester(focus),
            )
        } else {
            AssistChip(
                onClick = { adding = true },
                label = { Text(stringResource(R.string.editor_add_tag)) },
                leadingIcon = {
                    Icon(painterResource(R.drawable.ic_tag), contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize))
                },
            )
        }
    }
}

private val InputChipIconSize = 18.dp

/** A borderless field for writing: the page, not a form. */
@Composable
private fun PlainField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    singleLine: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    val color = MaterialTheme.colorScheme.onBackground
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        textStyle = style.copy(color = color),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        singleLine = singleLine,
        keyboardOptions = keyboardOptions,
        modifier = modifier.fillMaxWidth(),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) {
                    Text(placeholder, style = style, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f))
                }
                inner()
            }
        },
    )
}

/** A kept clip of this entry is still being written down on the phone (spec §4.4, below API 33). */
@Composable
private fun TranscriptionRow(status: TranscriptionStatus, model: WhisperModel.State, onDownload: () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            when {
                status.needsModel -> stringResource(R.string.editor_transcribing_needs_model)
                status.percent != null -> stringResource(R.string.editor_transcribing, status.percent)
                else -> stringResource(R.string.editor_transcribing_queued)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (status.needsModel) {
            WhisperModelPrompt(model, onDownload)
        } else {
            val percent = status.percent
            if (percent != null) LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
    }
}
