import XCTest

final class PrayerReminderUITests: XCTestCase {
    private var fixtureCopy: URL?

    override func tearDown() {
        if let fixtureCopy { try? FileManager.default.removeItem(at: fixtureCopy) }
        super.tearDown()
    }

    private func prepareDatabase(_ statements: [String]) throws -> URL {
        let copy = try copyFixtureDatabase(statements)
        fixtureCopy = copy
        return copy
    }

    private func insertCard(_ title: String) -> String {
        "INSERT INTO PrayerCard (Title, CanNotify, PrayerFrequency, IsAnswered, IsFavorite, CreatedAt, UpdatedAt, "
            + "IsSystem, IsImported, ProtectionMode, BoxId, PreArchiveBoxId, SystemKey) "
            + "SELECT '\(title)', CanNotify, PrayerFrequency, IsAnswered, 0, CreatedAt, UpdatedAt, "
            + "IsSystem, IsImported, 0, NULL, PreArchiveBoxId, SystemKey FROM PrayerCard WHERE Id = 2"
    }

    private func insertRequest(for card: String, _ title: String) -> String {
        "INSERT INTO PrayerRequest (PrayerCardId, Title, Details, CanNotify, PrayerFrequency, IsAnswered, AnsweredAt, "
            + "CreatedAt, UpdatedAt, NotifyHour, NotifyMinute, NotifyDayOfWeek, NotifyDayOfMonth, NotifyDate, IsImported) "
            + "SELECT (SELECT Id FROM PrayerCard WHERE Title = '\(card)'), '\(title)', Details, 0, PrayerFrequency, "
            + "0, NULL, CreatedAt, UpdatedAt, 9, 0, -1, -1, NULL, 0 FROM PrayerRequest WHERE Id = 5"
    }

    private func row(_ app: XCUIApplication, _ title: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@", title)).firstMatch
    }

    @MainActor
    private func flip(_ toggle: XCUIElement) {
        let knob = toggle.switches.firstMatch
        (knob.exists ? knob : toggle).tap()
    }

    @MainActor
    private func waitForValue(_ value: String, of element: XCUIElement) {
        let reads = expectation(for: NSPredicate(format: "value == %@", value), evaluatedWith: element)
        wait(for: [reads], timeout: 10)
    }

    /// A Daily reminder a few minutes out on the only prayer that notifies, so a tap offers that prayer alone. The
    /// Remind Me switch asks for permission, because the launch prompt is off under `PRAYER_DB_PATH`.
    @MainActor
    private func scheduleReminder(_ test: String) throws -> (app: XCUIApplication, title: String, fire: Date) {
        let title = "Reminder Prayer \(test)"
        // The start of a minute 90 to 150 seconds out, which leaves time to grant permission and save.
        let calendar = Calendar.current
        let fire = try XCTUnwrap(calendar.dateInterval(of: .minute, for: Date.now.addingTimeInterval(150))).start
        let time = calendar.dateComponents([.hour, .minute], from: fire)
        let database = try prepareDatabase([
            "UPDATE PrayerRequest SET CanNotify = 0",
            insertCard("Card \(test)"), insertRequest(for: "Card \(test)", title),
            "UPDATE PrayerRequest SET CanNotify = 1, PrayerFrequency = 1, NotifyHour = \(time.hour ?? 0), "
                + "NotifyMinute = \(time.minute ?? 0) WHERE Title = '\(title)'",
        ])
        let app = XCUIApplication()
        app.launchEnvironment["PRAYER_DB_PATH"] = database.path
        app.launchArguments = ["-ResetTips", "-CollectionsBannerDismissed", "YES", "-AllowNotifications", "YES"]
        app.launch()
        app.openTab("Prayers")
        let element = row(app, title)
        XCTAssertTrue(element.waitForExistence(timeout: 20), "prayer row missing")
        element.tap()
        let edit = app.buttons["Edit Prayer"].firstMatch
        XCTAssertTrue(edit.waitForExistence(timeout: 10), "Edit missing")
        edit.tap()

        let toggle = app.switches["PrayerEditor_RemindMe"].firstMatch
        XCTAssertTrue(toggle.waitForExistence(timeout: 10), "Remind Me missing")
        flip(toggle)
        waitForValue("0", of: toggle)
        flip(toggle)
        let allow = XCUIApplication(bundleIdentifier: "com.apple.springboard").buttons["Allow"]
        if allow.waitForExistence(timeout: 5) { allow.tap() }
        waitForValue("1", of: toggle)
        app.buttons["PrayerEditor_Confirm"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["PrayerDetail_Reminder"].firstMatch.waitForExistence(timeout: 10), "not saved")
        return (app, title, fire)
    }

    @MainActor
    private func tapBanner(showing title: String, due fire: Date) {
        let banner = XCUIApplication(bundleIdentifier: "com.apple.springboard").descendants(matching: .any)
            .matching(NSPredicate(format: "label CONTAINS %@", title)).firstMatch
        XCTAssertTrue(banner.waitForExistence(timeout: max(fire.timeIntervalSinceNow, 0) + 30), "banner missing")
        banner.tap()
    }

    @MainActor
    func testBannerTapFromTheBackgroundOffersPrayerTime() throws {
        let reminder = try scheduleReminder("ReminderTapBackground")
        XCUIDevice.shared.press(.home)
        tapBanner(showing: reminder.title, due: reminder.fire)

        let alert = reminder.app.alerts["Prayer Time"]
        XCTAssertTrue(alert.waitForExistence(timeout: 15), "Prayer Time alert missing")
        XCTAssertTrue(alert.staticTexts["Would you like to pray for your recently notified prayers now?"].exists)
        XCTAssertTrue(alert.buttons["Cancel"].exists, "Cancel missing")
        alert.buttons["Pray Now"].tap()
        let session = reminder.app.staticTexts["PrayerSession_Title"]
        XCTAssertTrue(session.waitForExistence(timeout: 10), "Session did not open")
        XCTAssertEqual(session.label, "Loose Cards")
        let card = reminder.app.otherElements["PrayerSession_Card"]
        XCTAssertTrue(card.staticTexts["Card ReminderTapBackground"].waitForExistence(timeout: 5))
    }

    /// The tap launches the app without this test's database, so only the launch itself can be checked.
    @MainActor
    func testBannerTapWithTheAppClosedOpensItWithoutACrash() throws {
        let reminder = try scheduleReminder("ReminderTapClosed")
        reminder.app.terminate()
        XCUIDevice.shared.press(.home)
        tapBanner(showing: reminder.title, due: reminder.fire)

        XCTAssertTrue(reminder.app.wait(for: .runningForeground, timeout: 15), "app did not open")
        // The crash comes as the tap is handled, a moment after the app has opened.
        XCTAssertFalse(reminder.app.wait(for: .notRunning, timeout: 5), "app crashed after the tap")
    }

    /// Menu rows expose no label to XCUITest on this runtime, so the Repeat choice is addressed by position:
    /// Never, Daily, Weekly, Monthly, Yearly.
    func testEnableWeeklyShowsDetailRow() throws {
        let title = "Reminder Prayer ReminderWeekly"
        let database = try prepareDatabase([
            insertCard("Card ReminderWeekly"), insertRequest(for: "Card ReminderWeekly", title),
        ])
        let app = XCUIApplication()
        app.launchEnvironment["PRAYER_DB_PATH"] = database.path
        app.launchArguments = ["-ResetTips", "-CollectionsBannerDismissed", "YES", "-AllowNotifications", "NO"]
        app.launch()
        let tab = app.tabBars.buttons["Prayers"].exists ? app.tabBars.buttons["Prayers"] : app.buttons["Prayers"].firstMatch
        XCTAssertTrue(tab.waitForExistence(timeout: 20), "Prayers tab missing")
        tab.tap()

        let element = row(app, title)
        XCTAssertTrue(element.waitForExistence(timeout: 20), "prayer row missing")
        element.tap()
        let edit = app.buttons["Edit Prayer"].firstMatch
        XCTAssertTrue(edit.waitForExistence(timeout: 10), "Edit missing")
        edit.tap()

        let toggle = app.switches["PrayerEditor_RemindMe"].firstMatch
        XCTAssertTrue(toggle.waitForExistence(timeout: 10), "Remind Me missing")
        let knob = toggle.switches.firstMatch
        (knob.exists ? knob : toggle).tap()

        let repeatMenu = app.buttons["PrayerEditor_Repeat"].firstMatch
        XCTAssertTrue(repeatMenu.waitForExistence(timeout: 10), "Repeat missing")
        let framesBefore = app.collectionViewFrames()
        repeatMenu.tap()
        let menu = try XCTUnwrap(app.openedMenuCollectionView(excluding: framesBefore), "Repeat menu did not open")
        let weekly = menu.cells.element(boundBy: 2)
        XCTAssertTrue(weekly.waitForExistence(timeout: 5), "Weekly menu row missing")
        weekly.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()

        app.buttons["PrayerEditor_Confirm"].firstMatch.tap()
        let summary = app.staticTexts["PrayerDetail_Reminder"].firstMatch
        XCTAssertTrue(summary.waitForExistence(timeout: 10), "Reminder row missing")
        XCTAssertTrue(summary.label.contains("Weekly on"), "Reminder row read \(summary.label)")
    }
}
