import CoreText
import SwiftUI

/// Fonts the build bundles: Lora and Atkinson Hyperlegible in `fonts/`, and the Pro
/// journal fonts in `fonts-pro/`. A theme or setting that names any other id falls
/// back to the system font (spec §7).
enum FontCatalog {
    static let proFontIDs = ["lora", "fraunces", "literata", "ebgaramond", "courierprime", "nunito", "caveat", "kalam", "patrickhand"]
    static let bundledIDs: Set<String> = Set(["system", "atkinson"] + proFontIDs)

    /// Journal fonts for the picker: the free ones first, then everything Pro unlocks.
    static let proFontNames: [(id: String, name: String)] = [
        ("lora", "Lora"), ("fraunces", "Fraunces"), ("literata", "Literata"),
        ("ebgaramond", "EB Garamond"), ("courierprime", "Courier Prime"), ("nunito", "Nunito"),
        ("caveat", "Caveat"), ("kalam", "Kalam"), ("patrickhand", "Patrick Hand"),
    ]

    static func displayName(for id: String) -> String {
        switch id {
        case "system": "System"
        case "atkinson": "Atkinson Hyperlegible"
        default: proFontNames.first { $0.id == id }?.name ?? "System"
        }
    }

    static func resolvedID(_ id: String) -> String {
        bundledIDs.contains(id) ? id : "system"
    }

    private static var registered = false

    /// Registers the bundled .ttf files for this process. Idempotent.
    @discardableResult
    static func registerBundledFonts(bundle: Bundle = .main) -> Int {
        guard !registered else { return 0 }
        registered = true
        var urls: [URL] = []
        for folder in ["fonts", "fonts-pro"] {
            guard let directory = bundle.url(forResource: folder, withExtension: nil) else { continue }
            let files = (try? FileManager.default.contentsOfDirectory(at: directory, includingPropertiesForKeys: nil)) ?? []
            urls += files.filter { $0.pathExtension.lowercased() == "ttf" }
        }
        guard !urls.isEmpty else { return 0 }
        // One call for all of them; a font that is already registered is not an error.
        CTFontManagerRegisterFontURLs(urls as CFArray, .process, true, nil)
        return urls.count
    }

    /// The PostScript names of one family's weights. A family with no heavier face
    /// simply keeps its regular one.
    private struct Faces {
        var regular: String
        var medium: String?
        var semibold: String?
        var bold: String?

        func name(for weight: Font.Weight) -> String {
            switch weight {
            case .bold, .heavy, .black: bold ?? semibold ?? regular
            case .semibold: semibold ?? bold ?? regular
            case .medium: medium ?? regular
            default: regular
            }
        }
    }

    // Names as CoreText reports them for the files in shared-assets. Lora, Literata and
    // Fraunces are variable fonts; their weights are named instances.
    private static let faces: [String: Faces] = [
        "lora": Faces(regular: "Lora-Regular", medium: "Lora-Regular_Medium", semibold: "Lora-Regular_SemiBold", bold: "Lora-Regular_Bold"),
        "atkinson": Faces(regular: "AtkinsonHyperlegible-Regular", medium: nil, semibold: "AtkinsonHyperlegible-Bold", bold: "AtkinsonHyperlegible-Bold"),
        "fraunces": Faces(regular: "Fraunces-Regular", medium: nil, semibold: "Fraunces-SemiBold", bold: "Fraunces-Bold"),
        "literata": Faces(regular: "Literata-Regular", medium: "Literata-Regular_Medium", semibold: "Literata-Regular_SemiBold", bold: "Literata-Regular_Bold"),
        "ebgaramond": Faces(regular: "EBGaramond-Regular", medium: "EBGaramond-Medium", semibold: "EBGaramond-SemiBold", bold: "EBGaramond-Bold"),
        "courierprime": Faces(regular: "CourierPrime-Regular", medium: nil, semibold: "CourierPrime-Bold", bold: "CourierPrime-Bold"),
        "nunito": Faces(regular: "Nunito-Regular", medium: "Nunito-Medium", semibold: "Nunito-SemiBold", bold: "Nunito-Bold"),
        "caveat": Faces(regular: "Caveat-Regular", medium: nil, semibold: "CaveatRoman-Bold", bold: "CaveatRoman-Bold"),
        "kalam": Faces(regular: "Kalam-Regular"),
        "patrickhand": Faces(regular: "PatrickHand-Regular"),
    ]

    static func faceName(id: String, weight: Font.Weight) -> String? {
        faces[id]?.name(for: weight)
    }

    /// Every PostScript name the table can produce, for a test that each one resolves.
    static var allFaceNames: [String] {
        faces.values.flatMap { [$0.regular, $0.medium, $0.semibold, $0.bold].compactMap { $0 } }
    }
}

/// The typefaces of a theme. Custom faces scale with Dynamic Type relative to a text
/// style; the system face uses the text style directly.
///
/// Two pairs are kept apart: the theme's own display and body fonts for the app's
/// chrome (headings, chips, captions), and the *journal* pair for what the person
/// writes (entry titles and text). They are the same unless a journal font is chosen.
struct Typography: Equatable {
    let displayID: String
    let bodyID: String
    let journalDisplayID: String
    let journalBodyID: String

    /// The body size and line height of spec §7: 17 pt at 1.5.
    static let bodySize: CGFloat = 17

    init(displayID: String, bodyID: String, journalDisplayID: String? = nil, journalBodyID: String? = nil) {
        self.displayID = displayID
        self.bodyID = bodyID
        self.journalDisplayID = journalDisplayID ?? displayID
        self.journalBodyID = journalBodyID ?? bodyID
    }

    /// `fontID` is the `font_id` setting, already checked against what the person may
    /// use. Atkinson Hyperlegible is the accessibility font and takes over everything;
    /// a journal font changes only what is written; "system" keeps the theme's pairing.
    static func resolve(theme: Theme, fontID: String) -> Typography {
        let display = FontCatalog.resolvedID(theme.font.display)
        let body = FontCatalog.resolvedID(theme.font.body)
        switch fontID {
        case "atkinson":
            return Typography(displayID: "atkinson", bodyID: "atkinson")
        case _ where fontID != "system" && FontCatalog.bundledIDs.contains(fontID):
            return Typography(displayID: display, bodyID: body, journalDisplayID: fontID, journalBodyID: fontID)
        default:
            return Typography(displayID: display, bodyID: body)
        }
    }

    func display(_ style: Font.TextStyle, size: CGFloat, weight: Font.Weight = .regular) -> Font {
        Self.font(id: displayID, style: style, size: size, weight: weight)
    }

    func body(_ style: Font.TextStyle = .body, size: CGFloat = Typography.bodySize, weight: Font.Weight = .regular) -> Font {
        Self.font(id: bodyID, style: style, size: size, weight: weight)
    }

    func journalBody(_ style: Font.TextStyle = .body, size: CGFloat = Typography.bodySize, weight: Font.Weight = .regular) -> Font {
        Self.font(id: journalBodyID, style: style, size: size, weight: weight)
    }

    private static func font(id: String, style: Font.TextStyle, size: CGFloat, weight: Font.Weight) -> Font {
        if let face = FontCatalog.faceName(id: id, weight: weight) {
            return .custom(face, size: size, relativeTo: style)
        }
        return .system(style).weight(weight)
    }

    // Named roles, so screens say what they mean.
    var screenTitle: Font { display(.headline, size: 18, weight: .semibold) }
    var sectionTitle: Font { display(.title3, size: 20, weight: .semibold) }
    // What the person writes follows the journal font.
    var entryTitle: Font { Self.font(id: journalDisplayID, style: .title3, size: 22, weight: .semibold) }
    var cardTitle: Font { Self.font(id: journalDisplayID, style: .headline, size: 18, weight: .semibold) }
    var detailTitle: Font { Self.font(id: journalDisplayID, style: .title, size: 28, weight: .semibold) }
    var editorBody: Font { journalBody() }
    var caption: Font { body(.caption, size: 13) }
    var footnote: Font { body(.footnote, size: 13) }
    var label: Font { body(.subheadline, size: 15) }
}
