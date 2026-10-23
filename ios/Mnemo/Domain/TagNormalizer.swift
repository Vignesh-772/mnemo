import Foundation

enum TagNormalizer {
    static let maxLength = 40

    /// One tag in canonical form: lowercase, no `#`, no surrounding space.
    static func normalize(_ raw: String) -> String? {
        var tag = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        while tag.hasPrefix("#") { tag.removeFirst() }
        tag = tag.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !tag.isEmpty else { return nil }
        return String(tag.prefix(maxLength))
    }

    /// Splits typed input on spaces, commas and newlines, as hashtags are, and
    /// returns the new tags without duplicates of `existing` or of each other.
    static func parse(_ input: String, existing: [String] = []) -> [String] {
        let separators = CharacterSet(charactersIn: ",;").union(.whitespacesAndNewlines)
        var seen = Set(existing)
        var added: [String] = []
        for piece in input.components(separatedBy: separators) {
            guard let tag = normalize(piece), seen.insert(tag).inserted else { continue }
            added.append(tag)
        }
        return added
    }
}
