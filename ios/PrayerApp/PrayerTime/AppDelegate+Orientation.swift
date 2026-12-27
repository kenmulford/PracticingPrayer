import UIKit

extension AppDelegate {
    // Static: restored 1.7.2 scenes host AppRoot outside the App environment.
    nonisolated(unsafe) static var isPrayerSessionActive = false
    private static var leftWide = false

    private static var windowScene: UIWindowScene? {
        UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
    }

    static func setPrayerSessionActive(_ active: Bool) {
        // The view can appear again during a session, and must not undo a turn to portrait.
        let starts = active && !isPrayerSessionActive
        isPrayerSessionActive = active
        let scene = windowScene
        scene?.keyWindow?.rootViewController?.setNeedsUpdateOfSupportedInterfaceOrientations()
        if starts, let scene { turnAsAtStart(scene) }
        guard !active, let scene else { return }
        let mask = OrientationPolicy.supportedOrientations(
            idiom: UIDevice.current.userInterfaceIdiom,
            allowLandscape: AppServices.defaultPreferences.prayerTimeLandscape,
            inSession: false)
        scene.requestGeometryUpdate(.iOS(interfaceOrientations: mask))
    }

    // Read on the way out, before UIKit turns a phone held upright back to portrait.
    static func prayerSessionWillDeactivate() {
        leftWide = windowScene?.effectiveGeometry.interfaceOrientation.isLandscape == true
    }

    static func prayerSessionDidActivate() {
        if leftWide, let windowScene { turnAsAtStart(windowScene) }
    }

    private static func turnAsAtStart(_ scene: UIWindowScene) {
        guard let mask = OrientationPolicy.orientationAtSessionStart(
            idiom: UIDevice.current.userInterfaceIdiom, screen: scene.screen.bounds.size,
            allowLandscape: AppServices.defaultPreferences.prayerTimeLandscape)
        else { return }
        turn(scene, to: mask)
    }

    // UIKit refuses the turn while the session's cover is still coming up, so it waits for the cover.
    private static func turn(_ scene: UIWindowScene, to mask: UIInterfaceOrientationMask) {
        var top = scene.keyWindow?.rootViewController
        while let next = top?.presentedViewController { top = next }
        let request = { [top] in
            guard isPrayerSessionActive else { return }
            top?.setNeedsUpdateOfSupportedInterfaceOrientations()
            scene.requestGeometryUpdate(.iOS(interfaceOrientations: mask))
        }
        if top?.transitionCoordinator?.animate(alongsideTransition: nil, completion: { _ in request() }) != true {
            request()
        }
    }

    func application(
        _ application: UIApplication, supportedInterfaceOrientationsFor window: UIWindow?
    ) -> UIInterfaceOrientationMask {
        OrientationPolicy.supportedOrientations(
            idiom: window?.traitCollection.userInterfaceIdiom ?? UIDevice.current.userInterfaceIdiom,
            allowLandscape: AppServices.defaultPreferences.prayerTimeLandscape,
            inSession: Self.isPrayerSessionActive)
    }
}
