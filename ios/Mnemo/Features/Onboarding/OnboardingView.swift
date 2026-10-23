import SwiftUI

/// Four pages, each with Skip (spec §4.1). Finishing or skipping both mark
/// onboarding as done; only "Turn on reminders" changes any other setting.
struct OnboardingView: View {
    @Environment(AppContainer.self) private var app
    @Environment(\.mnemo) private var theme
    let onFinish: () -> Void

    @State private var page = 0
    @State private var reminderTime = Self.defaultTime
    @State private var remindersDeniedNote = false
    @State private var showRestore = false

    private static let lastPage = 3

    private static var defaultTime: Date {
        let t = SettingsStore.defaultReminderTime
        return Calendar.current.date(bySettingHour: t.hour, minute: t.minute, second: 0, of: Date()) ?? Date()
    }

    var body: some View {
        VStack(spacing: 0) {
            HStack {
                Spacer()
                Button { finish() } label: {
                    Text("Skip")
                        .font(theme.typography.label)
                        .foregroundStyle(theme.textSecondary)
                        .padding(.horizontal, 8)
                        .minTouchTarget()
                }
            }
            .padding(.horizontal, Metrics.screenPadding - 8)

            TabView(selection: $page) {
                OnboardingPage(
                    symbol: "lock.shield",
                    title: "Your memories, only yours.",
                    message: "Everything stays on this phone, encrypted. Nothing is uploaded unless you choose."
                ) {
                    // For someone coming back to Mnemo on a new phone (spec-pro-backup M6).
                    Button { showRestore = true } label: {
                        Text("Restore from Google Drive")
                            .font(theme.typography.body(.body, size: 17, weight: .medium))
                            .foregroundStyle(theme.primary)
                            .minTouchTarget()
                    }
                }.tag(0)

                OnboardingPage(
                    symbol: "mic.fill",
                    title: "Speak or type.",
                    message: "Talk, and Mnemo writes it down. Keep the recording if you like."
                ).tag(1)

                OnboardingPage(
                    symbol: "bell.badge",
                    title: "A gentle nudge.",
                    message: "Pick a time, and Mnemo will remind you to save a line or two of your day."
                ) {
                    VStack(spacing: 8) {
                        DatePicker("Reminder time", selection: $reminderTime, displayedComponents: .hourAndMinute)
                            .datePickerStyle(.wheel)
                            .labelsHidden()
                            .frame(maxHeight: 140)
                        if remindersDeniedNote {
                            Text("Notifications are off for Mnemo. You can turn them on later in Settings.")
                                .font(theme.typography.footnote)
                                .foregroundStyle(theme.textSecondary)
                                .multilineTextAlignment(.center)
                        }
                    }
                }.tag(2)

                OnboardingPage(
                    symbol: "icloud.and.arrow.up",
                    title: "Keep them safe.",
                    message: "Back up to your own Google Drive, encrypted so only you can open it. You'll find it in Settings → Backup."
                ).tag(3)
            }
            .tabViewStyle(.page(indexDisplayMode: .always))
            .indexViewStyle(.page(backgroundDisplayMode: .never))

            buttons
                .padding(.horizontal, Metrics.screenPadding)
                .padding(.bottom, Metrics.unit * 3)
        }
        .mnemoScreen()
        .sheet(isPresented: $showRestore) {
            RestoreFlowView(source: .drive) { _ in
                showRestore = false
                // A restore sets `restored`; finishing then marks onboarding as done.
                finish()
            }
        }
    }

    @ViewBuilder
    private var buttons: some View {
        VStack(spacing: Metrics.unit) {
            switch page {
            case 2:
                primaryButton("Turn on reminders") { Task { await turnOnReminders() } }
                Button { advance() } label: {
                    Text("Not now")
                        .font(theme.typography.body(.body, size: 17, weight: .medium))
                        .frame(maxWidth: .infinity, minHeight: Metrics.minTouchTarget)
                        .contentShape(Rectangle())
                }
            case Self.lastPage:
                primaryButton("Start writing") { finish() }
            default:
                primaryButton("Continue") { advance() }
            }
        }
    }

    private func primaryButton(_ title: String, action: @escaping () -> Void) -> some View {
        Button(title, action: action)
            .buttonStyle(.mnemoPrimary)
    }

    private func advance() {
        withAnimation { page = min(page + 1, Self.lastPage) }
    }

    private func turnOnReminders() async {
        let granted = await app.reminders.requestAuthorization()
        if granted {
            let parts = Calendar.current.dateComponents([.hour, .minute], from: reminderTime)
            app.settings.reminderTime = TimeOfDay(hour: parts.hour ?? 21, minute: parts.minute ?? 0)
            app.settings.reminderEnabled = true
            app.reminders.replan()
            advance()
        } else {
            remindersDeniedNote = true
        }
    }

    private func finish() {
        app.settings.onboardingCompleted = true
        onFinish()
    }
}

private struct OnboardingPage<Extra: View>: View {
    @Environment(\.mnemo) private var theme
    let symbol: String
    let title: String
    let message: String
    let extra: Extra

    init(symbol: String, title: String, message: String, @ViewBuilder extra: () -> Extra) {
        self.symbol = symbol
        self.title = title
        self.message = message
        self.extra = extra()
    }

    var body: some View {
        VStack(spacing: Metrics.unit * 2) {
            Spacer(minLength: Metrics.unit)
            Image(systemName: symbol)
                .font(.system(size: 64, weight: .light))
                .foregroundStyle(theme.accent)
                .accessibilityHidden(true)
            Text(title)
                .font(theme.typography.display(.title, size: 30, weight: .semibold))
                .multilineTextAlignment(.center)
                .accessibilityAddTraits(.isHeader)
            Text(message)
                .font(theme.typography.body())
                .foregroundStyle(theme.textSecondary)
                .multilineTextAlignment(.center)
            extra
            Spacer(minLength: Metrics.unit * 4)
        }
        .padding(.horizontal, Metrics.screenPadding + Metrics.unit)
        .foregroundStyle(theme.text)
    }
}

extension OnboardingPage where Extra == EmptyView {
    init(symbol: String, title: String, message: String) {
        self.init(symbol: symbol, title: title, message: message) { EmptyView() }
    }
}
