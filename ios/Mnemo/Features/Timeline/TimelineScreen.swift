import SwiftData
import SwiftUI

struct EntryRoute: Hashable {
    let id: String
}

struct OnThisDayRoute: Hashable {}

/// One day of entries on the timeline.
struct DayGroup: Identifiable {
    let day: String
    let entries: [Entry]
    var id: String { day }
}

extension Array where Element == Entry {
    /// Groups entries (already newest first) by `entryDate`, keeping their order.
    func groupedByDay() -> [DayGroup] {
        var groups: [DayGroup] = []
        var current: (day: String, items: [Entry])?
        for entry in self {
            if current?.day == entry.entryDate {
                current?.items.append(entry)
            } else {
                if let current { groups.append(DayGroup(day: current.day, entries: current.items)) }
                current = (entry.entryDate, [entry])
            }
        }
        if let current { groups.append(DayGroup(day: current.day, entries: current.items)) }
        return groups
    }
}

struct TimelineScreen: View {
    @Environment(AppContainer.self) private var app
    @Environment(\.mnemo) private var theme

    @Query(sort: [SortDescriptor(\Entry.entryDate, order: .reverse), SortDescriptor(\Entry.createdAt, order: .reverse)])
    private var entries: [Entry]

    @State private var path = NavigationPath()
    @State private var pendingDeletionID: String?
    @State private var showCoachMark = false

    var body: some View {
        NavigationStack(path: $path) {
            Group {
                if entries.isEmpty {
                    emptyState
                } else {
                    timeline
                }
            }
            .mnemoScreen(wallpaper: true)
            .mnemoTitle("Timeline")
            .toolbar {
                ToolbarItemGroup(placement: .topBarTrailing) {
                    Button { app.session.write(startWithVoice: true) } label: {
                        Label("Speak", systemImage: "mic.fill").labelStyle(.iconOnly).minTouchTarget()
                    }
                    .popover(isPresented: $showCoachMark, arrowEdge: .top) { coachMark }

                    Button { app.session.write() } label: {
                        Label("Write", systemImage: "square.and.pencil").labelStyle(.iconOnly).minTouchTarget()
                    }
                }
            }
            .navigationDestination(for: EntryRoute.self) { EntryDetailView(entryID: $0.id) }
            .navigationDestination(for: OnThisDayRoute.self) { _ in OnThisDayScreen(entries: onThisDayEntries) }
            .confirmationDialog(
                "Delete this memory?",
                isPresented: Binding(get: { pendingDeletionID != nil }, set: { if !$0 { pendingDeletionID = nil } }),
                titleVisibility: .visible
            ) {
                Button("Delete", role: .destructive) {
                    if let id = pendingDeletionID { app.repository.delete(id: id) }
                    pendingDeletionID = nil
                }
                Button("Cancel", role: .cancel) { pendingDeletionID = nil }
            } message: {
                Text("Its voice recordings are deleted too. This can't be undone.")
            }
        }
        .task { await maybeShowCoachMark() }
        .onChange(of: app.settings.onboardingCompleted) { Task { await maybeShowCoachMark() } }
    }

    // MARK: Content

    private var onThisDayEntries: [Entry] {
        OnThisDay.matches(on: Date(), in: entries, entryDate: \.entryDate)
    }

    private var timeline: some View {
        let groups = entries.groupedByDay()
        let onThisDay = onThisDayEntries
        // Native ad cards (M5.6): only when AdsPolicy allows, and only as many as were loaded.
        let ads = app.ads.shouldShowAds ? app.ads.nativeAds : []
        let interval = app.config.config.adsFeedInterval
        let indexByID = ads.isEmpty ? [:] : Dictionary(uniqueKeysWithValues: entries.enumerated().map { ($1.id, $0) })
        return List {
            if !onThisDay.isEmpty {
                Section {
                    Button { path.append(OnThisDayRoute()) } label: {
                        OnThisDayCard(entries: onThisDay)
                    }
                    .buttonStyle(.plain)
                    .listRowSeparator(.hidden)
                    .listRowBackground(Color.clear)
                    .listRowInsets(EdgeInsets(top: 8, leading: Metrics.screenPadding, bottom: 8, trailing: Metrics.screenPadding))
                }
            }
            ForEach(groups) { group in
                Section {
                    ForEach(group.entries) { entry in
                        Button { path.append(EntryRoute(id: entry.id)) } label: {
                            EntryCard(entry: entry)
                        }
                        .buttonStyle(.plain)
                        .listRowSeparator(.hidden)
                        .listRowBackground(Color.clear)
                        .listRowInsets(EdgeInsets(top: 4, leading: Metrics.screenPadding, bottom: 4, trailing: Metrics.screenPadding))
                        .swipeActions(edge: .trailing, allowsFullSwipe: false) {
                            // The app-wide tint would otherwise turn "destructive" brown.
                            Button(role: .destructive) { pendingDeletionID = entry.id } label: {
                                Label("Delete", systemImage: "trash")
                            }
                            .tint(.red)
                            starButton(for: entry)
                        }
                        .swipeActions(edge: .leading) { starButton(for: entry) }
                        .contextMenu {
                            starButton(for: entry)
                            Button(role: .destructive) { pendingDeletionID = entry.id } label: {
                                Label("Delete", systemImage: "trash")
                            }
                        }

                        if let index = indexByID[entry.id],
                           let ordinal = AdFeed.adOrdinal(afterEntryAt: index, entryCount: entries.count, interval: interval),
                           ordinal < ads.count {
                            NativeAdRow(ad: ads[ordinal])
                        }
                    }
                } header: {
                    Text(Formatters.dayHeading(for: group.day))
                        .font(theme.typography.sectionTitle)
                        .foregroundStyle(theme.text)
                        .textCase(nil)
                        .padding(.horizontal, theme.wallpaper == nil ? 0 : 10)
                        .padding(.vertical, theme.wallpaper == nil ? 0 : 3)
                        // Over a wallpaper the heading sits on a card-coloured pill, so it
                        // reads on any picture.
                        .background(theme.wallpaper == nil ? Color.clear : theme.surface.opacity(0.92), in: Capsule())
                        .accessibilityAddTraits(.isHeader)
                }
            }
        }
        .listStyle(.plain)
        .scrollContentBackground(.hidden)
    }

    private func starButton(for entry: Entry) -> some View {
        Button { app.repository.setStarred(!entry.starred, for: entry) } label: {
            Label(entry.starred ? "Unstar" : "Star", systemImage: entry.starred ? "star.slash" : "star")
        }
        .tint(theme.accent)
    }

    private var emptyState: some View {
        VStack(spacing: Metrics.unit * 2) {
            Image(systemName: "square.and.pencil")
                .font(.system(size: 52, weight: .light))
                .foregroundStyle(theme.accent)
                .accessibilityHidden(true)
            Text("Write your first memory")
                .font(theme.typography.display(.title2, size: 24, weight: .semibold))
                .accessibilityAddTraits(.isHeader)
            Text("A line or two is enough. Type it, or just say it.")
                .font(theme.typography.body())
                .foregroundStyle(theme.textSecondary)
                .multilineTextAlignment(.center)
            Button("Start writing") { app.session.write() }
                .buttonStyle(.mnemoPrimaryCompact)
        }
        .padding(Metrics.screenPadding)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    // MARK: Coach mark

    private var coachMark: some View {
        Text("Tap to speak your first memory")
            .font(theme.typography.label)
            .padding(Metrics.unit * 2)
            .presentationCompactAdaptation(.popover)
    }

    /// Shown once, right after onboarding is finished or skipped.
    private func maybeShowCoachMark() async {
        guard app.settings.onboardingCompleted, !app.settings.coachMarkShown, !showCoachMark else { return }
        try? await Task.sleep(for: .milliseconds(700))
        guard !app.settings.coachMarkShown else { return }
        // Marked as shown the moment it appears, so quitting while it is up
        // does not bring it back on the next launch.
        app.settings.coachMarkShown = true
        showCoachMark = true
    }
}
