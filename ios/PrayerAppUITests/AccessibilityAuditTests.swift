import XCTest

/// The system's accessibility audit on every main screen.
final class AccessibilityAuditTests: XCTestCase {
    /// An issue one screen's audit leaves out.
    private struct LeftOut {
        let type: XCUIAccessibilityAuditType
        /// The element's identifier or label, or the audit's short description of an issue with no element.
        let element: String
        /// Words of the long description, so an issue about another kind of view is still reported.
        var detail: String?
        /// How many issues were measured, so one more is reported.
        var count = 1
        /// Set where the audit gives this element on some runs and no element on others.
        var mayHaveNoElement = false
        let reason: String

        @MainActor
        func matches(_ issue: XCUIAccessibilityAuditIssue) -> Bool {
            guard type == issue.auditType else { return false }
            if let detail, !issue.detailedDescription.contains(detail) { return false }
            guard let found = issue.element else { return mayHaveNoElement || issue.compactDescription == element }
            return [found.identifier, found.label].contains(element)
        }
    }

    /// What the system's own controls report. Every screen with a tab bar or a search field passes this list.
    private static let systemControls = [
        LeftOut(
            type: .dynamicType, element: "Dynamic Type font sizes are partially unsupported", detail: "UILabel",
            count: 5, reason: "the five tab bar items, one issue each with no element, which the system draws"),
        LeftOut(
            type: .textClipped, element: "Search Prayers",
            reason: "the system's search field grows from 44 pt to 124 pt at accessibility5 and shows its whole prompt"),
        LeftOut(
            type: .textClipped, element: "Search Cards",
            reason: "the system's search field grows from 44 pt to 124 pt at accessibility5 and shows its whole prompt"),
    ]

    /// For a screen that reports this although the accessibility tree holds every text the app draws on it.
    private static let unnamedText = LeftOut(
        type: .elementDetection, element: "Potentially inaccessible text",
        reason: "one issue with no element; each text the app draws was matched to an element of the same moment, "
            + "which leaves the system's status bar and window resize handle")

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
    private func openSettingsScreen(_ app: XCUIApplication, row: String, title: String) {
        app.openTab("Settings")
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
        var taken = [Int](repeating: 0, count: leavingOut.count)
        try app.performAccessibilityAudit(for: .all) { issue in
            let match = leavingOut.indices.first {
                taken[$0] < leavingOut[$0].count && leavingOut[$0].matches(issue)
            }
            guard let match else { return false }
            taken[match] += 1
            return true
        }
    }

    // MARK: - Screens

    @MainActor
    func testHome() throws {
        let app = try launch()
        require(app.buttons["Home_PrayerTimeButton"])
        require(app.element(labelStartingWith: prayer))

        try audit(
            app,
            leavingOut: Self.systemControls + [
                LeftOut(
                    type: .contrast, element: "Prayer Time", detail: "SwiftUI.AccessibilityNode",
                    mayHaveNoElement: true, reason: "white on the accent fill measures 5.81:1"),
                LeftOut(
                    type: .sufficientElementDescription, element: "Home_SecondGroup",
                    reason: "the second list's bottom fade holds no element, and its screenshot shows only the page "
                        + "color and the system's window resize handle"),
            ])
    }

    @MainActor
    func testCards() throws {
        // Portrait lays the collections column over the cards and dims them, so a covered page would be measured.
        XCUIDevice.shared.orientation = .landscapeLeft
        addTeardownBlock { @MainActor in XCUIDevice.shared.orientation = .portrait }
        let app = try launch()
        tap(app.cardsTab)
        let row = app.descendants(matching: .any)
            .matching(NSPredicate(format: "identifier BEGINSWITH 'Collections_Row_' AND label BEGINSWITH %@", collection))
            .firstMatch
        app.showCollections(for: row)
        require(row)

        try audit(app, leavingOut: Self.systemControls + [Self.unnamedText])
    }

    @MainActor
    func testCollection() throws {
        let app = try launch()
        tap(app.cardsTab)
        app.openCollection(collection)
        require(app.cardRow("\(card), "))

        try audit(app, leavingOut: Self.systemControls)
    }

    @MainActor
    func testCard() throws {
        let app = try launch()
        tap(app.cardsTab)
        app.openCollection(collection)
        tap(app.cardRow("\(card), "))
        require(app.cardHeader(card))
        require(app.element(labelStartingWith: prayer))

        try audit(
            app,
            leavingOut: Self.systemControls + [
                LeftOut(type: .contrast, element: "Pray", reason: "white on the accent fill measures 5.81:1"),
                LeftOut(
                    type: .dynamicType, element: "Pray",
                    reason: "Pray stops growing at accessibility1 (design-system.md, Index card palette)"),
            ])
    }

    @MainActor
    func testPrayers() throws {
        let app = try launch()
        app.openTab("Prayers")
        require(app.navigationBars["Prayers"])
        require(app.element(labelStartingWith: prayer))

        try audit(app, leavingOut: Self.systemControls)
    }

    @MainActor
    func testPrayer() throws {
        let app = try launch()
        app.openTab("Prayers")
        tap(app.element(labelStartingWith: prayer))
        require(app.buttons["Edit Prayer"].firstMatch)
        require(app.staticTexts[details].firstMatch)

        try audit(app, leavingOut: Self.systemControls)
    }

    @MainActor
    func testTags() throws {
        let app = try launch()
        app.openTab("Tags")
        require(app.navigationBars["Tags"])
        require(app.element(labelStartingWith: tag))

        try audit(app, leavingOut: Self.systemControls)
    }

    @MainActor
    func testTag() throws {
        let app = try launch()
        app.openTab("Tags")
        tap(app.element(labelStartingWith: tag))
        require(element(app, "TagPrayers_Root"))
        require(app.element(labelStartingWith: prayer))

        try audit(app, leavingOut: Self.systemControls)
    }

    @MainActor
    func testPrayerTime() throws {
        let app = try launch(["-prayerSession"])
        require(element(app, "PrayerSession_Title"))
        require(app.switches["I Prayed, \(prayer)"])
        require(app.buttons["More, \(prayer)"])

        let barLimit = "the bar's text stops growing at xLarge and shows in the large content viewer (barLabel)"
        try audit(
            app,
            leavingOut: [
                LeftOut(type: .contrast, element: "Previous", reason: "Previous is disabled on the first card"),
                LeftOut(type: .dynamicType, element: "Previous", reason: barLimit),
                LeftOut(type: .dynamicType, element: "Next", reason: barLimit),
                LeftOut(type: .dynamicType, element: "PrayerSession_Title", reason: barLimit),
            ])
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
                    reason: "Save is disabled until a prayer has a title"),
                // The six are texts of Home, which the sheet covers and dims.
                LeftOut(
                    type: .elementDetection, element: "Potentially inaccessible text", count: 6,
                    reason: "Home's text behind the sheet, six issues with no element"),
            ])
    }

    @MainActor
    func testSettings() throws {
        let app = try launch()
        app.openTab("Settings")
        require(app.navigationBars["Settings"])
        for row in ["appSettings", "collections", "backup", "help", "about"] {
            require(element(app, "settings.row.\(row)"))
        }

        // Each row's title is black on white at 21:1. What measures lower is the white symbol on the colored
        // square beside it, which is not text: 3.26:1 on gray and 4.17:1 on purple.
        try audit(
            app,
            leavingOut: Self.systemControls + [
                LeftOut(
                    type: .contrast, element: "App Settings", detail: "SwiftUI.AccessibilityNode",
                    mayHaveNoElement: true, reason: "title 21:1, symbol 3.26:1"),
                LeftOut(
                    type: .contrast, element: "Help", detail: "SwiftUI.AccessibilityNode",
                    mayHaveNoElement: true, reason: "title 21:1, symbol 4.17:1"),
                LeftOut(
                    type: .contrast, element: "About", detail: "SwiftUI.AccessibilityNode",
                    mayHaveNoElement: true, reason: "title 21:1, symbol 3.26:1"),
            ])
    }

    @MainActor
    func testAppSettings() throws {
        let app = try launch()
        openSettingsScreen(app, row: "appSettings", title: "App Settings")
        require(element(app, "appSettings.allowNotifications"))

        try audit(
            app,
            leavingOut: Self.systemControls + [
                LeftOut(
                    type: .contrast, element: "It’s Been a While", detail: "SwiftUI.AccessibilityNode",
                    mayHaveNoElement: true, reason: "the section header measures 5.43:1"),
                Self.unnamedText,
            ])
    }

    @MainActor
    func testSettingsCollections() throws {
        let app = try launch()
        openSettingsScreen(app, row: "collections", title: "Collections")
        require(app.element(labelStartingWith: collection))

        try audit(app, leavingOut: Self.systemControls)
    }

    @MainActor
    func testBackupAndRestore() throws {
        let app = try launch()
        openSettingsScreen(app, row: "backup", title: "Backup & Restore")
        require(element(app, "backup.backUpNow"))
        require(element(app, "backup.restore"))

        try audit(app, leavingOut: Self.systemControls)
    }

    @MainActor
    func testHelp() throws {
        let app = try launch()
        openSettingsScreen(app, row: "help", title: "Help")
        require(app.element(labelStartingWith: "How do I create a prayer card?"))

        try audit(app, leavingOut: Self.systemControls)
    }

    @MainActor
    func testAbout() throws {
        let app = try launch()
        openSettingsScreen(app, row: "about", title: "About")
        require(element(app, "about.header"))
        require(element(app, "about.privacy"))

        try audit(app, leavingOut: Self.systemControls)
    }

    @MainActor
    func testWelcome() throws {
        let app = try launch(["-OnboardingStep", "None", "-OnboardingComplete", "NO"])
        require(app.staticTexts["Welcome to Practicing Prayer"].firstMatch)
        require(app.buttons["Get Started"].firstMatch)

        try audit(
            app,
            leavingOut: [
                LeftOut(type: .contrast, element: "Get Started", reason: "white on the accent fill measures 5.81:1"),
                LeftOut(
                    type: .contrast, element: "Skip Tour",
                    reason: "bold accent text on the page color measures 4.40:1, over the 3:1 for bold text"),
                // The six are texts of Home, which the sheet covers and dims.
                LeftOut(
                    type: .elementDetection, element: "Potentially inaccessible text", count: 6,
                    reason: "Home's text behind the sheet, six issues with no element"),
            ])
    }

    @MainActor
    func testConfirmImport() throws {
        let app = try launch(["-confirmImportHarness"])
        require(app.navigationBars["Confirm Import"])
        for text in ["Shared", "Sample Prayer Entry 1", "New One"] {
            require(app.textFields.matching(NSPredicate(format: "value == %@", text)).firstMatch)
        }

        // The audit reports text near the bottom of the sheet, which its larger sizes push out of view. Each was
        // measured at the default size and at xxxLarge, and each grows.
        try audit(
            app,
            leavingOut: [
                LeftOut(type: .dynamicType, element: "Collection", reason: "the label of a system menu picker, in the body style"),
                LeftOut(type: .dynamicType, element: "Prayer 2", reason: "the header grows from 40.5 pt to 47.5 pt"),
                LeftOut(
                    type: .contrast, element: "Contrast failed", detail: "SwiftUI.AccessibilityNode",
                    reason: "every text on the sheet measures 5.43:1 or more"),
            ])

        tap(app.buttons["Existing Card"])
        tap(app.buttons["QuickAdd_CardRow"])
        tap(app.buttons["General"].firstMatch)
        require(app.staticTexts["Already on This Card (1)"])

        try audit(
            app,
            leavingOut: [
                LeftOut(
                    type: .dynamicType, element: "Already on This Card (1)",
                    reason: "the header grows from 40.5 pt to 47.5 pt"),
                LeftOut(
                    type: .dynamicType, element: "Sample Prayer Entry 1",
                    reason: "its row's text grows from 37 pt to 51 pt"),
                LeftOut(
                    type: .dynamicType, element: "Already on this card",
                    reason: "its row's text grows from 37 pt to 51 pt"),
                LeftOut(
                    type: .dynamicType, element: "These won't be added.",
                    reason: "the footer grows from 30 pt to 37 pt"),
                LeftOut(
                    type: .contrast, element: "Sample Prayer Entry 1", detail: "SwiftUI.AccessibilityNode",
                    mayHaveNoElement: true, reason: "black on white measures 21:1"),
            ])
    }
}
