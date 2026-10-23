import SwiftUI
import XCTest
@testable import Mnemo

final class ThemeCatalogTests: XCTestCase {
    private var catalog: ThemeCatalog!

    override func setUp() {
        // The real shared-assets/themes.json, as bundled into the app.
        catalog = ThemeCatalog.loadBundled(bundle: Bundle(for: ThemeStore.self))
    }

    func testTheBundledThemesFileLoadsEveryThemeItDeclares() {
        XCTAssertGreaterThanOrEqual(catalog.themes.count, 12, "The shared file defines 12 themes; none should be missing")
        XCTAssertEqual(catalog.themes.count, catalog.declaredCount, "A theme that fails to parse would be silently dropped")
        XCTAssertEqual(catalog.version, 1, "Update the parser if the file format version changes")
    }

    func testThemeIdsAreUnique() {
        let ids = catalog.themes.map(\.id)
        XCTAssertEqual(Set(ids).count, ids.count, "Duplicate theme ids would make selection ambiguous")
    }

    func testPaperIsAFreeThemeSoTheDefaultAlwaysResolves() {
        XCTAssertEqual(catalog.theme(id: "paper")?.tier, .free, "theme_id defaults to paper, which must be free")
        XCTAssertEqual(catalog.freeDefault.id, "paper")
    }

    func testFourFreeEightProAndFourExclusiveThemes() {
        XCTAssertEqual(Set(catalog.freeThemes.map(\.id)), ["paper", "ink", "sage", "dusk"], "The free set is Paper, Ink, Sage and Dusk")
        XCTAssertEqual(catalog.themes.filter { $0.tier == .pro }.count, 8, "Eight Pro themes")
        XCTAssertEqual(Set(catalog.themes.filter { $0.tier == .paid }.map(\.id)), ["vintage", "starlight", "watercolor", "notebook"], "Four exclusives")
    }

    func testEveryExclusiveThemeHasAProductAWallpaperAndASound() {
        for theme in catalog.themes where theme.tier == .paid {
            XCTAssertEqual(theme.productId, "theme_\(theme.id)", "\(theme.id): the Play product id")
            XCTAssertNotNil(theme.wallpaper, "\(theme.id) ships with a wallpaper")
            XCTAssertNotNil(theme.sound, "\(theme.id) ships with a sound")
            XCTAssertTrue(WallpaperPolicy.bundledIDs.contains(theme.wallpaper ?? ""), "\(theme.id) names a wallpaper that exists")
            XCTAssertTrue(ProGate.allSoundIDs.contains(theme.sound ?? ""), "\(theme.id) names a sound that exists")
        }
    }

    func testEveryColourTokenIsAValidHexInBothModes() {
        for theme in catalog.themes {
            for (mode, palette) in [("light", theme.light), ("dark", theme.dark)] {
                for token in palette.tokens {
                    XCTAssertNotNil(HexColor.parse(token.hex), "\(theme.id).\(mode).\(token.name) = '\(token.hex)' is not #RRGGBB")
                }
            }
        }
    }

    func testEveryThemeNamesBothFonts() {
        for theme in catalog.themes {
            XCTAssertFalse(theme.font.display.isEmpty, "\(theme.id) needs a display font")
            XCTAssertFalse(theme.font.body.isEmpty, "\(theme.id) needs a body font")
        }
    }

    func testTextIsReadableOnEveryBackgroundInEveryTheme() {
        for theme in catalog.themes {
            for (mode, p) in [("light", theme.light), ("dark", theme.dark)] {
                for background in [("background", p.background), ("surface", p.surface), ("surfaceVariant", p.surfaceVariant)] {
                    let primary = Contrast.ratio(p.text, background.1) ?? 0
                    XCTAssertGreaterThanOrEqual(primary, 4.5, "\(theme.id) \(mode): text on \(background.0) is \(primary)")
                    let secondary = Contrast.ratio(p.textSecondary, background.1) ?? 0
                    XCTAssertGreaterThanOrEqual(secondary, 4.5, "\(theme.id) \(mode): textSecondary on \(background.0) is \(secondary)")
                }
            }
        }
    }

    func testButtonLabelsAreReadableOnThePrimaryColour() {
        for theme in catalog.themes {
            for (mode, p) in [("light", theme.light), ("dark", theme.dark)] {
                let ratio = Contrast.ratio(p.onPrimary, p.primary) ?? 0
                XCTAssertGreaterThanOrEqual(ratio, 4.5, "\(theme.id) \(mode): onPrimary on primary is \(ratio)")
            }
        }
    }

    func testWithoutProAStoredProThemeFallsBackToTheFreeDefault() {
        func shown(_ id: String) -> String {
            ThemeSelection.effectiveTheme(selectedID: id, trial: nil, entitlements: .free, catalog: catalog, now: Date()).id
        }
        XCTAssertEqual(shown("rose"), "paper", "A stored Pro theme falls back to the free default")
        XCTAssertEqual(shown("vintage"), "paper", "So does an exclusive that is not owned")
        XCTAssertEqual(shown("no-such-theme"), "paper", "An unknown id falls back too")
        XCTAssertEqual(shown("ink"), "ink", "A free theme resolves to itself")
    }

    func testOneBrokenThemeDoesNotDiscardTheOthers() throws {
        let json = """
        {"version":1,"themes":[
          {"id":"bad","name":"Bad","tier":"unknown-tier"},
          {"id":"paper","name":"Paper","tier":"free","productId":null,
           "font":{"display":"lora","body":"system"},
           "light":{"background":"#FBF7F1","surface":"#FFFFFF","surfaceVariant":"#F2ECE3","primary":"#8B5E3C","onPrimary":"#FFFFFF","text":"#2A241F","textSecondary":"#6E655C","outline":"#E3DACD","accent":"#C9805F"},
           "dark":{"background":"#1A1714","surface":"#23201C","surfaceVariant":"#2E2A25","primary":"#D9A47E","onPrimary":"#2A1A0F","text":"#F1EBE3","textSecondary":"#B5AA9D","outline":"#3A352F","accent":"#E0A184"},
           "wallpaper":null,"sound":null}]}
        """
        let parsed = try ThemeCatalog.decode(Data(json.utf8))
        XCTAssertEqual(parsed.themes.map(\.id), ["paper"], "The valid theme survives")
        XCTAssertEqual(parsed.declaredCount, 2, "The dropped one is still counted, so tests can notice")
    }

    func testAMissingThemesFileLeavesAUsableBuiltInTheme() {
        let empty = Bundle(for: XCTestCase.self)   // has no themes.json
        let fallback = ThemeCatalog.loadBundled(bundle: empty)
        XCTAssertEqual(fallback.freeDefault.id, "paper", "The app must stay usable without the file")
    }

    func testContrastMathMatchesKnownWcagValues() {
        XCTAssertEqual(Contrast.ratio("#000000", "#FFFFFF") ?? 0, 21, accuracy: 0.01, "Black on white is 21:1")
        XCTAssertEqual(Contrast.ratio("#777777", "#FFFFFF") ?? 0, 4.48, accuracy: 0.02, "#777 on white is the classic 4.48:1")
        XCTAssertEqual(Contrast.ratio("#FFFFFF", "#FFFFFF") ?? 0, 1, accuracy: 0.001, "Identical colours are 1:1")
    }

    func testHexParsingRejectsAnythingButSixDigitHex() {
        XCTAssertNotNil(HexColor.parse("#A1b2C3"), "Mixed case is fine")
        XCTAssertNil(HexColor.parse("A1B2C3"), "A missing # is rejected")
        XCTAssertNil(HexColor.parse("#FFF"), "Short hex is rejected")
        XCTAssertNil(HexColor.parse("#GGGGGG"), "Non-hex digits are rejected")
    }
}

@MainActor
final class TypographyTests: XCTestCase {
    private let paper = ThemeCatalog.builtInPaper

    func testFontsThatAreNotBundledFallBackToTheSystemFont() {
        XCTAssertEqual(FontCatalog.resolvedID("papyrus"), "system", "An id the build does not ship falls back to the system font")
        for id in ["lora", "atkinson", "fraunces", "literata", "ebgaramond", "courierprime", "nunito", "caveat", "kalam", "patrickhand"] {
            XCTAssertEqual(FontCatalog.resolvedID(id), id, "\(id) is bundled")
        }
    }

    func testTheAccessibilityFontReplacesBothTypefaces() {
        let typography = Typography.resolve(theme: paper, fontID: "atkinson")
        XCTAssertEqual(typography.displayID, "atkinson")
        XCTAssertEqual(typography.bodyID, "atkinson")
    }

    func testTheSystemFontSettingKeepsTheThemesOwnPairing() {
        let typography = Typography.resolve(theme: paper, fontID: "system")
        XCTAssertEqual(typography.displayID, "lora", "Headings use the theme's display font (Lora by default)")
        XCTAssertEqual(typography.bodyID, "system", "Body text uses the theme's body font (system by default)")
    }

    func testAJournalFontChangesWhatIsWrittenAndLeavesTheChromeAlone() {
        let typography = Typography.resolve(theme: paper, fontID: "caveat")
        XCTAssertEqual(typography.journalDisplayID, "caveat", "Entry titles use the journal font")
        XCTAssertEqual(typography.journalBodyID, "caveat", "Entry text uses the journal font")
        XCTAssertEqual(typography.displayID, "lora", "Headings keep the theme's display font")
        XCTAssertEqual(typography.bodyID, "system", "Labels keep the theme's body font")
    }

    func testAnUnknownFontSettingChangesNothing() {
        let typography = Typography.resolve(theme: paper, fontID: "papyrus")
        XCTAssertEqual(typography.journalDisplayID, "lora")
        XCTAssertEqual(typography.journalBodyID, "system")
    }

    func testBundledFontFilesRegisterAndResolveByTheirPostScriptNames() {
        let registered = FontCatalog.registerBundledFonts(bundle: Bundle(for: ThemeStore.self))
        // The app registers fonts at launch, so a second call reports zero; either
        // way the faces must be available by name.
        _ = registered
        for name in FontCatalog.allFaceNames {
            XCTAssertNotNil(UIFont(name: name, size: 17), "\(name) should be registered from a bundled .ttf")
        }
    }
}
