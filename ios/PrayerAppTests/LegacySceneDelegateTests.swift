import Testing
import UIKit
@testable import PrayerApp

@MainActor
struct LegacySceneDelegateTests {
    @Test func `Opens the window for a scene with no window`() {
        #expect(LegacySceneDelegate.shouldOpenWindow(among: []))
    }

    @Test func `Opens the window for a scene with only hidden windows`() throws {
        let hidden = try window(isHidden: true)

        #expect(LegacySceneDelegate.shouldOpenWindow(among: [hidden]))
    }

    // The levels of the PIN sheet window and the privacy cover window.
    @Test func `Opens the window for a scene with only overlay windows`() throws {
        let overlays = [try window(level: .normal + 1), try window(level: .alert + 1)]
        defer { overlays.forEach { $0.isHidden = true } }

        #expect(LegacySceneDelegate.shouldOpenWindow(among: overlays))
    }

    @Test func `Opens the window beside a window that has no root view controller`() throws {
        let empty = try window(hasRoot: false)
        defer { empty.isHidden = true }

        #expect(LegacySceneDelegate.shouldOpenWindow(among: [empty]))
    }

    @Test func `Leaves a scene that already shows an interface window`() throws {
        let windows = [try window(level: .alert + 1), try window()]
        defer { windows.forEach { $0.isHidden = true } }

        #expect(!LegacySceneDelegate.shouldOpenWindow(among: windows))
    }

    @Test func `Opens the window beside an interface window where scene phase delivery was not measured`() throws {
        let interface = try window()
        defer { interface.isHidden = true }

        #expect(LegacySceneDelegate.shouldOpenWindow(among: [interface], isMeasured: false))
    }

    @Test func `Drops its window when the scene activates beside another interface window`() throws {
        let delegate = LegacySceneDelegate()
        let own = try window()
        let later = try window()
        defer { [own, later].forEach { $0.isHidden = true } }
        delegate.window = own

        (delegate as any UIWindowSceneDelegate).sceneDidBecomeActive?(try scene())

        #expect(delegate.window == nil)
        #expect(own.isHidden)
        #expect(own.rootViewController == nil)
    }

    @Test func `Keeps its window when no other window shows an interface`() throws {
        let delegate = LegacySceneDelegate()
        let own = try window()
        let overlay = try window(level: .alert + 1)
        defer { [own, overlay].forEach { $0.isHidden = true } }
        delegate.window = own

        delegate.dropWindowIfRedundant(among: [own, overlay])

        #expect(delegate.window === own)
        #expect(!own.isHidden)
    }

    private func scene() throws -> UIWindowScene {
        try #require(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
    }

    private func window(
        level: UIWindow.Level = .normal, isHidden: Bool = false, hasRoot: Bool = true
    ) throws -> UIWindow {
        let window = UIWindow(windowScene: try scene())
        window.windowLevel = level
        if hasRoot { window.rootViewController = UIViewController() }
        window.isHidden = isHidden
        return window
    }
}
