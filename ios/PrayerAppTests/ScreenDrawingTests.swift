import PrayerKit
import SwiftUI
import Testing
import UIKit
import Vision
@testable import PrayerApp

private let page = "EBE4D3"
private let paper = "FFFDF5"
private let selectedPaper = "E1E4D2"
private let border = "CFC5AC"
private let redRule = "CF5A52"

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
    let path = FileManager.default.temporaryDirectory
        .appendingPathComponent("ScreenDrawingTests-\(UUID().uuidString).db").path
    defer {
        for suffix in ["", "-journal", "-wal", "-shm"] { try? FileManager.default.removeItem(atPath: path + suffix) }
    }
    let preferences = AppPreferences(defaults: UserDefaults(suiteName: "ScreenDrawingTests-\(UUID().uuidString)")!)
    preferences.collectionsBannerDismissed = true
    preferences.onboardingComplete = true
    var library = Library()
    do {
        let database = try PrayerDatabase.openOrCreate(path: path)
        defer { try? database.close() }
        try SchemaUpkeep.runAtLaunch(on: database)
        library.box = try makeCollection("Church", .unprotected, in: database)
        // A light color, so no dot reads as dark text.
        library.tag = try TagStore(database: database).createTag(name: "Family", color: "#FF8800", now: .now).id
        let cards = CardMutations(database: database, preferences: preferences)
        for (title, mode) in [
            ("Sarah Mitchell", CardProtectionMode.unprotected), ("Al", .unprotected), ("Secret", .lockedVisible),
        ] {
            let card = try cards.create(
                CardDraft(title: title, boxId: library.box, protectionMode: mode), now: .now)
            if title == "Sarah Mitchell" { library.card = card.id }
            _ = try PrayerStore(database: database)
                .create(PrayerDraft(prayerCardId: card.id, title: "Peace", tagIds: [library.tag]), now: .now)
        }
    }
    let services = AppServices(preferences: preferences, databasePath: path)
    await services.open()
    try #require(services.phase == .open)
    try await body(services, library)
}

@MainActor
private func pause() async throws {
    try await Task.sleep(for: .milliseconds(900))
}

/// `view` in a light window of that size.
@MainActor
private func show(
    _ view: some View, _ services: AppServices, width: CGFloat = 440, height: CGFloat = 956,
    sizeClass: UIUserInterfaceSizeClass = .compact, safeArea: UIEdgeInsets = .zero,
    textSize: UIContentSizeCategory? = nil
) async throws -> UIWindow {
    let controller = UIHostingController(
        rootView: view.environment(services).environment(services.onboarding))
    controller.additionalSafeAreaInsets = safeArea
    controller.overrideUserInterfaceStyle = .light
    if let textSize { controller.traitOverrides.preferredContentSizeCategory = textSize }
    let window = try hostedWindow(
        controller, frame: CGRect(x: 0, y: 0, width: width, height: height), sizeClass: sizeClass)
    window.overrideUserInterfaceStyle = .light
    try await pause()
    window.layoutIfNeeded()
    return window
}

@MainActor
private func close(_ window: UIWindow) {
    window.rootViewController?.dismiss(animated: false)
    window.isHidden = true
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

/// The lines of text drawn in `rect`.
private func words(in image: UIImage, _ rect: CGRect) throws -> String {
    let scaled = rect.applying(CGAffineTransform(scaleX: image.scale, y: image.scale))
    let cropped = try #require(image.cgImage?.cropping(to: scaled))
    let request = VNRecognizeTextRequest()
    request.usesLanguageCorrection = false
    try VNImageRequestHandler(cgImage: cropped).perform([request])
    return (request.results ?? []).compactMap { $0.topCandidates(1).first?.string }.joined(separator: " | ")
}

private enum RowScreen: CaseIterable { case collections, prayers, tags, tagPage }

private struct Screen: View {
    let screen: RowScreen
    let tag: Int64
    @State private var cards: [CardsRoute] = []
    @State private var prayers: [PrayersRoute] = []
    @State private var tags: [TagsRoute] = []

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
                selectedIds: .constant(selectedIds), revision: 0, onTap: {}, addCard: {}, onChange: {},
                onRemoved: { _ in }, onEdit: { _ in }, onDelete: { _ in })
        }
        .detailEditorSheets()
    }
}

@MainActor
@Suite(.serialized) struct ScreenDrawingTests {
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
            let window = try await show(
                Screen(screen: screen, tag: library.tag), services, width: 1180, height: 820, sizeClass: .regular)
            defer { close(window) }
            // The test simulator's scene is portrait, where Prayers starts with its leading column closed.
            if screen == .prayers {
                try #require(controllers(UISplitViewController.self, in: window).first).show(.primary)
                try await pause()
            }
            if screen != .collections {
                let list = try #require(
                    views(UICollectionView.self, in: window).filter { !$0.visibleCells.isEmpty }
                        .min { $0.convert($0.bounds, to: window).minX < $1.convert($1.bounds, to: window).minX })
                list.delegate?.collectionView?(list, didSelectItemAt: IndexPath(item: 0, section: 0))
                try await pause()
            }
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

    private func tabs(in window: UIWindow) throws -> UITabBarController {
        try #require(controllers(UITabBarController.self, in: window).first)
    }

    private func showTab(_ index: Int, in window: UIWindow) async throws {
        let bar = try tabs(in: window)
        bar.selectedTab = bar.tabs[index]
        try await pause()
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
