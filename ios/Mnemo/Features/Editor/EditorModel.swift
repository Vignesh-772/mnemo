import Foundation
import Observation

/// The editor's state. The draft is a plain value, so leaving without saving
/// never touches the diary, and an empty one is dropped without a trace.
@MainActor @Observable
final class EditorModel {
    enum LocationState: Equatable {
        case idle, locating, denied, failed
    }

    var draft: EntryDraft
    var tagInput = ""
    private(set) var locationState = LocationState.idle
    private(set) var saveFailed = false

    let editingID: String?
    let startsWithVoice: Bool
    let isNew: Bool

    @ObservationIgnored private let initial: EntryDraft
    @ObservationIgnored private let repository: EntryRepository
    @ObservationIgnored private let now: () -> Date
    /// Clips added during this session that no saved entry owns yet.
    @ObservationIgnored private var unsavedClipIDs: Set<String> = []

    init(kind: EditorRequest.Kind, repository: EntryRepository, now: @escaping () -> Date = Date.init) {
        self.repository = repository
        self.now = now

        let start: EntryDraft
        switch kind {
        case .edit(let id):
            if let entry = repository.entry(id: id) {
                start = entry.makeDraft()
                editingID = id
                isNew = false
            } else {
                // The entry is gone (deleted elsewhere): start a fresh one.
                start = EntryDraft(entryDate: DayKey.string(from: now()))
                editingID = nil
                isNew = true
            }
            startsWithVoice = false
        case .new(let startWithVoice, let entryDate):
            start = EntryDraft(entryDate: entryDate ?? DayKey.string(from: now()))
            editingID = nil
            isNew = true
            startsWithVoice = startWithVoice
        }
        draft = start
        initial = start
    }

    // MARK: Fields

    var canSave: Bool { !draft.isEmpty }

    /// Back saves a non-empty entry and silently discards an empty one. An edit
    /// that changed nothing is not re-saved, and an existing entry whose text
    /// was all deleted keeps its old content rather than being wiped by Back.
    var shouldSaveOnBack: Bool {
        guard !draft.isEmpty else { return false }
        return isNew || draft != initial
    }

    func toggleMood(_ mood: Mood) {
        draft.mood = draft.mood == mood.rawValue ? nil : mood.rawValue
    }

    /// Adds tags from typed text, splitting on spaces and commas.
    func commitTagInput() {
        draft.tags.append(contentsOf: TagNormalizer.parse(tagInput, existing: draft.tags))
        tagInput = ""
    }

    func removeTag(_ tag: String) {
        draft.tags.removeAll { $0 == tag }
    }

    // MARK: Place

    func fetchPlace(using service: LocationService) async {
        guard locationState != .locating else { return }
        locationState = .locating
        do {
            draft.location = try await service.currentPlace()
            locationState = .idle
        } catch LocationError.denied {
            locationState = .denied
        } catch {
            locationState = .failed
        }
    }

    func dismissLocationProblem() { locationState = .idle }

    func removePlace() { draft.location = nil }

    func renamePlace(to name: String) {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        draft.location?.placeName = trimmed.isEmpty ? nil : trimmed
    }

    // MARK: Voice

    func makeRecorder(settings: SettingsStore, isPro: Bool = false) -> VoiceRecorder {
        let recorder = VoiceRecorder(
            audioStore: repository.audio,
            localeIdentifier: settings.voiceLocaleIdentifier,
            keepAudio: settings.keepAudioDefault,
            maxDuration: ProGate.recordingLimit(isPro: isPro)
        )
        recorder.onFinished = { [weak self] capture in self?.apply(capture) }
        return recorder
    }

    /// Stop appends the transcript as a new paragraph and, if asked, attaches the
    /// audio. When there are no words, the audio is kept regardless and the body
    /// gets "Voice note", so nothing a person said is ever lost.
    func apply(_ capture: VoiceCapture) {
        let outcome = VoiceOutcome.resolve(
            transcript: capture.transcript,
            keepAudioRequested: capture.keepAudioRequested,
            durationMs: capture.durationMs,
            hasAudio: capture.temporaryFile != nil
        )
        if let text = outcome.textToAppend {
            draft.appendParagraph(text)
            draft.source = .voice
        }
        guard let file = capture.temporaryFile else { return }
        guard outcome.attachAudio, let fileName = try? repository.audio.adopt(temporaryFile: file) else {
            repository.audio.discard(temporaryFile: file)
            return
        }
        let clip = AudioClipInfo(
            id: UUIDv7.generate(), fileName: fileName,
            durationMs: capture.durationMs, createdAt: EntryRepository.millis(now())
        )
        unsavedClipIDs.insert(clip.id)
        draft.audio.append(clip)
        draft.source = .voice
    }

    func removeClip(_ clip: AudioClipInfo) {
        draft.audio.removeAll { $0.id == clip.id }
        // A clip nobody saved has no other owner, so its file goes now.
        if unsavedClipIDs.remove(clip.id) != nil { repository.audio.delete(fileName: clip.fileName) }
    }

    // MARK: Leaving

    /// Saves the draft. Returns the saved entry's day, or nil if saving failed.
    @discardableResult
    func save() -> String? {
        do {
            let entry = try repository.save(draft, editing: editingID)
            unsavedClipIDs.removeAll()
            saveFailed = false
            return entry.entryDate
        } catch {
            saveFailed = true
            return nil
        }
    }

    func dismissSaveFailure() { saveFailed = false }

    /// Leaving without saving: files for clips only this draft knew about go too.
    func discard() {
        for clip in draft.audio where unsavedClipIDs.contains(clip.id) {
            repository.audio.delete(fileName: clip.fileName)
        }
        unsavedClipIDs.removeAll()
    }
}
