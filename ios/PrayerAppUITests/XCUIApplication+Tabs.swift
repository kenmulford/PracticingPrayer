import XCTest

extension XCUIApplication {
    /// The Cards tab: a tab-bar button on compact width, a sidebar button on regular width.
    var cardsTab: XCUIElement {
        tabBars.buttons["Cards"].exists ? tabBars.buttons["Cards"] : buttons["Cards"].firstMatch
    }

    /// Opens a collection from the Cards root by tapping its row, found by the start of its label.
    func openCollection(_ name: String) {
        let row = descendants(matching: .any)
            .matching(NSPredicate(format: "identifier BEGINSWITH 'Collections_Row_' AND label BEGINSWITH %@", name))
            .firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 10), "collection row \(name) missing")
        row.tap()
    }

    // A card's row label goes on past its name with what the card shows.
    func cardRow(_ title: String) -> XCUIElement {
        descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@", title)).firstMatch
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
