import AVFoundation
import Speech
import XCTest
@testable import Mnemo

/// Plays a recorded file into the recorder instead of the microphone, so the
/// whole pipeline (file writing, recognition, stopping) runs without hardware.
final class FileAudioInput: AudioInput, @unchecked Sendable {
    private let url: URL
    private let chunkFrames: AVAudioFrameCount = 4096
    private var task: Task<Void, Never>?
    private(set) var stopCount = 0

    init(url: URL) { self.url = url }

    static func sample() throws -> FileAudioInput {
        let url = try XCTUnwrap(Bundle(for: FileAudioInput.self).url(forResource: "speech-sample", withExtension: "m4a"), "The test bundle carries the sample")
        return FileAudioInput(url: url)
    }

    func prepare() throws -> AVAudioFormat {
        try AVAudioFile(forReading: url).processingFormat
    }

    func start(deliver: @escaping @Sendable (AVAudioPCMBuffer) -> Void) throws {
        let file = try AVAudioFile(forReading: url)
        let format = file.processingFormat
        let frames = chunkFrames
        task = Task.detached {
            while !Task.isCancelled {
                guard let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: frames) else { return }
                guard (try? file.read(into: buffer, frameCount: frames)) != nil, buffer.frameLength > 0 else { return }
                deliver(buffer)
                try? await Task.sleep(for: .milliseconds(15))
            }
        }
    }

    func stop() {
        stopCount += 1
        task?.cancel()
        task = nil
    }
}

/// An input that is not there, as on a device with no microphone.
final class MissingAudioInput: AudioInput {
    func prepare() throws -> AVAudioFormat { throw VoiceProblem.microphoneUnavailable }
    func start(deliver: @escaping @Sendable (AVAudioPCMBuffer) -> Void) throws {}
    func stop() {}
}

@MainActor
final class VoiceRecorderTests: XCTestCase {
    private var fixture: DiaryFixture!

    override func setUp() async throws {
        fixture = try DiaryFixture()
    }

    override func tearDown() async throws {
        fixture.cleanUp()
    }

    private func makeRecorder(
        input: AudioInput, speech: Bool = false, microphone: Bool = true, keep: Bool = false, maxDuration: TimeInterval = 180
    ) -> VoiceRecorder {
        VoiceRecorder(
            audioStore: fixture.audio, localeIdentifier: "en-US", keepAudio: keep, maxDuration: maxDuration, input: input,
            permissions: VoicePermissions(microphone: { microphone }, speech: { speech })
        )
    }

    /// Starts, lets the file play through, stops, and returns what was captured.
    private func record(_ recorder: VoiceRecorder, playFor seconds: Double = 1.0) async -> VoiceCapture? {
        var captured: VoiceCapture?
        recorder.onFinished = { captured = $0 }
        await recorder.start()
        try? await Task.sleep(for: .seconds(seconds))
        await recorder.stop()
        // A capture's file belongs to whoever receives it; the test cleans up after itself.
        if let file = captured?.temporaryFile { addTeardownBlock { try? FileManager.default.removeItem(at: file) } }
        return captured
    }

    private func recordingFilesInTemp() -> Set<String> {
        let names = (try? FileManager.default.contentsOfDirectory(atPath: FileManager.default.temporaryDirectory.path)) ?? []
        return Set(names.filter { $0.hasPrefix("recording-") })
    }

    func testRecordingWritesAReadableAACFileThatTheEditorCanKeep() async throws {
        let recorder = makeRecorder(input: try FileAudioInput.sample())
        let capture = await record(recorder)
        let file = try XCTUnwrap(capture?.temporaryFile, "A recording with working input must leave an audio file")
        XCTAssertEqual(file.pathExtension, "m4a", "Clips are .m4a")
        let readable = try AVAudioFile(forReading: file)
        XCTAssertGreaterThan(readable.length, 22_050, "At least a second of audio reached the file")
        XCTAssertEqual(readable.fileFormat.settings[AVFormatIDKey] as? UInt32, kAudioFormatMPEG4AAC, "The file is AAC")
        XCTAssertGreaterThan(capture?.durationMs ?? 0, 500, "The duration is measured")
    }

    func testNothingIsLostWhenSpeechIsUnavailableTheAudioIsKeptAndTheBodyGetsVoiceNote() async throws {
        let recorder = makeRecorder(input: try FileAudioInput.sample(), speech: false, keep: false)
        let recorded = await record(recorder)
        let capture = try XCTUnwrap(recorded)
        XCTAssertEqual(capture.transcript, "", "Without speech permission there is no transcript")
        XCTAssertNotNil(recorder.transcriptionNote, "The sheet explains why there is no live text")

        let outcome = VoiceOutcome.resolve(
            transcript: capture.transcript, keepAudioRequested: capture.keepAudioRequested,
            durationMs: capture.durationMs, hasAudio: capture.temporaryFile != nil
        )
        XCTAssertTrue(outcome.attachAudio, "The audio is kept although Keep recording was off")
        XCTAssertEqual(outcome.textToAppend, "Voice note")
    }

    func testRecordingStopsTheInputAndReturnsToIdle() async throws {
        let input = try FileAudioInput.sample()
        let recorder = makeRecorder(input: input)
        _ = await record(recorder)
        XCTAssertEqual(recorder.state, .idle, "After stop the recorder is ready again")
        XCTAssertGreaterThanOrEqual(input.stopCount, 1, "The input must be released, or the microphone stays on")
    }

    func testTheFreeTimeLimitStopsTheRecordingGentlyAndKeepsWhatWasSaid() async throws {
        let recorder = makeRecorder(input: try FileAudioInput.sample(), maxDuration: 0.6)
        let finished = expectation(description: "The recording ends by itself at the limit")
        var capture: VoiceCapture?
        recorder.onFinished = { capture = $0; finished.fulfill() }
        await recorder.start()
        await fulfillment(of: [finished], timeout: 5)
        XCTAssertTrue(recorder.reachedLimit, "The sheet is told the limit was reached")
        XCTAssertNotNil(capture?.temporaryFile, "The audio up to the limit is kept")
        XCTAssertEqual(recorder.state, .idle)
    }

    func testADeniedMicrophoneReportsAProblemAndRecordsNothing() async throws {
        let recorder = makeRecorder(input: try FileAudioInput.sample(), microphone: false)
        var called = false
        recorder.onFinished = { _ in called = true }
        await recorder.start()
        XCTAssertEqual(recorder.problem, .microphoneDenied, "The sheet offers to open Settings")
        XCTAssertEqual(recorder.state, .idle)
        XCTAssertFalse(called, "No capture is delivered")
    }

    func testAMissingMicrophoneIsReportedInsteadOfCrashing() async {
        let recorder = makeRecorder(input: MissingAudioInput())
        await recorder.start()
        XCTAssertEqual(recorder.problem, .microphoneUnavailable, "A device with no input must say so")
        XCTAssertEqual(recorder.state, .idle, "And stay usable")
        let leftovers = (try? FileManager.default.contentsOfDirectory(atPath: fixture.audio.directory.path)) ?? []
        XCTAssertTrue(leftovers.isEmpty, "A failed start must not leave audio files behind")
    }

    func testCancellingDiscardsTheRecordingWithoutDeliveringIt() async throws {
        let recorder = makeRecorder(input: try FileAudioInput.sample())
        var called = false
        recorder.onFinished = { _ in called = true }
        let before = recordingFilesInTemp()
        await recorder.start()
        XCTAssertGreaterThan(recordingFilesInTemp().count, before.count, "Precondition: recording started a temporary file")
        recorder.cancel()
        XCTAssertEqual(recorder.state, .idle)
        XCTAssertFalse(called, "Cancel delivers nothing")
        XCTAssertEqual(recordingFilesInTemp(), before, "The temporary recording is deleted by cancel")
    }

    func testStoppingTwiceDeliversOnlyOneCapture() async throws {
        let recorder = makeRecorder(input: try FileAudioInput.sample())
        var deliveries = 0
        recorder.onFinished = { _ in deliveries += 1 }
        await recorder.start()
        try await Task.sleep(for: .milliseconds(400))
        await recorder.stop()
        await recorder.stop()
        XCTAssertEqual(deliveries, 1, "A second stop (say, the limit and a tap together) must not duplicate the entry text")
    }

    func testTheLevelMeterTracksLoudness() async throws {
        let recorder = makeRecorder(input: try FileAudioInput.sample())
        await recorder.start()
        try await Task.sleep(for: .milliseconds(500))
        let peak = recorder.levels.max() ?? 0
        await recorder.stop()
        XCTAssertGreaterThan(peak, 0.05, "Speech must move the meter")
        XCTAssertEqual(recorder.levels.count, VoiceRecorder.meterBars, "The meter keeps a fixed number of bars")
    }

    /// Uses the real recognizer, so it needs speech permission (granted once on the
    /// simulator) and, off-device, a network. It skips rather than fails without them.
    func testTheTranscriptContainsTheSpokenWordsWhenRecognitionIsAvailable() async throws {
        try XCTSkipUnless(SFSpeechRecognizer.authorizationStatus() == .authorized, "Speech recognition is not authorised on this device")
        let probe = try XCTUnwrap(SFSpeechRecognizer(locale: Locale(identifier: "en-US")))
        try XCTSkipUnless(probe.isAvailable, "The en-US recognizer is unavailable")

        let recorder = makeRecorder(input: try FileAudioInput.sample(), speech: true, keep: true)
        let recorded = await record(recorder, playFor: 4)
        let capture = try XCTUnwrap(recorded)
        try XCTSkipIf(capture.transcript.isEmpty, "The recognizer returned nothing (offline?)")
        XCTAssertTrue(capture.transcript.lowercased().contains("beach"), "Transcript was: \(capture.transcript)")
        XCTAssertNotNil(capture.temporaryFile, "The audio is recorded alongside the transcript")
    }
}

final class AudioPipelineTests: XCTestCase {
    private func tone(frames: AVAudioFrameCount, amplitude: Float, channels: AVAudioChannelCount = 1, sampleRate: Double = 48_000) throws -> AVAudioPCMBuffer {
        let format = try XCTUnwrap(AVAudioFormat(commonFormat: .pcmFormatFloat32, sampleRate: sampleRate, channels: channels, interleaved: false))
        let buffer = try XCTUnwrap(AVAudioPCMBuffer(pcmFormat: format, frameCapacity: frames))
        buffer.frameLength = frames
        for channel in 0..<Int(channels) {
            for i in 0..<Int(frames) { buffer.floatChannelData![channel][i] = amplitude * sin(Float(i) * 0.05) }
        }
        return buffer
    }

    func testTheLevelMeterReadsSilenceAsZeroAndFullScaleAsNearOne() throws {
        XCTAssertEqual(CaptureSink.level(of: try tone(frames: 1024, amplitude: 0)), 0, accuracy: 0.001, "Silence is 0")
        XCTAssertGreaterThan(CaptureSink.level(of: try tone(frames: 1024, amplitude: 1)), 0.9, "A full-scale tone is close to 1")
        let quiet = CaptureSink.level(of: try tone(frames: 1024, amplitude: 0.01))
        let loud = CaptureSink.level(of: try tone(frames: 1024, amplitude: 0.5))
        XCTAssertLessThan(quiet, loud, "Louder input reads higher")
    }

    func testAnAACFileTakesBuffersFromMonoAndStereoInputsAtCommonRates() throws {
        for (channels, rate) in [(AVAudioChannelCount(1), 48_000.0), (1, 44_100), (2, 48_000), (1, 16_000)] {
            let url = FileManager.default.temporaryDirectory.appendingPathComponent("tone-\(UUID().uuidString).m4a")
            defer { try? FileManager.default.removeItem(at: url) }
            let buffer = try tone(frames: 4096, amplitude: 0.3, channels: channels, sampleRate: rate)
            let sink = CaptureSink()
            sink.setFile(try AudioFileFactory.makeFile(at: url, format: buffer.format))
            for _ in 0..<12 { sink.consume(buffer) }
            XCTAssertTrue(sink.fileWasWritten, "\(channels) ch at \(rate) Hz: every write must succeed")
            sink.setFile(nil)   // closes the file
            let readable = try AVAudioFile(forReading: url)
            XCTAssertGreaterThan(readable.length, 4096, "\(channels) ch at \(rate) Hz: audio reached the file")
        }
    }

    func testTheSinkReportsNoFileWhenNothingWasWritten() {
        let sink = CaptureSink()
        XCTAssertFalse(sink.fileWasWritten, "No file, no clip")
        XCTAssertEqual(sink.takeLevel(), 0)
    }
}
