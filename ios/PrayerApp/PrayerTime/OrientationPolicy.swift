import UIKit

enum OrientationPolicy {
    static func supportedOrientations(
        idiom: UIUserInterfaceIdiom, allowLandscape: Bool, inSession: Bool
    ) -> UIInterfaceOrientationMask {
        if idiom == .pad { return .allButUpsideDown }
        return allowLandscape && inSession ? .allButUpsideDown : .portrait
    }

    /// Nil leaves the screen as it is.
    static func orientationAtSessionStart(
        idiom: UIUserInterfaceIdiom, screen: CGSize, allowLandscape: Bool
    ) -> UIInterfaceOrientationMask? {
        // An open Duo is a phone too, 669 pt at its shortest, where a closed one is 466.
        guard idiom == .phone, allowLandscape, min(screen.width, screen.height) <= 500 else { return nil }
        // Either side, so a phone already held wide is not turned upside down.
        return .landscape
    }
}
