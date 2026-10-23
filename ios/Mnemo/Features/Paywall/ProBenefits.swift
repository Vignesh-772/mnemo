import SwiftUI

/// The Pro benefits of spec §8, shown on the paywall, its placeholder and the "you are
/// Pro" screen.
struct ProBenefitsList: View {
    @Environment(\.mnemo) private var theme

    /// Space between benefits; the paywall tightens it so the price stays near the top.
    var spacing: CGFloat = Metrics.unit * 2

    struct Benefit: Identifiable {
        let id = UUID()
        let symbol: String
        let title: String
        let detail: String
    }

    static let benefits = [
        Benefit(symbol: "paintpalette", title: "Personalize", detail: "Pro themes, journal fonts, wallpapers and notification sounds."),
        Benefit(symbol: "nosign", title: "No ads", detail: "Nothing between you and your memories."),
        Benefit(symbol: "sparkles", title: "AI Memory Insights", detail: "Important moments, plus weekly and yearly recaps."),
        Benefit(symbol: "mic.fill", title: "Long voice notes", detail: "Record up to 30 minutes at a time."),
        Benefit(symbol: "map", title: "More ways to look back", detail: "A places map, a PDF memory book and custom app icons."),
    ]

    var body: some View {
        VStack(alignment: .leading, spacing: spacing) {
            ForEach(Self.benefits) { benefit in
                HStack(alignment: .top, spacing: Metrics.unit * 1.5) {
                    Image(systemName: benefit.symbol)
                        .font(.title3)
                        .foregroundStyle(theme.accent)
                        .frame(width: 32)
                        .accessibilityHidden(true)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(benefit.title).font(theme.typography.cardTitle)
                        Text(benefit.detail).font(theme.typography.label).foregroundStyle(theme.textSecondary)
                    }
                }
                .accessibilityElement(children: .combine)
            }
        }
    }
}

/// What stays free whatever happens (spec §8).
struct AlwaysFreeNote: View {
    @Environment(\.mnemo) private var theme

    /// On the paywall the note is plain text under the benefits rather than a card, which
    /// saves the room the subscribe button needs.
    var framed = true

    var body: some View {
        if framed {
            content.frame(maxWidth: .infinity, alignment: .leading).mnemoCard()
        } else {
            content.frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    private var content: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text("Always free").font(theme.typography.label.weight(.semibold))
            Text("Writing, voice with transcription, location and the timeline. One daily reminder, app lock, backup and restore, text export, and the accessibility font.")
                .font(theme.typography.caption)
                .foregroundStyle(theme.textSecondary)
        }
    }
}
