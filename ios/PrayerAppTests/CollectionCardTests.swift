import Foundation
import PrayerKit
import Testing
@testable import PrayerApp

private let fixtureURL = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    .appendingPathComponent("contracts/db/long-upgraded.db")

/// The row the card list builds for a new loose card, read with the session locked.
private func listItem(
    _ title: String, active: [String] = [], answered: [String] = [], mode: CardProtectionMode = .unprotected,
    favorite: Bool = false
) throws -> CardListItem {
    let copy = FileManager.default.temporaryDirectory
        .appendingPathComponent("CollectionCardTests-\(UUID().uuidString).db")
    try FileManager.default.copyItem(at: fixtureURL, to: copy)
    defer {
        for suffix in ["", "-journal", "-wal", "-shm"] {
            try? FileManager.default.removeItem(atPath: copy.path + suffix)
        }
    }
    let database = try PrayerDatabase(path: copy.path)
    defer { try? database.close() }
    let preferences = AppPreferences(defaults: UserDefaults(suiteName: "CollectionCardTests-\(UUID().uuidString)")!)
    let cards = CardMutations(database: database, preferences: preferences)
    let card = try cards.create(CardDraft(title: title, protectionMode: mode), now: .now)
    if favorite { try cards.setFavorite(id: card.id, true, now: .now) }
    let prayers = PrayerStore(database: database)
    for prayer in active {
        _ = try prayers.create(PrayerDraft(prayerCardId: card.id, title: prayer), now: .now)
    }
    for prayer in answered {
        let id = try prayers.create(PrayerDraft(prayerCardId: card.id, title: prayer), now: .now)
        try prayers.markAnswered(id: id, now: .now)
    }
    let sections = try database.cardList(isSessionUnlocked: false).sections
    return try #require(sections.flatMap(\.cards).first { $0.card.id == card.id })
}

@MainActor
@Suite struct CollectionCardTests {
    @Test func `A locked card holds no name, count, prayer, favorite or menu action`() throws {
        let item = try listItem(
            "Sarah Mitchell", active: ["Healing", "Wisdom", "Rest"], mode: .lockedVisible, favorite: true)
        try #require(item.isMasked)

        let content = CollectionCardContent(item: item, isHidden: true)

        #expect(content.isLocked)
        #expect(content.name == "Protected")
        #expect(content.count == nil)
        #expect(!content.isFavorite)
        #expect(!content.isHidden)
        #expect(content.lines == [CollectionCardContent.Line(text: "Unlock to see prayers", isSecondary: true)])
        #expect(content.voiceOverLabel == "Protected, locked")
        let actions = CardRowActionModel(item: item, archivedFolderId: 0)
        #expect(actions.menuActions.isEmpty)
        #expect(actions.leadingActions.isEmpty)
        #expect(actions.trailingActions.isEmpty)
    }

    @Test(arguments: [
        (["Rest"], ["Rest"]),
        (["Rest", "Healing"], ["Healing", "Rest"]),
        (["Rest", "Healing", "Wisdom"], ["Healing", "Rest", "… and 1 more prayer"]),
        (["d", "c", "b", "a"], ["a", "b", "… and 2 more prayers"]),
    ])
    func `A card counts its active prayers and shows the first two, then how many more`(
        active: [String], lines: [String]
    ) throws {
        let item = try listItem("Card", active: active, answered: ["Answered before"])

        let content = CollectionCardContent(item: item, isHidden: false)

        #expect(content.count == active.count)
        #expect(content.lines.map(\.text) == lines)
        #expect(content.lines.map(\.isSecondary) == lines.map { $0.hasPrefix("…") })
    }

    @Test(arguments: [([String](), "No prayers yet"), (["Thanks"], "No active prayers")])
    func `A card with no active prayers says which kind of empty it is`(answered: [String], line: String) throws {
        let item = try listItem("Card", answered: answered)

        let content = CollectionCardContent(item: item, isHidden: false)

        #expect(content.count == 0)
        #expect(content.lines == [CollectionCardContent.Line(text: line, isSecondary: true)])
        #expect(content.voiceOverLabel == "Card, \(line)")
        #expect(content.inputLabels == ["Card"])
    }

    @Test(arguments: [(CardProtectionMode.unprotected, "Sarah Mitchell"), (.lockedVisible, "Protected")])
    func `Voice Control takes the card's name alone, or Protected for a masked card`(
        mode: CardProtectionMode, name: String
    ) throws {
        let item = try listItem("Sarah Mitchell", active: ["Healing"], mode: mode, favorite: true)

        #expect(CollectionCardContent(item: item, isHidden: true).inputLabels == [name])
        #expect(CardRow(item: item, isHidden: true).inputLabels == [name])
    }

    @Test(arguments: [
        (false, false, ["a"], "Card, 1 active prayer, a"),
        (true, true, ["c", "b", "a"], "Card, Hidden, Favorite, 3 active prayers, a, b"),
    ])
    func `VoiceOver reads the name, its marks, the count and the previewed prayers`(
        favorite: Bool, hidden: Bool, active: [String], label: String
    ) throws {
        let item = try listItem("Card", active: active, favorite: favorite)

        let content = CollectionCardContent(item: item, isHidden: hidden)

        #expect(content.isFavorite == favorite)
        #expect(content.isHidden == hidden)
        #expect(content.voiceOverLabel == label)
    }
}
