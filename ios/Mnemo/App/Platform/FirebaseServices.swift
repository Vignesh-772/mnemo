import FirebaseCore
import FirebaseCrashlytics
import FirebaseRemoteConfig
import Foundation

/// The only door to Firebase. Diary content never passes through it: Crashlytics
/// gets no keys, logs or breadcrumbs, and Remote Config only ever reads.
protocol FirebaseServicing: AnyObject {
    var isConfigured: Bool { get }
    /// True when the previous run crashed, so the review prompt can wait a session.
    var didCrashDuringPreviousExecution: Bool { get }
    var configSource: ConfigSource { get }

    func setCrashReportsEnabled(_ enabled: Bool)
    func fetchAndActivate() async
    /// Activates real-time config changes as they arrive and calls `onChange`.
    func startListeningForConfigUpdates(onChange: @escaping @Sendable () -> Void)
    func crashNow()
}

enum FirebaseServices {
    /// Firebase is configured only when `GoogleService-Info.plist` is in the
    /// bundle; otherwise the app runs on the no-op facade with in-app defaults.
    static func make(bundle: Bundle = .main) -> FirebaseServicing {
        guard bundle.url(forResource: "GoogleService-Info", withExtension: "plist") != nil else {
            return NoopFirebaseServices()
        }
        return LiveFirebaseServices()
    }
}

/// Used when there is no plist, and in tests: every value is the in-app default.
final class NoopFirebaseServices: FirebaseServicing {
    let isConfigured = false
    let didCrashDuringPreviousExecution = false
    var configSource: ConfigSource { EmptyConfigSource() }

    func setCrashReportsEnabled(_ enabled: Bool) {}
    func fetchAndActivate() async {}
    func startListeningForConfigUpdates(onChange: @escaping @Sendable () -> Void) {}
    func crashNow() { fatalError("Debug crash requested") }
}

struct EmptyConfigSource: ConfigSource {
    func number(forKey key: String) -> Double? { nil }
    func string(forKey key: String) -> String? { nil }
    func bool(forKey key: String) -> Bool? { nil }
}

final class LiveFirebaseServices: FirebaseServicing {
    private let remoteConfig: RemoteConfig
    private var listener: ConfigUpdateListenerRegistration?

    let isConfigured = true

    init() {
        FirebaseApp.configure()
        remoteConfig = RemoteConfig.remoteConfig()
        let settings = RemoteConfigSettings()
        #if DEBUG
        settings.minimumFetchInterval = 0
        #else
        settings.minimumFetchInterval = 3_600
        #endif
        remoteConfig.configSettings = settings
        remoteConfig.setDefaults(AppConfig.defaultValues)
    }

    var didCrashDuringPreviousExecution: Bool {
        Crashlytics.crashlytics().didCrashDuringPreviousExecution()
    }

    var configSource: ConfigSource { RemoteConfigSource(remoteConfig: remoteConfig) }

    func setCrashReportsEnabled(_ enabled: Bool) {
        Crashlytics.crashlytics().setCrashlyticsCollectionEnabled(enabled)
    }

    func fetchAndActivate() async {
        // A failed fetch is not an error worth surfacing: the defaults, or the
        // last activated values, stay in force.
        _ = try? await remoteConfig.fetchAndActivate()
    }

    func startListeningForConfigUpdates(onChange: @escaping @Sendable () -> Void) {
        listener?.remove()
        listener = remoteConfig.addOnConfigUpdateListener { [remoteConfig] update, error in
            guard error == nil, update != nil else { return }
            remoteConfig.activate { _, _ in onChange() }
        }
    }

    func crashNow() {
        fatalError("Debug crash requested")
    }
}

/// Reads Remote Config, reporting a key as missing when it holds neither a
/// fetched nor a default value.
private struct RemoteConfigSource: ConfigSource {
    let remoteConfig: RemoteConfig

    func number(forKey key: String) -> Double? {
        let value = remoteConfig.configValue(forKey: key)
        return value.source == .static ? nil : value.numberValue.doubleValue
    }

    func string(forKey key: String) -> String? {
        let value = remoteConfig.configValue(forKey: key)
        return value.source == .static ? nil : value.stringValue
    }

    func bool(forKey key: String) -> Bool? {
        let value = remoteConfig.configValue(forKey: key)
        return value.source == .static ? nil : value.boolValue
    }
}
