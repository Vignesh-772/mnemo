import Foundation

enum OnThisDay {
    /// The items whose month and day match `date`, from earlier years only.
    static func matches<T>(
        on date: Date,
        in items: [T],
        entryDate: (T) -> String,
        calendar: Calendar = .current
    ) -> [T] {
        matches(onDay: DayKey.string(from: date, calendar: calendar), in: items, entryDate: entryDate)
    }

    static func matches<T>(onDay key: String, in items: [T], entryDate: (T) -> String) -> [T] {
        guard let target = DayKey.parts(of: key) else { return [] }
        return items.filter { item in
            guard let p = DayKey.parts(of: entryDate(item)) else { return false }
            return p.month == target.month && p.day == target.day && p.year < target.year
        }
    }

    /// How many entries from earlier years share `key`'s month and day, given the
    /// number of entries each day holds.
    static func count(onDay key: String, entryCountByDay: [String: Int]) -> Int {
        matches(onDay: key, in: Array(entryCountByDay.keys), entryDate: { $0 })
            .reduce(0) { $0 + (entryCountByDay[$1] ?? 0) }
    }
}
