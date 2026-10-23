import GoogleMobileAds
import SwiftUI
import UIKit

/// A native ad styled like an entry card (spec-pro-backup M5.6): labelled "Sponsored",
/// with the AdChoices icon left where the SDK puts it, in the top right corner.
struct NativeAdRow: View {
    @Environment(\.mnemo) private var theme
    let ad: NativeAd

    var body: some View {
        NativeAdCard(ad: ad, palette: NativeAdPalette(theme))
            .listRowSeparator(.hidden)
            .listRowBackground(Color.clear)
            .listRowInsets(EdgeInsets(top: 4, leading: Metrics.screenPadding, bottom: 4, trailing: Metrics.screenPadding))
    }
}

/// The theme's colours, as UIKit needs them.
struct NativeAdPalette: Equatable {
    let surface: UIColor
    let outline: UIColor
    let text: UIColor
    let textSecondary: UIColor
    let primary: UIColor
    let onPrimary: UIColor
    let surfaceOpacity: CGFloat

    @MainActor
    init(_ theme: MnemoTheme) {
        surface = UIColor(theme.surface)
        outline = UIColor(theme.outline)
        text = UIColor(theme.text)
        textSecondary = UIColor(theme.textSecondary)
        primary = UIColor(theme.primary)
        onPrimary = UIColor(theme.onPrimary)
        surfaceOpacity = theme.wallpaper == nil ? 1 : 0.92
    }
}

struct NativeAdCard: UIViewRepresentable {
    let ad: NativeAd
    let palette: NativeAdPalette

    func makeUIView(context: Context) -> NativeAdCardView { NativeAdCardView() }

    func updateUIView(_ view: NativeAdCardView, context: Context) {
        view.configure(with: ad, palette: palette)
    }

    func sizeThatFits(_ proposal: ProposedViewSize, uiView: NativeAdCardView, context: Context) -> CGSize? {
        let width = proposal.width ?? 353
        let fitted = uiView.systemLayoutSizeFitting(
            CGSize(width: width, height: UIView.layoutFittingCompressedSize.height),
            withHorizontalFittingPriority: .required,
            verticalFittingPriority: .fittingSizeLevel
        )
        return CGSize(width: width, height: fitted.height)
    }
}

/// The ad's own view. Every asset view is registered with the SDK, which is what makes
/// impressions and clicks count; the call-to-action button is not interactive itself.
final class NativeAdCardView: NativeAdView {
    private let sponsoredLabel = UILabel()
    private let iconImageView = UIImageView()
    private let headlineLabel = UILabel()
    private let advertiserLabel = UILabel()
    private let bodyLabel = UILabel()
    private let media = MediaView()
    private let actionButton = UIButton(type: .system)
    private var shownAd: NativeAd?

    override init(frame: CGRect) {
        super.init(frame: frame)
        build()
    }

    required init?(coder: NSCoder) { fatalError("init(coder:) is not used") }

    private func build() {
        layer.cornerRadius = Metrics.cardRadius
        layer.cornerCurve = .continuous
        layer.borderWidth = 0.5
        clipsToBounds = true

        sponsoredLabel.text = "Sponsored"
        sponsoredLabel.font = .preferredFont(forTextStyle: .caption1)
        sponsoredLabel.adjustsFontForContentSizeCategory = true

        // Room on the right for the AdChoices icon, which the SDK places in this corner.
        let top = UIStackView(arrangedSubviews: [sponsoredLabel, UIView()])
        top.layoutMargins = UIEdgeInsets(top: 0, left: 0, bottom: 0, right: 28)
        top.isLayoutMarginsRelativeArrangement = true

        iconImageView.contentMode = .scaleAspectFill
        iconImageView.clipsToBounds = true
        iconImageView.layer.cornerRadius = 8
        NSLayoutConstraint.activate([
            iconImageView.widthAnchor.constraint(equalToConstant: 40),
            iconImageView.heightAnchor.constraint(equalToConstant: 40),
        ])

        headlineLabel.font = .preferredFont(forTextStyle: .headline)
        headlineLabel.numberOfLines = 2
        headlineLabel.adjustsFontForContentSizeCategory = true
        advertiserLabel.font = .preferredFont(forTextStyle: .caption1)
        advertiserLabel.adjustsFontForContentSizeCategory = true
        let titles = UIStackView(arrangedSubviews: [headlineLabel, advertiserLabel])
        titles.axis = .vertical
        titles.spacing = 2
        let header = UIStackView(arrangedSubviews: [iconImageView, titles])
        header.spacing = 10
        header.alignment = .center

        bodyLabel.font = .preferredFont(forTextStyle: .subheadline)
        bodyLabel.numberOfLines = 3
        bodyLabel.adjustsFontForContentSizeCategory = true

        media.contentMode = .scaleAspectFill
        media.clipsToBounds = true
        media.layer.cornerRadius = 10
        media.heightAnchor.constraint(equalToConstant: 170).isActive = true

        var configuration = UIButton.Configuration.filled()
        configuration.cornerStyle = .large
        actionButton.configuration = configuration
        actionButton.isUserInteractionEnabled = false

        let content = UIStackView(arrangedSubviews: [top, header, bodyLabel, media, actionButton])
        content.axis = .vertical
        content.spacing = 10
        content.isLayoutMarginsRelativeArrangement = true
        content.layoutMargins = UIEdgeInsets(top: 12, left: 16, bottom: 16, right: 16)
        content.translatesAutoresizingMaskIntoConstraints = false
        addSubview(content)
        NSLayoutConstraint.activate([
            content.topAnchor.constraint(equalTo: topAnchor),
            content.leadingAnchor.constraint(equalTo: leadingAnchor),
            content.trailingAnchor.constraint(equalTo: trailingAnchor),
            content.bottomAnchor.constraint(equalTo: bottomAnchor),
        ])

        headlineView = headlineLabel
        bodyView = bodyLabel
        iconView = iconImageView
        advertiserView = advertiserLabel
        callToActionView = actionButton
        mediaView = media
    }

    func configure(with ad: NativeAd, palette: NativeAdPalette) {
        backgroundColor = palette.surface.withAlphaComponent(palette.surfaceOpacity)
        layer.borderColor = palette.outline.cgColor
        sponsoredLabel.textColor = palette.textSecondary
        headlineLabel.textColor = palette.text
        advertiserLabel.textColor = palette.textSecondary
        bodyLabel.textColor = palette.textSecondary
        actionButton.configuration?.baseBackgroundColor = palette.primary
        actionButton.configuration?.baseForegroundColor = palette.onPrimary

        guard shownAd !== ad else { return }
        shownAd = ad
        headlineLabel.text = ad.headline
        advertiserLabel.text = ad.advertiser
        advertiserLabel.isHidden = ad.advertiser == nil
        bodyLabel.text = ad.body
        bodyLabel.isHidden = ad.body == nil
        iconImageView.image = ad.icon?.image
        iconImageView.isHidden = ad.icon == nil
        actionButton.configuration?.title = ad.callToAction
        actionButton.isHidden = ad.callToAction == nil
        media.mediaContent = ad.mediaContent
        // Last: the SDK reads the registered asset views when the ad is attached.
        nativeAd = ad
    }
}
