import Observation
import StoreKit

enum PurchaseOutcome: Equatable {
    case purchased
    /// Waiting on approval (Ask to Buy, or a payment still processing).
    case pending
    case cancelled
    case failed(String)
}

/// StoreKit 2 entitlements (spec-pro-backup M5.1): `Transaction.currentEntitlements`
/// for what is owned now, and `Transaction.updates` for purchases, renewals and
/// refunds that happen while the app runs or on another device. StoreKit works
/// offline, so nothing is cached here.
@MainActor @Observable
final class EntitlementStore {
    private(set) var entitlements = Entitlements.free
    /// Loaded products by App Store id, for prices.
    private(set) var products: [String: Product] = [:]
    /// Set when the last attempt to load products failed (no network, or products not yet live).
    private(set) var productsUnavailable = false

    @ObservationIgnored private let catalog: ThemeCatalog
    @ObservationIgnored private let now: () -> Date
    @ObservationIgnored private var listener: Task<Void, Never>?

    init(catalog: ThemeCatalog, entitlements: Entitlements = .free, now: @escaping () -> Date = Date.init) {
        self.catalog = catalog
        self.entitlements = entitlements
        self.now = now
    }

    /// Sets what is owned without asking StoreKit, for tests and previews.
    func apply(_ entitlements: Entitlements) {
        self.entitlements = entitlements
    }

    var isPro: Bool { entitlements.isPro }

    /// Every product the app sells.
    var productIDs: [String] { [ProductIDs.proMonthly] + ProductIDs.exclusiveThemeIDs(in: catalog) }

    func product(for theme: Theme) -> Product? {
        ProductIDs.appStoreID(for: theme).flatMap { products[$0] }
    }

    var proProduct: Product? { products[ProductIDs.proMonthly] }

    // MARK: Lifecycle

    func start() {
        guard listener == nil else { return }
        listener = Task { [weak self] in
            for await result in Transaction.updates {
                await self?.handle(result)
            }
        }
        Task {
            await refresh()
            await loadProducts()
        }
    }

    /// Asks StoreKit what is owned. Unverified transactions grant nothing.
    func refresh() async {
        var records: [EntitlementRecord] = []
        for await result in Transaction.currentEntitlements {
            guard case .verified(let transaction) = result, transaction.revocationDate == nil else { continue }
            switch transaction.productType {
            case .autoRenewable:
                records.append(EntitlementRecord(productID: transaction.productID, kind: .subscription(.subscribed)))
            case .nonConsumable:
                records.append(EntitlementRecord(productID: transaction.productID, kind: .nonConsumable))
            default:
                break
            }
        }
        // A subscription in a billing-retry period is no longer in `currentEntitlements`,
        // but still counts as Pro (spec M5.1). That needs the product, so it is only
        // checked when the products have loaded.
        if !records.contains(where: { $0.productID == ProductIDs.proMonthly }),
           let state = await billingRetryState() {
            records.append(EntitlementRecord(productID: ProductIDs.proMonthly, kind: .subscription(state)))
        }
        entitlements = EntitlementResolver.resolve(records, now: now())
    }

    private func billingRetryState() async -> SubscriptionState? {
        guard let statuses = try? await proProduct?.subscription?.status else { return nil }
        for status in statuses {
            guard case .verified = status.transaction else { continue }
            switch status.state {
            case .inGracePeriod: return .inGracePeriod
            case .inBillingRetryPeriod: return .inBillingRetry
            default: continue
            }
        }
        return nil
    }

    func loadProducts() async {
        do {
            let loaded = try await Product.products(for: productIDs)
            products = Dictionary(uniqueKeysWithValues: loaded.map { ($0.id, $0) })
            productsUnavailable = loaded.isEmpty
        } catch {
            productsUnavailable = true
        }
    }

    private func handle(_ result: VerificationResult<Transaction>) async {
        guard case .verified(let transaction) = result else { return }
        await transaction.finish()
        await refresh()
    }

    // MARK: Buying

    func purchase(_ product: Product) async -> PurchaseOutcome {
        do {
            switch try await product.purchase() {
            case .success(let verification):
                guard case .verified(let transaction) = verification else {
                    return .failed("The purchase could not be verified.")
                }
                await transaction.finish()
                await refresh()
                return .purchased
            case .pending:
                return .pending
            case .userCancelled:
                return .cancelled
            @unknown default:
                return .failed("The purchase did not complete.")
            }
        } catch {
            return .failed(error.localizedDescription)
        }
    }

    /// "Restore purchases": asks the App Store to sync, then reads what is owned.
    func restore() async {
        try? await AppStore.sync()
        await refresh()
    }
}
