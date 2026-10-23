import Foundation

/// App Store product ids (spec-pro-backup M5.1). `themes.json` holds the Play id of
/// an exclusive theme; the App Store id is always the bundle id plus that.
enum ProductIDs {
    static let prefix = "in.vickyapp.mnemo."
    static let proMonthly = prefix + "pro_monthly"
    /// The subscription group, as named in the StoreKit configuration and App Store Connect.
    static let proGroupName = "Mnemo Pro"

    static func appStoreID(forPlayID playID: String) -> String { prefix + playID }

    /// The App Store id of an exclusive theme, or nil for a theme that is not sold.
    static func appStoreID(for theme: Theme) -> String? {
        guard theme.tier == .paid, let playID = theme.productId, !playID.isEmpty else { return nil }
        return appStoreID(forPlayID: playID)
    }

    /// The theme a product unlocks, if any.
    static func theme(forAppStoreID productID: String, in catalog: ThemeCatalog) -> Theme? {
        catalog.themes.first { appStoreID(for: $0) == productID }
    }

    /// Every exclusive theme's App Store id, in catalogue order.
    static func exclusiveThemeIDs(in catalog: ThemeCatalog) -> [String] {
        catalog.themes.compactMap(appStoreID(for:))
    }
}
