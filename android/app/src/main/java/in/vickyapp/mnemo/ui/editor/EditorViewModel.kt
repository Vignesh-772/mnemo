package `in`.vickyapp.mnemo.ui.editor

import android.content.Context
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import `in`.vickyapp.mnemo.AppContainer
import `in`.vickyapp.mnemo.R
import `in`.vickyapp.mnemo.data.settings.SettingKeys
import `in`.vickyapp.mnemo.domain.AudioClip
import `in`.vickyapp.mnemo.domain.Entry
import `in`.vickyapp.mnemo.domain.EntryDraft
import `in`.vickyapp.mnemo.domain.EntrySource
import `in`.vickyapp.mnemo.domain.Paragraphs
import `in`.vickyapp.mnemo.domain.Place
import `in`.vickyapp.mnemo.domain.Tags
import `in`.vickyapp.mnemo.domain.VoiceLimits
import `in`.vickyapp.mnemo.ui.nav.Route
import `in`.vickyapp.mnemo.voice.SupportedLocales
import `in`.vickyapp.mnemo.voice.VoiceRecorder
import `in`.vickyapp.mnemo.voice.whisper.WhisperModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

data class EditorState(
    val loaded: Boolean = false,
    val isNew: Boolean = true,
    val draft: EntryDraft,
    val locating: Boolean = false,
    val voiceSheetOpen: Boolean = false,
    /** True from the tap on record until the result is in, including the short finishing phase. */
    val voiceBusy: Boolean = false,
    val keepAudioDefault: Boolean = true,
    /** The speech language for the next recording: the `voice_locale` setting, which the sheet can change. */
    val voiceLocale: String = "",
    /** What the recognizer offers, loaded when the sheet's language picker is first opened. */
    val voiceLocales: List<String> = emptyList(),
)

/** A clip of the open entry waiting for Whisper: [percent] while it runs, or [needsModel] while the model is missing. */
data class TranscriptionStatus(val percent: Int?, val needsModel: Boolean)

class EditorViewModel(private val container: AppContainer, private val route: Route.Editor) : ViewModel() {
    private val entries = container.entries

    private val _state = MutableStateFlow(
        EditorState(
            isNew = route.entryId == null,
            draft = EntryDraft(entryDate = LocalDate.now(container.clock)),
        ),
    )
    val state: StateFlow<EditorState> = _state.asStateFlow()

    private val messageChannel = Channel<Int>(Channel.BUFFERED)

    /** One-shot snackbar messages as string-resource ids. */
    val messages = messageChannel.receiveAsFlow()

    val voice get() = container.voice.state

    /** Below API 33 a kept recording is written down after Stop by Whisper (spec §4.4, §12). */
    val transcribesAfterStop get() = container.voice.transcribesAfterStop
    val whisperModel get() = container.whisperModel.state

    fun downloadModel() = container.whisperModel.download()

    /** A clip of this draft still waiting for its text: how far along it is, or why it waits. */
    val transcription: StateFlow<TranscriptionStatus?> = combine(
        _state.map { s -> s.draft.audio.map { it.id }.toSet() },
        container.transcriber.pending,
        container.transcriber.progress,
        container.whisperModel.state,
    ) { clipIds, pending, progress, model ->
        val waiting = clipIds intersect pending
        when {
            waiting.isEmpty() -> null
            model != WhisperModel.State.Ready -> TranscriptionStatus(percent = null, needsModel = true)
            else -> TranscriptionStatus(percent = progress?.takeIf { it.first in waiting }?.second, needsModel = false)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Clips whose text comes to this editor rather than straight into the database. */
    private val claimed = mutableSetOf<String>()

    /** How long one recording may run: 3 minutes, or 30 with Pro (spec M5.2). */
    val voiceLimitMs: StateFlow<Long> = container.entitlements.entitlements
        .map { VoiceLimits.maxDurationMs(it.isPro) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), VoiceLimits.FREE_MS)

    /** Clips recorded in this editor session. If the entry is thrown away, their files go with it. */
    private val sessionClips = mutableMapOf<String, AudioClip>()
    private var voiceJob: Job? = null

    /** The limit the recording in progress was started with, so its "limit reached" note names the right one. */
    private var recordingLimitMs = VoiceLimits.FREE_MS

    init {
        viewModelScope.launch {
            val settings = container.settings.settings.first()
            val existing = route.entryId?.let { entries.get(it) }
            val base = when {
                existing != null -> EntryDraft.from(existing)
                else -> EntryDraft(
                    entryDate = route.date?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: LocalDate.now(container.clock),
                    source = if (route.speak) EntrySource.Voice else EntrySource.Typed,
                )
            }
            // An entry reopened while one of its clips is still being written down takes the text here, so a
            // later save of this draft cannot overwrite it.
            base.audio.filter { it.id in container.transcriber.pending.value }.forEach { claim(it.id) }
            _state.update {
                it.copy(
                    loaded = true,
                    isNew = existing == null,
                    draft = base,
                    keepAudioDefault = settings.keepAudioDefault,
                    voiceLocale = settings.voiceLocale,
                    voiceSheetOpen = existing == null && route.speak,
                )
            }
            // Spec §4.3: with auto_location on, the place is filled when the editor opens.
            if (existing == null && settings.autoLocation && container.location.hasPermission()) fetchLocation()
        }
    }

    fun edit(change: (EntryDraft) -> EntryDraft) = _state.update { it.copy(draft = change(it.draft)) }

    fun setTitle(value: String) = edit { it.copy(title = value) }
    fun setBody(value: String) = edit { it.copy(body = value) }
    fun setMood(value: Int?) = edit { it.copy(mood = value) }
    fun setDate(value: LocalDate) = edit { it.copy(entryDate = value) }
    fun addTags(raw: String) = edit { it.copy(tags = Tags.addAll(it.tags, raw)) }
    fun removeTag(tag: String) = edit { it.copy(tags = it.tags - tag) }

    // ---- location ----

    fun fetchLocation() {
        if (_state.value.locating) return
        viewModelScope.launch {
            _state.update { it.copy(locating = true) }
            val place = container.location.currentPlace()
            _state.update { s -> s.copy(locating = false, draft = if (place != null) s.draft.copy(location = place) else s.draft) }
            if (place == null) messageChannel.send(R.string.location_unavailable)
        }
    }

    fun renameLocation(name: String) = edit { draft ->
        val place: Place = draft.location ?: return@edit draft
        draft.copy(location = place.copy(placeName = name.trim().ifEmpty { null }))
    }

    fun removeLocation() = edit { it.copy(location = null) }

    fun hasLocationPermission(): Boolean = container.location.hasPermission()

    fun locationPermissionDenied() {
        viewModelScope.launch { messageChannel.send(R.string.location_permission_denied) }
    }

    // ---- voice ----

    fun openVoiceSheet() = _state.update { it.copy(voiceSheetOpen = true) }

    /** Closing while recording stops the recording first, so the words are not lost. */
    fun closeVoiceSheet() {
        if (_state.value.voiceBusy) stopRecording() else _state.update { it.copy(voiceSheetOpen = false) }
    }

    fun startRecording(keepAudio: Boolean, placeholder: String) {
        if (voiceJob?.isActive == true) return
        _state.update { it.copy(voiceBusy = true) }
        voiceJob = viewModelScope.launch {
            val settings = container.settings.settings.first()
            recordingLimitMs = VoiceLimits.maxDurationMs(container.entitlements.entitlements.value.isPro)
            try {
                val result = container.voice.record(
                    VoiceRecorder.Config(
                        localeTag = _state.value.voiceLocale.ifBlank { settings.voiceLocale },
                        keepAudio = keepAudio,
                        maxDurationMs = recordingLimitMs,
                        placeholder = placeholder,
                    ),
                )
                applyVoiceResult(result)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                messageChannel.send(R.string.voice_failed)
            } finally {
                _state.update { it.copy(voiceBusy = false, voiceSheetOpen = false) }
            }
        }
    }

    fun stopRecording() = container.voice.requestStop()

    fun loadVoiceLocales(context: Context) {
        if (_state.value.voiceLocales.isNotEmpty()) return
        viewModelScope.launch {
            val locales = SupportedLocales.load(context, _state.value.voiceLocale)
            _state.update { it.copy(voiceLocales = locales) }
        }
    }

    /** Spec §4.4: the sheet shows the voice-language setting, so picking a language there changes the default too. */
    fun setVoiceLocale(tag: String) {
        _state.update { it.copy(voiceLocale = tag) }
        viewModelScope.launch { container.settings.set(SettingKeys.VoiceLocale, tag) }
    }

    private suspend fun applyVoiceResult(result: VoiceRecorder.Result) {
        _state.update { s ->
            var draft = s.draft
            val startedEmpty = draft.body.isBlank() && draft.title.isBlank() && draft.audio.isEmpty()
            if (result.transcript.isNotBlank()) draft = draft.copy(body = Paragraphs.append(draft.body, result.transcript))
            result.clip?.let {
                sessionClips[it.id] = it
                draft = draft.copy(audio = draft.audio + it)
            }
            if (result.transcribeLater && result.clip != null) {
                container.transcriber.enqueue(result.clip, s.voiceLocale.ifBlank { container.settingsState.value?.voiceLocale.orEmpty() })
                claim(result.clip.id)
            }
            if (s.isNew && startedEmpty && (result.clip != null || result.transcript.isNotBlank())) {
                draft = draft.copy(source = EntrySource.Voice)
            }
            s.copy(draft = draft)
        }
        if (VoiceRecorder.Notice.LimitReached in result.notices) {
            messageChannel.send(if (recordingLimitMs > VoiceLimits.FREE_MS) R.string.voice_limit_reached_pro else R.string.voice_limit_reached)
        }
    }

    /** Spec §4.4: the text of a clip written down after Stop joins the body as a new paragraph. */
    private fun claim(clipId: String) {
        claimed += clipId
        container.transcriber.claim(clipId) { text -> edit { it.copy(body = Paragraphs.append(it.body, text)) } }
    }

    private fun releaseClaims() {
        claimed.forEach(container.transcriber::release)
        claimed.clear()
    }

    fun removeClip(clip: AudioClip) {
        container.transcriber.cancel(clip.id)
        claimed -= clip.id
        edit { it.copy(audio = it.audio.filter { c -> c.id != clip.id }) }
        // A clip recorded in this very session was never saved, so nothing else will clean it up.
        if (sessionClips.remove(clip.id) != null) container.audioStore.delete(clip.fileName)
    }

    // ---- leaving ----

    /**
     * Spec §4.3: saves a non-empty entry; an empty one is dropped without a word. An existing entry
     * that was emptied out is left as it was rather than deleted by a stray back press.
     */
    suspend fun saveOrDiscard(): Entry? {
        // From here on, text still to come goes into the saved entry, not into a draft nobody will save again.
        releaseClaims()
        val s = _state.value
        if (s.draft.isEmpty) {
            sessionClips.keys.forEach(container.transcriber::cancel)
            discardSessionAudio()
            return null
        }
        val saved = entries.save(s.draft)
        sessionClips.clear()
        return saved
    }

    private fun discardSessionAudio() {
        sessionClips.values.forEach { container.audioStore.delete(it.fileName) }
        sessionClips.clear()
    }

    override fun onCleared() {
        releaseClaims()
        sessionClips.keys.forEach(container.transcriber::cancel)
        // The screen was left without saving (for example the process is going away): do not orphan audio files.
        discardSessionAudio()
    }
}
