import Foundation
#if DEBUG && targetEnvironment(simulator) && canImport(StoreKitTest)
import StoreKitTest
#endif

/// Debug builds on the simulator can run `Mnemo.storekit` without Xcode attached, which
/// is what lets a script or a UI driver buy Pro in the simulator. It starts only when
/// `MNEMO_STOREKIT_FILE` points at the configuration, so Xcode's own StoreKit testing
/// (the scheme's configuration) is left alone, and Release and device builds contain none of it.
///
///   SIMCTL_CHILD_MNEMO_STOREKIT_FILE=$PWD/ios/Mnemo.storekit xcrun simctl launch <udid> in.vickyapp.mnemo
///
/// Optional: `MNEMO_STOREKIT_AUTO=1` confirms purchases without the sheet, and
/// `MNEMO_STOREKIT_RESET=1` forgets earlier test purchases first.
@MainActor
enum StoreKitTesting {
    #if DEBUG && targetEnvironment(simulator) && canImport(StoreKitTest)
    private static var session: SKTestSession?

    static var isActive: Bool { session != nil }

    static func startIfRequested() {
        let env = ProcessInfo.processInfo.environment
        guard let path = env["MNEMO_STOREKIT_FILE"], session == nil,
              // Weakly linked: without the framework the class is simply absent.
              NSClassFromString("SKTestSession") != nil
        else { return }
        guard let created = try? SKTestSession(contentsOf: URL(fileURLWithPath: path)) else { return }
        if env["MNEMO_STOREKIT_RESET"] == "1" {
            // Resetting the settings does not remove purchases, so clear those as well.
            created.resetToDefaultState()
            created.clearTransactions()
        }
        created.disableDialogs = env["MNEMO_STOREKIT_AUTO"] == "1"
        created.askToBuyEnabled = false
        session = created
    }

    /// The Debug menu's "Forget test purchases".
    static func clearPurchases() {
        session?.clearTransactions()
    }
    #else
    static var isActive: Bool { false }
    static func startIfRequested() {}
    static func clearPurchases() {}
    #endif
}
