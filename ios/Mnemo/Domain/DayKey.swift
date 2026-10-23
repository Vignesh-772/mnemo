import Foundation

/// An entry's `entryDate` is a local calendar day written as `yyyy-MM-dd`.
///
/// Keys are always built from Gregorian components, whatever calendar the user
/// has chosen, so a diary reads the same on every device and in every locale.
enum DayKey {
    /// The Gregorian calendar in the same time zone as `calendar`.
    private static func gregorian(like calendar: Calendar) -> Calendar {
        var gregorian = Calendar(identifier: .gregorian)
        gregorian.timeZone = calendar.timeZone
        return gregorian
    }

    static func string(from date: Date, calendar: Calendar = .current) -> String {
        let c = gregorian(like: calendar).dateComponents([.year, .month, .day], from: date)
        return String(format: "%04d-%02d-%02d", c.year ?? 1970, c.month ?? 1, c.day ?? 1)
    }

    /// Splits a key into numbers, or returns nil when it is not `yyyy-MM-dd`.
    static func parts(of key: String) -> (year: Int, month: Int, day: Int)? {
        let pieces = key.split(separator: "-", omittingEmptySubsequences: false)
        guard pieces.count == 3, pieces[0].count == 4, pieces[1].count == 2, pieces[2].count == 2,
              let y = Int(pieces[0]), let m = Int(pieces[1]), let d = Int(pieces[2]),
              (1...12).contains(m), (1...31).contains(d)
        else { return nil }
        return (y, m, d)
    }

    /// The start of the local day the key names.
    static func date(from key: String, calendar: Calendar = .current) -> Date? {
        guard let p = parts(of: key) else { return nil }
        let g = gregorian(like: calendar)
        return g.date(from: DateComponents(year: p.year, month: p.month, day: p.day))
    }

    static func addingDays(_ days: Int, to key: String, calendar: Calendar = .current) -> String? {
        guard let start = date(from: key, calendar: calendar),
              let moved = gregorian(like: calendar).date(byAdding: .day, value: days, to: start)
        else { return nil }
        return string(from: moved, calendar: calendar)
    }
}
