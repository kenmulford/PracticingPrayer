import Foundation
import PrayerKit
import Testing
@testable import PrayerApp

private let fixtureURL = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    .appendingPathComponent("contracts/db/long-upgraded.db")

private struct Seeded {
    let box: Int64
    let otherBox: Int64
    let lockedBox: Int64
    let hiddenBox: Int64
    let card: Int64
    let lockedCard: Int64
}

@MainActor
private func withCards(_ body: (PrayerDatabase, Seeded) throws -> Void) throws {
    let copy = FileManager.default.temporaryDirectory
        .appendingPathComponent("CardsPlaceTests-\(UUID().uuidString).db")
    try FileManager.default.copyItem(at: fixtureURL, to: copy)
    defer {
        for suffix in ["", "-journal", "-wal", "-shm"] {
            try? FileManager.default.removeItem(atPath: copy.path + suffix)
        }
    }
    let database = try PrayerDatabase(path: copy.path)
    defer { try? database.close() }
    let preferences = AppPreferences(
        defaults: UserDefaults(suiteName: "CardsPlaceTests-\(UUID().uuidString)")!)
    let cards = CardMutations(database: database, preferences: preferences)
    let box = try makeCollection("Open", .unprotected, in: database)
    let seeded = Seeded(
        box: box,
        otherBox: try makeCollection("Other", .unprotected, in: database),
        lockedBox: try makeCollection("Locked", .lockedVisible, in: database),
        hiddenBox: try makeCollection("Hidden", .hidden, in: database),
        card: try cards.create(CardDraft(title: "Plain", boxId: box), now: .now).id,
        lockedCard: try cards.create(
            CardDraft(title: "Secret", boxId: box, protectionMode: .lockedVisible), now: .now
        ).id)
    try body(database, seeded)
}

/// What folding shows, asked with the rows the collections list holds in that session state.
private func shown(
    _ place: CardsPlace, pages: [CardsRoute] = [], collection: Int64?, in database: PrayerDatabase,
    isSessionUnlocked: Bool = false
) throws -> CardsPlace.Shown {
    let rows = try database.cardList(isSessionUnlocked: isSessionUnlocked).sections
    return place.shownOnFolding(
        pages: pages, collection: collection, rows: rows, database: database,
        isSessionUnlocked: isSessionUnlocked)
}

/// The place after the app filled in the selected collection, as unfolding on the list does.
private func unfoldedOnTheList() -> CardsPlace {
    var place = CardsPlace()
    place.appSelectedCollection()
    return place
}

@MainActor
@Suite struct CardsPlaceTests {
    @Test func `No tap after unfolding on the list goes back to the list`() throws {
        try withCards { database, seeded in
            let result = try shown(unfoldedOnTheList(), collection: seeded.box, in: database)
            #expect(result == .list)
        }
    }

    @Test func `No tap after unfolding on a collection keeps the collection`() throws {
        try withCards { database, seeded in
            var place = CardsPlace()
            place.personTapped()
            let result = try shown(place, collection: seeded.box, in: database)
            #expect(result == .collection)
        }
    }

    @Test func `No tap after unfolding on a card keeps the card`() throws {
        try withCards { database, seeded in
            // A result opened on the closed Duo, with a collection filled in beneath it on unfolding.
            let result = try shown(
                unfoldedOnTheList(), pages: [.card(id: seeded.card)], collection: seeded.box, in: database)
            #expect(result == .page)
        }
    }

    @Test func `No tap after unfolding on a prayer keeps the prayer`() throws {
        try withCards { database, seeded in
            let result = try shown(
                CardsPlace(), pages: [.card(id: seeded.card), .prayer(id: 5)], collection: seeded.box,
                in: database)
            #expect(result == .page)
        }
    }

    @Test func `A tap on another collection keeps that collection`() throws {
        try withCards { database, seeded in
            var place = unfoldedOnTheList()
            place.personTapped()
            let result = try shown(place, collection: seeded.otherBox, in: database)
            #expect(result == .collection)
        }
    }

    @Test func `A tap on the selected collection keeps it`() throws {
        try withCards { database, seeded in
            var place = unfoldedOnTheList()
            place.personTapped()
            let result = try shown(place, collection: seeded.box, in: database)
            #expect(result == .collection)
        }
    }

    @Test func `Back while open keeps what Back uncovered`() throws {
        try withCards { database, seeded in
            var place = unfoldedOnTheList()
            place.personTapped()
            let behindAPrayer = try shown(
                place, pages: [.card(id: seeded.card)], collection: seeded.box, in: database)
            #expect(behindAPrayer == .page)
            let behindACard = try shown(place, collection: seeded.box, in: database)
            #expect(behindACard == .collection)
        }
    }

    @Test func `Back to the list while closed shows the list`() throws {
        try withCards { database, _ in
            var place = CardsPlace()
            place.personTapped()
            let result = try shown(place, collection: nil, in: database)
            #expect(result == .list)
        }
    }

    @Test func `Deleting or archiving the open card or prayer keeps what it uncovered`() throws {
        try withCards { database, seeded in
            var place = unfoldedOnTheList()
            place.personTapped()
            let afterTheCard = try shown(place, collection: seeded.box, in: database)
            #expect(afterTheCard == .collection)
            let afterThePrayer = try shown(
                place, pages: [.card(id: seeded.card)], collection: seeded.box, in: database)
            #expect(afterThePrayer == .page)
        }
    }

    @Test func `A collection filled in after deleting the open one is not the person's place`() throws {
        try withCards { database, seeded in
            var place = CardsPlace()
            place.personTapped()
            place.appSelectedCollection()
            let result = try shown(place, collection: seeded.otherBox, in: database)
            #expect(result == .list)
        }
    }

    @Test func `A deleted open card shows the list when nothing is under it`() throws {
        try withCards { database, _ in
            let result = try shown(CardsPlace(), pages: [.card(id: 999_999)], collection: nil, in: database)
            #expect(result == .list)
        }
    }

    @Test func `A relocked or hidden open card shows the list, and an unlocked one stays`() throws {
        try withCards { database, seeded in
            let page = [CardsRoute.card(id: seeded.lockedCard)]
            let relocked = try shown(CardsPlace(), pages: page, collection: nil, in: database)
            #expect(relocked == .list)
            let unlocked = try shown(
                CardsPlace(), pages: page, collection: nil, in: database, isSessionUnlocked: true)
            #expect(unlocked == .page)
        }
    }

    @Test func `A deleted, hidden or relocked open collection shows the list`() throws {
        try withCards { database, seeded in
            for gone in [999_999, seeded.hiddenBox, seeded.lockedBox] {
                let result = try shown(CardsPlace(), collection: gone, in: database)
                #expect(result == .list)
            }
            let unlocked = try shown(
                CardsPlace(), collection: seeded.lockedBox, in: database, isSessionUnlocked: true)
            #expect(unlocked == .collection)
        }
    }
}
