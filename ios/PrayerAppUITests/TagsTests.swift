import XCTest

final class TagsTests: XCTestCase {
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

    private func tagRequest(_ tag: String, _ request: String) -> String {
        "INSERT INTO PrayerCardTag (PrayerCardId, PrayerTagId, CreatedAt, PrayerRequestId) "
            + "SELECT PrayerCardId, (SELECT Id FROM PrayerTag WHERE Name = '\(tag)'), 1, Id "
            + "FROM PrayerRequest WHERE Title = '\(request)'"
    }

    private func launch(database: URL) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment["PRAYER_DB_PATH"] = database.path
        app.launchArguments = ["-ResetTips", "-CollectionsBannerDismissed", "YES"]
        app.launch()
        let tab = app.tabBars.buttons["Tags"].exists ? app.tabBars.buttons["Tags"] : app.buttons["Tags"].firstMatch
        XCTAssertTrue(tab.waitForExistence(timeout: 20), "Tags tab missing")
        tab.tap()
        return app
    }

    private func row(_ app: XCUIApplication, _ name: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@", name)).firstMatch
    }

    // A list's row only, which a large title with the same name is not.
    private func cell(_ app: XCUIApplication, _ name: String) -> XCUIElement {
        app.cells.containing(NSPredicate(format: "label BEGINSWITH %@", name)).firstMatch
    }

    // MARK: - Tests

    func testRowOpensTagPrayers() throws {
        let database = try prepareDatabase([
            insertTag("Tag TagsTestsOpen", "#336699"),
            tagRequest("Tag TagsTestsOpen", "Sample Prayer Entry 1"),
        ])
        let app = launch(database: database)
        let open = row(app, "Tag TagsTestsOpen")
        XCTAssertTrue(open.waitForExistence(timeout: 10))
        let spoken = app.descendants(matching: .any)
            .matching(NSPredicate(format: "label BEGINSWITH 'Tag TagsTestsOpen' AND label ENDSWITH '1 prayer'"))
            .firstMatch
        XCTAssertTrue(spoken.exists, "row does not say \"1 prayer\"")
        open.tap()
        XCTAssertTrue(app.descendants(matching: .any)["TagPrayers_Root"].waitForExistence(timeout: 10))
    }

    func testChosenTagShowsItsPrayersBesideTheList() throws {
        let database = try prepareDatabase([
            insertTag("Tag TagsTestsBeside", "#336699"),
            tagRequest("Tag TagsTestsBeside", "Sample Prayer Entry 1"),
        ])
        let app = launch(database: database)
        let open = cell(app, "Tag TagsTestsBeside")
        XCTAssertTrue(open.waitForExistence(timeout: 10))
        try XCTSkipIf(app.windows.firstMatch.frame.width < 800, "Needs room for two columns, as on Test iPad")
        XCTAssertTrue(app.staticTexts["Select a Tag"].exists)

        open.tap()

        let prayer = row(app, "Sample Prayer Entry 1")
        XCTAssertTrue(prayer.waitForExistence(timeout: 10))
        XCTAssertTrue(open.isHittable, "The tags must stay on screen")
        XCTAssertLessThanOrEqual(open.frame.maxX, prayer.frame.minX)

        prayer.tap()
        XCTAssertTrue(app.buttons["Edit Prayer"].firstMatch.waitForExistence(timeout: 10))
        XCTAssertTrue(open.isHittable, "The tags must stay beside the prayer")
    }

    @MainActor
    func testHalfFoldingHeldWideKeepsTheLargeTitleAndTheFirstRow() throws {
        try XCTSkipIf(XCUIDevice.shared.hinge == nil, "Needs a device with a hinge")
        addTeardownBlock { @MainActor in
            XCUIDevice.shared.hinge?.angle = 0
            XCUIDevice.shared.orientation = .portrait
        }
        XCUIDevice.shared.orientation = .portrait
        XCUIDevice.shared.hinge?.angle = .pi
        let app = launch(database: try prepareDatabase())
        // No tag is chosen, so the only cells are the tags list's.
        let row = app.cells.firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 20))
        let heading = app.navigationBars.staticTexts["Tags"].firstMatch
        XCTAssertTrue(heading.waitForExistence(timeout: 10))
        let flatHeading = heading.frame
        let flatRow = row.frame
        // An inline title is about 20 pt tall.
        XCTAssertGreaterThan(flatHeading.height, 30, "the title is not large flat")

        // Flat and half folded share one window size, so `setHinge` can't move between them.
        for angle in [2.0, CGFloat.pi] {
            XCUIDevice.shared.hinge?.angle = angle
            Thread.sleep(forTimeInterval: 1.5)
            XCTAssertEqual(heading.frame.height, flatHeading.height, accuracy: 1, "the title changed at \(angle)")
            XCTAssertEqual(heading.frame.minY, flatHeading.minY, accuracy: 1, "the title moved at \(angle)")
            XCTAssertEqual(row.frame.minY, flatRow.minY, accuracy: 1, "the first row moved at \(angle)")
            XCTAssertEqual(row.frame.maxX, flatRow.maxX, accuracy: 1, "the column edge moved at \(angle)")
        }
    }

    /// Opens the tag's page on a closed Duo, after the app has run unfolded once.
    @MainActor
    private func launchClosedWithPageOpen(
        of name: String, prayers: [String], setup: [String] = []
    ) throws -> XCUIApplication {
        try XCTSkipIf(XCUIDevice.shared.hinge == nil, "Needs a device with a hinge")
        addTeardownBlock { @MainActor in
            XCUIDevice.shared.hinge?.angle = 0
            XCUIDevice.shared.orientation = .portrait
        }
        XCUIDevice.shared.orientation = .portrait
        let database = try prepareDatabase(
            setup + [insertTag(name, "#336699")] + prayers.map { tagRequest(name, $0) })
        // Only an app that has run unfolded before unfolds with its list over the page.
        XCUIDevice.shared.hinge?.angle = .pi
        let earlier = launch(database: database)
        XCTAssertTrue(row(earlier, name).waitForExistence(timeout: 20))
        earlier.terminate()
        XCUIDevice.shared.hinge?.angle = 0
        let app = launch(database: database)
        let tag = cell(app, name)
        XCTAssertTrue(tag.waitForExistence(timeout: 20))
        tag.tap()
        XCTAssertTrue(cell(app, prayers[0]).waitForExistence(timeout: 10), "tag page missing")
        return app
    }

    @MainActor
    func testUnfoldingWithATagOpenShowsItsPageBesideTheList() throws {
        let name = "Tag TagsTestsUnfold"
        let app = try launchClosedWithPageOpen(of: name, prayers: ["Sample Prayer Entry 1"])
        let tag = cell(app, name)
        let prayer = cell(app, "Sample Prayer Entry 1")

        app.setHinge(.pi)
        let middle = app.windows.firstMatch.frame.midX
        XCTAssertTrue(tag.waitForExistence(timeout: 10), "the tags are gone")
        XCTAssertLessThanOrEqual(tag.frame.maxX, middle, "the tags cross the fold")
        XCTAssertTrue(prayer.waitForExistence(timeout: 10) && prayer.isHittable, "the tags cover the tag's page")
        XCTAssertGreaterThanOrEqual(prayer.frame.minX, middle, "the tag's page crosses the fold")
    }

    @MainActor
    func testUnfoldingHalfwayWithATagOpenLeavesEveryRowAndTabReachable() throws {
        // Titles long enough to wrap beside the fold.
        let prayers = [
            "Grandpa and his long recovery", "Mom and her recovery from knee surgery",
            "Healing after the second knee surgery",
        ]
        let renames = prayers.enumerated().map {
            "UPDATE PrayerRequest SET Title = '\($1)' WHERE Title = 'Sample Prayer Entry \($0 + 1)'"
        }
        let app = try launchClosedWithPageOpen(of: "Health", prayers: prayers, setup: renames)

        continueAfterFailure = false
        // The unfold did not break the page every time, so it is run from closed several times.
        for attempt in 1...3 {
            app.setHinge(.pi)
            Thread.sleep(forTimeInterval: 1.5)
            XCUIDevice.shared.hinge?.angle = 2.0
            Thread.sleep(forTimeInterval: 1.5)
            app.setHinge(0)
            // Long enough for the app to read the closed window.
            Thread.sleep(forTimeInterval: 1.5)
            app.setHinge(2.0)
            // Longer than the wait for the window to settle after an unfold.
            Thread.sleep(forTimeInterval: 2)
            for prayer in prayers {
                XCTAssertTrue(cell(app, prayer).isHittable, "\(prayer) is covered, unfold \(attempt)")
            }
            for name in ["Home", "Cards", "Prayers", "Tags", "Settings"] {
                let tab = app.tabBars.buttons[name].exists ? app.tabBars.buttons[name] : app.buttons[name].firstMatch
                XCTAssertTrue(tab.isHittable, "the \(name) tab is gone, unfold \(attempt)")
            }
            app.setHinge(0)
            Thread.sleep(forTimeInterval: 1.5)
        }
    }

    func testDeleteConfirmsAndCancelKeeps() throws {
        let database = try prepareDatabase([insertTag("Tag TagsTestsDelete", "#336699")])
        let app = launch(database: database)
        let target = row(app, "Tag TagsTestsDelete")
        XCTAssertTrue(target.waitForExistence(timeout: 10))

        target.swipeLeft()
        app.buttons["Delete"].firstMatch.tap()
        app.otherElements["PopoverDismissRegion"].firstMatch.tap()
        XCTAssertTrue(target.waitForExistence(timeout: 5), "Row must stay after cancelling")

        target.swipeLeft()
        app.buttons["Delete"].firstMatch.tap()
        let confirm = app.buttons["Delete Tag"].firstMatch
        XCTAssertTrue(confirm.waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["It will be removed from all prayers."].exists)
        confirm.tap()
        XCTAssertTrue(target.waitForNonExistence(timeout: 10))
    }

    func testSystemTagSwipeHasNoDelete() throws {
        let database = try prepareDatabase()
        let app = launch(database: database)
        let system = row(app, "Recently Notified")
        XCTAssertTrue(system.waitForExistence(timeout: 10))
        system.swipeLeft()
        XCTAssertTrue(app.buttons["Edit"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["Delete"].firstMatch.exists)
    }

    func testNewTagOpensSheet() throws {
        let database = try prepareDatabase()
        let app = launch(database: database)
        let add = app.buttons["New Tag"].firstMatch
        XCTAssertTrue(add.waitForExistence(timeout: 10))
        add.tap()
        XCTAssertTrue(app.navigationBars["New Tag"].waitForExistence(timeout: 5))
    }
}
