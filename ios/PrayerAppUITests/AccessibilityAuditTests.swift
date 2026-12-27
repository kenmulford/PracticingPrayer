import XCTest

/// The system's accessibility audit on every main screen.
final class AccessibilityAuditTests: XCTestCase {
    /// An issue one screen's audit leaves out.
    private struct LeftOut {
        let type: XCUIAccessibilityAuditType
        /// The element's identifier or label, or the audit's short description of an issue with no element.
        let element: String
        let reason: String
    }

    private let collection = "Audit Collection"
    private let card = "Audit Card"
    private let prayer = "Audit Prayer"
    private let details = "Audit Details"
    private let tag = "Audit Tag"
    private var fixtureCopy: URL?

    @MainActor
    override func setUp() async throws {
        // A screen that does not open ends its method before the audit.
        continueAfterFailure = false
    }

    override func tearDown() {
        if let fixtureCopy { try? FileManager.default.removeItem(at: fixtureCopy) }
        super.tearDown()
    }

    // MARK: - Fixture

    /// Leaves one unanswered prayer, so every screen that lists prayers shows it without scrolling.
    private var fixtureStatements: [String] {
        [
            "INSERT INTO CardBox (Name, IsSystem, SortOrder, ProtectAllCards, CardProtectionMode, CreatedAt, UpdatedAt) "
                + "VALUES ('\(collection)', 0, 99, 0, 0, 1, 1)",
            "INSERT INTO PrayerCard (Title, CanNotify, PrayerFrequency, IsAnswered, IsFavorite, CreatedAt, UpdatedAt, "
                + "IsSystem, IsImported, ProtectionMode, BoxId, PreArchiveBoxId, SystemKey) "
                + "SELECT '\(card)', CanNotify, PrayerFrequency, IsAnswered, 0, CreatedAt, UpdatedAt, IsSystem, IsImported, 0, "
                + "(SELECT Id FROM CardBox WHERE Name = '\(collection)'), PreArchiveBoxId, SystemKey FROM PrayerCard WHERE Id = 2",
            insertPrayer(prayer, isAnswered: false),
            insertPrayer("Audit Answered", isAnswered: true),
            "INSERT INTO PrayerTag (Name, Color, CreatedAt, UpdatedAt, IsSystem) VALUES ('\(tag)', '#336699', 1, 1, 0)",
            "INSERT INTO PrayerCardTag (PrayerCardId, PrayerTagId, CreatedAt, PrayerRequestId) "
                + "SELECT PrayerCardId, (SELECT Id FROM PrayerTag WHERE Name = '\(tag)'), 1, Id "
                + "FROM PrayerRequest WHERE Title = '\(prayer)'",
            "UPDATE PrayerRequest SET IsAnswered = 1 WHERE Title != '\(prayer)'",
        ]
    }

    private func insertPrayer(_ title: String, isAnswered: Bool) -> String {
        "INSERT INTO PrayerRequest (PrayerCardId, Title, Details, CanNotify, PrayerFrequency, IsAnswered, AnsweredAt, "
            + "CreatedAt, UpdatedAt, NotifyHour, NotifyMinute, NotifyDayOfWeek, NotifyDayOfMonth, NotifyDate, IsImported) "
            + "SELECT (SELECT Id FROM PrayerCard WHERE Title = '\(card)'), '\(title)', '\(details)', CanNotify, "
            + "PrayerFrequency, \(isAnswered ? "1, CreatedAt" : "0, NULL"), CreatedAt, UpdatedAt, NotifyHour, "
            + "NotifyMinute, NotifyDayOfWeek, NotifyDayOfMonth, NotifyDate, 0 FROM PrayerRequest WHERE Id = 5"
    }

    // MARK: - Queries

    @MainActor
    private func launch(_ arguments: [String] = []) throws -> XCUIApplication {
        let copy = try copyFixtureDatabase(fixtureStatements, assertingUpdates: true)
        fixtureCopy = copy
        let app = XCUIApplication()
        app.launchEnvironment["PRAYER_DB_PATH"] = copy.path
        app.launchArguments = ["-ResetTips", "-CollectionsBannerDismissed", "YES"] + arguments
        app.launch()
        return app
    }

    @MainActor
    @discardableResult
    private func require(_ element: XCUIElement) -> XCUIElement {
        XCTAssertTrue(element.waitForExistence(timeout: 20), "\(element) missing")
        return element
    }

    @MainActor
    private func tap(_ element: XCUIElement) {
        require(element).tap()
    }

    @MainActor
    private func element(_ app: XCUIApplication, _ identifier: String) -> XCUIElement {
        app.descendants(matching: .any).matching(identifier: identifier).firstMatch
    }

    @MainActor
    private func element(_ app: XCUIApplication, labelStartingWith prefix: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@", prefix)).firstMatch
    }

    @MainActor
    private func openTab(_ app: XCUIApplication, _ name: String) {
        tap(app.tabBars.buttons[name].exists ? app.tabBars.buttons[name] : app.buttons[name].firstMatch)
    }

    @MainActor
    private func openSettingsScreen(_ app: XCUIApplication, row: String, title: String) {
        openTab(app, "Settings")
        tap(element(app, "settings.row.\(row)"))
        require(app.navigationBars[title])
    }

    // MARK: - Audit

    @MainActor
    private func audit(_ app: XCUIApplication, leavingOut: [LeftOut] = []) throws {
        // A push or a sheet that is still moving would be measured part way.
        Thread.sleep(forTimeInterval: 1.5)
        // One run then lists every issue on the screen.
        continueAfterFailure = true
        defer { continueAfterFailure = false }
        try app.performAccessibilityAudit(for: .all) { issue in
            leavingOut.contains { left in
                guard left.type == issue.auditType else { return false }
                let names = issue.element.map { [$0.identifier, $0.label] } ?? [issue.compactDescription]
                return names.contains(left.element)
            }
        }
    }

    // MARK: - Screens

    @MainActor
    func testHome() throws {
        let app = try launch()
        require(app.buttons["Home_PrayerTimeButton"])
        require(element(app, labelStartingWith: prayer))

        try audit(app)
    }

    @MainActor
    func testCards() throws {
        let app = try launch()
        tap(app.cardsTab)
        let row = app.descendants(matching: .any)
            .matching(NSPredicate(format: "identifier BEGINSWITH 'Collections_Row_' AND label BEGINSWITH %@", collection))
            .firstMatch
        app.showCollections(for: row)
        require(row)

        try audit(app)
    }

    @MainActor
    func testCollection() throws {
        let app = try launch()
        tap(app.cardsTab)
        app.openCollection(collection)
        require(app.cardRow("\(card), "))

        try audit(app)
    }

    @MainActor
    func testCard() throws {
        let app = try launch()
        tap(app.cardsTab)
        app.openCollection(collection)
        tap(app.cardRow("\(card), "))
        require(app.cardHeader(card))
        require(element(app, labelStartingWith: prayer))

        try audit(app)
    }

    @MainActor
    func testPrayers() throws {
        let app = try launch()
        openTab(app, "Prayers")
        require(app.navigationBars["Prayers"])
        require(element(app, labelStartingWith: prayer))

        try audit(app)
    }

    @MainActor
    func testPrayer() throws {
        let app = try launch()
        openTab(app, "Prayers")
        tap(element(app, labelStartingWith: prayer))
        require(app.buttons["Edit Prayer"].firstMatch)
        require(app.staticTexts[details].firstMatch)

        try audit(app)
    }

    @MainActor
    func testTags() throws {
        let app = try launch()
        openTab(app, "Tags")
        require(app.navigationBars["Tags"])
        require(element(app, labelStartingWith: tag))

        try audit(app)
    }

    @MainActor
    func testTag() throws {
        let app = try launch()
        openTab(app, "Tags")
        tap(element(app, labelStartingWith: tag))
        require(element(app, "TagPrayers_Root"))
        require(element(app, labelStartingWith: prayer))

        try audit(app)
    }

    @MainActor
    func testPrayerTime() throws {
        let app = try launch(["-prayerSession"])
        require(app.staticTexts["PrayerSession_Title"])
        require(app.buttons["Mark Answered, \(prayer)"])

        try audit(app)
    }

    @MainActor
    func testQuickAdd() throws {
        let app = try launch()
        tap(app.buttons["Quick Add"].firstMatch)
        require(app.buttons["QuickAdd_Cancel"].firstMatch)
        let target = require(app.buttons["QuickAdd_CardRow"])
        XCTAssertTrue(target.label.contains("Quick Add"), target.label)
        let save = require(app.buttons["QuickAdd_Confirm"].firstMatch)
        XCTAssertFalse(save.isEnabled, "Save is enabled before a prayer has a title")

        try audit(
            app,
            leavingOut: [
                LeftOut(
                    type: .contrast, element: "QuickAdd_Confirm",
                    reason: "Save is disabled until a prayer has a title")
            ])
    }

    @MainActor
    func testSettings() throws {
        let app = try launch()
        openTab(app, "Settings")
        require(app.navigationBars["Settings"])
        for row in ["appSettings", "collections", "backup", "help", "about"] {
            require(element(app, "settings.row.\(row)"))
        }

        try audit(app)
    }

    @MainActor
    func testAppSettings() throws {
        let app = try launch()
        openSettingsScreen(app, row: "appSettings", title: "App Settings")
        require(element(app, "appSettings.allowNotifications"))

        try audit(app)
    }

    @MainActor
    func testSettingsCollections() throws {
        let app = try launch()
        openSettingsScreen(app, row: "collections", title: "Collections")
        require(element(app, labelStartingWith: collection))

        try audit(app)
    }

    @MainActor
    func testBackupAndRestore() throws {
        let app = try launch()
        openSettingsScreen(app, row: "backup", title: "Backup & Restore")
        require(element(app, "backup.backUpNow"))
        require(element(app, "backup.restore"))

        try audit(app)
    }

    @MainActor
    func testHelp() throws {
        let app = try launch()
        openSettingsScreen(app, row: "help", title: "Help")
        require(element(app, labelStartingWith: "How do I create a prayer card?"))

        try audit(app)
    }

    @MainActor
    func testAbout() throws {
        let app = try launch()
        openSettingsScreen(app, row: "about", title: "About")
        require(element(app, "about.header"))
        require(element(app, "about.privacy"))

        try audit(app)
    }

    @MainActor
    func testWelcome() throws {
        let app = try launch(["-OnboardingStep", "None", "-OnboardingComplete", "NO"])
        require(app.staticTexts["Welcome to Practicing Prayer"].firstMatch)
        require(app.buttons["Get Started"].firstMatch)

        try audit(app)
    }

    @MainActor
    func testConfirmImport() throws {
        let app = try launch(["-confirmImportHarness"])
        require(app.navigationBars["Confirm Import"])
        for text in ["Shared", "Sample Prayer Entry 1", "New One"] {
            require(app.textFields.matching(NSPredicate(format: "value == %@", text)).firstMatch)
        }

        try audit(app)

        tap(app.buttons["Existing Card"])
        tap(app.buttons["QuickAdd_CardRow"])
        tap(app.buttons["General"].firstMatch)
        require(app.staticTexts["Already on This Card (1)"])

        try audit(app)
    }
}
