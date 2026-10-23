import Foundation

/// A 24-hour try-out of a locked theme, earned by watching a rewarded ad (M5.4).
struct ThemeTrial: Equatable {
    static let duration: TimeInterval = 24 * 3_600

    var themeID: String
    var until: Date

    static func start(themeID: String, now: Date) -> ThemeTrial {
        ThemeTrial(themeID: themeID, until: now.addingTimeInterval(duration))
    }

    func isActive(at now: Date) -> Bool { now < until }

    /// The trial as stored in settings, or nil when there is none.
    init?(themeID: String?, until: Date?) {
        guard let themeID, let until else { return nil }
        self.themeID = themeID
        self.until = until
    }

    init(themeID: String, until: Date) {
        self.themeID = themeID
        self.until = until
    }
}

enum ThemeSelection {
    /// The theme to show right now.
    ///
    /// An active trial wins. Otherwise it is the selected theme, if the person can
    /// still have it, and otherwise the free default. A trial never changes the
    /// selection, so when it ends the app is back on the last theme the person owned.
    static func effectiveTheme(
        selectedID: String,
        trial: ThemeTrial?,
        entitlements: Entitlements,
        catalog: ThemeCatalog,
        now: Date
    ) -> Theme {
        if let trial, trial.isActive(at: now), let tried = catalog.theme(id: trial.themeID) {
            return tried
        }
        if let selected = catalog.theme(id: selectedID),
           ProGate.isThemeUnlocked(selected, entitlements: entitlements) {
            return selected
        }
        return catalog.freeDefault
    }

    /// Whether the effective theme is only there because of a running trial.
    static func isOnTrial(_ theme: Theme, trial: ThemeTrial?, entitlements: Entitlements, now: Date) -> Bool {
        guard let trial, trial.isActive(at: now), trial.themeID == theme.id else { return false }
        return !ProGate.isThemeUnlocked(theme, entitlements: entitlements)
    }
}
