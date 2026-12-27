import SwiftUI
import UIKit

/// Moves the large title of the screen it is on further in. A large title sits at the navigation bar's margin
/// whatever margins the list under it has, and SwiftUI has no way to set that margin. UIKit keeps the system's
/// margin when asked for less.
struct LargeTitleInset: UIViewControllerRepresentable {
    let leading: CGFloat

    func makeUIViewController(context: Context) -> Controller { Controller() }

    func updateUIViewController(_ controller: Controller, context: Context) {
        controller.leading = leading
    }

    final class Controller: UIViewController {
        var leading: CGFloat = 0 {
            didSet { apply() }
        }
        private var isShown = false

        override func viewWillAppear(_ animated: Bool) {
            super.viewWillAppear(animated)
            isShown = true
            apply()
        }

        // The bar is shared by the whole stack, so a pushed screen's back button would move too.
        override func viewWillDisappear(_ animated: Bool) {
            super.viewWillDisappear(animated)
            isShown = false
            apply()
        }

        private func apply() {
            guard let navigation = navigationController, let top = navigation.topViewController else { return }
            navigation.navigationBar.directionalLayoutMargins.leading =
                isShown ? leading : top.systemMinimumLayoutMargins.leading
        }
    }
}
