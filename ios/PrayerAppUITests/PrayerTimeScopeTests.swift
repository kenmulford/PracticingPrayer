import XCTest

final class PrayerTimeScopeTests: XCTestCase {
    private var fixtureCopy: URL?

    override func tearDown() {
        if let fixtureCopy { try? FileManager.default.removeItem(at: fixtureCopy) }
        super.tearDown()
    }

    // MARK: - Fixture

    private func prepareDatabase(_ statements: [String] = []) throws -> URL {
        let copy = try copyFixtureDatabase(statements)
        fixtureCopy = copy
        return copy
    }

    private func insertCard(_ title: String, box: String? = nil) -> String {
        let boxId = box.map { "(SELECT Id FROM CardBox WHERE Name = '\($0)')" } ?? "NULL"
        return "INSERT INTO PrayerCard (Title, CanNotify, PrayerFrequency, IsAnswered, IsFavorite, CreatedAt, UpdatedAt, "
            + "IsSystem, IsImported, ProtectionMode, BoxId, PreArchiveBoxId, SystemKey) "
            + "SELECT '\(title)', CanNotify, PrayerFrequency, IsAnswered, 0, CreatedAt, UpdatedAt, "
            + "IsSystem, IsImported, 0, \(boxId), PreArchiveBoxId, SystemKey FROM PrayerCard WHERE Id = 2"
    }

    private func insertCollection(_ name: String) -> String {
        "INSERT INTO CardBox (Name, IsSystem, SortOrder, ProtectAllCards, CardProtectionMode, CreatedAt, UpdatedAt) "
            + "VALUES ('\(name)', 0, 99, 0, 0, 1, 1)"
    }

    private func insertRequest(for card: String, _ title: String) -> String {
        "INSERT INTO PrayerRequest (PrayerCardId, Title, Details, CanNotify, PrayerFrequency, IsAnswered, AnsweredAt, "
            + "CreatedAt, UpdatedAt, NotifyHour, NotifyMinute, NotifyDayOfWeek, NotifyDayOfMonth, NotifyDate, IsImported) "
            + "SELECT (SELECT Id FROM PrayerCard WHERE Title = '\(card)'), '\(title)', Details, CanNotify, PrayerFrequency, 0, "
            + "AnsweredAt, CreatedAt, UpdatedAt, NotifyHour, NotifyMinute, NotifyDayOfWeek, NotifyDayOfMonth, NotifyDate, "
            + "IsImported FROM PrayerRequest WHERE Id = 5"
    }

    private func insertTag(_ name: String, _ color: String) -> String {
        "INSERT INTO PrayerTag (Name, Color, CreatedAt, UpdatedAt, IsSystem) VALUES ('\(name)', '\(color)', 1, 1, 0)"
    }

    private func tagRequest(_ tag: String, _ request: String) -> String {
        "INSERT INTO PrayerCardTag (PrayerCardId, PrayerTagId, CreatedAt, PrayerRequestId) "
            + "SELECT PrayerCardId, (SELECT Id FROM PrayerTag WHERE Name = '\(tag)'), 1, Id "
            + "FROM PrayerRequest WHERE Title = '\(request)'"
    }

    // MARK: - Queries

    private func launch(_ statements: [String] = []) throws -> XCUIApplication {
        let database = try prepareDatabase(statements)
        let app = XCUIApplication()
        app.launchEnvironment["PRAYER_DB_PATH"] = database.path
        app.launchArguments = ["-ResetTips", "-CollectionsBannerDismissed", "YES"]
        app.launch()
        return app
    }

    private func prayerTimeButton(_ app: XCUIApplication) -> XCUIElement {
        app.buttons["Home_PrayerTimeButton"].firstMatch
    }

    private func chooseScope(_ app: XCUIApplication, _ title: String) {
        let button = prayerTimeButton(app)
        XCTAssertTrue(button.waitForExistence(timeout: 20), "Prayer Time button missing")
        XCTAssertTrue(button.isEnabled)
        button.tap()
        let option = app.buttons[title].firstMatch
        XCTAssertTrue(option.waitForExistence(timeout: 10), "\(title) missing")
        option.tap()
    }

    private func start(_ app: XCUIApplication) {
        let startButton = app.buttons["PrayerTimeScope_Start"].firstMatch
        XCTAssertTrue(startButton.waitForExistence(timeout: 10), "Start missing")
        startButton.tap()
    }

    private func sessionTitle(_ app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any)["PrayerSession_Title"].firstMatch
    }

    private func assertSpoken(
        _ app: XCUIApplication, _ name: String, _ count: String, file: StaticString = #filePath, line: UInt = #line
    ) {
        let row = app.descendants(matching: .any)
            .matching(NSPredicate(format: "label BEGINSWITH %@ AND label ENDSWITH %@", name, count))
            .firstMatch
        XCTAssertTrue(row.exists, "\(name) does not say \"\(count)\"", file: file, line: line)
    }

    // MARK: - Tests

    func testAllRequestsStartsSession() throws {
        let app = try launch()
        chooseScope(app, "All Prayers")
        XCTAssertTrue(sessionTitle(app).waitForExistence(timeout: 20))
    }

    func testChooseCardsStartDisabledUntilSelection() throws {
        let test = "testChooseCardsStartDisabledUntilSelection"
        let app = try launch([insertCard("Alpha \(test)"), insertRequest(for: "Alpha \(test)", "Prayer \(test)")])
        chooseScope(app, "Choose Cards…")
        let startButton = app.buttons["PrayerTimeScope_Start"].firstMatch
        XCTAssertTrue(startButton.waitForExistence(timeout: 10))
        XCTAssertFalse(startButton.isEnabled)
        let row = app.staticTexts["Alpha \(test)"].firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 10))
        assertSpoken(app, "Alpha \(test)", "1 prayer")
        row.tap()
        XCTAssertTrue(startButton.isEnabled)
        XCTAssertEqual(startButton.label, "Start")
        XCTAssertTrue(app.staticTexts["1 selected"].firstMatch.waitForExistence(timeout: 5), "count missing")
    }

    func testByTagsStartsSession() throws {
        let test = "testByTagsStartsSession"
        let app = try launch([
            insertCard("Alpha \(test)"), insertRequest(for: "Alpha \(test)", "Prayer \(test)"),
            insertTag("Tag \(test)", "#FF0000"), tagRequest("Tag \(test)", "Prayer \(test)"),
        ])
        chooseScope(app, "By Tags…")
        let row = app.staticTexts["Tag \(test)"].firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 10))
        assertSpoken(app, "Tag \(test)", "1 prayer")
        row.tap()
        start(app)
        XCTAssertTrue(sessionTitle(app).waitForExistence(timeout: 20))
    }

    func testByCollectionStartsSession() throws {
        let test = "testByCollectionStartsSession"
        let app = try launch([
            insertCollection("Collection \(test)"),
            insertCard("Alpha \(test)", box: "Collection \(test)"), insertRequest(for: "Alpha \(test)", "Prayer \(test)"),
        ])
        chooseScope(app, "By Collection…")
        let row = app.staticTexts["Collection \(test)"].firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 10))
        assertSpoken(app, "Collection \(test)", "1 prayer")
        row.tap()
        start(app)
        XCTAssertTrue(sessionTitle(app).waitForExistence(timeout: 20))
    }

    func testGoingToACardFromTheSheetStaysInItsCollection() throws {
        let test = "testGoingToACardFromTheSheetStaysInItsCollection"
        // The card names interleave across the two collections, so a session ordered by name alone would
        // follow Bravo with Charlie.
        let cards = [("Alpha", "A"), ("Bravo", "B"), ("Charlie", "A"), ("Delta", "B")]
        var statements = [insertCollection("A Collection \(test)"), insertCollection("B Collection \(test)")]
        for (name, collection) in cards {
            statements.append(insertCard("\(name) \(test)", box: "\(collection) Collection \(test)"))
            statements.append(insertRequest(for: "\(name) \(test)", "\(name) Prayer \(test)"))
        }
        // The fixture's own prayers, after the inserts that copy from one of them.
        statements.append("UPDATE PrayerRequest SET IsAnswered = 1 WHERE Id <= 7")

        let app = try launch(statements)
        chooseScope(app, "All Prayers")
        let title = sessionTitle(app)
        XCTAssertTrue(title.waitForExistence(timeout: 20))
        title.tap()
        let bravo = app.buttons["Bravo \(test)"].firstMatch
        XCTAssertTrue(bravo.waitForExistence(timeout: 10), "Bravo is not listed")
        bravo.tap()

        let card = app.otherElements["PrayerSession_Card"]
        XCTAssertTrue(card.staticTexts["Bravo \(test)"].waitForExistence(timeout: 5))
        XCTAssertEqual(title.label, "B Collection \(test)")
        app.buttons["Next"].tap()
        XCTAssertTrue(card.staticTexts["Delta \(test)"].waitForExistence(timeout: 5))
    }

    func testCancelSheetStartsNoSession() throws {
        let app = try launch()
        chooseScope(app, "Choose Cards…")
        let cancel = app.buttons["PrayerTimeScope_Cancel"].firstMatch
        XCTAssertTrue(cancel.waitForExistence(timeout: 10))
        cancel.tap()
        XCTAssertTrue(prayerTimeButton(app).waitForExistence(timeout: 10))
        XCTAssertFalse(sessionTitle(app).exists)
    }

    func testNoActivePrayersDisablesButton() throws {
        let app = try launch(["UPDATE PrayerRequest SET IsAnswered = 1"])
        let button = prayerTimeButton(app)
        XCTAssertTrue(button.waitForExistence(timeout: 20))
        XCTAssertFalse(button.isEnabled)
    }
}
