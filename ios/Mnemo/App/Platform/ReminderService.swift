import Foundation
import UserNotifications

struct PendingNotificationSummary: Identifiable, Equatable {
    let id: String
    let fireDate: Date?
}

/// The slice of `UNUserNotificationCenter` the reminder logic needs, so the
/// planner's output can be applied (and tested) without the real center.
protocol NotificationScheduling {
    func requestAuthorization() async -> Bool
    func authorizationStatus() async -> UNAuthorizationStatus
    func pending() async -> [PendingNotificationSummary]
    func remove(identifiers: [String])
    func add(_ notification: PlannedNotification, calendar: Calendar, soundFile: String) async
}

struct SystemNotificationScheduler: NotificationScheduling {
    var center: UNUserNotificationCenter { .current() }

    func requestAuthorization() async -> Bool {
        (try? await center.requestAuthorization(options: [.alert, .sound])) ?? false
    }

    func authorizationStatus() async -> UNAuthorizationStatus {
        await center.notificationSettings().authorizationStatus
    }

    func pending() async -> [PendingNotificationSummary] {
        await center.pendingNotificationRequests().map { request in
            let next = (request.trigger as? UNCalendarNotificationTrigger)?.nextTriggerDate()
            return PendingNotificationSummary(id: request.identifier, fireDate: next)
        }
    }

    func remove(identifiers: [String]) {
        center.removePendingNotificationRequests(withIdentifiers: identifiers)
    }

    func add(_ notification: PlannedNotification, calendar: Calendar, soundFile: String) async {
        let content = UNMutableNotificationContent()
        content.title = notification.title
        content.body = notification.body
        content.sound = UNNotificationSound(named: UNNotificationSoundName(soundFile))
        content.userInfo = ["kind": notification.kind == .dailyReminder ? "reminder" : "onthisday", "day": notification.day]
        let parts = calendar.dateComponents([.year, .month, .day, .hour, .minute], from: notification.fireDate)
        let trigger = UNCalendarNotificationTrigger(dateMatching: parts, repeats: false)
        try? await center.add(UNNotificationRequest(identifier: notification.id, content: content, trigger: trigger))
    }
}

/// Keeps the next seven days of notifications in step with the diary: the daily
/// reminder and "On this day". iOS cannot run code when a notification fires, so
/// the plan is rebuilt whenever the app is foregrounded or an entry changes.
@MainActor
final class ReminderService {
    private let scheduler: NotificationScheduling
    private let settings: SettingsStore
    private let configStore: ConfigStore
    private let repository: EntryRepository
    private let now: () -> Date
    private let calendar: () -> Calendar
    private let soundID: () -> String

    private var isPlanning = false
    private var planAgain = false

    init(
        scheduler: NotificationScheduling = SystemNotificationScheduler(),
        settings: SettingsStore,
        configStore: ConfigStore,
        repository: EntryRepository,
        now: @escaping () -> Date = Date.init,
        calendar: @escaping () -> Calendar = { .current },
        soundID: @escaping () -> String = { ProGate.freeSoundID }
    ) {
        self.scheduler = scheduler
        self.settings = settings
        self.configStore = configStore
        self.repository = repository
        self.now = now
        self.calendar = calendar
        self.soundID = soundID
    }

    func requestAuthorization() async -> Bool {
        await scheduler.requestAuthorization()
    }

    func authorizationStatus() async -> UNAuthorizationStatus {
        await scheduler.authorizationStatus()
    }

    func pendingNotifications() async -> [PendingNotificationSummary] {
        await scheduler.pending().sorted { ($0.fireDate ?? .distantFuture) < ($1.fireDate ?? .distantFuture) }
    }

    /// Rebuilds the plan. Calls that arrive mid-plan fold into one more pass.
    func replan() {
        if isPlanning {
            planAgain = true
            return
        }
        isPlanning = true
        Task {
            repeat {
                planAgain = false
                await applyPlan()
            } while planAgain
            isPlanning = false
        }
    }

    /// Saving an entry for today removes today's reminder straight away.
    func entrySaved(entryDate: String) {
        let today = DayKey.string(from: now(), calendar: calendar())
        if entryDate == today {
            scheduler.remove(identifiers: [ReminderPlanner.reminderID(day: today)])
        }
        replan()
    }

    private func applyPlan() async {
        let managed = await scheduler.pending().map(\.id).filter {
            $0.hasPrefix(ReminderPlanner.dailyIDPrefix) || $0.hasPrefix(ReminderPlanner.onThisDayIDPrefix)
        }
        scheduler.remove(identifiers: managed)

        let status = await scheduler.authorizationStatus()
        guard status != .denied else { return }

        let calendar = calendar()
        let plan = ReminderPlanner.plan(ReminderInputs(
            now: now(),
            calendar: calendar,
            reminderEnabled: settings.reminderEnabled,
            reminderTime: settings.reminderTime,
            onThisDayEnabled: settings.onThisDayEnabled,
            entryCountByDay: repository.entryCountByDay(),
            messages: configStore.config.reminderMessages
        ))
        let soundFile = SoundPolicy.fileName(for: soundID())
        for notification in plan {
            await scheduler.add(notification, calendar: calendar, soundFile: soundFile)
        }
    }
}
