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
    @State private var adsEnabled = PaywallChoice.remote
    @State private var adsGrace = ""
    @State private var adsInterval = ""
    @State private var pending: [PendingNotificationSummary]?
    @State private var confirmCrash = false
    @State private var seeded = false
    @State private var showImport = false
    @State private var backupNote: String?
    @State private var entryTotal = 0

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
                Picker("ads_enabled", selection: $adsEnabled) {
                    ForEach(PaywallChoice.allCases) { Text($0.rawValue).tag($0) }
                }
                .pickerStyle(.segmented)
                TextField("Ads grace days", text: $adsGrace)
                    .keyboardType(.numberPad)
                    .accessibilityLabel("Ads grace days")
                TextField("Ads feed interval", text: $adsInterval)
                    .keyboardType(.numberPad)
                    .accessibilityLabel("Ads feed interval")
                Button("Apply overrides", action: apply)
                Button("Clear overrides", role: .destructive, action: clear)
                LabeledContent("Running build", value: String(app.updates.currentBuild))
            } header: {
                Text("Remote Config overrides")
            } footer: {
                Text("Overrides win over Remote Config in debug builds. A minimum above the running build brings up the forced-update screen.")
            }

            Section {
                LabeledContent("Pro", value: app.entitlements.isPro ? "Active" : "Not active")
                LabeledContent("Owned products", value: String(app.entitlements.entitlements.ownedProducts.count))
                LabeledContent("Ads", value: app.ads.shouldShowAds ? "Showing" : "Off")
                LabeledContent("Native ads loaded", value: String(app.ads.nativeAds.count))
                LabeledContent("StoreKit test session", value: StoreKitTesting.isActive ? "Active" : "Off")
                Button("Forget test purchases") {
                    StoreKitTesting.clearPurchases()
                    Task { await app.entitlements.refresh() }
                }
                LabeledContent("Pro day", value: app.entitlements.proDayUntil.map { "until \(ProDayText.until($0))" } ?? "None")
                LabeledContent("Pro day offered", value: app.ads.isProDayOffered ? "Yes" : "No")
                Button("End theme trial") {
                    app.settings.themeTrial = nil
                    app.themes.refreshClock()
                }
                // Without watching an ad, to test what a Pro day unlocks and how it ends.
                Button("Start Pro day without an ad") { app.entitlements.startProDay() }
                Button("End Pro day") {
                    app.entitlements.endProDay()
                    app.settings.themeTrial = nil
                    app.themes.refreshClock()
                }
            } header: {
                Text("Pro and ads")
            } footer: {
                Text("Test purchases need the app started with MNEMO_STOREKIT_FILE, or run from Xcode with the scheme's StoreKit configuration.")
            }

            Section {
                LabeledContent("Backup secret", value: app.backup.isConfigured ? "Set" : "Not set")
                LabeledContent("Entries on this phone", value: String(entryTotal))
                Button("Export backup to file") { Task { await exportBackup() } }
                Button("Import from file") { showImport = true }
                Button("Delete all entries", role: .destructive) {
                    app.repository.deleteAll()
                    entryTotal = app.repository.entryCount
                    backupNote = "Deleted every entry."
                }
                if let backupNote {
                    Text(backupNote).font(theme.typography.caption).foregroundStyle(theme.textSecondary)
                }
            } header: {
                Text("Backup (debug)")
            } footer: {
                Text("Writes the same files a Drive backup holds into a folder in this app, and reads them back through the same restore. Set a backup secret in Settings → Backup first.")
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
                    entryTotal = app.repository.entryCount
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
        .onAppear {
            load()
            entryTotal = app.repository.entryCount
        }
        .sheet(isPresented: $showImport, onDismiss: { entryTotal = app.repository.entryCount }) {
            RestoreFlowView(source: .folder(app.backup.debugFolder)) { summary in
                showImport = false
                backupNote = "Imported: \(summary.added) added, \(summary.updated) updated, \(summary.kept) kept."
            }
        }
        // The forced-update screen can clear the overrides from underneath this one.
        .onChange(of: app.settings.debugOverrides) { load() }
        .confirmationDialog("Crash the app now?", isPresented: $confirmCrash, titleVisibility: .visible) {
            Button("Crash now", role: .destructive) { app.firebase.crashNow() }
            Button("Cancel", role: .cancel) {}
        }
    }

    private func exportBackup() async {
        backupNote = nil
        do {
            try await app.backup.debugExport()
            backupNote = "Exported \(app.repository.entryCount) entries to the debug folder."
        } catch {
            backupNote = (error as? BackupError)?.errorDescription ?? "The export didn't finish."
        }
    }

    private func load() {
        let overrides = app.settings.debugOverrides
        minBuild = overrides.minBuildIOS.map(String.init) ?? ""
        recommendedBuild = overrides.recommendedBuildIOS.map(String.init) ?? ""
        paywall = overrides.paywallEnabled.map { $0 ? .on : .off } ?? .remote
        adsEnabled = overrides.adsEnabled.map { $0 ? .on : .off } ?? .remote
        adsGrace = overrides.adsGraceDays.map(String.init) ?? ""
        adsInterval = overrides.adsFeedInterval.map(String.init) ?? ""
    }

    private func apply() {
        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
        app.settings.debugOverrides = DebugOverrides(
            minBuildIOS: Int(minBuild),
            recommendedBuildIOS: Int(recommendedBuild),
            paywallEnabled: paywall == .remote ? nil : paywall == .on,
            adsEnabled: adsEnabled == .remote ? nil : adsEnabled == .on,
            adsGraceDays: Int(adsGrace),
            adsFeedInterval: Int(adsInterval)
        )
        app.config.reload()
        app.updates.evaluate()
    }

    private func clear() {
        app.settings.debugOverrides = DebugOverrides()
        minBuild = ""
        recommendedBuild = ""
        paywall = .remote
        adsEnabled = .remote
        adsGrace = ""
        adsInterval = ""
        app.config.reload()
        app.updates.evaluate()
    }
}
#endif
