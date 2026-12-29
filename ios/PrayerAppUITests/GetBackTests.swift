import XCTest

final class GetBackTests: XCTestCase {
    private var directory: URL?

    override func tearDown() {
        if let directory { try? FileManager.default.removeItem(at: directory) }
        super.tearDown()
    }

    /// The database in a folder of its own, because kept files are listed from the database's folder.
    private func databaseBesideKeptFile() throws -> URL {
        let folder = FileManager.default.temporaryDirectory
            .appendingPathComponent("GetBackTests-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        directory = folder
        let live = folder.appendingPathComponent("prayer_app.db")
        let kept = folder.appendingPathComponent("prayer_app_kept_earlier.db")
        try FileManager.default.moveItem(at: copyFixtureDatabase(), to: live)
        try FileManager.default.moveItem(
            at: copyFixtureDatabase(
                ["UPDATE PrayerCard SET Title = 'Earlier Card' WHERE Id = 2"], assertingUpdates: true),
            to: kept)
        try FileManager.default.setAttributes(
            [.modificationDate: Date(timeIntervalSince1970: 1_797_772_440)], ofItemAtPath: kept.path)
        return live
    }

    private func openBackup(_ app: XCUIApplication) {
        let tab = app.buttons["Settings"].firstMatch
        XCTAssertTrue(tab.waitForExistence(timeout: 15))
        tab.tap()
        let row = app.descendants(matching: .any)["settings.row.backup"]
        XCTAssertTrue(row.waitForExistence(timeout: 5))
        row.tap()
    }

    func testGetBackListsTheDataItReplaced() throws {
        let app = XCUIApplication()
        app.launchEnvironment["PRAYER_DB_PATH"] = try databaseBesideKeptFile().path
        app.launch()
        openBackup(app)
        let buttons = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Get Back '"))
        XCTAssertTrue(buttons.firstMatch.waitForExistence(timeout: 10))
        XCTAssertEqual(buttons.count, 1)

        buttons.firstMatch.tap()
        let confirm = app.alerts["Get Back This Data?"]
        XCTAssertTrue(confirm.waitForExistence(timeout: 5))
        confirm.buttons["Get Back"].tap()

        let done = app.alerts["Restore Complete"]
        XCTAssertTrue(done.waitForExistence(timeout: 20))
        XCTAssertTrue(done.staticTexts[
            "Your earlier data is back. The data it replaced is listed in Backup & Restore."
        ].exists)
        done.buttons["OK"].tap()
        XCTAssertTrue(app.buttons["Home"].firstMatch.isSelected)

        openBackup(app)
        XCTAssertTrue(buttons.element(boundBy: 1).waitForExistence(timeout: 10))
        XCTAssertEqual(buttons.count, 2)
    }
}
