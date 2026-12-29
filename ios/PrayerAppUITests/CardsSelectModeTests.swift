import XCTest

final class CardsSelectModeTests: XCTestCase {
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

    private func launch(database: URL, arguments: [String], collection: String = "Loose Cards") -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["PRAYER_DB_PATH"] = database.path
        app.launchArguments = arguments
        app.launch()
        openCardsTab(app)
        app.openCollection(collection)
        return app
    }

    private func openCardsTab(_ app: XCUIApplication) {
        let tab = app.cardsTab
        XCTAssertTrue(tab.waitForExistence(timeout: 20), "Cards tab missing")
        tab.tap()
    }

    private func standardArguments() -> [String] {
        ["-ResetTips", "-CollectionsBannerDismissed", "YES", "-CardsSelectMode", "YES", "-ArchivedFolderId", "2"]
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

    private func waitForList(_ app: XCUIApplication, row: String) {
        XCTAssertTrue(element(app, labelStartingWith: row).waitForExistence(timeout: 20), "card list did not load")
    }

    private func tap(_ app: XCUIApplication, row title: String) {
        let row = element(app, labelStartingWith: title)
        XCTAssertTrue(row.waitForExistence(timeout: 10), "\(title) row missing")
        row.tap()
    }

    private func button(_ app: XCUIApplication, _ label: String) -> XCUIElement {
        app.buttons[label].firstMatch
    }

    // MARK: - Tests

    func testTitleAndDisabledActions() throws {
        let database = try prepareDatabase([insertCard("SelectTitle")])
        let app = launch(database: database, arguments: standardArguments())
        waitForList(app, row: "SelectTitle")
        XCTAssertTrue(app.navigationBars["None Selected"].waitForExistence(timeout: 5))
        for label in ["Move To…", "Merge…", "Archive", "Delete"] {
            XCTAssertTrue(button(app, label).waitForExistence(timeout: 5), "\(label) missing")
            XCTAssertFalse(button(app, label).isEnabled, "\(label) should start disabled")
        }
        tap(app, row: "SelectTitle")
        XCTAssertTrue(app.navigationBars["1 Selected"].waitForExistence(timeout: 5))
        XCTAssertFalse(app.navigationBars["SelectTitle"].exists, "a selecting tap must not push the detail")
        XCTAssertTrue(button(app, "Delete").isEnabled)
        XCTAssertFalse(button(app, "Merge…").isEnabled, "a merge needs two cards")
    }

    func testMergeMakesOneCardWithBothPrayers() throws {
        let database = try prepareDatabase([
            insertCard("SelectMerge One"), insertCard("SelectMerge Two"),
            insertRequest(for: "SelectMerge One", "Merge Request One"),
            insertRequest(for: "SelectMerge Two", "Merge Request Two"),
        ])
        let app = launch(database: database, arguments: standardArguments())
        waitForList(app, row: "SelectMerge One")
        tap(app, row: "SelectMerge One")
        tap(app, row: "SelectMerge Two")
        button(app, "Merge…").tap()
        XCTAssertTrue(app.navigationBars["Merge 2 Cards"].waitForExistence(timeout: 5))
        let field = app.textFields["MergeCards_Name"]
        XCTAssertTrue(field.waitForExistence(timeout: 5))
        XCTAssertEqual(field.value as? String, "SelectMerge One")
        field.tap()
        let current = (field.value as? String) ?? ""
        field.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: current.count))
        field.typeText("SelectMerged")
        button(app, "Merge").tap()

        XCTAssertTrue(field.waitForNonExistence(timeout: 10))
        XCTAssertTrue(element(app, labelStartingWith: "SelectMerge One").waitForNonExistence(timeout: 10))
        XCTAssertFalse(element(app, labelStartingWith: "SelectMerge Two").exists)
        tap(app, row: "SelectMerged")
        XCTAssertTrue(element(app, labelStartingWith: "Merge Request One").waitForExistence(timeout: 10))
        XCTAssertTrue(element(app, labelStartingWith: "Merge Request Two").exists)
    }

    func testMoveToMovesAllAndEnds() throws {
        let database = try prepareDatabase([
            insertBox("SelectMove Box"), insertCard("SelectMove One"), insertCard("SelectMove Two"),
        ])
        let app = launch(database: database, arguments: standardArguments())
        waitForList(app, row: "SelectMove One")
        tap(app, row: "SelectMove One")
        tap(app, row: "SelectMove Two")
        XCTAssertTrue(app.navigationBars["2 Selected"].waitForExistence(timeout: 5))
        button(app, "Move To…").tap()
        let target = app.buttons["SelectMove Box"].firstMatch
        XCTAssertTrue(target.waitForExistence(timeout: 5))
        target.tap()
        XCTAssertTrue(button(app, "Done").waitForNonExistence(timeout: 10))
        app.openCollection("SelectMove Box")
        XCTAssertTrue(element(app, labelStartingWith: "SelectMove One").waitForExistence(timeout: 10))
        XCTAssertTrue(element(app, labelStartingWith: "SelectMove Two").exists)
    }

    func testArchiveSkipsSystemCards() throws {
        let database = try prepareDatabase()
        let app = launch(database: database, arguments: standardArguments(), collection: "System")
        waitForList(app, row: "Quick Add")
        tap(app, row: "Quick Add")
        XCTAssertTrue(app.navigationBars["1 Selected"].waitForExistence(timeout: 5))
        XCTAssertFalse(button(app, "Archive").isEnabled, "a system card cannot be archived")
        XCTAssertFalse(button(app, "Delete").isEnabled, "a system card cannot be deleted")
    }

    func testArchiveDoesNotAsk() throws {
        let database = try prepareDatabase([insertCard("SelectArchive")])
        let app = launch(database: database, arguments: standardArguments())
        waitForList(app, row: "SelectArchive")
        tap(app, row: "SelectArchive")
        button(app, "Archive").tap()
        XCTAssertTrue(element(app, labelStartingWith: "SelectArchive").waitForNonExistence(timeout: 10))
        XCTAssertFalse(app.staticTexts["Archive Cards?"].exists)
    }

    func testDeleteNamesCounts() throws {
        let database = try prepareDatabase([
            insertCard("SelectDelete One"), insertCard("SelectDelete Two"),
            insertRequest(for: "SelectDelete One", "Delete Request One"),
            insertRequest(for: "SelectDelete Two", "Delete Request Two"),
        ])
        let app = launch(database: database, arguments: standardArguments())
        waitForList(app, row: "SelectDelete One")
        tap(app, row: "SelectDelete One")
        tap(app, row: "SelectDelete Two")
        button(app, "Delete").tap()
        XCTAssertTrue(app.staticTexts["Delete 2 Cards?"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["This also deletes their 2 active prayers."].exists)
        button(app, "Delete Cards").tap()
        XCTAssertTrue(element(app, labelStartingWith: "SelectDelete One").waitForNonExistence(timeout: 10))
        XCTAssertFalse(element(app, labelStartingWith: "SelectDelete Two").exists)
    }

    func testDoneRestoresTabBar() throws {
        let database = try prepareDatabase([insertCard("SelectDone")])
        let app = launch(database: database, arguments: standardArguments())
        waitForList(app, row: "SelectDone")
        XCTAssertFalse(app.tabBars.firstMatch.exists && app.tabBars.buttons["Cards"].isHittable, "tab bar hides while selecting")
        button(app, "Done").tap()
        XCTAssertTrue(app.buttons["Cards"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["Cards"].firstMatch.isHittable)
        XCTAssertFalse(app.navigationBars["None Selected"].exists)
    }

    func testLockedRowNotSelectable() throws {
        let database = try prepareDatabase([insertCard("SelectLocked", protection: 1)])
        let app = launch(database: database, arguments: standardArguments())
        waitForList(app, row: "Protected")
        let row = element(app, label: "Protected, locked")
        XCTAssertTrue(row.waitForExistence(timeout: 10))
        row.tap()
        XCTAssertTrue(app.navigationBars["None Selected"].exists)
    }
}
