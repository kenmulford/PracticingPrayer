import SQLite3
import XCTest

final class PrayerSessionUITests: XCTestCase {
    private var fixtureCopy: URL?

    override func tearDown() {
        if let fixtureCopy { try? FileManager.default.removeItem(at: fixtureCopy) }
        super.tearDown()
    }

    private func launch(arguments: [String] = []) throws -> XCUIApplication {
        let source = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("contracts/db/long-upgraded.db")
        let copy = FileManager.default.temporaryDirectory
            .appendingPathComponent("PrayerSessionUITests-\(UUID().uuidString).db")
        try FileManager.default.copyItem(at: source, to: copy)
        fixtureCopy = copy
        // The session takes three prayers, so a second one on the first card leaves it two cards.
        run(
            "INSERT INTO PrayerRequest (PrayerCardId, Title, Details, CanNotify, PrayerFrequency, IsAnswered, AnsweredAt, "
                + "CreatedAt, UpdatedAt, NotifyHour, NotifyMinute, NotifyDayOfWeek, NotifyDayOfMonth, NotifyDate, IsImported) "
                + "SELECT PrayerCardId, 'Fixture Prayer 1b', Details, CanNotify, PrayerFrequency, 0, AnsweredAt, CreatedAt, "
                + "UpdatedAt, NotifyHour, NotifyMinute, NotifyDayOfWeek, NotifyDayOfMonth, NotifyDate, IsImported "
                + "FROM PrayerRequest WHERE Id = 5",
            at: copy.path)
        let app = XCUIApplication()
        app.launchEnvironment["PRAYER_DB_PATH"] = copy.path
        app.launchArguments = ["-prayerSession", "-ResetTips"] + arguments
        app.launch()
        XCTAssertTrue(app.staticTexts["PrayerSession_Title"].waitForExistence(timeout: 20), "Session did not open")
        return app
    }

    private func run(_ statement: String, at path: String) {
        var handle: OpaquePointer?
        XCTAssertEqual(sqlite3_open(path, &handle), SQLITE_OK)
        defer { sqlite3_close(handle) }
        XCTAssertEqual(sqlite3_exec(handle, statement, nil, nil, nil), SQLITE_OK, statement)
    }

    func testNextAndPreviousUpdateTitle() throws {
        let app = try launch()
        let title = app.staticTexts["PrayerSession_Title"]
        XCTAssertEqual(title.label, "Card 1 of 2")
        app.buttons["Next"].tap()
        XCTAssertEqual(title.label, "Card 2 of 2")
        app.buttons["Previous"].tap()
        XCTAssertEqual(title.label, "Card 1 of 2")
    }

    func testSwipeMovesToTheNextCardAndBack() throws {
        let app = try launch()
        let title = app.staticTexts["PrayerSession_Title"]
        let card = app.otherElements["PrayerSession_Card"]
        XCTAssertTrue(card.waitForExistence(timeout: 5))
        card.swipeLeft()
        XCTAssertEqual(title.label, "Card 2 of 2")
        card.swipeRight()
        XCTAssertEqual(title.label, "Card 1 of 2")
    }

    func testCircleMarksAndUnmarksOnTheSameCard() throws {
        let app = try launch()
        let title = app.staticTexts["PrayerSession_Title"]
        let active = app.buttons["Mark Answered, Fixture Prayer 1"]
        let answered = app.buttons["Answered, Fixture Prayer 1"]
        XCTAssertTrue(active.waitForExistence(timeout: 5))
        active.tap()
        XCTAssertTrue(answered.waitForExistence(timeout: 5))
        XCTAssertEqual(title.label, "Card 1 of 2")
        answered.tap()
        XCTAssertTrue(active.waitForExistence(timeout: 5))
        XCTAssertEqual(title.label, "Card 1 of 2")
    }

    func testCompletionDoneDismisses() throws {
        let app = try launch()
        let title = app.staticTexts["PrayerSession_Title"]
        let completion = app.staticTexts["You've prayed through all your cards"]
        // A card can take more than one face, so the number of taps depends on the screen.
        for _ in 0..<3 where !completion.exists { app.buttons["Next"].tap() }
        XCTAssertTrue(completion.waitForExistence(timeout: 5))
        XCTAssertFalse(title.exists, "Completion shows no count")
        XCTAssertFalse(app.buttons["Next"].exists, "Completion shows no bottom bar")
        XCTAssertTrue(app.buttons["Close"].exists)

        completion.swipeRight()
        XCTAssertTrue(title.waitForExistence(timeout: 5))
        XCTAssertEqual(title.label, "Card 2 of 2")
        app.buttons["Next"].tap()
        XCTAssertTrue(completion.waitForExistence(timeout: 5))
        app.buttons["Done"].tap()
        XCTAssertTrue(app.staticTexts["PrayerSession_Title"].waitForNonExistence(timeout: 5))
    }

    func testFailedRecordingKeepsTheCardUntilTryAgainOrContinue() throws {
        let app = try launch(arguments: ["-prayerSessionAuto"])
        let database = try XCTUnwrap(fixtureCopy).path
        let failWrites = "CREATE TRIGGER FailPrayed BEFORE INSERT ON PrayerInteraction "
            + "BEGIN SELECT RAISE(ABORT, 'write failed'); END"
        run(failWrites, at: database)
        let title = app.staticTexts["PrayerSession_Title"]
        let alert = app.alerts["Couldn't Record Prayer"]
        app.buttons["Next"].tap()
        XCTAssertTrue(alert.waitForExistence(timeout: 5))
        alert.buttons["Try Again"].tap()
        XCTAssertTrue(alert.waitForExistence(timeout: 5), "A second failure shows the alert again")
        XCTAssertEqual(title.label, "Card 1 of 2")

        run("DROP TRIGGER FailPrayed", at: database)
        alert.buttons["Try Again"].tap()
        XCTAssertTrue(alert.waitForNonExistence(timeout: 5))
        XCTAssertEqual(title.label, "Card 2 of 2")
        XCTAssertTrue(app.buttons["Resume"].exists, "A failure leaves auto-advance paused")

        run(failWrites, at: database)
        app.buttons["Next"].tap()
        XCTAssertTrue(alert.waitForExistence(timeout: 5))
        alert.buttons["Continue Without Recording"].tap()
        XCTAssertTrue(app.staticTexts["You've prayed through all your cards"].waitForExistence(timeout: 5))
    }

    func testCloseDismisses() throws {
        let app = try launch()
        app.buttons["Close"].tap()
        XCTAssertTrue(app.staticTexts["PrayerSession_Title"].waitForNonExistence(timeout: 5))
    }
}
