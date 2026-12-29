import XCTest

final class CardDetailUITests: XCTestCase {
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

    private func launch(database: URL, arguments: [String], tab name: String = "Cards") -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["PRAYER_DB_PATH"] = database.path
        app.launchArguments = arguments
        app.launch()
        let tab = app.tabBars.buttons[name].exists ? app.tabBars.buttons[name] : app.buttons[name].firstMatch
        XCTAssertTrue(tab.waitForExistence(timeout: 20), "\(name) tab missing")
        tab.tap()
        return app
    }

    private func standardArguments(showTip: Bool = false) -> [String] {
        ["-ResetTips", "-CollectionsBannerDismissed", showTip ? "NO" : "YES", "-ArchivedFolderId", "2"]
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

    private func headerLabel(_ card: String, in collection: String = "Loose Cards") -> String {
        "\(card), \(collection), Not prayed yet"
    }

    private func header(_ app: XCUIApplication, _ card: String, in collection: String = "Loose Cards") -> XCUIElement {
        element(app, label: headerLabel(card, in: collection))
    }

    /// From a prayer's page: opens its card, opens the prayer again from its line, and goes back to the card.
    private func openPrayerFromCardLine(_ app: XCUIApplication, card: String, prayer: String) {
        let cardRow = element(app, labelStartingWith: "Card, \(card)")
        XCTAssertTrue(cardRow.waitForExistence(timeout: 10), "Card row missing")
        cardRow.tap()
        XCTAssertTrue(header(app, card).waitForExistence(timeout: 10), "card header missing")
        // A split view also lists the prayer, so look only in the card page's list.
        let line = app.collectionViews.containing(NSPredicate(format: "label == %@", headerLabel(card))).firstMatch
            .buttons.matching(NSPredicate(format: "label BEGINSWITH %@", prayer)).firstMatch
        XCTAssertTrue(line.waitForExistence(timeout: 10), "prayer line missing")
        line.tap()
        XCTAssertTrue(app.buttons["Mark Answered"].firstMatch.waitForExistence(timeout: 10), "prayer page missing")
        app.buttons["BackButton"].firstMatch.tap()
        XCTAssertTrue(header(app, card).waitForExistence(timeout: 10), "Back must return to the card")
    }

    private func open(_ app: XCUIApplication, card title: String, in collection: String = "Loose Cards") {
        waitForList(app, collection: collection)
        // The Home tab's "Quick Add" toolbar button shares the system card's label, so look only at list cells.
        let row = app.cardListRow(title)
        XCTAssertTrue(row.waitForExistence(timeout: 10), "\(title) row missing")
        row.tap()
        openedCard = title
        XCTAssertTrue(app.navigationBars[title].waitForExistence(timeout: 10), "\(title) detail missing")
    }

    // A collection's card list also has a More menu, so scope the lookup to the open card's navigation bar.
    private var openedCard = ""

    private func openMore(_ app: XCUIApplication) {
        let more = app.navigationBars[openedCard].buttons["More"].firstMatch
        XCTAssertTrue(more.waitForExistence(timeout: 10))
        more.tap()
    }

    private func waitForList(_ app: XCUIApplication, collection: String = "Loose Cards") {
        app.openCollection(collection)
    }

    // MARK: - Tests

    func testToolbarHoldsShareEditNewPrayerAndMore() throws {
        let database = try prepareDatabase([
            insertCard("DetailToolbar"),
            insertRequest(for: "DetailToolbar", "DetailToolbar Prayer"),
        ])
        let app = launch(database: database, arguments: standardArguments())
        open(app, card: "DetailToolbar")
        for name in ["Share", "Edit", "New Prayer", "More"] {
            let button = app.navigationBars["DetailToolbar"].buttons[name].firstMatch
            XCTAssertTrue(button.waitForExistence(timeout: 10), "\(name) missing")
            XCTAssertTrue(button.isEnabled, "\(name) disabled")
        }
    }

    func testMoreMenuOrder() throws {
        let database = try prepareDatabase([insertCard("DetailMenu")])
        let app = launch(database: database, arguments: standardArguments())
        open(app, card: "DetailMenu")
        XCTAssertTrue(app.navigationBars["DetailMenu"].buttons["Edit"].waitForExistence(timeout: 10))
        let shares = app.buttons.matching(identifier: "Share")
        let edits = app.buttons.matching(identifier: "Edit")
        let shareCount = shares.count
        let editCount = edits.count
        openMore(app)
        let labels = ["Favorite", "Move To…", "Archive", "Delete…"]
        let items = labels.map { app.buttons[$0].firstMatch }
        XCTAssertTrue(items[0].waitForExistence(timeout: 5))
        XCTAssertTrue(items.allSatisfy { $0.exists }, "missing menu item")
        let positions = items.map { $0.frame.minY }
        XCTAssertEqual(positions, positions.sorted(), "menu out of order: \(positions)")
        // The toolbar's own buttons can stay readable under the menu, so only an added one shows it holds them.
        XCTAssertLessThanOrEqual(shares.count, shareCount, "Share must not be in More")
        XCTAssertLessThanOrEqual(edits.count, editCount, "Edit must not be in More")
    }

    @MainActor
    func testMoreHoldsNoSecondMore() throws {
        try XCTSkipUnless(UIDevice.current.userInterfaceIdiom == .pad, "Needs an iPad")
        addTeardownBlock { @MainActor in XCUIDevice.shared.orientation = .portrait }
        XCUIDevice.shared.orientation = .portrait
        let database = try prepareDatabase([
            insertCard("DetailOneMore"),
            insertRequest(for: "DetailOneMore", "DetailOneMore Prayer"),
            "UPDATE PrayerRequest SET IsAnswered = 1 WHERE Title != 'DetailOneMore Prayer'",
        ])
        // The card page from Home sits in a column too narrow for all of its buttons.
        let app = launch(database: database, arguments: standardArguments(), tab: "Home")
        app.buttons.matching(NSPredicate(format: "label CONTAINS 'Unanswered'")).firstMatch.tap()
        let row = element(app, labelStartingWith: "DetailOneMore Prayer")
        XCTAssertTrue(row.waitForExistence(timeout: 20), "prayer row missing")
        row.tap()
        let cardRow = element(app, labelStartingWith: "Card, DetailOneMore")
        XCTAssertTrue(cardRow.waitForExistence(timeout: 10), "Card row missing")
        cardRow.tap()
        XCTAssertTrue(header(app, "DetailOneMore").waitForExistence(timeout: 10), "card page missing")

        let more = app.buttons["More"].firstMatch
        XCTAssertTrue(more.waitForExistence(timeout: 10))
        let framesBefore = app.collectionViewFrames()
        more.tap()
        let menu = try XCTUnwrap(app.openedMenuCollectionView(excluding: framesBefore), "More menu did not open")
        XCTAssertTrue(menu.buttons["Move To…"].waitForExistence(timeout: 5), "Move To… missing")
        XCTAssertFalse(menu.buttons["More"].exists, "a More inside More")
    }

    func testMoveToUpdatesSubtitle() throws {
        let database = try prepareDatabase([insertBox("DetailMove Box"), insertCard("DetailMove")])
        let app = launch(database: database, arguments: standardArguments())
        open(app, card: "DetailMove")
        openMore(app)
        app.buttons["Move To…"].firstMatch.tap()
        let loose = app.buttons["Loose Cards"].firstMatch
        let target = app.buttons["DetailMove Box"].firstMatch
        XCTAssertTrue(loose.waitForExistence(timeout: 5))
        XCTAssertTrue(target.exists)
        XCTAssertLessThan(loose.frame.minY, target.frame.minY)
        target.tap()
        XCTAssertTrue(
            header(app, "DetailMove", in: "DetailMove Box").waitForExistence(timeout: 5), "header not updated")
    }

    func testArchivePopsWithoutAsking() throws {
        let database = try prepareDatabase([insertCard("DetailArchive")])
        let app = launch(database: database, arguments: standardArguments())
        open(app, card: "DetailArchive")
        openMore(app)
        app.buttons["Archive"].firstMatch.tap()
        XCTAssertTrue(app.navigationBars["DetailArchive"].waitForNonExistence(timeout: 10), "detail still shown")
        XCTAssertFalse(app.staticTexts["Archive Card?"].exists)
    }

    func testArchivedCardsPrayerLeavesPrayersUntilUnarchived() throws {
        let database = try prepareDatabase([
            insertCard("DetailPutAway"),
            insertRequest(for: "DetailPutAway", "DetailPutAway Prayer"),
        ])
        let app = launch(database: database, arguments: standardArguments())
        open(app, card: "DetailPutAway")
        openMore(app)
        app.buttons["Archive"].firstMatch.tap()
        XCTAssertTrue(app.navigationBars["DetailPutAway"].waitForNonExistence(timeout: 10), "detail still shown")

        app.openTab("Prayers")
        let row = element(app, labelStartingWith: "DetailPutAway Prayer")
        // A row that stays listed shows the list has loaded, so the missing row means something.
        XCTAssertTrue(element(app, labelStartingWith: "Fixture Prayer 1").waitForExistence(timeout: 20), "list not loaded")
        XCTAssertFalse(row.exists, "archived prayer still listed")

        app.openTab("Cards")
        open(app, card: "DetailPutAway", in: "Archived")
        let line = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "DetailPutAway Prayer")).firstMatch
        XCTAssertTrue(line.waitForExistence(timeout: 10), "prayer line missing")
        line.tap()
        XCTAssertTrue(app.buttons["Mark Answered"].firstMatch.waitForExistence(timeout: 10), "prayer page missing")
        app.buttons["BackButton"].firstMatch.tap()
        openMore(app)
        app.buttons["Unarchive"].firstMatch.tap()
        XCTAssertTrue(header(app, "DetailPutAway").waitForExistence(timeout: 5), "header not updated")

        app.openTab("Prayers")
        XCTAssertTrue(row.waitForExistence(timeout: 10), "prayer not back")
    }

    func testUnarchiveStays() throws {
        let database = try prepareDatabase([insertCard("DetailUnarchive", box: "Archived")])
        let app = launch(database: database, arguments: standardArguments())
        open(app, card: "DetailUnarchive", in: "Archived")
        openMore(app)
        XCTAssertFalse(app.buttons["Archive"].firstMatch.exists)
        app.buttons["Unarchive"].firstMatch.tap()
        XCTAssertFalse(app.staticTexts["Archive Card?"].exists)
        XCTAssertTrue(app.navigationBars["DetailUnarchive"].waitForExistence(timeout: 5))
        XCTAssertTrue(header(app, "DetailUnarchive").waitForExistence(timeout: 5), "header not updated")
    }

    func testDeleteNamesCardAndCount() throws {
        let database = try prepareDatabase([
            insertCard("DetailDelete"),
            insertRequest(for: "DetailDelete", "Delete Request One"),
            insertRequest(for: "DetailDelete", "Delete Request Two"),
        ])
        let app = launch(database: database, arguments: standardArguments())
        open(app, card: "DetailDelete")
        openMore(app)
        app.buttons["Delete…"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["Delete “DetailDelete”?"].waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["This also deletes its 2 prayers."].exists)
        // An iPad popover has no Cancel button; tapping outside it cancels.
        let cancel = app.buttons["Cancel"].firstMatch
        if cancel.exists {
            cancel.tap()
        } else {
            app.windows.firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.02, dy: 0.98)).tap()
        }
        XCTAssertTrue(app.navigationBars["DetailDelete"].waitForExistence(timeout: 5), "cancel must keep the card")
    }

    func testEmptyState() throws {
        let database = try prepareDatabase([insertCard("DetailEmpty")])
        let app = launch(database: database, arguments: standardArguments())
        open(app, card: "DetailEmpty")
        XCTAssertTrue(app.staticTexts["No Prayers"].waitForExistence(timeout: 5))
        XCTAssertTrue(header(app, "DetailEmpty").exists)
        let bar = app.navigationBars["DetailEmpty"]
        XCTAssertFalse(bar.buttons["Share"].isEnabled, "nothing to share")
        for name in ["Edit", "New Prayer", "More"] {
            XCTAssertTrue(bar.buttons[name].isEnabled, "\(name) disabled")
        }
        let pray = app.buttons["CardDetail_PrayButton"]
        XCTAssertTrue(pray.exists)
        XCTAssertFalse(pray.isEnabled, "nothing to pray for")
    }

    func testPrayIsPinnedBelowTheCard() throws {
        let database = try prepareDatabase([
            insertCard("DetailPray"),
            insertRequest(for: "DetailPray", "DetailPray Prayer"),
        ])
        let app = launch(database: database, arguments: standardArguments())
        open(app, card: "DetailPray")
        let pray = app.buttons["CardDetail_PrayButton"]
        XCTAssertTrue(pray.waitForExistence(timeout: 5))
        XCTAssertTrue(pray.isEnabled)
        XCTAssertFalse(app.navigationBars["DetailPray"].buttons["Pray"].exists, "Pray left the top bar")
        XCTAssertGreaterThan(pray.frame.minY, header(app, "DetailPray").frame.maxY)
    }

    func testPrayerLineFromHome() throws {
        let database = try prepareDatabase([
            insertCard("DetailHome"),
            insertRequest(for: "DetailHome", "DetailHome Prayer"),
        ])
        let app = launch(database: database, arguments: standardArguments(), tab: "Home")
        app.buttons.matching(NSPredicate(format: "label CONTAINS 'Unanswered'")).firstMatch.tap()
        let row = element(app, labelStartingWith: "DetailHome Prayer")
        XCTAssertTrue(row.waitForExistence(timeout: 20), "prayer row missing")
        row.tap()
        openPrayerFromCardLine(app, card: "DetailHome", prayer: "DetailHome Prayer")
    }

    func testPrayerLineFromPrayers() throws {
        let database = try prepareDatabase([
            insertCard("DetailList"),
            insertRequest(for: "DetailList", "DetailList Prayer"),
        ])
        let app = launch(database: database, arguments: standardArguments(), tab: "Prayers")
        let row = element(app, labelStartingWith: "DetailList Prayer")
        XCTAssertTrue(row.waitForExistence(timeout: 20), "prayer row missing")
        row.tap()
        openPrayerFromCardLine(app, card: "DetailList", prayer: "DetailList Prayer")
    }

    func testPrayerLineFromTags() throws {
        let database = try prepareDatabase([
            insertCard("DetailTagged"),
            insertRequest(for: "DetailTagged", "DetailTagged Prayer"),
            "INSERT INTO PrayerTag (Name, Color, CreatedAt, UpdatedAt, IsSystem) VALUES ('DetailTag', '#336699', 1, 1, 0)",
            "INSERT INTO PrayerCardTag (PrayerCardId, PrayerTagId, CreatedAt, PrayerRequestId) "
                + "SELECT PrayerCardId, (SELECT Id FROM PrayerTag WHERE Name = 'DetailTag'), 1, Id "
                + "FROM PrayerRequest WHERE Title = 'DetailTagged Prayer'",
        ])
        let app = launch(database: database, arguments: standardArguments(), tab: "Tags")
        let tag = element(app, labelStartingWith: "DetailTag")
        XCTAssertTrue(tag.waitForExistence(timeout: 20), "tag row missing")
        tag.tap()
        let row = element(app, labelStartingWith: "DetailTagged Prayer")
        XCTAssertTrue(row.waitForExistence(timeout: 20), "prayer row missing")
        row.tap()
        openPrayerFromCardLine(app, card: "DetailTagged", prayer: "DetailTagged Prayer")
    }

    func testAnsweredRowExpandsInPlace() throws {
        let database = try prepareDatabase([
            insertCard("DetailAnswered"),
            insertRequest(for: "DetailAnswered", "DetailAnswered Prayer"),
            "UPDATE PrayerRequest SET IsAnswered = 1 WHERE Title = 'DetailAnswered Prayer'",
        ])
        let app = launch(database: database, arguments: standardArguments())
        open(app, card: "DetailAnswered")
        let answered = app.buttons["1 Answered"]
        XCTAssertTrue(answered.waitForExistence(timeout: 5))
        XCTAssertEqual(answered.value as? String, "Collapsed")
        XCTAssertFalse(element(app, labelStartingWith: "DetailAnswered Prayer").exists)
        answered.tap()
        XCTAssertTrue(element(app, labelStartingWith: "DetailAnswered Prayer").waitForExistence(timeout: 5))
        XCTAssertEqual(answered.value as? String, "Expanded")
    }

    func testSystemCardMenu() throws {
        let app = launch(database: try prepareDatabase(), arguments: standardArguments())
        open(app, card: "Quick Add", in: "System")
        let bar = app.navigationBars["Quick Add"]
        XCTAssertTrue(bar.buttons["New Prayer"].waitForExistence(timeout: 10))
        XCTAssertFalse(bar.buttons["Share"].exists, "Share must be hidden")
        XCTAssertFalse(bar.buttons["Edit"].exists, "Edit must be hidden")
        openMore(app)
        XCTAssertTrue(app.buttons["Move To…"].firstMatch.waitForExistence(timeout: 5))
        for hidden in ["Delete…", "Edit", "Share", "Archive", "Unarchive", "Favorite", "Unfavorite"] {
            XCTAssertFalse(app.buttons[hidden].firstMatch.exists, "\(hidden) must be hidden")
        }
    }
}
