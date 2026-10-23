import GoogleSignIn
import StoreKit
import SwiftData
import SwiftUI

enum AppTab: Hashable {
    case timeline, calendar, search, settings
}

/// The root of the app: onboarding or the four tabs, with the editor, the Pro
/// prompt, the update screens and the lock cover layered over them.
struct RootView: View {
    let container: AppContainer

    @Environment(\.colorScheme) private var systemScheme
    @Environment(\.requestReview) private var requestReview
    @Environment(\.scenePhase) private var scenePhase
    @State private var showOnboarding: Bool
    @State private var tab = AppTab.timeline

    init(container: AppContainer) {
        self.container = container
        // Decided once, up front, so the first frame is already the right screen.
        _showOnboarding = State(initialValue: OnboardingDecider.shouldShow(
            completed: container.settings.onboardingCompleted,
            entryCount: container.repository.entryCount,
            restored: container.settings.restored
        ))
    }

    var body: some View {
        @Bindable var session = container.session
        let settings = container.settings
        let scheme = settings.appearance.colorScheme ?? systemScheme
        let theme = container.themes.resolved(for: scheme)

        ZStack {
            if showOnboarding || session.forceOnboarding {
                OnboardingView {
                    showOnboarding = false
                    session.forceOnboarding = false
                }
                .transition(.opacity)
            } else {
                MainTabs(tab: $tab)
                    .transition(.opacity)
                    // Behind the update or lock screen, VoiceOver must not reach the diary.
                    .accessibilityHidden(container.updates.decision == .force || container.lock.isLocked)
            }

            if container.updates.decision == .force {
                ForcedUpdateView().transition(.opacity)
            }
            // Covers the very first frame of a cold start; the window-level cover
            // takes over from there and also covers sheets.
            if container.lock.isLocked {
                LockView()
            }
        }
        .animation(.default, value: showOnboarding)
        .environment(container)
        .environment(\.mnemo, theme)
        .tint(theme.primary)
        .preferredColorScheme(settings.appearance.colorScheme)
        .modelContainer(container.modelContainer)
        .fullScreenCover(item: $session.editorRequest) { request in
            EditorScreen(kind: request.kind, repository: container.repository)
                .environment(container)
                .environment(\.mnemo, theme)
                .tint(theme.primary)
        }
        .sheet(item: $session.proPrompt) { _ in
            ProUnlockView()
                .environment(container)
                .environment(\.mnemo, theme)
                .tint(theme.primary)
        }
        .alert("A new version of Mnemo is available", isPresented: Binding(
            get: { container.updates.shouldShowSoftPrompt && !container.lock.isLocked },
            set: { _ in }
        )) {
            Button("Update") {
                container.updates.softPromptOpenedStore()
                UIApplication.shared.open(container.updates.storeURL)
            }
            Button("Later", role: .cancel) { container.updates.snoozeSoftPrompt() }
        } message: {
            Text(container.updates.message)
        }
        .onChange(of: container.updates.decision) { _, decision in
            // A keyboard left up would sit on top of the forced-update screen.
            if decision == .force {
                UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
            }
        }
        .task(id: showOnboarding || session.forceOnboarding) { startAdsIfAllowed() }
        .onChange(of: container.config.config) { startAdsIfAllowed() }
        .onChange(of: container.entitlements.isPro) { startAdsIfAllowed() }
        .onChange(of: scenePhase) { _, phase in if phase == .active { startAdsIfAllowed() } }
        .onOpenURL { _ = GIDSignIn.sharedInstance.handle($0) }
        .onChange(of: container.review.requestToken) { requestReview() }
        .onChange(of: NotificationRouter.shared.pendingAction) { _, action in handle(action) }
        .task { handle(NotificationRouter.shared.pendingAction) }
    }

    /// Ads and the consent flow start only after the onboarding gate, never during it.
    private func startAdsIfAllowed() {
        guard !showOnboarding, !container.session.forceOnboarding else { return }
        container.ads.start()
    }

    /// A tapped notification: a reminder opens a new entry, "On this day" the timeline.
    private func handle(_ action: NotificationRouter.Action?) {
        guard let action else { return }
        NotificationRouter.shared.pendingAction = nil
        guard !showOnboarding, !container.lock.isLocked else { return }
        switch action {
        case .writeEntry:
            tab = .timeline
            container.session.write()
        case .showTimeline:
            tab = .timeline
        }
    }
}

private struct MainTabs: View {
    @Binding var tab: AppTab
    @Environment(\.mnemo) private var theme

    var body: some View {
        TabView(selection: $tab) {
            TimelineScreen()
                .tabItem { Label("Timeline", systemImage: "book") }
                .tag(AppTab.timeline)
            CalendarScreen()
                .tabItem { Label("Calendar", systemImage: "calendar") }
                .tag(AppTab.calendar)
            SearchScreen()
                .tabItem { Label("Search", systemImage: "magnifyingglass") }
                .tag(AppTab.search)
            SettingsScreen()
                .tabItem { Label("Settings", systemImage: "gearshape") }
                .tag(AppTab.settings)
        }
        .toolbarBackground(theme.surface, for: .tabBar)
        .toolbarBackground(.visible, for: .tabBar)
    }
}
