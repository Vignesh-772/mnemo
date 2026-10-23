import SwiftUI

/// The paywall while `paywall_enabled` is off: the benefits from spec §8 and a disabled
/// call to action. The real paywall is `PaywallView`.
struct PaywallPlaceholderView: View {
    @Environment(\.mnemo) private var theme
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: Metrics.unit * 3) {
                    hero
                    ProBenefitsList()
                    AlwaysFreeNote()

                    Button("Start 7-day free trial · coming soon") {}
                        .buttonStyle(.mnemoPrimary)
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
                .buttonStyle(.mnemoPrimaryCompact)
        }
        .padding(Metrics.screenPadding)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(theme.background.ignoresSafeArea())
        .foregroundStyle(theme.text)
        .presentationDetents([.height(280)])
    }
}
