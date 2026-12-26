import SQLite3
import XCTest

final class CardsListTests: XCTestCase {
    private var fixtureCopy: URL?

    override func tearDown() {
        if let fixtureCopy { try? FileManager.default.removeItem(at: fixtureCopy) }
        super.tearDown()
    }

    // MARK: - Fixture

    private func prepareDatabase(_ statements: [String] = []) throws -> URL {
        let source = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("contracts/db/long-upgraded.db")
        let copy = FileManager.default.temporaryDirectory
            .appendingPathComponent("CardsListTests-\(UUID().uuidString).db")
        try FileManager.default.copyItem(at: source, to: copy)
        fixtureCopy = copy
        var handle: OpaquePointer?
        XCTAssertEqual(sqlite3_open(copy.path, &handle), SQLITE_OK)
        defer { sqlite3_close(handle) }
        for statement in statements {
            var message: UnsafeMutablePointer<CChar>?
            let result = sqlite3_exec(handle, statement, nil, nil, &message)
            XCTAssertEqual(result, SQLITE_OK, "\(statement): \(message.map { String(cString: $0) } ?? "")")
            if statement.hasPrefix("UPDATE") {
                XCTAssertGreaterThan(sqlite3_changes(handle), 0, "\(statement) changed no rows")
            }
            sqlite3_free(message)
        }
        return copy
    }

    private func launch(database: URL, arguments: [String]) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["PRAYER_DB_PATH"] = database.path
        app.launchArguments = arguments
        app.launch()
        openCardsTab(app)
        return app
    }

    private func openCardsTab(_ app: XCUIApplication) {
        let tab = app.cardsTab
        XCTAssertTrue(tab.waitForExistence(timeout: 20), "Cards tab missing")
        tab.tap()
    }

    private func standardArguments(showTip: Bool = false) -> [String] {
        ["-ResetTips", "-CollectionsBannerDismissed", showTip ? "NO" : "YES"]
    }

    private func insertBox(_ name: String) -> String {
        "INSERT INTO CardBox (Name, IsSystem, SortOrder, ProtectAllCards, CardProtectionMode, CreatedAt, UpdatedAt) "
            + "VALUES ('\(name)', 0, 10, 0, 0, 1, 1)"
    }

    private func insertCard(_ title: String, favorite: Bool = false, protection: Int = 0, box: String? = nil) -> String {
        let boxId = box.map { "(SELECT Id FROM CardBox WHERE Name = '\($0)')" } ?? "NULL"
        return "INSERT INTO PrayerCard (Title, CanNotify, PrayerFrequency, IsAnswered, IsFavorite, CreatedAt, UpdatedAt, "
            + "IsSystem, IsImported, ProtectionMode, BoxId, PreArchiveBoxId, SystemKey) "
            + "SELECT '\(title)', CanNotify, PrayerFrequency, IsAnswered, \(favorite ? 1 : 0), CreatedAt, UpdatedAt, "
            + "IsSystem, IsImported, \(protection), \(boxId), PreArchiveBoxId, SystemKey FROM PrayerCard WHERE Id = 2"
    }

    private func insertRequest(for card: String, _ title: String) -> String {
        "INSERT INTO PrayerRequest (PrayerCardId, Title, Details, CanNotify, PrayerFrequency, IsAnswered, AnsweredAt, "
            + "CreatedAt, UpdatedAt, NotifyHour, NotifyMinute, NotifyDayOfWeek, NotifyDayOfMonth, NotifyDate, IsImported) "
            + "SELECT (SELECT Id FROM PrayerCard WHERE Title = '\(card)'), '\(title)', Details, CanNotify, PrayerFrequency, 0, "
            + "AnsweredAt, CreatedAt, UpdatedAt, NotifyHour, NotifyMinute, NotifyDayOfWeek, NotifyDayOfMonth, NotifyDate, "
            + "IsImported FROM PrayerRequest WHERE Id = 5"
    }

    // MARK: - Queries

    private func element(_ app: XCUIApplication, label: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", label)).firstMatch
    }

    private func element(_ app: XCUIApplication, labelStartingWith prefix: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@", prefix)).firstMatch
    }

    private func collectionRow(_ app: XCUIApplication, _ name: String) -> XCUIElement {
        app.descendants(matching: .any)
            .matching(NSPredicate(format: "identifier BEGINSWITH 'Collections_Row_' AND label BEGINSWITH %@", name))
            .firstMatch
    }

    private func waitForList(_ app: XCUIApplication) {
        XCTAssertTrue(collectionRow(app, "Archived").waitForExistence(timeout: 20), "collections list did not load")
    }

    /// A match in the first column only, because the second column shows the selected collection's cards too.
    private func inFirstColumn(_ app: XCUIApplication, labelStartingWith prefix: String) -> XCUIElement {
        let column = app.collectionViews
            .containing(
                NSPredicate(format: "identifier BEGINSWITH 'Collections_Row_' OR label BEGINSWITH 'Loose Cards · '")
            )
            .firstMatch
        XCTAssertTrue(column.waitForExistence(timeout: 5), "first column missing")
        return column.descendants(matching: .any)
            .matching(NSPredicate(format: "label BEGINSWITH %@", prefix)).firstMatch
    }

    // MARK: - Tests

    func testSectionsInOrderWithFavoritesFirst() throws {
        let database = try prepareDatabase([
            insertBox("A CardsListOrder"), insertBox("B CardsListOrder"),
            insertCard("OrderCard Plain", box: "A CardsListOrder"),
            insertCard("OrderCard Zed", favorite: true, box: "A CardsListOrder"),
            insertCard("OrderCard B", box: "B CardsListOrder"),
        ])
        let app = launch(database: database, arguments: standardArguments())
        waitForList(app)

        let names = ["Loose Cards", "A CardsListOrder", "B CardsListOrder", "System", "Archived"]
        XCTAssertTrue(names.allSatisfy { collectionRow(app, $0).exists })
        let positions = names.map { collectionRow(app, $0).frame.minY }
        XCTAssertEqual(positions, positions.sorted(), "rows out of order: \(positions)")

        app.openCollection("A CardsListOrder")
        let favorite = element(app, labelStartingWith: "OrderCard Zed")
        let plain = element(app, labelStartingWith: "OrderCard Plain")
        XCTAssertTrue(favorite.exists && plain.exists)
        XCTAssertLessThan(favorite.frame.minY, plain.frame.minY)
    }

    func testRowShowsStarAndCount() throws {
        let database = try prepareDatabase([
            insertCard("RowCard", favorite: true),
            insertRequest(for: "RowCard", "Row Request One"),
            insertRequest(for: "RowCard", "Row Request Two"),
        ])
        let app = launch(database: database, arguments: standardArguments())
        waitForList(app)
        app.openCollection("Loose Cards")
        let label = "RowCard, Favorite, 2 active prayers, Row Request One, Row Request Two"
        XCTAssertTrue(element(app, label: label).waitForExistence(timeout: 10))
    }

    func testLockedRowMaskedAndHiddenAbsent() throws {
        let database = try prepareDatabase([
            insertCard("LockedCardTitle", protection: 1),
            insertRequest(for: "LockedCardTitle", "Locked Request"),
            insertCard("HiddenCardTitle", protection: 2),
        ])
        let app = launch(database: database, arguments: standardArguments())
        waitForList(app)
        app.openCollection("Loose Cards")
        XCTAssertTrue(element(app, label: "Protected, locked").waitForExistence(timeout: 10), "masked card says no count")
        XCTAssertFalse(element(app, labelStartingWith: "LockedCardTitle").exists)
        XCTAssertFalse(element(app, labelStartingWith: "HiddenCardTitle").exists)
    }

    func testSearchNarrowsAndClearRestores() throws {
        let database = try prepareDatabase([insertCard("SearchNeedleCard")])
        let app = launch(database: database, arguments: standardArguments())
        waitForList(app)
        XCTAssertFalse(inFirstColumn(app, labelStartingWith: "SearchNeedleCard").exists)

        let search = app.searchFields["Search Cards"]
        search.tap()
        search.typeText("Needle")
        XCTAssertTrue(inFirstColumn(app, labelStartingWith: "SearchNeedleCard").waitForExistence(timeout: 5))
        XCTAssertFalse(inFirstColumn(app, labelStartingWith: "General").exists)

        app.buttons["Clear text"].tap()
        XCTAssertTrue(collectionRow(app, "Archived").waitForExistence(timeout: 5))
        XCTAssertFalse(inFirstColumn(app, labelStartingWith: "SearchNeedleCard").exists)
    }

    func testRegularWidthOpensOnFirstCollection() throws {
        // Landscape is wide enough for all three columns.
        XCUIDevice.shared.orientation = .landscapeLeft
        defer { XCUIDevice.shared.orientation = .portrait }
        let app = launch(database: try prepareDatabase(), arguments: standardArguments())

        XCTAssertTrue(app.navigationBars["Loose Cards"].waitForExistence(timeout: 20))
        XCTAssertTrue(element(app, labelStartingWith: "Fixture Card 1").waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["Select a Prayer Card"].exists)
    }

    func testSearchNoMatchShowsUnavailable() throws {
        let app = launch(database: try prepareDatabase(), arguments: standardArguments())
        waitForList(app)
        let search = app.searchFields["Search Cards"]
        search.tap()
        search.typeText("zzqqxxnomatch")
        XCTAssertTrue(element(app, labelStartingWith: "No Results").waitForExistence(timeout: 10))
    }

    func testEmptyDatabaseShowsNoPrayerCards() throws {
        let database = try prepareDatabase(["DELETE FROM PrayerCard"])
        let app = launch(database: database, arguments: standardArguments())
        XCTAssertTrue(element(app, label: "No Prayer Cards").waitForExistence(timeout: 20))
        XCTAssertTrue(app.navigationBars.buttons["Add"].exists)
        XCTAssertTrue(app.buttons["Add Card"].exists)
    }

    func testAddMenuNewCollectionAddsRow() throws {
        let name = "Collection testAddMenuNewCollectionAddsRow"
        let app = launch(database: try prepareDatabase(), arguments: standardArguments())
        waitForList(app)
        app.chooseFromAddMenu(.newCollection)
        XCTAssertTrue(app.navigationBars["New Collection"].waitForExistence(timeout: 10))
        let confirm = app.buttons["CollectionEditor_Confirm"].firstMatch
        XCTAssertFalse(confirm.isEnabled, "Save must be disabled until a name is entered")
        let field = app.textFields["CollectionEditor_Name"]
        field.tap()
        field.typeText(name)
        confirm.tap()
        let row = collectionRow(app, name)
        XCTAssertTrue(row.waitForExistence(timeout: 10), "new collection row missing")
        XCTAssertTrue(row.label.hasSuffix("0"), "new collection should show 0 cards, got \(row.label)")
    }

    func testLoadFailureShowsTryAgain() throws {
        // Schema upkeep recreates a dropped table on open, so the fault is a row whose date cannot decode.
        let database = try prepareDatabase(["UPDATE PrayerCardTag SET CreatedAt = NULL"])
        let app = launch(database: database, arguments: standardArguments())
        XCTAssertTrue(app.staticTexts["Can't Load Prayer Cards"].waitForExistence(timeout: 20))
        XCTAssertTrue(app.buttons["Try Again"].exists)
        XCTAssertFalse(element(app, labelStartingWith: "General").exists)
    }

    func testTipShowsOnceAndCloses() throws {
        let database = try prepareDatabase()
        let app = launch(database: database, arguments: standardArguments(showTip: true))
        waitForList(app)
        let close = app.buttons["Close"].firstMatch
        XCTAssertTrue(close.waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["Manage Collections"].exists, "the tip has no button")
        close.tap()
        XCTAssertTrue(close.waitForNonExistence(timeout: 10))

        app.terminate()
        app.launchArguments = []
        app.launch()
        openCardsTab(app)
        waitForList(app)
        XCTAssertFalse(app.buttons["Close"].exists)
    }

    func testSelectingRowShowsDetailPlaceholder() throws {
        let app = launch(database: try prepareDatabase(), arguments: standardArguments())
        waitForList(app)
        app.openCollection("Loose Cards")
        XCTAssertTrue(app.staticTexts["Select a Prayer Card"].waitForExistence(timeout: 5))
        let row = element(app, labelStartingWith: "Fixture Card 1")
        XCTAssertTrue(row.waitForExistence(timeout: 5))
        row.tap()
        XCTAssertTrue(app.navigationBars["Fixture Card 1"].waitForExistence(timeout: 5))
    }
}
