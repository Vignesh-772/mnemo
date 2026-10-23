import CoreText
import SwiftUI

/// Fonts the build bundles. Any other font id a theme names falls back to the
/// system font (spec §7); Pro fonts arrive in M5.
enum FontCatalog {
    static let bundledIDs: Set<String> = ["system", "lora", "atkinson"]

    /// "Pro" journal fonts the theme list refers to but the core build lacks.
    static let proFontNames: [(id: String, name: String)] = [
        ("lora", "Lora"), ("fraunces", "Fraunces"), ("literata", "Literata"),
        ("ebgaramond", "EB Garamond"), ("courierprime", "Courier Prime"), ("nunito", "Nunito"),
    ]

    static func resolvedID(_ id: String) -> String {
        bundledIDs.contains(id) ? id : "system"
    }

    private static var registered = false

    /// Registers the bundled .ttf files for this process. Idempotent.
    @discardableResult
    static func registerBundledFonts(bundle: Bundle = .main) -> Int {
        guard !registered, let folder = bundle.url(forResource: "fonts", withExtension: nil) else { return 0 }
        registered = true
        let files = (try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil)) ?? []
        var count = 0
        for url in files where url.pathExtension.lowercased() == "ttf" {
            var error: Unmanaged<CFError>?
            if CTFontManagerRegisterFontsForURL(url as CFURL, .process, &error) { count += 1 }
        }
        return count
    }

    /// PostScript names of the bundled faces. Lora is a variable font whose named
    /// instances carry the heavier weights.
    static func faceName(id: String, weight: Font.Weight) -> String? {
        switch id {
        case "lora":
            switch weight {
            case .bold, .heavy, .black: "Lora-Regular_Bold"
            case .semibold: "Lora-Regular_SemiBold"
            case .medium: "Lora-Regular_Medium"
            default: "Lora-Regular"
            }
        case "atkinson":
            switch weight {
            case .bold, .heavy, .black, .semibold: "AtkinsonHyperlegible-Bold"
            default: "AtkinsonHyperlegible-Regular"
            }
        default:
            nil
        }
    }
}

/// The two typefaces of a theme. Custom faces scale with Dynamic Type relative
/// to a text style; the system face uses the text style directly.
struct Typography: Equatable {
    let displayID: String
    let bodyID: String

    /// The body size and line height of spec §7: 17 pt at 1.5.
    static let bodySize: CGFloat = 17

    static func resolve(theme: Theme, fontID: String) -> Typography {
        // `font_id` is an override: "atkinson" is the accessibility font for
        // everything; "system" leaves the theme's own pairing in place.
        if fontID == "atkinson" { return Typography(displayID: "atkinson", bodyID: "atkinson") }
        return Typography(
            displayID: FontCatalog.resolvedID(theme.font.display),
            bodyID: FontCatalog.resolvedID(theme.font.body)
        )
    }

    func display(_ style: Font.TextStyle, size: CGFloat, weight: Font.Weight = .regular) -> Font {
        Self.font(id: displayID, style: style, size: size, weight: weight)
    }

    func body(_ style: Font.TextStyle = .body, size: CGFloat = Typography.bodySize, weight: Font.Weight = .regular) -> Font {
        Self.font(id: bodyID, style: style, size: size, weight: weight)
    }

    private static func font(id: String, style: Font.TextStyle, size: CGFloat, weight: Font.Weight) -> Font {
        if let face = FontCatalog.faceName(id: id, weight: weight) {
            return .custom(face, size: size, relativeTo: style)
        }
        return .system(style).weight(weight)
    }

    // Named roles, so screens say what they mean.
    var screenTitle: Font { display(.headline, size: 18, weight: .semibold) }
    var entryTitle: Font { display(.title3, size: 22, weight: .semibold) }
    var cardTitle: Font { display(.headline, size: 18, weight: .semibold) }
    var detailTitle: Font { display(.title, size: 28, weight: .semibold) }
    var sectionTitle: Font { display(.title3, size: 20, weight: .semibold) }
    var editorBody: Font { body() }
    var caption: Font { body(.caption, size: 13) }
    var footnote: Font { body(.footnote, size: 13) }
    var label: Font { body(.subheadline, size: 15) }
}
