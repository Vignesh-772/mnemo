import Foundation

enum StoreLinks {
    /// The final URL comes from M3; it lives here and nowhere else.
    static let privacyPolicy = URL(string: "https://mnemo-vickyapp.web.app/privacy")!

    /// The paywall's terms link. Mnemo has no terms of its own, so it points at Apple's
    /// standard licensed-application agreement, which covers auto-renewing subscriptions.
    static let termsOfService = URL(string: "https://www.apple.com/legal/internet-services/itunes/dev/stdeula/")!

    private static let appName = "Mnemo"

    /// Opens the App Store listing, or App Store search while the app has no id yet.
    static func update(appStoreID: String) -> URL {
        let id = appStoreID.trimmingCharacters(in: .whitespacesAndNewlines)
        if !id.isEmpty, id.allSatisfy(\.isNumber), let url = URL(string: "itms-apps://apps.apple.com/app/id\(id)") {
            return url
        }
        return URL(string: "itms-apps://search.itunes.apple.com/WebObjects/MZSearch.woa/wa/search?media=software&term=\(appName)")!
    }

    /// "Rate Mnemo" opens the listing's review page; search is the fallback.
    static func review(appStoreID: String) -> URL {
        let id = appStoreID.trimmingCharacters(in: .whitespacesAndNewlines)
        if !id.isEmpty, id.allSatisfy(\.isNumber),
           let url = URL(string: "itms-apps://apps.apple.com/app/id\(id)?action=write-review") {
            return url
        }
        return update(appStoreID: "")
    }
}
