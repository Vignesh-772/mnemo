import SwiftData
import SwiftUI
import UserNotifications

struct SettingsScreen: View {
    @Environment(AppContainer.self) private var app
    @Environment(\.mnemo) private var theme
    @Environment(\.openURL) private var openURL

    @State private var showPaywall = false
    /// Mnemo Pro is not a locked item, so it opens the paywall itself; the placeholder
    /// stands in while `paywall_enabled` is off. A Pro day says when it ends.
    private var proRowLabel: String {
        if app.entitlements.isProDayOnly, let until = app.entitlements.proDayUntil { return "Pro until \(ProDayText.until(until))" }
        if app.entitlements.isPro { return "Active" }
        if app.config.config.paywallEnabled { return "" }
        return app.ads.isProDayOffered ? "Free for 24 h" : "Coming soon"
    }
    @State private var notificationsDenied = false
    @State private var locationDenied = false
    @State private var lockUnavailable = false

    var body: some View {
        @Bindable var settings = app.settings
        NavigationStack {
            Form {
                if app.showsPro { proSection }
                remindersSection(settings: settings)
                appearanceSection(settings: settings)
                voiceSection(settings: settings)
                privacySection(settings: settings)
                backupSection
                aboutSection
                #if DEBUG
                Section {
                    NavigationLink("Debug") { DebugMenuScreen() }
                }
                #endif
            }
            .scrollContentBackground(.hidden)
            .mnemoScreen()
            .mnemoTitle("Settings")
            .listRowBackground(theme.surface)
            .sheet(isPresented: $showPaywall) {
                if app.config.config.paywallEnabled { PaywallView() } else { PaywallPlaceholderView() }
            }
            .alert("Notifications are off for Mnemo", isPresented: $notificationsDenied) {
                Button("Open Settings") { openAppSettings() }
                Button("Not now", role: .cancel) {}
            } message: {
                Text("Allow notifications in Settings to get reminders.")
            }
            .alert("Location is off for Mnemo", isPresented: $locationDenied) {
                Button("Open Settings") { openAppSettings() }
                Button("Not now", role: .cancel) {}
            } message: {
                Text("Allow location in Settings to tag memories with a place.")
            }
            .alert("Set up a passcode first", isPresented: $lockUnavailable) {
                Button("OK", role: .cancel) {}
            } message: {
                Text("App lock uses Face ID, Touch ID or your device passcode. Set one up in the Settings app, then try again.")
            }
        }
    }

    // MARK: Sections

    private var proSection: some View {
        Section {
            Button { showPaywall = true } label: {
                HStack {
                    Label("Mnemo Pro", systemImage: "sparkles").foregroundStyle(theme.text)
                    Spacer()
                    if !proRowLabel.isEmpty {
                        Text(proRowLabel).font(theme.typography.label).foregroundStyle(theme.textSecondary)
                    }
                    Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(theme.textSecondary)
                }
            }
            .listRowBackground(theme.surface)
        }
    }

    private func remindersSection(settings: SettingsStore) -> some View {
        @Bindable var settings = settings
        return Section("Reminders") {
            Toggle("Daily reminder", isOn: Binding(
                get: { settings.reminderEnabled },
                set: { setReminders($0) }
            ))
            if settings.reminderEnabled {
                DatePicker("Time", selection: Binding(
                    get: { Self.date(for: settings.reminderTime) },
                    set: {
                        let c = Calendar.current.dateComponents([.hour, .minute], from: $0)
                        settings.reminderTime = TimeOfDay(hour: c.hour ?? 21, minute: c.minute ?? 0)
                        app.reminders.replan()
                    }
                ), displayedComponents: .hourAndMinute)
            }
            Toggle("On this day", isOn: Binding(
                get: { settings.onThisDayEnabled },
                set: { setOnThisDay($0) }
            ))
            NavigationLink {
                SoundPickerScreen()
            } label: {
                LabeledContent("Notification sound", value: SoundPickerScreen.name(for: app.themes.effectiveSoundID))
            }
        }
        .listRowBackground(theme.surface)
    }

    private func appearanceSection(settings: SettingsStore) -> some View {
        @Bindable var settings = settings
        return Section("Appearance") {
            Picker("Appearance", selection: $settings.appearance) {
                ForEach(Appearance.allCases) { Text($0.label).tag($0) }
            }
            .pickerStyle(.segmented)

            NavigationLink {
                ThemeStoreScreen()
            } label: {
                LabeledContent(app.showsPro ? "Theme Store" : "Theme", value: app.themes.current.name)
            }
            NavigationLink {
                FontPickerScreen()
            } label: {
                LabeledContent("Font", value: FontPickerScreen.name(for: app.themes.effectiveFontID))
            }
            // Every wallpaper is Pro, so without Pro on offer the row would only lead to locks.
            if app.showsPro {
                NavigationLink {
                    WallpaperPickerScreen()
                } label: {
                    LabeledContent("Wallpaper", value: wallpaperName)
                }
            }
        }
        .listRowBackground(theme.surface)
    }

    private func voiceSection(settings: SettingsStore) -> some View {
        @Bindable var settings = settings
        return Section("Voice") {
            Toggle("Keep recordings by default", isOn: $settings.keepAudioDefault)
            NavigationLink {
                VoiceLanguagePicker()
            } label: {
                LabeledContent("Voice language", value: SpeechLocales.displayName(for: settings.voiceLocaleIdentifier))
            }
        }
        .listRowBackground(theme.surface)
    }

    private func privacySection(settings: SettingsStore) -> some View {
        @Bindable var settings = settings
        return Section {
            Toggle("App lock", isOn: Binding(
                get: { settings.appLockEnabled },
                set: { setAppLock($0) }
            ))
            if settings.appLockEnabled {
                Picker("Lock after", selection: $settings.appLockTimeoutS) {
                    Text("Immediately").tag(0)
                    Text("1 minute").tag(60)
                    Text("5 minutes").tag(300)
                }
            }
            Toggle("Tag location automatically", isOn: Binding(
                get: { settings.autoLocation },
                set: { setAutoLocation($0) }
            ))
            Toggle("Share crash reports", isOn: Binding(
                get: { settings.crashReportsEnabled },
                set: {
                    settings.crashReportsEnabled = $0
                    app.firebase.setCrashReportsEnabled($0)
                }
            ))
        } header: {
            Text("Privacy & security")
        } footer: {
            Text("While app lock is on, Mnemo's content is blurred in the app switcher. Crash reports never contain anything you write.")
        }
        .listRowBackground(theme.surface)
    }

    private var backupSection: some View {
        Section("Backup & export") {
            NavigationLink {
                BackupSettingsScreen()
            } label: {
                LabeledContent("Google Drive backup", value: backupSummary)
            }
            ExportLink()
        }
        .listRowBackground(theme.surface)
    }

    /// What the row says without opening it: whether backup is set up and how often it runs.
    private var backupSummary: String {
        guard app.backup.isConfigured else { return "Not set up" }
        return app.settings.backupFrequency == .off ? "Off" : app.settings.backupFrequency.label
    }

    private var aboutSection: some View {
        Section("About") {
            LabeledContent("Version", value: Self.versionString)
            Button("Rate Mnemo") {
                openURL(StoreLinks.review(appStoreID: app.updates.appStoreID))
            }
            Link("Privacy policy", destination: StoreLinks.privacyPolicy)
            NavigationLink("Open-source licences") { LicensesView() }
        }
        .listRowBackground(theme.surface)
    }

    private var wallpaperName: String {
        switch app.themes.effectiveWallpaper {
        case .none: "None"
        case .custom: "My photo"
        case .bundled(let id): id.replacingOccurrences(of: "-", with: " ").capitalized
        }
    }

    // MARK: Actions

    private func setReminders(_ on: Bool) {
        guard on else {
            app.settings.reminderEnabled = false
            app.reminders.replan()
            return
        }
        Task {
            if await ensureNotificationPermission() {
                app.settings.reminderEnabled = true
                app.reminders.replan()
            }
        }
    }

    private func setOnThisDay(_ on: Bool) {
        app.settings.onThisDayEnabled = on
        guard on else { app.reminders.replan(); return }
        Task {
            _ = await ensureNotificationPermission()
            app.reminders.replan()
        }
    }

    /// Asks once; if notifications were refused earlier, points to Settings.
    private func ensureNotificationPermission() async -> Bool {
        switch await app.reminders.authorizationStatus() {
        case .authorized, .provisional, .ephemeral:
            return true
        case .notDetermined:
            let granted = await app.reminders.requestAuthorization()
            if !granted { notificationsDenied = true }
            return granted
        default:
            notificationsDenied = true
            return false
        }
    }

    private func setAppLock(_ on: Bool) {
        if on {
            if !app.lock.enableAppLock() { lockUnavailable = true }
        } else {
            app.lock.disableAppLock()
        }
    }

    private func setAutoLocation(_ on: Bool) {
        guard on else { app.settings.autoLocation = false; return }
        Task {
            if await app.location.requestAuthorizationIfNeeded() {
                app.settings.autoLocation = true
            } else {
                locationDenied = true
            }
        }
    }

    private func openAppSettings() {
        if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) }
    }

    private static func date(for time: TimeOfDay) -> Date {
        Calendar.current.date(bySettingHour: time.hour, minute: time.minute, second: 0, of: Date()) ?? Date()
    }

    static var versionString: String {
        let info = Bundle.main.infoDictionary
        let version = info?["CFBundleShortVersionString"] as? String ?? "1.0.0"
        let build = info?["CFBundleVersion"] as? String ?? "1"
        return "\(version) (\(build))"
    }
}

/// "Export as text": a `.txt` of every entry through the system share sheet.
private struct ExportLink: View {
    @Environment(AppContainer.self) private var app

    var body: some View {
        let container = app.modelContainer
        let name = "Mnemo-diary-\(DayKey.string(from: Date())).txt"
        ShareLink(
            item: DiaryExport(fileName: name) {
                await MainActor.run { ExportBuilder.text(from: container.mainContext) }
            },
            preview: SharePreview("Mnemo diary export")
        ) {
            Label("Export as text", systemImage: "square.and.arrow.up")
        }
    }
}
