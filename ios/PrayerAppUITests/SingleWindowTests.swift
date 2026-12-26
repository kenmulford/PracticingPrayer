import SQLite3
import XCTest

/// Only a launch after the first restores the scene session, which is where a second copy of the interface showed.
final class SingleWindowTests: XCTestCase {
    private var fixtureCopy: URL?

    override func tearDown() {
        if let fixtureCopy { try? FileManager.default.removeItem(at: fixtureCopy) }
        super.tearDown()
    }

    private func prepareDatabase(_ statements: [String] = []) throws -> URL {
        let source = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("contracts/db/long-upgraded.db")
        let copy = FileManager.default.temporaryDirectory
            .appendingPathComponent("SingleWindowTests-\(UUID().uuidString).db")
        try FileManager.default.copyItem(at: source, to: copy)
        fixtureCopy = copy
        var handle: OpaquePointer?
        XCTAssertEqual(sqlite3_open(copy.path, &handle), SQLITE_OK)
        defer { sqlite3_close(handle) }
        for statement in statements {
            var message: UnsafeMutablePointer<CChar>?
            let result = sqlite3_exec(handle, statement, nil, nil, &message)
            XCTAssertEqual(result, SQLITE_OK, "\(statement): \(message.map { String(cString: $0) } ?? "")")
            sqlite3_free(message)
        }
        return copy
    }

    /// An iPad keeps the collections column hidden until the split view's button shows it.
    @MainActor
    private func showCollectionsColumn(_ app: XCUIApplication) {
        guard UIDevice.current.userInterfaceIdiom == .pad else { return }
        let button = app.buttons["Show Sidebar"].firstMatch
        XCTAssertTrue(button.waitForExistence(timeout: 10), "Show Sidebar missing")
        button.tap()
    }

    @MainActor
    func testEachOfFourLaunchesShowsOneQuickAddButton() throws {
        let app = XCUIApplication()
        app.launchEnvironment["PRAYER_DB_PATH"] = try prepareDatabase().path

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
        let database = try prepareDatabase([
            "INSERT INTO CardBox (Name, IsSystem, SortOrder, ProtectAllCards, CardProtectionMode, CreatedAt, UpdatedAt) "
                + "VALUES ('\(collection)', 0, 10, 0, 1, 1, 1)",
            "INSERT INTO PrayerCard (Title, CanNotify, PrayerFrequency, IsAnswered, IsFavorite, CreatedAt, UpdatedAt, "
                + "IsSystem, IsImported, ProtectionMode, BoxId, PreArchiveBoxId, SystemKey) "
                + "SELECT '\(title)', CanNotify, PrayerFrequency, IsAnswered, 0, CreatedAt, UpdatedAt, "
                + "IsSystem, IsImported, 1, (SELECT Id FROM CardBox WHERE Name = '\(collection)'), PreArchiveBoxId, "
                + "SystemKey FROM PrayerCard WHERE Id = 2",
        ])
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
        showCollectionsColumn(app)
        // Unlocked from the Cards root, because a collection's toolbar has no Show Confidential.
        let show = app.buttons["Show Confidential"].firstMatch
        XCTAssertTrue(show.waitForExistence(timeout: 10), "Show Confidential missing")
        show.tap()
        app.openCollection(collection)
        // A card's row label goes on past its name with what the card shows.
        let card = app.descendants(matching: .any)
            .matching(NSPredicate(format: "label BEGINSWITH %@", title)).firstMatch
        XCTAssertTrue(card.waitForExistence(timeout: 10), "title not revealed")

        // Home does not leave the app on an iPhone Duo.
        XCUIApplication(bundleIdentifier: "com.apple.Preferences").activate()
        XCTAssertTrue(app.wait(for: .runningBackground, timeout: 10) || app.state == .runningBackgroundSuspended)
        app.activate()

        XCTAssertTrue(app.otherElements["PrivacyCover_Root"].waitForNonExistence(timeout: 10), "cover still shown")
        // The relock rebuilds the tabs, so the collection is opened again from the Cards root.
        showCollectionsColumn(app)
        app.openCollection(collection)
        let masked = app.descendants(matching: .any)
            .matching(NSPredicate(format: "label == %@", "Protected, locked")).firstMatch
        XCTAssertTrue(masked.waitForExistence(timeout: 10), "card not locked again")
        XCTAssertFalse(card.exists)
    }
}
