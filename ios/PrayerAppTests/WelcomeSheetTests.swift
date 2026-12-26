import SwiftUI
import Testing
import UIKit
@testable import PrayerApp

struct WelcomeSheetTests {
    @Test func `Beside the fold the sheet is 440 pt wide at most with a smaller icon and title`() {
        let metrics = WelcomeMetrics.pick(isBesideFold: true)

        #expect(metrics == WelcomeMetrics(iconSide: 80, titleFont: .title.bold(), maxSheetWidth: 440))
    }

    @Test func `Elsewhere the sheet keeps the system's width with the larger icon and title`() {
        let metrics = WelcomeMetrics.pick(isBesideFold: false)

        #expect(metrics == WelcomeMetrics(iconSide: 96, titleFont: .largeTitle.bold(), maxSheetWidth: nil))
    }

    @MainActor
    @Test func `Without a fold the sheet is the size the system gives a sheet`() async throws {
        let system = try await presentedSize { Color.clear }
        let welcome = try await presentedSize { WelcomeSheet(getStarted: {}, skip: {}) }

        #expect(welcome == system)
    }

    @MainActor
    private func presentedSize(of sheet: @escaping () -> some View) async throws -> CGSize {
        let scene = try #require(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        let window = UIWindow(windowScene: scene)
        let host = UIHostingController(rootView: SheetHost(sheet: sheet))
        window.rootViewController = host
        window.makeKeyAndVisible()
        defer { window.isHidden = true }

        for _ in 0..<100 where host.presentedViewController == nil {
            try await Task.sleep(for: .milliseconds(20))
        }
        let presented = try #require(host.presentedViewController)
        // The sheet takes its size during the presentation animation.
        try await Task.sleep(for: .seconds(1))
        let size = presented.view.bounds.size
        await host.dismiss(animated: false)
        return size
    }
}

private struct SheetHost<Sheet: View>: View {
    let sheet: () -> Sheet
    @State private var isPresented = true

    var body: some View {
        Color.clear.sheet(isPresented: $isPresented, content: sheet)
    }
}
