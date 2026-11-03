import StoreKit
import SwiftUI

/// The real paywall (spec-pro-backup M5.3). `SubscriptionStoreView` shows the price and
/// the free week straight from the App Store, with the restore button and the policy
/// links the App Store requires. The product id is listed directly, not the group id,
/// because the App Store Connect group id does not exist until the group is created.
struct PaywallView: View {
    @Environment(AppContainer.self) private var app
    @Environment(\.mnemo) private var theme
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Group {
                // A Pro day alone still shows the store: the day ends, a subscription doesn't.
                if app.entitlements.storeEntitlements.isPro {
                    ProActiveView()
                } else {
                    storeView
                }
            }
            .mnemoTitle("Mnemo Pro")
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) { Button("Close") { dismiss() } }
            }
        }
    }

    private var storeView: some View {
        pinnedControls(
            SubscriptionStoreView(productIDs: [ProductIDs.proMonthly]) {
                PaywallMarketing()
            }
        )
        .subscriptionStoreButtonLabel(.multiline)
        .storeButton(.visible, for: .restorePurchases)
        // One way out only: the navigation bar's Close. The store view adds its own X in a sheet.
        .storeButton(.hidden, for: .cancellation)
        .subscriptionStorePolicyDestination(url: StoreLinks.privacyPolicy, for: .privacyPolicy)
        .subscriptionStorePolicyDestination(url: StoreLinks.termsOfService, for: .termsOfService)
        .onInAppPurchaseCompletion { _, result in
            if case .success(.success) = result {
                await app.entitlements.refresh()
                dismiss()
            }
        }
        .tint(theme.primary)
    }
}

extension PaywallView {
    /// The subscribe button, with its price and free week, stays in view while the benefits scroll above it.
    /// iOS 17 has no placement option, so there the controls follow the content instead; the
    /// marketing block is kept short so they are usually on screen anyway.
    @ViewBuilder
    fileprivate func pinnedControls<Content: View>(_ view: Content) -> some View {
        if #available(iOS 18.0, *) {
            view.subscriptionStoreControlStyle(.compactPicker, placement: .buttonsInBottomBar)
        } else {
            view
        }
    }
}

/// Above the store buttons: a hero, then the benefits of spec §8, then the Pro day.
private struct PaywallMarketing: View {
    @Environment(AppContainer.self) private var app
    @Environment(\.mnemo) private var theme

    var body: some View {
        VStack(alignment: .leading, spacing: Metrics.unit * 2) {
            VStack(spacing: Metrics.unit / 2) {
                Image(systemName: "sparkles")
                    .font(.system(size: 30, weight: .light))
                    .foregroundStyle(theme.accent)
                    .accessibilityHidden(true)
                Text("Make Mnemo yours")
                    .font(theme.typography.display(.title, size: 26, weight: .semibold))
                    .multilineTextAlignment(.center)
                    .accessibilityAddTraits(.isHeader)
            }
            .frame(maxWidth: .infinity)
            ProBenefitsList(spacing: Metrics.unit * 1.5)
            AlwaysFreeNote(framed: false)
            ProDayStatus()
            // The free day sits just above the subscribe controls (spec-pro-backup M5.4).
            if app.ads.isProDayOffered {
                ProDayButton().frame(maxWidth: .infinity)
            }
        }
        .foregroundStyle(theme.text)
        .padding(.horizontal, Metrics.screenPadding)
        .padding(.top, Metrics.unit * 2)
        .containerBackground(theme.background, for: .subscriptionStoreFullHeight)
    }
}

/// What a subscriber sees instead of the store: thanks, the benefits, and a way to manage the plan.
private struct ProActiveView: View {
    @Environment(AppContainer.self) private var app
    @Environment(\.mnemo) private var theme
    @State private var showManage = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Metrics.unit * 3) {
                VStack(spacing: Metrics.unit) {
                    Image(systemName: "checkmark.seal.fill")
                        .font(.system(size: 44))
                        .foregroundStyle(theme.accent)
                        .accessibilityHidden(true)
                    Text("You have Mnemo Pro")
                        .font(theme.typography.display(.title, size: 28, weight: .semibold))
                        .accessibilityAddTraits(.isHeader)
                    Text("Thank you. Everything below is unlocked.")
                        .font(theme.typography.body())
                        .foregroundStyle(theme.textSecondary)
                }
                .frame(maxWidth: .infinity)
                ProBenefitsList()
                Button("Manage subscription") { showManage = true }
                    .buttonStyle(.mnemoPrimary)
            }
            .padding(Metrics.screenPadding)
        }
        .mnemoScreen()
        .manageSubscriptionsSheet(isPresented: $showManage)
    }
}

/// What a locked item leads to: the paywall when `paywall_enabled` is on, the Pro day
/// sheet while it is off and a Pro day can be earned, and a small "coming soon" sheet
/// otherwise (spec §4.9).
struct ProUnlockView: View {
    @Environment(AppContainer.self) private var app

    var body: some View {
        if app.config.config.paywallEnabled {
            PaywallView()
        } else if app.ads.isProDayOffered {
            ProDaySheet()
        } else {
            ProComingSoonSheet()
        }
    }
}

extension View {
    func proUnlockSheet(isPresented: Binding<Bool>) -> some View {
        sheet(isPresented: isPresented) { ProUnlockView() }
    }
}
