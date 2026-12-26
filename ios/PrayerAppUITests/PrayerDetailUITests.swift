import SQLite3
import XCTest

final class PrayerDetailUITests: XCTestCase {
    private var fixtureCopy: URL?

    override func tearDown() {
        if let fixtureCopy { try? FileManager.default.removeItem(at: fixtureCopy) }
        super.tearDown()
    }

    // MARK: - Fixture

    private func prepareDatabase(_ statements: [String]) throws -> URL {
        let source = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("contracts/db/long-upgraded.db")
        let copy = FileManager.default.temporaryDirectory
            .appendingPathComponent("PrayerDetailUITests-\(UUID().uuidString).db")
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

    private func launch(database: URL, tab name: String = "Prayers") -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["PRAYER_DB_PATH"] = database.path
        app.launchArguments = ["-ResetTips", "-CollectionsBannerDismissed", "YES"]
        app.launch()
        let tab = app.tabBars.buttons[name].exists ? app.tabBars.buttons[name] : app.buttons[name].firstMatch
        XCTAssertTrue(tab.waitForExistence(timeout: 20), "\(name) tab missing")
        tab.tap()
        return app
    }

    private func insertCard(_ title: String) -> String {
        "INSERT INTO PrayerCard (Title, CanNotify, PrayerFrequency, IsAnswered, IsFavorite, CreatedAt, UpdatedAt, "
            + "IsSystem, IsImported, ProtectionMode, BoxId, PreArchiveBoxId, SystemKey) "
            + "SELECT '\(title)', CanNotify, PrayerFrequency, IsAnswered, 0, CreatedAt, UpdatedAt, "
            + "IsSystem, IsImported, 0, NULL, PreArchiveBoxId, SystemKey FROM PrayerCard WHERE Id = 2"
    }

    private func insertRequest(for card: String, _ title: String) -> String {
        "INSERT INTO PrayerRequest (PrayerCardId, Title, Details, CanNotify, PrayerFrequency, IsAnswered, AnsweredAt, "
            + "CreatedAt, UpdatedAt, NotifyHour, NotifyMinute, NotifyDayOfWeek, NotifyDayOfMonth, NotifyDate, IsImported) "
            + "SELECT (SELECT Id FROM PrayerCard WHERE Title = '\(card)'), '\(title)', Details, CanNotify, PrayerFrequency, "
            + "0, NULL, CreatedAt, UpdatedAt, NotifyHour, NotifyMinute, "
            + "NotifyDayOfWeek, NotifyDayOfMonth, NotifyDate, 0 FROM PrayerRequest WHERE Id = 5"
    }

    private func row(_ app: XCUIApplication, _ title: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@", title)).firstMatch
    }

    private func openPrayer(_ test: String) throws -> (XCUIApplication, String) {
        let title = "Detail Prayer \(test)"
        let app = launch(
            database: try prepareDatabase([insertCard("Card \(test)"), insertRequest(for: "Card \(test)", title)]))
        let element = row(app, title)
        XCTAssertTrue(element.waitForExistence(timeout: 20), "prayer row missing")
        element.tap()
        XCTAssertTrue(app.buttons["Mark Answered"].firstMatch.waitForExistence(timeout: 10), "detail missing")
        return (app, title)
    }

    // MARK: - Tags

    private func insertTag(_ name: String) -> String {
        "INSERT INTO PrayerTag (Name, Color, CreatedAt, UpdatedAt, IsSystem) VALUES ('\(name)', '#336699', 1, 1, 0)"
    }

    private func tagRequest(_ tag: String, _ request: String) -> String {
        "INSERT INTO PrayerCardTag (PrayerCardId, PrayerTagId, CreatedAt, PrayerRequestId) "
            + "SELECT PrayerCardId, (SELECT Id FROM PrayerTag WHERE Name = '\(tag)'), 1, Id "
            + "FROM PrayerRequest WHERE Title = '\(request)'"
    }

    /// One prayer with two tags on a card in its own collection. Every other prayer is answered, so the
    /// Unanswered and Active lists show the row without scrolling.
    private func launchTagged(_ test: String, tab: String) throws -> XCUIApplication {
        let title = "Tagged Prayer \(test)"
        let card = "Card \(test)"
        return launch(
            database: try prepareDatabase([
                insertCard(card),
                "INSERT INTO CardBox (Name, IsSystem, SortOrder, ProtectAllCards, CardProtectionMode, CreatedAt, "
                    + "UpdatedAt) VALUES ('Box \(test)', 0, 10, 0, 0, 1, 1)",
                "UPDATE PrayerCard SET BoxId = (SELECT Id FROM CardBox WHERE Name = 'Box \(test)') "
                    + "WHERE Title = '\(card)'",
                insertRequest(for: card, title),
                "UPDATE PrayerRequest SET IsAnswered = 1, AnsweredAt = CreatedAt WHERE Title != '\(title)'",
                insertTag("Tag A \(test)"), insertTag("Tag B \(test)"),
                tagRequest("Tag A \(test)", title), tagRequest("Tag B \(test)", title),
            ]),
            tab: tab)
    }

    private func tap(_ element: XCUIElement, _ name: String) {
        XCTAssertTrue(element.waitForExistence(timeout: 20), "\(name) missing")
        element.tap()
    }

    private func tagButton(_ app: XCUIApplication, _ name: String) -> XCUIElement {
        app.buttons
            .matching(NSPredicate(format: "identifier BEGINSWITH 'PrayerDetail_Tag_' AND label == %@", name))
            .firstMatch
    }

    private func openSecondTagAndGoBack(_ app: XCUIApplication, _ test: String) {
        let tag = "Tag B \(test)"
        tap(tagButton(app, tag), "tag on the prayer's page")
        XCTAssertTrue(app.navigationBars[tag].waitForExistence(timeout: 10), "tag page missing")
        XCTAssertTrue(row(app, "Tagged Prayer \(test)").waitForExistence(timeout: 10), "tag's prayer missing")

        app.navigationBars[tag].buttons["BackButton"].firstMatch.tap()
        XCTAssertTrue(app.navigationBars[tag].waitForNonExistence(timeout: 10), "tag page still open")
        XCTAssertTrue(tagButton(app, tag).waitForExistence(timeout: 10), "Back did not return to the prayer")
        XCTAssertTrue(tagButton(app, "Tag A \(test)").exists)
    }

    // MARK: - Tests

    func testTagOpensFromPrayerInHome() throws {
        let test = "TagHome"
        let app = try launchTagged(test, tab: "Home")
        tap(app.buttons.matching(NSPredicate(format: "label == %@", "Unanswered")).firstMatch, "Unanswered line")
        tap(row(app, "Tagged Prayer \(test)"), "prayer row")
        openSecondTagAndGoBack(app, test)
    }

    func testTagOpensFromPrayerInCards() throws {
        let test = "TagCards"
        let app = try launchTagged(test, tab: "Cards")
        app.openCollection("Box \(test)")
        tap(app.cells.matching(NSPredicate(format: "label BEGINSWITH %@", "Card \(test)")).firstMatch, "card row")
        tap(row(app, "Tagged Prayer \(test)"), "prayer line")
        openSecondTagAndGoBack(app, test)
    }

    func testTagOpensFromPrayerInPrayers() throws {
        let test = "TagPrayers"
        let app = try launchTagged(test, tab: "Prayers")
        tap(row(app, "Tagged Prayer \(test)"), "prayer row")
        openSecondTagAndGoBack(app, test)
    }

    func testTagOpensFromPrayerInTags() throws {
        let test = "TagTags"
        let app = try launchTagged(test, tab: "Tags")
        tap(row(app, "Tag A \(test)"), "tag row")
        tap(row(app, "Tagged Prayer \(test)"), "prayer row")
        openSecondTagAndGoBack(app, test)
    }

    func testDeleteTagFromOpenedPageReturnsToPrayer() throws {
        let test = "TagDelete"
        let tag = "Tag B \(test)"
        let app = try launchTagged(test, tab: "Prayers")
        tap(row(app, "Tagged Prayer \(test)"), "prayer row")
        tap(tagButton(app, tag), "tag on the prayer's page")

        tap(app.navigationBars[tag].buttons["More"].firstMatch, "More menu")
        tap(app.buttons["Delete Tag"].firstMatch, "Delete Tag menu item")
        XCTAssertTrue(
            app.staticTexts["It will be removed from all prayers."].waitForExistence(timeout: 5),
            "confirmation missing")
        app.buttons["Delete Tag"].firstMatch.tap()

        XCTAssertTrue(app.navigationBars[tag].waitForNonExistence(timeout: 10), "tag page still open")
        XCTAssertTrue(tagButton(app, "Tag A \(test)").waitForExistence(timeout: 10), "prayer's page missing")
        XCTAssertFalse(tagButton(app, tag).exists, "deleted tag still on the prayer")
    }


    func testDetailShowsRows() throws {
        let (app, _) = try openPrayer("Rows")
        XCTAssertTrue(app.staticTexts["Started"].firstMatch.exists)
        XCTAssertTrue(app.buttons["Delete Prayer"].firstMatch.exists)
    }

    func testMarkAnsweredThenActive() throws {
        let (app, _) = try openPrayer("Toggle")
        app.buttons["Mark Answered"].firstMatch.tap()
        XCTAssertTrue(app.buttons["Mark Active"].firstMatch.waitForExistence(timeout: 10), "Mark Active missing")
        XCTAssertTrue(app.staticTexts["Answered"].firstMatch.waitForExistence(timeout: 5), "Answered row missing")

        app.buttons["Mark Active"].firstMatch.tap()
        XCTAssertTrue(app.buttons["Mark Answered"].firstMatch.waitForExistence(timeout: 10))
        XCTAssertFalse(app.staticTexts["Answered"].firstMatch.waitForExistence(timeout: 2), "Answered row must hide")
    }

    func testDeleteConfirmsAndCancelKeeps() throws {
        let (app, title) = try openPrayer("Delete")
        app.buttons["Delete Prayer"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["Delete “\(title)”?"].waitForExistence(timeout: 5), "confirmation missing")

        // iPad confirmation dialogs are popovers with no Cancel button; tapping outside dismisses.
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.02, dy: 0.5)).tap()
        XCTAssertTrue(app.buttons["Delete Prayer"].firstMatch.waitForExistence(timeout: 5), "cancel keeps the detail")

        app.buttons["Delete Prayer"].firstMatch.tap()
        let confirm = app.popovers.buttons["Delete Prayer"].firstMatch
        XCTAssertTrue(confirm.waitForExistence(timeout: 5), "confirm button missing")
        confirm.tap()
        XCTAssertFalse(row(app, title).waitForExistence(timeout: 3), "row removed after confirm")
    }
}
