import SQLite3
import XCTest

final class PrayerSessionUITests: XCTestCase {
    private var fixtureCopy: URL?

    override func tearDown() {
        if let fixtureCopy { try? FileManager.default.removeItem(at: fixtureCopy) }
        super.tearDown()
    }

    // The session takes three prayers, so a second one on the first card leaves it two cards, and a third leaves it
    // that one card.
    private func launch(
        arguments: [String] = [], addingToFirstCard titles: [String] = ["Fixture Prayer 1b"]
    ) throws -> XCUIApplication {
        let copy = try copyFixtureDatabase()
        fixtureCopy = copy
        runSQL(
            titles.map { title in
                "INSERT INTO PrayerRequest (PrayerCardId, Title, Details, CanNotify, PrayerFrequency, IsAnswered, "
                    + "AnsweredAt, CreatedAt, UpdatedAt, NotifyHour, NotifyMinute, NotifyDayOfWeek, NotifyDayOfMonth, "
                    + "NotifyDate, IsImported) "
                    + "SELECT PrayerCardId, '\(title)', Details, CanNotify, PrayerFrequency, 0, AnsweredAt, CreatedAt, "
                    + "UpdatedAt, NotifyHour, NotifyMinute, NotifyDayOfWeek, NotifyDayOfMonth, NotifyDate, IsImported "
                    + "FROM PrayerRequest WHERE Id = 5"
            },
            at: copy.path)
        let app = XCUIApplication()
        app.launchEnvironment["PRAYER_DB_PATH"] = copy.path
        app.launchArguments = ["-prayerSession", "-ResetTips"] + arguments
        app.launch()
        XCTAssertTrue(sessionTitle(app).waitForExistence(timeout: 20), "Session did not open")
        return app
    }

    /// The collection name, a button or plain text by how many cards the session has.
    private func sessionTitle(_ app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any)["PrayerSession_Title"].firstMatch
    }

    private func shownName(_ name: String, _ app: XCUIApplication) -> XCUIElement {
        app.otherElements["PrayerSession_Card"].staticTexts[name]
    }

    private func assertShows(
        _ name: String, _ app: XCUIApplication, _ state: String = "", file: StaticString = #filePath,
        line: UInt = #line
    ) {
        XCTAssertTrue(
            shownName(name, app).waitForExistence(timeout: 5), "\(state): \(name) is not on screen", file: file,
            line: line)
    }

    func testNextAndPreviousChangeTheCard() throws {
        let app = try launch()
        assertShows("Fixture Card 1", app)
        app.buttons["Next"].tap()
        assertShows("Fixture Card 2", app)
        app.buttons["Previous"].tap()
        assertShows("Fixture Card 1", app)
    }

    func testSwipeMovesToTheNextCardAndBack() throws {
        // Held upright, card 1's two prayers share a face. A phone held wide has room for one.
        let app = try launch(arguments: ["-PrayerTimeLandscape", "NO"])
        let card = app.otherElements["PrayerSession_Card"]
        XCTAssertTrue(card.waitForExistence(timeout: 5))
        // The card beside the one on screen is drawn too, and its name may not be read. Home, behind the
        // session, lists both names equally often, so the card on screen is the one name extra.
        func extra(_ name: String, over other: String) -> Int {
            app.staticTexts.matching(identifier: name).count - app.staticTexts.matching(identifier: other).count
        }
        XCTAssertEqual(extra("Fixture Card 1", over: "Fixture Card 2"), 1)
        card.swipeLeft()
        assertShows("Fixture Card 2", app)
        XCTAssertEqual(extra("Fixture Card 2", over: "Fixture Card 1"), 1)
        card.swipeRight()
        assertShows("Fixture Card 1", app)
        XCTAssertEqual(extra("Fixture Card 1", over: "Fixture Card 2"), 1)
    }

    func testMoreMenuMarksAnsweredAndActiveOnTheSameCard() throws {
        let app = try launch()
        let more = app.buttons["More, Fixture Prayer 1"]
        let answered = app.otherElements["PrayerSession_Card"].staticTexts["Answered"]
        XCTAssertTrue(more.waitForExistence(timeout: 5))
        XCTAssertFalse(answered.exists)
        more.tap()
        app.buttons["Mark Answered"].tap()
        XCTAssertTrue(answered.waitForExistence(timeout: 5))
        assertShows("Fixture Card 1", app)
        more.tap()
        app.buttons["Mark Active"].tap()
        XCTAssertTrue(answered.waitForNonExistence(timeout: 5))
        assertShows("Fixture Card 1", app)
    }

    private let cardOfThree = ["Fixture Prayer 1", "Fixture Prayer 1b", "Fixture Prayer 1c"]

    /// Held upright, so the three prayers share a face.
    private func launchCardOfThree() throws -> XCUIApplication {
        let app = try launch(
            arguments: ["-PrayerTimeLandscape", "NO"], addingToFirstCard: Array(cardOfThree.dropFirst()))
        for title in cardOfThree {
            XCTAssertTrue(app.switches["I Prayed, \(title)"].waitForExistence(timeout: 5), title)
        }
        return app
    }

    /// How many times each prayer of the card of three has been recorded.
    private func recordedCounts() throws -> [Int] {
        var handle: OpaquePointer?
        XCTAssertEqual(sqlite3_open(try XCTUnwrap(fixtureCopy).path, &handle), SQLITE_OK)
        defer { sqlite3_close(handle) }
        return cardOfThree.map { title in
            let query = "SELECT COUNT(*) FROM PrayerInteraction "
                + "WHERE PrayerId = (SELECT Id FROM PrayerRequest WHERE Title = '\(title)')"
            var statement: OpaquePointer?
            XCTAssertEqual(sqlite3_prepare_v2(handle, query, -1, &statement, nil), SQLITE_OK)
            defer { sqlite3_finalize(statement) }
            XCTAssertEqual(sqlite3_step(statement), SQLITE_ROW)
            return Int(sqlite3_column_int(statement, 0))
        }
    }

    func testNextRecordsOnlyTheCheckedPrayer() throws {
        let app = try launchCardOfThree()
        let before = try recordedCounts()
        let checkbox = app.switches["I Prayed, Fixture Prayer 1b"]
        let line = app.otherElements["PrayerSession_Card"].staticTexts["Only checked prayers will count as prayed."]
        XCTAssertFalse(line.exists)
        checkbox.tap()
        XCTAssertEqual(checkbox.value as? String, "1")
        XCTAssertTrue(line.waitForExistence(timeout: 5))
        XCTAssertEqual(try recordedCounts(), before, "a check records nothing")

        app.buttons["Next"].tap()
        XCTAssertTrue(app.staticTexts["You've prayed through all your cards"].waitForExistence(timeout: 5))
        XCTAssertEqual(try recordedCounts(), [before[0], before[1] + 1, before[2]])
    }

    func testNextWithNothingCheckedRecordsEveryPrayer() throws {
        let app = try launchCardOfThree()
        let before = try recordedCounts()
        app.buttons["Next"].tap()
        XCTAssertTrue(app.staticTexts["You've prayed through all your cards"].waitForExistence(timeout: 5))
        XCTAssertEqual(try recordedCounts(), before.map { $0 + 1 })
    }

    func testCompletionDoneDismisses() throws {
        let app = try launch()
        let title = sessionTitle(app)
        let completion = app.staticTexts["You've prayed through all your cards"]
        // A card can take more than one face, so the number of taps depends on the screen.
        for _ in 0..<3 where !completion.exists { app.buttons["Next"].tap() }
        XCTAssertTrue(completion.waitForExistence(timeout: 5))
        XCTAssertFalse(title.exists, "Completion shows no collection name")
        XCTAssertFalse(app.buttons["Next"].exists, "Completion shows no bottom bar")
        XCTAssertTrue(app.buttons["Close"].exists)

        completion.swipeRight()
        XCTAssertTrue(title.waitForExistence(timeout: 5))
        assertShows("Fixture Card 2", app)
        app.buttons["Next"].tap()
        XCTAssertTrue(completion.waitForExistence(timeout: 5))
        app.buttons["Done"].tap()
        XCTAssertTrue(title.waitForNonExistence(timeout: 5))
    }

    func testFailedRecordingKeepsTheCardUntilTryAgainOrContinue() throws {
        // Upright, so the first Next leaves card 1 and records it.
        let app = try launch(arguments: ["-prayerSessionAuto", "-PrayerTimeLandscape", "NO"])
        let database = try XCTUnwrap(fixtureCopy).path
        let failWrites = "CREATE TRIGGER FailPrayed BEFORE INSERT ON PrayerInteraction "
            + "BEGIN SELECT RAISE(ABORT, 'write failed'); END"
        runSQL([failWrites], at: database)
        let alert = app.alerts["Couldn't Record Prayer"]
        app.buttons["Next"].tap()
        XCTAssertTrue(alert.waitForExistence(timeout: 5))
        alert.buttons["Try Again"].tap()
        XCTAssertTrue(alert.waitForExistence(timeout: 5), "A second failure shows the alert again")

        runSQL(["DROP TRIGGER FailPrayed"], at: database)
        alert.buttons["Try Again"].tap()
        XCTAssertTrue(alert.waitForNonExistence(timeout: 5))
        assertShows("Fixture Card 2", app)
        XCTAssertTrue(app.buttons["Resume"].exists, "A failure leaves auto-advance paused")

        runSQL([failWrites], at: database)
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
        let title = sessionTitle(app)
        let next = app.buttons["Next"]
        for _ in 0..<2 where !shownName("Fixture Card 2", app).exists { next.tap() }
        assertShows("Fixture Card 2", app)
        let more = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'More, '")).firstMatch
        XCTAssertTrue(more.waitForExistence(timeout: 5))
        let checkbox = app.switches[more.label.replacingOccurrences(of: "More, ", with: "I Prayed, ")]
        checkbox.tap()
        more.tap()
        app.buttons["Mark Answered"].tap()

        let pauseResume = app.buttons["PrayerSession_PauseResume"]
        let card = app.otherElements["PrayerSession_Card"]
        let marked = card.staticTexts["Answered"]
        func expectKept(_ state: String, _ button: String = "Pause") {
            XCTAssertTrue(marked.waitForExistence(timeout: 10), "\(state): the mark")
            XCTAssertEqual(checkbox.value as? String, "1", "\(state): the checkbox")
            assertShows("Fixture Card 2", app, state)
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
        // The card ends at the fold's gap. The fold's middle is on a pixel, which the window's middle can be half
        // of one short of.
        XCTAssertLessThanOrEqual(card.frame.maxX, middle - 20 + 1 / 3, "the card crosses the fold")
        XCTAssertGreaterThanOrEqual(card.frame.minX, 0, "the card runs off the leading edge")
        XCTAssertLessThanOrEqual(title.frame.maxX, middle - 20, "the collection name crosses the fold")

        settle { XCUIDevice.shared.orientation = .landscapeLeft }
        expectKept("half folded, held tall")
        let across = app.windows.firstMatch.frame.midY
        let previous = app.buttons["Previous"]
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

    @MainActor
    func testSessionOpensWideOnAPhoneHeldUpright() throws {
        let app = try openFromHome()
        expectWide(true, app, "as opened")
        // The phone never moved, so nothing may take it back to portrait.
        Thread.sleep(forTimeInterval: 3)
        expectWide(true, app, "3 seconds on")
        leaveAndReturn(app)
        expectWide(true, app, "back, having left it wide")
        XCUIDevice.shared.orientation = .landscapeLeft
        expectWide(true, app, "held wide")
        XCUIDevice.shared.orientation = .portrait
        expectWide(false, app, "turned upright")
        leaveAndReturn(app)
        expectWide(false, app, "back, having left it upright")
        app.buttons["Close"].tap()
        XCTAssertTrue(sessionTitle(app).waitForNonExistence(timeout: 5))
        expectWide(false, app, "closed")

        // Closed while still wide, with the phone upright.
        startSession(app)
        expectWide(true, app, "opened again")
        app.buttons["Close"].tap()
        expectWide(false, app, "closed while wide")
    }

    @MainActor
    func testSessionStaysUprightWithLandscapeModeOff() throws {
        let app = try openFromHome(arguments: ["-PrayerTimeLandscape", "NO"])
        Thread.sleep(forTimeInterval: 3)
        expectWide(false, app, "as opened")
        XCUIDevice.shared.orientation = .landscapeLeft
        Thread.sleep(forTimeInterval: 2)
        expectWide(false, app, "held wide")
        XCUIDevice.shared.orientation = .portrait
    }

    /// Starts from Home's button, as a person does, on a phone or a closed Duo held upright.
    @MainActor
    private func openFromHome(arguments: [String] = []) throws -> XCUIApplication {
        try XCTSkipIf(UIDevice.current.userInterfaceIdiom == .pad, "Needs a phone")
        XCUIDevice.shared.hinge?.angle = 0
        XCUIDevice.shared.orientation = .portrait
        let copy = try copyFixtureDatabase()
        fixtureCopy = copy
        let app = XCUIApplication()
        app.launchEnvironment["PRAYER_DB_PATH"] = copy.path
        app.launchArguments = ["-ResetTips", "-CollectionsBannerDismissed", "YES"] + arguments
        app.launch()
        startSession(app)
        return app
    }

    @MainActor
    private func startSession(_ app: XCUIApplication) {
        let prayerTime = app.buttons["Home_PrayerTimeButton"].firstMatch
        XCTAssertTrue(prayerTime.waitForExistence(timeout: 20), "Prayer Time button missing")
        prayerTime.tap()
        let all = app.buttons["All Prayers"].firstMatch
        XCTAssertTrue(all.waitForExistence(timeout: 10), "All Prayers missing")
        all.tap()
        XCTAssertTrue(sessionTitle(app).waitForExistence(timeout: 10), "Session did not open")
    }

    @MainActor
    private func leaveAndReturn(_ app: XCUIApplication) {
        XCUIDevice.shared.press(.home)
        XCTAssertTrue(app.wait(for: .runningBackground, timeout: 10) || app.state == .runningBackgroundSuspended)
        app.activate()
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 10))
        // A turn on the way back comes after the app is in front, and `expectWide` would pass before it.
        Thread.sleep(forTimeInterval: 3)
    }

    @MainActor
    private func expectWide(
        _ wide: Bool, _ app: XCUIApplication, _ state: String, file: StaticString = #filePath, line: UInt = #line
    ) {
        let window = app.windows.firstMatch
        let isExpected = NSPredicate { _, _ in (window.frame.width > window.frame.height) == wide }
        let result = XCTWaiter.wait(for: [XCTNSPredicateExpectation(predicate: isExpected, object: nil)], timeout: 10)
        XCTAssertEqual(result, .completed, "\(state): \(window.frame.size)", file: file, line: line)
    }

    func testCloseDismisses() throws {
        let app = try launch()
        app.buttons["Close"].tap()
        XCTAssertTrue(sessionTitle(app).waitForNonExistence(timeout: 5))
    }
}
