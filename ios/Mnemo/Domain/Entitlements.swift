import Foundation

/// What the person has paid for (M5.1).
struct Entitlements: Equatable {
    /// True while subscribed, in the free trial, or in a grace or billing-retry period.
    var isPro: Bool
    /// Every product owned: exclusive themes, and the subscription while it is active.
    var ownedProducts: Set<String>
    /// When the store was last asked.
    var checkedAt: Date?

    static let free = Entitlements(isPro: false, ownedProducts: [], checkedAt: nil)

    func owns(productID: String) -> Bool { ownedProducts.contains(productID) }

    /// An exclusive theme needs its own product, even with Pro.
    func owns(_ theme: Theme) -> Bool {
        ProductIDs.appStoreID(for: theme).map(owns(productID:)) ?? false
    }
}

enum SubscriptionState: Equatable {
    case subscribed, inGracePeriod, inBillingRetry, expired, revoked

    /// Pro stays on through a grace or billing-retry period (spec M5.1).
    var grantsAccess: Bool {
        switch self {
        case .subscribed, .inGracePeriod, .inBillingRetry: true
        case .expired, .revoked: false
        }
    }
}

/// One verified transaction, reduced to what the rules need, so they can be tested
/// without StoreKit.
struct EntitlementRecord: Equatable {
    enum Kind: Equatable {
        case subscription(SubscriptionState)
        case nonConsumable
    }

    var productID: String
    var kind: Kind
}

enum EntitlementResolver {
    static func resolve(_ records: [EntitlementRecord], now: Date) -> Entitlements {
        var isPro = false
        var owned: Set<String> = []
        for record in records {
            switch record.kind {
            case .subscription(let state):
                guard state.grantsAccess else { continue }
                owned.insert(record.productID)
                if record.productID == ProductIDs.proMonthly { isPro = true }
            case .nonConsumable:
                owned.insert(record.productID)
            }
        }
        return Entitlements(isPro: isPro, ownedProducts: owned, checkedAt: now)
    }
}
