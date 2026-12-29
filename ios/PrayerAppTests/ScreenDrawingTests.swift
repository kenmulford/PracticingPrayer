import PrayerKit
import SwiftUI
import Testing
import UIKit
import UserNotifications
import Vision
@testable import PrayerApp

private let page = "EBE4D3"
private let paper = "FFFDF5"
private let selectedPaper = "E1E4D2"
private let border = "CFC5AC"
private let redRule = "CF5A52"
/// The accent color in light with increased contrast.
private let highContrastAccent = "415432"

private let appSourcePath = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent().deletingLastPathComponent().appendingPathComponent("PrayerApp")

/// A collection of a plain card with a long name, a short one and a locked one, each with one tagged prayer.
private struct Library {
    var box: Int64 = 0
    var card: Int64 = 0
    var tag: Int64 = 0
}

@MainActor
private func withLibrary(_ body: (AppServices, Library) async throws -> Void) async throws {
    try await withTemporaryServices(preparing: {
        $0.collectionsBannerDismissed = true
        $0.onboardingComplete = true
    }) { services in
        let database = services.database
        var library = Library()
        library.box = try makeCollection("Church", .unprotected, in: database)
        // A light color, so no dot reads as dark text.
        library.tag = try TagStore(database: database).createTag(name: "Family", color: "#FF8800", now: .now).id
        let cards = CardMutations(database: database, preferences: services.preferences)
        for (title, mode) in [
            ("Sarah Mitchell", CardProtectionMode.unprotected), ("Al", .unprotected), ("Secret", .lockedVisible),
        ] {
            let card = try cards.create(
                CardDraft(title: title, boxId: library.box, protectionMode: mode), now: .now)
            if title == "Sarah Mitchell" { library.card = card.id }
            _ = try PrayerStore(database: database)
                .create(PrayerDraft(prayerCardId: card.id, title: "Peace", tagIds: [library.tag]), now: .now)
        }
        try await body(services, library)
    }
}

private func lockSecondCard(at url: URL) throws {
    let database = try PrayerDatabase(path: url.path)
    try database.dbQueue.write { try $0.execute(sql: "UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 2") }
    try database.close()
}

/// Services over a database in its own folder, beside a kept file of 3 cards and 7 prayers when `hasKept`.
/// The kept file's second card, which has 2 prayers, is locked.
@MainActor
private func withKeptData(hasKept: Bool = true, _ body: (AppServices, GetBackFlow) async throws -> Void) async throws {
    let directory = FileManager.default.temporaryDirectory
        .appendingPathComponent("ScreenDrawingTests-\(UUID().uuidString)", isDirectory: true)
    try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
    defer { try? FileManager.default.removeItem(at: directory) }
    let fixtures = appSourcePath.deletingLastPathComponent().deletingLastPathComponent()
        .appendingPathComponent("contracts/db")
    let live = directory.appendingPathComponent("live.db")
    try FileManager.default.copyItem(at: fixtures.appendingPathComponent("fresh-install.db"), to: live)
    if hasKept {
        let kept = directory.appendingPathComponent("prayer_app_kept_a.db")
        try FileManager.default.copyItem(at: fixtures.appendingPathComponent("long-upgraded.db"), to: kept)
        try lockSecondCard(at: kept)
    }
    let services = AppServices(
        databasePath: live.path,
        authenticator: try #require(StubDeviceOwnerAuthenticator(environmentValue: "success")))
    await services.open()
    try #require(services.phase == .open)
    let flow = GetBackFlow(services: services)
    await flow.load()
    try await body(services, flow)
}

/// The Settings page of collections, with nothing open over it.
@MainActor
private var settingsCollections: CollectionsView {
    CollectionsView(editor: .constant(nil), deleteTarget: .constant(nil), revision: .constant(0))
}

@MainActor
private func controllers<T: UIViewController>(_ type: T.Type, in window: UIWindow) -> [T] {
    func under(_ controller: UIViewController) -> [UIViewController] {
        [controller] + controller.children.flatMap(under)
    }
    return window.rootViewController.map { under($0).compactMap { $0 as? T } } ?? []
}

/// The cells of each list on screen in window coordinates, top to bottom, the lists from the leading edge.
@MainActor
private func rows(in window: UIWindow) -> [[CGRect]] {
    views(UICollectionView.self, in: window)
        .map { list in
            list.visibleCells.compactMap { $0 as? UICollectionViewListCell }
                .map { $0.convert($0.bounds, to: window) }.sorted { $0.minY < $1.minY }
        }
        .filter { !$0.isEmpty }
        .sorted { $0[0].minX < $1[0].minX }
}

private func contains(_ image: UIImage, in rect: CGRect, where matches: (String) -> Bool) throws -> Bool {
    for y in stride(from: rect.minY + 0.5, to: rect.maxY, by: 1) {
        for x in stride(from: rect.minX + 0.5, to: rect.maxX, by: 1) where try matches(hex(of: image, at: CGPoint(x: x, y: y))) {
            return true
        }
    }
    return false
}

private func isDark(_ color: String) -> Bool {
    stride(from: 0, to: 6, by: 2).allSatisfy { offset in
        let start = color.index(color.startIndex, offsetBy: offset)
        return (Int(color[start..<color.index(start, offsetBy: 2)], radix: 16) ?? 255) < 0x30
    }
}

/// Every color drawn in `rect`, as `hex` reads one.
private func colors(in image: UIImage, _ rect: CGRect) throws -> Set<String> {
    let scaled = rect.applying(CGAffineTransform(scaleX: image.scale, y: image.scale))
    let data = try rgba(of: try #require(image.cgImage?.cropping(to: scaled)))
    let packed = Set(
        stride(from: 0, to: data.count, by: 4).map {
            UInt32(data[$0]) << 16 | UInt32(data[$0 + 1]) << 8 | UInt32(data[$0 + 2])
        })
    return Set(packed.map { String(format: "%06X", $0) })
}

/// The colors drawn in each row of the window's first list.
@MainActor
private func rowColors(in window: UIWindow) throws -> [Set<String>] {
    let image = snapshot(window)
    return try #require(rows(in: window).first).map { try colors(in: image, $0) }
}

/// The contrast ratio of two colors, by WCAG's relative luminance.
private func contrastRatio(_ first: String, _ second: String) -> Double {
    func luminance(_ color: String) -> Double {
        let value = Int(color, radix: 16) ?? 0
        let channels = [16, 8, 0].map { shift -> Double in
            let channel = Double((value >> shift) & 0xFF) / 255
            return channel <= 0.04045 ? channel / 12.92 : pow((channel + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * channels[0] + 0.7152 * channels[1] + 0.0722 * channels[2]
    }
    let (a, b) = (luminance(first), luminance(second))
    return (max(a, b) + 0.05) / (min(a, b) + 0.05)
}

/// The `ErrorRed` color set as a light or a dark window draws it.
private func errorRed(_ style: UIUserInterfaceStyle) -> String {
    style == .dark ? "FF8A80" : "B3261E"
}

private enum DestructiveButtonScreen: CaseIterable {
    case prayerPage, prayerEditor, tagEditor, cardEditor, collectionEditor, restore

    var title: String {
        switch self {
        case .prayerPage, .prayerEditor: "Delete Prayer"
        case .tagEditor: "Delete Tag"
        case .cardEditor: "Delete Card"
        case .collectionEditor: "Delete Collection"
        // Without the ellipsis, which Vision can read as periods.
        case .restore: "Restore from Backup"
        }
    }

    @MainActor
    func view(_ services: AppServices, _ library: Library) throws -> AnyView {
        let database = services.database
        let prayer = try #require(try PrayerStore(database: database).prayers(cardId: library.card).first).record.id
        switch self {
        case .prayerPage:
            return AnyView(
                NavigationStack {
                    PrayerDetailView(
                        prayerId: prayer, cardRoute: { CardsRoute.card(id: $0) }, openTag: { _ in }, onChange: {},
                        onClose: {})
                }
                .detailEditorSheets())
        case .prayerEditor:
            return AnyView(
                PrayerEditorView(
                    prayerId: prayer, database: database, preferences: services.preferences,
                    reminders: services.reminders))
        case .tagEditor:
            let tags = try TagStore(database: database).tags(isSessionUnlocked: false).map(\.tag)
            let tag = try #require(tags.first { $0.id == library.tag })
            return AnyView(TagEditorView(database: database, tag: tag))
        case .cardEditor:
            let cards = try database.cardList(isSessionUnlocked: false).sections.flatMap(\.cards).map(\.card)
            let card = try #require(cards.first { $0.id == library.card })
            return AnyView(
                CardEditorView(card: card, database: database, preferences: services.preferences, onFinish: { _ in }))
        case .collectionEditor:
            let boxes = try CollectionStore(database: database).collections()
            let box = try #require(boxes.first { $0.id == library.box })
            return AnyView(CollectionEditorView(database: database, collection: box, onFinish: {}))
        case .restore:
            return AnyView(Form { RestoreSection(flow: RestoreFlow(services: services)) })
        }
    }
}

/// The lines of text drawn in `rect`.
func words(in image: UIImage, _ rect: CGRect) throws -> String {
    let scaled = rect.applying(CGAffineTransform(scaleX: image.scale, y: image.scale))
    let cropped = try #require(image.cgImage?.cropping(to: scaled))
    let request = VNRecognizeTextRequest()
    request.usesLanguageCorrection = false
    try VNImageRequestHandler(cgImage: cropped).perform([request])
    return (request.results ?? []).compactMap { $0.topCandidates(1).first?.string }.joined(separator: " | ")
}

private enum RowScreen: CaseIterable { case collections, prayers, tags, tagPage }

private enum ChosenRowScreen: CaseIterable { case cardPicker, moveToCollection, scopeOption }

private struct Screen: View {
    let screen: RowScreen
    let tag: Int64
    @State private var cards: [CardsRoute] = []
    @State private var prayers: [PrayersRoute] = []
    @State private var tags: [TagsRoute]

    init(screen: RowScreen, tag: Int64, path: [TagsRoute] = []) {
        self.screen = screen
        self.tag = tag
        _tags = State(initialValue: path)
    }

    var body: some View {
        switch screen {
        case .collections: CardsView(path: $cards)
        case .prayers: PrayersView(path: $prayers)
        case .tags: TagsView(path: $tags)
        case .tagPage:
            NavigationStack {
                TagPrayersView(
                    tagId: tag, path: $tags, tagRoute: TagsRoute.tagPrayers(id:),
                    prayerRoute: TagsRoute.prayer(id:), onChange: {}, isBesideTags: true)
            }
            .detailEditorSheets()
        }
    }
}

private struct CollectionPage: View {
    let box: Int64
    var selection: CardsRoute?
    var isSelecting = false
    var selectedIds: Set<Int64> = []

    var body: some View {
        NavigationStack {
            CollectionCardsView(
                boxId: box, selection: .constant(selection), isSelecting: .constant(isSelecting),
                selectedIds: .constant(selectedIds), selectionOrder: .constant(Array(selectedIds)), revision: 0,
                onTap: {}, addCard: {}, onChange: {}, onRemoved: { _ in }, onMerged: { _, _ in },
                onEdit: { _ in }, onDelete: { _ in })
        }
        .detailEditorSheets()
    }
}

private enum TagPageOrigin: CaseIterable { case home, cards, prayers, overAnotherTag }

/// A screen with a tag's page already pushed on it.
private struct PushedTagPage: View {
    let origin: TagPageOrigin
    @State private var home: [HomeRoute]
    @State private var cards: [CardsRoute]
    @State private var prayers: [PrayersRoute]
    @State private var tags: [TagsRoute]

    init(origin: TagPageOrigin, tag: Int64, under: Int64) {
        self.origin = origin
        _home = State(initialValue: [.tagPrayers(id: tag)])
        _cards = State(initialValue: [.tagPrayers(id: tag)])
        _prayers = State(initialValue: [.tagPrayers(id: tag)])
        _tags = State(initialValue: [.tagPrayers(id: under), .openedTag(id: tag)])
    }

    var body: some View {
        switch origin {
        case .home:
            NavigationStack(path: $home) { HomeView(path: $home) }
                .detailEditorSheets()
        case .cards: CardsView(path: $cards)
        case .prayers: PrayersView(path: $prayers)
        case .overAnotherTag: TagsView(path: $tags)
        }
    }
}

@MainActor @Observable
private final class GroupedRowsModel {
    var rows = [0, 1, 2]
    let chosen: Int

    init(chosen: Int) {
        self.chosen = chosen
    }
}

/// One inset group of paper rows.
private struct GroupedRows: View {
    let model: GroupedRowsModel

    var body: some View {
        List {
            Section {
                ForEach(model.rows, id: \.self) { row in
                    Text(verbatim: "Row").paperRow(isSelected: row == model.chosen)
                }
            }
        }
        .listStyle(.insetGrouped)
        .pageColor()
    }
}

/// Where a title is drawn large, in window coordinates. A collapsed bar keeps the label and draws nothing there, so
/// the pixels are read too, unless an open tab sidebar lies over them.
@MainActor
private func largeTitle(
    _ text: String, reading: String? = nil, isCovered: Bool = false, in window: UIWindow,
    sourceLocation: SourceLocation = #_sourceLocation
) throws -> CGRect {
    let label = try #require(
        views(UILabel.self, in: window).first { $0.text == text && $0.font.pointSize > 30 },
        "no large \(text)", sourceLocation: sourceLocation)
    let frame = label.convert(label.bounds, to: window)
    // The system may hold the title in the list under the bar, so the bar is the one of the innermost stack.
    let bar = try #require(
        controllers(UINavigationController.self, in: window).last { label.isDescendant(of: $0.view) },
        sourceLocation: sourceLocation
    ).navigationBar
    // The bar's buttons are in its first 44 pt, and a large title has its own line under them.
    #expect(frame.minY >= bar.convert(bar.bounds, to: window).minY + 44, "\(text) \(frame)", sourceLocation: sourceLocation)
    if !isCovered {
        let drawn = try words(in: snapshot(window), frame.insetBy(dx: -4, dy: -4))
        #expect(drawn.contains(reading ?? text), "\(text) reads \(drawn) in \(frame)", sourceLocation: sourceLocation)
    }
    return frame
}

/// The stack whose page on screen has that title.
@MainActor
private func stack(titled title: String, in window: UIWindow) throws -> UINavigationController {
    try #require(
        controllers(UINavigationController.self, in: window)
            .first { $0.viewIfLoaded?.window != nil && $0.topViewController?.navigationItem.title == title })
}

/// Taps a row of the list on the page of that title.
@MainActor
private func choose(row: Int, onPage title: String, in window: UIWindow) async throws {
    let page = try #require(try stack(titled: title, in: window).topViewController)
    let list = try #require(views(UICollectionView.self, in: page.view).first)
    list.delegate?.collectionView?(list, didSelectItemAt: IndexPath(item: row, section: 0))
    try await pause()
}

/// The tag every library has beside its own.
private func otherTag(of library: Library, _ services: AppServices) throws -> Int64 {
    try #require(
        try TagStore(database: services.database).tags(isSessionUnlocked: false).first { $0.tag.id != library.tag }
    ).tag.id
}

/// The test iPad and a 13-inch one, each both ways up.
private nonisolated let iPadSizes = [
    CGSize(width: 820, height: 1180), CGSize(width: 1180, height: 820), CGSize(width: 1032, height: 1376),
    CGSize(width: 1376, height: 1032),
]

/// Light and dark, each on a row that is chosen and one that is not. One list, because a test takes only two.
private nonisolated let rowLooks = [UIUserInterfaceStyle.light, .dark].flatMap { style in
    [(style, false), (style, true)]
}

private nonisolated let defaultAndLargestText = [UIContentSizeCategory.large, .accessibilityExtraExtraExtraLarge]

@MainActor
@Suite(.serialized) struct ScreenDrawingTests {
    @Test(arguments: iPadSizes, [false, true])
    func `Tags and the chosen tag's page draw large titles on iPad`(size: CGSize, isSidebarOpen: Bool) async throws {
        try await withLibrary { services, _ in
            let window = try await show(
                AppShell(), services, width: size.width, height: size.height, sizeClass: .regular)
            defer { close(window) }
            try tabs(in: window).sidebar.isHidden = !isSidebarOpen
            try await pause()
            try await showTab(3, in: window)
            try await openLeadingColumn(in: window)
            // Held tall, an open sidebar lies over the tags column.
            let isCovered = isSidebarOpen && size.width < size.height
            _ = try largeTitle("Tags", isCovered: isCovered, in: window)

            // Family follows Recently Notified.
            try await choose(row: 1, onPage: "Tags", in: window)

            let title = try largeTitle("Tags", isCovered: isCovered, in: window)
            let isBeside = try splitView(in: window).displayMode == .oneBesideSecondary
            try await uncoverPage(in: window)
            // With the column away, the page starts under an open tab sidebar.
            let page = try largeTitle("Family", isCovered: isCovered && !isBeside, in: window)
            if isBeside { #expect(page.minX > title.maxX) }
        }
    }

    @Test(
        arguments: [CGSize(width: 820, height: 1180), CGSize(width: 1180, height: 820)], TagPageOrigin.allCases)
    fileprivate func `A pushed tag page draws its title large on iPad`(size: CGSize, origin: TagPageOrigin) async throws {
        try await withLibrary { services, library in
            let window = try await show(
                PushedTagPage(origin: origin, tag: library.tag, under: try otherTag(of: library, services)), services,
                width: size.width, height: size.height, sizeClass: .regular)
            defer { close(window) }
            try await pause()

            _ = try largeTitle("Family", in: window)
        }
    }

    @Test(arguments: TagPageOrigin.allCases)
    fileprivate func `A pushed tag page keeps an inline title on a compact width`(origin: TagPageOrigin) async throws {
        try await withLibrary { services, library in
            let window = try await show(
                PushedTagPage(origin: origin, tag: library.tag, under: try otherTag(of: library, services)), services)
            defer { close(window) }
            try await pause()

            let titles = views(UILabel.self, in: window).filter { $0.text == "Family" }.map(\.font.pointSize)
            #expect(!titles.isEmpty && titles.allSatisfy { $0 < 30 }, "\(titles)")
        }
    }

    @Test(arguments: [CGSize(width: 820, height: 1180), CGSize(width: 1376, height: 1032)])
    func `A long tag name stays a large title inside its column`(size: CGSize) async throws {
        try await withLibrary { services, _ in
            let name = "Neighbours and friends from the old street before the move"
            let tag = try TagStore(database: services.database).createTag(name: name, color: "#FF8800", now: .now).id
            let window = try await show(
                Screen(screen: .tags, tag: tag, path: [.tagPrayers(id: tag)]), services, width: size.width,
                height: size.height, sizeClass: .regular)
            defer { close(window) }
            try await uncoverPage(in: window)

            let title = try largeTitle(name, reading: "Neighbours", in: window)

            let page = try stack(titled: name, in: window)
            let column = page.view.convert(page.view.bounds, to: window)
            let bar = page.navigationBar.convert(page.navigationBar.bounds, to: window)
            let segments = try #require(views(UISegmentedControl.self, in: window).first)
            if try splitView(in: window).displayMode == .oneBesideSecondary {
                let tags = try stack(titled: "Tags", in: window)
                #expect(title.minX >= tags.view.convert(tags.view.bounds, to: window).maxX, "\(title)")
            }
            #expect(title.maxX <= column.maxX, "\(title) \(column)")
            // The bar's buttons are in its first 44 pt.
            #expect(title.minY >= bar.minY + 44, "\(title) \(bar)")
            #expect(title.maxY <= segments.convert(segments.bounds, to: window).minY, "\(title)")
        }
    }

    @Test func `Turning the window keeps the large titles`() async throws {
        try await withLibrary { services, _ in
            let window = try await show(AppShell(), services, width: 820, height: 1180, sizeClass: .regular)
            defer { close(window) }
            try tabs(in: window).sidebar.isHidden = true
            try await showTab(3, in: window)
            try await openLeadingColumn(in: window)
            try await choose(row: 1, onPage: "Tags", in: window)

            for size in [CGSize(width: 1180, height: 820), CGSize(width: 820, height: 1180)] {
                window.frame.size = size
                try await pause()
                try await openLeadingColumn(in: window)

                _ = try largeTitle("Tags", in: window)
                try await uncoverPage(in: window)
                _ = try largeTitle("Family", in: window)
            }
        }
    }

    @Test func `A scrolled tag page keeps its place when it comes back and when the window turns`() async throws {
        try await withLibrary { services, library in
            for number in 1...30 {
                _ = try PrayerStore(database: services.database)
                    .create(
                        PrayerDraft(prayerCardId: library.card, title: "Line \(number)", tagIds: [library.tag]),
                        now: .now)
            }
            let window = try await show(AppShell(), services, width: 1180, height: 820, sizeClass: .regular)
            defer { close(window) }
            try tabs(in: window).sidebar.isHidden = true
            try await showTab(3, in: window)
            try await choose(row: 1, onPage: "Tags", in: window)
            let page = try #require(try stack(titled: "Family", in: window).topViewController)
            let list = try #require(views(UICollectionView.self, in: page.view).first)
            list.scrollToItem(at: IndexPath(item: 15, section: 0), at: .top, animated: false)
            try await pause()
            let scrolled = try #require(list.topVisibleItem)
            try #require(scrolled.item > 5)

            try await showTab(0, in: window)
            try await showTab(3, in: window)
            #expect(list.topVisibleItem == scrolled)

            window.frame.size = CGSize(width: 1376, height: 1032)
            try await pause()
            #expect(list.topVisibleItem == scrolled)
            // A bar with room for the large title is over 100 pt tall, and would lie over the scrolled list.
            #expect(try stack(titled: "Family", in: window).navigationBar.frame.height < 100)
        }
    }

    @Test(arguments: [CGSize(width: 1180, height: 820), CGSize(width: 1376, height: 1032)])
    func `Cards draws its Collections title large held wide`(size: CGSize) async throws {
        try await withLibrary { services, _ in
            let window = try await show(
                AppShell(), services, width: size.width, height: size.height, sizeClass: .regular)
            defer { close(window) }
            try tabs(in: window).sidebar.isHidden = true
            try await showTab(1, in: window)

            _ = try largeTitle("Collections", in: window)
        }
    }

    // At 820 pt the collections column is closed until it is asked for.
    @Test(arguments: [CGSize(width: 820, height: 1180), CGSize(width: 1032, height: 1376)])
    func `Cards draws its Collections title whole at the largest size`(size: CGSize) async throws {
        try await withLibrary { services, _ in
            let window = try await show(
                AppShell(), services, width: size.width, height: size.height, sizeClass: .regular,
                textSize: .accessibilityExtraExtraExtraLarge)
            defer { close(window) }
            try tabs(in: window).sidebar.isHidden = true
            try await showTab(1, in: window)
            if size.width < 1032 {
                try #require(controllers(UISplitViewController.self, in: window).first).show(.primary)
                try await pause()
            }

            let title = try largeTitle("Collections", in: window)

            let column = try stack(titled: "Collections", in: window)
            let field = try #require(views(UISearchBar.self, in: window).first { $0.window != nil })
            #expect(title.maxX <= column.view.convert(column.view.bounds, to: window).maxX, "\(title)")
            #expect(title.maxY <= field.convert(field.bounds, to: window).minY, "\(title)")
            if size.width >= 1032 {
                let split = try #require(controllers(UISplitViewController.self, in: window).first)
                #expect(split.displayMode == .twoBesideSecondary)
            }
        }
    }

    // 820 pt is the test iPad held upright, where the cards column is the middle one and the Collections column is
    // closed. The only card is loose, so Loose Cards is the collection the app chooses.
    @Test(arguments: [UIUserInterfaceStyle.light, .dark])
    func `Cards draws its chosen collection's title whole at the largest size`(style: UIUserInterfaceStyle) async throws {
        try await withTemporaryServices(preparing: {
            $0.collectionsBannerDismissed = true
            $0.onboardingComplete = true
        }) { services in
            _ = try CardMutations(database: services.database, preferences: services.preferences)
                .create(CardDraft(title: "Al"), now: .now)
            let window = try await show(
                AppShell(), services, width: 820, height: 1180, sizeClass: .regular,
                textSize: .accessibilityExtraExtraExtraLarge, style: style)
            defer { close(window) }
            try tabs(in: window).sidebar.isHidden = true
            try await showTab(1, in: window)
            // A hosted split view this narrow can start with the cards column closed too.
            let split = try splitView(in: window)
            if split.displayMode == .secondaryOnly {
                split.show(.supplementary)
                try await pause()
            }

            let title = try largeTitle("Loose Cards", in: window)

            let column = try stack(titled: "Loose Cards", in: window)
            #expect(title.maxX <= column.view.convert(column.view.bounds, to: window).maxX, "\(title)")
        }
    }

    @Test(arguments: [false, true])
    func `A collection's cards are drawn as index cards`(isSelecting: Bool) async throws {
        try await withLibrary { services, library in
            let cards = try #require(
                try services.database.cardList(isSessionUnlocked: false).sections.first { $0.boxId == library.box }
            ).cards
            let chosen = try #require(cards.firstIndex { $0.card.id == library.card })
            let window = try await show(
                CollectionPage(
                    box: library.box, selection: isSelecting ? nil : .card(id: library.card),
                    isSelecting: isSelecting, selectedIds: isSelecting ? [library.card] : []),
                services)
            defer { close(window) }
            let frames = try #require(rows(in: window).first)
            try #require(frames.count == cards.count)
            let image = snapshot(window)

            for (index, frame) in frames.enumerated() {
                #expect(abs(frame.minX - 16) < 0.5 && abs(frame.width - 408) < 0.5)
                // Read at the trailing edge, because in select mode the circle leads the card.
                #expect(
                    try hex(of: image, at: CGPoint(x: frame.maxX - 6, y: frame.minY + 6))
                        == (index == chosen ? selectedPaper : paper))
                #expect(try hex(of: image, at: CGPoint(x: frame.maxX - 0.7, y: frame.midY)) == border)
                if index == chosen && !isSelecting {
                    let title = CGRect(x: frame.minX + 18, y: frame.minY + 14, width: 120, height: 20)
                    #expect(try contains(image, in: title, where: isDark), "the name stays dark")
                }
                #expect(try hex(of: image, at: CGPoint(x: frame.maxX - 0.3, y: frame.minY + 0.3)) == page)
                let edge = CGRect(x: frame.maxX - 4, y: frame.minY, width: 1, height: frame.height)
                #expect(try contains(image, in: edge) { $0 == redRule }, "the rule reaches the card's border")
            }
            for (card, next) in zip(frames, frames.dropFirst()) {
                #expect(abs(next.minY - card.maxY - 14) < 0.5)
            }
        }
    }

    // A sidebar over the column and a Duo's side rail are safe areas at the side.
    @Test(arguments: [(CGFloat(280), CGFloat(0)), (0, 80)])
    func `Cards and a tag page's rows stay 16 pt inside a side safe area`(left: CGFloat, right: CGFloat) async throws {
        try await withLibrary { services, library in
            let safeArea = UIEdgeInsets(top: 0, left: left, bottom: 0, right: right)
            for view in [
                AnyView(CollectionPage(box: library.box)), AnyView(Screen(screen: .tagPage, tag: library.tag)),
            ] {
                let window = try await show(view, services, width: 1000, height: 800, safeArea: safeArea)
                defer { close(window) }
                let frames = try #require(rows(in: window).first)

                for frame in frames {
                    #expect(frame.minX >= left + 15.5, "\(frame)")
                    #expect(frame.maxX <= 1000 - right - 15.5, "\(frame)")
                    #expect(abs((frame.minX - left) - (1000 - right - frame.maxX)) < 1, "\(frame)")
                }
            }
        }
    }

    @Test(arguments: RowScreen.allCases)
    fileprivate func `A screen's rows are on card paper`(screen: RowScreen) async throws {
        try await withLibrary { services, library in
            let window = try await show(Screen(screen: screen, tag: library.tag), services)
            defer { close(window) }
            let frames = try #require(rows(in: window).first)
            let image = snapshot(window)

            for frame in frames {
                #expect(try hex(of: image, at: CGPoint(x: frame.minX + 6, y: frame.midY)) == paper)
            }
        }
    }

    @Test(arguments: [RowScreen.collections, .prayers, .tags])
    fileprivate func `The chosen row of a leading column is on selected paper`(screen: RowScreen) async throws {
        try await withLibrary { services, library in
            let window = try await showColumns(screen, services, library)
            defer { close(window) }
            if screen != .collections { try await chooseLeading(row: 0, in: window) }
            let columns = rows(in: window)
            let leading = try #require(columns.first)
            let image = snapshot(window)

            let colors = try leading.map { try hex(of: image, at: CGPoint(x: $0.minX + 6, y: $0.midY)) }
            #expect(colors.filter { $0 == selectedPaper }.count == 1, "\(colors)")
            #expect(colors.filter { $0 == paper }.count == colors.count - 1, "\(colors)")
            for (frame, color) in zip(leading, colors) where color == selectedPaper {
                #expect(try contains(image, in: frame.insetBy(dx: 30, dy: 4), where: isDark), "the text stays dark")
            }
            if screen == .prayers {
                for frame in leading {
                    let arrow = CGRect(x: frame.maxX - 28, y: frame.midY - 8, width: 20, height: 16)
                    #expect(try contains(image, in: arrow) { $0 != paper && $0 != selectedPaper }, "a row has its arrow")
                }
            }
            if screen == .tags {
                for frame in columns.dropFirst().joined() {
                    #expect(try hex(of: image, at: CGPoint(x: frame.minX + 6, y: frame.midY)) == paper)
                }
            }
        }
    }

    @Test(arguments: [RowScreen.collections, .prayers, .tags])
    fileprivate func `With increased contrast the chosen row of a leading column has an accent border`(
        screen: RowScreen
    ) async throws {
        try await withLibrary { services, library in
            let window = try await showColumns(screen, services, library, contrast: .high)
            defer { close(window) }
            if screen != .collections { try await chooseLeading(row: 0, in: window) }
            let columns = rows(in: window)
            let leading = try #require(columns.first)
            let image = snapshot(window)

            let edges = try leading.map { try hex(of: image, at: CGPoint(x: $0.minX + 1, y: $0.midY)) }
            #expect(edges.filter { $0 == highContrastAccent }.count == 1, "\(edges)")
            #expect(edges.filter { $0 == paper }.count == edges.count - 1, "\(edges)")
            for (frame, edge) in zip(leading, edges) where edge == highContrastAccent {
                #expect(try hex(of: image, at: CGPoint(x: frame.maxX - 1, y: frame.midY)) == highContrastAccent)
                #expect(try hex(of: image, at: CGPoint(x: frame.minX + 3, y: frame.midY)) == selectedPaper)
            }
            for frame in columns.dropFirst().joined() {
                #expect(try hex(of: image, at: CGPoint(x: frame.minX + 1, y: frame.midY)) != highContrastAccent)
            }
        }
    }

    // A list with no selection, because a tab's chosen row can also wear the system's focus ring over its corners.
    @Test(arguments: 0..<3)
    func `A chosen row's accent border follows its group's corners`(chosen: Int) async throws {
        try await withLibrary { services, _ in
            let window = try await show(GroupedRows(model: GroupedRowsModel(chosen: chosen)), services, contrast: .high)
            defer { close(window) }
            let frames = try #require(rows(in: window).first)
            try #require(frames.count == 3)

            try expectBorder(around: frames[chosen], isFirst: chosen == 0, isLast: chosen == 2, in: snapshot(window))
        }
    }

    @Test func `A chosen row that becomes the first of its group takes its corners`() async throws {
        try await withLibrary { services, _ in
            let model = GroupedRowsModel(chosen: 1)
            let window = try await show(GroupedRows(model: model), services, contrast: .high)
            defer { close(window) }

            model.rows.removeFirst()
            try await pause()

            let frames = try #require(rows(in: window).first)
            try #require(frames.count == 2)
            try expectBorder(around: frames[0], isFirst: true, isLast: false, in: snapshot(window))
        }
    }

    @Test func `Turning Increase Contrast on and off redraws the chosen row`() async throws {
        try await withLibrary { services, _ in
            let window = try await show(GroupedRows(model: GroupedRowsModel(chosen: 1)), services)
            defer { close(window) }
            let frame = try #require(rows(in: window).first)[1]
            let edge = CGPoint(x: frame.minX + 1, y: frame.midY)
            let root = try #require(window.rootViewController)
            #expect(try hex(of: snapshot(window), at: edge) == selectedPaper)

            root.traitOverrides.accessibilityContrast = .high
            try await pause()
            #expect(try hex(of: snapshot(window), at: edge) == highContrastAccent)

            root.traitOverrides.accessibilityContrast = .normal
            try await pause()
            #expect(try hex(of: snapshot(window), at: edge) == selectedPaper)
        }
    }

    private func expectBorder(
        around frame: CGRect, isFirst: Bool, isLast: Bool, in image: UIImage,
        sourceLocation: SourceLocation = #_sourceLocation
    ) throws {
        for (corner, x, y) in [
            (CGPoint(x: frame.minX, y: frame.minY), 1.0, 1.0),
            (CGPoint(x: frame.maxX, y: frame.minY), -1.0, 1.0),
            (CGPoint(x: frame.minX, y: frame.maxY), 1.0, -1.0),
            (CGPoint(x: frame.maxX, y: frame.maxY), -1.0, -1.0),
        ] {
            let isRounded = isFirst && y > 0 || isLast && y < 0
            // The half point pixel `step` in from the corner. A point between pixels would read a blend of two.
            func color(_ step: CGFloat) throws -> String {
                try hex(
                    of: image,
                    at: CGPoint(
                        x: corner.x + x * step - (x < 0 ? 0.5 : 0), y: corner.y + y * step - (y < 0 ? 0.5 : 0)))
            }
            #expect(
                try color(0) == (isRounded ? page : highContrastAccent), "\(corner)", sourceLocation: sourceLocation)
            // Going in from the corner, the border comes before the row's paper with no gap between them.
            let first = try stride(from: 0, to: 30, by: 0.5).lazy.map(color)
                .first { $0 == highContrastAccent || $0 == selectedPaper }
            #expect(first == highContrastAccent, "\(corner)", sourceLocation: sourceLocation)
        }
    }

    /// A screen as wide as an iPad held wide, with its leading column open.
    private func showColumns(
        _ screen: RowScreen, _ services: AppServices, _ library: Library, contrast: UIAccessibilityContrast? = nil
    ) async throws -> UIWindow {
        let window = try await show(
            Screen(screen: screen, tag: library.tag), services, width: 1180, height: 820, sizeClass: .regular,
            contrast: contrast)
        // The test simulator's scene is portrait, where Prayers starts with its leading column closed.
        if screen == .prayers {
            try #require(controllers(UISplitViewController.self, in: window).first).show(.primary)
            try await pause()
        }
        return window
    }

    private func chooseLeading(row: Int, in window: UIWindow) async throws {
        let list = try #require(
            views(UICollectionView.self, in: window).filter { !$0.visibleCells.isEmpty }
                .min { $0.convert($0.bounds, to: window).minX < $1.convert($1.bounds, to: window).minX })
        list.delegate?.collectionView?(list, didSelectItemAt: IndexPath(item: row, section: 0))
        try await pause()
    }

    @Test(arguments: [(RowScreen.prayers, "Prayer Time"), (.tagPage, "Edit")])
    fileprivate func `A toolbar button shows its symbol and keeps its title`(screen: RowScreen, title: String) async throws {
        try await withLibrary { services, library in
            let window = try await show(Screen(screen: screen, tag: library.tag), services)
            defer { close(window) }

            try expectSymbol(title, in: window)
        }
    }

    @Test func `A collection's Pray shows its symbol and keeps its title`() async throws {
        try await withLibrary { services, library in
            let window = try await show(CollectionPage(box: library.box), services)
            defer { close(window) }

            try expectSymbol("Pray", in: window)
        }
    }

    private func expectSymbol(
        _ title: String, in window: UIWindow, sourceLocation: SourceLocation = #_sourceLocation
    ) throws {
        let bars = controllers(UINavigationController.self, in: window)
        let item = try #require(
            bars.compactMap { $0.topViewController?.navigationItem }
                .flatMap { $0.trailingItemGroups.flatMap(\.barButtonItems) }
                .first { $0.title == title },
            sourceLocation: sourceLocation)
        #expect(item.image != nil, sourceLocation: sourceLocation)
        let drawn = bars.flatMap { views(UILabel.self, in: $0.navigationBar) }.compactMap(\.text)
        #expect(!drawn.contains(title), sourceLocation: sourceLocation)
    }

    @Test(arguments: ["Select a Tag", "Back"])
    func `The string catalog holds a key`(key: String) throws {
        let data = try Data(contentsOf: appSourcePath.appendingPathComponent("Localizable.xcstrings"))
        let catalog = try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])

        #expect((catalog["strings"] as? [String: Any])?[key] != nil)
    }

    // 300 pt is the collections column of a 13-inch iPad in portrait.
    @Test(arguments: [CGFloat(300), 440])
    func `A collection's row keeps its name whole at the largest size`(width: CGFloat) async throws {
        try await withLibrary { services, library in
            let window = try await show(
                Screen(screen: .collections, tag: library.tag), services, width: width, height: 1376,
                textSize: .accessibilityExtraExtraExtraLarge)
            defer { close(window) }
            let frames = try #require(rows(in: window).first)
            let image = snapshot(window)

            let drawn = try frames.map { try words(in: image, $0) }

            #expect(drawn.contains { $0.contains("Church") && $0.contains("3 cards") }, "\(drawn)")
            // No count is asserted, because Vision reads this row's zero as a letter.
            #expect(drawn.contains { $0.contains("Archived") && $0.contains("cards") }, "\(drawn)")
        }
    }

    @Test(arguments: [false, true])
    func `A Settings page stops at 700 pt on a wider window`(isBackup: Bool) async throws {
        try await withLibrary { services, _ in
            let window =
                if isBackup {
                    try await show(
                        NavigationStack { BackupRestoreView(flow: nil, restore: nil) }, services, width: 1032,
                        height: 1376, sizeClass: .regular)
                } else {
                    try await show(
                        NavigationStack { settingsCollections }, services, width: 1032, height: 1376,
                        sizeClass: .regular)
                }
            defer { close(window) }

            let frames = try #require(rows(in: window).first)

            #expect(frames.allSatisfy { $0.width <= 700 && abs($0.midX - 516) < 1 }, "\(frames)")
        }
    }

    @Test(arguments: [false, true])
    func `Kept data is listed under Restore only when there is some`(hasKept: Bool) async throws {
        try await withKeptData(hasKept: hasKept) { services, flow in
            let window = try await show(
                NavigationStack { BackupRestoreView(flow: nil, restore: nil, getBack: flow) }, services)
            defer { close(window) }

            let drawn = try words(in: snapshot(window), window.bounds)

            #expect(drawn.contains("Earlier data found") == hasKept, "\(drawn)")
            #expect(drawn.contains("Get Back") == hasKept, "\(drawn)")
            #expect(drawn.contains("Older data kept") == hasKept, "\(drawn)")
        }
    }

    @Test(arguments: [false, true])
    func `Back Up Now and Restore wait while a get-back runs`(isGettingBack: Bool) async throws {
        try await withKeptData { services, flow in
            if isGettingBack { flow.start(try #require(flow.files?.first)) }
            let window = try await show(
                NavigationStack {
                    BackupRestoreView(
                        flow: BackupExportFlow(database: services.database), restore: RestoreFlow(services: services),
                        getBack: flow)
                }, services)
            defer { close(window) }
            let frames = try #require(rows(in: window).first)
            let image = snapshot(window)

            for (title, color) in [("Back Up Now", RowColors(.light).accent), ("Restore from Backup", errorRed(.light))] {
                let row = try #require(try frames.first { try words(in: image, $0).contains(title) })
                // A disabled label keeps its icon's tint, so only the title's side of the row is read.
                let drawn = try colors(in: image, row.divided(atDistance: 55, from: .minXEdge).remainder)
                #expect(drawn.contains(color) != isGettingBack, "\(title) \(drawn.sorted())")
            }
        }
    }

    @Test func `A kept row's counts change as the app is unlocked and locked with the page open`() async throws {
        try await withKeptData { services, flow in
            let window = try await show(
                NavigationStack { BackupRestoreView(flow: nil, restore: nil, getBack: flow) }, services)
            defer { close(window) }
            let locked = try words(in: snapshot(window), window.bounds)
            #expect(locked.contains("2 cards, 5 prayers"), "\(locked)")

            #expect(await services.confidential.authenticate(reason: "Show confidential cards"))
            try await pause()
            let unlocked = try words(in: snapshot(window), window.bounds)
            #expect(unlocked.contains("3 cards, 7 prayers"), "\(unlocked)")

            services.confidential.relock()
            try await pause()
            let relocked = try words(in: snapshot(window), window.bounds)
            #expect(relocked.contains("2 cards, 5 prayers"), "\(relocked)")
        }
    }

    // 320 pt is the narrowest iPhone window.
    @Test func `A kept row keeps its counts and button whole at the largest size`() async throws {
        try await withKeptData { services, flow in
            let window = try await show(
                NavigationStack { BackupRestoreView(flow: nil, restore: nil, getBack: flow) }, services, width: 320,
                height: 2400, textSize: .accessibilityExtraExtraExtraLarge)
            defer { close(window) }

            let drawn = try words(in: snapshot(window), window.bounds).replacingOccurrences(of: " | ", with: " ")

            #expect(drawn.contains("2 cards, 5 prayers"), "\(drawn)")
            #expect(drawn.contains("Get Back"), "\(drawn)")
            #expect(!drawn.contains("…"), "\(drawn)")
        }
    }

    // 320 pt is the narrowest iPhone window.
    @Test func `A Settings collection's row keeps its name whole at the largest size`() async throws {
        try await withLibrary { services, _ in
            let window = try await show(
                NavigationStack { settingsCollections }, services, width: 320, height: 1376,
                textSize: .accessibilityExtraExtraExtraLarge)
            defer { close(window) }
            let frames = try #require(rows(in: window).first)
            let image = snapshot(window)

            let drawn = try frames.map { try words(in: image, $0) }

            #expect(drawn.contains { $0.contains("Church") && $0.contains("3 cards") }, "\(drawn)")
        }
    }

    @Test func `A card's result row counts its prayer in words at the largest size`() async throws {
        try await withLibrary { services, _ in
            let items = try services.database.cardList(isSessionUnlocked: false).sections.flatMap(\.cards)
            let window = try await show(
                List(items, id: \.card.id) { CardRow(item: $0) }, services, height: 1376,
                textSize: .accessibilityExtraExtraExtraLarge)
            defer { close(window) }
            let frames = try #require(rows(in: window).first)
            let image = snapshot(window)

            let drawn = try frames.map { try words(in: image, $0) }

            #expect(drawn.contains { $0.contains("Mitchell") && $0.contains("1 prayer") }, "\(drawn)")
            #expect(drawn.contains { $0.contains("Protected") && !$0.contains("prayer") }, "\(drawn)")
        }
    }

    @Test func `An answered prayer's row keeps its names whole and draws its date at the largest size`() async throws {
        try await withLibrary { services, library in
            let store = PrayerStore(database: services.database)
            let id = try store.create(PrayerDraft(prayerCardId: library.card, title: "Graduation"), now: .now)
            let day = try #require(Calendar.current.date(from: DateComponents(year: 2025, month: 6, day: 15)))
            try store.markAnswered(id: id, on: day, now: .now)
            let item = try #require(try store.prayers(cardId: library.card).first { $0.record.id == id })
            let window = try await show(
                List { PrayerListRow(prayer: item.record, cardTitle: item.cardTitle, isImported: false) }, services,
                height: 1376, textSize: .accessibilityExtraExtraExtraLarge)
            defer { close(window) }
            let frame = try #require(rows(in: window).first?.first)

            let drawn = try words(in: snapshot(window), frame)

            for word in ["Graduation", "Mitchell", "2025"] {
                #expect(drawn.contains(word), "\(drawn)")
            }
        }
    }

    // 370 pt is the cards column of a 13-inch iPad in portrait.
    @Test func `A card's name wraps at the largest size`() async throws {
        try await withLibrary { services, library in
            let window = try await show(
                CollectionPage(box: library.box), services, width: 370, height: 1376,
                textSize: .accessibilityExtraExtraExtraLarge)
            defer { close(window) }
            let frames = try #require(rows(in: window).first)
            let image = snapshot(window)

            let drawn = try frames.map { try words(in: image, $0) }

            #expect(drawn.contains { $0.contains("Sarah") && $0.contains("Mitchell") }, "\(drawn)")
        }
    }

    // 1032 and 1376 pt are the widths of a 13-inch iPad.
    @Test(arguments: [CGSize(width: 1032, height: 1376), CGSize(width: 1376, height: 1032)])
    func `Cards shows its three columns side by side`(size: CGSize) async throws {
        try await withLibrary { services, library in
            let window = try await show(
                Screen(screen: .collections, tag: library.tag), services, width: size.width, height: size.height,
                sizeClass: .regular)
            defer { close(window) }
            try await pause()

            let split = try #require(controllers(UISplitViewController.self, in: window).first)

            #expect(split.displayMode == .twoBesideSecondary)
        }
    }

    @Test(arguments: rowLooks, defaultAndLargestText)
    func `A favorite card's row draws the app's star`(
        look: (style: UIUserInterfaceStyle, isChosen: Bool), textSize: UIContentSizeCategory
    ) async throws {
        try await withLibrary { services, library in
            let mutations = CardMutations(database: services.database, preferences: services.preferences)
            let cards = { try services.database.cardList(isSessionUnlocked: false).sections.flatMap(\.cards) }
            let locked = try #require(try cards().first { $0.isMasked })
            for id in [library.card, locked.card.id] { try mutations.setFavorite(id: id, true, now: .now) }
            let items = try cards()
            let expected = RowColors(look.style)
            let window = try await show(
                List(items, id: \.card.id) { CardRow(item: $0).paperRow(isSelected: look.isChosen) }, services,
                height: 1376, textSize: textSize, style: look.style)
            defer { close(window) }
            let drawn = try rowColors(in: window)

            #expect(drawn.count == items.count)
            #expect(drawn.filter { $0.contains(expected.star) }.count == 2)
            #expect(drawn.allSatisfy { $0.contains(expected.secondary) })
        }
    }

    @Test(arguments: rowLooks, defaultAndLargestText)
    func `An answered prayer's checkmark is the accent color`(
        look: (style: UIUserInterfaceStyle, isChosen: Bool), textSize: UIContentSizeCategory
    ) async throws {
        try await withLibrary { services, library in
            let store = PrayerStore(database: services.database)
            let id = try store.create(PrayerDraft(prayerCardId: library.card, title: "Graduation"), now: .now)
            try store.markAnswered(id: id, now: .now)
            let item = try #require(try store.prayers(cardId: library.card).first { $0.record.id == id })
            let expected = RowColors(look.style)
            let window = try await show(
                List {
                    PrayerListRow(prayer: item.record, cardTitle: item.cardTitle, isImported: false)
                        .paperRow(isSelected: look.isChosen)
                    PrayerRow(prayer: item.record).paperRow(isSelected: look.isChosen)
                }, services, height: 1376, textSize: textSize, style: look.style)
            defer { close(window) }
            let drawn = try rowColors(in: window)

            #expect(drawn.count == 2)
            #expect(drawn.allSatisfy { $0.contains(expected.accent) })
            #expect(drawn.allSatisfy { $0.contains(expected.secondary) })
        }
    }

    @Test(arguments: [false, true])
    func `Settings collections draw their gray text in the app's secondary text`(isEmpty: Bool) async throws {
        try await withLibrary { services, library in
            if isEmpty {
                try CollectionStore(database: services.database)
                    .delete(id: library.box, option: .deleteAll, ownerVerified: true)
            }
            let window = try await show(NavigationStack { settingsCollections }, services)
            defer { close(window) }
            var drawn = try rowColors(in: window)
            // The Add Collection button under "No Collections Yet" has no gray text.
            if isEmpty { drawn.removeLast() }

            #expect(drawn.count >= 2)
            #expect(drawn.allSatisfy { $0.contains(RowColors(.light).secondary) })
        }
    }

    @Test func `A card's preview draws its prayers in the app's secondary text`() async throws {
        try await withLibrary { services, _ in
            let window = try await show(CardRowPreview(title: "Mitchell", prayerTitles: ["Peace"]), services)
            defer { close(window) }

            #expect(try colors(in: snapshot(window), window.bounds).contains(RowColors(.light).secondary))
        }
    }

    @Test(arguments: [UIUserInterfaceStyle.light, .dark])
    func `Checking I Prayed recolors the hands and adds a check without moving the words`(
        style: UIUserInterfaceStyle
    ) async throws {
        var images: [UIImage] = []
        for isChecked in [false, true] {
            let box = Toggle("I Prayed", isOn: .constant(isChecked))
                .toggleStyle(
                    IndexCardCheckboxStyle(size: IndexCardStackSize(card: .zero, isLarge: false), line: 28))
            let window = try await show(box, style: style)
            defer { close(window) }
            images.append(snapshot(window))
        }
        let unchecked = images[0]
        let checked = images[1]
        let drawn = try #require(unchecked.cgImage)
        let data = try rgba(of: drawn)
        let accent = RowColors(style).accent
        // Not checked, only the words are in the accent color, so its leftmost pixel is where they start.
        let columns = stride(from: 0, to: data.count, by: 4)
            .filter { String(format: "%02X%02X%02X", data[$0], data[$0 + 1], data[$0 + 2]) == accent }
            .map { $0 / 4 % drawn.width }
        let wordsStart = CGFloat(try #require(columns.min())) / unchecked.scale
        let (mark, words) = CGRect(origin: .zero, size: unchecked.size)
            .divided(atDistance: wordsStart, from: .minXEdge)

        #expect(try colors(in: unchecked, mark).contains(RowColors(style).secondary))
        #expect(try colors(in: checked, mark).contains(accent))
        #expect(try colors(in: checked, mark).contains(RowColors(style).secondary) == false)
        let scale = CGAffineTransform(scaleX: unchecked.scale, y: unchecked.scale)
        let uncheckedWords = try rgba(of: try #require(drawn.cropping(to: words.applying(scale))))
        let checkedWords = try rgba(of: try #require(checked.cgImage?.cropping(to: words.applying(scale))))
        #expect(uncheckedWords == checkedWords)
    }

    @Test func `A card's preview with too little room keeps its name and leaves out the last prayers`() async throws {
        try await withLibrary { services, _ in
            let prayers = [
                "Peace", "Healing", "Wisdom", "Courage", "Patience", "Strength", "Comfort", "Guidance",
            ]
            let window = try await show(
                CardRowPreview(title: "Sarah and David Mitchell", prayerTitles: prayers), services, width: 390,
                height: 500, textSize: .accessibilityExtraExtraExtraLarge)
            defer { close(window) }

            let drawn = try words(in: snapshot(window), window.bounds)

            for word in ["Sarah", "Mitchell", "Peace"] {
                #expect(drawn.contains(word), "\(drawn)")
            }
            #expect(!drawn.contains("Guidance"), "\(drawn)")
        }
    }

    @Test func `A prayer's page draws its values in the app's secondary text`() async throws {
        try await withLibrary { services, library in
            let store = PrayerStore(database: services.database)
            let id = try store.create(
                PrayerDraft(prayerCardId: library.card, title: "Graduation", isImported: true), now: .now)
            try store.markAnswered(id: id, now: .now)
            try PrayerInteractionRecorder(database: services.database).recordPrayed(prayerIds: [id], now: .now)
            let window = try await show(
                NavigationStack {
                    PrayerDetailView(
                        prayerId: id, cardRoute: { CardsRoute.card(id: $0) }, openTag: { _ in }, onChange: {},
                        onClose: {})
                }
                .detailEditorSheets(), services, height: 1376)
            defer { close(window) }

            let drawn = try rowColors(in: window)

            // Card, Started, Reminder, Answered, Prayed and Source.
            #expect(drawn.filter { $0.contains(RowColors(.light).secondary) }.count == 6)
        }
    }

    @Test(arguments: [false, true])
    func `The prayer editor draws its chosen and empty values in the app's secondary text`(
        isNew: Bool
    ) async throws {
        try await withLibrary { services, library in
            let id = try PrayerStore(database: services.database)
                .create(PrayerDraft(prayerCardId: library.card, title: "Graduation"), now: .now)
            let window = try await show(
                PrayerEditorView(
                    prayerId: isNew ? nil : id, database: services.database, preferences: services.preferences,
                    reminders: services.reminders), services, height: 1376)
            defer { close(window) }
            let frames = try #require(rows(in: window).first)
            let image = snapshot(window)
            let secondary = RowColors(.light).secondary

            #expect(try colors(in: image, try #require(frames.first)).contains(secondary), "the Card row")
            let tags = try #require(try frames.first { try words(in: image, $0) == "Tags" })
            #expect(try colors(in: image, tags).contains(secondary), "the Tags row")
        }
    }

    @Test func `The prayer editor's denied notifications note is the app's secondary text`() async throws {
        try await withLibrary { services, _ in
            let model = PrayerEditorModel(
                prayerId: nil, cardId: nil, cardTitle: nil, database: services.database,
                preferences: services.preferences, reminders: services.reminders,
                authorization: ReminderAuthorization(status: { .denied }, request: { false }))
            await model.refreshAuthorization()
            let window = try await show(Form { ReminderSection(model: model) }, services)
            defer { close(window) }

            let drawn = try rowColors(in: window)

            #expect(drawn.filter { $0.contains(RowColors(.light).secondary) }.count == 1)
        }
    }

    @Test(arguments: [false, true])
    func `Quick Add draws the Card row's value in the app's secondary text`(isChosen: Bool) async throws {
        try await withLibrary { services, library in
            let model = QuickAddModel(database: services.database, preselectsSystemCard: false)
            model.addTo = .existingCard
            if isChosen { model.selectCard(id: library.card, title: "Sarah Mitchell") }
            let window = try await show(
                QuickAddView(database: services.database, model: model, title: "Quick Add") { EmptyView() },
                services, height: 1376)
            defer { close(window) }

            let drawn = try rowColors(in: window)

            // The Card row is under the New Card and Existing Card segments.
            try #require(drawn.count > 1)
            #expect(drawn[1].contains(RowColors(.light).secondary))
        }
    }

    @Test(arguments: [UIUserInterfaceStyle.light, .dark])
    func `Choose Cards draws a card's name and count readably, selected or not`(
        style: UIUserInterfaceStyle
    ) async throws {
        try await withLibrary { services, _ in
            let window = try await show(
                ChooseCardsSheet(launcher: PrayerTimeLauncher(database: services.database), onStart: { _ in }),
                services, style: style)
            defer { close(window) }
            let frame = try #require(rows(in: window).first?.first)
            // The middle band only, because a group's rounded corner shows the page color.
            let count = CGRect(x: frame.maxX - 40, y: frame.midY - 10, width: 30, height: 20)
            // Past the selection circle, whose own colors would pass for the name's.
            let name = CGRect(x: frame.minX + 52, y: frame.midY - 10, width: 120, height: 20)
            let fill = CGPoint(x: frame.maxX - 6, y: frame.midY)
            let plain = snapshot(window)
            #expect(try colors(in: plain, count).contains(RowColors(style).secondary))
            #expect(try colors(in: plain, name).contains(style == .dark ? "FFFFFF" : "000000"))
            let unselected = try hex(of: plain, at: fill)

            let list = try #require(views(UICollectionView.self, in: window).first)
            let first = IndexPath(item: 0, section: 0)
            list.selectItem(at: first, animated: false, scrollPosition: [])
            list.delegate?.collectionView?(list, didSelectItemAt: first)
            try await pause()

            let image = snapshot(window)
            let selected = try hex(of: image, at: fill)
            try #require(selected != unselected, "the row is drawn selected")
            for (text, area) in [("name", name), ("count", count)] {
                let best = try colors(in: image, area).map { contrastRatio($0, selected) }.max() ?? 0
                #expect(best >= 4.5, "the \(text) is \(best) on \(selected)")
            }
        }
    }

    @Test func `A Prayer Time option draws its count and lock in the app's secondary text`() async throws {
        try await withLibrary { services, _ in
            let window = try await show(
                List {
                    ScopeOptionRow(
                        option: PrayerTimeOption(id: 1, name: "Family", color: nil, activeCount: 3, isLocked: false),
                        isSelected: false, action: {})
                    ScopeOptionRow(
                        option: PrayerTimeOption(id: 2, name: "Church", color: nil, activeCount: 3, isLocked: true),
                        isSelected: false, action: {})
                }, services)
            defer { close(window) }

            let drawn = try rowColors(in: window)

            #expect(drawn.count == 2)
            #expect(drawn.allSatisfy { $0.contains(RowColors(.light).secondary) })
        }
    }

    @Test func `Confirm Import draws Already on this card in the app's secondary text`() async throws {
        try await withLibrary { services, _ in
            let requests = ["Peace", "Rest"].map { SharedPrayer(title: $0, notes: nil) }
            let window = try await show(
                ConfirmImportView(database: services.database, payload: .card(title: "Shared", requests: requests)),
                services, height: 1376)
            defer { close(window) }
            let segments = try #require(views(UISegmentedControl.self, in: window).first)
            segments.selectedSegmentIndex = 1
            segments.sendActions(for: .valueChanged)
            try await pause()
            try await choose(row: 1, onPage: "Confirm Import", in: window)
            let picker = try #require(try stack(titled: "Select Card", in: window).topViewController)
            let list = try #require(views(UICollectionView.self, in: picker.view).first)
            let listed = snapshot(window)
            let card = try #require(
                try list.visibleCells.first {
                    try words(in: listed, $0.convert($0.bounds, to: window)).contains("Mitchell")
                })
            // The row is a button, which a list runs as its primary action.
            list.delegate?.collectionView?(
                list, performPrimaryActionForItemAt: try #require(list.indexPath(for: card)))
            try await pause()

            let frames = try #require(rows(in: window).first)
            let image = snapshot(window)
            let duplicate = try #require(try frames.first { try words(in: image, $0).contains("Already") })

            #expect(try colors(in: image, duplicate).contains(RowColors(.light).secondary))
        }
    }

    @Test func `The About page draws its version in the app's secondary text`() async throws {
        try await withLibrary { services, _ in
            let window = try await show(NavigationStack { AboutView() }, services)
            defer { close(window) }

            let header = try #require(try rowColors(in: window).first)

            #expect(header.contains(RowColors(.light).secondary))
        }
    }

    @Test func `The About icon has rounded corners`() async throws {
        let window = try await show(NavigationStack { AboutView() })
        defer { close(window) }
        let header = try #require(rows(in: window).first?.first)
        let image = snapshot(window)
        let fill = try hex(of: image, at: CGPoint(x: header.minX + 6, y: header.midY))

        // The icon is 64 pt, centered, and the first thing drawn down the middle of the header.
        let top = try #require(
            try stride(from: header.minY + 0.5, to: header.midY, by: 0.5).first {
                try hex(of: image, at: CGPoint(x: header.midX, y: $0)) != fill
            })
        let icon = CGRect(x: header.midX - 32, y: top, width: 64, height: 64)
        #expect(try hex(of: image, at: CGPoint(x: icon.minX + 1, y: icon.midY)) != fill, "\(icon)")
        for corner in [
            CGPoint(x: icon.minX + 1.5, y: icon.minY + 1.5), CGPoint(x: icon.maxX - 2, y: icon.minY + 1.5),
            CGPoint(x: icon.minX + 1.5, y: icon.maxY - 2), CGPoint(x: icon.maxX - 2, y: icon.maxY - 2),
        ] {
            #expect(try hex(of: image, at: corner) == fill, "\(corner)")
        }
    }

    // The log 1.7.2 left is the only one, so the row shows only if the page looks where that release wrote.
    @Test(arguments: [false, true])
    func `About offers Send Diagnostic Info when the older log holds something`(hasLog: Bool) async throws {
        let directory = FileManager.default.temporaryDirectory
            .appendingPathComponent("ScreenDrawingTests-diagnostics-\(UUID().uuidString)")
        let older = directory.appendingPathComponent("Library")
        try FileManager.default.createDirectory(at: older, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: directory) }
        if hasLog {
            try Data("entry\n".utf8).write(to: older.appendingPathComponent(DiagnosticLog.fileName))
        }
        let window = try await show(
            NavigationStack { AboutView(log: DiagnosticLog(directory: directory, olderDirectory: older)) })
        defer { close(window) }
        let image = snapshot(window)

        let drawn = try rows(in: window).joined().map { try words(in: image, $0) }

        #expect(drawn.contains { $0.contains("Send Diagnostic Info") } == hasLog, "\(drawn)")
    }

    @Test(arguments: DestructiveButtonScreen.allCases, [UIUserInterfaceStyle.light, .dark])
    fileprivate func `A delete or restore button draws its title in the error red`(
        screen: DestructiveButtonScreen, style: UIUserInterfaceStyle
    ) async throws {
        try await withLibrary { services, library in
            let window = try await show(try screen.view(services, library), services, height: 1376, style: style)
            defer { close(window) }
            let frames = try #require(rows(in: window).first)
            let image = snapshot(window)
            let row = try #require(try frames.first { try words(in: image, $0).contains(screen.title) })
            let red = errorRed(style)

            #expect(try colors(in: image, row).contains(red))
            let fill = try hex(of: image, at: CGPoint(x: row.minX + 6, y: row.midY))
            #expect(contrastRatio(red, fill) >= 4.5, "\(red) on \(fill)")
        }
    }

    @Test(arguments: [false, true])
    func `A Restore button that cannot be tapped is the system's secondary color`(isBusy: Bool) async throws {
        try await withLibrary { services, _ in
            // With no flow the button waits for one; a started flow is busy.
            let flow = isBusy ? RestoreFlow(services: services) : nil
            flow?.start()
            let window = try await show(Form { RestoreSection(flow: flow) }, services)
            defer { close(window) }

            let drawn = try #require(try rowColors(in: window).first)

            #expect(!drawn.contains(errorRed(.light)))
            // `Color.secondary` over a white row.
            #expect(drawn.contains("8A8A8E"), "\(drawn.sorted())")
        }
    }

    @Test(arguments: [UIUserInterfaceStyle.light, .dark])
    func `The tag picker's create error is drawn in the error red`(style: UIUserInterfaceStyle) async throws {
        try await withLibrary { services, _ in
            let window = try await show(
                NavigationStack { TagPickerView(selection: .constant([])) }, services, style: style)
            defer { close(window) }
            let search = try #require(
                controllers(UINavigationController.self, in: window).first?.topViewController?.navigationItem
                    .searchController)
            // A system tag the list leaves out, so creating it always fails and the Create row stays.
            search.searchBar.text = "Recently Notified"
            search.searchBar.delegate?.searchBar?(search.searchBar, textDidChange: "Recently Notified")
            try await pause()
            let list = try #require(views(UICollectionView.self, in: window).first)
            list.delegate?.collectionView?(list, performPrimaryActionForItemAt: IndexPath(item: 0, section: 0))
            try await pause()

            let frames = try #require(rows(in: window).first)
            let image = snapshot(window)
            let row = try #require(try frames.first { try words(in: image, $0).contains("create the tag") })

            #expect(try colors(in: image, row).contains(errorRed(style)))
        }
    }

    /// The colors drawn where a sheet's trailing bar button has its symbol or title.
    private func trailingButtonColors(in window: UIWindow) throws -> Set<String> {
        let bar = try #require(controllers(UINavigationController.self, in: window).first).navigationBar
        let frame = bar.convert(bar.bounds, to: window)
        let symbol = CGRect(x: frame.maxX - 50, y: frame.minY + 10, width: 24, height: 24)
        return try colors(in: snapshot(window), symbol)
    }

    @Test(arguments: [UIUserInterfaceStyle.light, .dark], [false, true])
    func `A confirm button's checkmark is black on the dark accent only while enabled`(
        style: UIUserInterfaceStyle, isEnabled: Bool
    ) async throws {
        try await withLibrary { services, library in
            let tags = try TagStore(database: services.database).tags(isSessionUnlocked: false).map(\.tag)
            // A new tag has no name, so its Save is disabled.
            let tag = isEnabled ? try #require(tags.first { $0.id == library.tag }) : nil
            let window = try await show(
                TagEditorView(database: services.database, tag: tag), services, style: style)
            defer { close(window) }

            let drawn = try trailingButtonColors(in: window)

            if !isEnabled {
                #expect(!drawn.contains(RowColors(style).accent), "\(drawn.sorted())")
                if style == .dark { #expect(!drawn.contains("000000"), "\(drawn.sorted())") }
            } else if style == .dark {
                #expect(drawn.contains(where: isDark), "\(drawn.sorted())")
            } else {
                #expect(drawn.contains("FFFFFF"), "\(drawn.sorted())")
            }
        }
    }

    @Test(arguments: [UIUserInterfaceStyle.light, .dark])
    func `Select mode's Done is black on the dark accent`(style: UIUserInterfaceStyle) async throws {
        try await withLibrary { services, library in
            let window = try await show(
                CollectionPage(box: library.box, isSelecting: true), services, style: style)
            defer { close(window) }

            let drawn = try trailingButtonColors(in: window)

            if style == .dark {
                #expect(drawn.contains(where: isDark), "\(drawn.sorted())")
            } else {
                #expect(drawn.contains("FFFFFF"), "\(drawn.sorted())")
            }
        }
    }

    @Test(arguments: [UIUserInterfaceStyle.light, .dark])
    func `The Settings Collections tile's folder is black in dark and white in light`(
        style: UIUserInterfaceStyle
    ) async throws {
        try await withLibrary { services, _ in
            let window = try await show(SettingsView(path: .constant([])), services, style: style)
            defer { close(window) }
            // Collections is under App Settings.
            let row = try #require(rows(in: window).first)[1]
            let image = snapshot(window)
            let accent = RowColors(style).accent
            var tile = CGRect.null
            for y in stride(from: row.minY + 0.5, to: row.maxY, by: 1) {
                for x in stride(from: row.minX + 0.5, to: row.minX + 80, by: 1)
                where try hex(of: image, at: CGPoint(x: x, y: y)) == accent {
                    tile = tile.union(CGRect(x: x, y: y, width: 0.5, height: 0.5))
                }
            }
            try #require(tile.width > 20 && tile.height > 20, "\(tile)")

            // Inside the tile's rounded corners, where only the folder differs from the accent.
            let drawn = try colors(in: image, tile.insetBy(dx: 5, dy: 5).integral)

            #expect(drawn.contains(style == .dark ? "000000" : "FFFFFF"), "\(drawn.sorted())")
        }
    }

    // A closed Duo's window.
    @Test(arguments: [false, true])
    func `A collection picker reads its long name in full at the largest size`(isQuickAdd: Bool) async throws {
        try await withLibrary { services, _ in
            let database = services.database
            let box = try makeCollection("Neighbours from the old street", .unprotected, in: database)
            let card = try CardMutations(database: database, preferences: services.preferences)
                .create(CardDraft(title: "Al", boxId: box), now: .now)
            let view: AnyView
            if isQuickAdd {
                let model = QuickAddModel(database: database, preselectsSystemCard: false)
                model.collectionId = box
                view = AnyView(QuickAddView(database: database, model: model, title: "Quick Add") { EmptyView() })
            } else {
                view = AnyView(
                    CardEditorView(card: card, database: database, preferences: services.preferences, onFinish: { _ in }))
            }
            let window = try await show(
                view, services, width: 466, height: 1376, textSize: .accessibilityExtraExtraExtraLarge)
            defer { close(window) }
            let frames = try #require(rows(in: window).first)
            let image = snapshot(window)

            let drawn = try frames.map { try words(in: image, $0) }

            // "Neighbours" is hyphenated over two lines, and "street" is the last one.
            #expect(
                drawn.contains { row in ["Collection", "street"].allSatisfy(row.contains) }, "\(drawn)")
        }
    }

    @Test(arguments: [UIUserInterfaceStyle.light, .dark], ChosenRowScreen.allCases)
    fileprivate func `A chosen row's checkmark is the accent color`(
        style: UIUserInterfaceStyle, screen: ChosenRowScreen
    ) async throws {
        try await withLibrary { services, library in
            let view: AnyView
            switch screen {
            case .cardPicker:
                view = AnyView(
                    NavigationStack {
                        CardPickerView(
                            database: services.database, selectedCardId: library.card, onSelect: { _, _ in })
                    })
            case .moveToCollection:
                let collections = CollectionProtection.listed(
                    try CollectionStore(database: services.database).collections(), isSessionUnlocked: false)
                view = AnyView(
                    MoveToCollectionSheet(collections: collections, currentBoxId: library.box, select: { _ in }))
            case .scopeOption:
                let option = PrayerTimeOption(id: 1, name: "Family", color: nil, activeCount: 3, isLocked: false)
                view = AnyView(List { ScopeOptionRow(option: option, isSelected: true, action: {}) })
            }
            let window = try await show(view, services, style: style)
            defer { close(window) }

            let drawn = try rowColors(in: window)

            #expect(drawn.filter { $0.contains(RowColors(style).accent) }.count == 1)
        }
    }

    private func tabs(in window: UIWindow) throws -> UITabBarController {
        try #require(controllers(UITabBarController.self, in: window).first)
    }

    private func showTab(_ index: Int, in window: UIWindow) async throws {
        let bar = try tabs(in: window)
        bar.selectedTab = bar.tabs[index]
        try await pause()
    }

    private func splitView(in window: UIWindow) throws -> UISplitViewController {
        try #require(controllers(UISplitViewController.self, in: window).first { $0.viewIfLoaded?.window != nil })
    }

    // A split view hosted 820 pt wide sometimes starts with its leading column closed, and can then show it over the
    // page, which hides the page's title.
    private func openLeadingColumn(in window: UIWindow) async throws {
        let split = try splitView(in: window)
        if split.displayMode == .secondaryOnly {
            split.show(.primary)
            try await pause()
        }
    }

    private func uncoverPage(in window: UIWindow) async throws {
        let split = try splitView(in: window)
        if split.displayMode == .oneOverSecondary {
            split.hide(.primary)
            try await pause()
        }
    }

    // Read from the source, because a tab view hosted in a test window shows its sidebar whatever the default.
    @Test func `The tabs default to the tab bar, not the sidebar`() throws {
        let shell = try String(
            contentsOf: appSourcePath.appendingPathComponent("AppShell.swift"), encoding: .utf8)

        #expect(shell.contains(".defaultAdaptableTabBarPlacement(.tabBar)"))
    }

    // Cards, Prayers and Tags against Home, behind the top tab bar and behind an open sidebar.
    @Test(arguments: [false, true])
    func `The page color reaches behind the tabs`(isSidebarOpen: Bool) async throws {
        try await withLibrary { services, _ in
            let size = isSidebarOpen ? CGSize(width: 1376, height: 1032) : CGSize(width: 1032, height: 1376)
            let window = try await show(
                AppShell(), services, width: size.width, height: size.height, sizeClass: .regular)
            defer { close(window) }
            try tabs(in: window).sidebar.isHidden = !isSidebarOpen
            try await pause()
            let point = isSidebarOpen ? CGPoint(x: 40, y: size.height - 60) : CGPoint(x: 40, y: 50)
            let home = try hex(of: snapshot(window), at: point)

            for index in 1...3 {
                try await showTab(index, in: window)

                #expect(try hex(of: snapshot(window), at: point) == home, "tab \(index)")
            }
        }
    }
}
