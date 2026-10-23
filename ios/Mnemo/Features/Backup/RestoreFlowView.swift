import SwiftUI

/// Restore from Google Drive (spec-pro-backup M6), from onboarding page 1 and from Settings.
/// Sign in, read the header, ask for the password or key, and only then write anything. In a
/// debug build the same flow can read a folder instead (`RestoreSource.folder`).
struct RestoreFlowView: View {
    let source: RestoreSource
    /// Called when the person taps Done after a restore.
    let onFinished: (MergeSummary) -> Void

    private enum Step: Equatable {
        case start
        case secret(isKey: Bool)
        case done(MergeSummary)
    }

    @Environment(AppContainer.self) private var app
    @Environment(\.mnemo) private var theme
    @Environment(\.dismiss) private var dismiss

    @State private var step = Step.start
    @State private var secret = ""
    @State private var working = false
    @State private var failure: String?

    var body: some View {
        NavigationStack {
            VStack(spacing: Metrics.unit * 2) {
                Spacer(minLength: Metrics.unit)
                Image(systemName: icon)
                    .font(.system(size: 56, weight: .light))
                    .foregroundStyle(theme.accent)
                    .accessibilityHidden(true)
                Text(title)
                    .font(theme.typography.display(.title, size: 26, weight: .semibold))
                    .multilineTextAlignment(.center)
                    .accessibilityAddTraits(.isHeader)
                Text(message)
                    .font(theme.typography.body())
                    .foregroundStyle(theme.textSecondary)
                    .multilineTextAlignment(.center)

                if case .secret(let isKey) = step { secretField(isKey: isKey) }

                if let failure {
                    Text(failure)
                        .font(theme.typography.caption)
                        .foregroundStyle(.red)
                        .multilineTextAlignment(.center)
                }
                Spacer(minLength: Metrics.unit * 2)
                action
            }
            .padding(.horizontal, Metrics.screenPadding)
            .padding(.bottom, Metrics.unit * 3)
            .foregroundStyle(theme.text)
            .mnemoScreen()
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if !isDone {
                    ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() }.disabled(working) }
                }
            }
            .interactiveDismissDisabled(working)
        }
    }

    // MARK: Content

    private var isDone: Bool {
        if case .done = step { return true }
        return false
    }

    private var icon: String {
        if case .done = step { return "checkmark.circle" }
        return "icloud.and.arrow.down"
    }

    private var title: String {
        switch step {
        case .start: "Restore your diary"
        case .secret(let isKey): isKey ? "Enter your key" : "Enter your password"
        case .done: "Your diary is back"
        }
    }

    private var message: String {
        switch step {
        case .start:
            switch source {
            case .drive: "Sign in with the Google account you backed up to. You'll need the password or key you set."
            case .folder: "Reads the backup files in this app's debug folder."
            }
        case .secret(let isKey):
            isKey ? "Type the 64-digit key you wrote down." : "The password you set when you turned on backup."
        case .done(let summary):
            summary.added + summary.updated == 0
                ? "Everything in the backup was already here."
                : "Restored \(Self.count(summary.added + summary.updated, "entry", "entries")). Voice notes download when you open them."
        }
    }

    private static func count(_ n: Int, _ one: String, _ many: String) -> String { "\(n) \(n == 1 ? one : many)" }

    @ViewBuilder
    private func secretField(isKey: Bool) -> some View {
        Group {
            if isKey {
                TextField("64-digit key", text: $secret, axis: .vertical)
                    .font(.system(.body, design: .monospaced))
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
            } else {
                SecureField("Backup password", text: $secret)
            }
        }
        .padding(12)
        .background(theme.surface, in: RoundedRectangle(cornerRadius: Metrics.chipRadius, style: .continuous))
        .submitLabel(.go)
        .onSubmit { Task { await restore() } }
    }

    @ViewBuilder
    private var action: some View {
        switch step {
        case .start:
            Button(source == .drive ? "Continue with Google" : "Read the backup") { Task { await begin() } }
                .buttonStyle(.mnemoPrimary)
                .disabled(working)
        case .secret:
            Button { Task { await restore() } } label: {
                if working { ProgressView() } else { Text("Restore") }
            }
            .buttonStyle(.mnemoPrimary)
            .disabled(working || secret.isEmpty)
        case .done(let summary):
            Button("Done") { onFinished(summary) }
                .buttonStyle(.mnemoPrimary)
        }
    }

    // MARK: Steps

    private func begin() async {
        working = true
        failure = nil
        defer { working = false }
        do {
            if source == .drive, !app.backup.isConnected { try await app.backup.connect() }
            let header = try await app.backup.peekHeader(from: source)
            step = .secret(isKey: header.kdf.name == BackupHeader.KDF.rawName)
        } catch BackupError.cancelled {
            // Closing Google's sheet leaves the person where they were.
        } catch {
            failure = describe(error)
        }
    }

    private func restore() async {
        guard !secret.isEmpty, !working else { return }
        working = true
        failure = nil
        defer { working = false }
        do {
            step = .done(try await app.backup.restore(from: source, entering: secret))
            secret = ""
        } catch {
            failure = describe(error)
        }
    }

    private func describe(_ error: Error) -> String {
        (error as? BackupError)?.errorDescription ?? "The restore didn't finish. Nothing was changed."
    }
}
