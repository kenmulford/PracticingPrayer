import PrayerKit
import SwiftUI
import Testing
import UIKit
@testable import PrayerApp

@MainActor
struct EnterPinSheetTests {
    enum Status { case wrongPin, lockout }

    @Test(arguments: [Status.wrongPin, .lockout])
    func `At the largest text size a short window scrolls the status`(status: Status) async throws {
        let (flow, tracker) = try makeFlow()
        switch status {
        case .wrongPin:
            await flow.submit(pin: "000000")
            try #require(flow.message == .incorrect(attemptsLeft: 4))
        case .lockout:
            for _ in 0..<PinAttemptTracker.lockoutThreshold { try tracker.recordFailure() }
            flow.refreshLockout()
            try #require(flow.lockedUntil != nil)
        }

        try await withSheet(flow, height: 300, textSize: .accessibilityExtraExtraExtraLarge) { _, field in
            let scroll = try #require(scrollView(holding: field))
            #expect(scroll.contentSize.height > visibleHeight(of: scroll))
        }
    }

    @Test func `A tall window centers the dots and keeps typed digits through a resize`() async throws {
        try await withSheet(makeFlow().flow, height: 700, textSize: .large) { window, field in
            let scroll = try #require(scrollView(holding: field))
            #expect(scroll.contentSize.height <= visibleHeight(of: scroll))
            #expect(!scroll.alwaysBounceVertical)
            let visibleMiddle = scroll.bounds.minY + scroll.safeAreaInsets.top + visibleHeight(of: scroll) / 2
            #expect(abs(field.convert(field.bounds, to: scroll).midY - visibleMiddle) < 2)

            try #require(field.isFirstResponder)
            field.insertText("1")
            field.insertText("2")
            window.frame = CGRect(x: 0, y: 0, width: 320, height: 480)
            try await Task.sleep(for: .milliseconds(300))
            window.layoutIfNeeded()
            #expect(views(UITextField.self, in: window).first?.text == "12")
        }
    }

    private func makeFlow() throws -> (flow: PinFallbackFlow, tracker: PinAttemptTracker) {
        let store = InMemorySecItemStore()
        try PinRecord(store: store).write(PinHasher.hash("123456"))
        let tracker = PinAttemptTracker(store: PinAttemptStore(store: store))
        let flow = PinFallbackFlow(record: PinRecord(store: store), tracker: tracker, announce: { _ in })
        return (flow, tracker)
    }

    private func withSheet(
        _ flow: PinFallbackFlow, height: CGFloat, textSize: UIContentSizeCategory,
        check: (UIWindow, UITextField) async throws -> Void
    ) async throws {
        let controller = UIHostingController(rootView: EnterPinSheet(flow: flow))
        controller.traitOverrides.preferredContentSizeCategory = textSize
        let window = try hostedWindow(controller, frame: CGRect(x: 0, y: 0, width: 375, height: height))
        defer { window.isHidden = true }

        var found: UITextField?
        for _ in 0..<100 where found == nil {
            try await Task.sleep(for: .milliseconds(20))
            found = views(UITextField.self, in: window).first
        }
        let field = try #require(found)
        // The field takes focus on its own, and the number pad can then move the bottom inset.
        try await Task.sleep(for: .milliseconds(900))
        window.layoutIfNeeded()
        try await check(window, field)
    }

    private func scrollView(holding view: UIView) -> UIScrollView? {
        sequence(first: view, next: \.superview).lazy.compactMap { $0 as? UIScrollView }.first
    }

    // The system centers short content with a top content inset, so only the safe area, which holds the
    // bars and the number pad, bounds what can be seen.
    private func visibleHeight(of scroll: UIScrollView) -> CGFloat {
        scroll.bounds.height - scroll.safeAreaInsets.top - scroll.safeAreaInsets.bottom
    }
}
