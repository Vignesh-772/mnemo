import SwiftUI

/// The lock screen (spec §4.11): the biometric prompt starts by itself, and the
/// Unlock button asks again.
struct LockView: View {
    @Environment(AppContainer.self) private var app
    @Environment(\.mnemo) private var theme

    var body: some View {
        VStack(spacing: Metrics.unit * 2) {
            Spacer()
            Image(systemName: "lock.fill")
                .font(.system(size: 56, weight: .light))
                .foregroundStyle(theme.accent)
                .accessibilityHidden(true)
            Text("Mnemo is locked")
                .font(theme.typography.display(.title2, size: 26, weight: .semibold))
                .accessibilityAddTraits(.isHeader)
            Text("Unlock with Face ID, Touch ID or your passcode.")
                .font(theme.typography.body())
                .foregroundStyle(theme.textSecondary)
                .multilineTextAlignment(.center)
            Button {
                Task { await app.lock.unlock() }
            } label: {
                Text("Unlock")
                    .font(theme.typography.body(.body, size: 17, weight: .semibold))
                    .frame(minWidth: 180, minHeight: 52)
            }
            .buttonStyle(.borderedProminent)
            .buttonBorderShape(.roundedRectangle(radius: Metrics.cardRadius))
            Spacer()
        }
        .padding(Metrics.screenPadding)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(theme.background.ignoresSafeArea())
        .foregroundStyle(theme.text)
        .accessibilityAddTraits(.isModal)
    }
}

/// What sits inside the window-level cover. When only the privacy blur is
/// needed it is empty (the blur does the work); when locked it is the lock screen.
struct LockCoverContent: View {
    @Environment(AppContainer.self) private var app
    @Environment(\.colorScheme) private var systemScheme

    var body: some View {
        // The cover lives outside the main view tree, so it resolves the theme itself.
        let scheme = app.settings.appearance.colorScheme ?? systemScheme
        let theme = app.themes.resolved(for: scheme)
        ZStack {
            if app.lock.isLocked {
                LockView()
            } else {
                Color.clear
            }
        }
        .environment(\.mnemo, theme)
        .tint(theme.primary)
        .preferredColorScheme(app.settings.appearance.colorScheme)
    }
}
