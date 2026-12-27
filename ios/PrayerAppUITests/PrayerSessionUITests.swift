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
        // The card beside the one on screen is drawn too, and its name may not be read. Home, behind the
        // session, lists both names equally often, so the card on screen is the one name extra.
        func extra(_ name: String, over other: String) -> Int {
            app.staticTexts.matching(identifier: name).count - app.staticTexts.matching(identifier: other).count
        }
        XCTAssertEqual(extra("Fixture Card 1", over: "Fixture Card 2"), 1)
        card.swipeLeft()
        XCTAssertEqual(title.label, "Card 2 of 2")
        XCTAssertEqual(extra("Fixture Card 2", over: "Fixture Card 1"), 1)
        card.swipeRight()
        XCTAssertEqual(title.label, "Card 1 of 2")
        XCTAssertEqual(extra("Fixture Card 1", over: "Fixture Card 2"), 1)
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

    /// Runs where there is a hinge, on `Dev Duo`.
    @MainActor
    func testFoldingKeepsTheCardTheMarkAndAutoAdvance() throws {
        let hinge = XCUIDevice.shared.hinge
        try XCTSkipIf(hinge == nil, "Needs a device with a hinge")
        XCUIDevice.shared.orientation = .portrait
        hinge?.angle = 0
        defer {
            XCUIDevice.shared.orientation = .portrait
            XCUIDevice.shared.hinge?.angle = 0
        }
        // Two minutes, so no countdown ends between the moves.
        let app = try launch(arguments: ["-prayerSessionAuto", "-AutoModeIntervalSeconds", "120"])
        let title = app.staticTexts["PrayerSession_Title"]
        let next = app.buttons["Next"]
        for _ in 0..<2 where title.label != "Card 2 of 2" { next.tap() }
        XCTAssertEqual(title.label, "Card 2 of 2")
        let circle = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Mark Answered, '")).firstMatch
        XCTAssertTrue(circle.waitForExistence(timeout: 5))
        let marked = app.buttons[circle.label.replacingOccurrences(of: "Mark Answered, ", with: "Answered, ")]
        circle.tap()

        let pauseResume = app.buttons["PrayerSession_PauseResume"]
        let card = app.otherElements["PrayerSession_Card"]
        func expectKept(_ state: String, _ button: String = "Pause") {
            XCTAssertTrue(marked.waitForExistence(timeout: 10), "\(state): the mark")
            XCTAssertEqual(title.label, "Card 2 of 2", state)
            XCTAssertEqual(pauseResume.label, button, state)
        }
        // Flat and half folded share one window size, and so can't be told apart by it.
        func settle(_ change: () -> Void) {
            change()
            Thread.sleep(forTimeInterval: 1.5)
        }
        expectKept("closed, held tall")
        settle { XCUIDevice.shared.orientation = .landscapeLeft }
        expectKept("closed, held wide")
        settle { XCUIDevice.shared.orientation = .portrait }

        app.setHinge(.pi)
        expectKept("open, held wide")
        settle { XCUIDevice.shared.hinge?.angle = 2.0 }
        expectKept("half folded, held wide")
        let middle = app.windows.firstMatch.frame.midX
        XCTAssertLessThanOrEqual(card.frame.maxX, middle - 20, "the card crosses the fold")
        XCTAssertLessThanOrEqual(title.frame.maxX, middle - 20, "the count crosses the fold")

        settle { XCUIDevice.shared.orientation = .landscapeLeft }
        expectKept("half folded, held tall")
        let across = app.windows.firstMatch.frame.midY
        let previous = app.buttons["Previous"]
        // The fold's middle is on a pixel, which the window's middle here is half of one short of.
        XCTAssertLessThanOrEqual(card.frame.maxY, across - 20 + 1 / 3, "the card crosses the fold")
        XCTAssertGreaterThanOrEqual(previous.frame.minY, across + 20, "Previous is not below the fold")
        XCTAssertGreaterThanOrEqual(next.frame.minY, across + 20, "Next is not below the fold")
        XCTAssertGreaterThan(pauseResume.frame.minX, previous.frame.maxX)
        XCTAssertLessThan(pauseResume.frame.maxX, next.frame.minX)

        settle { XCUIDevice.shared.hinge?.angle = .pi }
        expectKept("open, held tall")
        pauseResume.tap()
        settle { XCUIDevice.shared.orientation = .portrait }
        app.setHinge(0)
        expectKept("closed again, paused", "Resume")
    }

    func testCloseDismisses() throws {
        let app = try launch()
        app.buttons["Close"].tap()
        XCTAssertTrue(app.staticTexts["PrayerSession_Title"].waitForNonExistence(timeout: 5))
    }
}
