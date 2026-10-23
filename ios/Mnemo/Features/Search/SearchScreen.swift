import SwiftData
import SwiftUI

/// Full-text search over title, body, tags and place, with filters for mood,
/// audio and stars (spec §4.7). iOS loads the entries and filters them in memory.
struct EntrySearch: Equatable {
    var text = ""
    var mood: Mood?
    var onlyAudio = false
    var onlyStarred = false

    var isActive: Bool {
        !text.trimmingCharacters(in: .whitespaces).isEmpty || mood != nil || onlyAudio || onlyStarred
    }

    /// Every word typed must appear somewhere in the entry; case and accents are
    /// ignored by `localizedStandardContains`.
    func matches(searchableText: String, mood entryMood: Int?, hasAudio: Bool, starred: Bool) -> Bool {
        if let mood, entryMood != mood.rawValue { return false }
        if onlyAudio, !hasAudio { return false }
        if onlyStarred, !starred { return false }
        let words = text.split(whereSeparator: \.isWhitespace)
        return words.allSatisfy { searchableText.localizedStandardContains($0) }
    }

    @MainActor
    func matches(_ entry: Entry) -> Bool {
        matches(searchableText: entry.searchableText, mood: entry.mood, hasAudio: entry.hasAudio, starred: entry.starred)
    }
}

struct SearchScreen: View {
    @Environment(\.mnemo) private var theme

    @Query(sort: [SortDescriptor(\Entry.entryDate, order: .reverse), SortDescriptor(\Entry.createdAt, order: .reverse)])
    private var entries: [Entry]

    @State private var search = EntrySearch()
    @State private var path = NavigationPath()

    var body: some View {
        NavigationStack(path: $path) {
            let results = search.isActive ? entries.filter { search.matches($0) } : []
            List {
                Section { filters.listRowStyle() }
                if !search.isActive {
                    Text("Search your memories by words, tags or places.")
                        .font(theme.typography.body())
                        .foregroundStyle(theme.textSecondary)
                        .listRowSeparator(.hidden)
                        .listRowBackground(Color.clear)
                        .listRowInsets(EdgeInsets(top: 24, leading: Metrics.screenPadding, bottom: 0, trailing: Metrics.screenPadding))
                } else if results.isEmpty {
                    Text("No matching memories.")
                        .font(theme.typography.body())
                        .foregroundStyle(theme.textSecondary)
                        .listRowSeparator(.hidden)
                        .listRowBackground(Color.clear)
                        .listRowInsets(EdgeInsets(top: 24, leading: Metrics.screenPadding, bottom: 0, trailing: Metrics.screenPadding))
                } else {
                    ForEach(results) { entry in
                        VStack(alignment: .leading, spacing: 4) {
                            Text(Formatters.dayHeading(for: entry.entryDate))
                                .font(theme.typography.caption)
                                .foregroundStyle(theme.textSecondary)
                                .padding(.leading, 4)
                            Button { path.append(EntryRoute(id: entry.id)) } label: { EntryCard(entry: entry) }
                                .buttonStyle(.plain)
                        }
                        .listRowSeparator(.hidden)
                        .listRowBackground(Color.clear)
                        .listRowInsets(EdgeInsets(top: 4, leading: Metrics.screenPadding, bottom: 4, trailing: Metrics.screenPadding))
                    }
                }
            }
            .listStyle(.plain)
            .scrollContentBackground(.hidden)
            .mnemoScreen()
            .mnemoTitle("Search")
            .searchable(text: $search.text, placement: .navigationBarDrawer(displayMode: .always), prompt: "Search memories")
            .navigationDestination(for: EntryRoute.self) { EntryDetailView(entryID: $0.id) }
        }
    }

    private var filters: some View {
        HStack(spacing: 8) {
            Menu {
                Button("Any mood") { search.mood = nil }
                ForEach(Mood.displayOrder) { mood in
                    Button { search.mood = mood } label: { Text("\(mood.emoji)  \(mood.word.capitalized)") }
                }
            } label: {
                ChipLabel(
                    title: search.mood.map { "\($0.emoji) \($0.word.capitalized)" } ?? "Mood",
                    systemImage: search.mood == nil ? "face.smiling" : nil,
                    isProminent: search.mood != nil
                )
            }
            .accessibilityLabel(search.mood.map { "Mood filter: \($0.word)" } ?? "Filter by mood")

            Toggle(isOn: $search.onlyAudio) { ChipLabel(title: "Has audio", systemImage: "mic.fill", isProminent: search.onlyAudio) }
                .toggleStyle(.button).buttonStyle(.plain)
            Toggle(isOn: $search.onlyStarred) { ChipLabel(title: "Starred", systemImage: "star.fill", isProminent: search.onlyStarred) }
                .toggleStyle(.button).buttonStyle(.plain)
            Spacer(minLength: 0)
        }
    }
}

private extension View {
    func listRowStyle() -> some View {
        self
            .listRowSeparator(.hidden)
            .listRowBackground(Color.clear)
            .listRowInsets(EdgeInsets(top: 4, leading: Metrics.screenPadding, bottom: 4, trailing: Metrics.screenPadding))
    }
}
