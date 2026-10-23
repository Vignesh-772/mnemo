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

    private static let lastPage = 3

    private static var defaultTime: Date {
        let t = SettingsStore.defaultReminderTime
        return Calendar.current.date(bySettingHour: t.hour, minute: t.minute, second: 0, of: Date()) ?? Date()
    }

    var body: some View {
        VStack(spacing: 0) {
            HStack {
                Spacer()
                Button("Skip") { finish() }
                    .font(theme.typography.label)
                    .foregroundStyle(theme.textSecondary)
                    .frame(minWidth: Metrics.minTouchTarget, minHeight: Metrics.minTouchTarget)
            }
            .padding(.horizontal, Metrics.screenPadding - 8)

            TabView(selection: $page) {
                OnboardingPage(
                    symbol: "lock.shield",
                    title: "Your memories, only yours.",
                    message: "Everything stays on this phone, encrypted. Nothing is uploaded unless you choose."
                ).tag(0)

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
                    message: "Encrypted Google Drive backup is coming in Settings → Backup."
                ).tag(3)
            }
            .tabViewStyle(.page(indexDisplayMode: .always))
            .indexViewStyle(.page(backgroundDisplayMode: .never))

            buttons
                .padding(.horizontal, Metrics.screenPadding)
                .padding(.bottom, Metrics.unit * 3)
        }
        .mnemoScreen()
    }

    @ViewBuilder
    private var buttons: some View {
        VStack(spacing: Metrics.unit) {
            switch page {
            case 2:
                primaryButton("Turn on reminders") { Task { await turnOnReminders() } }
                Button("Not now") { advance() }
                    .font(theme.typography.body(.body, size: 17, weight: .medium))
                    .frame(maxWidth: .infinity, minHeight: Metrics.minTouchTarget)
            case Self.lastPage:
                primaryButton("Start writing") { finish() }
            default:
                primaryButton("Continue") { advance() }
            }
        }
    }

    private func primaryButton(_ title: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .font(theme.typography.body(.body, size: 17, weight: .semibold))
                .frame(maxWidth: .infinity, minHeight: 52)
        }
        .buttonStyle(.borderedProminent)
        .buttonBorderShape(.roundedRectangle(radius: Metrics.cardRadius))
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
