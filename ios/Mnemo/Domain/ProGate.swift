import Foundation

/// What is free and what needs Pro or a purchase (spec-pro-backup M5.2).
enum ProGate {
    // MARK: Themes

    /// Free themes are free; `pro` themes need Pro; `paid` themes need their own
    /// product, even with Pro.
    static func isThemeUnlocked(_ theme: Theme, entitlements: Entitlements) -> Bool {
        switch theme.tier {
        case .free: true
        case .pro: entitlements.isPro
        case .paid: entitlements.owns(theme)
        }
    }

    // MARK: Journal fonts

    /// "System" leaves the theme's own pairing in place; Atkinson Hyperlegible is the
    /// accessibility font and is always free (spec §8).
    static let freeFontIDs: Set<String> = ["system", "atkinson"]

    static func isFontUnlocked(_ fontID: String, isPro: Bool) -> Bool {
        freeFontIDs.contains(fontID) || isPro
    }

    // MARK: Notification sounds

    static let freeSoundID = "chime"
    static let proSoundIDs = ["bell", "harp", "marimba", "wind", "piano", "drop"]
    static var allSoundIDs: [String] { [freeSoundID] + proSoundIDs }

    /// Pro unlocks every sound. An exclusive theme brings its own sound with it, so
    /// someone who bought one can use that sound without Pro.
    static func isSoundUnlocked(_ soundID: String, entitlements: Entitlements, catalog: ThemeCatalog) -> Bool {
        if soundID == freeSoundID || entitlements.isPro { return true }
        return catalog.themes.contains { $0.tier == .paid && $0.sound == soundID && entitlements.owns($0) }
    }

    // MARK: Wallpapers

    /// Wallpapers are Pro, as is the person's own photo. An exclusive theme's own
    /// wallpaper comes with the theme (see `WallpaperPolicy`).
    static func isWallpaperUnlocked(isPro: Bool) -> Bool { isPro }

    // MARK: Voice notes

    /// 3 minutes free, 30 with Pro.
    static func recordingLimit(isPro: Bool) -> TimeInterval {
        isPro ? RecordingLimit.pro : RecordingLimit.free
    }

    // MARK: Showing Pro at all

    /// Pro surfaces show only while Pro can be had: the paywall is on, a Pro day can be
    /// earned with a rewarded ad, or the person already has Pro or a purchase (spec §4.9).
    /// Otherwise no Pro row, no locks, no "coming soon": App Review rejects placeholder
    /// content (guideline 2.1).
    static func showsPro(paywallEnabled: Bool, entitlements: Entitlements, proDayOffered: Bool = false) -> Bool {
        paywallEnabled || proDayOffered || entitlements.isPro || !entitlements.ownedProducts.isEmpty
    }
}

/// The wallpaper behind the Timeline and the Editor.
enum Wallpaper: Equatable {
    case bundled(String)
    /// The person's own photo, kept app-private.
    case custom
}

enum WallpaperPolicy {
    /// File names in `shared-assets/wallpapers/` (each also has a `-thumb` file).
    static let bundledIDs = ["paper", "dot-grid", "lined", "kraft", "dusk", "ocean", "starry", "watercolor"]

    static let none = "none"
    static let custom = "custom"

    /// `stored` is the `wallpaper_id` setting: nil follows the theme, `"none"` turns
    /// the wallpaper off, `"custom"` is the person's photo, anything else a bundled id.
    /// A choice that needs Pro falls back to the theme's own wallpaper without it.
    static func resolve(stored: String?, theme: Theme, isPro: Bool, hasCustomPhoto: Bool) -> Wallpaper? {
        let themeWallpaper = theme.wallpaper.map { Wallpaper.bundled($0) }
        guard let stored else { return themeWallpaper }
        switch stored {
        case none:
            return nil
        case custom:
            return ProGate.isWallpaperUnlocked(isPro: isPro) && hasCustomPhoto ? .custom : themeWallpaper
        default:
            return bundledIDs.contains(stored) && ProGate.isWallpaperUnlocked(isPro: isPro) ? .bundled(stored) : themeWallpaper
        }
    }
}

enum SoundPolicy {
    /// The reminder sound: the person's choice, else the theme's own, else the chime,
    /// and the chime again whenever the candidate is not unlocked.
    static func effectiveSound(stored: String?, theme: Theme, entitlements: Entitlements, catalog: ThemeCatalog) -> String {
        let candidate = stored ?? theme.sound ?? ProGate.freeSoundID
        guard ProGate.allSoundIDs.contains(candidate),
              ProGate.isSoundUnlocked(candidate, entitlements: entitlements, catalog: catalog)
        else { return ProGate.freeSoundID }
        return candidate
    }

    /// The bundled file for a sound id.
    static func fileName(for soundID: String) -> String { "\(soundID).caf" }
}
