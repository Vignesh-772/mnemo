import SwiftUI

/// Settings → Backup (spec-pro-backup M6): the encrypted Google Drive backup. Three things have
/// to be true before it runs: a password or key is set, Google Drive is connected, and the
/// schedule is not off. Restoring lives here too.
struct BackupSettingsScreen: View {
    @Environment(AppContainer.self) private var app
    @Environment(\.mnemo) private var theme

    @State private var showSecret = false
    @State private var showRestore = false
    @State private var connecting = false
    @State private var connectError: String?
    @State private var confirmReplace = false

    var body: some View {
        @Bindable var settings = app.settings
        let backup = app.backup
        Form {
            encryptionSection(backup)
            driveSection(backup)
            scheduleSection(settings)
            backUpSection(backup, settings)
            restoreSection
        }
        .scrollContentBackground(.hidden)
        .mnemoScreen()
        .mnemoTitle("Backup")
        .sheet(isPresented: $showSecret) { BackupSecretSheet() }
        .sheet(isPresented: $showRestore) {
            RestoreFlowView(source: .drive) { _ in showRestore = false }
        }
        .onChange(of: settings.backupFrequency) { app.backup.scheduleBackgroundTask() }
        .confirmationDialog("Replace the backup in Google Drive?", isPresented: $confirmReplace, titleVisibility: .visible) {
            Button("Replace it", role: .destructive) { Task { await app.backup.backUpNow(replaceForeign: true) } }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("The backup from the other phone will be deleted and this phone's backup put in its place.")
        }
    }

    // MARK: Sections

    private func encryptionSection(_ backup: BackupController) -> some View {
        Section {
            if backup.isConfigured {
                Label(backup.usesRawKey ? "Protected by your 64-digit key" : "Protected by your password", systemImage: "lock.fill")
                    .foregroundStyle(theme.text)
                Button("Change password or key") { showSecret = true }
            } else {
                Button { showSecret = true } label: { Label("Set a backup password", systemImage: "key") }
            }
        } header: {
            Text("Encryption")
        } footer: {
            Text("Your diary is encrypted on this phone before it leaves it. Only your password or key opens a backup: not Google, and not Mnemo. If you lose it, the backup can't be recovered.")
        }
        .listRowBackground(theme.surface)
    }

    private func driveSection(_ backup: BackupController) -> some View {
        Section {
            if let email = backup.account.email {
                LabeledContent("Connected", value: email)
                Button("Disconnect", role: .destructive) { backup.disconnect() }
            } else {
                Button { connect() } label: {
                    Label(connecting ? "Connecting…" : "Connect Google Drive", systemImage: "externaldrive")
                }
                .disabled(connecting)
            }
            if let connectError {
                Text(connectError).font(theme.typography.caption).foregroundStyle(.red)
            }
        } header: {
            Text("Google Drive")
        } footer: {
            Text("The backup sits in a hidden app folder in your Drive. Mnemo can't see anything else there.")
        }
        .listRowBackground(theme.surface)
    }

    private func scheduleSection(_ settings: SettingsStore) -> some View {
        @Bindable var settings = settings
        return Section("Automatic backup") {
            Picker("Back up", selection: $settings.backupFrequency) {
                ForEach(BackupFrequency.allCases) { Text($0.label).tag($0) }
            }
            Toggle("Wi-Fi only", isOn: $settings.backupWifiOnly)
            Toggle("Include voice recordings", isOn: $settings.backupIncludeAudio)
        }
        .listRowBackground(theme.surface)
    }

    private func backUpSection(_ backup: BackupController, _ settings: SettingsStore) -> some View {
        Section {
            Button {
                Task { await backup.backUpNow() }
            } label: {
                HStack {
                    Text("Back up now")
                    Spacer()
                    if backup.isBusy { ProgressView() }
                }
            }
            .disabled(!backup.isConfigured || !backup.isConnected || backup.isBusy)

            LabeledContent("Last backup", value: lastBackupText(settings))

            switch backup.phase {
            case .idle:
                EmptyView()
            case .working(let text):
                Text(text).font(theme.typography.caption).foregroundStyle(theme.textSecondary)
            case .failed(let message):
                Text(message).font(theme.typography.caption).foregroundStyle(.red)
            }

            if backup.foreignBackupFound {
                Button("Restore that backup instead") { showRestore = true }
                Button("Replace it with this phone's backup", role: .destructive) { confirmReplace = true }
            }
        } header: {
            Text("Back up")
        } footer: {
            if !backup.isConfigured {
                Text("Set a backup password first.")
            } else if !backup.isConnected {
                Text("Connect Google Drive to back up.")
            }
        }
        .listRowBackground(theme.surface)
    }

    private var restoreSection: some View {
        Section {
            Button { showRestore = true } label: { Label("Restore from Google Drive", systemImage: "arrow.down.circle") }
        } footer: {
            Text("Brings your entries back from a backup. What is already on this phone is kept, and the newer copy of an entry wins.")
        }
        .listRowBackground(theme.surface)
    }

    // MARK: Actions

    private func connect() {
        connectError = nil
        connecting = true
        Task {
            defer { connecting = false }
            do {
                try await app.backup.connect()
            } catch BackupError.cancelled {
                // Closing Google's sheet is not an error.
            } catch {
                connectError = (error as? BackupError)?.errorDescription ?? "Couldn't connect to Google."
            }
        }
    }

    private func lastBackupText(_ settings: SettingsStore) -> String {
        guard let date = settings.backupLastAt else { return "Never" }
        var text = date.formatted(date: .abbreviated, time: .shortened)
        if let size = settings.backupLastSize {
            text += " · " + ByteCountFormatter.string(fromByteCount: Int64(size), countStyle: .file)
        }
        return text
    }
}
