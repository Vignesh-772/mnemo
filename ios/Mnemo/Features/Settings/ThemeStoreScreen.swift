import StoreKit
import SwiftUI

/// Settings → Appearance → Theme Store (spec-pro-backup M5.4): every theme in three
/// sections, Free, Pro and Exclusive. Locked themes open a live preview; exclusives can
/// be bought on the card; with ads on, a locked theme can be tried for 24 hours.
struct ThemeStoreScreen: View {
    @Environment(AppContainer.self) private var app
    @Environment(\.mnemo) private var theme

    @State private var preview: ProSubject?
    @State private var showUnlock = false
    @State private var busyTheme: String?
    @State private var note: String?

    private let columns = [GridItem(.flexible(), spacing: 12), GridItem(.flexible(), spacing: 12)]

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Metrics.unit * 3) {
                if let trial = app.themes.activeTrial, let tried = app.catalog.theme(id: trial.themeID) {
                    trialBanner(tried, until: trial.until)
                }
                if let note {
                    Text(note).font(theme.typography.caption).foregroundStyle(theme.textSecondary)
                }
                section("Free", tier: .free)
                section("Pro", tier: .pro, footer: app.entitlements.isPro ? nil : "Included with Mnemo Pro.")
                section("Exclusive", tier: .paid, footer: "Each one is a one-time purchase and includes its own wallpaper and reminder sound.")
            }
            .padding(.horizontal, Metrics.screenPadding)
            .padding(.vertical, Metrics.unit * 2)
        }
        .mnemoScreen()
        .mnemoTitle("Theme Store")
        .sheet(item: $preview) { subject in
            ProPreviewSheet(subject: subject)
        }
        .proUnlockSheet(isPresented: $showUnlock)
        .task { await app.entitlements.loadProducts() }
        .onAppear { Task { await app.ads.loadRewarded() } }
    }

    private func section(_ title: String, tier: Theme.Tier, footer: String? = nil) -> some View {
        let themes = app.catalog.themes.filter { $0.tier == tier }
        return VStack(alignment: .leading, spacing: Metrics.unit * 1.5) {
            Text(title)
                .font(theme.typography.sectionTitle)
                .accessibilityAddTraits(.isHeader)
            LazyVGrid(columns: columns, spacing: 14) {
                ForEach(themes) { item in
                    ThemeCard(
                        item: item,
                        isBusy: busyTheme == item.id,
                        onTap: { tapped(item) },
                        onBuy: { Task { await buy(item) } },
                        onTry: { Task { await tryForADay(item) } }
                    )
                }
            }
            if let footer {
                Text(footer).font(theme.typography.caption).foregroundStyle(theme.textSecondary)
            }
        }
    }

    private func trialBanner(_ tried: Theme, until: Date) -> some View {
        HStack(spacing: 8) {
            Image(systemName: "clock").accessibilityHidden(true)
            Text("Trying \(tried.name) until \(until.formatted(date: .omitted, time: .shortened)).")
                .font(theme.typography.label)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .mnemoCard(padding: 12)
        .accessibilityElement(children: .combine)
    }

    // MARK: Actions

    private func tapped(_ item: Theme) {
        if app.themes.isUnlocked(item) {
            app.themes.select(item)
        } else {
            preview = .theme(item)
        }
    }

    private func buy(_ item: Theme) async {
        guard app.config.config.paywallEnabled, let product = app.entitlements.product(for: item) else {
            showUnlock = true   // "coming soon" while the paywall is off
            return
        }
        busyTheme = item.id
        defer { busyTheme = nil }
        switch await app.entitlements.purchase(product) {
        case .purchased: app.themes.select(item); note = "\(item.name) is yours."
        case .pending: note = "Your purchase is waiting for approval."
        case .cancelled: break
        case .failed(let message): note = message
        }
    }

    private func tryForADay(_ item: Theme) async {
        busyTheme = item.id
        defer { busyTheme = nil }
        if await app.ads.showRewarded() {
            app.themes.startTrial(for: item)
            note = nil
        } else {
            note = "No ad is available right now. Try again in a moment."
        }
    }
}

private struct ThemeCard: View {
    @Environment(AppContainer.self) private var app
    @Environment(\.mnemo) private var current
    @Environment(\.colorScheme) private var systemScheme

    let item: Theme
    let isBusy: Bool
    let onTap: () -> Void
    let onBuy: () -> Void
    let onTry: () -> Void

    private var scheme: ColorScheme { app.settings.appearance.colorScheme ?? systemScheme }
    private var palette: ThemePalette { item.palette(for: scheme) }
    private var unlocked: Bool { app.themes.isUnlocked(item) }
    private var inUse: Bool { app.themes.current.id == item.id }
    private var onTrial: Bool { app.themes.activeTrial?.themeID == item.id && !unlocked }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Button(action: onTap) { swatch }
                .buttonStyle(.plain)
                .accessibilityLabel(accessibilityLabel)
                .accessibilityAddTraits(inUse ? .isSelected : [])
            HStack(alignment: .firstTextBaseline) {
                Text(item.name).font(current.typography.label.weight(.semibold)).lineLimit(1)
                Spacer(minLength: 4)
                badge
            }
            actions
        }
    }

    private var swatch: some View {
        let typography = Typography.resolve(theme: item, fontID: "system")
        return ZStack(alignment: .topLeading) {
            Color(hex: palette.background)
            if let wallpaper = item.wallpaper, let thumb = WallpaperImages.bundled(wallpaper, thumbnail: true) {
                Image(uiImage: thumb).resizable().scaledToFill()
            }
            VStack {
                Text("Aa")
                    .font(typography.display(.title, size: 30, weight: .semibold))
                    .foregroundStyle(Color(hex: palette.text))
                    .frame(maxWidth: .infinity, alignment: .leading)
                Spacer()
                HStack(spacing: 6) {
                    dot(palette.primary)
                    dot(palette.accent)
                    dot(palette.textSecondary)
                    Spacer()
                    if inUse {
                        Image(systemName: "checkmark.circle.fill").foregroundStyle(Color(hex: palette.primary))
                            .accessibilityHidden(true)
                    }
                }
            }
            .padding(10)
        }
        .frame(height: 112)
        .clipShape(RoundedRectangle(cornerRadius: Metrics.cardRadius, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: Metrics.cardRadius, style: .continuous)
                .strokeBorder(inUse ? current.primary : current.outline, lineWidth: inUse ? 2.5 : 1)
        )
        .contentShape(Rectangle())
    }

    private func dot(_ hex: String) -> some View {
        Circle().fill(Color(hex: hex)).frame(width: 14, height: 14)
            .overlay(Circle().strokeBorder(Color(hex: palette.text).opacity(0.15), lineWidth: 0.5))
    }

    @ViewBuilder
    private var badge: some View {
        switch item.tier {
        case .free:
            EmptyView()
        case .pro:
            badgeLabel("Pro", filled: !unlocked)
        case .paid:
            if unlocked {
                badgeLabel("Owned", filled: false)
            } else {
                badgeLabel(app.entitlements.product(for: item)?.displayPrice ?? "$0.99", filled: true)
            }
        }
    }

    private func badgeLabel(_ text: String, filled: Bool) -> some View {
        Text(text)
            .font(current.typography.caption.weight(.semibold))
            .padding(.horizontal, 8)
            .padding(.vertical, 2)
            .foregroundStyle(filled ? current.onPrimary : current.textSecondary)
            .background(filled ? current.primary : current.surfaceVariant, in: Capsule())
    }

    /// Buy and Try buttons for a locked theme.
    @ViewBuilder
    private var actions: some View {
        if onTrial {
            Text("Trying it for 24 h").font(current.typography.caption).foregroundStyle(current.accent)
        } else if !unlocked {
            HStack(spacing: 8) {
                if item.tier == .paid {
                    Button(action: onBuy) {
                        Text(isBusy ? "…" : "Buy").font(current.typography.caption.weight(.semibold)).padding(.horizontal, 10).frame(minHeight: 32)
                            .foregroundStyle(current.onPrimary)
                            .background(current.primary, in: Capsule())
                            .minTouchTarget()
                    }
                    .disabled(isBusy)
                    .accessibilityLabel("Buy \(item.name)")
                }
                if app.ads.shouldShowAds && !app.entitlements.isPro {
                    Button(action: onTry) {
                        Text("Try for 24 h").font(current.typography.caption.weight(.semibold)).padding(.horizontal, 10).frame(minHeight: 32)
                            .foregroundStyle(current.text)
                            .background(current.surfaceVariant, in: Capsule())
                            .minTouchTarget()
                    }
                    .disabled(isBusy)
                    .accessibilityLabel("Try \(item.name) for 24 hours")
                }
            }
        }
    }

    private var accessibilityLabel: String {
        var parts = ["\(item.name) theme"]
        switch item.tier {
        case .free: break
        case .pro: parts.append(unlocked ? "Pro" : "Pro, locked")
        case .paid: parts.append(unlocked ? "owned" : "exclusive, \(app.entitlements.product(for: item)?.displayPrice ?? "not owned")")
        }
        if inUse { parts.append("in use") }
        return parts.joined(separator: ", ")
    }
}
