import SwiftUI

/// Shown if the diary's database cannot be opened. It never touches the files,
/// so nothing is lost by seeing it.
struct StoreFailureView: View {
    let retry: () -> Void

    var body: some View {
        VStack(spacing: 16) {
            Image(systemName: "exclamationmark.triangle")
                .font(.system(size: 48, weight: .light))
                .accessibilityHidden(true)
            Text("Mnemo couldn't open your diary")
                .font(.title2.weight(.semibold))
                .multilineTextAlignment(.center)
                .accessibilityAddTraits(.isHeader)
            Text("Your entries are still on this phone and have not been changed. Close Mnemo and open it again. If this keeps happening, restart your phone.")
                .multilineTextAlignment(.center)
                .foregroundStyle(.secondary)
            Button("Try again", action: retry)
                .buttonStyle(.borderedProminent)
        }
        .padding(28)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}
