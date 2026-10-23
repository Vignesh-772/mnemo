import SwiftUI

/// A timeline card (spec §4.2): time, title or first line, a two-line excerpt,
/// mood, place, a mic icon when there is audio, and the star.
struct EntryCard: View {
    @Environment(\.mnemo) private var theme
    @Environment(\.dynamicTypeSize) private var typeSize
    let entry: Entry

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 8) {
                Text(Formatters.time(entry.createdDate))
                    .font(theme.typography.caption)
                    .foregroundStyle(theme.textSecondary)
                Spacer(minLength: 0)
                if entry.hasAudio {
                    Image(systemName: "mic.fill").imageScale(.small).foregroundStyle(theme.textSecondary)
                        .accessibilityHidden(true)
                }
                if entry.starred {
                    Image(systemName: "star.fill").imageScale(.small).foregroundStyle(theme.accent)
                        .accessibilityHidden(true)
                }
                if let mood = entry.moodValue {
                    // Decorative: the mood is spoken as text in the combined label.
                    Text(mood.emoji).font(.system(size: 20)).accessibilityHidden(true)
                }
            }

            if !entry.headline.isEmpty {
                Text(entry.headline)
                    .font(theme.typography.cardTitle)
                    .foregroundStyle(theme.text)
                    .lineLimit(typeSize.isAccessibilitySize ? 3 : 1)
            }
            if !entry.excerpt.isEmpty {
                Text(entry.excerpt)
                    .font(theme.typography.journalBody(.subheadline, size: 15))
                    .foregroundStyle(theme.textSecondary)
                    .lineLimit(2)
            }
            if let place = entry.location {
                PlaceChip(name: place.displayName).padding(.top, 2)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .mnemoCard()
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(accessibilitySummary)
        .accessibilityAddTraits(.isButton)
    }

    private var accessibilitySummary: String {
        // Parts are joined with ". ", so a part's own final full stop is dropped.
        func spoken(_ text: String) -> String { text.trimmingCharacters(in: CharacterSet(charactersIn: ". ")) }
        var parts = [Formatters.time(entry.createdDate)]
        if !entry.headline.isEmpty { parts.append(spoken(entry.headline)) }
        if !entry.excerpt.isEmpty { parts.append(spoken(entry.excerpt)) }
        if let mood = entry.moodValue { parts.append(mood.accessibilityText) }
        if let place = entry.location { parts.append("Place: \(place.displayName)") }
        if entry.hasAudio { parts.append("Has a voice recording") }
        if entry.starred { parts.append("Starred") }
        return parts.joined(separator: ". ")
    }
}
