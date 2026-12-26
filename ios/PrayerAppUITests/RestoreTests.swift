import XCTest

final class RestoreTests: XCTestCase {
    private var fixtureCopy: URL?

    override func tearDown() {
        if let fixtureCopy { try? FileManager.default.removeItem(at: fixtureCopy) }
        super.tearDown()
    }

    private let repoRoot = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()

    private func openBackup(importing archive: URL? = nil) throws -> XCUIApplication {
        let copy = FileManager.default.temporaryDirectory
            .appendingPathComponent("RestoreTests-\(UUID().uuidString).db")
        try FileManager.default.copyItem(
            at: repoRoot.appendingPathComponent("contracts/db/long-upgraded.db"), to: copy)
        fixtureCopy = copy
        let app = XCUIApplication()
        app.launchEnvironment["PRAYER_DB_PATH"] = copy.path
        if let archive { app.launchEnvironment["PRAYER_RESTORE_IMPORT_URL"] = archive.path }
        app.launch()
        let tab = app.buttons["Settings"].firstMatch
        XCTAssertTrue(tab.waitForExistence(timeout: 15))
        tab.tap()
        let row = app.descendants(matching: .any)["settings.row.backup"]
        XCTAssertTrue(row.waitForExistence(timeout: 5))
        row.tap()
        return app
    }

    func testRestoreConfirmAlert() throws {
        let app = try openBackup()
        app.buttons["backup.restore"].firstMatch.tap()
        XCTAssertTrue(app.alerts["Restore Backup?"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.alerts.buttons["backup.restoreConfirm"].firstMatch.exists)
        app.alerts.buttons["Cancel"].tap()
        XCTAssertFalse(app.alerts["Restore Backup?"].exists)
    }

    func testInvalidFileShowsRestoreFailed() throws {
        let app = try openBackup(importing: repoRoot.appendingPathComponent("ios/PrayerAppUITests/Fixtures/not-a-backup.pcrd"))
        app.buttons["backup.restore"].firstMatch.tap()
        app.alerts.buttons["backup.restoreConfirm"].firstMatch.tap()
        XCTAssertTrue(app.alerts["Restore Failed"].waitForExistence(timeout: 10))
        app.alerts.buttons["OK"].tap()
    }

    func testRestoreLandsOnHome() throws {
        let app = try openBackup(importing: repoRoot.appendingPathComponent("contracts/backup/maui-made.pcrd"))
        app.buttons["backup.restore"].firstMatch.tap()
        app.alerts.buttons["backup.restoreConfirm"].firstMatch.tap()
        XCTAssertTrue(app.alerts["Restore Complete"].waitForExistence(timeout: 20))
        app.alerts.buttons["OK"].tap()
        XCTAssertTrue(app.buttons["Home"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["Home"].firstMatch.isSelected)
    }

    func testWrongPassphraseThenRestoreWithoutProtectedCards() throws {
        let app = try openBackup(importing: repoRoot.appendingPathComponent("ios/PrayerAppUITests/Fixtures/protected-backup.pcrd"))
        app.buttons["backup.restore"].firstMatch.tap()
        app.alerts.buttons["backup.restoreConfirm"].firstMatch.tap()

        // No tap before typing: the sheet's field has focus when it opens.
        let field = app.secureTextFields["backup.restorePassphraseField"]
        XCTAssertTrue(field.waitForExistence(timeout: 10))
        expectRefusal(app, of: "not the passphrase", in: field)
        expectRefusal(app, of: "still not it", in: field, byReturn: true)
        app.buttons["Show passphrase"].firstMatch.tap()
        let shown = app.textFields["backup.restorePassphraseField"]
        expectRefusal(app, of: "nor this", in: shown)
        expectRefusal(app, of: "or this", in: shown, byReturn: true)
        shown.typeText("x")
        XCTAssertTrue(app.buttons["backup.restorePassphraseRestore"].firstMatch.isEnabled)

        app.buttons["backup.restoreWithoutProtected"].firstMatch.tap()

        let alert = app.alerts["Restore Complete"]
        XCTAssertTrue(alert.waitForExistence(timeout: 20))
        XCTAssertTrue(alert.staticTexts[
            "The protected cards in this backup weren't restored. To include them, restore it again with the passphrase."
        ].exists)
        alert.buttons["OK"].tap()
        XCTAssertTrue(alert.waitForNonExistence(timeout: 5))
    }

    // Typed without a tap, so a field that lost the focus fails here.
    private func expectRefusal(
        _ app: XCUIApplication, of passphrase: String, in field: XCUIElement, byReturn: Bool = false
    ) {
        let confirm = app.buttons["backup.restorePassphraseRestore"].firstMatch
        field.typeText(byReturn ? passphrase + "\n" : passphrase)
        if !byReturn { confirm.tap() }
        // An empty field reads as its placeholder.
        let emptied = XCTNSPredicateExpectation(
            predicate: NSPredicate(format: "value IN {'', 'Passphrase'}"), object: field)
        XCTAssertEqual(XCTWaiter.wait(for: [emptied], timeout: 10), .completed, "\(passphrase): the field kept its text")
        XCTAssertFalse(confirm.isEnabled, "\(passphrase): the checkmark stayed enabled")
        XCTAssertTrue(app.staticTexts["That passphrase isn't right. Nothing was replaced. Try again."].exists)
    }
}
