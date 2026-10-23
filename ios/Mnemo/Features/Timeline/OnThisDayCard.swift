import SwiftUI

/// The card at the top of the timeline when today's month and day have entries
/// from earlier years (spec §4.2).
struct OnThisDayCard: View {
    @Environment(\.mnemo) private var theme
    @Environment(\.dynamicTypeSize) private var typeSize
    let entries: [Entry]

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Label {
                Text("On this day").font(theme.typography.cardTitle)
            } icon: {
                Image(systemName: "sparkles").foregroundStyle(theme.accent)
            }
            .accessibilityAddTraits(.isHeader)

            ForEach(entries.prefix(2)) { entry in
                // At accessibility sizes the year and the title no longer fit side by side.
                let layout = typeSize.isAccessibilitySize
                    ? AnyLayout(VStackLayout(alignment: .leading, spacing: 2))
                    : AnyLayout(HStackLayout(alignment: .firstTextBaseline, spacing: 8))
                layout {
                    Text(Self.yearsAgo(entry.entryDate))
                        .font(theme.typography.caption)
                        .foregroundStyle(theme.accent)
                    Text(entry.headline.isEmpty ? "Voice note" : entry.headline)
                        .font(theme.typography.body(.subheadline, size: 15))
                        .foregroundStyle(theme.text)
                        .lineLimit(typeSize.isAccessibilitySize ? 3 : 1)
                }
            }
            if entries.count > 2 {
                Text("and \(entries.count - 2) more")
                    .font(theme.typography.caption)
                    .foregroundStyle(theme.textSecondary)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .mnemoCard()
        .accessibilityElement(children: .combine)
        .accessibilityHint("Opens the memories from this day")
    }

    static func yearsAgo(_ entryDate: String, now: Date = Date(), calendar: Calendar = .current) -> String {
        guard let then = DayKey.parts(of: entryDate)?.year,
              let this = DayKey.parts(of: DayKey.string(from: now, calendar: calendar))?.year
        else { return "" }
        let years = this - then
        return years == 1 ? "1 year ago" : "\(years) years ago"
    }
}

struct OnThisDayScreen: View {
    @Environment(AppContainer.self) private var app
    @Environment(\.mnemo) private var theme
    let entries: [Entry]

    var body: some View {
        List {
            ForEach(entries) { entry in
                NavigationLink(value: EntryRoute(id: entry.id)) {
                    VStack(alignment: .leading, spacing: 8) {
                        Text(OnThisDayCard.yearsAgo(entry.entryDate))
                            .font(theme.typography.caption)
                            .foregroundStyle(theme.accent)
                        EntryCard(entry: entry)
                    }
                }
                .listRowSeparator(.hidden)
                .listRowBackground(Color.clear)
            }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
        .mnemoScreen()
        .mnemoTitle("On this day")
    }
}
