import AVFoundation
import Observation
import Speech
import UIKit

/// What a finished recording hands back to the editor.
struct VoiceCapture: Equatable {
    var transcript: String
    var durationMs: Int
    /// The recorded audio in the temporary directory, or nil if no file could be
    /// written. The editor decides whether to keep it (`VoiceOutcome`).
    var temporaryFile: URL?
    var keepAudioRequested: Bool
}

enum VoiceProblem: Equatable, Error {
    case microphoneDenied
    case microphoneUnavailable
    case failedToStart
}

/// Where audio comes from. The microphone in the app; a file in tests, because
/// the simulator's audio hardware cannot be relied on.
protocol AudioInput: AnyObject {
    /// Gets the input ready and reports the format it will deliver. Throws
    /// `VoiceProblem.microphoneUnavailable` when there is nothing to record from.
    func prepare() throws -> AVAudioFormat
    /// Starts delivering buffers, on any thread, until `stop()`.
    func start(deliver: @escaping @Sendable (AVAudioPCMBuffer) -> Void) throws
    func stop()
}

/// Permission checks, as closures so tests need no system prompts.
struct VoicePermissions {
    var microphone: () async -> Bool
    var speech: () async -> Bool

    static let system = VoicePermissions(
        microphone: {
            switch AVAudioApplication.shared.recordPermission {
            case .granted: return true
            case .denied: return false
            default: return await AVAudioApplication.requestRecordPermission()
            }
        },
        speech: {
            switch SFSpeechRecognizer.authorizationStatus() {
            case .authorized:
                return true
            case .notDetermined:
                return await withCheckedContinuation { continuation in
                    SFSpeechRecognizer.requestAuthorization { continuation.resume(returning: $0 == .authorized) }
                }
            default:
                return false
            }
        }
    )
}

/// Records from the microphone and transcribes as it goes (spec §4.4).
///
/// One input tap feeds two consumers: an `AVAudioFile` (AAC `.m4a`) and
/// `SFSpeechAudioBufferRecognitionRequest`. The audio is always recorded to a
/// temporary file, because whether it is kept is only decided at the end: a
/// failed transcript keeps it whatever the toggle says.
@MainActor @Observable
final class VoiceRecorder {
    enum State: Equatable { case idle, starting, recording, finishing }

    private(set) var state: State = .idle
    /// Everything transcribed so far, finished segments plus the one in progress.
    private(set) var transcript = ""
    /// Recent input levels, 0...1, oldest first, for the level meter.
    private(set) var levels = [Float](repeating: 0, count: VoiceRecorder.meterBars)
    private(set) var elapsed: TimeInterval = 0
    private(set) var problem: VoiceProblem?
    /// Why live text is missing, when it is.
    private(set) var transcriptionNote: String?
    private(set) var reachedLimit = false
    var keepAudio: Bool

    static let meterBars = 28

    let maxDuration: TimeInterval
    @ObservationIgnored var onFinished: ((VoiceCapture) -> Void)?

    @ObservationIgnored private let audioStore: AudioStore
    @ObservationIgnored private let localeIdentifier: String
    @ObservationIgnored private let input: AudioInput
    @ObservationIgnored private let permissions: VoicePermissions
    @ObservationIgnored private let sink = CaptureSink()
    @ObservationIgnored private var recognizer: SFSpeechRecognizer?
    @ObservationIgnored private var request: SFSpeechAudioBufferRecognitionRequest?
    @ObservationIgnored private var task: SFSpeechRecognitionTask?
    @ObservationIgnored private var segment = 0
    @ObservationIgnored private var restarts = 0
    @ObservationIgnored private var emptyFailures = 0
    @ObservationIgnored private var words = TranscriptAccumulator()
    @ObservationIgnored private var fileURL: URL?
    @ObservationIgnored private var startedAt: Date?
    @ObservationIgnored private var ticker: Task<Void, Never>?
    @ObservationIgnored private var finalWaiter: CheckedContinuation<Void, Never>?
    @ObservationIgnored private var observers: [NSObjectProtocol] = []

    init(
        audioStore: AudioStore,
        localeIdentifier: String,
        keepAudio: Bool,
        maxDuration: TimeInterval = RecordingLimit.free,
        input: AudioInput = EngineAudioInput(),
        permissions: VoicePermissions = .system
    ) {
        self.audioStore = audioStore
        self.localeIdentifier = localeIdentifier
        self.keepAudio = keepAudio
        self.maxDuration = maxDuration
        self.input = input
        self.permissions = permissions
    }

    var isBusy: Bool { state != .idle }

    // MARK: Start

    func start() async {
        guard state == .idle else { return }
        problem = nil
        reachedLimit = false
        transcriptionNote = nil
        transcript = ""
        words = TranscriptAccumulator()
        elapsed = 0
        restarts = 0
        emptyFailures = 0
        levels = [Float](repeating: 0, count: Self.meterBars)
        state = .starting

        guard await permissions.microphone() else {
            problem = .microphoneDenied
            state = .idle
            return
        }
        // Speech is optional: without it the recording is still made and kept.
        let speechAllowed = await permissions.speech()

        do {
            try beginCapture(speechAllowed: speechAllowed)
        } catch {
            teardown()
            if let fileURL { audioStore.discard(temporaryFile: fileURL) }
            fileURL = nil
            problem = (error as? VoiceProblem) ?? .failedToStart
            state = .idle
        }
    }

    private func beginCapture(speechAllowed: Bool) throws {
        let format = try input.prepare()

        let url = audioStore.makeTemporaryRecordingURL()
        sink.reset()
        do {
            sink.setFile(try AudioFileFactory.makeFile(at: url, format: format))
            fileURL = url
        } catch {
            // No file is not fatal: dictation still works, just without a clip.
            fileURL = nil
        }

        if speechAllowed, let recognizer = SpeechLocales.recognizer(for: localeIdentifier), recognizer.isAvailable {
            self.recognizer = recognizer
            startSegment()
        } else {
            recognizer = nil
            transcriptionNote = "Live transcription isn't available. Your recording will still be kept."
        }

        let sink = self.sink
        try input.start { buffer in sink.consume(buffer) }

        startedAt = Date()
        state = .recording
        observeInterruptions()
        startTicker()
    }

    // MARK: Stop

    /// Stops and hands the result to `onFinished`. Safe to call more than once.
    func stop() async {
        guard state == .recording else { return }
        state = .finishing
        ticker?.cancel()
        removeObservers()

        let duration = Int((startedAt.map { Date().timeIntervalSince($0) } ?? elapsed) * 1000)
        teardown()

        // Ask the recognizer to finish what it has heard, so the last words count.
        if let request, task != nil {
            request.endAudio()
            await waitForFinalResult(timeout: 2.5)
        }
        task?.cancel()
        task = nil
        request = nil
        words.commit()
        publishTranscript()

        let capture = VoiceCapture(
            transcript: words.text,
            durationMs: duration,
            temporaryFile: sink.fileWasWritten ? fileURL : nil,
            keepAudioRequested: keepAudio
        )
        if !sink.fileWasWritten, let fileURL { audioStore.discard(temporaryFile: fileURL) }
        fileURL = nil
        state = .idle
        onFinished?(capture)
    }

    /// Abandons a recording without delivering anything.
    func cancel() {
        guard state != .idle else { return }
        ticker?.cancel()
        removeObservers()
        teardown()
        task?.cancel()
        task = nil
        request = nil
        resumeFinalWaiter()
        if let fileURL { audioStore.discard(temporaryFile: fileURL) }
        fileURL = nil
        state = .idle
    }

    private func teardown() {
        input.stop()
        sink.setRequest(nil)
        // Releasing the file closes it and finishes the .m4a.
        sink.setFile(nil)
    }

    // MARK: Ticker

    private func startTicker() {
        ticker?.cancel()
        ticker = Task { @MainActor [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .milliseconds(80))
                guard let self, self.state == .recording else { return }
                self.tick()
            }
        }
    }

    private func tick() {
        if let startedAt { elapsed = Date().timeIntervalSince(startedAt) }
        levels.removeFirst()
        levels.append(sink.takeLevel())
        if elapsed >= maxDuration {
            // A gentle stop: nothing is cut off, the memory is just finished.
            reachedLimit = true
            Task { await stop() }
        }
    }

    // MARK: Recognition

    private func startSegment() {
        guard let recognizer else { return }
        let request = SFSpeechAudioBufferRecognitionRequest()
        request.shouldReportPartialResults = true
        request.taskHint = .dictation
        request.addsPunctuation = true
        // Stay on the phone whenever the recognizer can.
        request.requiresOnDeviceRecognition = recognizer.supportsOnDeviceRecognition
        self.request = request
        sink.setRequest(request)

        segment += 1
        let current = segment
        task = Self.makeTask(recognizer: recognizer, request: request) { [weak self] text, utteranceEnded, isFinal, error in
            Task { @MainActor in
                self?.handle(text: text, utteranceEnded: utteranceEnded, isFinal: isFinal, error: error, segment: current)
            }
        }
    }

    /// Built outside the main actor: the result handler runs on a background
    /// queue, and a closure made inside an isolated method would assert it is
    /// on the main thread.
    nonisolated private static func makeTask(
        recognizer: SFSpeechRecognizer,
        request: SFSpeechAudioBufferRecognitionRequest,
        handler: @escaping @Sendable (_ text: String?, _ utteranceEnded: Bool, _ isFinal: Bool, _ error: NSError?) -> Void
    ) -> SFSpeechRecognitionTask {
        recognizer.recognitionTask(with: request) { result, error in
            // The recognizer attaches metadata to the result that closes an utterance,
            // which since iOS 17 can happen at a pause without `isFinal` (spec §4.4).
            handler(
                result?.bestTranscription.formattedString,
                result?.speechRecognitionMetadata != nil,
                result?.isFinal ?? false,
                error as NSError?
            )
        }
    }

    private func handle(text: String?, utteranceEnded: Bool, isFinal: Bool, error: NSError?, segment current: Int) {
        guard current == segment else { return }  // a segment we already moved on from
        if let text, !text.isEmpty {
            words.receive(text, utteranceEnded: utteranceEnded)
            emptyFailures = 0
            publishTranscript()
        }
        guard isFinal || error != nil else { return }

        words.commit()
        publishTranscript()
        task = nil
        request = nil
        sink.setRequest(nil)

        if state == .finishing || state == .idle {
            resumeFinalWaiter()
            return
        }
        // Recognition ends by itself after about a minute (and after long
        // silences), but the recording must go on, so start a fresh segment.
        if error != nil, text?.isEmpty ?? true { emptyFailures += 1 }
        restarts += 1
        if emptyFailures >= 4 || restarts > 200 {
            transcriptionNote = "Live transcription stopped. Your recording is still being saved."
            return
        }
        startSegment()
    }

    private func publishTranscript() {
        transcript = words.text
    }

    private func waitForFinalResult(timeout: TimeInterval) async {
        await withCheckedContinuation { (continuation: CheckedContinuation<Void, Never>) in
            finalWaiter = continuation
            Task { @MainActor [weak self] in
                try? await Task.sleep(for: .seconds(timeout))
                self?.resumeFinalWaiter()
            }
        }
    }

    private func resumeFinalWaiter() {
        finalWaiter?.resume()
        finalWaiter = nil
    }

    // MARK: Interruptions

    /// Phone calls, route changes and leaving the app all end a recording the same
    /// way: stop cleanly and keep what was said.
    private func observeInterruptions() {
        let center = NotificationCenter.default
        func stopOn(_ name: Notification.Name, where condition: @escaping @Sendable (Notification) -> Bool = { _ in true }) {
            observers.append(center.addObserver(forName: name, object: nil, queue: .main) { [weak self] note in
                guard condition(note) else { return }
                Task { @MainActor in await self?.stop() }
            })
        }
        stopOn(AVAudioSession.interruptionNotification) { note in
            let raw = note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt
            return raw.flatMap(AVAudioSession.InterruptionType.init(rawValue:)) == .began
        }
        stopOn(.AVAudioEngineConfigurationChange)
        stopOn(UIApplication.didEnterBackgroundNotification)
    }

    private func removeObservers() {
        observers.forEach(NotificationCenter.default.removeObserver)
        observers = []
    }
}

// MARK: - The microphone

/// The real input: an `AVAudioEngine` tap on the microphone.
///
/// Deliberately not main-actor isolated: the tap block runs on the audio thread,
/// and a block created in an isolated context asserts it is on the main thread.
final class EngineAudioInput: AudioInput {
    private let engine = AVAudioEngine()

    func prepare() throws -> AVAudioFormat {
        let session = AVAudioSession.sharedInstance()
        try session.setCategory(.playAndRecord, mode: .default, options: [.defaultToSpeaker, .allowBluetooth])
        try session.setActive(true)
        // Touching `inputNode` with no input hardware can block until the audio
        // server times out, which ends in an abort the app cannot catch. Ask the
        // session first.
        guard session.isInputAvailable, !session.currentRoute.inputs.isEmpty else { throw VoiceProblem.microphoneUnavailable }

        let format = engine.inputNode.outputFormat(forBus: 0)
        // A device with no microphone reports a zero sample rate.
        guard format.sampleRate > 0, format.channelCount > 0 else { throw VoiceProblem.microphoneUnavailable }
        return format
    }

    func start(deliver: @escaping @Sendable (AVAudioPCMBuffer) -> Void) throws {
        let node = engine.inputNode
        let format = node.outputFormat(forBus: 0)
        node.installTap(onBus: 0, bufferSize: 4096, format: format) { buffer, _ in deliver(buffer) }
        engine.prepare()
        try engine.start()
    }

    func stop() {
        engine.inputNode.removeTap(onBus: 0)
        engine.stop()
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }
}

enum AudioFileFactory {
    /// An AAC `.m4a` file that takes buffers in `format`, in the same channel
    /// count and sample rate as the input, so nothing is converted on the audio thread.
    static func makeFile(at url: URL, format: AVAudioFormat) throws -> AVAudioFile {
        let channels = Int(format.channelCount)
        let settings: [String: Any] = [
            AVFormatIDKey: kAudioFormatMPEG4AAC,
            AVSampleRateKey: format.sampleRate,
            AVNumberOfChannelsKey: channels,
            AVEncoderBitRateKey: 48_000 * channels,
            AVEncoderAudioQualityKey: AVAudioQuality.medium.rawValue,
        ]
        return try AVAudioFile(forWriting: url, settings: settings, commonFormat: format.commonFormat, interleaved: format.isInterleaved)
    }
}

/// The part of recording that runs on the audio thread. It is deliberately not
/// main-actor isolated and guards its state with a lock.
final class CaptureSink: @unchecked Sendable {
    private let lock = NSLock()
    private var file: AVAudioFile?
    private var request: SFSpeechAudioBufferRecognitionRequest?
    private var peak: Float = 0
    private var wrote = false
    private var failed = false

    func reset() {
        lock.withLock {
            file = nil
            request = nil
            peak = 0
            wrote = false
            failed = false
        }
    }

    func setFile(_ newFile: AVAudioFile?) { lock.withLock { file = newFile } }
    func setRequest(_ newRequest: SFSpeechAudioBufferRecognitionRequest?) { lock.withLock { request = newRequest } }

    /// True when at least some audio reached the file and no write failed.
    var fileWasWritten: Bool { lock.withLock { wrote && !failed } }

    /// The loudest recent level since the last call, for the meter.
    func takeLevel() -> Float {
        lock.withLock {
            defer { peak = 0 }
            return peak
        }
    }

    func consume(_ buffer: AVAudioPCMBuffer) {
        let (file, request) = lock.withLock { (self.file, self.request) }
        var wroteNow = false
        var failedNow = false
        if let file {
            do {
                try file.write(from: buffer)
                wroteNow = true
            } catch {
                failedNow = true
            }
        }
        request?.append(buffer)
        let level = Self.level(of: buffer)
        lock.withLock {
            peak = max(peak, level)
            wrote = wrote || wroteNow
            failed = failed || failedNow
        }
    }

    /// RMS in decibels, mapped so -50 dB reads as 0 and 0 dB as 1.
    static func level(of buffer: AVAudioPCMBuffer) -> Float {
        guard let samples = buffer.floatChannelData?[0] else { return 0 }
        let count = Int(buffer.frameLength)
        guard count > 0 else { return 0 }
        var sum: Float = 0
        for i in 0..<count { sum += samples[i] * samples[i] }
        let rms = (sum / Float(count)).squareRoot()
        let decibels = 20 * log10(max(rms, 0.000_01))
        return min(max((decibels + 50) / 50, 0), 1)
    }
}
