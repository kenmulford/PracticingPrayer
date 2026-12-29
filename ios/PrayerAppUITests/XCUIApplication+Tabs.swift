import XCTest

extension XCUIApplication {
    /// The Cards tab: a tab-bar button on compact width, a sidebar button on regular width.
    var cardsTab: XCUIElement {
        tabBars.buttons["Cards"].exists ? tabBars.buttons["Cards"] : buttons["Cards"].firstMatch
    }

    func openTab(_ name: String) {
        let tab = tabBars.buttons[name].exists ? tabBars.buttons[name] : buttons[name].firstMatch
        XCTAssertTrue(tab.waitForExistence(timeout: 20), "\(name) tab missing")
        tab.tap()
    }

    func element(labelStartingWith prefix: String) -> XCUIElement {
        descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@", prefix)).firstMatch
    }

    /// A collection's row on the Collections screen, found by the start of its label.
    func collectionRow(_ name: String) -> XCUIElement {
        descendants(matching: .any)
            .matching(NSPredicate(format: "identifier BEGINSWITH 'Collections_Row_' AND label BEGINSWITH %@", name))
            .firstMatch
    }

    /// Opens a collection from the Collections screen by tapping its row.
    func openCollection(_ name: String) {
        let row = collectionRow(name)
        showCollections(for: row)
        XCTAssertTrue(row.exists, "collection row \(name) missing")
        row.tap()
        // An iPad narrower than 1032 pt lays the collections column over the cards until a tap beside it.
        let window = windows.firstMatch
        if UIDevice.current.userInterfaceIdiom == .pad, window.frame.width < 1032 {
            window.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.5)).tap()
            XCTAssertTrue(row.waitForNonExistence(timeout: 5), "collections column still over the cards")
        }
    }

    /// Brings up an element of the Collections screen: Back from a collection's page on one column, and the
    /// split view's button on an iPad narrower than 1032 pt, which keeps that column hidden.
    func showCollections(for element: XCUIElement) {
        let back = navigationBars.buttons.matching(
            NSPredicate(format: "identifier == 'BackButton' AND label == 'Collections'")).firstMatch
        let sidebar = buttons["Show Sidebar"].firstMatch
        let deadline = Date().addingTimeInterval(10)
        while !element.waitForExistence(timeout: 1), Date() < deadline {
            if back.exists { back.tap() } else if sidebar.exists { sidebar.tap() }
        }
    }

    // A card's row label goes on past its name with what the card shows.
    func cardRow(_ title: String) -> XCUIElement {
        element(labelStartingWith: title)
    }

    /// A card's row in a list, which the Home tab's "Quick Add" toolbar button is not.
    func cardListRow(_ title: String) -> XCUIElement {
        cells.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", title)).firstMatch
    }

    /// The header of an opened card. A closed Duo draws no navigation bar there to name the page.
    func cardHeader(_ title: String) -> XCUIElement {
        staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@ AND label CONTAINS 'rayed'", "\(title), "))
            .firstMatch
    }

    /// A match in the first column only, because the second column shows the selected collection's cards too.
    func inFirstColumn(labelStartingWith prefix: String) -> XCUIElement {
        let column = collectionViews
            .containing(
                NSPredicate(format: "identifier BEGINSWITH 'Collections_Row_' OR label BEGINSWITH 'Loose Cards · '")
            )
            .firstMatch
        XCTAssertTrue(column.waitForExistence(timeout: 5), "first column missing")
        return column.descendants(matching: .any)
            .matching(NSPredicate(format: "label BEGINSWITH %@", prefix)).firstMatch
    }

    /// Moves the hinge and waits for the display to change size.
    @MainActor
    func setHinge(_ angle: CGFloat) {
        let window = windows.firstMatch
        let before = window.frame.size
        XCUIDevice.shared.hinge?.angle = angle
        let deadline = Date().addingTimeInterval(10)
        while window.frame.size == before, Date() < deadline { Thread.sleep(forTimeInterval: 0.25) }
        XCTAssertNotEqual(window.frame.size, before, "the hinge did not change the display")
        // The new layout settles after the window has its size, and an early read would see the old one.
        Thread.sleep(forTimeInterval: 1)
    }

    /// Half folds a flat Duo and opens it again, and checks that the large title and the first row stay put.
    @MainActor
    func assertHalfFoldingKeeps(
        heading: XCUIElement, row: XCUIElement, file: StaticString = #filePath, line: UInt = #line
    ) {
        let flatHeading = heading.frame
        let flatRow = row.frame
        // An inline title is about 20 pt tall.
        XCTAssertGreaterThan(flatHeading.height, 30, "the title is not large flat", file: file, line: line)

        // Flat and half folded share one window size, so `setHinge` can't move between them.
        for angle in [2.0, CGFloat.pi] {
            XCUIDevice.shared.hinge?.angle = angle
            Thread.sleep(forTimeInterval: 1.5)
            XCTAssertEqual(
                heading.frame.height, flatHeading.height, accuracy: 1, "the title changed at \(angle)",
                file: file, line: line)
            XCTAssertEqual(
                heading.frame.minY, flatHeading.minY, accuracy: 1, "the title moved at \(angle)",
                file: file, line: line)
            XCTAssertEqual(
                row.frame.minY, flatRow.minY, accuracy: 1, "the first row moved at \(angle)",
                file: file, line: line)
            XCTAssertEqual(
                row.frame.maxX, flatRow.maxX, accuracy: 1, "the column edge moved at \(angle)",
                file: file, line: line)
        }
    }

    /// Frames of every collection view on screen. Take this before tapping a menu button, then pass it to
    /// `openedMenuCollectionView(excluding:)`.
    func collectionViewFrames() -> [CGRect] {
        collectionViews.allElementsBoundByIndex.map { $0.frame }
    }

    /// The menu a button just opened. On iOS 27.2 a menu is a collection view of cells (`menuItems` is empty), so
    /// only a collection view whose frame was not in the pre-tap snapshot counts, which keeps the iPad sidebar
    /// list and sheet forms out.
    func openedMenuCollectionView(excluding before: [CGRect], timeout: TimeInterval = 5) -> XCUIElement? {
        let deadline = Date().addingTimeInterval(timeout)
        repeat {
            let views = collectionViews.allElementsBoundByIndex
            let frames = views.map { $0.frame }
            for (view, frame) in zip(views, frames) where !before.contains(frame) && view.cells.firstMatch.exists {
                return view
            }
            Thread.sleep(forTimeInterval: 0.25)
        } while Date() < deadline
        return nil
    }
}

extension XCTestCase {
    /// An iPhone that does not fold is portrait only, so none of its windows shows columns.
    @MainActor
    func skipWithoutColumns() throws {
        try XCTSkipIf(
            UIDevice.current.userInterfaceIdiom == .phone && XCUIDevice.shared.hinge == nil,
            "Needs a window wide enough for columns")
    }
}
