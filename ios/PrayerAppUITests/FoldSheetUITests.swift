import SQLite3
import XCTest

/// Runs where there is a hinge, on `Dev Duo`: open sheets keep their state through unfolding and folding.
final class FoldSheetUITests: XCTestCase {
    private enum Origin: String {
        case prayers = "Prayers"
        case cards = "Cards"
        case home = "Home"
        case tags = "Tags"
    }

    private let card = "Fold Card"
    private let prayer = "Fold Prayer"
    private let tag = "Fold Tag"
    private let collection = "Fold Collection"
    private var fixtureCopy: URL?

    @MainActor
    override func setUp() async throws {
        let hinge = XCUIDevice.shared.hinge
        try XCTSkipIf(hinge == nil, "Needs a device with a hinge")
        continueAfterFailure = false
        XCUIDevice.shared.orientation = .portrait
    }

    override func tearDown() {
        if let fixtureCopy { try? FileManager.default.removeItem(at: fixtureCopy) }
        super.tearDown()
    }

    // MARK: - Fixture

    private func prepareDatabase(_ extra: [String] = []) throws -> URL {
        let source = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("contracts/db/long-upgraded.db")
        let copy = FileManager.default.temporaryDirectory
            .appendingPathComponent("FoldSheetUITests-\(UUID().uuidString).db")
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

    // Every other prayer is answered, so each list shows the one row without scrolling.
    private var fixtureStatements: [String] {
        [
            "INSERT INTO CardBox (Name, IsSystem, SortOrder, ProtectAllCards, CardProtectionMode, CreatedAt, UpdatedAt) "
                + "VALUES ('\(collection)', 0, 99, 0, 0, 1, 1)",
            "INSERT INTO PrayerCard (Title, CanNotify, PrayerFrequency, IsAnswered, IsFavorite, CreatedAt, UpdatedAt, "
                + "IsSystem, IsImported, ProtectionMode, BoxId, PreArchiveBoxId, SystemKey) "
                + "SELECT '\(card)', CanNotify, PrayerFrequency, IsAnswered, 0, CreatedAt, UpdatedAt, IsSystem, IsImported, 0, "
                + "(SELECT Id FROM CardBox WHERE Name = '\(collection)'), PreArchiveBoxId, SystemKey FROM PrayerCard WHERE Id = 2",
            "INSERT INTO PrayerRequest (PrayerCardId, Title, Details, CanNotify, PrayerFrequency, IsAnswered, AnsweredAt, "
                + "CreatedAt, UpdatedAt, NotifyHour, NotifyMinute, NotifyDayOfWeek, NotifyDayOfMonth, NotifyDate, IsImported) "
                + "SELECT (SELECT Id FROM PrayerCard WHERE Title = '\(card)'), '\(prayer)', '', CanNotify, PrayerFrequency, 0, "
                + "NULL, CreatedAt, UpdatedAt, NotifyHour, NotifyMinute, NotifyDayOfWeek, NotifyDayOfMonth, NotifyDate, 0 "
                + "FROM PrayerRequest WHERE Id = 5",
            "INSERT INTO PrayerTag (Name, Color, CreatedAt, UpdatedAt, IsSystem) VALUES ('\(tag)', '#336699', 1, 1, 0)",
            "INSERT INTO PrayerCardTag (PrayerCardId, PrayerTagId, CreatedAt, PrayerRequestId) "
                + "SELECT PrayerCardId, (SELECT Id FROM PrayerTag WHERE Name = '\(tag)'), 1, Id "
                + "FROM PrayerRequest WHERE Title = '\(prayer)'",
            "UPDATE PrayerRequest SET IsAnswered = 1 WHERE Title != '\(prayer)'",
        ]
    }

    // MARK: - Hinge

    @MainActor
    private func setHinge(_ angle: CGFloat, _ app: XCUIApplication) {
        let window = app.windows.firstMatch
        let before = window.frame.size
        XCUIDevice.shared.hinge?.angle = angle
        let deadline = Date().addingTimeInterval(10)
        while window.frame.size == before, Date() < deadline { Thread.sleep(forTimeInterval: 0.25) }
        XCTAssertNotEqual(window.frame.size, before, "the hinge did not change the display")
        // The new layout settles after the window has its size, and an early read would see the old one.
        Thread.sleep(forTimeInterval: 1)
    }

    @MainActor
    private func unfoldThenFold(_ app: XCUIApplication, expecting expectations: () -> Void) {
        for angle in [CGFloat.pi, 0] {
            setHinge(angle, app)
            expectations()
        }
    }

    /// Types after each hinge move without tapping the field, which fails unless the field kept its focus.
    @MainActor
    private func unfoldThenFold(
        _ app: XCUIApplication, typingInto field: XCUIElement, _ keystrokes: [String] = ["a", "b"],
        expecting expectations: () -> Void = {}
    ) {
        var text = field.value as? String ?? ""
        for (angle, keystroke) in zip([CGFloat.pi, 0], keystrokes) {
            setHinge(angle, app)
            expect(field, text)
            expectations()
            field.typeText(keystroke)
            text += keystroke
            expect(field, text)
        }
    }

    // MARK: - Queries

    @MainActor
    private func launch(_ origin: Origin) throws -> XCUIApplication {
        XCUIDevice.shared.hinge?.angle = 0
        let app = XCUIApplication()
        app.launchEnvironment["PRAYER_DB_PATH"] = try prepareDatabase().path
        app.launchArguments = ["-ResetTips", "-CollectionsBannerDismissed", "YES"]
        app.launch()
        let name = origin.rawValue
        let tab = app.tabBars.buttons[name].exists ? app.tabBars.buttons[name] : app.buttons[name].firstMatch
        tap(tab)
        return app
    }

    @MainActor
    private func tap(_ element: XCUIElement) {
        XCTAssertTrue(element.waitForExistence(timeout: 20), "\(element) missing")
        element.tap()
    }

    @MainActor
    private func type(_ text: String, into field: XCUIElement) {
        tap(field)
        field.typeText(text)
    }

    @MainActor
    private func expect(_ field: XCUIElement, _ value: String) {
        XCTAssertTrue(field.waitForExistence(timeout: 10), "\(field) missing")
        XCTAssertEqual(field.value as? String, value)
    }

    @MainActor
    private func expectSelected(_ element: XCUIElement) {
        XCTAssertTrue(element.waitForExistence(timeout: 10), "\(element) missing")
        XCTAssertTrue(element.isSelected, "\(element) lost its selection")
    }

    @MainActor
    private func row(_ app: XCUIApplication, _ title: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@", title)).firstMatch
    }

    @MainActor
    private func openPrayerPage(_ app: XCUIApplication, from origin: Origin) {
        switch origin {
        case .prayers:
            break
        case .cards:
            openCardPage(app, from: origin)
        case .home:
            tap(app.buttons.matching(NSPredicate(format: "label CONTAINS 'Unanswered'")).firstMatch)
        case .tags:
            tap(row(app, tag))
        }
        tap(row(app, prayer))
        XCTAssertTrue(app.buttons["Edit Prayer"].firstMatch.waitForExistence(timeout: 10), "prayer page missing")
    }

    @MainActor
    private func openCardPage(_ app: XCUIApplication, from origin: Origin) {
        if origin == .cards {
            app.openCollection(collection)
            tap(row(app, card))
        } else {
            openPrayerPage(app, from: origin)
            tap(app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Card' AND label CONTAINS %@", card)).firstMatch)
        }
        XCTAssertTrue(app.navigationBars[card].waitForExistence(timeout: 10), "card page missing")
    }

    @MainActor
    private func swipe(_ app: XCUIApplication, to element: XCUIElement, up: Bool) {
        var swipes = 0
        while !element.isHittable, swipes < 5 {
            if up { app.swipeUp() } else { app.swipeDown() }
            swipes += 1
        }
    }

    // The closed Duo collapses the search field to a toolbar button until it is tapped.
    @MainActor
    private func searchCards(_ app: XCUIApplication) -> XCUIElement {
        let field = app.searchFields.matching(NSPredicate(format: "placeholderValue == 'Search Cards'")).firstMatch
        if !field.waitForExistence(timeout: 5) { tap(app.buttons["Search"].firstMatch) }
        return field
    }

    @MainActor
    private func chooseScope(_ app: XCUIApplication, _ title: String) {
        tap(app.buttons["Home_PrayerTimeButton"].firstMatch)
        tap(app.buttons[title].firstMatch)
    }

    // MARK: - Passphrase sheet

    private enum PassphraseUse {
        case protectBackup, enterPassphrase

        var field: String { self == .protectBackup ? "backup.passphraseField" : "backup.restorePassphraseField" }
        var confirm: String { self == .protectBackup ? "backup.protectBackup" : "backup.restorePassphraseRestore" }
    }

    @MainActor
    private func launchBackup(
        _ use: PassphraseUse, angle: CGFloat, orientation: UIDeviceOrientation = .portrait, arguments: [String] = []
    ) throws -> XCUIApplication {
        XCUIDevice.shared.orientation = orientation
        XCUIDevice.shared.hinge?.angle = angle
        let app = XCUIApplication()
        app.launchEnvironment["PRAYER_DB_PATH"] = try prepareDatabase(
            ["UPDATE PrayerCard SET ProtectionMode = 1 WHERE Title = '\(card)'"]).path
        if use == .enterPassphrase {
            app.launchEnvironment["PRAYER_RESTORE_IMPORT_URL"] = URL(fileURLWithPath: #filePath)
                .deletingLastPathComponent().appendingPathComponent("Fixtures/protected-backup.pcrd").path
        }
        app.launchArguments = ["-ResetTips"] + arguments
        app.launch()
        tap(app.buttons["Settings"].firstMatch)
        tap(app.descendants(matching: .any)["settings.row.backup"].firstMatch)
        return app
    }

    @MainActor
    private func openPassphraseSheet(_ app: XCUIApplication, _ use: PassphraseUse) -> XCUIElement {
        switch use {
        case .protectBackup:
            tap(app.buttons["backup.backUpNow"].firstMatch)
            tap(app.buttons["backup.protectChoice"].firstMatch)
        case .enterPassphrase:
            tap(app.buttons["backup.restore"].firstMatch)
            tap(app.alerts.buttons["backup.restoreConfirm"].firstMatch)
        }
        let field = app.secureTextFields[use.field]
        XCTAssertTrue(field.waitForExistence(timeout: 10), "passphrase sheet missing")
        return field
    }

    /// A button under the status bar exists and reads as enabled, so only hittability shows it can't be tapped.
    @MainActor
    private func expectTappable(_ app: XCUIApplication, _ use: PassphraseUse, _ context: String) {
        // The sheet is still moving to its place when its field first exists.
        Thread.sleep(forTimeInterval: 1.5)
        let close = app.buttons["Close"].firstMatch
        let confirm = app.buttons[use.confirm].firstMatch
        XCTAssertTrue(close.isHittable, "\(context): Close can't be tapped at \(close.frame)")
        XCTAssertTrue(confirm.isHittable, "\(context): the checkmark can't be tapped at \(confirm.frame)")
        let window = app.windows.firstMatch.frame
        guard window.width > window.height else { return }
        // A flat Duo's trailing sheet is wider than its half, so the field's middle tells the side.
        let field = app.secureTextFields[use.field].frame
        XCTAssertGreaterThan(field.midX, window.midX, "\(context): a sheet held wide left the trailing side")
    }

    // The placement fails in most openings and not all, so one opening proves nothing.
    @MainActor
    private func checkOpenings(
        _ use: PassphraseUse, angle: CGFloat, orientation: UIDeviceOrientation = .portrait, count: Int = 4
    ) throws {
        let app = try launchBackup(use, angle: angle, orientation: orientation)
        for opening in 1...count {
            let field = openPassphraseSheet(app, use)
            // No tap before typing: the sheet's field has focus when it opens.
            field.typeText("abcdefghijkl")
            expectTappable(app, use, "opening \(opening)")
            app.buttons["Close"].firstMatch.tap()
            XCTAssertTrue(field.waitForNonExistence(timeout: 10), "opening \(opening): the sheet didn't close")
        }
    }

    @MainActor
    func testProtectBackupOpenedFlat() throws { try checkOpenings(.protectBackup, angle: .pi) }

    @MainActor
    func testProtectBackupOpenedHalfFolded() throws { try checkOpenings(.protectBackup, angle: 2.0) }

    @MainActor
    func testEnterPassphraseOpenedFlat() throws { try checkOpenings(.enterPassphrase, angle: .pi) }

    @MainActor
    func testEnterPassphraseOpenedHalfFolded() throws { try checkOpenings(.enterPassphrase, angle: 2.0) }

    @MainActor
    func testProtectBackupClosedAndHeldTall() throws {
        try checkOpenings(.protectBackup, angle: 0, count: 2)
        try checkOpenings(.protectBackup, angle: .pi, orientation: .landscapeLeft, count: 2)
    }

    @MainActor
    func testEnterPassphraseClosedAndHeldTall() throws {
        try checkOpenings(.enterPassphrase, angle: 0, count: 2)
        try checkOpenings(.enterPassphrase, angle: .pi, orientation: .landscapeLeft, count: 2)
    }

    @MainActor
    func testPassphraseSheetKeepsTextThroughFold() throws {
        let app = try launchBackup(.enterPassphrase, angle: 0)
        let field = openPassphraseSheet(app, .enterPassphrase)
        field.typeText("abc")
        // A secure field reads as one bullet per character.
        unfoldThenFold(app, typingInto: field, ["•", "•"]) {
            expectTappable(app, .enterPassphrase, "after a fold")
        }
    }

    /// Drags the sheet up and expects its last text to end above the keyboard. A `swipeUp` on the list starts
    /// low enough to land on the keyboard, which takes the touch even when the screenshot doesn't draw it.
    @MainActor
    private func checkScrollsToEnd(_ use: PassphraseUse, angle: CGFloat) throws {
        let app = try launchBackup(use, angle: angle, arguments: [
            "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL",
        ])
        _ = openPassphraseSheet(app, use)
        let list = app.collectionViews.containing(.secureTextField, identifier: use.field).firstMatch
        let start = use == .protectBackup ? "At least 12 characters" : "Replaces all your current data"
        let last = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", start)).firstMatch
        // Read before the first drag, because the field that identifies the list scrolls out of it.
        let middle = list.frame.midX
        let window = app.windows.firstMatch
        let keyboard = app.keyboards.firstMatch
        let bottom = keyboard.exists ? keyboard.frame.minY : window.frame.maxY
        let origin = window.coordinate(withNormalizedOffset: .zero)
        var drags = 0
        while !(last.exists && last.frame.maxY <= bottom), drags < 10 {
            let from = origin.withOffset(CGVector(dx: middle, dy: bottom * 0.8))
            let to = origin.withOffset(CGVector(dx: middle, dy: bottom * 0.2))
            from.press(forDuration: 0.05, thenDragTo: to, withVelocity: .slow, thenHoldForDuration: 0.3)
            drags += 1
        }
        XCTAssertTrue(last.exists, "the last text never came on screen")
        XCTAssertLessThanOrEqual(last.frame.maxY, bottom, "the last text can't be scrolled into view: \(last.frame)")
    }

    @MainActor
    func testProtectBackupScrollsAtLargestTextClosed() throws { try checkScrollsToEnd(.protectBackup, angle: 0) }

    @MainActor
    func testProtectBackupScrollsAtLargestTextOpen() throws { try checkScrollsToEnd(.protectBackup, angle: .pi) }

    @MainActor
    func testEnterPassphraseScrollsAtLargestTextClosed() throws { try checkScrollsToEnd(.enterPassphrase, angle: 0) }

    @MainActor
    func testEnterPassphraseScrollsAtLargestTextOpen() throws { try checkScrollsToEnd(.enterPassphrase, angle: .pi) }

    // MARK: - Editors

    @MainActor
    private func checkPrayerEditor(from origin: Origin) throws {
        let app = try launch(origin)
        openPrayerPage(app, from: origin)
        tap(app.buttons["Edit Prayer"].firstMatch)
        let title = app.textFields["PrayerEditor_Title"]
        let details = app.descendants(matching: .any)["PrayerEditor_Details"].firstMatch
        type(" typed", into: title)
        type("more", into: details)
        unfoldThenFold(app, typingInto: details) { expect(title, "\(prayer) typed") }
    }

    @MainActor
    private func checkNewPrayer(from origin: Origin) throws {
        let app = try launch(origin)
        openCardPage(app, from: origin)
        tap(app.buttons["New Prayer"].firstMatch)
        let title = app.textFields["PrayerEditor_Title"]
        XCTAssertTrue(title.waitForExistence(timeout: 10), "editor missing")

        // Nothing is typed yet, and the new editor has focused Title itself.
        unfoldThenFold(app) { XCTAssertTrue(title.waitForExistence(timeout: 10), "editor closed") }
        title.typeText("Typed")
        expect(title, "Typed")

        let answered = app.switches["PrayerEditor_Answered"].firstMatch
        swipe(app, to: answered, up: true)
        let knob = answered.switches.firstMatch
        (knob.exists ? knob : answered).tap()
        swipe(app, to: title, up: false)

        let details = app.descendants(matching: .any)["PrayerEditor_Details"].firstMatch
        type("more", into: details)
        unfoldThenFold(app, typingInto: details) { expect(title, "Typed") }

        swipe(app, to: answered, up: true)
        expect(answered, "1")
    }

    @MainActor
    private func checkCardEditor(from origin: Origin) throws {
        let app = try launch(origin)
        openCardPage(app, from: origin)
        tap(app.buttons["Edit"].firstMatch)
        let locked = app.segmentedControls.buttons["Locked"].firstMatch
        tap(locked)
        let title = app.textFields["CardEditor_Title"]
        type(" typed", into: title)
        unfoldThenFold(app, typingInto: title) { expectSelected(locked) }
    }

    // MARK: - Tests

    // Held tall, flat and half folded share one window size, so `setHinge` can't move between them.
    @MainActor
    func testCardEditorKeptThroughHalfFoldHeldTall() throws {
        let app = try launch(.cards)
        setHinge(.pi, app)
        XCUIDevice.shared.orientation = .landscapeLeft
        Thread.sleep(forTimeInterval: 1.5)
        openCardPage(app, from: .cards)
        tap(app.buttons["Edit"].firstMatch)
        let title = app.textFields["CardEditor_Title"]
        type(" typed", into: title)
        for angle in [CGFloat(2.0), .pi, 2.0] {
            XCUIDevice.shared.hinge?.angle = angle
            Thread.sleep(forTimeInterval: 1.5)
            expect(title, "\(card) typed")
        }
        tap(app.buttons["Cancel"].firstMatch)
        tap(app.buttons["Discard Changes"].firstMatch)
        XCTAssertTrue(app.buttons["Back"].firstMatch.waitForExistence(timeout: 10), "no half folded split")
        XCTAssertTrue(app.navigationBars[card].exists, "card page missing")
    }

    @MainActor
    func testPrayerEditorFromPrayers() throws { try checkPrayerEditor(from: .prayers) }

    @MainActor
    func testPrayerEditorFromCards() throws { try checkPrayerEditor(from: .cards) }

    @MainActor
    func testPrayerEditorFromHome() throws { try checkPrayerEditor(from: .home) }

    @MainActor
    func testPrayerEditorFromTags() throws { try checkPrayerEditor(from: .tags) }

    @MainActor
    func testNewPrayerFromPrayers() throws { try checkNewPrayer(from: .prayers) }

    @MainActor
    func testNewPrayerFromCards() throws { try checkNewPrayer(from: .cards) }

    @MainActor
    func testNewPrayerFromHome() throws { try checkNewPrayer(from: .home) }

    @MainActor
    func testNewPrayerFromTags() throws { try checkNewPrayer(from: .tags) }

    @MainActor
    func testCardEditorFromPrayers() throws { try checkCardEditor(from: .prayers) }

    @MainActor
    func testCardEditorFromCards() throws { try checkCardEditor(from: .cards) }

    @MainActor
    func testCardEditorFromHome() throws { try checkCardEditor(from: .home) }

    @MainActor
    func testCardEditorFromTags() throws { try checkCardEditor(from: .tags) }

    @MainActor
    func testCardPicker() throws {
        let app = try launch(.prayers)
        openPrayerPage(app, from: .prayers)
        tap(app.buttons["Edit Prayer"].firstMatch)
        tap(app.descendants(matching: .any)["PrayerEditor_Card"].firstMatch)
        let search = searchCards(app)
        type("Fold", into: search)
        let selected = app.buttons[card].firstMatch
        unfoldThenFold(app, typingInto: search, [" ", "C"]) { expectSelected(selected) }

        search.typeText("zzz")
        let noResults = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'No Results'")).firstMatch
        unfoldThenFold(app, typingInto: search) {
            XCTAssertTrue(noResults.waitForExistence(timeout: 10), "no results view missing")
        }
    }

    @MainActor
    func testChooseCards() throws {
        let app = try launch(.home)
        chooseScope(app, "Choose Cards…")
        tap(row(app, card))
        let selected = app.cells.containing(NSPredicate(format: "label BEGINSWITH %@", card)).firstMatch
        let start = app.buttons["PrayerTimeScope_Start"].firstMatch
        let search = searchCards(app)
        type("Fold", into: search)
        unfoldThenFold(app, typingInto: search, [" ", "C"]) {
            expectSelected(selected)
            XCTAssertEqual(start.label, "Start (1)")
        }
    }

    @MainActor
    func testByTags() throws {
        let app = try launch(.home)
        chooseScope(app, "By Tags…")
        let option = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", tag)).firstMatch
        tap(option)
        unfoldThenFold(app) { expectSelected(option) }
    }

    @MainActor
    func testByCollection() throws {
        let app = try launch(.home)
        chooseScope(app, "By Collection…")
        let option = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", collection)).firstMatch
        tap(option)
        unfoldThenFold(app) { expectSelected(option) }
    }
}
