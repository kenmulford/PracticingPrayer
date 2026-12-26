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

private func views<T: UIView>(_ type: T.Type, in view: UIView) -> [T] {
    ((view as? T).map { [$0] } ?? []) + view.subviews.flatMap { views(type, in: $0) }
}

@MainActor
private func controllers(under controller: UIViewController) -> [UIViewController] {
    [controller] + controller.children.flatMap { controllers(under: $0) }
        + (controller.presentedViewController.map { controllers(under: $0) } ?? [])
}

@MainActor
private struct Hosted {
    let window: UIWindow

    init(_ view: some View, services: AppServices, isCompact: Bool) throws {
        let scene = try #require(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
        window = UIWindow(windowScene: scene)
        if isCompact { Self.makeCompact(window) }
        window.rootViewController = UIHostingController(
            rootView: view.environment(services).environment(services.onboarding))
        window.makeKeyAndVisible()
    }

    static func makeCompact(_ window: UIWindow) {
        window.traitOverrides.horizontalSizeClass = .compact
        window.frame = CGRect(x: 0, y: 0, width: 440, height: 956)
    }

    func makeRegular() {
        window.traitOverrides.horizontalSizeClass = .regular
        window.frame = CGRect(x: 0, y: 0, width: 1180, height: 820)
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
            @MainActor func cardList() -> UICollectionView? {
                hosted.lists.first { list in
                    list.window != nil && (0..<list.numberOfSections).contains { list.numberOfItems(inSection: $0) > 30 }
                }
            }
            @MainActor func topItem() -> IndexPath? {
                guard let list = cardList() else { return nil }
                let edge = list.contentOffset.y + list.adjustedContentInset.top + 1
                return list.indexPathsForVisibleItems
                    .filter { (list.layoutAttributesForItem(at: $0)?.frame.maxY ?? 0) > edge }
                    .min()
            }
            let list = try #require(cardList())
            let section = try #require(
                (0..<list.numberOfSections).first { list.numberOfItems(inSection: $0) > 30 })
            for row in [30, 10, 20] {
                list.scrollToItem(at: IndexPath(item: row, section: section), at: .top, animated: false)
                try await hosted.settle()
            }
            let scrolled = try #require(topItem())
            try #require(scrolled.item > 5)

            hosted.makeRegular()
            try await hosted.settle()

            #expect(topItem() == scrolled)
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
}
