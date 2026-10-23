import Foundation
import GoogleSignIn
import Observation
import UIKit

/// The Google account behind the Drive backup, as far as the rest of the app needs to know.
/// A protocol so the backup logic can be tested without Google.
@MainActor
protocol DriveAuthorizing: AnyObject {
    /// The signed-in account's email, for display. Nil when nobody is connected.
    var email: String? { get }
    func restore() async
    func connect() async throws
    /// Forgets the Google account on this phone. The backup key stays.
    func disconnect()
    func accessToken() async throws -> String
}

extension DriveAuthorizing {
    var isConnected: Bool { email != nil }
}

/// Google Sign-In with the `drive.appdata` scope. The access token lives in GoogleSignIn's own
/// Keychain item and is fetched fresh for each backup; Mnemo stores nothing of it.
@MainActor @Observable
final class DriveAccount: DriveAuthorizing {
    private(set) var email: String?

    /// Brings back an earlier sign-in without showing anything.
    func restore() async {
        guard GIDSignIn.sharedInstance.hasPreviousSignIn() else { return }
        if let user = try? await GIDSignIn.sharedInstance.restorePreviousSignIn(), hasDriveScope(user) {
            email = user.profile?.email ?? "Google account"
        }
    }

    func connect() async throws {
        guard let presenting = Self.topViewController() else { throw BackupError.notSignedIn }
        let user: GIDGoogleUser
        do {
            user = try await GIDSignIn.sharedInstance.signIn(
                withPresenting: presenting, hint: nil, additionalScopes: [DriveClient.scope]
            ).user
        } catch {
            let nsError = error as NSError
            if nsError.domain == kGIDSignInErrorDomain, nsError.code == GIDSignInError.canceled.rawValue {
                throw BackupError.cancelled
            }
            throw BackupError.network
        }
        guard hasDriveScope(user) else {
            GIDSignIn.sharedInstance.signOut()
            throw BackupError.driveAccessNotGranted
        }
        email = user.profile?.email ?? "Google account"
    }

    func disconnect() {
        GIDSignIn.sharedInstance.signOut()
        email = nil
    }

    func accessToken() async throws -> String {
        guard let user = GIDSignIn.sharedInstance.currentUser else { throw BackupError.notSignedIn }
        do {
            return try await user.refreshTokensIfNeeded().accessToken.tokenString
        } catch {
            throw BackupError.network
        }
    }

    private func hasDriveScope(_ user: GIDGoogleUser) -> Bool {
        user.grantedScopes?.contains(DriveClient.scope) ?? false
    }

    /// The view controller Google's sign-in sheet should be presented from.
    static func topViewController() -> UIViewController? {
        let scene = UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .first { $0.activationState == .foregroundActive }
        var top = scene?.keyWindow?.rootViewController
        while let presented = top?.presentedViewController { top = presented }
        return top
    }
}
