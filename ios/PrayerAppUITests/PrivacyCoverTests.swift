import XCTest

final class PrivacyCoverTests: XCTestCase {
    private var fixtureCopy: URL?

    override func tearDown() {
        if let fixtureCopy { try? FileManager.default.removeItem(at: fixtureCopy) }
        super.tearDown()
    }

    func testCoverAbsentWhileActive() throws {
        let copy = try copyFixtureDatabase()
        fixtureCopy = copy
        let app = XCUIApplication()
        app.launchEnvironment["PRAYER_DB_PATH"] = copy.path
        app.launch()
        XCTAssertTrue(app.tabBars.buttons["Home"].waitForExistence(timeout: 15)
            || app.buttons["Home"].firstMatch.waitForExistence(timeout: 15))
        XCTAssertFalse(app.otherElements["PrivacyCover_Root"].exists)
    }
}
