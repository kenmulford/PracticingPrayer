import Foundation
import PrayerKit
import SwiftUI
import Testing
import UIKit
@testable import PrayerApp

private let fixtureURL = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    .appendingPathComponent("contracts/db/long-upgraded.db")

private func openFixture() throws -> (PrayerDatabase, URL) {
    let copy = FileManager.default.temporaryDirectory
        .appendingPathComponent("HomeViewTests-\(UUID().uuidString).db")
    try FileManager.default.copyItem(at: fixtureURL, to: copy)
    return (try PrayerDatabase(path: copy.path), copy)
}

private nonisolated func homeRead(
    _ database: PrayerDatabase, now: Date = .now, isSessionUnlocked: Bool = false
) throws -> HomeRead {
    try HomeRead(database: database, now: now, overdueDayThreshold: 30, isSessionUnlocked: isSessionUnlocked)
}

/// Starts a load whose read stays unfinished until the returned closure is called.
@MainActor
private func heldLoad(
    _ model: HomeModel, isSessionUnlocked: Bool, _ read: @escaping @Sendable () throws -> HomeRead
) async -> () async -> Void {
    let release = DispatchSemaphore(value: 0)
    let (started, continuation) = AsyncStream<Void>.makeStream()
    let task = Task {
        await model.load(isSessionUnlocked: isSessionUnlocked) {
            continuation.yield()
            release.wait()
            return try read()
        }
    }
    for await _ in started { break }
    return {
        release.signal()
        await task.value
    }
}

@MainActor
private final class PassingAuthenticator: DeviceOwnerAuthenticating {
    func authenticate(reason: String) async -> DeviceOwnerAuthOutcome { .success }
}

/// Prayers in the order given, each on its own card named after it.
private func withPrayers(
    _ titles: [String], protectionMode: CardProtectionMode = .unprotected,
    _ body: (PrayerDatabase, [PrayerRequestRecord]) async throws -> Void
) async throws {
    let path = FileManager.default.temporaryDirectory
        .appendingPathComponent("HomeViewTests-\(UUID().uuidString).db").path
    defer {
        for suffix in ["", "-journal", "-wal", "-shm"] { try? FileManager.default.removeItem(atPath: path + suffix) }
    }
    let database = try PrayerDatabase.openOrCreate(path: path)
    defer { try? database.close() }
    try SchemaUpkeep.runAtLaunch(on: database)
    let preferences = AppPreferences(defaults: UserDefaults(suiteName: "HomeViewTests-\(UUID().uuidString)")!)
    for title in titles {
        let card = try CardMutations(database: database, preferences: preferences)
            .create(CardDraft(title: "Card \(title)", protectionMode: protectionMode), now: .now)
        _ = try PrayerStore(database: database)
            .create(PrayerDraft(prayerCardId: card.id, title: title), now: .now)
    }
    let records = try PrayerStore(database: database)
        .prayers(segment: .active, isSessionUnlocked: true, includingArchivedCards: false).map(\.record)
    try await body(database, titles.compactMap { title in records.first { $0.title == title } })
}

private func metrics(
    overdue: [PrayerRequestRecord] = [], answeredOnThisDay: [PrayerRequestRecord] = []
) -> HomeMetrics {
    HomeMetrics(
        overdue: overdue, activeCards: 0, unanswered: 0, lastPrayed: nil, answeredOnThisDay: answeredOnThisDay)
}

private func answered(_ record: PrayerRequestRecord, in year: Int) throws -> PrayerRequestRecord {
    var record = record
    record.isAnswered = true
    record.answeredAtTicks = try #require(Calendar.current.date(from: DateComponents(year: year, month: 6, day: 15)))
        .ticks
    return record
}

/// Shows `root` in a window of the app's scene. The caller hides the window when done.
@MainActor
func hostedWindow(
    _ root: UIViewController, frame: CGRect? = nil, sizeClass: UIUserInterfaceSizeClass? = nil
) throws -> UIWindow {
    let scene = try #require(UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first)
    let window = UIWindow(windowScene: scene)
    // Set ahead of the root, so the first layout already has the width.
    if let sizeClass { window.traitOverrides.horizontalSizeClass = sizeClass }
    if let frame { window.frame = frame }
    window.rootViewController = root
    window.makeKeyAndVisible()
    return window
}

/// Every view of `type` in `view`'s tree, each ahead of its subviews.
@MainActor
func views<T: UIView>(_ type: T.Type, in view: UIView) -> [T] {
    ((view as? T).map { [$0] } ?? []) + view.subviews.flatMap { views(type, in: $0) }
}

/// The window as drawn, for a test that reads its colors or its words.
@MainActor
func snapshot(_ window: UIWindow) -> UIImage {
    UIGraphicsImageRenderer(bounds: window.bounds).image { _ in
        window.drawHierarchy(in: window.bounds, afterScreenUpdates: true)
    }
}

/// The image's pixels in sRGB, four bytes each, row by row from the top.
func rgba(of image: CGImage) throws -> [UInt8] {
    var data = [UInt8](repeating: 0, count: image.width * image.height * 4)
    try data.withUnsafeMutableBytes { buffer in
        let context = try #require(
            CGContext(
                data: buffer.baseAddress, width: image.width, height: image.height, bitsPerComponent: 8,
                bytesPerRow: image.width * 4, space: CGColorSpace(name: CGColorSpace.sRGB)!,
                bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue))
        context.draw(image, in: CGRect(x: 0, y: 0, width: image.width, height: image.height))
    }
    return data
}

/// The color at a point, as "RRGGBB" in sRGB.
func hex(of image: UIImage, at point: CGPoint) throws -> String {
    let pixel = CGRect(x: point.x * image.scale, y: point.y * image.scale, width: 1, height: 1)
    let data = try rgba(of: try #require(image.cgImage?.cropping(to: pixel)))
    return String(format: "%02X%02X%02X", data[0], data[1], data[2])
}

/// Long enough for a hosted screen to load and settle.
@MainActor
func pause() async throws {
    try await Task.sleep(for: .milliseconds(900))
}

/// `view` in a window of that size once it has settled, light unless told otherwise. The caller closes the window.
@MainActor
func show(
    _ view: some View, _ services: AppServices? = nil, width: CGFloat = 440, height: CGFloat = 956,
    sizeClass: UIUserInterfaceSizeClass = .compact, safeArea: UIEdgeInsets = .zero,
    textSize: UIContentSizeCategory? = nil, contrast: UIAccessibilityContrast? = nil,
    style: UIUserInterfaceStyle = .light
) async throws -> UIWindow {
    let controller = UIHostingController(
        rootView: view.environment(services).environment(services?.onboarding))
    controller.additionalSafeAreaInsets = safeArea
    controller.overrideUserInterfaceStyle = style
    if let textSize { controller.traitOverrides.preferredContentSizeCategory = textSize }
    if let contrast { controller.traitOverrides.accessibilityContrast = contrast }
    let window = try hostedWindow(
        controller, frame: CGRect(x: 0, y: 0, width: width, height: height), sizeClass: sizeClass)
    window.overrideUserInterfaceStyle = style
    try await pause()
    window.layoutIfNeeded()
    return window
}

@MainActor
func close(_ window: UIWindow) {
    window.rootViewController?.dismiss(animated: false)
    window.isHidden = true
}

/// Open services over a new database in a temporary file, which is removed after `body`.
@MainActor
func withTemporaryServices(
    reminderCenter: any ReminderCenter = SystemReminderCenter(),
    // Runs first, because the services read some preferences only as they are made.
    preparing prepare: (AppPreferences) -> Void = { _ in },
    _ body: (AppServices) async throws -> Void
) async throws {
    let name = "TemporaryServices-\(UUID().uuidString)"
    let path = FileManager.default.temporaryDirectory.appendingPathComponent("\(name).db").path
    defer {
        for suffix in ["", "-journal", "-wal", "-shm"] { try? FileManager.default.removeItem(atPath: path + suffix) }
    }
    let preferences = AppPreferences(defaults: UserDefaults(suiteName: name)!)
    prepare(preferences)
    let services = AppServices(preferences: preferences, databasePath: path, reminderCenter: reminderCenter)
    await services.open()
    try #require(services.phase == .open)
    try await body(services)
}

/// The app's row colors as a light or a dark window draws them.
struct RowColors {
    let star: String
    let accent: String
    let secondary: String

    init(_ style: UIUserInterfaceStyle) {
        let isDark = style == .dark
        star = isDark ? "E3B94A" : "9A6F00"
        accent = isDark ? "9DB58A" : "5A6E4B"
        secondary = isDark ? "C4BCA8" : "5F5A4C"
    }
}

@MainActor
struct HomeViewTests {
    private let locale = Locale(identifier: "en_US")
    private var calendar: Calendar {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = .gmt
        return calendar
    }

    private func moment(_ year: Int, _ month: Int, _ day: Int, _ hour: Int, _ minute: Int) throws -> Date {
        try #require(
            calendar.date(from: DateComponents(year: year, month: month, day: day, hour: hour, minute: minute)))
    }

    @Test(arguments: [
        (25, 0, 10, "Last prayed today"),
        (24, 23, 59, "Last prayed yesterday"),
        (24, 0, 0, "Last prayed yesterday"),
        (23, 23, 59, "Last prayed December 23"),
        (3, 12, 0, "Last prayed December 3"),
    ])
    func `The last prayed line goes by calendar day`(day: Int, hour: Int, minute: Int, text: String) throws {
        #expect(
            HomeModel.lastPrayedText(
                try moment(2026, 12, day, hour, minute), now: try moment(2026, 12, 25, 0, 30),
                calendar: calendar, locale: locale) == text)
    }

    @Test func `A day in another year carries its year`() throws {
        #expect(
            HomeModel.lastPrayedText(
                try moment(2025, 12, 3, 12, 0), now: try moment(2026, 12, 25, 12, 0),
                calendar: calendar, locale: locale) == "Last prayed December 3, 2025")
    }

    @Test func `The last day of last year is yesterday on New Year's Day`() throws {
        #expect(
            HomeModel.lastPrayedText(
                try moment(2026, 12, 31, 22, 0), now: try moment(2027, 1, 1, 8, 0),
                calendar: calendar, locale: locale) == "Last prayed yesterday")
    }

    @Test func `Nothing prayed says so`() throws {
        #expect(
            HomeModel.lastPrayedText(nil, now: try moment(2026, 12, 25, 12, 0), calendar: calendar, locale: locale)
                == "Not prayed yet")
    }

    @Test(arguments: [(0, "0 prayers"), (1, "1 prayer"), (5, "5 prayers")])
    func `A prayer count names prayers`(count: Int, text: String) {
        #expect(HomeModel.countText(count, of: .prayers) == text)
    }

    @Test(arguments: [(0, "0 cards"), (1, "1 card"), (6, "6 cards")])
    func `A card count names cards`(count: Int, text: String) {
        #expect(HomeModel.countText(count, of: .cards) == text)
    }

    @Test func loadReadsFixtureMetrics() async throws {
        let (database, copy) = try openFixture()
        defer { try? FileManager.default.removeItem(at: copy) }
        let now = Date.now
        let model = HomeModel()
        await model.load { try homeRead(database, now: now) }
        let expected = try database.homeMetrics(now: now, isSessionUnlocked: false)
        #expect(model.metrics == expected)
        #expect(!model.loadFailed)
    }

    @Test func `A read moves the date Home shows`() async throws {
        let (database, copy) = try openFixture()
        defer { try? FileManager.default.removeItem(at: copy) }
        let model = HomeModel()
        let before = Date.now
        await model.load { try homeRead(database) }
        #expect(model.readAt >= before)
    }

    @Test func loadFailureKeepsZeroMetrics() async {
        let model = HomeModel()
        await model.load { throw PrayerDatabaseError.notADatabase }
        #expect(model.loadFailed)
        #expect(model.metrics.unanswered == 0)
        #expect(model.metrics.overdue.isEmpty)
        #expect(model.metrics.lastPrayed == nil)
    }

    @Test func retryAfterFailureClearsFlag() async throws {
        let (database, copy) = try openFixture()
        defer { try? FileManager.default.removeItem(at: copy) }
        let model = HomeModel()
        await model.load { throw PrayerDatabaseError.notADatabase }
        #expect(model.loadFailed)
        await model.load { try homeRead(database) }
        #expect(!model.loadFailed)
    }

    // MARK: - The trailing cards

    @Test func `With something overdue the first card is It's Been a While, in overdue order, with card names`()
        async throws
    {
        try await withPrayers(["A", "B", "C"]) { database, records in
            let read = try homeRead(database)
            let cards = HomeTrailingCard.pick(
                metrics: metrics(overdue: [records[2], records[0]]), active: read.active, limit: 5)

            #expect(cards.map(\.kind) == [.overdue])
            #expect(cards[0].rows.map(\.title) == ["C", "A"])
            #expect(cards[0].rows.map(\.detail) == ["Card C", "Card A"])
            #expect(cards[0].rows.map(\.id) == [records[2].id, records[0].id])
            #expect(cards[0].moreCount == 0)
            #expect(cards[0].route == .overdue)
        }
    }

    @Test func `With nothing overdue the first card is Unanswered, in the list's order`() async throws {
        try await withPrayers(["A", "B"]) { database, _ in
            let read = try homeRead(database)
            let cards = HomeTrailingCard.pick(metrics: metrics(), active: read.active, limit: 5)

            #expect(cards.map(\.kind) == [.unanswered])
            #expect(cards[0].rows.map(\.title) == read.active.map(\.record.title))
            #expect(cards[0].rows.map(\.detail) == read.active.map(\.cardTitle))
            #expect(cards[0].route == .unanswered)
        }
    }

    @Test func `With nothing overdue and nothing unanswered the Unanswered card has no rows`() {
        let cards = HomeTrailingCard.pick(metrics: metrics(), active: [], limit: 5)

        #expect(cards == [HomeTrailingCard(kind: .unanswered, rows: [], moreCount: 0)])
    }

    @Test(arguments: [(3, 3, 0), (3, 4, 1), (3, 7, 4), (5, 5, 0), (5, 6, 1), (5, 8, 3)])
    func `A trailing card lists to its limit and counts the rest`(limit: Int, count: Int, more: Int) async throws {
        try await withPrayers((1...count).map { "Prayer \($0)" }) { database, records in
            let read = try homeRead(database)
            let answeredRecords = try records.map { try answered($0, in: 2020) }
            let cards = HomeTrailingCard.pick(
                metrics: metrics(overdue: records, answeredOnThisDay: answeredRecords), active: read.active,
                limit: limit)

            #expect(cards.map(\.rows.count) == [min(limit, count), min(limit, count)])
            #expect(cards.map(\.moreCount) == [more, more])
            #expect(cards[0].rows.map(\.id) == records.prefix(limit).map(\.id))
            #expect(cards[1].rows.map(\.id) == records.prefix(limit).map(\.id))
        }
    }

    @Test func `Answered on This Day shows each prayer with the year it was answered`() async throws {
        try await withPrayers(["A", "B"]) { _, records in
            let cards = HomeTrailingCard.pick(
                metrics: metrics(answeredOnThisDay: [try answered(records[0], in: 2024), try answered(records[1], in: 2019)]),
                active: [], limit: 5)

            #expect(cards.map(\.kind) == [.unanswered, .answeredOnThisDay])
            #expect(cards[1].rows.map(\.title) == ["A", "B"])
            #expect(cards[1].rows.map(\.detail) == ["2024", "2019"])
            #expect(cards[1].route == .answeredOnThisDay)
        }
    }

    @Test func `No trailing card shows before the first load or after a failed one`() async throws {
        try await withPrayers(["A"]) { database, _ in
            let model = HomeModel()
            #expect(model.trailingCards(limit: 5).isEmpty)
            await model.load { throw PrayerDatabaseError.notADatabase }
            #expect(model.trailingCards(limit: 5).isEmpty)
            await model.load { try homeRead(database) }
            #expect(model.trailingCards(limit: 5).map(\.kind) == [.unanswered])
            #expect(model.trailingCards(limit: 5)[0].rows.map(\.title) == ["A"])
            await model.load { throw PrayerDatabaseError.notADatabase }
            #expect(model.trailingCards(limit: 5).isEmpty)
        }
    }

    @Test(arguments: [CardProtectionMode.lockedVisible, .hidden])
    func `A locked session neither lists nor counts a protected prayer`(mode: CardProtectionMode) async throws {
        try await withPrayers(["A", "B", "C", "D"], protectionMode: mode) { database, _ in
            let model = HomeModel()
            await model.load { try homeRead(database) }

            #expect(model.trailingCards(limit: 3) == [HomeTrailingCard(kind: .unanswered, rows: [], moreCount: 0)])
        }
    }

    // MARK: - Reads and the lock

    @Test(arguments: [false, true])
    func `A read that finishes after a newer one is discarded`(olderFails: Bool) async throws {
        try await withPrayers(["A"], protectionMode: .hidden) { database, _ in
            let model = HomeModel()
            let finishUnlocked = await heldLoad(model, isSessionUnlocked: true) {
                if olderFails { throw PrayerDatabaseError.notADatabase }
                return try homeRead(database, isSessionUnlocked: true)
            }
            await model.load { try homeRead(database) }
            await finishUnlocked()

            #expect(model.active.isEmpty)
            #expect(model.metrics.unanswered == 0)
            #expect(!model.loadFailed)
        }
    }

    @Test func `A failed locked read leaves no unlocked prayer`() async throws {
        try await withPrayers(["A"], protectionMode: .hidden) { database, _ in
            let model = HomeModel()
            await model.load(isSessionUnlocked: true) { try homeRead(database, isSessionUnlocked: true) }
            #expect(model.active.map(\.record.title) == ["A"])

            await model.load { throw PrayerDatabaseError.notADatabase }

            #expect(model.loadFailed)
            #expect(model.active.isEmpty)
            #expect(model.metrics.unanswered == 0)
            #expect(model.metrics.activeCards == 0)
        }
    }

    // Until the locked read lands nothing may say there is nothing: no cards, and the same last prayed day.
    @Test func `A locked session drops unlocked values before it reads again`() async throws {
        try await withPrayers(["A"], protectionMode: .hidden) { database, records in
            try PrayerInteractionRecorder(database: database).recordPrayed(prayerIds: [records[0].id], now: .now)
            let model = HomeModel()
            await model.load(isSessionUnlocked: true) { try homeRead(database, isSessionUnlocked: true) }
            let lastPrayed = try #require(model.metrics.lastPrayed)

            let finish = await heldLoad(model, isSessionUnlocked: false) { try homeRead(database) }

            #expect(model.active.isEmpty)
            #expect(model.metrics.unanswered == 0)
            #expect(model.metrics.activeCards == 0)
            #expect(model.metrics.lastPrayed == lastPrayed)
            #expect(!model.hasLoaded)
            #expect(model.trailingCards(limit: 5).isEmpty)

            await finish()
            #expect(model.hasLoaded)
        }
    }

    @Test(arguments: [(false, false), (false, true), (true, true)])
    func `A read that is not a relock keeps the values it replaces`(wasUnlocked: Bool, isUnlocked: Bool) async throws {
        try await withPrayers(["A"]) { database, _ in
            let model = HomeModel()
            await model.load(isSessionUnlocked: wasUnlocked) { try homeRead(database, isSessionUnlocked: wasUnlocked) }

            let finish = await heldLoad(model, isSessionUnlocked: isUnlocked) {
                try homeRead(database, isSessionUnlocked: isUnlocked)
            }

            #expect(model.active.map(\.record.title) == ["A"])
            #expect(model.hasLoaded)
            await finish()
        }
    }

    @Test func `Home on screen reads again when the session unlocks and relocks`() async throws {
        let path = FileManager.default.temporaryDirectory
            .appendingPathComponent("HomeViewTests-\(UUID().uuidString).db").path
        defer {
            for suffix in ["", "-journal", "-wal", "-shm"] { try? FileManager.default.removeItem(atPath: path + suffix) }
        }
        let services = AppServices(
            preferences: AppPreferences(defaults: UserDefaults(suiteName: "HomeViewTests-\(UUID().uuidString)")!),
            databasePath: path, authenticator: PassingAuthenticator())
        await services.open()
        defer { try? services.database.close() }
        let card = try CardMutations(database: services.database, preferences: services.preferences)
            .create(CardDraft(title: "Hidden", protectionMode: .hidden), now: .now)
        for title in ["A", "B", "C"] {
            _ = try PrayerStore(database: services.database)
                .create(PrayerDraft(prayerCardId: card.id, title: title), now: .now)
        }
        let window = try hostedWindow(
            UIHostingController(
                rootView: NavigationStack { HomeView(path: .constant([])) }.environment(services)
                    .environment(\.horizontalSizeClass, .regular)),
            frame: CGRect(x: 0, y: 0, width: 1032, height: 1032))
        defer { window.isHidden = true }
        // The second column holds the Unanswered card alone: its header, then a row per prayer or the empty line.
        func rows() -> Int {
            views(UICollectionView.self, in: window)
                .flatMap { list in list.visibleCells.map { $0.convert($0.bounds, to: window) } }
                .filter { $0.minX > 516 }.count
        }
        func waitForRows(_ count: Int) async throws {
            for _ in 0..<100 where rows() != count {
                try await Task.sleep(for: .milliseconds(50))
            }
            #expect(rows() == count)
        }
        try await waitForRows(2)

        #expect(await services.confidential.authenticate(reason: "Show confidential cards"))
        try await waitForRows(4)

        services.confidential.relock()
        try await waitForRows(2)
    }

    // MARK: - Columns

    private static let openWideFold = CGRect(x: 455, y: 0, width: 40, height: 669)
    private static let openTallFold = CGRect(x: 0, y: 455, width: 669, height: 40)

    private func margins(_ leading: CGFloat, _ trailing: CGFloat) -> EdgeInsets {
        EdgeInsets(top: 0, leading: leading, bottom: 0, trailing: trailing)
    }

    @Test func `One column has no second column`() {
        #expect(HomePlacement.pick(FoldLayout(), width: 440) == .oneColumn)
    }

    // 472 pt cards 24 pt apart in a 1032 pt window, and 600 pt cards 32 pt apart, centered, in a 1376 pt one.
    @Test(arguments: [
        (CGFloat(1032), CGFloat(32), CGFloat(12)),
        (1376, 72, 16),
        (1600, 184, 16),
    ])
    func `Without a fold two columns are at most 600 pt and centered`(width: CGFloat, side: CGFloat, half: CGFloat) {
        let placement = HomePlacement.pick(FoldLayout(arrangement: .twoColumns), width: width)

        #expect(
            placement
                == .sideBySide(leadingWidth: width / 2, leading: margins(side, half), trailing: margins(half, side)))
    }

    @Test(arguments: [false, true])
    func `A Duo held wide keeps 20 pt each side of the middle of the fold, flat or half folded`(isHalfFolded: Bool) {
        let fold = FoldLayout.Fold(frame: Self.openWideFold, isHalfFolded: isHalfFolded)

        let placement = HomePlacement.pick(FoldLayout(arrangement: .twoColumns, fold: fold), width: 887)

        #expect(placement == .sideBySide(leadingWidth: 475, leading: margins(16, 20), trailing: margins(20, 16)))
    }

    @Test func `A wide column beside a fold stops at 600 pt and stays by the fold`() {
        let fold = FoldLayout.Fold(frame: CGRect(x: 780, y: 0, width: 40, height: 900), isHalfFolded: false)

        let placement = HomePlacement.pick(FoldLayout(arrangement: .twoColumns, fold: fold), width: 1600)

        #expect(placement == .sideBySide(leadingWidth: 800, leading: margins(180, 20), trailing: margins(20, 180)))
    }

    @Test func `A flat Duo held tall is one scroll`() {
        let fold = FoldLayout.Fold(frame: Self.openTallFold, isHalfFolded: false)

        let placement = HomePlacement.pick(FoldLayout(arrangement: .splitAboveAndBelow, fold: fold), width: 669)

        #expect(placement == .oneScroll(foldMidY: 475))
    }

    @Test func `A half folded Duo held tall stacks its groups around the fold`() {
        let fold = FoldLayout.Fold(frame: Self.openTallFold, isHalfFolded: true)

        let placement = HomePlacement.pick(FoldLayout(arrangement: .splitAboveAndBelow, fold: fold), width: 669)

        #expect(placement == .stacked(above: 455, gap: 40))
    }

    @Test func `A trailing card lists three prayers where there is a fold and five where there is none`() {
        let fold = FoldLayout.Fold(frame: Self.openWideFold, isHalfFolded: false)

        #expect(HomePlacement.prayerLimit(FoldLayout(arrangement: .twoColumns, fold: fold)) == 3)
        #expect(HomePlacement.prayerLimit(FoldLayout(arrangement: .twoColumns)) == 5)
    }

    // 472 pt columns 24 pt apart in a 1032 pt window, and 600 pt ones 32 pt apart, centered, in a 1376 pt one.
    @Test(arguments: [(CGFloat(1032), CGFloat(32), CGFloat(472), CGFloat(528)), (1376, 72, 600, 704)])
    func `Home draws two columns with the title over the first`(
        width: CGFloat, x: CGFloat, column: CGFloat, secondX: CGFloat
    ) async throws {
        let copy = FileManager.default.temporaryDirectory
            .appendingPathComponent("HomeViewTests-\(UUID().uuidString).db")
        try FileManager.default.copyItem(at: fixtureURL, to: copy)
        defer { try? FileManager.default.removeItem(at: copy) }
        let services = AppServices(
            preferences: AppPreferences(defaults: UserDefaults(suiteName: "HomeViewTests-\(UUID().uuidString)")!),
            databasePath: copy.path)
        await services.open()
        let window = try hostedWindow(
            UIHostingController(
                rootView: NavigationStack { HomeView(path: .constant([])) }.environment(services)
                    .environment(\.horizontalSizeClass, .regular)),
            frame: CGRect(x: 0, y: 0, width: width, height: 1032))
        defer { window.isHidden = true }
        func cards() -> [CGRect] {
            views(UICollectionView.self, in: window)
                .flatMap { list in list.visibleCells.map { $0.convert($0.bounds, to: window) } }
        }
        for _ in 0..<100 where !cards().contains(where: { $0.minX > width / 2 }) {
            try await Task.sleep(for: .milliseconds(50))
        }
        // The margins and the title follow the width, which arrives after the first layout.
        try await Task.sleep(for: .milliseconds(500))
        window.layoutIfNeeded()

        let first = cards().filter { $0.minX < width / 2 }
        let second = cards().filter { $0.minX > width / 2 }
        #expect(!first.isEmpty && first.allSatisfy { abs($0.minX - x) < 0.5 && abs($0.width - column) < 0.5 })
        #expect(!second.isEmpty && second.allSatisfy { abs($0.minX - secondX) < 0.5 && abs($0.width - column) < 0.5 })
        let title = try #require(
            views(UILabel.self, in: window).first { $0.text == "Home" && $0.font.pointSize > 30 })
        #expect(abs(title.convert(title.bounds, to: window).minX - x) < 0.5)
    }

    // An open tab sidebar is a safe area of 280 pt, and the columns are centered in the 1096 pt beside it.
    @Test func `Home centers its two columns beside an open tab sidebar`() async throws {
        let copy = FileManager.default.temporaryDirectory
            .appendingPathComponent("HomeViewTests-\(UUID().uuidString).db")
        try FileManager.default.copyItem(at: fixtureURL, to: copy)
        defer { try? FileManager.default.removeItem(at: copy) }
        let services = AppServices(
            preferences: AppPreferences(defaults: UserDefaults(suiteName: "HomeViewTests-\(UUID().uuidString)")!),
            databasePath: copy.path)
        await services.open()
        let controller = UIHostingController(
            rootView: NavigationStack { HomeView(path: .constant([])) }.environment(services)
                .environment(\.horizontalSizeClass, .regular))
        controller.additionalSafeAreaInsets = UIEdgeInsets(top: 0, left: 280, bottom: 0, right: 0)
        let window = try hostedWindow(controller, frame: CGRect(x: 0, y: 0, width: 1376, height: 1032))
        defer { window.isHidden = true }
        func cards() -> [CGRect] {
            views(UICollectionView.self, in: window)
                .flatMap { list in list.visibleCells.map { $0.convert($0.bounds, to: window) } }
        }
        for _ in 0..<100 where !cards().contains(where: { $0.minX > 700 }) {
            try await Task.sleep(for: .milliseconds(50))
        }
        try await Task.sleep(for: .milliseconds(500))
        window.layoutIfNeeded()

        let first = cards().filter { $0.minX < 700 }
        let second = cards().filter { $0.minX > 700 }
        #expect(!first.isEmpty && first.allSatisfy { abs($0.minX - 312) < 0.5 && abs($0.width - 504) < 0.5 }, "\(first)")
        #expect(!second.isEmpty && second.allSatisfy { abs($0.minX - 840) < 0.5 && abs($0.width - 504) < 0.5 }, "\(second)")
    }

    // Turned wide, Home shows two lists. Turned back, a second list left hidden would stay in the accessibility
    // tree, and the navigation bar could follow it and draw no large title.
    @Test func `Home turned wide and back draws its large title over one list`() async throws {
        try await withTemporaryServices(preparing: { $0.onboardingComplete = true }) { services in
            let window = try await show(AppShell(), services, width: 440, height: 956)
            defer { close(window) }
            @MainActor func turn(width: CGFloat, height: CGFloat, sizeClass: UIUserInterfaceSizeClass) async throws {
                window.traitOverrides.horizontalSizeClass = sizeClass
                window.frame.size = CGSize(width: width, height: height)
                try await pause()
                window.layoutIfNeeded()
            }
            // An iPad's floating tab bar is a collection view too.
            @MainActor func lists() -> Int {
                views(UICollectionView.self, in: window).filter { !"\(type(of: $0))".contains("TabBar") }.count
            }
            try await turn(width: 956, height: 440, sizeClass: .regular)
            try #require(lists() == 2)

            try await turn(width: 440, height: 956, sizeClass: .compact)

            #expect(lists() == 1)
            let title = try #require(
                views(UILabel.self, in: window).first { $0.text == "Home" && $0.font.pointSize > 30 })
            // A collapsed bar keeps the label and draws nothing there, so the pixels are read.
            let drawn = try words(
                in: snapshot(window), title.convert(title.bounds, to: window).insetBy(dx: -4, dy: -4))
            #expect(drawn.contains("Home"), "\(drawn)")
        }
    }

    @Test(arguments: [(CGFloat(440), CGFloat(16)), (669, 34.5), (1032, 216)])
    func `The title lines up with the cards of one column`(width: CGFloat, leading: CGFloat) {
        #expect(HomePlacement.oneColumn.cardLeading(width: width) == leading)
    }

    // The first card of the second group starts 20 pt below the middle of the fold, and never above its own place.
    @Test(arguments: [(CGFloat(400), CGFloat(95)), (495, 0), (700, 0)])
    func `The second group of one scroll starts below the fold`(cardTop: CGFloat, space: CGFloat) {
        #expect(HomePlacement.spaceAboveSecondGroup(cardTop: cardTop, foldMidY: 475) == space)
    }
}
