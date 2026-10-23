import SwiftData
import SwiftUI

struct CalendarScreen: View {
    @Environment(AppContainer.self) private var app
    @Environment(\.mnemo) private var theme

    @Query(sort: [SortDescriptor(\Entry.entryDate, order: .reverse), SortDescriptor(\Entry.createdAt, order: .reverse)])
    private var entries: [Entry]

    @State private var selectedDay = DayKey.string(from: Date())
    @State private var path = NavigationPath()

    var body: some View {
        NavigationStack(path: $path) {
            let marks = Self.marks(for: entries)
            let dayEntries = entries.filter { $0.entryDate == selectedDay }
            ScrollView {
                VStack(alignment: .leading, spacing: Metrics.unit * 2) {
                    CalendarMonthView(
                        marks: marks,
                        selection: selectedDay,
                        tint: UIColor(theme.primary),
                        fallbackDotColor: UIColor(theme.accent),
                        onSelect: { selectedDay = $0 }
                    )
                    .mnemoCard(padding: 4)

                    Text(Formatters.longDate(for: selectedDay))
                        .font(theme.typography.sectionTitle)
                        .accessibilityAddTraits(.isHeader)

                    if dayEntries.isEmpty {
                        VStack(alignment: .leading, spacing: Metrics.unit) {
                            Text("No memories on this day.")
                                .font(theme.typography.body())
                                .foregroundStyle(theme.textSecondary)
                            Button { app.session.write(entryDate: selectedDay) } label: {
                                Label("Write about this day", systemImage: "square.and.pencil")
                                    .frame(minHeight: Metrics.minTouchTarget)
                            }
                        }
                    } else {
                        ForEach(dayEntries) { entry in
                            Button { path.append(EntryRoute(id: entry.id)) } label: { EntryCard(entry: entry) }
                                .buttonStyle(.plain)
                        }
                    }
                }
                .padding(.horizontal, Metrics.screenPadding)
                .padding(.vertical, Metrics.unit * 2)
            }
            .mnemoScreen()
            .mnemoTitle("Calendar")
            .navigationDestination(for: EntryRoute.self) { EntryDetailView(entryID: $0.id) }
        }
    }

    /// One mark per day with entries, tinted by the average mood of that day.
    static func marks(for entries: [Entry]) -> [String: DayMark] {
        let byDay = Dictionary(grouping: entries, by: \.entryDate)
        return byDay.mapValues { DayMark(mood: Mood.dayAverage(of: $0.map(\.mood))) }
    }
}
