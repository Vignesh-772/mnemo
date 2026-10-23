import LocalAuthentication
import Observation
import UIKit

/// Device authentication: Face ID or Touch ID, falling back to the passcode
/// ("biometric or device credential", spec §4.8).
protocol Authenticating {
    func canAuthenticate() -> Bool
    func authenticate(reason: String) async -> Bool
}

struct DeviceAuthenticator: Authenticating {
    func canAuthenticate() -> Bool {
        LAContext().canEvaluatePolicy(.deviceOwnerAuthentication, error: nil)
    }

    func authenticate(reason: String) async -> Bool {
        let context = LAContext()
        return (try? await context.evaluatePolicy(.deviceOwnerAuthentication, localizedReason: reason)) ?? false
    }
}

/// Decides when the diary is covered, and unlocks it.
///
/// Two separate things are tracked. The *privacy blur* hides the app whenever it
/// is not active (the app switcher snapshot), for as long as app lock is on. The
/// *lock* is the stronger state that needs an unlock, and it follows `AppLock`.
@MainActor @Observable
final class AppLockController {
    private(set) var isLocked: Bool {
        didSet { if isLocked != oldValue { coverChanged() } }
    }
    private(set) var privacyBlurActive = false {
        didSet { if privacyBlurActive != oldValue { coverChanged() } }
    }
    private(set) var isAuthenticating = false

    var coverNeeded: Bool { isLocked || privacyBlurActive }

    /// Called synchronously when the cover must appear or go, so the app switcher
    /// snapshot is never taken without it. Set by whoever owns the cover window.
    @ObservationIgnored var onCoverNeededChange: ((Bool) -> Void)?

    @ObservationIgnored private let settings: SettingsStore
    @ObservationIgnored private let authenticator: Authenticating
    @ObservationIgnored private let now: () -> Date
    @ObservationIgnored private var backgroundedAt: Date?
    @ObservationIgnored private var isColdStart = true

    init(settings: SettingsStore, authenticator: Authenticating = DeviceAuthenticator(), now: @escaping () -> Date = Date.init) {
        self.settings = settings
        self.authenticator = authenticator
        self.now = now
        // Locked from the first frame of a cold start, not after the first check.
        isLocked = settings.appLockEnabled
    }

    var canUseDeviceAuthentication: Bool { authenticator.canAuthenticate() }

    // MARK: App lifecycle

    func willResignActive() {
        guard settings.appLockEnabled else { return }
        privacyBlurActive = true
    }

    func didEnterBackground() {
        backgroundedAt = now()
    }

    func didBecomeActive() {
        privacyBlurActive = false
        let cold = isColdStart
        isColdStart = false
        // Becoming active without having been in the background (a permission
        // alert, the Face ID sheet) must not re-lock, even with a zero timeout.
        guard cold || backgroundedAt != nil else {
            if isLocked { Task { await unlock() } }
            return
        }
        let backgroundMs = backgroundedAt.map { Int64(now().timeIntervalSince($0) * 1000) } ?? 0
        backgroundedAt = nil
        if AppLock.shouldLock(
            enabled: settings.appLockEnabled, coldStart: cold,
            backgroundMs: backgroundMs, timeoutS: settings.appLockTimeoutS
        ) {
            isLocked = true
        }
        if isLocked { Task { await unlock() } }
    }

    // MARK: Unlocking

    func unlock() async {
        guard isLocked, !isAuthenticating else { return }
        isAuthenticating = true
        defer { isAuthenticating = false }
        if await authenticator.authenticate(reason: "Unlock your diary") {
            isLocked = false
        }
    }

    /// Turning app lock on first proves the device can authenticate at all, so a
    /// person is never locked out of their own diary by a missing passcode.
    func enableAppLock() -> Bool {
        guard authenticator.canAuthenticate() else { return false }
        settings.appLockEnabled = true
        return true
    }

    func disableAppLock() {
        settings.appLockEnabled = false
        isLocked = false
        privacyBlurActive = false
    }

    private func coverChanged() {
        onCoverNeededChange?(coverNeeded)
    }
}
