import Foundation
import PrayerKit
import SwiftUI
import Testing
import UIKit
@testable import PrayerApp

private let fixtureURL = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    .appendingPathComponent("contracts/db/long-upgraded.db")

@MainActor
private func withDatabase(_ body: (PrayerDatabase) async throws -> Void) async throws {
    let copy = FileManager.default.temporaryDirectory
        .appendingPathComponent("PrayerSessionTests-\(UUID().uuidString).db")
    try FileManager.default.copyItem(at: fixtureURL, to: copy)
    defer {
        for suffix in ["", "-journal", "-wal", "-shm"] {
            try? FileManager.default.removeItem(atPath: copy.path + suffix)
        }
    }
    let database = try PrayerDatabase(path: copy.path)
    defer { try? database.close() }
    try await body(database)
}

@MainActor
private func addPrayers(_ titles: [String], card: Int64, to database: PrayerDatabase) throws -> [PrayerListItem] {
    let store = PrayerStore(database: database)
    let ids = try titles.map { try store.create(PrayerDraft(prayerCardId: card, title: $0, tagIds: []), now: .now) }
    return try store.prayers(segment: .active, isSessionUnlocked: false).items(withIds: ids)
}

@MainActor
private func addCard(_ title: String, prayers: [String], to database: PrayerDatabase) throws -> [PrayerListItem] {
    let preferences = AppPreferences(defaults: UserDefaults(suiteName: "PrayerSessionTests-\(UUID().uuidString)")!)
    let card = try CardMutations(database: database, preferences: preferences)
        .create(CardDraft(title: title), now: .now)
    return try addPrayers(prayers, card: card.id, to: database)
}

/// A session over one card for each group of titles, in that order.
@MainActor
private func withSession(
    cards: [[String]], reconcile: @escaping () -> Void = {},
    _ body: (PrayerSession, PrayerDatabase, [Int64]) async throws -> Void
) async throws {
    try await withDatabase { database in
        let items = try cards.flatMap { try addCard("Card \($0[0])", prayers: $0, to: database) }
        let session = try #require(PrayerSession(items: items, database: database, reconcile: reconcile))
        try await body(session, database, items.map(\.record.id))
    }
}

/// A session over prayers of one card.
@MainActor
private func withSession(
    titles: [String],
    _ body: (PrayerSession, PrayerDatabase, [Int64]) async throws -> Void
) async throws {
    try await withDatabase { database in
        let items = try addPrayers(titles, card: 2, to: database)
        let session = try #require(PrayerSession(items: items, database: database))
        try await body(session, database, items.map(\.record.id))
    }
}

/// The prayers each face holds, as their titles.
@MainActor
private func faceTitles(_ session: PrayerSession) -> [[String]] {
    session.faces.map { $0.items.map(\.record.title) }
}

/// Heights as the view would report them: with the defaults, a face under its name has `faceHeight - 60`.
@MainActor
private func measured(
    _ session: PrayerSession, faceHeight: CGFloat, numberedName: CGFloat = 50
) -> PrayerSession.FaceMeasurements {
    var measurements = PrayerSession.FaceMeasurements()
    measurements.faceSize = CGSize(width: 440, height: faceHeight)
    measurements.spacing = 10
    for item in session.items {
        measurements.nameHeights[item.record.prayerCardId] = 50
        measurements.numberedNameHeights[item.record.prayerCardId] = numberedName
        measurements.prayerHeights[item.record.id] = 100
    }
    return measurements
}

@MainActor
private func recorded(_ ids: [Int64], in database: PrayerDatabase) throws -> [Int] {
    try ids.map { try database.interactionCount(prayerId: $0) }
}

@MainActor
private func isStoredAnswered(_ id: Int64, in database: PrayerDatabase) throws -> Bool {
    try PrayerStore(database: database).prayers(segment: .answered, isSessionUnlocked: false)
        .contains { $0.record.id == id }
}

/// The session screen in a window, so the faces come from the heights the screen measures.
@MainActor
private func show(_ session: PrayerSession, textSize: UIContentSizeCategory = .large) throws -> UIWindow {
    let preferences = AppPreferences(defaults: UserDefaults(suiteName: "PrayerSessionTests-\(UUID().uuidString)")!)
    let controller = UIHostingController(
        rootView: PrayerSessionView(session: session).environment(AppServices(preferences: preferences)))
    controller.traitOverrides.preferredContentSizeCategory = textSize
    return try hostedWindow(controller, frame: CGRect(x: 0, y: 0, width: 440, height: 956), sizeClass: .compact)
}

@MainActor
private func close(_ window: UIWindow) {
    window.isHidden = true
    AppDelegate.setPrayerSessionActive(false)
}

private func settle() async throws {
    try await Task.sleep(for: .milliseconds(900))
}

private struct WriteFailure: Error {}

@MainActor
@Suite struct PrayerSessionTests {
    @Test func holdsProtectedPrayersOnlyForHiddenCards() async throws {
        try await withSession(titles: ["holdsProtectedVisible"]) { visible, database, _ in
            #expect(!visible.holdsProtectedPrayers(database: database))
            let preferences = AppPreferences(defaults: UserDefaults(suiteName: "PrayerSessionTests-\(UUID().uuidString)")!)
            let card = try CardMutations(database: database, preferences: preferences)
                .create(CardDraft(title: "Hidden holdsProtected", protectionMode: .hidden), now: .now)
            let store = PrayerStore(database: database)
            _ = try store.create(PrayerDraft(prayerCardId: card.id, title: "holdsProtectedSecret"), now: .now)
            let items = try store.prayers(segment: .active, isSessionUnlocked: true)
            let mixed = try #require(PrayerSession(items: items, database: database))
            #expect(mixed.holdsProtectedPrayers(database: database))
        }
    }

    @Test func emptyListIsNil() async throws {
        try await withSession(titles: ["emptyListIsNil"]) { _, database, _ in
            #expect(PrayerSession(items: [], database: database) == nil)
        }
    }

    @Test func `Cards follow their first appearance and keep their prayers in session order`() async throws {
        try await withSession(cards: [["orderA1", "orderA2"], ["orderB1"]]) { session, database, _ in
            let interleaved = [session.items[0], session.items[2], session.items[1]]
            let mixed = try #require(PrayerSession(items: interleaved, database: database))
            #expect(faceTitles(mixed) == [["orderA1", "orderA2"], ["orderB1"]])
            #expect(mixed.faces.map(\.cardIndex) == [0, 1])
            #expect(mixed.cardCount == 2)
            #expect(mixed.faces.map(\.count) == [1, 1])
        }
    }

    @Test func `Two cards with the same name stay separate`() async throws {
        try await withSession(cards: [["sameA"], ["sameB"]]) { session, database, _ in
            let named = session.items.map { item in
                var item = item
                item.cardTitle = "Sarah"
                return item
            }
            let same = try #require(PrayerSession(items: named, database: database))
            #expect(faceTitles(same) == [["sameA"], ["sameB"]])
            #expect(same.cardCount == 2)
        }
    }

    @Test(arguments: [
        (CGFloat(320), [0..<3]),
        (CGFloat(319), [0..<2, 2..<3]),
        (CGFloat(100), [0..<1, 1..<2, 2..<3]),
    ])
    func `A face holds as many whole prayers as its height allows`(available: CGFloat, faces: [Range<Int>]) {
        #expect(PrayerSession.faceRanges(
            prayerHeights: [100, 100, 100], spacing: 10, available: available, isAccessibilitySize: false) == faces)
    }

    @Test func `A prayer taller than a face has one to itself`() {
        #expect(PrayerSession.faceRanges(
            prayerHeights: [50, 500, 50], spacing: 10, available: 200, isAccessibilitySize: false)
            == [0..<1, 1..<2, 2..<3])
    }

    @Test func `At accessibility sizes a face holds one prayer`() {
        #expect(PrayerSession.faceRanges(
            prayerHeights: [10, 10], spacing: 10, available: 1000, isAccessibilitySize: true) == [0..<1, 1..<2])
    }

    @Test func `A card on several faces numbers them, under a name that holds the number`() async throws {
        try await withSession(cards: [["numA", "numB", "numC"], ["numD", "numE"]]) { session, _, _ in
            session.regroup(measured(session, faceHeight: 270, numberedName: 80))
            #expect(faceTitles(session) == [["numA"], ["numB"], ["numC"], ["numD", "numE"]])
            #expect(session.faces.map(\.number) == [1, 2, 3, 1])
            #expect(session.faces.map(\.count) == [3, 3, 3, 1])
            #expect(session.faces.map(\.cardIndex) == [0, 0, 0, 1])
            #expect(session.cardCount == 2)
        }
    }

    @Test func `Each card is one face until every height is in`() async throws {
        try await withSession(titles: ["partA", "partB"]) { session, _, ids in
            var partial = measured(session, faceHeight: 170)
            partial.prayerHeights[ids[1]] = nil
            session.regroup(partial)
            #expect(faceTitles(session) == [["partA", "partB"]])
            session.regroup(measured(session, faceHeight: 0))
            #expect(faceTitles(session) == [["partA", "partB"]])
        }
    }

    @Test func `Next records every prayer on the face and moves to the next card`() async throws {
        try await withSession(cards: [["nextA", "nextB"], ["nextC"]]) { session, database, ids in
            session.next()
            try #expect(recorded(ids, in: database) == [1, 1, 0])
            #expect(session.faceIndex == 1)
            #expect(session.moves == 1)
        }
    }

    @Test func nextOnLastCompletes() async throws {
        try await withSession(cards: [["lastA"], ["lastB"]]) { session, database, ids in
            session.next()
            session.next()
            #expect(session.isComplete)
            session.next()
            try #expect(recorded(ids, in: database) == [1, 1])
            #expect(session.faceIndex == 2)
            #expect(session.moves == 2)
        }
    }

    @Test func previousWritesNothing() async throws {
        try await withSession(cards: [["prevA"], ["prevB"]]) { session, database, ids in
            session.previous()
            #expect(session.moves == 0)
            session.next()
            session.previous()
            #expect(session.faceIndex == 0)
            #expect(session.isFirst)
            #expect(session.moves == 2)
            try #expect(recorded(ids, in: database) == [1, 0])
        }
    }

    @Test func `Previous from completion goes back to the last face`() async throws {
        try await withSession(cards: [["endA"], ["endB"]]) { session, database, ids in
            session.next()
            session.next()
            session.previous()
            #expect(session.faceIndex == 1)
            #expect(!session.isComplete)
            try #expect(recorded(ids, in: database) == [1, 1])
        }
    }

    @Test func swipeMoveMatchesButtons() async throws {
        try await withSession(cards: [["swipeA"], ["swipeB"]]) { session, database, ids in
            session.move(to: 1, layout: session.layout)
            try #expect(recorded(ids, in: database) == [1, 0])
            session.move(to: 0, layout: session.layout)
            try #expect(recorded(ids, in: database) == [1, 0])
            #expect(session.faceIndex == 0)
        }
    }

    @Test func `A regrouping keeps the first prayer on screen, records nothing and is no move`() async throws {
        try await withSession(titles: ["keepA", "keepB", "keepC", "keepD", "keepE"]) { session, database, ids in
            session.regroup(measured(session, faceHeight: 270))
            session.next()
            let before = session.layout
            session.regroup(measured(session, faceHeight: 160))
            #expect(faceTitles(session)[session.faceIndex] == ["keepC"])
            // The pager writing its selection back during the change carries the earlier layout.
            session.move(to: session.faceIndex + 1, layout: before)
            session.move(to: session.faceIndex - 1, layout: before)
            #expect(faceTitles(session)[session.faceIndex] == ["keepC"])
            session.regroup(measured(session, faceHeight: 600))
            #expect(session.faceIndex == 0)
            #expect(session.moves == 1)
            try #expect(recorded(ids, in: database) == [1, 1, 0, 0, 0])
        }
    }

    @Test func `A regrouping on the completion screen stays there`() async throws {
        try await withSession(titles: ["doneA", "doneB", "doneC"]) { session, database, ids in
            session.next()
            session.regroup(measured(session, faceHeight: 160))
            #expect(session.isComplete)
            #expect(session.faceIndex == 3)
            #expect(session.moves == 1)
            try #expect(recorded(ids, in: database) == [1, 1, 1])
        }
    }

    // While complete the view holds the earlier face height, so going back is measured again.
    @Test func `Going back after a change on the completion screen shows the last face`() async throws {
        try await withSession(titles: ["backA", "backB", "backC", "backD", "backE"]) { session, _, _ in
            session.next()
            session.regroup(measured(session, faceHeight: 370))
            session.previous()
            session.regroup(measured(session, faceHeight: 270))
            #expect(faceTitles(session)[session.faceIndex] == ["backE"])
            #expect(session.faceIndex == session.faces.count - 1)
        }
    }

    @Test func `A circle marks its prayer answered and then active, on the same face`() async throws {
        var reconciled = 0
        try await withSession(cards: [["tapA", "tapB"]], reconcile: { reconciled += 1 }) { session, database, ids in
            let item = session.items[1]
            session.toggleAnswered(item)
            #expect(session.isAnswered(item))
            #expect(!session.isAnswered(session.items[0]))
            try #expect(isStoredAnswered(ids[1], in: database))
            #expect(reconciled == 1)
            session.toggleAnswered(item)
            #expect(!session.isAnswered(item))
            try #expect(!isStoredAnswered(ids[1], in: database))
            #expect(reconciled == 2)
            #expect(session.faceIndex == 0)
            #expect(session.moves == 0)
            try #expect(recorded(ids, in: database) == [0, 0])
        }
    }

    @Test func `A prayer marked answered still shows checked after Previous`() async throws {
        try await withSession(cards: [["checkA"], ["checkB"]]) { session, _, _ in
            session.toggleAnswered(session.items[0])
            session.next()
            session.previous()
            #expect(session.isAnswered(session.items[0]))
        }
    }

    @Test func `An item that arrives answered starts checked`() async throws {
        try await withSession(titles: ["startA"]) { session, database, _ in
            var item = session.items[0]
            item.record.isAnswered = true
            let answered = try #require(PrayerSession(items: [item], database: database))
            #expect(answered.isAnswered(item))
            answered.toggleAnswered(item)
            #expect(!answered.isAnswered(item))
        }
    }

    @Test(arguments: [false, true])
    func `A failed mark or unmark shows the error and changes nothing`(isAnswered: Bool) async throws {
        try await withSession(titles: ["failA", "failB"]) { source, _, _ in
            var items = source.items
            items[0].record.isAnswered = isAnswered
            var reconciled = 0
            let session = try #require(PrayerSession(
                items: items, recordPrayed: { _ in }, markAnswered: { _ in throw WriteFailure() },
                markActive: { _ in throw WriteFailure() }, reconcile: { reconciled += 1 }))
            session.toggleAnswered(items[0])
            #expect(session.errorMessage != nil)
            #expect(session.isAnswered(items[0]) == isAnswered)
            #expect(session.faceIndex == 0)
            #expect(reconciled == 0)
        }
    }

    @Test func `A failed prayed write still moves on and records the other prayers`() async throws {
        try await withSession(titles: ["writeA", "writeB"]) { source, _, ids in
            var tried: [Int64] = []
            let session = try #require(PrayerSession(
                items: source.items,
                recordPrayed: {
                    tried.append($0)
                    throw WriteFailure()
                },
                markAnswered: { _ in }, markActive: { _ in }))
            session.next()
            #expect(tried == ids)
            #expect(session.isComplete)
        }
    }

    @Test func `A move announces the card's position and name`() async throws {
        try await withSession(cards: [["sayA"], ["sayB"]]) { session, _, _ in
            session.next()
            #expect(session.positionAnnouncement == "Card 2 of 2. Card sayB")
            session.next()
            #expect(session.positionAnnouncement == "Prayer session complete")
        }
    }

    @Test func `A circle's label names its prayer and state`() {
        #expect(PrayerSession.circleLabel("Peace for Eli", isAnswered: false) == "Mark Answered, Peace for Eli")
        #expect(PrayerSession.circleLabel("Peace for Eli", isAnswered: true) == "Answered, Peace for Eli")
    }

    @Test(arguments: [
        (CGSize(width: 120, height: 20), true),
        (CGSize(width: -120, height: 0), false),
        (CGSize(width: 80, height: 200), false),
        (CGSize(width: 20, height: 0), false),
    ])
    func `Only a swipe right goes back from completion`(translation: CGSize, isBack: Bool) {
        #expect(PrayerSession.isSwipeBack(translation) == isBack)
    }

    @Test func autoIntervalNormalizes() {
        for value in [30, 60, 120] { #expect(PrayerSession.autoInterval(stored: value) == value) }
        for value in [0, 45, 300] { #expect(PrayerSession.autoInterval(stored: value) == 30) }
    }
}

// Serialized because each test owns the key window.
@MainActor
@Suite(.serialized) struct PrayerSessionScreenTests {
    private let titles = (1...24).map { "Prayer number \($0)" }

    @Test func `The measured height splits a card, and a new size keeps the first prayer on screen`() async throws {
        try await withSession(cards: [titles]) { session, database, ids in
            let window = try show(session)
            defer { close(window) }
            try await settle()
            let tall = session.faces.count
            try #require(tall > 1 && tall < titles.count)

            session.next()
            try await settle()
            let first = try #require(session.face?.items.first?.record.id)
            let prayed = try recorded(ids, in: database)
            let moves = session.moves

            window.frame = CGRect(x: 0, y: 0, width: 440, height: 600)
            try await settle()

            #expect(session.faces.count > tall)
            #expect(session.face?.items.contains { $0.record.id == first } == true)
            #expect(session.moves == moves)
            try #expect(recorded(ids, in: database) == prayed)
        }
    }

    @Test func `The completion screen stays, and going back shows the last face`() async throws {
        try await withSession(cards: [titles]) { session, _, _ in
            let window = try show(session)
            defer { close(window) }
            try await settle()
            let layout = session.layout

            while !session.isComplete { session.next() }
            try await settle()
            #expect(session.isComplete)
            #expect(session.layout == layout)

            session.previous()
            try await settle()
            #expect(session.layout == layout)
            #expect(session.faceIndex == session.faces.count - 1)
        }
    }

    @Test func `The largest text size gives each prayer a face`() async throws {
        try await withSession(cards: [["bigA", "bigB", "bigC"]]) { session, _, _ in
            let window = try show(session, textSize: .accessibilityExtraExtraExtraLarge)
            defer { close(window) }
            try await settle()

            #expect(faceTitles(session) == [["bigA"], ["bigB"], ["bigC"]])
        }
    }
}
