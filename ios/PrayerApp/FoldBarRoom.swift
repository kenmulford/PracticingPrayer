import SwiftUI
import UIKit

/// Half folded, the system holds a split view's leading column off the fold through the safe area of the column's
/// navigation controller. A margin inside the column moves its content and not its bar, so `room` is taken back from
/// the navigation controller, and both move together.
struct FoldBarRoom: UIViewControllerRepresentable {
    let room: CGFloat

    func makeUIViewController(context: Context) -> Controller { Controller() }

    func updateUIViewController(_ controller: Controller, context: Context) {
        // The fold is on the leading column's trailing side.
        let isRightToLeft = context.environment.layoutDirection == .rightToLeft
        controller.insets = UIEdgeInsets(
            top: 0, left: isRightToLeft ? -room : 0, bottom: 0, right: isRightToLeft ? 0 : -room)
    }

    final class Controller: UIViewController {
        var insets = UIEdgeInsets.zero {
            didSet { if insets != oldValue { apply() } }
        }

        override func viewIsAppearing(_ animated: Bool) {
            super.viewIsAppearing(animated)
            apply()
        }

        override func viewDidDisappear(_ animated: Bool) {
            super.viewDidDisappear(animated)
            apply()
        }

        // Nothing while the column is off screen: a collapsed split view can show the open page over it on the same
        // navigation controller, and a column left there need not hear of the change to 0.
        private func apply() {
            navigationController?.additionalSafeAreaInsets = view.window == nil ? .zero : insets
        }
    }
}

extension View {
    /// The leading column of a split at a top to bottom fold. With `barRoom` taken back, the column needs the flat
    /// margin in place of `margin`, so its rows stay where they were.
    func leadingFoldColumn(margin: CGFloat, barRoom: CGFloat) -> some View {
        foldMargin(.trailing, barRoom > 0 ? FoldLayout.Fold.columnMargin : margin)
            .background(FoldBarRoom(room: barRoom).ignoresSafeArea())
    }
}
