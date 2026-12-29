import XCTest

final class PrayerTimeAutoTests: XCTestCase {
    private var fixtureCopy: URL?

    override func tearDown() {
        if let fixtureCopy { try? FileManager.default.removeItem(at: fixtureCopy) }
        super.tearDown()
    }

    private func launch() throws -> XCUIApplication {
        let copy = try copyFixtureDatabase()
        fixtureCopy = copy
        let app = XCUIApplication()
        app.launchEnvironment["PRAYER_DB_PATH"] = copy.path
        app.launchArguments = ["-prayerSession", "-prayerSessionAuto", "-ResetTips"]
        app.launch()
        let title = app.descendants(matching: .any)["PrayerSession_Title"].firstMatch
        XCTAssertTrue(title.waitForExistence(timeout: 20), "Session did not open")
        return app
    }

    func testPauseShowsResume() throws {
        let app = try launch()
        let button = app.buttons["PrayerSession_PauseResume"]
        XCTAssertTrue(button.waitForExistence(timeout: 5))
        XCTAssertEqual(button.label, "Pause")
        let menu = app.buttons["PrayerSession_AutoMenu"]
        XCTAssertEqual(menu.value as? String, "On")
        button.tap()
        XCTAssertEqual(button.label, "Resume")
        XCTAssertEqual(menu.value as? String, "On", "A paused auto-advance is still on")
    }

    func testIPadRotationUnchanged() throws {
        let app = try launch()
        XCUIDevice.shared.orientation = .landscapeLeft
        let frame = app.windows.firstMatch.frame
        XCTAssertGreaterThan(frame.width, frame.height)
        XCUIDevice.shared.orientation = .portrait
    }
}
