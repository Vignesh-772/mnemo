import StoreKit
import SwiftUI

/// Settings → Appearance → Theme Store (spec-pro-backup M5.4): every theme in three
/// sections, Free, Pro and Exclusive. Locked themes open a live preview; exclusives can
/// be bought on the card while the paywall is on; while a Pro day can be earned, a
/// locked theme can be tried for 24 hours, with all of Pro (spec-pro-backup M5.4).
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
                if let trial = app.themes.activeTrial, let tried = app.catalog.theme(id: trial.themeID),
                   !app.themes.isUnlocked(tried) || app.entitlements.isProDayOnly {
                    trialBanner(tried, until: trial.until)
                } else {
                    ProDayStatus()
                }
                if let note {
                    Text(note).font(theme.typography.caption).foregroundStyle(theme.textSecondary)
                }
                section("Free", tier: .free)
                if app.showsPro {
                    section("Pro", tier: .pro, footer: app.entitlements.isPro ? nil : "Included with Mnemo Pro.")
                    section("Exclusive", tier: .paid, footer: "Each one is a one-time purchase and includes its own wallpaper and reminder sound.")
                }
            }
            .padding(.horizontal, Metrics.screenPadding)
            .padding(.vertical, Metrics.unit * 2)
        }
        .mnemoScreen()
        .mnemoTitle(app.showsPro ? "Theme Store" : "Themes")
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
            Text("Trying \(tried.name) until \(Self.endText(until)).")
                .font(theme.typography.label)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .mnemoCard(padding: 12)
        .accessibilityElement(children: .combine)
    }

    /// "today at 3:05 PM" or "tomorrow at 3:05 PM": a 24-hour trial ends within a day or so,
    /// and a bare clock time would not say which one.
    private static func endText(_ date: Date) -> String {
        let time = date.formatted(date: .omitted, time: .shortened)
        let calendar = Calendar.current
        if calendar.isDateInToday(date) { return "today at \(time)" }
        if calendar.isDateInTomorrow(date) { return "tomorrow at \(time)" }
        return date.formatted(date: .abbreviated, time: .shortened)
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
        switch await app.earnProDay(trying: item) {
        case .earned, .notEarned:
            note = nil
        case .unavailable:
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
                Text(item.name).font(current.typography.label.weight(.semibold)).lineLimit(2)
                Spacer(minLength: 4)
                badge
            }
            actions
        }
    }

    private var swatch: some View {
        let typography = Typography.resolve(theme: item, fontID: "system")
        let thumb = item.wallpaper.flatMap { WallpaperImages.bundled($0, thumbnail: true) }
        return Color(hex: palette.background)
            .overlay {
                // An overlay rather than a stack child: a scaled-to-fill image would
                // otherwise stretch the swatch and push the sample out of view.
                if let thumb {
                    Image(uiImage: thumb).resizable().scaledToFill()
                }
            }
            .clipped()
            .overlay { sample(typography: typography, onWallpaper: thumb != nil) }
            .frame(height: 112)
            .clipShape(RoundedRectangle(cornerRadius: Metrics.cardRadius, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: Metrics.cardRadius, style: .continuous)
                    .strokeBorder(inUse ? current.primary : current.outline, lineWidth: inUse ? 2.5 : 1)
            )
            .contentShape(Rectangle())
    }

    /// The "Aa" and the palette dots. On a wallpaper they sit on a surface chip at 92%,
    /// as cards do in the app, so they stay legible whatever the picture looks like.
    private func sample(typography: Typography, onWallpaper: Bool) -> some View {
        VStack {
            Text("Aa")
                .font(typography.display(.title, size: 30, weight: .semibold))
                .foregroundStyle(Color(hex: palette.text))
                .frame(maxWidth: .infinity, alignment: .leading)
            Spacer(minLength: 0)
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
        .padding(onWallpaper ? 8 : 0)
        .background {
            if onWallpaper {
                RoundedRectangle(cornerRadius: 10, style: .continuous)
                    .fill(Color(hex: palette.surface).opacity(0.92))
            }
        }
        .padding(10)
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
            } else if app.config.config.paywallEnabled {
                badgeLabel(app.entitlements.product(for: item)?.displayPrice ?? "$0.99", filled: true)
            } else {
                // Not on sale yet, so no price; it can still be tried with a Pro day.
                badgeLabel("Exclusive", filled: true)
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
                // No Buy while the paywall is off: it could only say "coming soon" (spec §4.9).
                if item.tier == .paid, app.config.config.paywallEnabled {
                    Button(action: onBuy) {
                        Text(isBusy ? "…" : "Buy").font(current.typography.caption.weight(.semibold)).padding(.horizontal, 10).frame(minHeight: 32)
                            .foregroundStyle(current.onPrimary)
                            .background(current.primary, in: Capsule())
                            .minTouchTarget()
                    }
                    .disabled(isBusy)
                    .accessibilityLabel("Buy \(item.name)")
                }
                if app.ads.isProDayOffered {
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
