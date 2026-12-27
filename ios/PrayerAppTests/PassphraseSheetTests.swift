import SwiftUI
import Testing
import UIKit
@testable import PrayerApp

@MainActor
struct PassphraseSheetTests {
    // A curly quote or a long dash changes the passphrase's UTF-8 bytes, so the derived key.
    @Test(arguments: [PassphraseSheet.Use.protectBackup, .enterPassphrase])
    func shownFieldKeepsTypedQuotesAndDashes(use: PassphraseSheet.Use) async throws {
        try await expectPlainPunctuation(in: PassphraseSheet(use: use, onConfirm: { _ in }, onClose: {}))
    }

    @Test(arguments: [PassphraseSheet.Use.protectBackup, .enterPassphrase])
    func `A presented sheet keeps typed quotes and dashes`(use: PassphraseSheet.Use) async throws {
        try await expectPlainPunctuation(
            in: Color.clear.passphraseSheet(isPresented: .constant(true), onDismiss: {}) {
                PassphraseSheet(use: use, onConfirm: { _ in }, onClose: {})
            })
    }

    @Test(arguments: ["", "abcdefghijk"])
    func `A passphrase too short to protect a backup is refused with a message`(passphrase: String) {
        let message = PassphraseSheet.refusalMessage(passphrase, for: .protectBackup, isChecking: false)
        #expect(message == "At least 12 characters.")
    }

    @Test(arguments: [
        ("", PassphraseSheet.Use.enterPassphrase, false),
        ("abcdefghijk", .protectBackup, true),
        ("abcdefghijkl", .protectBackup, false),
    ])
    func `An empty entry, a running check and an accepted passphrase are not announced`(
        passphrase: String, use: PassphraseSheet.Use, isChecking: Bool
    ) {
        #expect(PassphraseSheet.refusalMessage(passphrase, for: use, isChecking: isChecking) == nil)
    }

    @Test func `The passphrase rule gives the length and says it can't be recovered`() {
        #expect(PassphraseSheet.rule == "At least 12 characters. You'll need this passphrase to restore your protected cards. We can't recover it for you.")
    }

    // The keyboard is another window, so what this one draws under it shows around the keyboard and behind a sheet.
    @Test(arguments: [UIUserInterfaceStyle.light, .dark])
    func `The page color reaches behind the keyboard`(style: UIUserInterfaceStyle) async throws {
        var contentBottom: CGFloat = 0
        let window = try await show(
            Color.clear
                .onGeometryChange(for: CGFloat.self) { $0.frame(in: .global).maxY } action: { contentBottom = $0 }
                .pageColor(),
            width: 440, height: 956, style: style)
        defer { close(window) }
        let page = try hex(of: snapshot(window), at: CGPoint(x: 5, y: 300))

        let screen = window.screen.bounds
        let keyboard = CGRect(x: 0, y: 600, width: screen.width, height: screen.height - 600)
        let info: [AnyHashable: Any] = [
            UIResponder.keyboardFrameBeginUserInfoKey: keyboard.offsetBy(dx: 0, dy: keyboard.height),
            UIResponder.keyboardFrameEndUserInfoKey: keyboard,
            UIResponder.keyboardAnimationDurationUserInfoKey: 0.0,
            UIResponder.keyboardAnimationCurveUserInfoKey: 7,
            UIResponder.keyboardIsLocalUserInfoKey: true,
        ]
        for name in [UIResponder.keyboardWillChangeFrameNotification, UIResponder.keyboardWillShowNotification] {
            NotificationCenter.default.post(name: name, object: window.screen, userInfo: info)
        }
        defer {
            NotificationCenter.default.post(name: UIResponder.keyboardWillHideNotification, object: window.screen)
        }
        try await pause()

        // Without the keyboard's safe area the check below would pass whatever draws the page color.
        try #require(contentBottom <= keyboard.minY, "\(contentBottom)")
        #expect(try hex(of: snapshot(window), at: CGPoint(x: 5, y: 800)) == page)
    }

    // Return ends editing and starts it again, and Show or Hide passphrase moves it between the two fields.
    @Test(arguments: [PassphraseSheet.Use.protectBackup, .enterPassphrase])
    func `The next key after editing begins again keeps the typed passphrase`(use: PassphraseSheet.Use) async throws {
        let window = try hostedWindow(
            UIHostingController(rootView: PassphraseSheet(use: use, onConfirm: { _ in }, onClose: {})))
        defer { window.isHidden = true }
        let hidden = try await field(in: window, isSecure: true)
        let shown = try await field(in: window, isSecure: false)

        #expect(hidden.becomeFirstResponder())
        hidden.insertText("abcdef")
        try await Task.sleep(for: .milliseconds(100))
        hidden.resignFirstResponder()
        #expect(hidden.becomeFirstResponder())
        hidden.insertText("g")
        try await Task.sleep(for: .milliseconds(100))
        #expect(hidden.text == "abcdefg")

        #expect(shown.becomeFirstResponder())
        shown.insertText("hij")
        try await Task.sleep(for: .milliseconds(100))
        #expect(hidden.becomeFirstResponder())
        hidden.insertText("k")
        try await Task.sleep(for: .milliseconds(100))
        #expect(hidden.text == "abcdefghijk")
        #expect(shown.text == "abcdefghijk")
    }

    private func field(in window: UIWindow, isSecure: Bool) async throws -> UITextField {
        var found: UITextField?
        for _ in 0..<100 where found == nil {
            try await Task.sleep(for: .milliseconds(20))
            found = views(UITextField.self, in: window).first { $0.isSecureTextEntry == isSecure }
        }
        return try #require(found)
    }

    private func expectPlainPunctuation(in rootView: some View) async throws {
        let window = try hostedWindow(UIHostingController(rootView: rootView))
        defer {
            window.rootViewController?.dismiss(animated: false)
            window.isHidden = true
        }

        let field = try await field(in: window, isSecure: false)

        #expect(field.becomeFirstResponder())
        // Typing redraws the sheet, which must not put the traits back.
        field.insertText("'-")
        try await Task.sleep(for: .milliseconds(100))

        #expect(field.smartQuotesType == .no)
        #expect(field.smartDashesType == .no)
    }
}
