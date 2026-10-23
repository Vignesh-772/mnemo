#if DEBUG
import Foundation

/// Debug menu: "Seed 30 sample entries spread over the last 400 days". The text
/// is invented; it exists to fill the timeline, calendar and search with
/// something to scroll through.
enum DebugSeeder {
    static let entryCount = 30
    static let spanDays = 400

    private static let titles: [String?] = [
        "Morning walk", "Coffee with an old friend", "Rainy afternoon", "Finally finished the book",
        "Slow Sunday", "A small win at work", "Cooked something new", "Called home",
        nil, "Long train ride", nil, "Quiet evening",
    ]
    private static let bodies = [
        "The air was cool and the road was empty. I walked further than I meant to and did not mind.",
        "We talked for two hours and it felt like no time had passed at all.",
        "Rain all afternoon. Tea, a blanket and nothing that had to be done.",
        "Closed the last page and sat there for a minute. Good ending.",
        "Tried a new recipe. Too much salt, but the kitchen smelled wonderful.",
        "Something I had been stuck on finally clicked. Small thing, big relief.",
        "Called home. Mum laughed about the neighbour's goat again.",
        "Watched the light change over the rooftops and wrote nothing down until now.",
    ]
    private static let tagPool = ["family", "friends", "work", "walk", "food", "rain", "reading", "travel", "gratitude"]
    private static let places: [(String, String, Double, Double)] = [
        ("Marina Beach", "Chennai", 13.05, 80.28),
        ("Cubbon Park", "Bengaluru", 12.97, 77.59),
        ("Lodhi Garden", "New Delhi", 28.59, 77.22),
    ]

    @MainActor
    static func seed(into repository: EntryRepository, now: Date = Date(), calendar: Calendar = .current) {
        var rng = SplitMix64(seed: 2026)
        let context = repository.context
        let today = calendar.startOfDay(for: now)

        for index in 0..<entryCount {
            // Evenly spread, with jitter; the first one lands exactly a year ago
            // so the "On this day" card has something to show.
            let daysAgo = index == 0 ? 365 : (index * spanDays) / entryCount + Int(rng.next() % 12)
            guard let day = calendar.date(byAdding: .day, value: -daysAgo, to: today),
                  let created = calendar.date(bySettingHour: 7 + Int(rng.next() % 15), minute: Int(rng.next() % 60), second: 0, of: day)
            else { continue }
            let createdMs = EntryRepository.millis(created)
            let mood: Int? = rng.next() % 5 == 0 ? nil : 1 + Int(rng.next() % 5)
            let tagCount = Int(rng.next() % 3)
            let tags = (0..<tagCount).map { _ in tagPool[Int(rng.next() % UInt64(tagPool.count))] }

            let entry = Entry(
                createdAt: createdMs,
                updatedAt: createdMs,
                entryDate: DayKey.string(from: day, calendar: calendar),
                title: titles[Int(rng.next() % UInt64(titles.count))],
                body: bodies[Int(rng.next() % UInt64(bodies.count))],
                mood: mood,
                tags: Array(Set(tags)).sorted(),
                source: index % 7 == 3 ? .voice : .typed,
                starred: index % 9 == 4
            )
            if index % 3 == 0 {
                let place = places[Int(rng.next() % UInt64(places.count))]
                entry.location = EntryLocation(
                    latitude: place.2, longitude: place.3, accuracyM: 1_000,
                    placeName: place.0, locality: place.1, country: "India"
                )
            }
            context.insert(entry)
        }
        try? context.save()
        repository.onDiaryChanged?()
    }
}
#endif
