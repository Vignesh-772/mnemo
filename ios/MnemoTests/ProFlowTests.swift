import StoreKit
import StoreKitTest
import UIKit
import XCTest
@testable import Mnemo

private let flowCatalog = ThemeCatalog.loadBundled(bundle: Bundle(for: ThemeStore.self))

/// Runs `Mnemo.storekit` through StoreKit's own test session, so the products, their
/// prices, the free week and every purchase state are the real StoreKit 2 behaviour.
@MainActor
final class StoreKitFlowTests: XCTestCase {
    private var session: SKTestSession!
    private var store: EntitlementStore!

    override func setUp() async throws {
        let url = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("Mnemo.storekit")
        session = try SKTestSession(contentsOf: url)
        session.resetToDefaultState()
        session.disableDialogs = true
        session.clearTransactions()
        store = EntitlementStore(catalog: flowCatalog)
    }

    override func tearDown() async throws {
        session.clearTransactions()
        session = nil
    }

    /// StoreKit applies an expiry or a refund a moment after the test session issues it,
    /// so ask again until the answer settles or two seconds pass.
    private func refreshUntil(_ settled: @MainActor () -> Bool) async throws {
        for _ in 0..<10 {
            await store.refresh()
            if settled() { return }
            try await Task.sleep(for: .milliseconds(200))
        }
    }

    func testTheConfigurationSellsProAndTheFourExclusiveThemes() async throws {
        await store.loadProducts()
        XCTAssertEqual(Set(store.products.keys), Set(store.productIDs), "Every product id the app asks for exists in Mnemo.storekit")
        XCTAssertEqual(store.productIDs.count, 5, "Pro plus four themes")
        XCTAssertFalse(store.productsUnavailable)
    }

    func testProIsTwoNinetyNineAMonthWithAOneWeekFreeIntroductoryOffer() async throws {
        await store.loadProducts()
        let product = try XCTUnwrap(store.proProduct, "pro_monthly loads")
        XCTAssertEqual(product.displayPrice, "$2.99", "The suggested price")
        let period = try XCTUnwrap(product.subscription?.subscriptionPeriod)
        XCTAssertEqual(period.value, 1, "Every one...")
        XCTAssertEqual(period.unit, .month, "...month")
        let offer = try XCTUnwrap(product.subscription?.introductoryOffer, "There is an introductory offer")
        XCTAssertEqual(offer.paymentMode, .freeTrial, "It is free")
        XCTAssertEqual(offer.period.value, 1, "for one...")
        XCTAssertEqual(offer.period.unit, .week, "...week")
    }

    func testEveryExclusiveThemeIsAnonConsumableAtNinetyNineCents() async throws {
        await store.loadProducts()
        for theme in flowCatalog.themes where theme.tier == .paid {
            let product = try XCTUnwrap(store.product(for: theme), "\(theme.id) has a product")
            XCTAssertEqual(product.type, .nonConsumable, "\(theme.id): never consumed")
            XCTAssertEqual(product.displayPrice, "$0.99", "\(theme.id)'s suggested price")
        }
    }

    func testNothingIsOwnedBeforeAnyPurchase() async {
        await store.refresh()
        XCTAssertEqual(store.entitlements.ownedProducts, [])
        XCTAssertFalse(store.isPro)
    }

    func testBuyingProTurnsProOnAndExpiryTurnsItOff() async throws {
        _ = try await session.buyProduct(identifier: ProductIDs.proMonthly)
        await store.refresh()
        XCTAssertTrue(store.isPro, "A verified subscription is Pro")

        try session.expireSubscription(productIdentifier: ProductIDs.proMonthly)
        try await refreshUntil { !store.isPro }
        XCTAssertFalse(store.isPro, "An expired subscription is not")
    }

    func testBuyingAnExclusiveThemeOwnsItWithoutPro() async throws {
        _ = try await session.buyProduct(identifier: "in.vickyapp.mnemo.theme_vintage")
        await store.refresh()
        let vintage = try XCTUnwrap(flowCatalog.theme(id: "vintage"))
        XCTAssertTrue(store.entitlements.owns(vintage), "The product is owned")
        XCTAssertFalse(store.isPro, "A theme is not Pro")
        XCTAssertTrue(ProGate.isThemeUnlocked(vintage, entitlements: store.entitlements), "and its theme is unlocked")
        XCTAssertFalse(ProGate.isThemeUnlocked(try XCTUnwrap(flowCatalog.theme(id: "starlight")), entitlements: store.entitlements), "The others stay locked")
    }

    func testARefundedThemeIsNoLongerOwned() async throws {
        let transaction = try await session.buyProduct(identifier: "in.vickyapp.mnemo.theme_starlight")
        await store.refresh()
        XCTAssertEqual(store.entitlements.ownedProducts.count, 1, "Precondition: owned")
        try await session.refundTransaction(identifier: UInt(transaction.id))
        try await refreshUntil { store.entitlements.ownedProducts.isEmpty }
        XCTAssertEqual(store.entitlements.ownedProducts, [], "A refund takes the theme back")
    }

    func testPurchasingThroughTheStoreReportsSuccessAndGrantsTheTheme() async throws {
        await store.loadProducts()
        let notebook = try XCTUnwrap(flowCatalog.theme(id: "notebook"))
        let product = try XCTUnwrap(store.product(for: notebook))
        let outcome = await store.purchase(product)
        XCTAssertEqual(outcome, .purchased)
        XCTAssertTrue(store.entitlements.owns(notebook), "The purchase is reflected at once")
    }

    func testAFailedPurchaseGrantsNothing() async throws {
        await store.loadProducts()
        let product = try XCTUnwrap(store.proProduct)
        session.failTransactionsEnabled = true
        try await session.setSimulatedError(.generic(.unknown), forAPI: .purchase)
        let outcome = await store.purchase(product)
        if case .failed = outcome {} else { XCTFail("Expected a failure, got \(outcome)") }
        XCTAssertFalse(store.isPro, "A failed purchase must not unlock Pro")
    }

    func testRestoringBringsBackAPurchaseMadeBefore() async throws {
        _ = try await session.buyProduct(identifier: ProductIDs.proMonthly)
        let freshStore = EntitlementStore(catalog: flowCatalog)   // as after a reinstall
        await freshStore.restore()
        XCTAssertTrue(freshStore.isPro, "Restore purchases finds the subscription")
    }
}

// MARK: - Stores that put the rules to work

@MainActor
final class ThemeStoreBehaviourTests: XCTestCase {
    private var directory: URL!

    override func setUp() {
        directory = FileManager.default.temporaryDirectory.appendingPathComponent("mnemo-wp-\(UUID().uuidString)", isDirectory: true)
    }

    override func tearDown() {
        try? FileManager.default.removeItem(at: directory)
    }

    private func make(entitlements: Entitlements = .free) -> (ThemeStore, SettingsStore, EntitlementStore, WallpaperStore) {
        let (settings, _) = makeSettings()
        let store = EntitlementStore(catalog: flowCatalog, entitlements: entitlements)
        let wallpapers = WallpaperStore(directory: directory)
        return (ThemeStore(settings: settings, entitlements: store, wallpapers: wallpapers, catalog: flowCatalog), settings, store, wallpapers)
    }

    func testAFreeUserCannotSelectAProTheme() {
        let (themes, settings, _, _) = make()
        themes.select(flowCatalog.theme(id: "rose")!)
        XCTAssertEqual(settings.themeID, "paper", "A locked theme is not applied")
        XCTAssertEqual(themes.current.id, "paper")
    }

    func testSelectingAnUnlockedThemeAppliesItAndEndsAnyTrial() {
        let (themes, settings, store, _) = make()
        store.apply(Entitlements(isPro: true, ownedProducts: [ProductIDs.proMonthly], checkedAt: nil))
        themes.startTrial(for: flowCatalog.theme(id: "vintage")!)
        XCTAssertEqual(themes.current.id, "vintage", "The trial shows")
        themes.select(flowCatalog.theme(id: "rose")!)
        XCTAssertEqual(settings.themeID, "rose")
        XCTAssertNil(settings.themeTrial, "Choosing a theme ends the trial")
        XCTAssertEqual(themes.current.id, "rose")
    }

    func testATrialShowsTheTriedThemeThenReturnsToTheSelectionWhenItHasExpired() {
        let (themes, settings, _, _) = make()
        settings.themeID = "ink"
        themes.startTrial(for: flowCatalog.theme(id: "starlight")!)
        XCTAssertEqual(themes.current.id, "starlight", "During the trial")
        XCTAssertEqual(themes.selected.id, "ink", "The selection is untouched")
        XCTAssertNotNil(themes.activeTrial)

        settings.themeTrial = ThemeTrial(themeID: "starlight", until: Date().addingTimeInterval(-60))
        themes.refreshClock()
        XCTAssertEqual(themes.current.id, "ink", "After expiry the app is back on the last theme the user owned")
        XCTAssertNil(settings.themeTrial, "The expired trial is cleared")
    }

    func testAnExclusiveThemeCarriesItsWallpaperAndAUserChoiceOverridesItForPro() {
        let owned = Entitlements(isPro: false, ownedProducts: ["in.vickyapp.mnemo.theme_vintage"], checkedAt: nil)
        let (themes, settings, store, _) = make(entitlements: owned)
        settings.themeID = "vintage"
        XCTAssertEqual(themes.effectiveWallpaper, .bundled("kraft"), "Vintage Letter ships on kraft paper")
        XCTAssertEqual(themes.effectiveSoundID, "piano", "and with its piano")

        settings.wallpaperID = "dusk"
        XCTAssertEqual(themes.effectiveWallpaper, .bundled("kraft"), "Without Pro, picking another wallpaper does nothing")
        store.apply(Entitlements(isPro: true, ownedProducts: owned.ownedProducts.union([ProductIDs.proMonthly]), checkedAt: nil))
        XCTAssertEqual(themes.effectiveWallpaper, .bundled("dusk"), "With Pro it does")
    }

    func testLosingProReturnsTheJournalFontToTheTheme() {
        let (themes, settings, store, _) = make(entitlements: Entitlements(isPro: true, ownedProducts: [ProductIDs.proMonthly], checkedAt: nil))
        settings.fontID = "caveat"
        XCTAssertEqual(themes.effectiveFontID, "caveat")
        store.apply(.free)
        XCTAssertEqual(themes.effectiveFontID, "system", "A Pro font is ignored once Pro is gone")
        settings.fontID = "atkinson"
        XCTAssertEqual(themes.effectiveFontID, "atkinson", "The accessibility font stays")
    }

    func testTheResolvedThemeCarriesTheWallpaperTheCardsNeedToDim() {
        let owned = Entitlements(isPro: false, ownedProducts: ["in.vickyapp.mnemo.theme_notebook"], checkedAt: nil)
        let (themes, settings, _, _) = make(entitlements: owned)
        settings.themeID = "notebook"
        XCTAssertEqual(themes.resolved(for: .light).wallpaper, .bundled("lined"))
        settings.themeID = "paper"
        XCTAssertNil(themes.resolved(for: .light).wallpaper, "No wallpaper, no dimming")
    }
}

@MainActor
final class WallpaperStoreTests: XCTestCase {
    private var directory: URL!

    override func setUp() {
        directory = FileManager.default.temporaryDirectory.appendingPathComponent("mnemo-wp-\(UUID().uuidString)", isDirectory: true)
    }

    override func tearDown() {
        try? FileManager.default.removeItem(at: directory)
    }

    private func jpeg(width: CGFloat, height: CGFloat) -> Data {
        let format = UIGraphicsImageRendererFormat.default()
        format.scale = 1
        return UIGraphicsImageRenderer(size: CGSize(width: width, height: height), format: format)
            .jpegData(withCompressionQuality: 0.8) { context in
                UIColor.systemTeal.setFill()
                context.fill(CGRect(x: 0, y: 0, width: width, height: height))
            }
    }

    func testAPickedPhotoIsStoredAppPrivately() throws {
        let store = WallpaperStore(directory: directory)
        XCTAssertFalse(store.hasPhoto, "Nothing before a photo is picked")
        try store.save(imageData: jpeg(width: 800, height: 1_600))
        XCTAssertTrue(store.hasPhoto)
        XCTAssertTrue(store.url.path.hasPrefix(directory.path), "The file lives in the app's own folder")
        XCTAssertNotNil(store.image())
    }

    func testALargePhotoIsShrunkToTheMaximumSize() throws {
        let store = WallpaperStore(directory: directory)
        try store.save(imageData: jpeg(width: 4_800, height: 6_400))
        let size = try XCTUnwrap(store.image()).size
        XCTAssertLessThanOrEqual(max(size.width, size.height), WallpaperStore.maxPixelSize, "No 12-megapixel files in the diary folder")
        XCTAssertEqual(size.width / size.height, 0.75, accuracy: 0.01, "The shape is kept")
    }

    func testASmallPhotoIsLeftAlone() throws {
        let store = WallpaperStore(directory: directory)
        try store.save(imageData: jpeg(width: 600, height: 900))
        let size = try XCTUnwrap(store.image()).size
        XCTAssertEqual(size.width, 600, accuracy: 1)
        XCTAssertEqual(size.height, 900, accuracy: 1)
    }

    func testRemovingThePhotoDeletesTheFile() throws {
        let store = WallpaperStore(directory: directory)
        try store.save(imageData: jpeg(width: 300, height: 600))
        store.remove()
        XCTAssertFalse(store.hasPhoto)
        XCTAssertFalse(FileManager.default.fileExists(atPath: store.url.path))
    }

    func testSomethingThatIsNotAnImageIsRejectedAndStoresNothing() {
        let store = WallpaperStore(directory: directory)
        XCTAssertThrowsError(try store.save(imageData: Data("not a picture".utf8)))
        XCTAssertFalse(store.hasPhoto)
    }

    func testTheWallpaperFolderIsPartOfTheProtectedStorage() throws {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent("storage-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: root) }
        let storage = StorageLocations(root: root)
        try storage.prepare()
        XCTAssertTrue(FileManager.default.fileExists(atPath: storage.wallpaperDirectory.path), "Next to the store and audio/")
        XCTAssertTrue(storage.wallpaperDirectory.path.hasPrefix(root.path), "Inside the folder that is excluded from backup")
    }
}
