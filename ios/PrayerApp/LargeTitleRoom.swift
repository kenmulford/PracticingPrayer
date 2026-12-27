import SwiftUI
import UIKit

/// UIKit can build a split view column's bar, or a pushed page's, with no room for the large title asked for, and
/// SwiftUI has no way to ask again. Sizing the bar to fit gives the title that room.
struct LargeTitleRoom: UIViewControllerRepresentable {
    let isLarge: Bool
    /// A change of it sizes the bar again, because half folding a Duo and opening it flat keep the window's size and
    /// need not lay this view out.
    var isHalfFolded = false

    func makeUIViewController(context: Context) -> Controller { Controller() }

    func updateUIViewController(_ controller: Controller, context: Context) {
        controller.isLarge = isLarge
        controller.isHalfFolded = isHalfFolded
    }

    final class Controller: UIViewController {
        var isLarge = false {
            didSet { if isLarge != oldValue { apply() } }
        }
        var isHalfFolded = false {
            didSet { if isHalfFolded != oldValue { apply() } }
        }

        override func viewDidAppear(_ animated: Bool) {
            super.viewDidAppear(animated)
            apply()
        }

        override func viewDidLayoutSubviews() {
            super.viewDidLayoutSubviews()
            apply()
        }

        // After the layout pass under way, which would size the bar again.
        private func apply() {
            Task { [weak self] in self?.sizeBar() }
        }

        private func sizeBar() {
            guard isLarge, let navigation = navigationController, let page = navigation.topViewController?.view
            else { return }
            // A scrolled list has put the title away, and sizing the bar then would bring it back over the list.
            let isScrolled = scrollViews(in: page).contains { $0.contentOffset.y + $0.adjustedContentInset.top > 1 }
            if !isScrolled { navigation.navigationBar.sizeToFit() }
        }

        private func scrollViews(in view: UIView) -> [UIScrollView] {
            ((view as? UIScrollView).map { [$0] } ?? []) + view.subviews.flatMap { scrollViews(in: $0) }
        }
    }
}
