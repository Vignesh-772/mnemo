import SwiftUI
import UIKit

/// Sets or changes what protects the backup: a password typed twice, or a 64-digit key shown
/// once and typed back (spec-pro-backup M6). Either way Mnemo keeps neither: the wrapped backup
/// key is all that is stored, so a forgotten secret cannot be recovered.
struct BackupSecretSheet: View {
    enum Kind: String, CaseIterable, Identifiable {
        case password = "Password"
        case key = "64-digit key"

        var id: String { rawValue }
    }

    @Environment(AppContainer.self) private var app
    @Environment(\.mnemo) private var theme
    @Environment(\.dismiss) private var dismiss

    @State private var kind = Kind.password
    @State private var password = ""
    @State private var confirmation = ""
    @State private var key = (try? BackupCrypto.makeKey()) ?? Data(count: BackupCrypto.keyLength)
    @State private var typedKey = ""
    @State private var working = false
    @State private var failure: String?

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Picker("Protect the backup with", selection: $kind) {
                        ForEach(Kind.allCases) { Text($0.rawValue).tag($0) }
                    }
                    .pickerStyle(.segmented)
                }
                .listRowBackground(theme.surface)

                switch kind {
                case .password: passwordSection
                case .key: keySection
                }

                if let failure {
                    Section { Text(failure).foregroundStyle(.red).font(theme.typography.caption) }
                        .listRowBackground(theme.surface)
                }

                Section {
                    Button(app.backup.isConfigured ? "Save new secret" : "Turn on encrypted backup") { Task { await save() } }
                        .buttonStyle(.mnemoPrimary)
                        .disabled(!canSave)
                        .listRowInsets(EdgeInsets())
                        .listRowBackground(Color.clear)
                }
            }
            .scrollContentBackground(.hidden)
            .mnemoScreen()
            .mnemoTitle("Backup secret")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } } }
            .interactiveDismissDisabled(working)
        }
    }

    // MARK: Password

    private var passwordSection: some View {
        Section {
            SecureField("Password", text: $password)
                .textContentType(.newPassword)
            SecureField("Type it again", text: $confirmation)
                .textContentType(.newPassword)
            if let message = passwordMessage {
                Text(message).font(theme.typography.caption).foregroundStyle(.red)
            }
        } footer: {
            Text("At least \(BackupCrypto.minimumPasswordLength) characters. Mnemo can't reset it and can't open your backup without it, so choose one you will remember.")
        }
        .listRowBackground(theme.surface)
    }

    /// What is wrong with the two fields right now, or nil. It stays quiet until there is something to say.
    var passwordMessage: String? {
        BackupSecretRules.passwordMessage(password: password, confirmation: confirmation)
    }

    // MARK: Key

    private var keySection: some View {
        Section {
            Text(BackupCrypto.displayKey(key))
                .font(.system(.body, design: .monospaced))
                .textSelection(.enabled)
                .accessibilityLabel("Your key: \(BackupCrypto.displayKey(key).replacingOccurrences(of: " ", with: ", "))")
            Button("Copy key") { UIPasteboard.general.string = BackupCrypto.displayKey(key) }
            TextField("Type the key again", text: $typedKey, axis: .vertical)
                .font(.system(.body, design: .monospaced))
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
            if let message = keyMessage {
                Text(message).font(theme.typography.caption).foregroundStyle(.red)
            }
        } header: {
            Text("Your key")
        } footer: {
            Text("Write these 64 digits down and keep them somewhere safe. Mnemo doesn't keep them: without the key, a backup can't be opened.")
        }
        .listRowBackground(theme.surface)
    }

    private var keyMessage: String? {
        BackupSecretRules.keyMessage(typed: typedKey, expected: key)
    }

    // MARK: Saving

    private var canSave: Bool {
        guard !working else { return false }
        switch kind {
        case .password: return BackupSecretRules.passwordIsValid(password: password, confirmation: confirmation)
        case .key: return BackupSecretRules.keyMatches(typed: typedKey, expected: key)
        }
    }

    private func save() async {
        working = true
        failure = nil
        defer { working = false }
        do {
            switch kind {
            case .password: try await app.backup.setSecret(.password(password))
            case .key: try await app.backup.setSecret(.key(key))
            }
            dismiss()
        } catch {
            failure = (error as? BackupError)?.errorDescription ?? "Couldn't save that. Try again."
        }
    }
}

/// What the secret sheet accepts, apart from the screen, so it can be tested.
enum BackupSecretRules {
    static func passwordIsValid(password: String, confirmation: String) -> Bool {
        password.count >= BackupCrypto.minimumPasswordLength && password == confirmation
    }

    /// Quiet while the person is still typing the first field; once there is enough for a
    /// password, says if the second does not match.
    static func passwordMessage(password: String, confirmation: String) -> String? {
        if password.isEmpty { return nil }
        if password.count < BackupCrypto.minimumPasswordLength { return BackupError.passwordTooShort.errorDescription }
        if !confirmation.isEmpty, confirmation != password { return BackupError.passwordsDoNotMatch.errorDescription }
        return nil
    }

    static func keyMatches(typed: String, expected: Data) -> Bool {
        (try? BackupCrypto.parseKey(typed)) == expected
    }

    /// Says nothing until all 64 digits are in, then whether they are the right ones.
    static func keyMessage(typed: String, expected: Data) -> String? {
        let digits = typed.filter { !$0.isWhitespace && $0 != "-" && $0 != ":" }
        guard digits.count >= BackupCrypto.keyLength * 2 else { return nil }
        return keyMatches(typed: typed, expected: expected) ? nil : "That isn't the key shown above."
    }
}
