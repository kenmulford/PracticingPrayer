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

    private func expectPlainPunctuation(in rootView: some View) async throws {
        let window = try hostedWindow(UIHostingController(rootView: rootView))
        defer {
            window.rootViewController?.dismiss(animated: false)
            window.isHidden = true
        }

        var found: UITextField?
        for _ in 0..<100 where found == nil {
            try await Task.sleep(for: .milliseconds(20))
            found = views(UITextField.self, in: window).first { !$0.isSecureTextEntry }
        }
        let field = try #require(found)

        #expect(field.becomeFirstResponder())
        // Typing redraws the sheet, which must not put the traits back.
        field.insertText("'-")
        try await Task.sleep(for: .milliseconds(100))

        #expect(field.smartQuotesType == .no)
        #expect(field.smartDashesType == .no)
    }
}
