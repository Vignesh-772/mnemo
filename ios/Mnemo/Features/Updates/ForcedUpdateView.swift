import SwiftUI

/// Full screen and not dismissible (spec §4.10). It is shown when this build is
/// older than `min_build_ios`.
struct ForcedUpdateView: View {
    @Environment(AppContainer.self) private var app
    @Environment(\.mnemo) private var theme
    @Environment(\.openURL) private var openURL

    var body: some View {
        VStack(spacing: Metrics.unit * 2) {
            Spacer()
            Image(systemName: "arrow.down.app")
                .font(.system(size: 64, weight: .light))
                .foregroundStyle(theme.accent)
                .accessibilityHidden(true)
            Text("Update required")
                .font(theme.typography.display(.title, size: 30, weight: .semibold))
                .accessibilityAddTraits(.isHeader)
            Text(app.updates.message)
                .font(theme.typography.body())
                .foregroundStyle(theme.textSecondary)
                .multilineTextAlignment(.center)
            Button("Update") { openURL(app.updates.storeURL) }
                .buttonStyle(.mnemoPrimary)
            Spacer()
            #if DEBUG
            // Without this a debug override of the minimum build would trap the
            // developer here, because the override survives relaunch.
            Button("Clear debug overrides") {
                app.settings.debugOverrides = DebugOverrides()
                app.config.reload()
                app.updates.evaluate()
            }
            .font(theme.typography.caption)
            .minTouchTarget()
            #endif
        }
        .padding(.horizontal, Metrics.screenPadding + Metrics.unit)
        .padding(.bottom, Metrics.unit * 2)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(theme.background.ignoresSafeArea())
        .foregroundStyle(theme.text)
    }
}
