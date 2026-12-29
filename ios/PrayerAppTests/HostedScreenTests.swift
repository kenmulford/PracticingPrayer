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
private func withServices(
    preparing prepare: (AppPreferences) -> Void = { _ in }, authStub: String = "success",
    inboundShare: InboundShareHandler = .shared,
    _ body: (AppServices, Seeded) async throws -> Void
) async throws {
    let path = FileManager.default.temporaryDirectory
        .appendingPathComponent("HostedScreenTests-\(UUID().uuidString).db").path
    defer {
        for suffix in ["", "-journal", "-wal", "-shm"] { try? FileManager.default.removeItem(atPath: path + suffix) }
    }
    let preferences = AppPreferences(
        defaults: UserDefaults(suiteName: "HostedScreenTests-\(UUID().uuidString)")!)
    preferences.collectionsBannerDismissed = true
    prepare(preferences)
    let seeded = try seed(at: path, preferences: preferences)
    // The services read the stub once, so it is set for no longer than that.
    setenv("CONFIDENTIAL_AUTH_STUB", authStub, 1)
    let services = AppServices(preferences: preferences, databasePath: path, inboundShare: inboundShare)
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

    var tabController: UITabBarController? {
        window.rootViewController.flatMap { root in
            controllers(under: root).lazy.compactMap { $0 as? UITabBarController }.first
        }
    }

    var selectedTabIndex: Int? {
        tabController.flatMap { bar in bar.selectedTab.flatMap { bar.tabs.firstIndex(of: $0) } }
    }

    func showTab(_ index: Int) async throws {
        let bar = try #require(tabController)
        bar.selectedTab = bar.tabs[index]
        try await settle()
    }

    var sheet: UIViewController? { window.rootViewController?.presentedViewController }

    /// Types into the sheet's first text field. A field with a vertical axis is a text view.
    func type(_ text: String) async throws {
        let view = try #require(sheet?.view)
        let field = try #require(views(UITextView.self, in: view).first { $0.isEditable })
        field.becomeFirstResponder()
        field.insertText(text)
        try await settle()
    }

    func sheetHolds(_ text: String) -> Bool {
        sheet.map { views(UITextView.self, in: $0.view).contains { $0.text.contains(text) } } ?? false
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

    /// How many pages the stack on screen holds, its root included.
    var shownStackDepth: Int? {
        navigationControllers.first { $0.topViewController?.viewIfLoaded?.window != nil }?.viewControllers.count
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

@MainActor @Observable
private final class Phase {
    var value = ScenePhase.active
}

/// The shell told its scene phase, which a hosting controller is never given.
private struct ShellHost: View {
    let tap: NotificationTapHandler
    var phase = Phase()

    var body: some View { AppShell(tapHandler: tap).environment(\.scenePhase, phase.value) }
}

private struct HomeHost: View {
    @Bindable var path: Path<HomeRoute>

    var body: some View {
        NavigationStack(path: $path.routes) { HomeView(path: $path.routes) }
            .detailEditorSheets()
    }
}

/// The card's row menu, asked for an action as the menu item does.
private struct RowActionHost: View {
    let item: CardListItem
    var action = CardRowAction.moveTo

    var body: some View {
        CardRowActionsHost(onChange: {}, onRemoved: { _ in }) { perform in
            Color.clear.task { perform(action, item) }
        }
        .detailEditorSheets()
    }
}

/// A sheet over an empty screen, so a lock reaches the editor and nothing around it.
private struct SheetHost: View {
    let content: AnyView
    @State private var isPresented = true

    var body: some View {
        Color.clear.sheet(isPresented: $isPresented) { content }
    }
}

/// A choose sheet given the live session, as the Prayer Time sheets give it.
private struct ChooseHost: View {
    let showsTags: Bool
    @Environment(AppServices.self) private var services
    @State private var isPresented = true

    var body: some View {
        Color.clear.sheet(isPresented: $isPresented) {
            let launcher = PrayerTimeLauncher(database: services.database)
            if showsTags {
                ChooseTagsSheet(
                    launcher: launcher, isSessionUnlocked: services.confidential.isUnlocked, onStart: { _ in })
            } else {
                ChooseCollectionSheet(
                    launcher: launcher, isSessionUnlocked: services.confidential.isUnlocked, onStart: { _ in })
            }
        }
    }
}

/// Who writes the App Group hand-off file while the app is open.
enum HandOff: CaseIterable, Sendable { case shortcut, shareExtension }

enum KeptEditor: CaseIterable, Sendable {
    case newPrayer, editPrayer, newCard, editCard, newCollection, editCollection, newTag, editTag, quickAdd
}

enum ClosedEditor: CaseIterable, Sendable {
    case protectedPrayer, prayerOnProtectedCard, protectedCard, hiddenCollection, deletedCard, deletedPrayer
}

/// A Hidden collection's card with a prayer, under a tag of its own.
@MainActor
private func addHiddenCard(_ services: AppServices) throws -> Int64 {
    let database = services.database
    let box = try #require(try CollectionStore(database: database).collections().first { $0.name == "Quiet" })
    let card = try CardMutations(database: database, preferences: services.preferences)
        .create(CardDraft(title: "Quiet card", boxId: box.id), now: .now).id
    let tag = try TagStore(database: database).createTag(name: "Secrets", color: "#445566", now: .now).id
    _ = try PrayerStore(database: database)
        .create(PrayerDraft(prayerCardId: card, title: "Quiet prayer", tagIds: [tag]), now: .now)
    return box.id
}

@MainActor
private func card(_ id: Int64, _ services: AppServices) throws -> PrayerCardRecord {
    try #require(
        try services.database.cardList(isSessionUnlocked: true).sections
            .flatMap(\.cards).first { $0.card.id == id }
    ).card
}

@MainActor
private func box(named name: String, _ services: AppServices) throws -> CardBoxRecord {
    try #require(try CollectionStore(database: services.database).collections().first { $0.name == name })
}

@MainActor
private func prayerEditor(_ prayerId: Int64?, cardId: Int64? = nil, _ services: AppServices) -> AnyView {
    AnyView(
        PrayerEditorView(
            prayerId: prayerId, cardId: cardId, cardTitle: cardId == nil ? nil : "Card",
            database: services.database, preferences: services.preferences, reminders: services.reminders,
            isSessionUnlocked: true))
}

@MainActor
private func cardEditor(_ record: PrayerCardRecord?, _ services: AppServices) -> AnyView {
    AnyView(
        CardEditorView(
            card: record, database: services.database, preferences: services.preferences, isSessionUnlocked: true,
            onFinish: { _ in }))
}

@MainActor
private func view(of editor: KeptEditor, _ services: AppServices, _ seeded: Seeded) throws -> AnyView {
    let database = services.database
    switch editor {
    case .newPrayer: return prayerEditor(nil, cardId: seeded.card, services)
    case .editPrayer: return prayerEditor(seeded.prayer, services)
    case .newCard: return cardEditor(nil, services)
    case .editCard: return cardEditor(try card(seeded.card, services), services)
    case .newCollection: return AnyView(CollectionEditorView(database: database, collection: nil, onFinish: {}))
    case .editCollection:
        return AnyView(
            CollectionEditorView(database: database, collection: try box(named: "Open", services), onFinish: {}))
    case .newTag: return AnyView(TagEditorView(database: database, tag: nil))
    case .editTag:
        let tag = try #require(
            try TagStore(database: database).tags(isSessionUnlocked: true).first { $0.tag.id == seeded.tag })
        return AnyView(TagEditorView(database: database, tag: tag.tag))
    case .quickAdd: return AnyView(QuickAddView(database: database))
    }
}

@MainActor
private func view(of editor: ClosedEditor, _ services: AppServices, _ seeded: Seeded) throws -> AnyView {
    switch editor {
    case .protectedPrayer: return prayerEditor(seeded.protectedPrayer, services)
    case .prayerOnProtectedCard: return prayerEditor(nil, cardId: seeded.protectedCard, services)
    case .protectedCard: return cardEditor(try card(seeded.protectedCard, services), services)
    case .hiddenCollection:
        return AnyView(
            CollectionEditorView(
                database: services.database, collection: try box(named: "Quiet", services), onFinish: {}))
    case .deletedCard: return cardEditor(try card(seeded.card, services), services)
    case .deletedPrayer: return prayerEditor(seeded.prayer, services)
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
            let hosted = try Hosted(RowActionHost(item: item), services: services, isCompact: true)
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

    @Test(arguments: KeptEditor.allCases)
    func `A lock keeps an unprotected editor and what was typed in it`(editor: KeptEditor) async throws {
        try await withServices { services, seeded in
            try await unlock(services)
            let hosted = try Hosted(
                SheetHost(content: try view(of: editor, services, seeded)), services: services, isCompact: true)
            defer { hosted.close() }
            try await hosted.settle()
            try await hosted.type("Typed")
            try #require(hosted.sheetHolds("Typed"))

            try await lock(services, hosted)

            #expect(hosted.sheetHolds("Typed"))
        }
    }

    @Test(arguments: ClosedEditor.allCases)
    func `A lock closes an editor of protected or missing content without asking`(editor: ClosedEditor)
        async throws
    {
        try await withServices { services, seeded in
            try await unlock(services)
            let hosted = try Hosted(
                SheetHost(content: try view(of: editor, services, seeded)), services: services, isCompact: true)
            defer { hosted.close() }
            try await hosted.settle()
            try await hosted.type("Typed")
            if editor == .deletedCard {
                try CardMutations(database: services.database, preferences: services.preferences)
                    .delete(id: seeded.card)
            }
            if editor == .deletedPrayer { try PrayerStore(database: services.database).delete(id: seeded.prayer) }

            try await lock(services, hosted)

            #expect(hosted.sheet == nil)
        }
    }

    /// The whole shell on a narrow window, past the welcome.
    private func withShell(_ body: (Hosted, AppServices, Seeded) async throws -> Void) async throws {
        try await withServices(preparing: { $0.onboardingComplete = true }) { services, seeded in
            let hosted = try Hosted(AppShell(), services: services, isCompact: true)
            defer { hosted.close() }
            // The shell opens the database again before it builds its tabs.
            try await hosted.settle()
            try await hosted.settle()
            try await body(hosted, services, seeded)
        }
    }

    // "Quiet" is Hidden.
    @Test(arguments: [("Open", true), ("Quiet", false)])
    func `A lock keeps a Settings collection editor only for an unprotected collection`(
        name: String, isKept: Bool
    ) async throws {
        try await withServices { services, _ in
            try await unlock(services)
            let editing = CollectionsView.EditorTarget(record: try box(named: name, services))
            let hosted = try Hosted(
                SettingsView(path: .constant([.collections]), editing: editing), services: services, isCompact: true)
            defer { hosted.close() }
            try await hosted.settle()
            try #require(hosted.sheetHolds(name))
            try await hosted.type("Typed")

            try await lock(services, hosted)

            #expect(hosted.sheetHolds("Typed") == isKept)
            #expect((hosted.sheet != nil) == isKept)
        }
    }

    @Test(arguments: ["App Settings", "Help", "About", "Backup & Restore", "Collections"])
    func `A lock returns Settings to its opening page only from Collections`(title: String) async throws {
        try await withShell { hosted, services, _ in
            try await unlock(services)
            try await hosted.showTab(4)
            try #require(try await hosted.tapRow(opening: title) != nil)

            try await lock(services, hosted)

            #expect(hosted.shownTitles.contains(title) == (title != "Collections"))
            if title == "Collections" {
                #expect(try !words(in: snapshot(hosted.window), hosted.window.bounds).contains("Quiet"))
            }
        }
    }

    @Test(arguments: [true, false])
    func `A tapped reminder's offer waits for a Prayer Time session or a sheet to close`(isSession: Bool)
        async throws
    {
        // Off, so the active shell raises no system permission alert on the simulator.
        try await withServices(preparing: {
            $0.onboardingComplete = true
            $0.allowNotifications = false
        }) { services, seeded in
            _ = try PrayerStore(database: services.database).create(
                PrayerDraft(
                    prayerCardId: seeded.card, title: "Due",
                    reminder: PrayerReminder(canNotify: true, frequency: .daily, hour: 9, minute: 0)),
                now: .now.addingTimeInterval(-2 * 86_400))
            // Its own handler, so the test host's shell takes nothing from it.
            let tap = NotificationTapHandler()
            let hosted = try Hosted(ShellHost(tap: tap), services: services, isCompact: true)
            defer { hosted.close() }
            try await hosted.settle()
            try await hosted.settle()
            if isSession {
                let items = try PrayerStore(database: services.database)
                    .prayers(segment: .active, isSessionUnlocked: false, includingArchivedCards: false)
                services.prayerSession = try PrayerSession(items: items, database: services.database)
            } else {
                hosted.window.rootViewController?.present(UIViewController(), animated: false)
            }
            try await hosted.settle()
            let session = services.prayerSession

            tap.hasPendingTap = true
            try await hosted.settle()
            try await hosted.settle()

            #expect(tap.hasPendingTap)
            #expect(!(hosted.sheet is UIAlertController))
            #expect(services.prayerSession === session)

            if isSession {
                services.prayerSession = nil
            } else {
                hosted.window.rootViewController?.dismiss(animated: false)
            }
            for _ in 0..<3 { try await hosted.settle() }

            #expect(!tap.hasPendingTap)
            #expect((hosted.sheet as? UIAlertController)?.title == "Prayer Time")
        }
    }

    @Test func `A tapped protected reminder opens its prayer on Home over the page there, and a lock closes it`()
        async throws
    {
        try await withServices(preparing: { $0.onboardingComplete = true }) { services, seeded in
            let tap = NotificationTapHandler()
            let hosted = try Hosted(ShellHost(tap: tap), services: services, isCompact: true)
            defer { hosted.close() }
            try await hosted.settle()
            try await hosted.settle()
            try #require(try await hosted.tapRow(opening: "Unanswered") != nil)
            let below = try #require(hosted.shownStackDepth)
            try await hosted.showTab(2)

            // The second tap finds the page already on top.
            for _ in 0..<2 {
                tap.tapped("\(seeded.protectedPrayer)")
                for _ in 0..<3 { try await hosted.settle() }
            }

            #expect(services.confidential.isUnlocked)
            #expect(hosted.selectedTabIndex == 0)
            #expect(hosted.sheet == nil)
            #expect(hosted.shownStackDepth == below + 1)
            // "Started" is on a prayer's page and on no list.
            #expect(try words(in: snapshot(hosted.window), hosted.window.bounds).contains("Started"))
            #expect(try words(in: snapshot(hosted.window), hosted.window.bounds).contains(protectedPrayerTitle))

            try await lock(services, hosted)

            #expect(hosted.shownStackDepth == below)
            #expect(hosted.shownTitles.contains("Unanswered"))
        }
    }

    @Test func `A tapped reminder asks to unlock only once the app is active`() async throws {
        try await withServices(preparing: { $0.onboardingComplete = true }) { services, seeded in
            let tap = NotificationTapHandler()
            let phase = Phase()
            phase.value = .inactive
            let hosted = try Hosted(ShellHost(tap: tap, phase: phase), services: services, isCompact: true)
            defer { hosted.close() }
            try await hosted.settle()
            try await hosted.settle()

            tap.tapped("\(seeded.protectedPrayer)")
            for _ in 0..<2 { try await hosted.settle() }

            #expect(tap.hasPendingTap)
            #expect(!services.confidential.isUnlocked)

            phase.value = .active
            for _ in 0..<3 { try await hosted.settle() }

            #expect(!tap.hasPendingTap)
            #expect(services.confidential.isUnlocked)
            #expect(hosted.shownStackDepth == 2)
        }
    }

    @Test func `A cancelled unlock from a tapped reminder changes no tab and opens no page`() async throws {
        try await withServices(preparing: { $0.onboardingComplete = true }, authStub: "cancel") { services, seeded in
            let tap = NotificationTapHandler()
            let hosted = try Hosted(ShellHost(tap: tap), services: services, isCompact: true)
            defer { hosted.close() }
            try await hosted.settle()
            try await hosted.settle()
            try await hosted.showTab(2)
            let titles = hosted.titles

            tap.tapped("\(seeded.protectedPrayer)")
            for _ in 0..<3 { try await hosted.settle() }

            #expect(!tap.hasPendingTap)
            #expect(!services.confidential.isUnlocked)
            #expect(hosted.selectedTabIndex == 2)
            #expect(hosted.sheet == nil)
            #expect(hosted.titles == titles)
        }
    }

    @Test func `A lock keeps an unprotected card page, its search and its scroll place`() async throws {
        try await withShell { hosted, services, _ in
            try await unlock(services)
            try await hosted.settle()
            try await hosted.showTab(1)
            try #require(try await hosted.tapRow(opening: "Open") != nil)
            try #require(try await hosted.tapRow(opening: plainTitle) != nil)
            try await hosted.search("Line", on: plainTitle)
            let scrolled = try await hosted.scrollLongList()
            try await hosted.showTab(0)

            try await lock(services, hosted)

            #expect(hosted.selectedTabIndex == 0)
            try await hosted.showTab(1)
            #expect(hosted.shownTitles.contains(plainTitle))
            #expect(hosted.searchText(on: plainTitle) == "Line")
            #expect(hosted.longListTopItem() == scrolled)
        }
    }

    @Test func `A lock closes a protected card's page on a tab that is not selected`() async throws {
        try await withShell { hosted, services, _ in
            try await unlock(services)
            try await hosted.settle()
            try await hosted.showTab(1)
            try #require(try await hosted.tapRow(opening: "Open") != nil)
            try #require(try await hosted.tapRow(opening: protectedTitle) != nil)
            try await hosted.showTab(0)

            try await lock(services, hosted)

            try await hosted.showTab(1)
            #expect(!hosted.titles.contains(protectedTitle))
            #expect(hosted.shownTitles.contains("Open"))
        }
    }

    // The session stays locked throughout, so only the count of locks can show that the app was left.
    @Test func `Leaving the app locked closes the page of a card that was since set to Locked`() async throws {
        try await withShell { hosted, services, seeded in
            try await hosted.showTab(1)
            try #require(try await hosted.tapRow(opening: "Open") != nil)
            try #require(try await hosted.tapRow(opening: plainTitle) != nil)
            let record = try card(seeded.card, services)
            try CardMutations(database: services.database, preferences: services.preferences).update(
                id: record.id,
                with: CardDraft(title: record.title, boxId: record.boxId ?? 0, protectionMode: .lockedVisible),
                now: .now, ownerVerified: false)

            try await lock(services, hosted)

            #expect(!hosted.titles.contains(plainTitle))
            #expect(hosted.shownTitles.contains("Open"))
        }
    }

    @Test func `A lock closes a protected prayer chosen on Prayers`() async throws {
        try await withShell { hosted, services, _ in
            try await unlock(services)
            try await hosted.settle()
            try await hosted.showTab(2)
            try await hosted.search(protectedPrayerTitle, on: "Prayers")
            let list = try #require(hosted.lists.first { $0.window != nil && $0.numberOfSections > 0 })
            try await hosted.tap(IndexPath(item: 0, section: 0), in: list)
            try #require(!hosted.shownTitles.contains("Prayers"))

            try await lock(services, hosted)

            #expect(hosted.shownTitles.contains("Prayers"))
        }
    }

    @Test(arguments: [false, true])
    func `A choose sheet drops a Hidden choice and its selection once locked`(showsTags: Bool) async throws {
        try await withServices { services, _ in
            _ = try addHiddenCard(services)
            try await unlock(services)
            let hosted = try Hosted(ChooseHost(showsTags: showsTags), services: services, isCompact: true)
            defer { hosted.close() }
            try await hosted.settle()
            @MainActor func list() throws -> UICollectionView {
                let sheet = try #require(hosted.sheet)
                return try #require(views(UICollectionView.self, in: sheet.view).first)
            }
            @MainActor func canStart() -> Bool? {
                hosted.sheet.flatMap { root in
                    controllers(under: root).lazy.compactMap { $0 as? UINavigationController }.first?
                        .topViewController?.navigationItem.trailingItemGroups.flatMap(\.barButtonItems).first?.isEnabled
                }
            }
            try #require(try list().numberOfItems(inSection: 0) == 2)
            try #require(canStart() == false)
            // The row is a button, which a list runs as its primary action.
            try list().delegate?.collectionView?(
                try list(), performPrimaryActionForItemAt: IndexPath(item: 1, section: 0))
            try await hosted.settle()
            try #require(canStart() == true)

            try await lock(services, hosted)

            #expect(try list().numberOfItems(inSection: 0) == 1)
            #expect(canStart() == false)
        }
    }

    @Test func `The card picker on screen lists no protected name once locked`() async throws {
        try await withServices { services, _ in
            try await unlock(services)
            let picker = NavigationStack {
                CardPickerView(database: services.database, selectedCardId: nil, onSelect: { _, _ in })
            }
            let hosted = try Hosted(picker, services: services, isCompact: true)
            defer { hosted.close() }
            try await hosted.settle()
            try #require(try words(in: snapshot(hosted.window), hosted.window.bounds).contains(protectedTitle))

            try await lock(services, hosted)

            #expect(try !words(in: snapshot(hosted.window), hosted.window.bounds).contains(protectedTitle))
            #expect(try words(in: snapshot(hosted.window), hosted.window.bounds).contains(plainTitle))
        }
    }

    @Test(arguments: [CardRowAction.moveTo, .delete])
    func `A lock closes a protected card's Move To sheet and Delete dialog`(action: CardRowAction) async throws {
        try await withServices { services, seeded in
            try await unlock(services)
            let item = try #require(
                try services.database.cardList(isSessionUnlocked: true).sections
                    .flatMap(\.cards).first { $0.card.id == seeded.protectedCard })
            let hosted = try Hosted(
                RowActionHost(item: item, action: action), services: services, isCompact: true)
            defer { hosted.close() }
            try await hosted.settle()
            try #require(hosted.sheet != nil)

            try await lock(services, hosted)

            #expect(hosted.sheet == nil)
        }
    }

    /// The whole shell, already active, reading hand-off files from a folder of its own.
    private func withHandOffShell(_ body: (Hosted, AppServices, URL) async throws -> Void) async throws {
        let folder = FileManager.default.temporaryDirectory
            .appendingPathComponent("HostedScreenTests-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: folder) }
        // Its own handler, so the test host's shell takes nothing from it.
        try await withServices(preparing: { $0.onboardingComplete = true }, inboundShare: InboundShareHandler()) {
            services, _ in
            let shell = AppShell(pendingImports: PendingImportReader(containerURL: { folder }))
                .environment(\.scenePhase, .active)
            let hosted = try Hosted(shell, services: services, isCompact: true)
            defer { hosted.close() }
            try await hosted.settle()
            try await hosted.settle()
            try await body(hosted, services, folder)
        }
    }

    private func handOff(_ text: String, by route: HandOff, to folder: URL, _ services: AppServices) async throws {
        switch route {
        case .shortcut:
            let intent = ImportTextIntent(
                writer: AppGroupWriter(containerURL: { folder }), handler: services.inboundShare)
            intent.sharedText = text
            _ = try await intent.perform()
        case .shareExtension:
            try #require(PendingImportWriter(containerURL: folder).write(text))
            services.inboundShare.handle(PendingImportWriter.hostURL)
        }
    }

    /// The prayers of each queued import.
    private func queuedPrayers(_ services: AppServices) -> [[String]] {
        services.inboundShare.queue.map { item in
            guard case .payload(.card(_, let prayers)) = item.content else { return [] }
            return prayers.map(\.title)
        }
    }

    @Test(arguments: HandOff.allCases)
    func `Text handed off while the app is active shows one import sheet`(route: HandOff) async throws {
        try await withHandOffShell { hosted, services, folder in
            try #require(hosted.sheet == nil)

            try await handOff("Pray for Ann", by: route, to: folder, services)
            try await hosted.settle()

            #expect(queuedPrayers(services) == [["Pray for Ann"]])
            #expect(hosted.sheet != nil)

            try await handOff("Pray for Ann", by: route, to: folder, services)
            try await hosted.settle()
            #expect(queuedPrayers(services) == [["Pray for Ann"]])

            try await handOff("Pray for Ben", by: route, to: folder, services)
            try await hosted.settle()
            #expect(queuedPrayers(services) == [["Pray for Ann"], ["Pray for Ben"]])

            services.inboundShare.dismissHead()
            try await hosted.settle()
            try await hosted.settle()
            #expect(hosted.sheet != nil)

            services.inboundShare.dismissHead()
            try await hosted.settle()
            #expect(hosted.sheet == nil)
        }
    }
}
