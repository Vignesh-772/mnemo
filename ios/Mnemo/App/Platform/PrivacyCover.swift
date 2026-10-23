import SwiftUI
import UIKit

/// A blurred cover laid over the app's key window.
///
/// It is a UIKit view on the window, not a SwiftUI overlay, because only a view
/// on the window sits above sheets and full-screen covers. A diary open in the
/// editor must be hidden in the app switcher too.
@MainActor
final class PrivacyCover {
    private var coverView: UIVisualEffectView?
    private let makeContent: () -> AnyView

    init(makeContent: @escaping () -> AnyView) {
        self.makeContent = makeContent
    }

    private var keyWindow: UIWindow? {
        UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .flatMap(\.windows)
            .first(where: \.isKeyWindow)
    }

    func setVisible(_ visible: Bool) {
        visible ? show() : hide()
    }

    private func show() {
        guard coverView == nil, let window = keyWindow else { return }
        // A keyboard left up would sit above the cover and keep its suggestions.
        window.endEditing(true)

        let blur = UIVisualEffectView(effect: UIBlurEffect(style: .systemThickMaterial))
        blur.frame = window.bounds
        blur.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        blur.accessibilityViewIsModal = true

        let host = UIHostingController(rootView: makeContent())
        host.view.backgroundColor = .clear
        host.view.frame = blur.contentView.bounds
        host.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        blur.contentView.addSubview(host.view)

        window.addSubview(blur)
        coverView = blur
    }

    private func hide() {
        coverView?.removeFromSuperview()
        coverView = nil
    }
}
