import SQLite3
import XCTest

/// Touch areas at the smallest text size, where a control is at its shortest.
final class TouchTargetUITests: XCTestCase {
    private let card = "Touch Card"
    private let prayer = "Touch Prayer"
    private let answered = "Touch Answered"
    private let collection = "Touch Collection"
    private let tag = "Touch Tag"
    private var fixtureCopy: URL?

    @MainActor
    override func setUp() async throws {
        continueAfterFailure = false
    }

    override func tearDown() {
        if let fixtureCopy { try? FileManager.default.removeItem(at: fixtureCopy) }
        super.tearDown()
    }

    // MARK: - Fixture

    private func prepareDatabase(_ extra: [String]) throws -> URL {
        let source = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("contracts/db/long-upgraded.db")
        let copy = FileManager.default.temporaryDirectory
            .appendingPathComponent("TouchTargetUITests-\(UUID().uuidString).db")
        try FileManager.default.copyItem(at: source, to: copy)
        fixtureCopy = copy
        var handle: OpaquePointer?
        XCTAssertEqual(sqlite3_open(copy.path, &handle), SQLITE_OK)
        defer { sqlite3_close(handle) }
        for statement in fixtureStatements + extra {
            var message: UnsafeMutablePointer<CChar>?
            let result = sqlite3_exec(handle, statement, nil, nil, &message)
            XCTAssertEqual(result, SQLITE_OK, "\(statement): \(message.map { String(cString: $0) } ?? "")")
            sqlite3_free(message)
        }
        return copy
    }

    private var fixtureStatements: [String] {
        [
            "INSERT INTO CardBox (Name, IsSystem, SortOrder, ProtectAllCards, CardProtectionMode, CreatedAt, UpdatedAt) "
                + "VALUES ('\(collection)', 0, 99, 0, 0, 1, 1)",
            "INSERT INTO PrayerCard (Title, CanNotify, PrayerFrequency, IsAnswered, IsFavorite, CreatedAt, UpdatedAt, "
                + "IsSystem, IsImported, ProtectionMode, BoxId, PreArchiveBoxId, SystemKey) "
                + "SELECT '\(card)', CanNotify, PrayerFrequency, IsAnswered, 0, CreatedAt, UpdatedAt, IsSystem, IsImported, 0, "
                + "(SELECT Id FROM CardBox WHERE Name = '\(collection)'), PreArchiveBoxId, SystemKey FROM PrayerCard WHERE Id = 2",
            insertPrayer(prayer, isAnswered: false),
            insertPrayer(answered, isAnswered: true),
            "INSERT INTO PrayerTag (Name, Color, CreatedAt, UpdatedAt, IsSystem) VALUES ('\(tag)', '#336699', 1, 1, 0)",
            "INSERT INTO PrayerCardTag (PrayerCardId, PrayerTagId, CreatedAt, PrayerRequestId) "
                + "SELECT PrayerCardId, (SELECT Id FROM PrayerTag WHERE Name = '\(tag)'), 1, Id "
                + "FROM PrayerRequest WHERE Title = '\(prayer)'",
        ]
    }

    private func insertPrayer(_ title: String, isAnswered: Bool) -> String {
        "INSERT INTO PrayerRequest (PrayerCardId, Title, Details, CanNotify, PrayerFrequency, IsAnswered, AnsweredAt, "
            + "CreatedAt, UpdatedAt, NotifyHour, NotifyMinute, NotifyDayOfWeek, NotifyDayOfMonth, NotifyDate, IsImported) "
            + "SELECT (SELECT Id FROM PrayerCard WHERE Title = '\(card)'), '\(title)', '', CanNotify, PrayerFrequency, "
            + "\(isAnswered ? "1, CreatedAt" : "0, NULL"), CreatedAt, UpdatedAt, NotifyHour, NotifyMinute, "
            + "NotifyDayOfWeek, NotifyDayOfMonth, NotifyDate, 0 FROM PrayerRequest WHERE Id = 5"
    }

    /// Leaves one unanswered prayer, so the Unanswered list shows it without scrolling.
    private var onlyOnePrayerIsUnanswered: [String] {
        ["UPDATE PrayerRequest SET IsAnswered = 1 WHERE Title != '\(prayer)'"]
    }

    // MARK: - Queries

    @MainActor
    private func launch(
        _ arguments: [String] = [], environment: [String: String] = [:], statements: [String] = []
    ) throws -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment = environment
        app.launchEnvironment["PRAYER_DB_PATH"] = try prepareDatabase(statements).path
        app.launchArguments =
            [
                "-ResetTips", "-CollectionsBannerDismissed", "YES", "-ArchivedFolderId", "2",
                "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryXS",
            ] + arguments
        app.launch()
        return app
    }

    @MainActor
    private func tap(_ element: XCUIElement) {
        XCTAssertTrue(element.waitForExistence(timeout: 20), "\(element) missing")
        element.tap()
    }

    @MainActor
    private func row(_ app: XCUIApplication, _ title: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", title)).firstMatch
    }

    @MainActor
    private func openPrayerPage(_ app: XCUIApplication) {
        tap(app.buttons.matching(NSPredicate(format: "label CONTAINS 'Unanswered'")).firstMatch)
        tap(row(app, prayer))
        XCTAssertTrue(app.buttons["Edit Prayer"].firstMatch.waitForExistence(timeout: 10), "prayer page missing")
    }

    // From Home the card's page is the only one with a More button.
    @MainActor
    private func openCardPage(_ app: XCUIApplication) {
        openPrayerPage(app)
        tap(app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Card' AND label CONTAINS %@", card)).firstMatch)
        XCTAssertTrue(app.cardHeader(card).waitForExistence(timeout: 10), "card page missing")
    }

    @MainActor
    private func openScope(_ app: XCUIApplication, _ title: String) {
        tap(app.buttons["Home_PrayerTimeButton"].firstMatch)
        tap(app.buttons[title].firstMatch)
    }

    // MARK: - Assertions

    @MainActor
    private func expectFrame(_ element: XCUIElement) {
        XCTAssertTrue(element.waitForExistence(timeout: 10), "\(element) missing")
        XCTAssertGreaterThanOrEqual(element.frame.width, 44, "\(element) at \(element.frame)")
        XCTAssertGreaterThanOrEqual(element.frame.height, 44, "\(element) at \(element.frame)")
    }

    /// A system bar button reads as smaller than 44 pt and takes touches past its frame, so its touch area is
    /// tried at a corner of a 44 pt square around its center.
    @MainActor
    private func tapCorner(of button: XCUIElement, x: CGFloat, y: CGFloat) {
        // A sheet that is still moving would take the tap somewhere else.
        Thread.sleep(forTimeInterval: 1.5)
        button.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
            .withOffset(CGVector(dx: x * 21.5, dy: y * 21.5))
            .tap()
    }

    /// Opens the sheet once for each corner of its X, which has to close it.
    @MainActor
    private func expectCloseTarget(_ app: XCUIApplication, _ name: String, open: () -> Void) {
        for (x, y) in [(CGFloat(-1), CGFloat(-1)), (1, -1), (-1, 1), (1, 1)] {
            open()
            let close = app.buttons[name].firstMatch
            XCTAssertTrue(close.waitForExistence(timeout: 10), "\(name) missing")
            tapCorner(of: close, x: x, y: y)
            XCTAssertTrue(close.waitForNonExistence(timeout: 10), "\(name) missed at corner \(x), \(y)")
        }
    }

    @MainActor
    private func expectConfirmTarget(_ app: XCUIApplication, _ name: String) {
        let confirm = app.buttons[name].firstMatch
        XCTAssertTrue(confirm.waitForExistence(timeout: 10), "\(name) missing")
        XCTAssertTrue(confirm.isEnabled, "\(name) is disabled")
        tapCorner(of: confirm, x: 1, y: 1)
        XCTAssertTrue(confirm.waitForNonExistence(timeout: 10), "\(name) missed at its corner")
    }

    // MARK: - Rows

    @MainActor
    func testConfirmImportAddIsAtLeast44Points() throws {
        let app = try launch(["-confirmImportHarness"])
        tap(app.buttons["Existing Card"])
        tap(app.buttons["QuickAdd_CardRow"])
        tap(app.buttons["General"].firstMatch)
        XCTAssertTrue(app.staticTexts["Already on This Card (1)"].waitForExistence(timeout: 5))

        expectFrame(app.buttons["ConfirmImport_AddBack"])
    }

    @MainActor
    func testCardPagePrayerLinesAreAtLeast44Points() throws {
        let app = try launch(statements: onlyOnePrayerIsUnanswered)
        openCardPage(app)

        expectFrame(row(app, prayer))
        let disclosure = row(app, "1 Answered")
        expectFrame(disclosure)
        disclosure.tap()
        expectFrame(row(app, answered))
    }

    // MARK: - Sheet bar buttons

    @MainActor
    func testQuickAddBarButtons() throws {
        let app = try launch()
        let open = { self.tap(app.buttons["Quick Add"].firstMatch) }
        expectCloseTarget(app, "QuickAdd_Cancel", open: open)

        open()
        let title = app.textFields.matching(NSPredicate(format: "placeholderValue == 'Title'")).firstMatch
        tap(title)
        title.typeText("Typed")
        expectConfirmTarget(app, "QuickAdd_Confirm")
    }

    @MainActor
    func testCollectionEditorBarButtons() throws {
        let app = try launch()
        tap(app.cardsTab)
        let open = { app.chooseFromAddMenu(.newCollection) }
        expectCloseTarget(app, "CollectionEditor_Cancel", open: open)

        open()
        let name = app.textFields["CollectionEditor_Name"]
        tap(name)
        name.typeText("Typed")
        expectConfirmTarget(app, "CollectionEditor_Confirm")
    }

    @MainActor
    func testCardEditorBarButtons() throws {
        let app = try launch()
        tap(app.cardsTab)
        let open = { app.chooseFromAddMenu(.newCard) }
        expectCloseTarget(app, "CardEditor_Cancel", open: open)

        open()
        let title = app.textFields["CardEditor_Title"]
        tap(title)
        title.typeText("Typed")
        expectConfirmTarget(app, "CardEditor_Confirm")
    }

    @MainActor
    func testPrayerEditorBarButtons() throws {
        let app = try launch(statements: onlyOnePrayerIsUnanswered)
        openPrayerPage(app)
        let open = { self.tap(app.buttons["Edit Prayer"].firstMatch) }
        expectCloseTarget(app, "PrayerEditor_Cancel", open: open)

        open()
        expectConfirmTarget(app, "PrayerEditor_Confirm")
    }

    @MainActor
    func testPinSheetBarButtons() throws {
        let app = try launch(
            environment: ["CONFIDENTIAL_AUTH_STUB": "passcodeNotSet", "CONFIDENTIAL_PIN_STORE": "memory"],
            statements: ["UPDATE PrayerCard SET ProtectionMode = 1 WHERE Title = '\(card)'"])
        tap(app.cardsTab)
        let show = {
            let button = app.buttons["Show Confidential"].firstMatch
            app.showCollections(for: button)
            self.tap(button)
        }
        expectCloseTarget(app, "SetPin_Cancel", open: show)

        show()
        for identifier in ["SetPin_Pin", "SetPin_Confirm"] {
            let field = app.secureTextFields[identifier]
            tap(field)
            field.typeText("123456")
        }
        expectConfirmTarget(app, "SetPin_Save")

        tap(app.buttons["Hide Confidential"].firstMatch)
        expectCloseTarget(app, "EnterPin_Cancel", open: show)
    }

    @MainActor
    func testChooseCardsBarButtons() throws {
        let app = try launch()
        let open = { self.openScope(app, "Choose Cards…") }
        expectCloseTarget(app, "PrayerTimeScope_Cancel", open: open)

        open()
        tap(app.descendants(matching: .any)["PrayerTimeScope_CardsList"].firstMatch.staticTexts[card].firstMatch)
        expectConfirmTarget(app, "PrayerTimeScope_Start")
    }

    @MainActor
    func testChooseCollectionBarButtons() throws {
        let app = try launch()
        let open = { self.openScope(app, "By Collection…") }
        expectCloseTarget(app, "PrayerTimeScope_Cancel", open: open)

        open()
        tap(row(app, collection))
        expectConfirmTarget(app, "PrayerTimeScope_Start")
    }

    @MainActor
    func testChooseTagsBarButtons() throws {
        let app = try launch()
        let open = { self.openScope(app, "By Tags…") }
        expectCloseTarget(app, "PrayerTimeScope_Cancel", open: open)

        open()
        tap(row(app, tag))
        expectConfirmTarget(app, "PrayerTimeScope_Start")
    }

    @MainActor
    func testMoveToCloseButton() throws {
        let app = try launch(statements: onlyOnePrayerIsUnanswered)
        openCardPage(app)

        expectCloseTarget(app, "Close") {
            tap(app.buttons["More"].firstMatch)
            tap(app.buttons["Move To…"].firstMatch)
        }
    }
}
