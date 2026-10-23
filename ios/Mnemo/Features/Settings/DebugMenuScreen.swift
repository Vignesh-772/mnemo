#if DEBUG
import SwiftUI

/// Debug builds only (spec §4.8): Remote Config overrides, a forced crash, a
/// reset of onboarding, sample data and a look at the notifications iOS holds.
struct DebugMenuScreen: View {
    @Environment(AppContainer.self) private var app
    @Environment(\.mnemo) private var theme

    private enum PaywallChoice: String, CaseIterable, Identifiable {
        case remote = "Remote", on = "On", off = "Off"
        var id: String { rawValue }
    }

    @State private var minBuild = ""
    @State private var recommendedBuild = ""
    @State private var paywall = PaywallChoice.remote
    @State private var pending: [PendingNotificationSummary]?
    @State private var confirmCrash = false
    @State private var seeded = false

    var body: some View {
        Form {
            Section {
                TextField("Min build (iOS)", text: $minBuild)
                    .keyboardType(.numberPad)
                    .accessibilityLabel("Min build (iOS)")
                TextField("Recommended build (iOS)", text: $recommendedBuild)
                    .keyboardType(.numberPad)
                    .accessibilityLabel("Recommended build (iOS)")
                Picker("paywall_enabled", selection: $paywall) {
                    ForEach(PaywallChoice.allCases) { Text($0.rawValue).tag($0) }
                }
                .pickerStyle(.segmented)
                Button("Apply overrides", action: apply)
                Button("Clear overrides", role: .destructive, action: clear)
                LabeledContent("Running build", value: String(app.updates.currentBuild))
            } header: {
                Text("Remote Config overrides")
            } footer: {
                Text("Overrides win over Remote Config in debug builds. A minimum above the running build brings up the forced-update screen.")
            }

            Section("Actions") {
                Button("Crash now", role: .destructive) { confirmCrash = true }
                Button("Reset onboarding") {
                    let settings = app.settings
                    settings.onboardingCompleted = false
                    settings.coachMarkShown = false
                    settings.restored = false
                    app.session.forceOnboarding = true
                }
                Button(seeded ? "Seeded 30 sample entries" : "Seed 30 sample entries") {
                    DebugSeeder.seed(into: app.repository)
                    seeded = true
                }
                Button("Show pending notifications") {
                    Task { pending = await app.reminders.pendingNotifications() }
                }
            }

            if let pending {
                Section("Pending notifications (\(pending.count))") {
                    if pending.isEmpty {
                        Text("None").foregroundStyle(theme.textSecondary)
                    }
                    ForEach(pending) { item in
                        VStack(alignment: .leading, spacing: 2) {
                            Text(item.id).font(.system(.footnote, design: .monospaced))
                            if let date = item.fireDate {
                                Text(date.formatted(date: .abbreviated, time: .shortened))
                                    .font(theme.typography.caption).foregroundStyle(theme.textSecondary)
                            }
                        }
                        .accessibilityElement(children: .combine)
                    }
                }
            }
        }
        .scrollContentBackground(.hidden)
        .mnemoScreen()
        .mnemoTitle("Debug")
        .onAppear(perform: load)
        // The forced-update screen can clear the overrides from underneath this one.
        .onChange(of: app.settings.debugOverrides) { load() }
        .confirmationDialog("Crash the app now?", isPresented: $confirmCrash, titleVisibility: .visible) {
            Button("Crash now", role: .destructive) { app.firebase.crashNow() }
            Button("Cancel", role: .cancel) {}
        }
    }

    private func load() {
        let overrides = app.settings.debugOverrides
        minBuild = overrides.minBuildIOS.map(String.init) ?? ""
        recommendedBuild = overrides.recommendedBuildIOS.map(String.init) ?? ""
        paywall = overrides.paywallEnabled.map { $0 ? .on : .off } ?? .remote
    }

    private func apply() {
        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
        app.settings.debugOverrides = DebugOverrides(
            minBuildIOS: Int(minBuild),
            recommendedBuildIOS: Int(recommendedBuild),
            paywallEnabled: paywall == .remote ? nil : paywall == .on
        )
        app.config.reload()
        app.updates.evaluate()
    }

    private func clear() {
        app.settings.debugOverrides = DebugOverrides()
        minBuild = ""
        recommendedBuild = ""
        paywall = .remote
        app.config.reload()
        app.updates.evaluate()
    }
}
#endif
