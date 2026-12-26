import SQLite3
import XCTest

final class CollectionCardsTests: XCTestCase {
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
            .appendingPathComponent("CollectionCardsTests-\(UUID().uuidString).db")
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

    private func launch(database: URL) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["PRAYER_DB_PATH"] = database.path
        app.launchArguments = ["-ResetTips", "-CollectionsBannerDismissed", "YES"]
        app.launch()
        let tab = app.cardsTab
        XCTAssertTrue(tab.waitForExistence(timeout: 20), "Cards tab missing")
        tab.tap()
        return app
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

    private func insertRequest(for card: String, _ title: String, answered: Bool = false) -> String {
        "INSERT INTO PrayerRequest (PrayerCardId, Title, Details, CanNotify, PrayerFrequency, IsAnswered, AnsweredAt, "
            + "CreatedAt, UpdatedAt, NotifyHour, NotifyMinute, NotifyDayOfWeek, NotifyDayOfMonth, NotifyDate, IsImported) "
            + "SELECT (SELECT Id FROM PrayerCard WHERE Title = '\(card)'), '\(title)', Details, CanNotify, PrayerFrequency, \(answered ? 1 : 0), "
            + "AnsweredAt, CreatedAt, UpdatedAt, NotifyHour, NotifyMinute, NotifyDayOfWeek, NotifyDayOfMonth, NotifyDate, "
            + "IsImported FROM PrayerRequest WHERE Id = 5"
    }

    private func element(_ app: XCUIApplication, labelStartingWith prefix: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@", prefix)).firstMatch
    }

    private func element(_ app: XCUIApplication, label: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", label)).firstMatch
    }

    // MARK: - Tests

    func testRootTitleIsCollections() throws {
        let app = launch(database: try prepareDatabase())
        XCTAssertTrue(app.navigationBars["Collections"].waitForExistence(timeout: 20))
    }

    func testSearchFieldHittableAtLaunch() throws {
        let app = launch(database: try prepareDatabase())
        let search = app.searchFields["Search Cards"]
        XCTAssertTrue(search.waitForExistence(timeout: 20))
        XCTAssertTrue(search.isHittable, "the search field must be reachable with no swipe")
    }

    func testRowPushesCollectionCards() throws {
        let app = launch(database: try prepareDatabase([
            insertBox("A CollectionCardsPush"), insertCard("PushCard", box: "A CollectionCardsPush"),
        ]))
        app.openCollection("A CollectionCardsPush")
        XCTAssertTrue(app.navigationBars["A CollectionCardsPush"].waitForExistence(timeout: 10))
        XCTAssertTrue(element(app, labelStartingWith: "PushCard").waitForExistence(timeout: 10))
    }

    func testCardsFavoritesFirstThenAlphabetical() throws {
        let app = launch(database: try prepareDatabase([
            insertBox("A CollectionCardsOrder"),
            insertCard("OrderCard Plain", box: "A CollectionCardsOrder"),
            insertCard("OrderCard Zed", favorite: true, box: "A CollectionCardsOrder"),
        ]))
        app.openCollection("A CollectionCardsOrder")
        let favorite = element(app, labelStartingWith: "OrderCard Zed")
        let plain = element(app, labelStartingWith: "OrderCard Plain")
        XCTAssertTrue(favorite.waitForExistence(timeout: 10))
        XCTAssertTrue(plain.exists)
        XCTAssertLessThan(favorite.frame.minY, plain.frame.minY)
    }

    func testEmptyCollectionShowsNoCards() throws {
        let app = launch(database: try prepareDatabase([insertBox("A CollectionCardsEmpty")]))
        app.openCollection("A CollectionCardsEmpty")
        XCTAssertTrue(app.staticTexts["No Cards"].waitForExistence(timeout: 10))
    }

    func testToolbarOrder() throws {
        let app = launch(database: try prepareDatabase([insertBox("A CollectionCardsToolbar")]))
        app.openCollection("A CollectionCardsToolbar")
        let pray = app.buttons["Pray"].firstMatch
        let more = app.buttons["More"].firstMatch
        let add = app.buttons["Add Card"].firstMatch
        XCTAssertTrue(add.waitForExistence(timeout: 10))
        XCTAssertTrue(pray.exists)
        XCTAssertTrue(more.exists)
        XCTAssertLessThan(pray.frame.minX, more.frame.minX)
        XCTAssertLessThan(more.frame.minX, add.frame.minX)
    }

    func testPrayStartsCollectionSession() throws {
        let app = launch(database: try prepareDatabase([
            insertBox("A CollectionCardsPray"), insertCard("PrayCard", box: "A CollectionCardsPray"),
            insertRequest(for: "PrayCard", "Pray Request"),
        ]))
        app.openCollection("A CollectionCardsPray")
        let pray = app.buttons["Pray"].firstMatch
        XCTAssertTrue(pray.waitForExistence(timeout: 10))
        XCTAssertTrue(pray.isEnabled)
        pray.tap()
        XCTAssertTrue(app.descendants(matching: .any)["PrayerSession_Title"].waitForExistence(timeout: 10))
    }

    func testPrayStartsLooseCardsSession() throws {
        let app = launch(database: try prepareDatabase([
            insertCard("LooseCard"), insertRequest(for: "LooseCard", "Loose Request"),
        ]))
        app.openCollection("Loose Cards")
        let pray = app.buttons["Pray"].firstMatch
        XCTAssertTrue(pray.waitForExistence(timeout: 10))
        XCTAssertTrue(pray.isEnabled)
        pray.tap()
        XCTAssertTrue(app.descendants(matching: .any)["PrayerSession_Title"].waitForExistence(timeout: 10))
    }

    func testPrayDisabledOnEmptyCollection() throws {
        let app = launch(database: try prepareDatabase([insertBox("A CollectionCardsNoPray")]))
        app.openCollection("A CollectionCardsNoPray")
        let pray = app.buttons["Pray"].firstMatch
        XCTAssertTrue(pray.waitForExistence(timeout: 10))
        XCTAssertFalse(pray.isEnabled)
        XCTAssertTrue(app.buttons["Add Card"].firstMatch.isEnabled)
    }

    func testAddCardPreselectsCollection() throws {
        let app = launch(database: try prepareDatabase([insertBox("A CollectionCardsAdd")]))
        app.openCollection("A CollectionCardsAdd")
        let add = app.buttons["Add Card"].firstMatch
        XCTAssertTrue(add.waitForExistence(timeout: 10))
        add.tap()
        let picker = app.descendants(matching: .any)["CardEditor_Collection"].firstMatch
        XCTAssertTrue(picker.waitForExistence(timeout: 10))
        let text = "\(picker.label) \(picker.value as? String ?? "")"
        XCTAssertTrue(text.contains("A CollectionCardsAdd"), "collection not preselected: \(text)")
    }

    // MARK: - Index cards

    private func cardFixture(_ suffix: String, prayers: [String] = [], answered: Bool = false) -> [String] {
        let box = "A Index\(suffix)", card = "Index Card \(suffix)"
        var statements = [insertBox(box), insertCard(card, box: box)]
        statements += prayers.map { insertRequest(for: card, "\($0) \(suffix)") }
        if answered { statements.append(insertRequest(for: card, "Answered \(suffix)", answered: true)) }
        return statements
    }

    func testCardReadsCountAndTwoPreviewsWithNoExpandButtonOrAddPrayerRow() throws {
        let app = launch(database: try prepareDatabase(
            cardFixture("Preview", prayers: ["A Prayer", "B Prayer", "C Prayer"], answered: true)))
        app.openCollection("A IndexPreview")
        let card = element(app, label: "Index Card Preview, 3 active prayers, A Prayer Preview, B Prayer Preview")
        XCTAssertTrue(card.waitForExistence(timeout: 10))
        XCTAssertFalse(element(app, labelStartingWith: "Expand").exists)
        XCTAssertFalse(app.buttons["Add Prayer"].exists)
    }

    func testCardTapOpensCardDetail() throws {
        let app = launch(database: try prepareDatabase(cardFixture("Open", prayers: ["Prayer"])))
        app.openCollection("A IndexOpen")
        let card = element(app, labelStartingWith: "Index Card Open")
        XCTAssertTrue(card.waitForExistence(timeout: 10))
        card.tap()
        XCTAssertTrue(app.navigationBars["Index Card Open"].waitForExistence(timeout: 10))
    }

    func testEmptyCardSaysNoPrayersYet() throws {
        let app = launch(database: try prepareDatabase(cardFixture("Empty")))
        app.openCollection("A IndexEmpty")
        XCTAssertTrue(element(app, label: "Index Card Empty, No prayers yet").waitForExistence(timeout: 10))
    }

    func testAnsweredOnlyCardSaysNoActivePrayers() throws {
        let app = launch(database: try prepareDatabase(cardFixture("Done", answered: true)))
        app.openCollection("A IndexDone")
        XCTAssertTrue(element(app, label: "Index Card Done, No active prayers").waitForExistence(timeout: 10))
    }

    func testQuickAddCardHasNoSwipeAction() throws {
        let app = launch(database: try prepareDatabase())
        app.openCollection("System")
        let card = element(app, labelStartingWith: "Quick Add")
        XCTAssertTrue(card.waitForExistence(timeout: 10))
        card.swipeLeft()
        XCTAssertFalse(app.buttons["Delete"].waitForExistence(timeout: 3))
        card.swipeRight()
        XCTAssertFalse(app.buttons["Favorite"].waitForExistence(timeout: 3))
    }

    func testLockedCardShowsNothingOfItsOwn() throws {
        let box = "A IndexLocked", card = "Index Card Locked"
        let app = launch(database: try prepareDatabase([
            insertBox(box), insertCard(card, protection: 1, box: box), insertRequest(for: card, "Locked Prayer"),
        ]))
        app.openCollection(box)
        XCTAssertTrue(element(app, label: "Protected, locked").waitForExistence(timeout: 10))
        XCTAssertFalse(element(app, labelStartingWith: card).exists)
    }

    func testLoadFailureShowsTryAgain() throws {
        // Schema upkeep recreates a dropped table on open, so the fault is a row whose date cannot decode.
        let app = launch(database: try prepareDatabase(["UPDATE PrayerCardTag SET CreatedAt = NULL"]))
        XCTAssertTrue(app.staticTexts["Can't Load Prayer Cards"].waitForExistence(timeout: 20))
        XCTAssertTrue(app.buttons["Try Again"].exists)
    }
}
