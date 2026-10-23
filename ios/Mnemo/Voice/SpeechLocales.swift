import Foundation
import Speech

struct VoiceLocale: Identifiable, Equatable {
    let identifier: String
    let name: String
    var id: String { identifier }
}

enum SpeechLocales {
    /// Listed first, in this order, whenever the recognizer supports them (spec §4.4).
    static let preferred = ["en-IN", "en-US", "ta-IN", "hi-IN"]

    static func normalized(_ identifier: String) -> String {
        identifier.replacingOccurrences(of: "_", with: "-")
    }

    /// What the recognizer can transcribe, with the preferred languages on top and
    /// the rest alphabetical.
    static func supported(
        identifiers: [String] = SFSpeechRecognizer.supportedLocales().map(\.identifier),
        displayLocale: Locale = .current
    ) -> [VoiceLocale] {
        let available = Set(identifiers.map(normalized))
        func make(_ id: String) -> VoiceLocale {
            VoiceLocale(identifier: id, name: displayLocale.localizedString(forIdentifier: id) ?? id)
        }
        let top = preferred.filter(available.contains).map(make)
        let rest = available.subtracting(preferred).map(make).sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending }
        return top + rest
    }

    /// A recognizer for `identifier`, else for the device language, else nil.
    static func recognizer(for identifier: String) -> SFSpeechRecognizer? {
        SFSpeechRecognizer(locale: Locale(identifier: identifier)) ?? SFSpeechRecognizer()
    }

    static func displayName(for identifier: String, displayLocale: Locale = .current) -> String {
        displayLocale.localizedString(forIdentifier: normalized(identifier)) ?? identifier
    }
}
