import Foundation
import GRDB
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
    return try store.prayers(segment: .active, isSessionUnlocked: false, includingArchivedCards: true)
        .items(withIds: ids)
}

@MainActor
private func addCard(
    _ title: String, prayers: [String], boxId: Int64 = 0, to database: PrayerDatabase
) throws -> [PrayerListItem] {
    let preferences = AppPreferences(defaults: UserDefaults(suiteName: "PrayerSessionTests-\(UUID().uuidString)")!)
    let card = try CardMutations(database: database, preferences: preferences)
        .create(CardDraft(title: title, boxId: boxId), now: .now)
    return try addPrayers(prayers, card: card.id, to: database)
}

/// A card to make, in the collection of this name or, with none, in Loose Cards.
private struct CardSpec {
    let title: String
    var collection: String?
    var prayers: [String]

    init(_ title: String, in collection: String? = nil, prayers: [String]? = nil) {
        self.title = title
        self.collection = collection
        self.prayers = prayers ?? ["\(title) prayer"]
    }
}

/// The cards' prayers, card by card in the order given.
@MainActor
private func addCards(_ cards: [CardSpec], to database: PrayerDatabase) throws -> [PrayerListItem] {
    let collections = CollectionStore(database: database)
    var boxIds: [String: Int64] = [:]
    return try cards.flatMap { card in
        var boxId: Int64 = 0
        if let name = card.collection {
            boxId = try boxIds[name] ?? collections.create(name: name, now: .now).id
            boxIds[name] = boxId
        }
        return try addCard(card.title, prayers: card.prayers, boxId: boxId, to: database)
    }
}

/// A session over cards in collections, started as the app starts one.
@MainActor
private func withSession(
    over cards: [CardSpec], keepsOrder: Bool = false,
    _ body: (PrayerSession, PrayerDatabase) async throws -> Void
) async throws {
    try await withDatabase { database in
        let items = try addCards(cards, to: database)
        let session = try #require(try PrayerSession(items: items, database: database, keepsOrder: keepsOrder))
        try await body(session, database)
    }
}

/// The names of the session's cards, in the order it runs them.
@MainActor
private func cardTitles(_ session: PrayerSession) -> [String] {
    session.cards.map { $0[0].cardTitle }
}

/// A session over one card for each group of titles, in that order.
@MainActor
func withSession(
    cards: [[String]], reconcile: @escaping () -> Void = {},
    _ body: (PrayerSession, PrayerDatabase, [Int64]) async throws -> Void
) async throws {
    try await withDatabase { database in
        let items = try cards.flatMap { try addCard("Card \($0[0])", prayers: $0, to: database) }
        let session = try #require(try PrayerSession(items: items, database: database, reconcile: reconcile))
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
        let session = try #require(try PrayerSession(items: items, database: database))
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
    try PrayerStore(database: database)
        .prayers(segment: .answered, isSessionUnlocked: false, includingArchivedCards: true)
        .contains { $0.record.id == id }
}

/// Makes the prayed write for these prayers throw, after any earlier prayer of their face was written.
@MainActor
private func failPrayedWrites(for ids: [Int64], in database: PrayerDatabase) throws {
    try database.dbQueue.write { db in
        try db.execute(sql: """
            CREATE TRIGGER FailPrayed BEFORE INSERT ON PrayerInteraction
            WHEN NEW.PrayerId IN (\(ids.map(String.init).joined(separator: ",")))
            BEGIN SELECT RAISE(ABORT, 'write failed'); END
            """)
    }
}

@MainActor
private func allowPrayedWrites(in database: PrayerDatabase) throws {
    try database.dbQueue.write { try $0.execute(sql: "DROP TRIGGER FailPrayed") }
}

@MainActor
private func tagRecentlyNotified(_ ids: [Int64], in database: PrayerDatabase) throws {
    let tags = TagStore(database: database)
    try tags.seedSystemTags(now: .now)
    let tag = try #require(try tags.recentlyNotifiedTagId())
    try database.dbQueue.write { db in
        for id in ids {
            try db.execute(
                sql: "INSERT INTO PrayerCardTag (PrayerCardId, PrayerTagId, PrayerRequestId, CreatedAt) VALUES (0, ?, ?, 0)",
                arguments: [tag, id])
        }
    }
}

@MainActor
private func isRecentlyNotified(_ ids: [Int64], in database: PrayerDatabase) throws -> [Bool] {
    let tag = try #require(try TagStore(database: database).recentlyNotifiedTagId())
    let items = try PrayerStore(database: database)
        .prayers(segment: .all, isSessionUnlocked: false, includingArchivedCards: true)
    return ids.map { id in items.contains { $0.record.id == id && $0.tagIds.contains(tag) } }
}

/// The session screen in a window, so the faces come from the heights the screen measures.
@MainActor
func showSession(_ session: PrayerSession, textSize: UIContentSizeCategory = .large) throws -> UIWindow {
    let preferences = AppPreferences(defaults: UserDefaults(suiteName: "PrayerSessionTests-\(UUID().uuidString)")!)
    let controller = UIHostingController(
        rootView: PrayerSessionView(session: session).environment(AppServices(preferences: preferences)))
    controller.traitOverrides.preferredContentSizeCategory = textSize
    return try hostedWindow(controller, frame: CGRect(x: 0, y: 0, width: 440, height: 956), sizeClass: .compact)
}

@MainActor
func closeSession(_ window: UIWindow) {
    window.isHidden = true
    AppDelegate.setPrayerSessionActive(false)
}

private func settle() async throws {
    try await Task.sleep(for: .milliseconds(900))
}

private struct WriteFailure: Error {}

private struct SessionCover: View {
    @Environment(AppServices.self) private var services

    var body: some View {
        Color.clear.fullScreenCover(item: Bindable(services).prayerSession) { PrayerSessionView(session: $0) }
    }
}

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
            let items = try store.prayers(segment: .active, isSessionUnlocked: true, includingArchivedCards: true)
            let mixed = try #require(try PrayerSession(items: items, database: database))
            #expect(mixed.holdsProtectedPrayers(database: database))
        }
    }

    @Test func emptyListIsNil() async throws {
        try await withSession(titles: ["emptyListIsNil"]) { _, database, _ in
            let none = try PrayerSession(items: [], database: database)
            #expect(none == nil)
        }
    }

    @Test func `Cards follow their first appearance and keep their prayers in session order`() async throws {
        try await withSession(cards: [["orderA1", "orderA2"], ["orderB1"]]) { session, database, _ in
            let interleaved = [session.items[0], session.items[2], session.items[1]]
            let mixed = try #require(try PrayerSession(items: interleaved, database: database, keepsOrder: true))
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
            let same = try #require(try PrayerSession(items: named, database: database))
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

    @Test func `A regrouping keeps the first prayer on screen, records nothing and is no move`() async throws {
        try await withSession(titles: ["keepA", "keepB", "keepC", "keepD", "keepE"]) { session, database, ids in
            session.regroup(measured(session, faceHeight: 270))
            session.next()
            session.regroup(measured(session, faceHeight: 160))
            #expect(faceTitles(session)[session.faceIndex] == ["keepC"])
            session.regroup(measured(session, faceHeight: 600))
            #expect(session.faceIndex == 0)
            #expect(session.moves == 1)
            try #expect(recorded(ids, in: database) == [1, 1, 0, 0, 0])
        }
    }

    @Test func `A grow and then a shrink come back to the face the last move showed`() async throws {
        try await withSession(titles: ["swingA", "swingB", "swingC", "swingD", "swingE", "swingF"]) { session, _, _ in
            session.regroup(measured(session, faceHeight: 380))
            session.next()
            session.regroup(measured(session, faceHeight: 720))
            try #require(session.faces.count == 1)
            session.regroup(measured(session, faceHeight: 380))
            #expect(faceTitles(session)[session.faceIndex] == ["swingD", "swingE", "swingF"])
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

    @Test func `A box checked and then cleared leaves Next recording every prayer`() async throws {
        try await withSession(titles: ["clearA", "clearB"]) { session, database, ids in
            session[isChecked: ids[0]] = true
            #expect(session[isChecked: ids[0]])
            session[isChecked: ids[0]] = false
            #expect(!session[isChecked: ids[0]])
            session.next()
            try #expect(recorded(ids, in: database) == [1, 1])
        }
    }

    @Test func `With some checked, Next records only those and the rest stay Recently Notified`() async throws {
        try await withSession(cards: [["someA", "someB", "someC"], ["someD"]]) { session, database, ids in
            try tagRecentlyNotified(ids, in: database)
            #expect(!session[isChecked: ids[0]])
            session[isChecked: ids[0]] = true
            session[isChecked: ids[2]] = true
            try #expect(recorded(ids, in: database) == [0, 0, 0, 0])
            #expect(session.moves == 0)

            session.next()
            try #expect(recorded(ids, in: database) == [1, 0, 1, 0])
            try #expect(isRecentlyNotified(ids, in: database) == [false, true, false, true])
            #expect(session.faceIndex == 1)
        }
    }

    @Test func `With all checked, Next records every prayer on the face`() async throws {
        try await withSession(titles: ["allA", "allB"]) { session, database, ids in
            for id in ids { session[isChecked: id] = true }
            session.next()
            try #expect(recorded(ids, in: database) == [1, 1])
        }
    }

    @Test func `A box is kept after Previous, and clearing it then leaves the record`() async throws {
        try await withSession(cards: [["heldA", "heldB"], ["heldC"]]) { session, database, ids in
            session[isChecked: ids[0]] = true
            session.next()
            session.previous()
            #expect(session[isChecked: ids[0]])
            try #expect(recorded(ids, in: database) == [1, 0, 0])

            session[isChecked: ids[0]] = false
            try #expect(recorded(ids, in: database) == [1, 0, 0])
        }
    }

    @Test func `Try Again writes the checked prayers the failed write tried`() async throws {
        try await withSession(titles: ["retryA", "retryB", "retryC"]) { session, database, ids in
            session[isChecked: ids[1]] = true
            try failPrayedWrites(for: [ids[1]], in: database)
            session.next()
            #expect(session.showsRecordingFailure)

            try allowPrayedWrites(in: database)
            session.showsRecordingFailure = false
            session.next()
            try #expect(recorded(ids, in: database) == [0, 1, 0])
            #expect(session.isComplete)
        }
    }

    @Test func `Continue Without Recording writes nothing and keeps the boxes`() async throws {
        try await withSession(cards: [["keptA", "keptB"], ["keptC"]]) { session, database, ids in
            session[isChecked: ids[0]] = true
            try failPrayedWrites(for: ids, in: database)
            session.next()
            session.showsRecordingFailure = false
            session.continueWithoutRecording()
            try #expect(recorded(ids, in: database) == [0, 0, 0])

            session.previous()
            #expect(session[isChecked: ids[0]])
            #expect(!session[isChecked: ids[1]])
        }
    }

    @Test func `After a new face split the rule applies to the face then shown`() async throws {
        try await withSession(titles: ["splitA", "splitB", "splitC"]) { session, database, ids in
            session[isChecked: ids[0]] = true
            session.regroup(measured(session, faceHeight: 270))
            try #require(faceTitles(session) == [["splitA", "splitB"], ["splitC"]])
            #expect(session[isChecked: ids[0]])

            session.next()
            session.next()
            try #expect(recorded(ids, in: database) == [1, 0, 1])
        }
    }

    @Test func `The line shows only while some but not all prayers on a face are checked`() async throws {
        try await withSession(cards: [["lineA", "lineB"], ["lineC", "lineD"]]) { session, _, ids in
            let first = session.faces[0]
            #expect(!session.showsCheckedLine(for: first))
            session[isChecked: ids[0]] = true
            #expect(session.showsCheckedLine(for: first))
            #expect(!session.showsCheckedLine(for: session.faces[1]))
            session[isChecked: ids[1]] = true
            #expect(!session.showsCheckedLine(for: first))
            session[isChecked: ids[0]] = false
            #expect(session.showsCheckedLine(for: first))
        }
    }

    @Test func `The face split keeps room for the line about checked prayers`() async throws {
        try await withSession(titles: ["roomA", "roomB"]) { session, _, _ in
            var measurements = measured(session, faceHeight: 270)
            session.regroup(measurements)
            try #require(faceTitles(session) == [["roomA", "roomB"]])

            measurements.checkedLineHeight = 30
            session.regroup(measurements)
            #expect(faceTitles(session) == [["roomA"], ["roomB"]])
        }
    }

    @Test func `Marking answered and checking I Prayed change apart from each other`() async throws {
        try await withSession(titles: ["apartA", "apartB"]) { session, database, ids in
            session.toggleAnswered(session.items[0])
            #expect(!session[isChecked: ids[0]])

            session[isChecked: ids[1]] = true
            #expect(!session.isAnswered(session.items[1]))
            try #expect(!isStoredAnswered(ids[1], in: database))

            session.toggleAnswered(session.items[1])
            session.toggleAnswered(session.items[1])
            #expect(session[isChecked: ids[1]])
        }
    }

    @Test func `An answered prayer is recorded by the same rule as the others on its face`() async throws {
        try await withSession(cards: [["ruleA", "ruleB"], ["ruleC", "ruleD"]]) { session, database, ids in
            session.toggleAnswered(session.items[0])
            session.next()
            session.toggleAnswered(session.items[2])
            session[isChecked: ids[3]] = true
            session.next()
            try #expect(recorded(ids, in: database) == [1, 1, 0, 1])
        }
    }

    @Test func `Going to another card records only the checked prayers, and the card left is not prayed`() async throws {
        try await withSession(cards: [["goA", "goB"], ["goC"]]) { session, database, ids in
            session[isChecked: ids[0]] = true
            session.goToCard(1)
            try #expect(recorded(ids, in: database) == [1, 0, 0])
            #expect(!session.isPrayed(card: 0))
        }
    }

    @Test func `Mark Answered and then Mark Active change the prayer on the same face`() async throws {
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
            let answered = try #require(try PrayerSession(items: [item], database: database))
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
            let session = try #require(try PrayerSession(
                items: items, recordPrayed: { _ in }, markAnswered: { _ in throw WriteFailure() },
                markActive: { _ in throw WriteFailure() }, reconcile: { reconciled += 1 }))
            session.toggleAnswered(items[0])
            #expect(session.errorMessage != nil)
            #expect(session.isAnswered(items[0]) == isAnswered)
            #expect(session.faceIndex == 0)
            #expect(reconciled == 0)
        }
    }

    @Test func `A failed prayed write keeps the face, makes no move and keeps its message apart`() async throws {
        try await withSession(titles: ["writeA", "writeB"]) { source, _, ids in
            var tried: [[Int64]] = []
            let spoken = RecordedAnnouncements()
            let session = try #require(try PrayerSession(
                items: source.items,
                recordPrayed: {
                    tried.append($0)
                    throw WriteFailure()
                },
                markAnswered: { _ in }, markActive: { _ in }, announce: spoken.record))
            session.next()
            #expect(tried == [ids])
            #expect(spoken.messages == [])
            #expect(session.faceIndex == 0)
            #expect(session.moves == 0)
            #expect(session.showsRecordingFailure)
            #expect(session.recordingFailure == WriteFailure().localizedDescription)
            #expect(session.errorMessage == nil)
            session.showsRecordingFailure = false
            #expect(session.recordingFailure == nil)
        }
    }

    @Test func `Try Again that fails and then works records the face once, all or nothing`() async throws {
        try await withSession(cards: [["againA", "againB"], ["againC"]]) { session, database, ids in
            try tagRecentlyNotified(ids, in: database)
            try failPrayedWrites(for: [ids[1]], in: database)
            session.next()
            #expect(session.showsRecordingFailure)

            session.showsRecordingFailure = false
            session.next()
            #expect(session.showsRecordingFailure)
            #expect(session.faceIndex == 0)
            try #expect(recorded(ids, in: database) == [0, 0, 0])
            try #expect(isRecentlyNotified(ids, in: database) == [true, true, true])

            try allowPrayedWrites(in: database)
            session.showsRecordingFailure = false
            session.next()
            #expect(!session.showsRecordingFailure)
            #expect(session.faceIndex == 1)
            #expect(session.moves == 1)
            try #expect(recorded(ids, in: database) == [1, 1, 0])
            try #expect(isRecentlyNotified(ids, in: database) == [false, false, true])
        }
    }

    @Test func `Continue Without Recording leaves a middle face and the last face unrecorded`() async throws {
        try await withSession(cards: [["skipA"], ["skipB"], ["skipC"]]) { session, database, ids in
            try tagRecentlyNotified(ids, in: database)
            session.next()
            try failPrayedWrites(for: ids, in: database)

            session.next()
            #expect(session.faceIndex == 1)
            session.showsRecordingFailure = false
            session.continueWithoutRecording()
            #expect(session.faceIndex == 2)
            #expect(session.moves == 2)
            #expect(session.positionAnnouncement == "Card 3 of 3. Card skipC")

            session.next()
            #expect(!session.isComplete)
            session.showsRecordingFailure = false
            session.continueWithoutRecording()
            #expect(session.isComplete)
            #expect(session.moves == 3)
            session.continueWithoutRecording()
            #expect(session.moves == 3)

            try #expect(recorded(ids, in: database) == [1, 0, 0])
            try #expect(isRecentlyNotified(ids, in: database) == [false, true, true])
        }
    }

    @Test func `A regrouping under the failure leaves Try Again the face then on screen`() async throws {
        try await withSession(titles: ["underA", "underB", "underC"]) { session, database, ids in
            try failPrayedWrites(for: ids, in: database)
            session.next()
            session.regroup(measured(session, faceHeight: 160))
            #expect(session.showsRecordingFailure)

            try allowPrayedWrites(in: database)
            session.showsRecordingFailure = false
            session.next()
            try #expect(recorded(ids, in: database) == [1, 0, 0])
            #expect(session.faceIndex == 1)
        }
    }

    @Test(arguments: [
        (false, true, true, true),
        (false, false, true, false),
        (false, true, false, false),
        (true, true, false, true),
    ])
    func `A failure pauses auto-advance only while it runs`(
        isPaused: Bool, isAuto: Bool, failed: Bool, expected: Bool
    ) {
        #expect(PrayerSession.isPaused(isPaused, isAuto: isAuto, recordingFailed: failed) == expected)
    }

    @Test func `A move announces the card's position and name`() async throws {
        try await withSession(cards: [["sayA"], ["sayB"]]) { session, _, _ in
            session.next()
            #expect(session.positionAnnouncement == "Card 2 of 2. Card sayB")
            session.next()
            #expect(session.positionAnnouncement == "Prayer session complete")
        }
    }

    @Test func `A move to one of a card's several faces announces the face as well`() async throws {
        try await withSession(cards: [["manyA"], ["manyB", "manyC", "manyD"]]) { session, _, _ in
            session.regroup(measured(session, faceHeight: 170))
            session.next()
            session.next()
            #expect(session.positionAnnouncement == "Card 2 of 2. Card manyB. 2 of 3")
        }
    }

    @Test func `A mark passes its change to be announced and a move the position, and nothing else does`() async throws {
        try await withSession(cards: [["tellA"], ["tellB", "tellC"]]) { source, _, ids in
            let spoken = RecordedAnnouncements()
            let session = try #require(try PrayerSession(
                items: source.items, recordPrayed: { _ in }, markAnswered: { _ in }, markActive: { _ in },
                announce: spoken.record))
            session.regroup(measured(session, faceHeight: 170))
            session[isChecked: ids[1]] = true
            #expect(spoken.messages == [])
            session.toggleAnswered(session.items[0])
            session.toggleAnswered(session.items[0])
            #expect(spoken.messages == ["tellA marked as answered", "tellA marked as active"])

            session.next()
            session.next()
            session.next()
            session.previous()
            #expect(spoken.messages.dropFirst(2) == [
                "Card 2 of 2. Card tellB. 1 of 2", "Card 2 of 2. Card tellB. 2 of 2", "Prayer session complete",
                "Card 2 of 2. Card tellB. 2 of 2",
            ])
        }
    }

    @Test func `Focus follows a move from the card or a control that goes, and otherwise stays`() async throws {
        try await withSession(cards: [["focusA", "focusB"]]) { session, _, ids in
            session.regroup(measured(session, faceHeight: 170))
            let card: [PrayerCardFocus] = [
                .name(face: ids[0]), .faceNumber(face: ids[0]), .title(prayer: ids[0]), .details(prayer: ids[0]),
                .checkbox(prayer: ids[0]), .more(prayer: ids[0]), .answeredMark(prayer: ids[0]),
                .checkedLine(face: ids[0]),
            ]
            let barButtons: [PrayerCardFocus] = [.previous, .pauseResume, .next]

            session.next()
            #expect(session.focus(afterMoveFrom: nil) == nil)
            for held in card + [.completionTitle, .done] {
                #expect(session.focus(afterMoveFrom: held) == .name(face: ids[1]))
            }
            for held in barButtons {
                #expect(session.focus(afterMoveFrom: held) == nil)
            }

            session.next()
            #expect(session.focus(afterMoveFrom: nil) == nil)
            for held in card + barButtons {
                #expect(session.focus(afterMoveFrom: held) == .completionTitle)
            }
        }
    }

    @Test func `The title names the current card's collection across its faces, and leaves on completion`() async throws {
        let cards = [CardSpec("Amy", prayers: ["titleA", "titleB"]), CardSpec("Bo", in: "Family title")]
        try await withSession(over: cards) { session, _ in
            session.regroup(measured(session, faceHeight: 170))
            #expect(session.canChooseCard)
            #expect(session.collectionName == "Loose Cards")
            session.next()
            #expect(session.collectionName == "Loose Cards")
            session.next()
            #expect(session.collectionName == "Family title")
            session.next()
            #expect(session.collectionName == nil)
        }
    }

    @Test func `A session over one card names its collection and has no other card to choose`() async throws {
        try await withSession(over: [CardSpec("Only", in: "Single title", prayers: ["onlyA", "onlyB"])]) { session, _ in
            #expect(!session.canChooseCard)
            #expect(session.collectionName == "Single title")
        }
    }

    @Test func `A session runs by collection as the Cards tab orders them, then by card name`() async throws {
        let cards = [
            CardSpec("Dot", in: "zoo order"), CardSpec("Cara", in: "Ark order"), CardSpec("Bea"),
            CardSpec("Abe", in: "zoo order", prayers: ["abeB", "abeA"]),
        ]
        try await withSession(over: cards) { session, _ in
            #expect(cardTitles(session) == ["Bea", "Cara", "Abe", "Dot"])
            #expect(faceTitles(session)[2] == ["abeA", "abeB"])
            let runs = session.collectionRuns
            #expect(runs.map { $0.collection?.name } == [nil, "Ark order", "zoo order"])
            #expect(runs.map { $0.cards.map(\.title) } == [["Bea"], ["Cara"], ["Abe", "Dot"]])
            #expect(runs.flatMap(\.cards).map(\.index) == [0, 1, 2, 3])
        }
    }

    @Test func `A session that keeps its given order heads each run of cards with their collection`() async throws {
        let cards = [
            CardSpec("Dot", in: "zoo kept"), CardSpec("Cara", in: "Ark kept"), CardSpec("Bea"),
            CardSpec("Abe", in: "zoo kept"),
        ]
        try await withSession(over: cards, keepsOrder: true) { session, _ in
            #expect(cardTitles(session) == ["Dot", "Cara", "Bea", "Abe"])
            let runs = session.collectionRuns
            #expect(runs.map { $0.collection?.name } == ["zoo kept", "Ark kept", nil, "zoo kept"])
            #expect(Set(runs.map(\.id)).count == 4)
        }
    }

    @Test func `A session whose collections can't be read does not start`() async throws {
        try await withDatabase { database in
            let items = try addPrayers(["unreadA"], card: 2, to: database)
            try database.close()
            #expect(throws: (any Error).self) {
                _ = try PrayerSession(items: items, database: database)
            }
        }
    }

    @Test func `Going forward to a card records the face left and none passed over`() async throws {
        try await withSession(cards: [["goA1", "goA2"], ["goB"], ["goC"]]) { session, database, ids in
            session.goToCard(2)
            try #expect(recorded(ids, in: database) == [1, 1, 0, 0])
            #expect(faceTitles(session)[session.faceIndex] == ["goC"])
            #expect(session.moves == 1)
        }
    }

    @Test func `Going to a card shows its first face, forward or back`() async throws {
        try await withSession(cards: [["faceA1", "faceA2"], ["faceB1", "faceB2"]]) { session, database, ids in
            session.regroup(measured(session, faceHeight: 170))
            session.goToCard(1)
            #expect(faceTitles(session)[session.faceIndex] == ["faceB1"])
            session.next()
            session.goToCard(0)
            #expect(faceTitles(session)[session.faceIndex] == ["faceA1"])
            try #expect(recorded(ids, in: database) == [1, 0, 1, 1])
            session.regroup(measured(session, faceHeight: 600))
            #expect(session.faceIndex == 0)
        }
    }

    @Test func `Going to the current card stays on the face and records nothing`() async throws {
        try await withSession(cards: [["stayA", "stayB"], ["stayC"]]) { session, database, ids in
            session.regroup(measured(session, faceHeight: 170))
            session.next()
            session.goToCard(0)
            #expect(session.faceIndex == 1)
            #expect(session.moves == 1)
            try #expect(recorded(ids, in: database) == [1, 0, 0])
        }
    }

    @Test func `Going to a card announces it once, and focus goes to its name`() async throws {
        try await withSession(cards: [["jumpA"], ["jumpB"], ["jumpC"]]) { source, _, ids in
            let spoken = RecordedAnnouncements()
            let session = try #require(try PrayerSession(
                items: source.items, recordPrayed: { _ in }, markAnswered: { _ in }, markActive: { _ in },
                announce: spoken.record))
            session.goToCard(2)
            #expect(spoken.messages == ["Card 3 of 3. Card jumpC"])
            #expect(session.focus(afterMoveFrom: .name(face: ids[0])) == .name(face: ids[2]))
        }
    }

    @Test func `A failed write on the way to a card goes there on Try Again, once the write works`() async throws {
        try await withSession(cards: [["retryA"], ["retryB"], ["retryC"]]) { session, database, ids in
            try failPrayedWrites(for: ids, in: database)
            session.goToCard(2)
            #expect(session.showsRecordingFailure)
            #expect(session.faceIndex == 0)
            #expect(session.moves == 0)

            session.showsRecordingFailure = false
            session.tryAgain()
            #expect(session.showsRecordingFailure)
            #expect(session.faceIndex == 0)

            try allowPrayedWrites(in: database)
            session.showsRecordingFailure = false
            session.tryAgain()
            #expect(session.faceIndex == 2)
            #expect(session.moves == 1)
            try #expect(recorded(ids, in: database) == [1, 0, 0])
        }
    }

    @Test func `Continue Without Recording after a failed write goes to the chosen card`() async throws {
        try await withSession(cards: [["pastA"], ["pastB"], ["pastC"]]) { session, database, ids in
            try failPrayedWrites(for: ids, in: database)
            session.goToCard(2)
            session.showsRecordingFailure = false
            session.continueWithoutRecording()
            #expect(session.faceIndex == 2)
            #expect(session.moves == 1)
            try #expect(recorded(ids, in: database) == [0, 0, 0])
        }
    }

    @Test func `A failed Next after a failed move to a card goes on to the next face`() async throws {
        try await withSession(cards: [["thenA"], ["thenB"], ["thenC"]]) { session, database, ids in
            try failPrayedWrites(for: ids, in: database)
            session.goToCard(2)
            session.showsRecordingFailure = false
            session.next()
            session.showsRecordingFailure = false
            session.continueWithoutRecording()
            #expect(session.faceIndex == 1)
        }
    }

    @Test func `A card reads Prayed once all its prayers are recorded`() async throws {
        try await withSession(cards: [["markA", "markB"], ["markC"]]) { session, database, ids in
            session.regroup(measured(session, faceHeight: 170))
            session.next()
            #expect(!session.isPrayed(card: 0))
            session.next()
            #expect(session.isPrayed(card: 0))
            #expect(!session.isPrayed(card: 1))

            try failPrayedWrites(for: ids, in: database)
            session.next()
            session.showsRecordingFailure = false
            session.continueWithoutRecording()
            #expect(!session.isPrayed(card: 1))
        }
    }

    @Test func `Completion after every card was shown says all were prayed through`() async throws {
        try await withSession(cards: [["allA"], ["allB"]]) { session, _, _ in
            session.next()
            session.next()
            #expect(session.completionMessage == "You've prayed through all your cards")
        }
    }

    // The face beside the card half folded wide is read and never shown as the card.
    @Test func `Completion with a card never shown says the end was reached, until it is shown`() async throws {
        try await withSession(cards: [["endsA"], ["endsB"], ["endsC"]]) { session, _, _ in
            #expect(session.nextFace != nil)
            session.goToCard(2)
            session.next()
            #expect(session.isComplete)
            #expect(session.completionMessage == "You've reached the end of your cards")

            session.previous()
            session.previous()
            session.next()
            session.next()
            #expect(session.completionMessage == "You've prayed through all your cards")
        }
    }

    @Test(arguments: [
        (false, [PrayerSession.BarControl.previous, .next]),
        (true, [.previous, .pauseResume, .next]),
    ])
    func `The bottom bar holds Pause or Resume only while auto-advance is on`(
        isAuto: Bool, controls: [PrayerSession.BarControl]
    ) async throws {
        try await withSession(titles: ["barA"]) { session, _, _ in
            #expect(session.barControls(isAuto: isAuto) == controls)
        }
    }

    @Test func `Completion has no bottom bar and no auto-advance, and going back returns both`() async throws {
        try await withSession(cards: [["goneA"], ["goneB"]]) { session, _, _ in
            session.next()
            session.next()
            #expect(session.barControls(isAuto: false).isEmpty)
            #expect(session.barControls(isAuto: true).isEmpty)
            #expect(!session.canAutoAdvance)

            session.previous()
            #expect(session.positionAnnouncement == "Card 2 of 2. Card goneB")
            #expect(session.barControls(isAuto: false) == [.previous, .next])
            #expect(session.canAutoAdvance)
        }
    }

    @Test func `The face Next brings up is read with no write, and the last face has none`() async throws {
        try await withSession(cards: [["upA"], ["upB"]]) { session, database, ids in
            #expect(session.nextFace?.items.map(\.record.title) == ["upB"])
            try #expect(recorded(ids, in: database) == [0, 0])

            session.next()
            #expect(session.nextFace == nil)
            session.next()
            #expect(session.nextFace == nil)
        }
    }

    @Test func `The checkbox and the More button name their prayer`() {
        #expect(PrayerSession.checkboxLabel("Peace for Eli") == "I Prayed, Peace for Eli")
        #expect(PrayerSession.moreLabel("Peace for Eli") == "More, Peace for Eli")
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
            let window = try showSession(session)
            defer { closeSession(window) }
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
            let window = try showSession(session)
            defer { closeSession(window) }
            try await settle()
            let faces = session.faces

            while !session.isComplete { session.next() }
            try await settle()
            #expect(session.isComplete)
            #expect(session.faces == faces)

            session.previous()
            try await settle()
            #expect(session.faces == faces)
            #expect(session.faceIndex == session.faces.count - 1)
        }
    }

    @Test func `A failed write puts up an alert with Try Again and Continue Without Recording, and no Cancel`() async throws {
        try await withSession(cards: [["alertA"], ["alertB"]]) { session, database, ids in
            let window = try showSession(session)
            defer { closeSession(window) }
            try await settle()
            try failPrayedWrites(for: ids, in: database)

            session.next()
            try await settle()

            let alert = try #require(window.rootViewController?.presentedViewController as? UIAlertController)
            #expect(alert.title == "Couldn't Record Prayer")
            #expect(alert.message == session.recordingFailure)
            #expect(alert.actions.map(\.title) == ["Try Again", "Continue Without Recording"])
        }
    }

    // A lock ends a protected session by clearing it, which the shell presents as here.
    @Test func `Closing the session under the alert closes both and records nothing`() async throws {
        try await withSession(cards: [["lockA"], ["lockB"]]) { session, database, ids in
            let preferences = AppPreferences(defaults: UserDefaults(suiteName: "PrayerSessionTests-\(UUID().uuidString)")!)
            let services = AppServices(preferences: preferences)
            let window = try hostedWindow(UIHostingController(rootView: SessionCover().environment(services)))
            defer { closeSession(window) }
            services.prayerSession = session
            try await settle()
            try failPrayedWrites(for: ids, in: database)
            session.next()
            try await settle()
            let cover = try #require(window.rootViewController?.presentedViewController)
            try #require(cover.presentedViewController is UIAlertController)

            services.prayerSession = nil
            try await settle()

            #expect(window.rootViewController?.presentedViewController == nil)
            try #expect(recorded(ids, in: database) == [0, 0])
        }
    }

    @Test func `Checking boxes and marking a full face leave the measured faces as they are`() async throws {
        try await withSession(cards: [titles]) { session, _, _ in
            let window = try showSession(session)
            defer { closeSession(window) }
            try await settle()
            let faces = session.faces
            let full = try #require(faces.first?.items)
            try #require(faces.count > 1 && full.count > 1)

            for item in full.dropLast() { session[isChecked: item.record.id] = true }
            try await settle()
            #expect(session.faces == faces)

            for item in full { session.toggleAnswered(item) }
            try await settle()
            #expect(session.faces == faces)

            for item in full { session.toggleAnswered(item) }
            try await settle()
            #expect(session.faces == faces)
        }
    }

    @Test func `The largest text size gives each prayer a face`() async throws {
        try await withSession(cards: [["bigA", "bigB", "bigC"]]) { session, _, _ in
            let window = try showSession(session, textSize: .accessibilityExtraExtraExtraLarge)
            defer { closeSession(window) }
            try await settle()

            #expect(faceTitles(session) == [["bigA"], ["bigB"], ["bigC"]])
        }
    }
}
