import UserNotifications
import XCTest
@testable import Mnemo

final class ReminderPlannerTests: XCTestCase {
    private let calendar = TestCalendar.india
    private let nine = TimeOfDay(hour: 9, minute: 0)

    private func inputs(
        now: Date, enabled: Bool = true, time: TimeOfDay = TimeOfDay(hour: 21, minute: 0),
        onThisDay: Bool = true, counts: [String: Int] = [:], messages: [String] = [], calendar: Calendar? = nil
    ) -> ReminderInputs {
        ReminderInputs(
            now: now, calendar: calendar ?? self.calendar, reminderEnabled: enabled, reminderTime: time,
            onThisDayEnabled: onThisDay, entryCountByDay: counts, messages: messages
        )
    }

    // MARK: Daily reminder

    func testDailyReminderIsPlannedForEachOfTheNextSevenDaysAtTheReminderTime() {
        let plan = ReminderPlanner.dailyReminders(inputs(now: TestCalendar.date(2026, 10, 24, 8)))
        XCTAssertEqual(plan.count, 7, "Seven days are planned ahead")
        XCTAssertEqual(plan.first?.id, "reminder-2026-10-24", "Ids are reminder-yyyy-MM-dd")
        XCTAssertEqual(plan.last?.id, "reminder-2026-10-30", "The last planned day is six days after today")
        for item in plan {
            let c = calendar.dateComponents([.hour, .minute], from: item.fireDate)
            XCTAssertEqual(c.hour, 21, "\(item.id) must fire at the reminder hour")
            XCTAssertEqual(c.minute, 0, "\(item.id) must fire at the reminder minute")
        }
    }

    func testDailyReminderSkipsTodayWhenItsTimeHasPassed() {
        let plan = ReminderPlanner.dailyReminders(inputs(now: TestCalendar.date(2026, 10, 24, 22)))
        XCTAssertEqual(plan.first?.id, "reminder-2026-10-25", "21:00 has gone by, so today is skipped")
        XCTAssertEqual(plan.count, 6, "Only the six remaining days are planned")
    }

    func testDailyReminderSkipsADayThatAlreadyHasAnEntry() {
        let plan = ReminderPlanner.dailyReminders(inputs(
            now: TestCalendar.date(2026, 10, 24, 8), counts: ["2026-10-24": 1, "2026-10-26": 2]
        ))
        let ids = plan.map(\.id)
        XCTAssertFalse(ids.contains("reminder-2026-10-24"), "Today has an entry, so no reminder")
        XCTAssertFalse(ids.contains("reminder-2026-10-26"), "Any day with an entry is skipped")
        XCTAssertTrue(ids.contains("reminder-2026-10-25"), "Days without entries keep their reminder")
    }

    func testDailyReminderIsNotPlannedWhenTheSettingIsOff() {
        let plan = ReminderPlanner.dailyReminders(inputs(now: TestCalendar.date(2026, 10, 24, 8), enabled: false))
        XCTAssertTrue(plan.isEmpty, "reminder_enabled = false means no daily reminders")
    }

    func testDailyReminderUsesTheChosenTime() {
        let plan = ReminderPlanner.dailyReminders(inputs(now: TestCalendar.date(2026, 10, 24, 6), time: TimeOfDay(hour: 7, minute: 30)))
        let c = calendar.dateComponents([.hour, .minute], from: plan[0].fireDate)
        XCTAssertEqual(c.hour, 7, "reminder_time hour")
        XCTAssertEqual(c.minute, 30, "reminder_time minute")
    }

    func testDailyReminderTextComesFromTheConfiguredMessages() {
        let messages = ["Alpha", "Beta", "Gamma"]
        let plan = ReminderPlanner.dailyReminders(inputs(now: TestCalendar.date(2026, 10, 24, 8), messages: messages))
        for item in plan {
            XCTAssertTrue(messages.contains(item.body), "\(item.id) body '\(item.body)' must be one of reminder_messages")
        }
    }

    func testDailyReminderFallsBackToTheBuiltInMessagesWhenNoneAreConfigured() {
        for empty in [[String](), ["", "   "]] {
            let plan = ReminderPlanner.dailyReminders(inputs(now: TestCalendar.date(2026, 10, 24, 8), messages: empty))
            for item in plan {
                XCTAssertTrue(ReminderPlanner.fallbackMessages.contains(item.body), "An empty list must use the built-in messages")
            }
        }
    }

    func testDailyReminderTextIsStableWhenPlannedAgainForTheSameDay() {
        let messages = ["Alpha", "Beta", "Gamma", "Delta"]
        let a = ReminderPlanner.dailyReminders(inputs(now: TestCalendar.date(2026, 10, 24, 8), messages: messages))
        let b = ReminderPlanner.dailyReminders(inputs(now: TestCalendar.date(2026, 10, 24, 20), messages: messages))
        XCTAssertEqual(a.map(\.body), b.map(\.body), "Re-planning on every foreground must not reshuffle the text")
    }

    func testDailyReminderKeepsItsLocalTimeAcrossADaylightSavingChange() {
        // New York springs forward on 8 March 2026; 21:00 local must stay 21:00.
        let ny = TestCalendar.newYork
        let plan = ReminderPlanner.dailyReminders(inputs(now: TestCalendar.date(2026, 3, 6, 8, in: ny), calendar: ny))
        XCTAssertEqual(plan.count, 7)
        for item in plan {
            XCTAssertEqual(ny.component(.hour, from: item.fireDate), 21, "\(item.id) must stay at 21:00 local across DST")
        }
    }

    // MARK: On this day

    func testOnThisDayIsPlannedAtNineOnDaysWithMemoriesFromEarlierYears() {
        let plan = ReminderPlanner.onThisDayNotifications(inputs(
            now: TestCalendar.date(2026, 10, 24, 8), counts: ["2025-10-26": 1, "2024-10-26": 1]
        ))
        XCTAssertEqual(plan.map(\.id), ["onthisday-2026-10-26"], "Only the day with matches is planned")
        let c = calendar.dateComponents([.hour, .minute], from: plan[0].fireDate)
        XCTAssertEqual(c.hour, 9, "On this day fires at 09:00")
        XCTAssertEqual(c.minute, 0)
        XCTAssertTrue(plan[0].body.contains("2 memories"), "The text counts the memories without quoting any of them")
    }

    func testOnThisDayTextNeverContainsDiaryContent() {
        let plan = ReminderPlanner.onThisDayNotifications(inputs(
            now: TestCalendar.date(2026, 10, 24, 8), counts: ["2025-10-26": 1]
        ))
        XCTAssertEqual(plan.first?.body, "You have a memory from this day. Take a look.", "A lock screen must never show diary text")
    }

    func testOnThisDayIgnoresEntriesFromTheSameYear() {
        let plan = ReminderPlanner.onThisDayNotifications(inputs(
            now: TestCalendar.date(2026, 10, 24, 8), counts: ["2026-10-26": 1]
        ))
        XCTAssertTrue(plan.isEmpty, "An entry from this year is not 'on this day'")
    }

    func testOnThisDayIsNotPlannedWhenTheSettingIsOff() {
        let plan = ReminderPlanner.onThisDayNotifications(inputs(
            now: TestCalendar.date(2026, 10, 24, 8), onThisDay: false, counts: ["2025-10-26": 1]
        ))
        XCTAssertTrue(plan.isEmpty, "on_this_day_enabled = false means no notifications")
    }

    func testOnThisDaySkipsTodayOnceNineHasPassed() {
        let plan = ReminderPlanner.onThisDayNotifications(inputs(
            now: TestCalendar.date(2026, 10, 24, 10), counts: ["2025-10-24": 1]
        ))
        XCTAssertTrue(plan.isEmpty, "09:00 has gone by today, so there is nothing to schedule")
    }

    func testOnThisDayStaysInsideTheSevenDayHorizon() {
        let plan = ReminderPlanner.onThisDayNotifications(inputs(
            now: TestCalendar.date(2026, 10, 24, 8), counts: ["2025-11-10": 1]
        ))
        XCTAssertTrue(plan.isEmpty, "Planning looks seven days ahead, no further")
    }

    func testTheCombinedPlanHoldsBothKindsWithinTheSystemLimit() {
        var counts: [String: Int] = [:]
        for day in 24...30 { counts["2025-10-\(day)"] = 1 }
        let plan = ReminderPlanner.plan(inputs(now: TestCalendar.date(2026, 10, 24, 6), counts: counts))
        XCTAssertEqual(plan.count, 14, "Seven reminders plus seven On this day")
        XCTAssertLessThan(plan.count, 64, "iOS keeps at most 64 pending notifications")
    }
}

final class OnThisDayRuleTests: XCTestCase {
    func testOnThisDayMatchesTheSameMonthAndDayFromEarlierYearsOnly() {
        let days = ["2025-10-24", "2024-10-24", "2026-10-24", "2025-10-23", "2025-11-24", "2027-10-24"]
        let matches = OnThisDay.matches(onDay: "2026-10-24", in: days, entryDate: { $0 })
        XCTAssertEqual(Set(matches), ["2025-10-24", "2024-10-24"], "Same month and day, earlier years; not this year, a later year or another day")
    }

    func testOnThisDayUsesTheLocalDayOfTheGivenDate() {
        let date = TestCalendar.date(2026, 10, 24, 23, 30)
        let matches = OnThisDay.matches(on: date, in: ["2025-10-24"], entryDate: { $0 }, calendar: TestCalendar.india)
        XCTAssertEqual(matches, ["2025-10-24"], "11:30 pm is still the 24th locally")
    }

    func testOnThisDayCountsEveryEntryOnAMatchingDay() {
        let count = OnThisDay.count(onDay: "2026-10-24", entryCountByDay: ["2025-10-24": 3, "2024-10-24": 1, "2025-10-25": 9])
        XCTAssertEqual(count, 4, "Entries on matching days are summed")
    }

    func testOnThisDayIgnoresMalformedDates() {
        XCTAssertTrue(OnThisDay.matches(onDay: "nonsense", in: ["2025-10-24"], entryDate: { $0 }).isEmpty, "A bad key matches nothing")
        XCTAssertTrue(OnThisDay.matches(onDay: "2026-10-24", in: ["oops"], entryDate: { $0 }).isEmpty, "A bad entry date matches nothing")
    }
}

/// The service that applies the planner's output to the notification center.
@MainActor
final class ReminderServiceTests: XCTestCase {
    private var fixture: DiaryFixture!
    private let now = TestCalendar.date(2026, 10, 24, 8)

    override func setUp() async throws {
        fixture = try DiaryFixture(now: { TestCalendar.date(2026, 10, 24, 8) })
    }

    override func tearDown() async throws {
        fixture.cleanUp()
    }

    private func makeService(scheduler: FakeScheduler, reminders: Bool = true, soundID: @escaping () -> String = { "chime" }) -> ReminderService {
        let (settings, _) = makeSettings()
        settings.reminderEnabled = reminders
        let config = ConfigStore(firebase: NoopFirebaseServices(), settings: settings)
        return ReminderService(
            scheduler: scheduler, settings: settings, configStore: config, repository: fixture.repository,
            now: { [now] in now }, calendar: { TestCalendar.india }, soundID: soundID
        )
    }

    private func waitForPlanning(_ scheduler: FakeScheduler, until condition: @escaping () -> Bool) async {
        for _ in 0..<100 where !condition() { try? await Task.sleep(for: .milliseconds(20)) }
    }

    func testReplanningHoldsSevenDailyRemindersAndLeavesOtherNotificationsAlone() async {
        let scheduler = FakeScheduler()
        scheduler.foreign = ["someone-elses-notification"]
        let service = makeService(scheduler: scheduler)
        service.replan()
        await waitForPlanning(scheduler) { scheduler.held.keys.filter { $0.hasPrefix("reminder-") }.count == 7 }
        XCTAssertEqual(scheduler.held.keys.filter { $0.hasPrefix("reminder-") }.count, 7, "Seven reminders are scheduled")
        XCTAssertTrue(scheduler.foreign.contains("someone-elses-notification"), "Only reminder- and onthisday- ids belong to Mnemo")
    }

    func testEveryPlannedNotificationCarriesTheChosenSoundFile() async {
        let scheduler = FakeScheduler()
        let service = makeService(scheduler: scheduler, soundID: { "marimba" })
        service.replan()
        await waitForPlanning(scheduler) { scheduler.held.count == 7 }
        XCTAssertEqual(Set(scheduler.soundFiles.values), ["marimba.caf"], "The bundled .caf for the effective sound")
    }

    func testReplanningReplacesStaleReminders() async {
        let scheduler = FakeScheduler()
        scheduler.hold(PlannedNotification(id: "reminder-2020-01-01", kind: .dailyReminder, day: "2020-01-01", fireDate: now, title: "", body: ""))
        let service = makeService(scheduler: scheduler)
        service.replan()
        await waitForPlanning(scheduler) { scheduler.held["reminder-2026-10-24"] != nil }
        XCTAssertNil(scheduler.held["reminder-2020-01-01"], "A reminder for a day that is long gone must be removed")
    }

    func testSavingAnEntryForTodayRemovesTodaysReminder() async throws {
        let scheduler = FakeScheduler()
        let service = makeService(scheduler: scheduler)
        service.replan()
        await waitForPlanning(scheduler) { scheduler.held["reminder-2026-10-24"] != nil }
        XCTAssertNotNil(scheduler.held["reminder-2026-10-24"], "Precondition: today's reminder is pending")

        var draft = EntryDraft(entryDate: "2026-10-24")
        draft.body = "Wrote something"
        try fixture.repository.save(draft)
        service.entrySaved(entryDate: "2026-10-24")

        XCTAssertTrue(scheduler.removedIdentifiers.contains("reminder-2026-10-24"), "Today's reminder is removed straight away")
        await waitForPlanning(scheduler) { scheduler.held["reminder-2026-10-25"] != nil }
        XCTAssertNil(scheduler.held["reminder-2026-10-24"], "And it stays gone after the re-plan")
        XCTAssertNotNil(scheduler.held["reminder-2026-10-25"], "Tomorrow's reminder is untouched")
    }

    func testNothingIsScheduledWhenNotificationsAreDenied() async {
        let scheduler = FakeScheduler()
        scheduler.status = .denied
        let service = makeService(scheduler: scheduler)
        service.replan()
        try? await Task.sleep(for: .milliseconds(200))
        XCTAssertTrue(scheduler.held.isEmpty, "A denied permission means nothing is queued")
    }
}
