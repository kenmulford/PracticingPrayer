import XCTest

final class HelpTests: XCTestCase {
    private static let questions = [
        "How do I create a prayer card?",
        "How do I add a prayer?",
        "What is Quick Add?",
        "How do I organize prayers with tags?",
        "Can I move a prayer to a different card?",
        "What does the star icon do?",
        "How does Prayer Time work?",
        "What is Auto Advance in Prayer Time?",
        "Can I filter Prayer Time by tags?",
        "How do I set up prayer reminders?",
        "Why am I not receiving notifications?",
        "How do I back up my data?",
        "Is my data private?",
    ]
    private static let addPrayerQuestion = "How do I add a prayer?"
    private static let tagsQuestion = "How do I organize prayers with tags?"
    private static let favoritesQuestion = "What does the star icon do?"
    private static let remindersQuestion = "How do I set up prayer reminders?"
    private static let addPrayerAnswer =
        "Open a card and tap \"New Prayer\". Enter a \"Title\" and any \"Details\", then tap the checkmark, \"Save\". Tap \"Save and Add Another\" to save it and add another prayer to the same card."
    private static let tagsAnswer =
        "Tags are labels you can attach to any prayer. On the \"Tags\" tab, tap \"New Tag\", enter a \"Name\", pick a \"Color\", then tap the checkmark, \"Save\". When you add a prayer, or after tapping \"Edit Prayer\" on one, tap \"Tags\" and select the tags you want. On a prayer's page, tap a tag to open that tag's prayers. To edit or delete your tags, use the \"Tags\" tab."
    private static let favoritesAnswer =
        "The star marks a card as a favorite. Open a collection on the \"Cards\" tab, then swipe a card to the right, or touch and hold it, and choose \"Favorite\". Choose \"Unfavorite\" the same way to remove the star. Favorite cards sort to the top of their collection."
    private static let remindersAnswer =
        "When you add a prayer, or after tapping \"Edit Prayer\" on one, turn on \"Remind Me\". Set \"Repeat\" to \"Never\", \"Daily\", \"Weekly\", \"Monthly\" or \"Yearly\". \"Never\" reminds you once. Choose the \"Time\", and the \"Date\", \"Day\" or \"Day of Month\" if shown, then tap the checkmark, \"Save\"."

    private var fixtureCopy: URL?

    override func tearDown() {
        if let fixtureCopy { try? FileManager.default.removeItem(at: fixtureCopy) }
        fixtureCopy = nil
        super.tearDown()
    }

    private func launchWithFixture() throws -> XCUIApplication {
        if fixtureCopy == nil {
            let source = URL(fileURLWithPath: #filePath)
                .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
                .appendingPathComponent("contracts/db/long-upgraded.db")
            let copy = FileManager.default.temporaryDirectory
                .appendingPathComponent("HelpTests-\(UUID().uuidString).db")
            try FileManager.default.copyItem(at: source, to: copy)
            fixtureCopy = copy
        }
        let app = XCUIApplication()
        app.launchEnvironment["PRAYER_DB_PATH"] = fixtureCopy?.path
        app.launch()
        return app
    }

    private func openHelp(_ app: XCUIApplication) {
        let row = app.descendants(matching: .any)["settings.row.help"]
        if !row.exists {
            let tab = app.buttons["Settings"].firstMatch
            XCTAssertTrue(tab.waitForExistence(timeout: 15))
            tab.tap()
        }
        XCTAssertTrue(row.waitForExistence(timeout: 5))
        row.tap()
        XCTAssertTrue(app.navigationBars["Help"].waitForExistence(timeout: 5))
    }

    private func element(_ app: XCUIApplication, _ text: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", text)).firstMatch
    }

    func testHelpListsThirteenCollapsedQuestions() throws {
        let app = try launchWithFixture()
        openHelp(app)
        for question in Self.questions {
            XCTAssertTrue(element(app, question).waitForExistence(timeout: 5), "\(question) missing")
        }
        XCTAssertFalse(element(app, Self.favoritesAnswer).exists)
        XCTAssertFalse(element(app, Self.remindersAnswer).exists)
    }

    func testCorrectedAnswersShowWhenExpanded() throws {
        let app = try launchWithFixture()
        openHelp(app)
        element(app, Self.favoritesQuestion).tap()
        XCTAssertTrue(element(app, Self.favoritesAnswer).waitForExistence(timeout: 5))
        element(app, Self.remindersQuestion).tap()
        XCTAssertTrue(element(app, Self.remindersAnswer).waitForExistence(timeout: 5))
        XCTAssertTrue(element(app, Self.favoritesAnswer).exists)
    }

    func testAddPrayerAndTagsAnswersShowWhenExpanded() throws {
        let app = try launchWithFixture()
        openHelp(app)
        element(app, Self.addPrayerQuestion).tap()
        XCTAssertTrue(element(app, Self.addPrayerAnswer).waitForExistence(timeout: 5))
        element(app, Self.tagsQuestion).tap()
        XCTAssertTrue(element(app, Self.tagsAnswer).waitForExistence(timeout: 5))
    }

    func testRowsCollapseAndResetOnReturn() throws {
        let app = try launchWithFixture()
        openHelp(app)
        let favorites = element(app, Self.favoritesQuestion)
        favorites.tap()
        XCTAssertTrue(element(app, Self.favoritesAnswer).waitForExistence(timeout: 5))
        favorites.tap()
        XCTAssertTrue(element(app, Self.favoritesAnswer).waitForNonExistence(timeout: 5))

        element(app, Self.remindersQuestion).tap()
        XCTAssertTrue(element(app, Self.remindersAnswer).waitForExistence(timeout: 5))
        app.navigationBars["Help"].buttons.element(boundBy: 0).tap()
        openHelp(app)
        XCTAssertTrue(element(app, Self.remindersQuestion).waitForExistence(timeout: 5))
        XCTAssertFalse(element(app, Self.remindersAnswer).exists)
    }
}
