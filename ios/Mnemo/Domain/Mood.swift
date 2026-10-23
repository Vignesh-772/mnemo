import Foundation

/// The five moods of spec §3. The raw value is what is stored.
enum Mood: Int, CaseIterable, Identifiable, Sendable {
    case bad = 1, low, okay, good, great

    var id: Int { rawValue }

    var emoji: String {
        switch self {
        case .great: "😄"
        case .good: "🙂"
        case .okay: "😐"
        case .low: "😔"
        case .bad: "😢"
        }
    }

    var word: String {
        switch self {
        case .great: "great"
        case .good: "good"
        case .okay: "okay"
        case .low: "low"
        case .bad: "bad"
        }
    }

    /// Emoji are decorative, so VoiceOver gets this text instead.
    var accessibilityText: String { "Mood: \(word)" }

    /// Great first, as the editor lays the row out.
    static var displayOrder: [Mood] { [.great, .good, .okay, .low, .bad] }

    init?(storedValue: Int?) {
        guard let storedValue, let mood = Mood(rawValue: storedValue) else { return nil }
        self = mood
    }

    /// The mood a calendar dot takes for a day with several entries: the rounded
    /// average of the entries that recorded one.
    static func dayAverage(of values: [Int?]) -> Mood? {
        let moods = values.compactMap { $0 }.filter { (1...5).contains($0) }
        guard !moods.isEmpty else { return nil }
        let mean = Double(moods.reduce(0, +)) / Double(moods.count)
        return Mood(rawValue: Int(mean.rounded(.toNearestOrAwayFromZero)))
    }
}
