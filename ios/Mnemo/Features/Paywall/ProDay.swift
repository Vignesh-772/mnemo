import SwiftUI

/// How a Pro day's end is written: "Tue 9:05 PM", the spec's "<weekday> <time>". A day
/// ends within 24 hours, so the weekday is enough to tell today from tomorrow.
enum ProDayText {
    static func until(_ date: Date) -> String {
        date.formatted(.dateTime.weekday(.abbreviated).hour().minute())
    }
}

/// "Watch an ad · Pro free for 24 h" (spec-pro-backup M5.4). Shows the rewarded ad and
/// starts the Pro day; says so plainly when no ad is available.
struct ProDayButton: View {
    @Environment(AppContainer.self) private var app
    @Environment(\.mnemo) private var theme

    var prominent = false
    /// Called once the Pro day has started.
    var onEarned: () -> Void = {}

    @State private var working = false
    @State private var note: String?

    var body: some View {
        VStack(spacing: Metrics.unit) {
            if prominent {
                Button(action: watch) { label }
                    .buttonStyle(.mnemoPrimary)
                    .disabled(working)
            } else {
                Button(action: watch) {
                    label.font(theme.typography.body(.body, size: 17, weight: .semibold)).minTouchTarget()
                }
                .disabled(working)
            }
            if let note {
                Text(note)
                    .font(theme.typography.caption)
                    .foregroundStyle(theme.textSecondary)
                    .multilineTextAlignment(.center)
            }
        }
    }

    private var label: some View {
        Text(working ? "Loading the ad…" : "Watch an ad · Pro free for 24 h")
    }

    private func watch() {
        Task {
            working = true
            note = nil
            let outcome = await app.earnProDay()
            working = false
            switch outcome {
            case .earned: onEarned()
            case .notEarned: break
            case .unavailable: note = "No ad is available right now. Try again in a moment."
            }
        }
    }
}

/// What a Pro-locked control shows while the paywall is off and a Pro day can be
/// earned (spec §4.9): the offer, instead of "coming soon".
struct ProDaySheet: View {
    @Environment(\.mnemo) private var theme
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        VStack(spacing: Metrics.unit * 1.5) {
            Image(systemName: "sparkles")
                .font(.title)
                .foregroundStyle(theme.accent)
                .accessibilityHidden(true)
            Text("Try Mnemo Pro")
                .font(theme.typography.sectionTitle)
                .accessibilityAddTraits(.isHeader)
            Text("Watch a short ad to unlock every Pro feature for 24 hours.")
                .font(theme.typography.label)
                .foregroundStyle(theme.textSecondary)
                .multilineTextAlignment(.center)
            ProDayButton(prominent: true) { dismiss() }
            Button("Not now") { dismiss() }
                .minTouchTarget()
        }
        .padding(Metrics.screenPadding)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(theme.background.ignoresSafeArea())
        .foregroundStyle(theme.text)
        .presentationDetents([.height(340)])
    }
}

/// "Mnemo Pro is on until Tue 9:05 PM." while a Pro day runs.
struct ProDayStatus: View {
    @Environment(AppContainer.self) private var app
    @Environment(\.mnemo) private var theme

    var body: some View {
        if app.entitlements.isProDayOnly, let until = app.entitlements.proDayUntil {
            HStack(spacing: 8) {
                Image(systemName: "clock").accessibilityHidden(true)
                Text("Mnemo Pro is on until \(ProDayText.until(until)).")
                    .font(theme.typography.label)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .mnemoCard(padding: 12)
            .accessibilityElement(children: .combine)
        }
    }
}
