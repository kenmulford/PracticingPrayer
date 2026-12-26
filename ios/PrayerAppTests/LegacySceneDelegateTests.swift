import Testing
import UIKit
@testable import PrayerApp

@MainActor
struct LegacySceneDelegateTests {
    @Test func opensTheWindowForASceneWithNoWindow() {
        #expect(LegacySceneDelegate.shouldOpenWindow(among: []))
    }

    @Test func opensTheWindowForASceneWithOnlyHiddenWindows() throws {
        let hidden = try window(isHidden: true)

        #expect(LegacySceneDelegate.shouldOpenWindow(among: [hidden]))
    }

    // The levels of the PIN sheet window and the privacy cover window.
    @Test func opensTheWindowForASceneWithOnlyOverlayWindows() throws {
        let overlays = [try window(level: .normal + 1), try window(level: .alert + 1)]
        defer { overlays.forEach { $0.isHidden = true } }

        #expect(LegacySceneDelegate.shouldOpenWindow(among: overlays))
    }

    @Test func opensTheWindowBesideAWindowThatHasNoRootViewController() throws {
        let empty = try window(hasRoot: false)
        defer { empty.isHidden = true }

        #expect(LegacySceneDelegate.shouldOpenWindow(among: [empty]))
    }

    @Test func leavesASceneThatAlreadyShowsAnInterfaceWindow() throws {
        let windows = [try window(level: .alert + 1), try window()]
        defer { windows.forEach { $0.isHidden = true } }

        #expect(!LegacySceneDelegate.shouldOpenWindow(among: windows))
    }

    private func window(
        level: UIWindow.Level = .normal, isHidden: Bool = false, hasRoot: Bool = true
    ) throws -> UIWindow {
        let scene = try #require(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        window.windowLevel = level
        if hasRoot { window.rootViewController = UIViewController() }
        window.isHidden = isHidden
        return window
    }
}
