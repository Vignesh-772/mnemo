import AVFoundation
import StoreKit
import SwiftUI

/// What a locked item is: the thing being previewed.
enum ProSubject: Identifiable, Equatable {
    case theme(Theme)
    case font(String)
    case wallpaper(String)
    case sound(String)

    var id: String {
        switch self {
        case .theme(let theme): "theme-\(theme.id)"
        case .font(let id): "font-\(id)"
        case .wallpaper(let id): "wallpaper-\(id)"
        case .sound(let id): "sound-\(id)"
        }
    }
}

/// Tapping a locked item opens this: the item applied to a sample entry, live, then
/// "Unlock with Pro" (spec-pro-backup M5.2). An exclusive theme offers its own price
/// instead. While a Pro day can be earned, "Try for 24 h" unlocks it with all of Pro for
/// a day; with the paywall off that is the only button, since nothing is on sale.
struct ProPreviewSheet: View {
    let subject: ProSubject

    @Environment(AppContainer.self) private var app
    @Environment(\.mnemo) private var current
    @Environment(\.colorScheme) private var systemScheme
    @Environment(\.dismiss) private var dismiss

    @State private var showUnlock = false
    @State private var working = false
    @State private var note: String?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: Metrics.unit * 2) {
                    switch subject {
                    case .sound(let id): SoundSample(soundID: id)
                    default: sampleEntries
                    }
                }
                .padding(.horizontal, Metrics.screenPadding)
                .padding(.vertical, Metrics.unit * 2)
            }
            .background { background }
            .safeAreaInset(edge: .bottom) { actions }
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .principal) {
                    Text(title).font(current.typography.screenTitle).foregroundStyle(current.text)
                        .accessibilityAddTraits(.isHeader)
                }
                ToolbarItem(placement: .topBarTrailing) { Button("Close") { dismiss() } }
            }
        }
        .proUnlockSheet(isPresented: $showUnlock)
        .presentationDetents([.large])
    }

    // MARK: What is shown

    private var title: String {
        switch subject {
        case .theme(let theme): theme.name
        case .font(let id): FontCatalog.displayName(for: id)
        case .wallpaper(let id): id == WallpaperPolicy.custom ? "My photo" : id.replacingOccurrences(of: "-", with: " ").capitalized
        case .sound(let id): id.capitalized
        }
    }

    private var scheme: ColorScheme { app.settings.appearance.colorScheme ?? systemScheme }

    /// The app's theme with just the previewed item swapped in.
    private var preview: MnemoTheme {
        let base = app.themes.current
        switch subject {
        case .theme(let theme):
            return MnemoTheme(theme: theme, scheme: scheme, fontID: app.themes.effectiveFontID, wallpaper: theme.wallpaper.map { .bundled($0) })
        case .font(let id):
            return MnemoTheme(theme: base, scheme: scheme, fontID: id, wallpaper: app.themes.effectiveWallpaper)
        case .wallpaper(let id):
            return MnemoTheme(theme: base, scheme: scheme, fontID: app.themes.effectiveFontID, wallpaper: .bundled(id))
        case .sound:
            return current
        }
    }

    @ViewBuilder
    private var background: some View {
        if case .sound = subject {
            current.background.ignoresSafeArea()
        } else {
            WallpaperBackground().environment(\.mnemo, preview)
        }
    }

    private var sampleEntries: some View {
        VStack(alignment: .leading, spacing: Metrics.unit * 2) {
            Text("Today")
                .font(preview.typography.sectionTitle)
                .foregroundStyle(preview.text)
            EntryCard(entry: Self.sample(title: "A quiet morning", body: "Coffee on the balcony, the first light on the rooftops. I should write this down before the day starts.", mood: 4, place: true))
            EntryCard(entry: Self.sample(title: "Walk by the sea", body: "Salt in the air and nowhere to be. The kind of afternoon I want to remember.", mood: 5, place: false))
            Text("Your words, in this style.")
                .font(preview.typography.editorBody)
                .foregroundStyle(preview.text)
                .padding(.top, Metrics.unit)
        }
        .environment(\.mnemo, preview)
    }

    /// An entry that exists only for this screen: never inserted into the diary.
    private static func sample(title: String, body: String, mood: Int, place: Bool) -> Entry {
        let nowMs = EntryRepository.millis(Date())
        let entry = Entry(createdAt: nowMs, updatedAt: nowMs, entryDate: DayKey.string(from: Date()), title: title, body: body, mood: mood, tags: [])
        if place {
            entry.location = EntryLocation(latitude: 0, longitude: 0, accuracyM: 0, placeName: "Marina Beach", locality: "Chennai", country: nil)
        }
        return entry
    }

    // MARK: Unlocking

    private var isUnlocked: Bool {
        switch subject {
        case .theme(let theme): app.themes.isUnlocked(theme)
        case .font(let id): ProGate.isFontUnlocked(id, isPro: app.entitlements.isPro)
        case .wallpaper: ProGate.isWallpaperUnlocked(isPro: app.entitlements.isPro)
        case .sound(let id): ProGate.isSoundUnlocked(id, entitlements: app.entitlements.entitlements, catalog: app.catalog)
        }
    }

    private var actions: some View {
        VStack(spacing: Metrics.unit) {
            if let note {
                Text(note).font(current.typography.caption).foregroundStyle(current.textSecondary).multilineTextAlignment(.center)
            }
            if isUnlocked {
                Button("Apply") { apply(); dismiss() }.buttonStyle(.mnemoPrimary)
            } else if !app.config.config.paywallEnabled, canTry {
                Button { Task { await tryForADay() } } label: {
                    Text(working ? "Loading the ad…" : "Watch an ad · Try for 24 h")
                }
                .buttonStyle(.mnemoPrimary)
                .disabled(working)
            } else {
                Button(unlockTitle) { unlock() }
                    .buttonStyle(.mnemoPrimary)
                    .disabled(working)
                if canTry {
                    Button { Task { await tryForADay() } } label: {
                        Text("Try for 24 h").font(current.typography.body(.body, size: 17, weight: .semibold)).minTouchTarget()
                    }
                    .disabled(working)
                }
            }
        }
        .padding(.horizontal, Metrics.screenPadding)
        .padding(.vertical, Metrics.unit * 1.5)
        .frame(maxWidth: .infinity)
        .background(.regularMaterial)
    }

    private var exclusiveProduct: Product? {
        if case .theme(let theme) = subject, theme.tier == .paid { return app.entitlements.product(for: theme) }
        return nil
    }

    private var unlockTitle: String {
        if case .theme(let theme) = subject, theme.tier == .paid {
            return exclusiveProduct.map { "Unlock \(theme.name) · \($0.displayPrice)" } ?? "Unlock \(theme.name)"
        }
        return "Unlock with Pro"
    }

    private func unlock() {
        guard case .theme(let theme) = subject, theme.tier == .paid,
              app.config.config.paywallEnabled, let product = exclusiveProduct
        else {
            // Pro things, or a purchase while the paywall is off: the paywall or "coming soon".
            showUnlock = true
            return
        }
        Task {
            working = true
            switch await app.entitlements.purchase(product) {
            case .purchased: app.themes.select(theme); dismiss()
            case .pending: note = "Your purchase is waiting for approval."
            case .cancelled: break
            case .failed(let message): note = message
            }
            working = false
        }
    }

    private var canTry: Bool { app.ads.isProDayOffered }

    /// A Pro day, with the previewed item put to use: a theme is tried (an exclusive one
    /// too), anything else is applied, since Pro now unlocks it.
    private func tryForADay() async {
        working = true
        defer { working = false }
        let tried: Theme? = if case .theme(let theme) = subject { theme } else { nil }
        switch await app.earnProDay(trying: tried) {
        case .earned:
            if tried == nil { apply() }
            dismiss()
        case .notEarned:
            break
        case .unavailable:
            note = "No ad is available right now. Try again in a moment."
        }
    }

    private func apply() {
        switch subject {
        case .theme(let theme): app.themes.select(theme)
        case .font(let id): app.settings.fontID = id
        case .wallpaper(let id): app.settings.wallpaperID = id
        case .sound(let id):
            app.settings.notificationSoundID = id
            app.reminders.replan()
        }
    }
}

/// A sound can only be previewed by hearing it.
private struct SoundSample: View {
    @Environment(\.mnemo) private var theme
    let soundID: String

    var body: some View {
        VStack(spacing: Metrics.unit * 2) {
            Image(systemName: "bell.badge")
                .font(.system(size: 48, weight: .light))
                .foregroundStyle(theme.accent)
                .accessibilityHidden(true)
            Text("This is how your reminder will sound.")
                .font(theme.typography.body())
                .foregroundStyle(theme.textSecondary)
                .multilineTextAlignment(.center)
            Button { SoundPreviewPlayer.shared.play(soundID) } label: {
                Label("Play", systemImage: "play.fill").minTouchTarget()
            }
            .buttonStyle(.mnemoPrimaryCompact)
        }
        .frame(maxWidth: .infinity)
        .padding(.top, Metrics.unit * 4)
        .onAppear { SoundPreviewPlayer.shared.play(soundID) }
    }
}

/// Plays a bundled notification sound for previews.
@MainActor
final class SoundPreviewPlayer {
    static let shared = SoundPreviewPlayer()
    private var player: AVAudioPlayer?

    func play(_ soundID: String, bundle: Bundle = .main) {
        guard let url = bundle.url(forResource: soundID, withExtension: "caf") else { return }
        // Ambient: it follows the silent switch, like the notification would.
        try? AVAudioSession.sharedInstance().setCategory(.ambient)
        try? AVAudioSession.sharedInstance().setActive(true)
        player = try? AVAudioPlayer(contentsOf: url)
        player?.play()
    }
}
