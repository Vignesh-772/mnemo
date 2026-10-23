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
                if app.entitlements.isPro {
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
        SubscriptionStoreView(productIDs: [ProductIDs.proMonthly]) {
            PaywallMarketing()
        }
        .subscriptionStoreButtonLabel(.multiline)
        .storeButton(.visible, for: .restorePurchases)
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

/// Above the store buttons: a hero, then the benefits of spec §8.
private struct PaywallMarketing: View {
    @Environment(\.mnemo) private var theme

    var body: some View {
        VStack(alignment: .leading, spacing: Metrics.unit * 3) {
            VStack(spacing: Metrics.unit) {
                Image(systemName: "sparkles")
                    .font(.system(size: 44, weight: .light))
                    .foregroundStyle(theme.accent)
                    .accessibilityHidden(true)
                Text("Make Mnemo yours")
                    .font(theme.typography.display(.title, size: 28, weight: .semibold))
                    .multilineTextAlignment(.center)
                    .accessibilityAddTraits(.isHeader)
            }
            .frame(maxWidth: .infinity)
            ProBenefitsList()
            AlwaysFreeNote()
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

/// What a locked item leads to: the paywall when `paywall_enabled` is on, and a small
/// "coming soon" sheet while it is off (spec-pro-backup M5.3).
struct ProUnlockView: View {
    @Environment(AppContainer.self) private var app

    var body: some View {
        if app.config.config.paywallEnabled {
            PaywallView()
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
