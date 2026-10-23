import SwiftUI

@main
struct MnemoApp: App {
    @UIApplicationDelegateAdaptor private var appDelegate: AppDelegate
    @State private var launch: Launch

    /// Unit tests run inside the app; they build their own pieces, so the app
    /// itself must not start Firebase, notifications or the store.
    private static var isRunningTests: Bool {
        ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] != nil
    }

    enum Launch {
        case ready(AppContainer)
        case failed
        case testing
    }

    init() {
        // Fonts first, so the very first frame already has them.
        FontCatalog.registerBundledFonts()
        _launch = State(initialValue: Self.makeLaunch())
    }

    private static func makeLaunch() -> Launch {
        if isRunningTests { return .testing }
        do {
            let container = try AppContainer.live()
            container.start()
            return .ready(container)
        } catch {
            return .failed
        }
    }

    var body: some Scene {
        WindowGroup {
            switch launch {
            case .ready(let container):
                RootView(container: container)
            case .failed:
                StoreFailureView { launch = Self.makeLaunch() }
            case .testing:
                Color.clear
            }
        }
    }
}
