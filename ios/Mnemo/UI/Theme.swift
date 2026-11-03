import SwiftUI

// MARK: - Data, as read from shared-assets/themes.json

struct ThemePalette: Decodable, Equatable {
    let background: String
    let surface: String
    let surfaceVariant: String
    let primary: String
    let onPrimary: String
    let text: String
    let textSecondary: String
    let outline: String
    let accent: String

    /// Every token with its name, so validation can check them all alike.
    var tokens: [(name: String, hex: String)] {
        [("background", background), ("surface", surface), ("surfaceVariant", surfaceVariant),
         ("primary", primary), ("onPrimary", onPrimary), ("text", text),
         ("textSecondary", textSecondary), ("outline", outline), ("accent", accent)]
    }
}

struct ThemeFonts: Decodable, Equatable {
    let display: String
    let body: String
}

struct Theme: Decodable, Equatable, Identifiable {
    enum Tier: String, Decodable { case free, pro, paid }

    let id: String
    let name: String
    let tier: Tier
    let productId: String?
    let font: ThemeFonts
    let light: ThemePalette
    let dark: ThemePalette
    let wallpaper: String?
    let sound: String?

    var isFree: Bool { tier == .free }

    func palette(for scheme: ColorScheme) -> ThemePalette {
        scheme == .dark ? dark : light
    }
}

struct ThemeCatalog: Equatable {
    let version: Int
    let themes: [Theme]
    /// How many entries the JSON had, so a test can tell if any were dropped.
    let declaredCount: Int

    static let freeDefaultID = "paper"

    func theme(id: String) -> Theme? { themes.first { $0.id == id } }

    var freeThemes: [Theme] { themes.filter(\.isFree) }

    /// The theme to fall back on: Paper if present, else the first free one.
    var freeDefault: Theme {
        theme(id: Self.freeDefaultID) ?? freeThemes.first ?? Self.builtInPaper
    }

    // MARK: Loading

    private struct Raw: Decodable {
        let version: Int
        let themes: [Lossy<Theme>]
    }

    /// One bad theme must not take the others down with it.
    private struct Lossy<T: Decodable>: Decodable {
        let value: T?
        init(from decoder: Decoder) throws {
            value = try? T(from: decoder)
        }
    }

    static func decode(_ data: Data) throws -> ThemeCatalog {
        let raw = try JSONDecoder().decode(Raw.self, from: data)
        return ThemeCatalog(version: raw.version, themes: raw.themes.compactMap(\.value), declaredCount: raw.themes.count)
    }

    static func loadBundled(bundle: Bundle = .main) -> ThemeCatalog {
        guard let url = bundle.url(forResource: "themes", withExtension: "json"),
              let data = try? Data(contentsOf: url),
              let catalog = try? decode(data),
              !catalog.freeThemes.isEmpty
        else { return ThemeCatalog(version: 0, themes: [builtInPaper], declaredCount: 1) }
        return catalog
    }

    /// Used only if themes.json is missing from the bundle, which would be a
    /// build mistake; the app stays usable rather than crashing.
    static let builtInPaper = Theme(
        id: "paper", name: "Paper", tier: .free, productId: nil,
        font: ThemeFonts(display: "lora", body: "system"),
        light: ThemePalette(background: "#FBF7F1", surface: "#FFFFFF", surfaceVariant: "#F2ECE3", primary: "#8B5E3C", onPrimary: "#FFFFFF", text: "#2A241F", textSecondary: "#6E655C", outline: "#E3DACD", accent: "#C9805F"),
        dark: ThemePalette(background: "#1A1714", surface: "#23201C", surfaceVariant: "#2E2A25", primary: "#D9A47E", onPrimary: "#2A1A0F", text: "#F1EBE3", textSecondary: "#B5AA9D", outline: "#3A352F", accent: "#E0A184"),
        wallpaper: nil, sound: nil
    )
}

// MARK: - Colour maths

struct RGB: Equatable {
    let red: Double
    let green: Double
    let blue: Double
}

enum HexColor {
    /// Parses `#RRGGBB`. Anything else is nil.
    static func parse(_ hex: String) -> RGB? {
        guard hex.hasPrefix("#"), hex.count == 7, let value = UInt32(hex.dropFirst(), radix: 16) else { return nil }
        return RGB(
            red: Double((value >> 16) & 0xFF) / 255,
            green: Double((value >> 8) & 0xFF) / 255,
            blue: Double(value & 0xFF) / 255
        )
    }
}

/// WCAG 2.x contrast, used to prove every theme's text is readable.
enum Contrast {
    static func luminance(_ rgb: RGB) -> Double {
        func linear(_ c: Double) -> Double { c <= 0.03928 ? c / 12.92 : pow((c + 0.055) / 1.055, 2.4) }
        return 0.2126 * linear(rgb.red) + 0.7152 * linear(rgb.green) + 0.0722 * linear(rgb.blue)
    }

    static func ratio(_ foreground: String, _ background: String) -> Double? {
        guard let f = HexColor.parse(foreground), let b = HexColor.parse(background) else { return nil }
        let l1 = luminance(f), l2 = luminance(b)
        return (max(l1, l2) + 0.05) / (min(l1, l2) + 0.05)
    }
}

extension Color {
    /// A malformed hex shows as a loud magenta rather than silently disappearing.
    init(hex: String) {
        guard let rgb = HexColor.parse(hex) else {
            self = Color(red: 1, green: 0, blue: 1)
            return
        }
        self = Color(red: rgb.red, green: rgb.green, blue: rgb.blue)
    }
}

// MARK: - What the views read

/// A theme resolved for one colour scheme: colours and type, ready to use.
struct MnemoTheme: Equatable {
    let id: String
    let background: Color
    let surface: Color
    let surfaceVariant: Color
    let primary: Color
    let onPrimary: Color
    let text: Color
    let textSecondary: Color
    let outline: Color
    let accent: Color
    let typography: Typography
    /// The wallpaper behind the Timeline and the Editor, when there is one.
    let wallpaper: Wallpaper?

    init(theme: Theme, scheme: ColorScheme, fontID: String, wallpaper: Wallpaper? = nil) {
        let p = theme.palette(for: scheme)
        id = theme.id
        background = Color(hex: p.background)
        surface = Color(hex: p.surface)
        surfaceVariant = Color(hex: p.surfaceVariant)
        primary = Color(hex: p.primary)
        onPrimary = Color(hex: p.onPrimary)
        text = Color(hex: p.text)
        textSecondary = Color(hex: p.textSecondary)
        outline = Color(hex: p.outline)
        accent = Color(hex: p.accent)
        typography = Typography.resolve(theme: theme, fontID: fontID)
        self.wallpaper = wallpaper
    }

    static let fallback = MnemoTheme(theme: ThemeCatalog.builtInPaper, scheme: .light, fontID: "system")
}

private struct MnemoThemeKey: EnvironmentKey {
    static let defaultValue = MnemoTheme.fallback
}

extension EnvironmentValues {
    var mnemo: MnemoTheme {
        get { self[MnemoThemeKey.self] }
        set { self[MnemoThemeKey.self] = newValue }
    }
}

/// Owns the catalogue and answers "which theme, font, wallpaper and sound are on right
/// now", given what the person has chosen, bought and is trying.
@MainActor @Observable
final class ThemeStore {
    let catalog: ThemeCatalog

    /// Bumped when a trial ends, so what shows the theme redraws.
    private(set) var clock = Date()

    @ObservationIgnored private let settings: SettingsStore
    @ObservationIgnored private let entitlements: EntitlementStore
    @ObservationIgnored private let wallpapers: WallpaperStore
    @ObservationIgnored private var expiryTimer: Task<Void, Never>?

    init(
        settings: SettingsStore,
        entitlements: EntitlementStore,
        wallpapers: WallpaperStore,
        catalog: ThemeCatalog = .loadBundled()
    ) {
        self.settings = settings
        self.entitlements = entitlements
        self.wallpapers = wallpapers
        self.catalog = catalog
        refreshClock()
    }

    // MARK: Which theme

    /// The theme on screen: an active trial, else the selection.
    var current: Theme {
        _ = clock
        return ThemeSelection.effectiveTheme(
            selectedID: settings.themeID, trial: settings.themeTrial,
            entitlements: entitlements.entitlements, catalog: catalog, now: Date()
        )
    }

    /// The theme the person chose, as long as they can still have it. This is what the
    /// app returns to when a trial ends.
    var selected: Theme {
        ThemeSelection.effectiveTheme(
            selectedID: settings.themeID, trial: nil,
            entitlements: entitlements.entitlements, catalog: catalog, now: Date()
        )
    }

    var activeTrial: ThemeTrial? {
        _ = clock
        guard let trial = settings.themeTrial, trial.isActive(at: Date()) else { return nil }
        return trial
    }

    func isUnlocked(_ theme: Theme) -> Bool {
        ProGate.isThemeUnlocked(theme, entitlements: entitlements.entitlements)
    }

    /// Applies an unlocked theme and ends any trial.
    func select(_ theme: Theme) {
        guard isUnlocked(theme) else { return }
        settings.themeID = theme.id
        settings.themeTrial = nil
        refreshClock()
    }

    /// `until` lets a Pro day end the theme trial at the same moment as itself.
    func startTrial(for theme: Theme, until: Date? = nil) {
        settings.themeTrial = until.map { ThemeTrial(themeID: theme.id, until: $0) }
            ?? ThemeTrial.start(themeID: theme.id, now: Date())
        refreshClock()
    }

    /// Ends an expired trial and schedules the redraw for the moment a running one ends.
    func refreshClock() {
        clock = Date()
        expiryTimer?.cancel()
        guard let trial = settings.themeTrial else { return }
        guard trial.isActive(at: clock) else {
            settings.themeTrial = nil
            return
        }
        let wait = trial.until.timeIntervalSince(clock) + 0.25
        expiryTimer = Task { [weak self] in
            try? await Task.sleep(for: .seconds(wait))
            guard !Task.isCancelled else { return }
            self?.refreshClock()
        }
    }

    // MARK: Font, wallpaper, sound

    /// The journal font in force: a font that needs Pro is ignored without it.
    var effectiveFontID: String {
        ProGate.isFontUnlocked(settings.fontID, isPro: entitlements.isPro) ? settings.fontID : "system"
    }

    var effectiveWallpaper: Wallpaper? {
        WallpaperPolicy.resolve(
            stored: settings.wallpaperID, theme: current,
            isPro: entitlements.isPro, hasCustomPhoto: wallpapers.hasPhoto
        )
    }

    /// The reminder sound. A trial theme is not owned, so it brings no sound; the
    /// selection does.
    var effectiveSoundID: String {
        SoundPolicy.effectiveSound(
            stored: settings.notificationSoundID, theme: selected,
            entitlements: entitlements.entitlements, catalog: catalog
        )
    }

    func resolved(for scheme: ColorScheme) -> MnemoTheme {
        MnemoTheme(theme: current, scheme: scheme, fontID: effectiveFontID, wallpaper: effectiveWallpaper)
    }
}
