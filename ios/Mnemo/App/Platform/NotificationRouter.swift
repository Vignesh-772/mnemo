import Foundation
import Observation
import UIKit
import UserNotifications

/// Carries a tapped notification to the SwiftUI side. The delegate is created by
/// UIKit before the container exists, so this small shared object is the bridge.
@MainActor @Observable
final class NotificationRouter {
    enum Action: Equatable {
        case writeEntry
        case showTimeline
    }

    static let shared = NotificationRouter()

    var pendingAction: Action?
}

final class AppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        UNUserNotificationCenter.current().delegate = self
        // Background tasks must be registered before launch finishes.
        BackupScheduler.register()
        return true
    }

    /// A reminder that fires while Mnemo is open still shows as a banner.
    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification
    ) async -> UNNotificationPresentationOptions {
        [.banner, .list, .sound]
    }

    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse
    ) async {
        let kind = response.notification.request.content.userInfo["kind"] as? String
        await MainActor.run {
            NotificationRouter.shared.pendingAction = kind == "reminder" ? .writeEntry : .showTimeline
        }
    }
}
