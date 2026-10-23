import SwiftUI

/// Spacing and shape from spec §7: an 8-pt grid, 20-pt screen padding, card
/// radius 16, chip radius 12.
enum Metrics {
    static let unit: CGFloat = 8
    static let screenPadding: CGFloat = 20
    static let cardRadius: CGFloat = 16
    static let chipRadius: CGFloat = 12
    static let minTouchTarget: CGFloat = 44
}

// MARK: - Mood colour

extension Mood {
    /// Calendar dots and mood accents. These carry the colour of the app (spec
    /// §7: one accent per theme, moods bring the rest), so they are fixed across
    /// themes and chosen to stay distinct from each other on both backgrounds.
    var color: Color {
        switch self {
        case .great: Color(hex: "#3FA66B")
        case .good: Color(hex: "#8DB64A")
        case .okay: Color(hex: "#E0B23A")
        case .low: Color(hex: "#E58A3C")
        case .bad: Color(hex: "#D2574F")
        }
    }
}

// MARK: - Card and screen styling

private struct CardModifier: ViewModifier {
    @Environment(\.mnemo) private var theme
    @Environment(\.displayScale) private var displayScale
    var padding: CGFloat

    func body(content: Content) -> some View {
        let shape = RoundedRectangle(cornerRadius: Metrics.cardRadius, style: .continuous)
        content
            .padding(padding)
            // Over a wallpaper the card keeps 92% of its surface colour (spec M5.4), so
            // the text on it reads the same whatever the picture is.
            .background(theme.surface.opacity(theme.wallpaper == nil ? 1 : 0.92), in: shape)
            // A hairline outline instead of a shadow keeps the paper-like calm.
            .overlay(shape.strokeBorder(theme.outline, lineWidth: max(1 / displayScale, 0.5)))
    }
}

private struct ScreenModifier: ViewModifier {
    @Environment(\.mnemo) private var theme
    var showsWallpaper: Bool

    func body(content: Content) -> some View {
        content
            .background {
                if showsWallpaper {
                    WallpaperBackground()
                } else {
                    theme.background.ignoresSafeArea()
                }
            }
            .toolbarBackground(theme.background, for: .navigationBar)
            .foregroundStyle(theme.text)
    }
}

private struct TitleModifier: ViewModifier {
    @Environment(\.mnemo) private var theme
    let title: String

    func body(content: Content) -> some View {
        content
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                // Headings use the theme's display font, which the system title cannot.
                ToolbarItem(placement: .principal) {
                    Text(title)
                        .font(theme.typography.screenTitle)
                        .foregroundStyle(theme.text)
                        // The navigation bar already announces its title.
                        .accessibilityHidden(true)
                }
            }
    }
}

extension View {
    func mnemoCard(padding: CGFloat = 16) -> some View { modifier(CardModifier(padding: padding)) }
    /// `wallpaper: true` is for the Timeline and the Editor, which sit on the wallpaper.
    func mnemoScreen(wallpaper: Bool = false) -> some View { modifier(ScreenModifier(showsWallpaper: wallpaper)) }
    func mnemoTitle(_ title: String) -> some View { modifier(TitleModifier(title: title)) }
}

// MARK: - Buttons

/// The app's filled button. `.borderedProminent` would take its label colour from
/// the surrounding `foregroundStyle`; this one always uses the theme's
/// `onPrimary` on `primary`, the pair the contrast tests check.
struct PrimaryButtonStyle: ButtonStyle {
    @Environment(\.mnemo) private var theme
    @Environment(\.isEnabled) private var isEnabled
    var fullWidth = true

    func makeBody(configuration: Configuration) -> some View {
        let shape = RoundedRectangle(cornerRadius: Metrics.cardRadius, style: .continuous)
        configuration.label
            .font(theme.typography.body(.body, size: 17, weight: .semibold))
            .foregroundStyle(theme.onPrimary)
            .padding(.horizontal, Metrics.unit * 3)
            .frame(maxWidth: fullWidth ? .infinity : nil, minHeight: 52)
            .background(theme.primary.opacity(isEnabled ? (configuration.isPressed ? 0.85 : 1) : 0.4), in: shape)
            .contentShape(shape)
    }
}

extension ButtonStyle where Self == PrimaryButtonStyle {
    static var mnemoPrimary: PrimaryButtonStyle { PrimaryButtonStyle() }
    static var mnemoPrimaryCompact: PrimaryButtonStyle { PrimaryButtonStyle(fullWidth: false) }
}

extension View {
    /// Makes the whole 44 x 44 pt area tappable. The frame has to sit inside a
    /// button's label: around the button it would not enlarge the hit area.
    func minTouchTarget() -> some View {
        frame(minWidth: Metrics.minTouchTarget, minHeight: Metrics.minTouchTarget)
            .contentShape(Rectangle())
    }
}

// MARK: - Chips

/// A rounded label for dates, places and tags. Visible height is 36 pt; the
/// padding around it brings the tap target to 44 pt.
struct ChipLabel: View {
    @Environment(\.mnemo) private var theme
    let title: String
    var systemImage: String?
    var isProminent = false
    var showsRemove = false

    var body: some View {
        HStack(spacing: 6) {
            if let systemImage {
                Image(systemName: systemImage).imageScale(.small).accessibilityHidden(true)
            }
            Text(title).font(theme.typography.label).lineLimit(1)
            if showsRemove {
                Image(systemName: "xmark").imageScale(.small).accessibilityHidden(true)
            }
        }
        .padding(.horizontal, 12)
        .frame(minHeight: 36)
        .foregroundStyle(isProminent ? theme.onPrimary : theme.text)
        .background(
            isProminent ? theme.primary : theme.surfaceVariant,
            in: RoundedRectangle(cornerRadius: Metrics.chipRadius, style: .continuous)
        )
        .padding(.vertical, 4)
        .contentShape(Rectangle())
    }
}

/// A small non-interactive chip, as on timeline cards.
struct PlaceChip: View {
    @Environment(\.mnemo) private var theme
    let name: String

    var body: some View {
        HStack(spacing: 4) {
            Image(systemName: "mappin.and.ellipse").imageScale(.small)
            Text(name).font(theme.typography.caption).lineLimit(1)
        }
        .foregroundStyle(theme.textSecondary)
        .padding(.horizontal, 10)
        .padding(.vertical, 4)
        .background(theme.surfaceVariant, in: RoundedRectangle(cornerRadius: Metrics.chipRadius, style: .continuous))
        .accessibilityLabel("Place: \(name)")
    }
}

/// Wraps its children onto new lines, for tag chips.
struct FlowLayout: Layout {
    var spacing: CGFloat = 8
    var lineSpacing: CGFloat = 0

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? .infinity
        let rows = arrange(subviews: subviews, width: width)
        let height = rows.reduce(0) { $0 + $1.height } + CGFloat(max(rows.count - 1, 0)) * lineSpacing
        let usedWidth = rows.map(\.width).max() ?? 0
        return CGSize(width: proposal.width ?? usedWidth, height: height)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var y = bounds.minY
        for row in arrange(subviews: subviews, width: bounds.width) {
            var x = bounds.minX
            for item in row.items {
                subviews[item.index].place(at: CGPoint(x: x, y: y), proposal: ProposedViewSize(item.size))
                x += item.size.width + spacing
            }
            y += row.height + lineSpacing
        }
    }

    private struct Row {
        var items: [(index: Int, size: CGSize)] = []
        var width: CGFloat = 0
        var height: CGFloat = 0
    }

    private func arrange(subviews: Subviews, width: CGFloat) -> [Row] {
        var rows: [Row] = [Row()]
        for index in subviews.indices {
            let size = subviews[index].sizeThatFits(.unspecified)
            let needed = rows[rows.count - 1].items.isEmpty ? size.width : rows[rows.count - 1].width + spacing + size.width
            if needed > width, !rows[rows.count - 1].items.isEmpty {
                rows.append(Row())
            }
            var row = rows[rows.count - 1]
            row.width = row.items.isEmpty ? size.width : row.width + spacing + size.width
            row.height = max(row.height, size.height)
            row.items.append((index, size))
            rows[rows.count - 1] = row
        }
        return rows
    }
}

// MARK: - Formatting

enum Formatters {
    /// Formatters follow the calendar they are given, including its time zone, so
    /// a day key is always shown as the same local day it was made from.
    private static func formatter(template: String, calendar: Calendar = .current) -> DateFormatter {
        let f = DateFormatter()
        f.calendar = calendar
        f.timeZone = calendar.timeZone
        f.setLocalizedDateFormatFromTemplate(template)
        return f
    }

    /// "9:41 PM", in the person's own 12 or 24-hour style.
    static func time(_ date: Date) -> String {
        formatter(template: "jmm").string(from: date)
    }

    /// "Today", "Yesterday", or "Thu, 23 Oct" (with the year once it is not this one).
    static func dayHeading(for key: String, now: Date = Date(), calendar: Calendar = .current) -> String {
        let today = DayKey.string(from: now, calendar: calendar)
        if key == today { return "Today" }
        if key == DayKey.addingDays(-1, to: today, calendar: calendar) { return "Yesterday" }
        guard let date = DayKey.date(from: key, calendar: calendar) else { return key }
        let sameYear = DayKey.parts(of: key)?.year == DayKey.parts(of: today)?.year
        return formatter(template: sameYear ? "EEEdMMM" : "EEEdMMMy", calendar: calendar).string(from: date)
    }

    /// "Thursday, 23 October 2025".
    static func longDate(for key: String, calendar: Calendar = .current) -> String {
        guard let date = DayKey.date(from: key, calendar: calendar) else { return key }
        return formatter(template: "EEEEdMMMMy", calendar: calendar).string(from: date)
    }

    /// "October 2025".
    static func monthYear(_ date: Date) -> String {
        formatter(template: "MMMMy").string(from: date)
    }

    /// "1:05" for a clip length.
    static func duration(milliseconds: Int) -> String {
        duration(seconds: Double(milliseconds) / 1000)
    }

    static func duration(seconds: Double) -> String {
        let total = max(Int(seconds.rounded()), 0)
        return String(format: "%d:%02d", total / 60, total % 60)
    }
}

// MARK: - Wallpaper

/// The background of the Timeline and the Editor: the theme's colour, and the wallpaper
/// over it when one is on. Cards on top keep their surface colour at 92%.
struct WallpaperBackground: View {
    @Environment(\.mnemo) private var theme
    @Environment(AppContainer.self) private var app

    var body: some View {
        ZStack {
            theme.background
            if let wallpaper = theme.wallpaper, let image = image(for: wallpaper) {
                GeometryReader { proxy in
                    Image(uiImage: image)
                        .resizable()
                        .scaledToFill()
                        .frame(width: proxy.size.width, height: proxy.size.height)
                        .clipped()
                }
            }
        }
        .ignoresSafeArea()
        .accessibilityHidden(true)
    }

    private func image(for wallpaper: Wallpaper) -> UIImage? {
        switch wallpaper {
        case .bundled(let id): WallpaperImages.bundled(id)
        case .custom: app.wallpapers.image()
        }
    }
}
