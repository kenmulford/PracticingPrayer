import XCTest

final class TagEditorTests: XCTestCase {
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

    private func insertTag(_ name: String, _ color: String) -> String {
        "INSERT INTO PrayerTag (Name, Color, CreatedAt, UpdatedAt, IsSystem) VALUES ('\(name)', '\(color)', 1, 1, 0)"
    }

    private func insertColor(_ hex: String) -> String {
        "INSERT INTO UserColor (HexValue, IsDefault, CreatedAt) VALUES ('\(hex)', 0, 1)"
    }

    private func launch(database: URL, arguments: [String] = []) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["PRAYER_DB_PATH"] = database.path
        app.launchArguments = ["-ResetTips", "-CollectionsBannerDismissed", "YES"] + arguments
        app.launch()
        let tab = app.tabBars.buttons["Tags"].exists ? app.tabBars.buttons["Tags"] : app.buttons["Tags"].firstMatch
        XCTAssertTrue(tab.waitForExistence(timeout: 20), "Tags tab missing")
        tab.tap()
        return app
    }

    private func row(_ app: XCUIApplication, _ name: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@", name)).firstMatch
    }

    private func clearAndTypeText(_ text: String, in field: XCUIElement) {
        field.tap()
        if let current = field.value as? String, !current.isEmpty {
            field.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: current.count))
        }
        field.typeText(text)
    }

    private func openNewTag(_ app: XCUIApplication) -> XCUIElement {
        let add = app.buttons["New Tag"].firstMatch
        XCTAssertTrue(add.waitForExistence(timeout: 10))
        add.tap()
        let field = app.textFields["TagEditor_Name"]
        XCTAssertTrue(field.waitForExistence(timeout: 5))
        return field
    }

    // MARK: - Tests

    func testNewTagCreatesRow() throws {
        let app = launch(database: try prepareDatabase())
        clearAndTypeText("Tag EditorTestsNew", in: openNewTag(app))
        app.buttons["TagEditor_Confirm"].firstMatch.tap()
        XCTAssertTrue(row(app, "Tag EditorTestsNew").waitForExistence(timeout: 10))
    }

    func testConfirmDisabledForBlankName() throws {
        let app = launch(database: try prepareDatabase())
        clearAndTypeText("   ", in: openNewTag(app))
        XCTAssertFalse(app.buttons["TagEditor_Confirm"].isEnabled)
    }

    func testSystemCloseAndSaveWithSelectedSwatch() throws {
        let app = launch(database: try prepareDatabase())
        let field = openNewTag(app)
        let close = app.buttons["TagEditor_Cancel"].firstMatch
        XCTAssertEqual(close.label, "Close")
        XCTAssertEqual(app.buttons["TagEditor_Confirm"].firstMatch.label, "Save")

        let red = app.buttons["TagEditor_Swatch_B84040"]
        XCTAssertTrue(red.isSelected)
        XCTAssertTrue(red.label.hasPrefix("Red"), red.label)
        XCTAssertGreaterThanOrEqual(red.frame.width, 44)
        XCTAssertGreaterThanOrEqual(red.frame.height, 44)

        close.tap()
        XCTAssertTrue(field.waitForNonExistence(timeout: 5), "An unchanged sheet closes at once")

        clearAndTypeText("Tag EditorTestsDiscard", in: openNewTag(app))
        app.buttons["TagEditor_Cancel"].firstMatch.tap()
        let discard = app.buttons["Discard Changes"].firstMatch
        XCTAssertTrue(discard.waitForExistence(timeout: 5))
        discard.tap()
        XCTAssertTrue(app.textFields["TagEditor_Name"].waitForNonExistence(timeout: 5))
    }

    func testLongPressDeletesOneCustomColor() throws {
        try deleteOneCustomColorByLongPress()
    }

    func testLongPressDeletesOneCustomColorAtTheLargestTextSize() throws {
        try deleteOneCustomColorByLongPress(arguments: [
            "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL",
        ])
    }

    private func deleteOneCustomColorByLongPress(arguments: [String] = []) throws {
        let database = try prepareDatabase(["#123456", "#00AA00", "#AA00AA"].map(insertColor))
        let app = launch(database: database, arguments: arguments)
        _ = openNewTag(app)
        let red = app.buttons["TagEditor_Swatch_B84040"].firstMatch
        let pressed = app.buttons["TagEditor_Swatch_00AA00"].firstMatch
        XCTAssertTrue(red.waitForExistence(timeout: 5))

        let framesBeforeBuiltIn = app.collectionViewFrames()
        red.press(forDuration: 1.0)
        XCTAssertNil(app.openedMenuCollectionView(excluding: framesBeforeBuiltIn, timeout: 2))
        XCTAssertFalse(app.buttons["Delete Color"].exists)

        // One column at the largest sizes puts the custom swatches below the fold.
        for _ in 0..<5 where !pressed.isHittable { app.swipeUp() }
        XCTAssertGreaterThanOrEqual(pressed.frame.width, 44)
        XCTAssertGreaterThanOrEqual(pressed.frame.height, 44)
        let framesBefore = app.collectionViewFrames()
        pressed.press(forDuration: 1.0)
        let menu = try XCTUnwrap(app.openedMenuCollectionView(excluding: framesBefore), "Swatch menu did not open")
        XCTAssertFalse(pressed.isSelected)
        menu.cells.firstMatch.tap()
        let confirm = app.popovers.buttons["Delete Color"].firstMatch
        XCTAssertTrue(confirm.waitForExistence(timeout: 5))
        confirm.tap()

        XCTAssertTrue(pressed.waitForNonExistence(timeout: 10))
        XCTAssertTrue(app.buttons["TagEditor_Swatch_123456"].exists)
        XCTAssertTrue(app.buttons["TagEditor_Swatch_AA00AA"].exists)
    }

    func testColorOutsideTheChoicesSelectsTheCustomWell() throws {
        let app = launch(database: try prepareDatabase([insertTag("Tag EditorTestsBlue", "#0000FF")]))
        let target = row(app, "Tag EditorTestsBlue")
        XCTAssertTrue(target.waitForExistence(timeout: 10))
        target.swipeLeft()
        app.buttons["Edit"].firstMatch.tap()
        let well = app.descendants(matching: .any).matching(identifier: "TagEditor_Custom").firstMatch
        XCTAssertTrue(well.waitForExistence(timeout: 5))
        XCTAssertEqual(well.label, "Custom")
        XCTAssertTrue(well.isSelected)
        let swatches = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH 'TagEditor_Swatch_'"))
        let selected = swatches.matching(NSPredicate(format: "selected == true"))
        XCTAssertEqual(selected.count, 0)

        // Longer than the editor's 600 ms pause before it saves a picked color.
        Thread.sleep(forTimeInterval: 1)
        XCTAssertEqual(swatches.count, 8)
        app.buttons["TagEditor_Cancel"].firstMatch.tap()
        XCTAssertTrue(well.waitForNonExistence(timeout: 5), "An unchanged sheet closes at once")

        target.swipeLeft()
        app.buttons["Edit"].firstMatch.tap()
        let red = app.buttons["TagEditor_Swatch_B84040"].firstMatch
        XCTAssertTrue(red.waitForExistence(timeout: 5))
        red.tap()
        XCTAssertTrue(red.isSelected)
        XCTAssertFalse(well.isSelected)
    }

    func testSwipeEditRenames() throws {
        let app = launch(database: try prepareDatabase([insertTag("Tag EditorTestsEdit", "#336699")]))
        let target = row(app, "Tag EditorTestsEdit")
        XCTAssertTrue(target.waitForExistence(timeout: 10))
        target.swipeLeft()
        app.buttons["Edit"].firstMatch.tap()
        let field = app.textFields["TagEditor_Name"]
        XCTAssertTrue(field.waitForExistence(timeout: 5))
        clearAndTypeText("Tag EditorTestsRenamed", in: field)
        app.buttons["TagEditor_Confirm"].firstMatch.tap()
        XCTAssertTrue(row(app, "Tag EditorTestsRenamed").waitForExistence(timeout: 10))
    }

    func testDeleteTagFromEditor() throws {
        let app = launch(database: try prepareDatabase([insertTag("Tag EditorTestsDelete", "#336699")]))
        let target = row(app, "Tag EditorTestsDelete")
        XCTAssertTrue(target.waitForExistence(timeout: 10))
        target.swipeLeft()
        app.buttons["Edit"].firstMatch.tap()
        let delete = app.buttons["TagEditor_DeleteTag"]
        XCTAssertTrue(delete.waitForExistence(timeout: 5))
        delete.tap()
        // The editor behind the popover has a button with the same label.
        let confirm = app.popovers.buttons["Delete Tag"].firstMatch
        XCTAssertTrue(confirm.waitForExistence(timeout: 5))
        confirm.tap()
        XCTAssertTrue(target.waitForNonExistence(timeout: 10))
    }
}
