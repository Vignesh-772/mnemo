import BackgroundTasks
import Foundation

/// How often the backup runs by itself (spec-pro-backup M6). Weekly is the default.
enum BackupFrequency: String, CaseIterable, Identifiable {
    case daily, weekly, off

    var id: String { rawValue }
    var label: String { rawValue.capitalized }

    /// Nil for off.
    var interval: TimeInterval? {
        switch self {
        case .daily: 24 * 3_600
        case .weekly: 7 * 24 * 3_600
        case .off: nil
        }
    }
}

/// When a backup is due. Pure, so the rules are tested without a clock or a network.
enum BackupSchedule {
    /// After a failed attempt the app waits this long before trying again, so a phone that is
    /// offline does not retry every time the app goes to the background.
    static let retryDelay: TimeInterval = 30 * 60
    /// The earliest iOS is asked to start the background task after a request.
    static let minimumLead: TimeInterval = 15 * 60

    static func isDue(frequency: BackupFrequency, lastSuccess: Date?, lastFailure: Date?, now: Date) -> Bool {
        guard let interval = frequency.interval else { return false }
        if let lastFailure, now.timeIntervalSince(lastFailure) < retryDelay { return false }
        guard let lastSuccess else { return true }
        return now.timeIntervalSince(lastSuccess) >= interval
    }

    /// The `earliestBeginDate` for the background task, or nil when backups are off.
    static func nextRun(frequency: BackupFrequency, lastSuccess: Date?, now: Date) -> Date? {
        guard let interval = frequency.interval else { return nil }
        let due = lastSuccess.map { $0.addingTimeInterval(interval) } ?? now
        return max(due, now.addingTimeInterval(minimumLead))
    }
}

/// The `BGProcessingTask`: best effort, started by iOS when it sees fit, usually overnight and
/// on power. The backup also tries whenever the app goes to the background and one is due, so
/// this is the safety net rather than the plan.
enum BackupScheduler {
    static let identifier = "in.vickyapp.mnemo.backup"

    /// Set once the container exists; the task can only run after that.
    @MainActor static weak var controller: BackupController?

    /// Submitting before registering, or registering twice, raises an Objective-C exception
    /// that `try?` cannot catch and that ends the app, so both are guarded. Only touched on
    /// the main thread, during launch and from the backup controller.
    nonisolated(unsafe) private static var isRegistered = false

    /// Must run before the app finishes launching and before anything schedules a backup, so
    /// it is the first thing `MnemoApp.init` does.
    static func register() {
        guard !isRegistered else { return }
        isRegistered = true
        BGTaskScheduler.shared.register(forTaskWithIdentifier: identifier, using: nil) { task in
            guard let task = task as? BGProcessingTask else {
                task.setTaskCompleted(success: false)
                return
            }
            let work = Task { @MainActor in
                guard let controller else {
                    task.setTaskCompleted(success: false)
                    return
                }
                controller.scheduleBackgroundTask()
                let finished = await controller.runScheduledBackup()
                task.setTaskCompleted(success: finished)
            }
            task.expirationHandler = { work.cancel() }
        }
    }

    /// Asks for the next run, or cancels the request when backups are off. The simulator and a
    /// device with background refresh off refuse requests; that is fine, so errors are ignored.
    static func schedule(at date: Date?) {
        guard isRegistered else { return }
        guard let date else {
            BGTaskScheduler.shared.cancel(taskRequestWithIdentifier: identifier)
            return
        }
        let request = BGProcessingTaskRequest(identifier: identifier)
        request.requiresNetworkConnectivity = true
        request.requiresExternalPower = false
        request.earliestBeginDate = date
        try? BGTaskScheduler.shared.submit(request)
    }
}
