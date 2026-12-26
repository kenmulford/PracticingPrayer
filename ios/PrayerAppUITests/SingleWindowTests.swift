import SQLite3
import XCTest

/// Only a launch after the first restores the scene session, which is where a second copy of the interface showed.
final class SingleWindowTests: XCTestCase {
    private var fixtureCopy: URL?

    override func tearDown() {
        if let fixtureCopy { try? FileManager.default.removeItem(at: fixtureCopy) }
        super.tearDown()
    }

    private func copyFixture() throws -> URL {
        let source = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("contracts/db/long-upgraded.db")
        let copy = FileManager.default.temporaryDirectory
            .appendingPathComponent("SingleWindowTests-\(UUID().uuidString).db")
        try FileManager.default.copyItem(at: source, to: copy)
        fixtureCopy = copy
        return copy
    }

    private func execute(_ statements: [String], on database: URL) {
        var handle: OpaquePointer?
        XCTAssertEqual(sqlite3_open(database.path, &handle), SQLITE_OK)
        defer { sqlite3_close(handle) }
        for statement in statements {
            var message: UnsafeMutablePointer<CChar>?
            let result = sqlite3_exec(handle, statement, nil, nil, &message)
            XCTAssertEqual(result, SQLITE_OK, "\(statement): \(message.map { String(cString: $0) } ?? "")")
            sqlite3_free(message)
        }
    }

    @MainActor
    func testEachOfFourLaunchesShowsOneQuickAddButton() throws {
        let app = XCUIApplication()
        app.launchEnvironment["PRAYER_DB_PATH"] = try copyFixture().path

        for launch in 1...4 {
            app.launch()
            let quickAdd = app.buttons.matching(identifier: "Quick Add")
            XCTAssertTrue(quickAdd.firstMatch.waitForExistence(timeout: 15), "launch \(launch)")
            XCTAssertEqual(quickAdd.count, 1, "launch \(launch)")
        }
    }

    @MainActor
    func testRelaunchedAppLiftsCoverAndRelocksAfterReturningFromBackground() throws {
        let collection = "A SingleWindowRelock"
        let title = "SingleWindowLockedCard"
        let database = try copyFixture()
        execute([
            "INSERT INTO CardBox (Name, IsSystem, SortOrder, ProtectAllCards, CardProtectionMode, CreatedAt, UpdatedAt) "
                + "VALUES ('\(collection)', 0, 10, 0, 1, 1, 1)",
            "INSERT INTO PrayerCard (Title, CanNotify, PrayerFrequency, IsAnswered, IsFavorite, CreatedAt, UpdatedAt, "
                + "IsSystem, IsImported, ProtectionMode, BoxId, PreArchiveBoxId, SystemKey) "
                + "SELECT '\(title)', CanNotify, PrayerFrequency, IsAnswered, 0, CreatedAt, UpdatedAt, "
                + "IsSystem, IsImported, 1, (SELECT Id FROM CardBox WHERE Name = '\(collection)'), PreArchiveBoxId, "
                + "SystemKey FROM PrayerCard WHERE Id = 2",
        ], on: database)
        let app = XCUIApplication()
        app.launchEnvironment["PRAYER_DB_PATH"] = database.path
        app.launchEnvironment["CONFIDENTIAL_AUTH_STUB"] = "success"
        app.launchArguments = [
            "-ResetTips", "-CollectionsBannerDismissed", "YES", "-ArchivedFolderId", "2",
        ]
        app.launch()
        XCTAssertTrue(app.cardsTab.waitForExistence(timeout: 20), "Cards tab missing")
        app.launch()
        XCTAssertTrue(app.cardsTab.waitForExistence(timeout: 20), "Cards tab missing after the relaunch")
        app.cardsTab.tap()
        app.openCollection(collection)
        let more = app.buttons["More"].firstMatch
        XCTAssertTrue(more.waitForExistence(timeout: 10))
        more.tap()
        let show = app.buttons["Show Confidential"].firstMatch
        XCTAssertTrue(show.waitForExistence(timeout: 5), "Show Confidential missing")
        show.tap()
        XCTAssertTrue(app.staticTexts[title].waitForExistence(timeout: 10), "title not revealed")

        XCUIDevice.shared.press(.home)
        XCTAssertTrue(app.wait(for: .runningBackground, timeout: 10) || app.state == .runningBackgroundSuspended)
        app.activate()

        XCTAssertTrue(app.otherElements["PrivacyCover_Root"].waitForNonExistence(timeout: 10), "cover still shown")
        // The relock rebuilds the tabs, so the collection is opened again from the Cards root.
        app.openCollection(collection)
        XCTAssertTrue(app.staticTexts["Protected"].firstMatch.waitForExistence(timeout: 10), "card not locked again")
        XCTAssertFalse(app.staticTexts[title].exists)
    }
}
