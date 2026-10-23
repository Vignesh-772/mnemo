import Foundation

struct TimeOfDay: Equatable, Hashable {
    var hour: Int
    var minute: Int

    /// Parses the stored `HH:mm` form, e.g. "21:00".
    init?(string: String) {
        let pieces = string.split(separator: ":")
        guard pieces.count == 2, let h = Int(pieces[0]), let m = Int(pieces[1]),
              (0..<24).contains(h), (0..<60).contains(m)
        else { return nil }
        self.hour = h
        self.minute = m
    }

    init(hour: Int, minute: Int) {
        self.hour = hour
        self.minute = minute
    }

    var string: String { String(format: "%02d:%02d", hour, minute) }
}

struct PlannedNotification: Equatable {
    enum Kind: Equatable { case dailyReminder, onThisDay }

    let id: String
    let kind: Kind
    /// The local day the notification belongs to, `yyyy-MM-dd`.
    let day: String
    let fireDate: Date
    let title: String
    let body: String
}

struct ReminderInputs {
    var now: Date
    var calendar: Calendar = .current
    var reminderEnabled: Bool
    var reminderTime: TimeOfDay
    var onThisDayEnabled: Bool
    /// How many entries each local day holds, keyed by `yyyy-MM-dd`.
    var entryCountByDay: [String: Int]
    var messages: [String]
}

/// Plans the notifications iOS should hold for the next seven days. iOS cannot
/// run code at fire time, so each day is its own request that the app replaces
/// whenever it returns to the foreground or the diary changes.
enum ReminderPlanner {
    static let horizonDays = 7
    static let onThisDayTime = TimeOfDay(hour: 9, minute: 0)
    static let dailyIDPrefix = "reminder-"
    static let onThisDayIDPrefix = "onthisday-"

    /// Used when `reminder_messages` is empty or unusable. Matches the Remote
    /// Config template so the two never drift apart in tone.
    static let fallbackMessages = [
        "How was today? A line or two is enough.",
        "What made you smile today?",
        "Before the day fades, save a memory.",
        "Tell Mnemo one thing you want to remember.",
        "A quiet minute for today's story?",
    ]

    static func reminderID(day: String) -> String { dailyIDPrefix + day }
    static func onThisDayID(day: String) -> String { onThisDayIDPrefix + day }

    static func plan(_ inputs: ReminderInputs) -> [PlannedNotification] {
        dailyReminders(inputs) + onThisDayNotifications(inputs)
    }

    /// One reminder per day at `reminderTime`, skipping days that already have an
    /// entry and, for today, a time that has passed.
    static func dailyReminders(_ inputs: ReminderInputs) -> [PlannedNotification] {
        guard inputs.reminderEnabled else { return [] }
        return upcomingDays(inputs).compactMap { day, fire in
            guard fire > inputs.now, (inputs.entryCountByDay[day] ?? 0) == 0 else { return nil }
            return PlannedNotification(
                id: reminderID(day: day),
                kind: .dailyReminder,
                day: day,
                fireDate: fire,
                title: "Mnemo",
                body: message(forDay: day, from: inputs.messages)
            )
        }
    }

    /// A 09:00 nudge on days that have memories from earlier years. The text stays
    /// generic: a lock screen must never show diary content.
    static func onThisDayNotifications(_ inputs: ReminderInputs) -> [PlannedNotification] {
        guard inputs.onThisDayEnabled else { return [] }
        return upcomingDays(inputs, at: onThisDayTime).compactMap { day, fire in
            guard fire > inputs.now else { return nil }
            let count = OnThisDay.count(onDay: day, entryCountByDay: inputs.entryCountByDay)
            guard count > 0 else { return nil }
            return PlannedNotification(
                id: onThisDayID(day: day),
                kind: .onThisDay,
                day: day,
                fireDate: fire,
                title: "On this day",
                body: count == 1 ? "You have a memory from this day. Take a look." : "You have \(count) memories from this day. Take a look."
            )
        }
    }

    /// A random-looking but stable choice, so re-planning on every foreground does
    /// not reshuffle tomorrow's text.
    static func message(forDay day: String, from messages: [String]) -> String {
        let usable = messages.map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty }
        let pool = usable.isEmpty ? fallbackMessages : usable
        let p = DayKey.parts(of: day) ?? (1970, 1, 1)
        var rng = SplitMix64(seed: UInt64(p.year * 372 + p.month * 31 + p.day))
        return pool[Int(rng.next() % UInt64(pool.count))]
    }

    private static func upcomingDays(_ inputs: ReminderInputs, at time: TimeOfDay? = nil) -> [(day: String, fire: Date)] {
        let time = time ?? inputs.reminderTime
        let today = DayKey.string(from: inputs.now, calendar: inputs.calendar)
        return (0..<horizonDays).compactMap { offset in
            guard let day = DayKey.addingDays(offset, to: today, calendar: inputs.calendar),
                  let start = DayKey.date(from: day, calendar: inputs.calendar),
                  let fire = inputs.calendar.date(bySettingHour: time.hour, minute: time.minute, second: 0, of: start)
            else { return nil }
            return (day, fire)
        }
    }
}

/// A tiny seeded generator (SplitMix64) for choices that must be repeatable.
struct SplitMix64: RandomNumberGenerator {
    private var state: UInt64

    init(seed: UInt64) { state = seed }

    mutating func next() -> UInt64 {
        state &+= 0x9E37_79B9_7F4A_7C15
        var z = state
        z = (z ^ (z >> 30)) &* 0xBF58_476D_1CE4_E5B9
        z = (z ^ (z >> 27)) &* 0x94D0_49BB_1331_11EB
        return z ^ (z >> 31)
    }
}
