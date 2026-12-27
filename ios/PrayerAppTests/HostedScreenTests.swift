import PrayerKit
import SwiftUI
import Testing
import UIKit
@testable import PrayerApp

/// A protected card and a plain one, each with one prayer, all under one tag.
private struct Seeded {
    var protectedCard: Int64 = 0
    var protectedPrayer: Int64 = 0
    var card: Int64 = 0
    var prayer: Int64 = 0
    var tag: Int64 = 0
}

private let protectedTitle = "Secret card"
private let protectedPrayerTitle = "Secret prayer"
private let plainTitle = "Plain card"

@MainActor
private func seed(at path: String, preferences: AppPreferences) throws -> Seeded {
    let database = try PrayerDatabase.openOrCreate(path: path)
    defer { try? database.close() }
    try SchemaUpkeep.runAtLaunch(on: database)
    let cards = CardMutations(database: database, preferences: preferences)
    let prayers = PrayerStore(database: database)
    var seeded = Seeded()
    let box = try makeCollection("Open", .unprotected, in: database)
    // Named to follow "Open", so Cards does not select it and lose the open pages when it hides.
    _ = try makeCollection("Quiet", .hidden, in: database)
    seeded.protectedCard = try cards.create(
        CardDraft(title: protectedTitle, boxId: box, protectionMode: .lockedVisible), now: .now
    ).id
    seeded.card = try cards.create(CardDraft(title: plainTitle, boxId: box), now: .now).id
    seeded.tag = try TagStore(database: database).createTag(name: "Family", color: "#112233", now: .now).id
    for (card, title) in [(seeded.protectedCard, protectedPrayerTitle), (seeded.card, "Plain prayer")] {
        let id = try prayers.create(
            PrayerDraft(prayerCardId: card, title: title, tagIds: [seeded.tag]), now: .now)
        if card == seeded.protectedCard { seeded.protectedPrayer = id } else { seeded.prayer = id }
    }
    // Enough lines that the plain card's page scrolls.
    for number in 1...40 {
        _ = try prayers.create(PrayerDraft(prayerCardId: seeded.card, title: "Line \(number)"), now: .now)
    }
    return seeded
}

@MainActor
private func withServices(_ body: (AppServices, Seeded) async throws -> Void) async throws {
    let path = FileManager.default.temporaryDirectory
        .appendingPathComponent("HostedScreenTests-\(UUID().uuidString).db").path
    defer {
        for suffix in ["", "-journal", "-wal", "-shm"] { try? FileManager.default.removeItem(atPath: path + suffix) }
    }
    let preferences = AppPreferences(
        defaults: UserDefaults(suiteName: "HostedScreenTests-\(UUID().uuidString)")!)
    preferences.collectionsBannerDismissed = true
    let seeded = try seed(at: path, preferences: preferences)
    // The services read the stub once, so it is set for no longer than that.
    setenv("CONFIDENTIAL_AUTH_STUB", "success", 1)
    let services = AppServices(preferences: preferences, databasePath: path)
    unsetenv("CONFIDENTIAL_AUTH_STUB")
    await services.open()
    try #require(services.phase == .open)
    try await body(services, seeded)
}

@MainActor
private func controllers(under controller: UIViewController) -> [UIViewController] {
    [controller] + controller.children.flatMap { controllers(under: $0) }
        + (controller.presentedViewController.map { controllers(under: $0) } ?? [])
}

extension UICollectionView {
    /// The first item not wholly above the list's visible part.
    var topVisibleItem: IndexPath? {
        let edge = contentOffset.y + adjustedContentInset.top + 1
        return indexPathsForVisibleItems
            .filter { (layoutAttributesForItem(at: $0)?.frame.maxY ?? 0) > edge }
            .min()
    }
}

@MainActor
private struct Hosted {
    let window: UIWindow

    init(_ view: some View, services: AppServices, isCompact: Bool) throws {
        window = try hostedWindow(
            UIHostingController(rootView: view.environment(services).environment(services.onboarding)),
            frame: isCompact ? CGRect(x: 0, y: 0, width: 440, height: 956) : nil,
            sizeClass: isCompact ? .compact : nil)
    }

    func makeRegular() {
        window.traitOverrides.horizontalSizeClass = .regular
        window.frame = CGRect(x: 0, y: 0, width: 1180, height: 820)
    }

    func makeCompact() {
        window.traitOverrides.horizontalSizeClass = .compact
        window.frame = CGRect(x: 0, y: 0, width: 440, height: 956)
    }

    func makeRegularPortrait() {
        window.traitOverrides.horizontalSizeClass = .regular
        window.frame = CGRect(x: 0, y: 0, width: 820, height: 1180)
    }

    /// The list on screen with more than 30 rows in one section, and that section.
    func longList() -> (list: UICollectionView, section: Int)? {
        for list in lists where list.window != nil {
            for section in 0..<list.numberOfSections where list.numberOfItems(inSection: section) > 30 {
                return (list, section)
            }
        }
        return nil
    }

    func longListTopItem() -> IndexPath? {
        longList()?.list.topVisibleItem
    }

    /// On a card's page with the 40 seeded lines, "Line 1" answered: searches "Line" and shows the answered row.
    func showAnsweredLines(on title: String) async throws {
        // Leaves out "Plain prayer": the header, 39 lines and the answered row stay.
        try await search("Line", on: title)
        let found = try #require(longList())
        try #require(found.list.numberOfItems(inSection: found.section) == 41)
        // A row off screen takes no tap.
        let disclosure = IndexPath(item: 40, section: found.section)
        found.list.scrollToItem(at: disclosure, at: .centeredVertically, animated: false)
        try await settle()
        // The row is a button, which a list runs as its primary action.
        found.list.delegate?.collectionView?(found.list, performPrimaryActionForItemAt: disclosure)
        try await settle()
        try #require(found.list.numberOfItems(inSection: found.section) == 42)
    }

    /// Scrolls the long list to its middle and returns the row left at the top.
    func scrollLongList() async throws -> IndexPath {
        let (list, section) = try #require(longList())
        for row in [30, 10, 20] {
            list.scrollToItem(at: IndexPath(item: row, section: section), at: .top, animated: false)
            try await settle()
        }
        let top = try #require(longListTopItem())
        try #require(top.item > 5)
        return top
    }

    /// The page of that title that is on screen.
    private func page(titled title: String) -> UIViewController? {
        navigationControllers.compactMap(\.topViewController)
            .first { $0.viewIfLoaded?.window != nil && $0.navigationItem.title == title }
    }

    func searchText(on title: String) -> String? {
        page(titled: title)?.navigationItem.searchController?.searchBar.text
    }

    func search(_ text: String, on title: String) async throws {
        let controller = try #require(page(titled: title)?.navigationItem.searchController)
        controller.searchBar.text = text
        controller.searchBar.delegate?.searchBar?(controller.searchBar, textDidChange: text)
        try await settle()
    }

    func segments(on title: String) -> UISegmentedControl? {
        page(titled: title).flatMap { views(UISegmentedControl.self, in: $0.view).first { $0.window != nil } }
    }

    func close() {
        window.rootViewController?.dismiss(animated: false)
        window.isHidden = true
    }

    func settle() async throws {
        try await Task.sleep(for: .milliseconds(900))
    }

    var navigationControllers: [UINavigationController] {
        window.rootViewController.map { controllers(under: $0).compactMap { $0 as? UINavigationController } } ?? []
    }

    /// The titles of every page still held by a stack, covered ones included.
    var titles: [String] {
        navigationControllers.flatMap(\.viewControllers).compactMap(\.navigationItem.title)
    }

    /// The title of each stack's page on screen.
    var shownTitles: [String] {
        navigationControllers.compactMap { $0.topViewController }
            .filter { $0.viewIfLoaded?.window != nil }
            .compactMap(\.navigationItem.title)
    }

    var lists: [UICollectionView] { views(UICollectionView.self, in: window) }

    /// The list column's width in the window's split view.
    var listColumnWidth: CGFloat? {
        window.rootViewController.flatMap { root in
            controllers(under: root).lazy.compactMap { $0 as? UISplitViewController }.first?.primaryColumnWidth
        }
    }

    /// Taps rows until a page of that title is on screen, and returns the row that opened it.
    func tapRow(opening title: String) async throws -> (list: UICollectionView, path: IndexPath)? {
        for list in lists where list.window != nil {
            for section in 0..<list.numberOfSections {
                for item in 0..<list.numberOfItems(inSection: section) {
                    let path = IndexPath(item: item, section: section)
                    try await tap(path, in: list)
                    if shownTitles.contains(title) { return (list, path) }
                }
            }
        }
        return nil
    }

    func tap(_ path: IndexPath, in list: UICollectionView) async throws {
        list.delegate?.collectionView?(list, didSelectItemAt: path)
        try await settle()
    }

    /// The system's Back on the stack that shows that page.
    func goBack(from title: String) async throws {
        let stack = try #require(navigationControllers.first { $0.topViewController?.navigationItem.title == title })
        stack.popViewController(animated: false)
        try await settle()
    }
}

@MainActor @Observable
private final class Path<Route: Hashable> {
    var routes: [Route]

    init(_ routes: [Route] = []) { self.routes = routes }
}

private struct CardsHost: View {
    @Bindable var path: Path<CardsRoute>

    var body: some View { CardsView(path: $path.routes) }
}

private struct PrayersHost: View {
    @Bindable var path: Path<PrayersRoute>

    var body: some View { PrayersView(path: $path.routes) }
}

private struct TagsHost: View {
    @Bindable var path: Path<TagsRoute>

    var body: some View { TagsView(path: $path.routes) }
}

private struct HomeHost: View {
    @Bindable var path: Path<HomeRoute>

    var body: some View {
        NavigationStack(path: $path.routes) { HomeView(path: $path.routes) }
            .detailEditorSheets()
    }
}

/// The card's row menu, asked for Move To as the menu item does.
private struct MoveToHost: View {
    let item: CardListItem

    var body: some View {
        CardRowActionsHost(onChange: {}, onRemoved: { _ in }) { perform in
            Color.clear.task { perform(.moveTo, item) }
        }
        .detailEditorSheets()
    }
}

@MainActor
@Suite(.serialized) struct HostedScreenTests {
    private func unlock(_ services: AppServices) async throws {
        _ = await services.confidential.authenticate(reason: "Test")
        try #require(services.confidential.isUnlocked)
    }

    private func lock(_ services: AppServices, _ hosted: Hosted) async throws {
        services.confidential.relock()
        try await hosted.settle()
    }

    private func expectNothingProtected(_ hosted: Hosted, sourceLocation: SourceLocation = #_sourceLocation) {
        #expect(!hosted.titles.contains(protectedTitle), sourceLocation: sourceLocation)
        #expect(!hosted.titles.contains(protectedPrayerTitle), sourceLocation: sourceLocation)
    }

    @Test(arguments: [false, true])
    func `Locking closes a protected card's page under a prayer on Cards`(isPushed: Bool) async throws {
        try await withServices { services, seeded in
            try await unlock(services)
            let below: [CardsRoute] = isPushed ? [.prayer(id: seeded.prayer)] : []
            let path = Path<CardsRoute>()
            let hosted = try Hosted(CardsHost(path: path), services: services, isCompact: false)
            defer { hosted.close() }
            try await hosted.settle()
            path.routes = below + [.card(id: seeded.protectedCard)]
            try await hosted.settle()
            try #require(hosted.titles.contains(protectedTitle))
            path.routes.append(.prayer(id: seeded.protectedPrayer))
            try await hosted.settle()

            try await lock(services, hosted)

            #expect(path.routes == below)
            expectNothingProtected(hosted)
        }
    }

    @Test func `Locking closes a protected card opened from the list and its prayer`() async throws {
        try await withServices { services, seeded in
            try await unlock(services)
            let path = Path<CardsRoute>()
            let hosted = try Hosted(CardsHost(path: path), services: services, isCompact: true)
            defer { hosted.close() }
            try await hosted.settle()
            try #require(try await hosted.tapRow(opening: "Open") != nil)
            try #require(try await hosted.tapRow(opening: protectedTitle) != nil)
            path.routes = [.prayer(id: seeded.protectedPrayer)]
            try await hosted.settle()

            try await lock(services, hosted)

            #expect(path.routes == [])
            expectNothingProtected(hosted)
        }
    }

    @Test(arguments: [false, true])
    func `Locking closes a protected card's page under a prayer on Prayers`(isPushed: Bool) async throws {
        try await withServices { services, seeded in
            try await unlock(services)
            let below: [PrayersRoute] = isPushed ? [.prayer(id: seeded.prayer)] : []
            let path = Path<PrayersRoute>()
            let hosted = try Hosted(PrayersHost(path: path), services: services, isCompact: false)
            defer { hosted.close() }
            try await hosted.settle()
            path.routes = below + [.card(id: seeded.protectedCard)]
            try await hosted.settle()
            try #require(hosted.titles.contains(protectedTitle))
            path.routes.append(.prayer(id: seeded.protectedPrayer))
            try await hosted.settle()

            try await lock(services, hosted)

            #expect(path.routes == below)
            expectNothingProtected(hosted)
        }
    }

    @Test func `Locking closes a protected card's page under a prayer on Tags`() async throws {
        try await withServices { services, seeded in
            try await unlock(services)
            let path = Path<TagsRoute>([.tagPrayers(id: seeded.tag)])
            let hosted = try Hosted(TagsHost(path: path), services: services, isCompact: false)
            defer { hosted.close() }
            try await hosted.settle()
            path.routes.append(.card(id: seeded.protectedCard))
            try await hosted.settle()
            try #require(hosted.titles.contains(protectedTitle))
            path.routes.append(.prayer(id: seeded.protectedPrayer))
            try await hosted.settle()

            try await lock(services, hosted)

            #expect(path.routes == [.tagPrayers(id: seeded.tag)])
            expectNothingProtected(hosted)
        }
    }

    @Test func `Locking closes a protected card's page under a prayer on Home`() async throws {
        try await withServices { services, seeded in
            try await unlock(services)
            let path = Path<HomeRoute>()
            let hosted = try Hosted(HomeHost(path: path), services: services, isCompact: false)
            defer { hosted.close() }
            try await hosted.settle()
            path.routes = [.card(id: seeded.protectedCard)]
            try await hosted.settle()
            try #require(hosted.titles.contains(protectedTitle))
            path.routes.append(.prayer(id: seeded.protectedPrayer))
            try await hosted.settle()

            try await lock(services, hosted)

            #expect(path.routes == [])
            expectNothingProtected(hosted)
        }
    }

    @Test func `An open Move To sheet drops a Hidden collection once the session locks`() async throws {
        try await withServices { services, seeded in
            try await unlock(services)
            let item = try #require(
                try services.database.cardList(isSessionUnlocked: true).sections
                    .flatMap(\.cards).first { $0.card.id == seeded.card })
            let hosted = try Hosted(MoveToHost(item: item), services: services, isCompact: true)
            defer { hosted.close() }
            try await hosted.settle()
            @MainActor func rows() -> Int {
                let sheet = hosted.window.rootViewController?.presentedViewController?.view
                return sheet.flatMap { views(UICollectionView.self, in: $0).first }?.numberOfItems(inSection: 0) ?? 0
            }
            let unlocked = rows()
            try #require(unlocked >= 3)

            services.confidential.relock()
            try await hosted.settle()

            #expect(rows() == unlocked - 1)
        }
    }

    /// Cards on a compact width, narrowed by the tag, so its list holds results.
    private func withResults(
        _ body: (Hosted, AppServices, Seeded) async throws -> Void
    ) async throws {
        try await withServices { services, seeded in
            UserDefaults.standard.set("\(seeded.tag)", forKey: "CardsFilterTagIds")
            defer { UserDefaults.standard.removeObject(forKey: "CardsFilterTagIds") }
            let hosted = try Hosted(CardsHost(path: Path()), services: services, isCompact: true)
            defer { hosted.close() }
            try await hosted.settle()
            try await body(hosted, services, seeded)
        }
    }

    @Test func `A result opens again after Back`() async throws {
        try await withResults { hosted, _, _ in
            let row = try #require(try await hosted.tapRow(opening: plainTitle))
            try await hosted.goBack(from: plainTitle)
            try #require(!hosted.shownTitles.contains(plainTitle))

            try await hosted.tap(row.path, in: row.list)

            #expect(hosted.shownTitles.contains(plainTitle))
        }
    }

    @Test func `A result's open card keeps its scroll position when the width changes`() async throws {
        try await withResults { hosted, _, _ in
            try #require(try await hosted.tapRow(opening: plainTitle) != nil)
            let scrolled = try await hosted.scrollLongList()

            hosted.makeRegular()
            try await hosted.settle()

            #expect(hosted.longListTopItem() == scrolled)
        }
    }

    @Test func `A result's open card keeps its search and answered prayers when the width changes`() async throws {
        try await withResults { hosted, services, seeded in
            let store = PrayerStore(database: services.database)
            let answered = try #require(
                try store.prayers(cardId: seeded.card).first { $0.record.title == "Line 1" })
            try store.markAnswered(id: answered.record.id, now: .now)
            try #require(try await hosted.tapRow(opening: plainTitle) != nil)
            try await hosted.showAnsweredLines(on: plainTitle)

            hosted.makeRegular()
            try await hosted.settle()

            #expect(hosted.searchText(on: plainTitle) == "Line")
            let kept = try #require(hosted.longList())
            #expect(kept.list.numberOfItems(inSection: kept.section) == 42)
        }
    }

    @Test func `A tag page on Cards keeps its search and segment when the width changes`() async throws {
        try await withServices { services, seeded in
            let path = Path<CardsRoute>()
            let hosted = try Hosted(CardsHost(path: path), services: services, isCompact: false)
            defer { hosted.close() }
            hosted.makeRegular()
            try await hosted.settle()
            // Folding closes pages that do not start at a card.
            path.routes = [.card(id: seeded.card), .tagPrayers(id: seeded.tag)]
            try await hosted.settle()
            let segments = try #require(hosted.segments(on: "Family"))
            segments.selectedSegmentIndex = 2
            segments.sendActions(for: .valueChanged)
            try await hosted.settle()
            try await hosted.search("Plain", on: "Family")

            hosted.makeCompact()
            try await hosted.settle()

            #expect(hosted.segments(on: "Family")?.selectedSegmentIndex == 2)
            #expect(hosted.searchText(on: "Family") == "Plain")
        }
    }

    @Test func `A card page on Prayers is kept when a tall window turns wide`() async throws {
        try await withServices { services, seeded in
            let store = PrayerStore(database: services.database)
            let answered = try #require(
                try store.prayers(cardId: seeded.card).first { $0.record.title == "Line 1" })
            try store.markAnswered(id: answered.record.id, now: .now)
            let path = Path<PrayersRoute>()
            let hosted = try Hosted(PrayersHost(path: path), services: services, isCompact: false)
            defer { hosted.close() }
            hosted.makeRegularPortrait()
            try await hosted.settle()
            path.routes = [.card(id: seeded.card)]
            try await hosted.settle()
            try await hosted.showAnsweredLines(on: plainTitle)
            let scrolled = try await hosted.scrollLongList()

            hosted.makeRegular()
            try await hosted.settle()

            #expect(hosted.longListTopItem() == scrolled)
            #expect(hosted.searchText(on: plainTitle) == "Line")
            let kept = try #require(hosted.longList())
            #expect(kept.list.numberOfItems(inSection: kept.section) == 42)
        }
    }

    @Test func `A tag page on Prayers keeps its search and segment when a tall window turns wide`() async throws {
        try await withServices { services, seeded in
            let path = Path<PrayersRoute>()
            let hosted = try Hosted(PrayersHost(path: path), services: services, isCompact: false)
            defer { hosted.close() }
            hosted.makeRegularPortrait()
            try await hosted.settle()
            path.routes = [.tagPrayers(id: seeded.tag)]
            try await hosted.settle()
            let segments = try #require(hosted.segments(on: "Family"))
            segments.selectedSegmentIndex = 2
            segments.sendActions(for: .valueChanged)
            try await hosted.settle()
            try await hosted.search("Plain", on: "Family")

            hosted.makeRegular()
            try await hosted.settle()

            #expect(hosted.segments(on: "Family")?.selectedSegmentIndex == 2)
            #expect(hosted.searchText(on: "Family") == "Plain")
        }
    }

    @Test func `A tag page on Prayers keeps its search and segment when the text size changes`() async throws {
        try await withServices { services, seeded in
            let path = Path<PrayersRoute>()
            let hosted = try Hosted(PrayersHost(path: path), services: services, isCompact: false)
            defer { hosted.close() }
            hosted.makeRegular()
            try await hosted.settle()
            path.routes = [.tagPrayers(id: seeded.tag)]
            try await hosted.settle()
            let segments = try #require(hosted.segments(on: "Family"))
            segments.selectedSegmentIndex = 2
            segments.sendActions(for: .valueChanged)
            try await hosted.settle()
            try await hosted.search("Plain", on: "Family")

            hosted.window.traitOverrides.preferredContentSizeCategory = .accessibilityExtraExtraExtraLarge
            try await hosted.settle()

            // The split view is built again with the wider list, so what is kept below outlived it.
            #expect(hosted.listColumnWidth == 420)
            #expect(hosted.segments(on: "Family")?.selectedSegmentIndex == 2)
            #expect(hosted.searchText(on: "Family") == "Plain")
        }
    }

    @Test func `A second page for the chosen tag starts with its own filter`() async throws {
        try await withServices { services, seeded in
            let path = Path<TagsRoute>([.tagPrayers(id: seeded.tag)])
            let hosted = try Hosted(TagsHost(path: path), services: services, isCompact: true)
            defer { hosted.close() }
            try await hosted.settle()
            @MainActor func segments() -> UISegmentedControl? {
                hosted.navigationControllers.compactMap { $0.topViewController }
                    .flatMap { views(UISegmentedControl.self, in: $0.view) }
                    .first { $0.window != nil }
            }
            let first = try #require(segments())
            first.selectedSegmentIndex = 1
            first.sendActions(for: .valueChanged)
            try await hosted.settle()

            // What a tag chip on the prayer's page pushes.
            path.routes += [.prayer(id: seeded.prayer), .openedTag(id: seeded.tag)]
            try await hosted.settle()

            #expect(try #require(segments()).selectedSegmentIndex == 0)
        }
    }

    @Test func `A tag page opened over the chosen tag keeps its search and segment when the layout changes`()
        async throws
    {
        try await withServices { services, seeded in
            let path = Path<TagsRoute>([.tagPrayers(id: seeded.tag)])
            let hosted = try Hosted(TagsHost(path: path), services: services, isCompact: true)
            defer { hosted.close() }
            try await hosted.settle()
            path.routes.append(.openedTag(id: seeded.tag))
            try await hosted.settle()
            let segments = try #require(hosted.segments(on: "Family"))
            segments.selectedSegmentIndex = 2
            segments.sendActions(for: .valueChanged)
            try await hosted.settle()
            try await hosted.search("Plain", on: "Family")

            hosted.makeRegular()
            try await hosted.settle()

            #expect(hosted.segments(on: "Family")?.selectedSegmentIndex == 2)
            #expect(hosted.searchText(on: "Family") == "Plain")
        }
    }

    @Test func `A card page on Tags keeps its search and answered prayers when the layout changes`() async throws {
        try await withServices { services, seeded in
            let store = PrayerStore(database: services.database)
            let answered = try #require(
                try store.prayers(cardId: seeded.card).first { $0.record.title == "Line 1" })
            try store.markAnswered(id: answered.record.id, now: .now)
            let path = Path<TagsRoute>([.tagPrayers(id: seeded.tag)])
            let hosted = try Hosted(TagsHost(path: path), services: services, isCompact: true)
            defer { hosted.close() }
            try await hosted.settle()
            path.routes.append(.card(id: seeded.card))
            try await hosted.settle()
            try await hosted.showAnsweredLines(on: plainTitle)

            hosted.makeRegular()
            try await hosted.settle()

            #expect(hosted.searchText(on: plainTitle) == "Line")
            let kept = try #require(hosted.longList())
            #expect(kept.list.numberOfItems(inSection: kept.section) == 42)
        }
    }
}
