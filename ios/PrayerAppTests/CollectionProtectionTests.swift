import Foundation
import PrayerKit
import SwiftUI
import Testing
@testable import PrayerApp

private func box(
    id: Int64 = 1, protectAll: Bool, mode: CardProtectionMode, isSystem: Bool = false
) -> CardBoxRecord {
    CardBoxRecord(
        id: id, name: "Box", isSystem: isSystem, systemKey: nil, sortOrder: 0,
        protectAllCards: protectAll, cardProtectionMode: mode,
        createdAtTicks: 0, updatedAtTicks: 0)
}

private struct Seeded {
    let open: Int64
    let locked: Int64
    /// Holds a card with its own Locked setting, which the locked card list masks instead of leaving out.
    let hidden: Int64
    var all: Set<Int64> { [open, locked, hidden] }
}

private let fixtureURL = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    .appendingPathComponent("contracts/db/long-upgraded.db")

@MainActor
private func withCollections(_ body: (PrayerDatabase, Seeded) throws -> Void) throws {
    let copy = FileManager.default.temporaryDirectory
        .appendingPathComponent("CollectionProtectionTests-\(UUID().uuidString).db")
    try FileManager.default.copyItem(at: fixtureURL, to: copy)
    defer {
        for suffix in ["", "-journal", "-wal", "-shm"] {
            try? FileManager.default.removeItem(atPath: copy.path + suffix)
        }
    }
    let database = try PrayerDatabase(path: copy.path)
    defer { try? database.close() }
    let preferences = AppPreferences(
        defaults: UserDefaults(suiteName: "CollectionProtectionTests-\(UUID().uuidString)")!)
    let store = CollectionStore(database: database)
    let cards = CardMutations(database: database, preferences: preferences)

    func seed(_ name: String, mode: CardProtectionMode, card: CardProtectionMode = .unprotected) throws -> Int64 {
        let box = try store.create(name: name, now: .now)
        _ = try cards.create(CardDraft(title: "In \(name)", boxId: box.id, protectionMode: card), now: .now)
        if mode != .unprotected {
            try store.setProtection(id: box.id, protectAllCards: true, mode: mode, now: .now, ownerVerified: true)
        }
        return box.id
    }

    let seeded = Seeded(
        open: try seed("Seed Open", mode: .unprotected),
        locked: try seed("Seed Locked", mode: .lockedVisible),
        hidden: try seed("Seed Hidden", mode: .hidden, card: .lockedVisible))
    try body(database, seeded)
}

struct CollectionProtectionTests {
    @Test func lockedBoxIsLockedWhileLocked() {
        let state = CollectionProtection.rootState(
            of: box(protectAll: true, mode: .lockedVisible), isSessionUnlocked: false)
        #expect(state == .locked)
    }

    @Test func hiddenBoxIsHiddenWhileLocked() {
        let state = CollectionProtection.rootState(
            of: box(protectAll: true, mode: .hidden), isSessionUnlocked: false)
        #expect(state == .hidden)
    }

    @Test func protectedBoxesAreNormalWhileUnlocked() {
        for mode in [CardProtectionMode.lockedVisible, .hidden] {
            let state = CollectionProtection.rootState(
                of: box(protectAll: true, mode: mode), isSessionUnlocked: true)
            #expect(state == .normal)
        }
    }

    @Test func boxWithoutProtectAllIsNormal() {
        let state = CollectionProtection.rootState(
            of: box(protectAll: false, mode: .lockedVisible), isSessionUnlocked: false)
        #expect(state == .normal)
    }

    @Test func looseCardsIsNormal() {
        #expect(CollectionProtection.rootState(of: nil, isSessionUnlocked: false) == .normal)
    }

    @Test func systemBoxIsNormal() {
        let state = CollectionProtection.rootState(
            of: box(protectAll: true, mode: .hidden, isSystem: true), isSessionUnlocked: false)
        #expect(state == .normal)
    }

    @Test func `Listed leaves out Hidden and marks Locked in input order`() {
        let boxes = [
            box(id: 4, protectAll: true, mode: .lockedVisible),
            box(id: 3, protectAll: true, mode: .hidden),
            box(id: 2, protectAll: false, mode: .hidden),
            box(id: 1, protectAll: true, mode: .hidden, isSystem: true),
        ]
        let listed = CollectionProtection.listed(boxes, isSessionUnlocked: false)
        #expect(listed.map(\.id) == [4, 2, 1])
        #expect(listed.map(\.isLocked) == [true, false, false])

        let unlocked = CollectionProtection.listed(boxes, isSessionUnlocked: true)
        #expect(unlocked.map(\.id) == [4, 3, 2, 1])
        #expect(unlocked.allSatisfy { !$0.isLocked })
    }
}

/// Rows from a real card list, because `CardSection` has no public initializer.
@MainActor
private func withRows(_ body: (_ open: [CardSection], _ locked: CardSection) throws -> Void) throws {
    try withCollections { database, seeded in
        let ids = try ["Pick A", "Pick B", "Pick C"].map { try makeCollection($0, .unprotected, in: database) }
        let sections = try database.cardList(isSessionUnlocked: false).sections
        func row(_ id: Int64) throws -> CardSection { try #require(sections.first { $0.boxId == id }) }
        try body(ids.map(row), row(seeded.locked))
    }
}

private func selection(
    _ rows: [CardSection], shownBefore: [CardSection]? = nil, current: CardSection? = nil,
    isSessionUnlocked: Bool = false
) -> Int64? {
    CollectionProtection.selection(
        among: rows, shownBefore: shownBefore ?? rows, current: current?.boxId,
        isSessionUnlocked: isSessionUnlocked)
}

@MainActor
@Suite struct CollectionSelectionTests {
    @Test func `The first unlocked row is selected, skipping Locked ones`() throws {
        try withRows { open, locked in
            #expect(selection([locked, open[0], open[1]]) == open[0].boxId)
            #expect(selection([locked, open[0]], isSessionUnlocked: true) == locked.boxId)
        }
    }

    @Test func `Nothing is selected without an unlocked row`() throws {
        try withRows { open, locked in
            #expect(selection([locked]) == nil)
            #expect(selection([]) == nil)
            #expect(selection([], shownBefore: open, current: open[0]) == nil)
        }
    }

    @Test func `The selection is kept while its row stays unlocked`() throws {
        try withRows { open, _ in
            #expect(selection(open, current: open[1]) == open[1].boxId)
            #expect(selection([open[1], open[0]], shownBefore: open, current: open[1]) == open[1].boxId)
        }
    }

    @Test func `A removed selection moves to the first unlocked row after its former place`() throws {
        try withRows { open, locked in
            #expect(selection([open[0], open[2]], shownBefore: open, current: open[1]) == open[2].boxId)
            let before = [open[0], open[1], locked, open[2]]
            #expect(selection([open[0], locked, open[2]], shownBefore: before, current: open[1]) == open[2].boxId)
        }
    }

    @Test func `A selection that becomes Locked moves to the next unlocked row`() throws {
        try withRows { open, locked in
            let rows = [open[0], locked, open[1]]
            #expect(selection(rows, current: locked) == open[1].boxId)
        }
    }

    @Test func `The row after a removed one wraps to the first unlocked row`() throws {
        try withRows { open, locked in
            let before = [locked, open[0], open[1], open[2]]
            #expect(selection([locked, open[0], open[1]], shownBefore: before, current: open[2]) == open[0].boxId)
        }
    }
}

@MainActor
@Suite struct CollectionListTests {
    @Test func `The Move To list follows the session`() throws {
        try withCollections { database, seeded in
            let locked = CardRowActionsHost<EmptyView>.moveTargets(database, isSessionUnlocked: false)
                .filter { seeded.all.contains($0.id) }
            #expect(locked.map(\.id) == [seeded.locked, seeded.open])
            #expect(locked.map(\.isLocked) == [true, false])

            let unlocked = CardRowActionsHost<EmptyView>.moveTargets(database, isSessionUnlocked: true)
                .filter { seeded.all.contains($0.id) }
            #expect(unlocked.map(\.id) == [seeded.hidden, seeded.locked, seeded.open])
            #expect(unlocked.allSatisfy { !$0.isLocked })
        }
    }

    @Test func `The settings list keeps Locked counts and system collections`() throws {
        try withCollections { database, seeded in
            let systemIds = try CollectionStore(database: database).collections().filter(\.isSystem).map(\.id)
            let locked = try CollectionsView.loaded(database, isSessionUnlocked: false)
            let listed = Set(locked.collections.map(\.id))
            #expect(!listed.contains(seeded.hidden))
            #expect(listed.isSuperset(of: [seeded.open, seeded.locked] + systemIds))
            #expect(locked.collections.first { $0.id == seeded.locked }?.isLocked == true)
            #expect(locked.counts[seeded.locked] == 1)

            let unlocked = try CollectionsView.loaded(database, isSessionUnlocked: true)
            #expect(Set(unlocked.collections.map(\.id)).isSuperset(of: seeded.all))
            #expect(unlocked.collections.allSatisfy { !$0.isLocked })
        }
    }

    @Test func `The card picker leaves out a Hidden collection and marks a Locked one`() throws {
        try withCollections { database, seeded in
            let sections = try CardPickerView.sections(
                database, filter: CardListFilter(), isCollectionListUnlocked: false, isSessionUnlocked: false)
            let seededSections = sections.filter { seeded.all.contains($0.section.boxId) }
            #expect(seededSections.map(\.section.boxId) == [seeded.locked, seeded.open])
            #expect(seededSections.map(\.isLocked) == [true, false])
            #expect(seededSections.first?.section.cards.allSatisfy(\.isMasked) == true)
        }
    }

    // Quick Add's picker masks cards whatever the session, while its collection list follows the session.
    @Test func `The card picker keeps masked cards while unlocked`() throws {
        try withCollections { database, seeded in
            let sections = try CardPickerView.sections(
                database, filter: CardListFilter(), isCollectionListUnlocked: true, isSessionUnlocked: false)
            let asToday = try database.cardList(isSessionUnlocked: false).sections.filter { !$0.cards.isEmpty }
            #expect(sections.map(\.section) == asToday)
            #expect(sections.allSatisfy { !$0.isLocked })
            #expect(sections.first { $0.section.boxId == seeded.hidden }?.section.cards.allSatisfy(\.isMasked) == true)
        }
    }

    @Test func `Root sections do not contain a Hidden collection`() throws {
        try withCollections { database, seeded in
            let sections = try database.cardList(isSessionUnlocked: false).sections
            let locked = CollectionProtection.rootSections(sections, isSessionUnlocked: false)
            #expect(locked.contains(seeded.open))
            #expect(locked.contains(seeded.locked))
            #expect(!locked.contains(seeded.hidden))
        }
    }

    // The root list draws a `.locked` row with `lock.fill` and asks to unlock before it opens.
    @Test func `A Locked collection stays on the root list as locked while a Hidden one is absent`() throws {
        try withCollections { database, seeded in
            let sections = try database.cardList(isSessionUnlocked: false).sections
            let root = CollectionProtection.rootSections(sections, isSessionUnlocked: false)
            let row = try #require(root.user.first { $0.boxId == seeded.locked })
            #expect(CollectionProtection.rootState(of: row.box, isSessionUnlocked: false) == .locked)
            #expect(!(root.user + root.system).contains { $0.boxId == seeded.hidden })
        }
    }
}
