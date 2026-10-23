import SwiftUI

/// The paywall as a placeholder until M5: the benefits from spec §8 and a
/// disabled call to action.
struct PaywallView: View {
    @Environment(\.mnemo) private var theme
    @Environment(\.dismiss) private var dismiss

    private struct Benefit: Identifiable {
        let id = UUID()
        let symbol: String
        let title: String
        let detail: String
    }

    private let benefits = [
        Benefit(symbol: "paintpalette", title: "Personalize", detail: "Pro themes, journal fonts, wallpapers and notification sounds."),
        Benefit(symbol: "nosign", title: "No ads", detail: "Nothing between you and your memories."),
        Benefit(symbol: "sparkles", title: "AI Memory Insights", detail: "Important moments, plus weekly and yearly recaps."),
        Benefit(symbol: "mic.fill", title: "Long voice notes", detail: "Record up to 30 minutes at a time."),
        Benefit(symbol: "map", title: "More ways to look back", detail: "A places map, a PDF memory book and custom app icons."),
    ]

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: Metrics.unit * 3) {
                    hero
                    VStack(alignment: .leading, spacing: Metrics.unit * 2) {
                        ForEach(benefits) { benefit in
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

                    VStack(alignment: .leading, spacing: 4) {
                        Text("Always free").font(theme.typography.label.weight(.semibold))
                        Text("Writing, voice with transcription, location and the timeline. One daily reminder, app lock, backup and restore, text export, and the accessibility font.")
                            .font(theme.typography.caption)
                            .foregroundStyle(theme.textSecondary)
                    }
                    .mnemoCard()

                    Button {} label: {
                        Text("Start 7-day free trial · coming soon")
                            .font(theme.typography.body(.body, size: 17, weight: .semibold))
                            .frame(maxWidth: .infinity, minHeight: 52)
                    }
                    .buttonStyle(.borderedProminent)
                    .buttonBorderShape(.roundedRectangle(radius: Metrics.cardRadius))
                    .disabled(true)
                }
                .padding(Metrics.screenPadding)
            }
            .mnemoScreen()
            .mnemoTitle("Mnemo Pro")
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) { Button("Close") { dismiss() } }
            }
        }
    }

    private var hero: some View {
        VStack(spacing: Metrics.unit) {
            Image(systemName: "sparkles")
                .font(.system(size: 48, weight: .light))
                .foregroundStyle(theme.accent)
                .accessibilityHidden(true)
            Text("Make Mnemo yours")
                .font(theme.typography.display(.title, size: 28, weight: .semibold))
                .accessibilityAddTraits(.isHeader)
            Text("Mnemo Pro is on its way.")
                .font(theme.typography.body())
                .foregroundStyle(theme.textSecondary)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, Metrics.unit * 2)
    }
}

/// What a Pro-locked control shows while `paywall_enabled` is off.
struct ProComingSoonSheet: View {
    @Environment(\.mnemo) private var theme
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        VStack(spacing: Metrics.unit * 1.5) {
            Image(systemName: "lock.fill")
                .font(.title)
                .foregroundStyle(theme.accent)
                .accessibilityHidden(true)
            Text("Pro is coming soon")
                .font(theme.typography.sectionTitle)
                .accessibilityAddTraits(.isHeader)
            Text("This is part of Mnemo Pro, which isn't available yet. Everything else works as it always will.")
                .font(theme.typography.label)
                .foregroundStyle(theme.textSecondary)
                .multilineTextAlignment(.center)
            Button("OK") { dismiss() }
                .buttonStyle(.borderedProminent)
                .frame(minHeight: Metrics.minTouchTarget)
        }
        .padding(Metrics.screenPadding)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(theme.background.ignoresSafeArea())
        .foregroundStyle(theme.text)
        .presentationDetents([.height(280)])
    }
}
