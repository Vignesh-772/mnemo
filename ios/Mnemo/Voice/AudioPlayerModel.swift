import AVFoundation
import Observation

/// Plays one recorded clip, with a scrubber. Only one clip plays at a time.
@MainActor @Observable
final class AudioPlayerModel: NSObject, AVAudioPlayerDelegate {
    private(set) var isPlaying = false
    private(set) var currentTime: TimeInterval = 0
    private(set) var duration: TimeInterval
    private(set) var failed = false

    @ObservationIgnored private static weak var current: AudioPlayerModel?
    @ObservationIgnored private let url: URL
    @ObservationIgnored private var player: AVAudioPlayer?
    @ObservationIgnored private var ticker: Task<Void, Never>?

    init(url: URL, knownDurationMs: Int) {
        self.url = url
        duration = Double(knownDurationMs) / 1000
        super.init()
    }

    func toggle() {
        isPlaying ? pause() : play()
    }

    func play() {
        if player == nil { prepare() }
        guard let player else { return }
        Self.current?.pause()
        Self.current = self
        // `.playback` ignores the silent switch: a voice note should be heard.
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .spokenAudio)
        try? AVAudioSession.sharedInstance().setActive(true)
        if player.currentTime >= player.duration { player.currentTime = 0 }
        guard player.play() else { failed = true; return }
        isPlaying = true
        startTicker()
    }

    func pause() {
        player?.pause()
        isPlaying = false
        ticker?.cancel()
        currentTime = player?.currentTime ?? currentTime
    }

    func seek(to time: TimeInterval) {
        if player == nil { prepare() }
        player?.currentTime = min(max(time, 0), duration)
        currentTime = player?.currentTime ?? time
    }

    /// Called when the screen goes away.
    func stop() {
        player?.stop()
        player = nil
        isPlaying = false
        ticker?.cancel()
        if Self.current === self { Self.current = nil }
    }

    private func prepare() {
        do {
            let player = try AVAudioPlayer(contentsOf: url)
            player.delegate = self
            player.prepareToPlay()
            self.player = player
            duration = player.duration
            failed = false
        } catch {
            failed = true
        }
    }

    private func startTicker() {
        ticker?.cancel()
        ticker = Task { @MainActor [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .milliseconds(100))
                guard let self, self.isPlaying, let player = self.player else { return }
                self.currentTime = player.currentTime
            }
        }
    }

    nonisolated func audioPlayerDidFinishPlaying(_ player: AVAudioPlayer, successfully flag: Bool) {
        Task { @MainActor in
            isPlaying = false
            ticker?.cancel()
            currentTime = 0
            player.currentTime = 0
        }
    }
}
