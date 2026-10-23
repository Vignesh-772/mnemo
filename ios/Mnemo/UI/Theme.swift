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

    /// A theme that is unknown, or Pro-only, resolves to the free default.
    func resolve(id: String) -> Theme {
        if let theme = theme(id: id), theme.isFree { return theme }
        return freeDefault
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

    init(theme: Theme, scheme: ColorScheme, fontID: String) {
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

/// Owns the catalogue and answers "which theme is on right now".
@MainActor @Observable
final class ThemeStore {
    let catalog: ThemeCatalog
    @ObservationIgnored private let settings: SettingsStore

    init(settings: SettingsStore, catalog: ThemeCatalog = .loadBundled()) {
        self.settings = settings
        self.catalog = catalog
    }

    var current: Theme { catalog.resolve(id: settings.themeID) }

    func resolved(for scheme: ColorScheme) -> MnemoTheme {
        MnemoTheme(theme: current, scheme: scheme, fontID: settings.fontID)
    }
}
