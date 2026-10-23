import SwiftUI
import UIKit

/// What a day on the calendar shows: whether it has entries, and their mood.
struct DayMark: Equatable {
    var mood: Mood?
}

/// `UICalendarView` through `UIViewRepresentable` (spec §4.6): a month view with
/// a dot on every day that has entries, tinted by the day's mood.
struct CalendarMonthView: UIViewRepresentable {
    var marks: [String: DayMark]
    var selection: String?
    var tint: UIColor
    var fallbackDotColor: UIColor
    var onSelect: (String) -> Void

    /// Keys are Gregorian (`DayKey`), so the view is too, whatever the person's
    /// calendar; a different calendar would put the same day under another year.
    private static var calendar: Calendar {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = .current
        return calendar
    }

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    func makeUIView(context: Context) -> UICalendarView {
        let view = UICalendarView()
        view.calendar = Self.calendar
        view.delegate = context.coordinator
        let single = UICalendarSelectionSingleDate(delegate: context.coordinator)
        view.selectionBehavior = single
        view.fontDesign = .default
        view.tintColor = tint
        view.setContentHuggingPriority(.required, for: .vertical)
        context.coordinator.selectionBehavior = single
        if let selection, let parts = DayKey.parts(of: selection) {
            single.setSelected(DateComponents(calendar: Self.calendar, year: parts.year, month: parts.month, day: parts.day), animated: false)
        }
        return view
    }

    func updateUIView(_ view: UICalendarView, context: Context) {
        let coordinator = context.coordinator
        let previous = coordinator.parent.marks
        coordinator.parent = self
        view.tintColor = tint

        // Only days whose mark changed need their decoration redrawn.
        let changedDays = Set(previous.keys).union(marks.keys).filter { previous[$0] != marks[$0] }
        if !changedDays.isEmpty {
            let components = changedDays.compactMap { key in
                DayKey.parts(of: key).map { DateComponents(calendar: Self.calendar, year: $0.year, month: $0.month, day: $0.day) }
            }
            view.reloadDecorations(forDateComponents: components, animated: false)
        }

        if let selection, let parts = DayKey.parts(of: selection) {
            let wanted = DateComponents(calendar: Self.calendar, year: parts.year, month: parts.month, day: parts.day)
            if coordinator.selectionBehavior?.selectedDate != wanted {
                coordinator.selectionBehavior?.setSelected(wanted, animated: false)
            }
        }
    }

    /// The calendar sizes itself to the width it is given.
    func sizeThatFits(_ proposal: ProposedViewSize, uiView: UICalendarView, context: Context) -> CGSize? {
        let width = proposal.width ?? 360
        let fitted = uiView.systemLayoutSizeFitting(
            CGSize(width: width, height: UIView.layoutFittingExpandedSize.height),
            withHorizontalFittingPriority: .required,
            verticalFittingPriority: .fittingSizeLevel
        )
        return CGSize(width: width, height: max(fitted.height, 320))
    }

    final class Coordinator: NSObject, UICalendarViewDelegate, UICalendarSelectionSingleDateDelegate {
        var parent: CalendarMonthView
        var selectionBehavior: UICalendarSelectionSingleDate?

        init(_ parent: CalendarMonthView) { self.parent = parent }

        private func key(for components: DateComponents) -> String? {
            guard let year = components.year, let month = components.month, let day = components.day else { return nil }
            return String(format: "%04d-%02d-%02d", year, month, day)
        }

        func calendarView(_ calendarView: UICalendarView, decorationFor dateComponents: DateComponents) -> UICalendarView.Decoration? {
            guard let key = key(for: dateComponents), let mark = parent.marks[key] else { return nil }
            let color = mark.mood.map { UIColor($0.color) } ?? parent.fallbackDotColor
            return .default(color: color, size: .large)
        }

        func dateSelection(_ selection: UICalendarSelectionSingleDate, didSelectDate dateComponents: DateComponents?) {
            guard let dateComponents, let key = key(for: dateComponents) else { return }
            parent.onSelect(key)
        }
    }
}
