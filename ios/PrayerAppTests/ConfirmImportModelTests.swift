import Foundation
import GRDB
import PrayerKit
import Testing
@testable import PrayerApp

private let repoRootURL = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()

private let fixtureURL = repoRootURL.appendingPathComponent("contracts/db/long-upgraded.db")

private let posix = Locale(identifier: "en_US_POSIX")

private let payload = SharePayload.card(
    title: "Shared",
    requests: [SharedPrayer(title: "Sample Prayer Entry 1", notes: nil), SharedPrayer(title: "New One", notes: nil)])

private func marchFifth() throws -> Date {
    try #require(DateComponents(calendar: .current, year: 2026, month: 3, day: 5, hour: 12).date)
}

@MainActor
private func withModel(
    _ payload: SharePayload = payload,
    cardTitle: String? = nil,
    _ body: (ConfirmImportModel, PrayerDatabase) async throws -> Void
) async throws {
    let copy = FileManager.default.temporaryDirectory
        .appendingPathComponent("ConfirmImportModelTests-\(UUID().uuidString).db")
    try FileManager.default.copyItem(at: fixtureURL, to: copy)
    defer {
        for suffix in ["", "-journal", "-wal", "-shm"] {
            try? FileManager.default.removeItem(atPath: copy.path + suffix)
        }
    }
    let database = try PrayerDatabase(path: copy.path)
    defer { try? database.close() }
    let model = ConfirmImportModel(
        database: database, payload: payload, cardTitle: cardTitle, now: try marchFifth(), locale: posix)
    try await body(model, database)
}

private func titles(_ entries: [QuickAddModel.PrayerEntry]) -> [String] { entries.map(\.title) }

@MainActor
@Suite struct ConfirmImportModelTests {
    @Test func seedsEntriesAndDefaultTitle() async throws {
        try await withModel { model, _ in
            #expect(model.form.cardTitle == "Shared")
            #expect(titles(model.form.prayers) == ["Sample Prayer Entry 1", "New One"])
            #expect(!model.form.isDirty)
        }
    }

    @Test func `Opens on New Card and Existing Card starts with no card`() async throws {
        try await withModel { model, _ in
            model.form.loadSystemCard()
            #expect(model.form.addTo == .newCard)
            #expect(model.form.selectedCardId == nil)
            model.form.addTo = .existingCard
            #expect(model.form.selectedCardId == nil)
            #expect(model.form.selectedCardTitle == nil)
            #expect(!model.form.canSave)
        }
    }

    @Test func `A single prayer title starts Card Title`() async throws {
        try await withModel(.request(SharedPrayer(title: "Safe travel", notes: nil))) { model, _ in
            #expect(model.form.cardTitle == "Safe travel")
        }
    }

    @Test func `Curly quotes in the title become straight`() async throws {
        let curly = SharePayload.card(title: "\u{201C}Jo\u{2019}s\u{201D} \u{2018}Family\u{2019}", requests: [])
        try await withModel(curly) { model, _ in
            #expect(model.form.cardTitle == "\"Jo's\" 'Family'")
        }
    }

    @Test(arguments: ["", " \n\t "])
    func `A blank shared title falls back to the default`(title: String) async throws {
        try await withModel(.card(title: title, requests: [])) { model, _ in
            #expect(model.form.cardTitle == "Imported Mar 5")
        }
    }

    @Test func `A text selection without a header keeps the default title`() async throws {
        let parsed = TextSelectionParser.parse("Mom's surgery\nDad's new job", now: try marchFifth(), locale: posix)
        let shared = SharePayload.card(title: parsed.suggestedCardTitle, requests: parsed.prayers)
        try await withModel(shared, cardTitle: parsed.suggestedCardTitle) { model, _ in
            #expect(model.form.cardTitle == "Imported Mar 5")
        }
    }

    @Test func `A handed-in title wins over the payload title`() async throws {
        try await withModel(cardTitle: "Church Family") { model, _ in
            #expect(model.form.cardTitle == "Church Family")
        }
    }

    @Test func `The card link fixture starts with its title`() async throws {
        let text = try String(
            contentsOf: repoRootURL.appendingPathComponent("contracts/share/card.url"), encoding: .utf8)
        let decoded = ShareCodec.decode(link: text.trimmingCharacters(in: .whitespacesAndNewlines))
        guard case .payload(let shared) = decoded else {
            Issue.record("expected a payload, got \(decoded)")
            return
        }
        try await withModel(shared) { model, _ in
            #expect(model.form.cardTitle == "Family")
        }
    }

    @Test func `Saving the untouched form creates a card with the whole trimmed title`() async throws {
        let long = String(repeating: "Family ", count: 40) + "end"
        let shared = SharePayload.card(
            title: "  \(long) \n", requests: [SharedPrayer(title: "New One", notes: nil)])
        try await withModel(shared) { model, database in
            let saved = await model.form.save()
            #expect(saved)
            let title = try await database.dbQueue.read {
                try String.fetchOne($0, sql: "SELECT Title FROM PrayerCard ORDER BY Id DESC LIMIT 1")
            }
            #expect(title == long)
        }
    }

    @Test func existingCardMovesDuplicates() async throws {
        try await withModel { model, _ in
            model.form.addTo = .existingCard
            model.form.selectCard(id: 1, title: "General")
            #expect(titles(model.alreadyOnCard) == ["Sample Prayer Entry 1"])
            #expect(titles(model.form.prayers) == ["New One"])
        }
    }

    @Test func addBackMovesEntry() async throws {
        try await withModel { model, _ in
            model.form.addTo = .existingCard
            model.form.selectCard(id: 1, title: "General")
            model.addBack(id: model.alreadyOnCard[0].id)
            #expect(model.alreadyOnCard.isEmpty)
            #expect(model.form.prayers.count == 2)
        }
    }

    @Test func `Add puts the last duplicate back and says its title`() async throws {
        try await withModel { model, _ in
            model.form.addTo = .existingCard
            model.form.selectCard(id: 1, title: "General")
            let announcements = RecordedAnnouncements()
            ConfirmImportView.addBack(model.alreadyOnCard[0], in: model, announce: announcements.record)
            #expect(announcements.messages == ["Added Sample Prayer Entry 1"])
            #expect(model.alreadyOnCard.isEmpty)
            #expect(titles(model.form.prayers) == ["New One", "Sample Prayer Entry 1"])
        }
    }

    @Test func allDuplicatesDisablesSave() async throws {
        let only = SharePayload.request(SharedPrayer(title: "Sample Prayer Entry 1", notes: nil))
        try await withModel(only) { model, _ in
            model.form.addTo = .existingCard
            model.form.selectCard(id: 1, title: "General")
            #expect(model.form.prayers.isEmpty)
            #expect(!model.form.canSave)
        }
    }

    @Test func emptyPayloadDisablesSave() async throws {
        try await withModel(.card(title: "Empty", requests: [])) { model, _ in
            #expect(model.form.cardTitle == "Empty")
            #expect(model.form.prayers.isEmpty)
            #expect(!model.form.canSave)
        }
    }

    @Test func switchingBackRestoresTitleAndEdits() async throws {
        try await withModel { model, _ in
            model.form.prayers[0].title = "Edited Prayer"
            model.form.addTo = .existingCard
            model.form.selectCard(id: 1, title: "General")
            model.form.addTo = .newCard
            #expect(model.form.cardTitle == "Shared")
            #expect(titles(model.form.prayers) == ["Edited Prayer", "New One"])
            #expect(model.alreadyOnCard.isEmpty)
        }
    }

    @Test func saveExistingWritesOnlyToImport() async throws {
        try await withModel { model, database in
            let before = try await database.dbQueue.read {
                try Int.fetchOne($0, sql: "SELECT COUNT(*) FROM PrayerRequest WHERE PrayerCardId = 1") ?? 0
            }
            model.form.addTo = .existingCard
            model.form.selectCard(id: 1, title: "General")
            let saved = await model.form.save()
            #expect(saved)
            let after = try await database.dbQueue.read {
                try Int.fetchOne($0, sql: "SELECT COUNT(*) FROM PrayerRequest WHERE PrayerCardId = 1") ?? 0
            }
            #expect(after == before + 1)
        }
    }

    @Test func `A lock clears a protected pick and puts every prayer back with its edits`() async throws {
        try await withModel { model, database in
            try await database.dbQueue.write {
                try $0.execute(sql: "UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 1")
            }
            model.form.prayers[1].title = "Edited Prayer"
            model.form.addTo = .existingCard
            model.form.selectCard(id: 1, title: "General")
            try #require(titles(model.alreadyOnCard) == ["Sample Prayer Entry 1"])

            model.form.clearProtectedPick()
            #expect(model.form.selectedCardId == nil)
            #expect(model.form.selectedCardTitle == nil)
            #expect(titles(model.form.prayers) == ["Sample Prayer Entry 1", "Edited Prayer"])
            #expect(model.alreadyOnCard.isEmpty)
            #expect(!model.form.canSave)
        }
    }

    @Test func `A lock keeps an unprotected pick and its duplicates`() async throws {
        try await withModel { model, _ in
            model.form.addTo = .existingCard
            model.form.selectCard(id: 1, title: "General")
            model.form.clearProtectedPick()
            #expect(model.form.selectedCardId == 1)
            #expect(titles(model.alreadyOnCard) == ["Sample Prayer Entry 1"])
        }
    }

    @Test func failedSaveKeepsEntries() async throws {
        try await withModel { model, _ in
            model.form.addTo = .existingCard
            model.form.selectCard(id: 999, title: "Missing")
            let saved = await model.form.save()
            #expect(!saved)
            #expect(model.form.errorMessage != nil)
            #expect(model.form.prayers.count + model.alreadyOnCard.count == 2)
        }
    }
}
