import Foundation
import PrayerKit
import Testing
@testable import PrayerApp

private let fixtureURL = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    .appendingPathComponent("contracts/db/long-upgraded.db")

@MainActor
private func withEditor(
    cardId: Int64? = 2, initialBoxId: Int64 = 0, archivedFolderId: Int = 2,
    _ body: (CardEditorModel, PrayerDatabase) async throws -> Void
) async throws {
    let copy = FileManager.default.temporaryDirectory
        .appendingPathComponent("CardEditorModelTests-\(UUID().uuidString).db")
    try FileManager.default.copyItem(at: fixtureURL, to: copy)
    defer {
        for suffix in ["", "-journal", "-wal", "-shm"] {
            try? FileManager.default.removeItem(atPath: copy.path + suffix)
        }
    }
    let database = try PrayerDatabase(path: copy.path)
    defer { try? database.close() }
    let preferences = AppPreferences(defaults: UserDefaults(suiteName: "CardEditorModelTests-\(UUID().uuidString)")!)
    preferences.archivedFolderId = archivedFolderId
    let model = CardEditorModel(
        card: try cardRecord(cardId, database), initialBoxId: initialBoxId, database: database, preferences: preferences)
    model.load()
    try await body(model, database)
}

private func cardRecord(_ id: Int64?, _ database: PrayerDatabase) throws -> PrayerCardRecord? {
    guard let id else { return nil }
    return try allCards(database).first { $0.id == id }
}

private func allCards(_ database: PrayerDatabase) throws -> [PrayerCardRecord] {
    try database.cardList(isSessionUnlocked: true).sections.flatMap { $0.cards.map(\.card) }
}

@MainActor
@Suite struct CardEditorModelTests {
    @Test func newDefaults() async throws {
        try await withEditor(cardId: nil) { model, _ in
            #expect(model.isNew)
            #expect(model.boxId == 0)
            #expect(model.protectionMode == .unprotected)
        }
    }

    @Test func createSavesChosenValues() async throws {
        try await withEditor(cardId: nil) { model, database in
            let box = try CollectionStore(database: database).create(name: "Editor Box", now: .now)
            model.load()
            model.title = "Created"
            model.boxId = box.id
            model.protectionMode = .hidden
            #expect(model.save(reconcile: {}))
            let created = try #require(try allCards(database).first { $0.title == "Created" })
            #expect(created.boxId == box.id)
            #expect(created.protectionMode == .hidden)
        }
    }

    @Test func saveAndAddAnotherKeepsCollection() async throws {
        try await withEditor(cardId: nil) { model, database in
            let box = try CollectionStore(database: database).create(name: "Editor Keep", now: .now)
            model.load()
            let before = try allCards(database).count
            model.title = "Again"
            model.boxId = box.id
            model.protectionMode = .lockedVisible
            #expect(model.saveAndAddAnother(reconcile: {}))
            #expect(model.title == "")
            #expect(model.protectionMode == .unprotected)
            #expect(model.boxId == box.id)
            let after = try allCards(database).count
            #expect(after == before + 1)
        }
    }

    @Test func blankTitleCannotSave() async throws {
        try await withEditor(cardId: nil) { model, _ in
            model.title = "   "
            #expect(!model.canSave)
        }
    }

    @Test func collectionsExcludeSystemAndArchived() async throws {
        try await withEditor(cardId: nil) { model, database in
            let store = CollectionStore(database: database)
            _ = try store.create(name: "Zeta", now: .now)
            _ = try store.create(name: "Alpha", now: .now)
            model.load()
            let names = model.collections.map(\.name)
            #expect(names == names.sorted { $0.localizedCaseInsensitiveCompare($1) == .orderedAscending })
            #expect(names.contains("Alpha") && names.contains("Zeta"))
            #expect(!model.collections.contains { $0.id == 2 || $0.box.isSystem })
        }
    }

    @Test func `Collections leave out Hidden and mark Locked while locked`() async throws {
        try await withEditor(cardId: nil) { model, database in
            let locked = try makeCollection("Editor Locked", .lockedVisible, in: database)
            let hidden = try makeCollection("Editor Hidden", .hidden, in: database)
            model.load()
            #expect(model.collections.first { $0.id == locked }?.isLocked == true)
            #expect(!model.collections.contains { $0.id == hidden })
            #expect(model.hiddenBoxIds.isEmpty)
        }
    }

    @Test func `A stored Hidden collection is kept without being listed`() async throws {
        try await withEditor(cardId: nil) { _, database in
            let preferences = AppPreferences(defaults: UserDefaults(suiteName: "CardEditorModelTests-\(UUID().uuidString)")!)
            preferences.archivedFolderId = 2
            let hidden = try makeCollection("Editor Stored", .hidden, in: database)
            let made = try CardMutations(database: database, preferences: preferences)
                .create(CardDraft(title: "Stored", boxId: hidden, protectionMode: .unprotected), now: .now)
            let model = CardEditorModel(card: made, database: database, preferences: preferences)
            model.load()
            #expect(model.boxId == hidden)
            #expect(model.hiddenBoxIds == [hidden])
            #expect(!model.collections.contains { $0.id == hidden })
            #expect(!model.isDirty)

            model.title = "Stored Renamed"
            #expect(model.save(reconcile: {}))
            let after = try #require(try cardRecord(made.id, database))
            #expect(after.title == "Stored Renamed")
            #expect(after.boxId == hidden)

            let unlocked = CardEditorModel(
                card: after, database: database, preferences: preferences, isSessionUnlocked: true)
            unlocked.load()
            #expect(unlocked.hiddenBoxIds.isEmpty)
            #expect(unlocked.collections.contains { $0.id == hidden })
        }
    }

    @Test func `An initial Hidden collection is kept for a new card`() async throws {
        try await withEditor(cardId: nil) { _, database in
            let preferences = AppPreferences(defaults: UserDefaults(suiteName: "CardEditorModelTests-\(UUID().uuidString)")!)
            preferences.archivedFolderId = 2
            let hidden = try makeCollection("Editor Initial", .hidden, in: database)
            let model = CardEditorModel(card: nil, initialBoxId: hidden, database: database, preferences: preferences)
            model.load()
            #expect(model.boxId == hidden)
            #expect(model.hiddenBoxIds == [hidden])
            #expect(!model.isDirty)

            model.title = "New in hidden"
            #expect(model.save(reconcile: {}))
            #expect(try allCards(database).first { $0.title == "New in hidden" }?.boxId == hidden)
        }
    }

    @Test func `The delete dialog names the stored name of a masked record`() async throws {
        try await withEditor(cardId: nil) { _, database in
            var masked = try #require(try cardRecord(2, database))
            let name = masked.title
            masked.title = ProtectionPolicy.maskedTitle
            let model = CardEditorModel(
                card: masked, database: database,
                preferences: AppPreferences(
                    defaults: UserDefaults(suiteName: "CardEditorModelTests-\(UUID().uuidString)")!))
            model.load()
            #expect(model.storedTitle == name)

            // A later load, as a lock runs, keeps what was typed.
            model.title = "Typed"
            model.load()
            #expect(model.title == "Typed")
        }
    }

    @Test func `A lock closes the editor of a protected card only`() async throws {
        try await withEditor { model, database in
            model.title = "Typed"
            #expect(!model.sessionLocked())
            #expect(model.title == "Typed")

            try CardMutations(
                database: database,
                preferences: AppPreferences(
                    defaults: UserDefaults(suiteName: "CardEditorModelTests-\(UUID().uuidString)")!)
            ).update(
                id: 2, with: CardDraft(title: "Now locked", boxId: 0, protectionMode: .lockedVisible), now: .now,
                ownerVerified: false)
            #expect(model.sessionLocked())
        }
    }

    @Test func `A kept editor keeps a picked Hidden collection without its name`() async throws {
        try await withEditor(cardId: nil) { _, database in
            let hidden = try makeCollection("Editor Picked", .hidden, in: database)
            let locked = try makeCollection("Editor Stays", .lockedVisible, in: database)
            let model = CardEditorModel(
                card: nil, database: database,
                preferences: AppPreferences(
                    defaults: UserDefaults(suiteName: "CardEditorModelTests-\(UUID().uuidString)")!),
                isSessionUnlocked: true)
            model.load()
            model.title = "Typed"
            model.boxId = hidden

            #expect(!model.sessionLocked())

            #expect(model.title == "Typed")
            #expect(model.boxId == hidden)
            #expect(model.hiddenBoxIds == [hidden])
            #expect(!model.collections.contains { $0.id == hidden })
            #expect(model.collections.first { $0.id == locked }?.isLocked == true)
        }
    }

    @Test func `The Off footer names the device`() {
        #expect(
            CardEditorView.protectionFooter(for: .unprotected, idiom: .pad)
                == "Anyone using this iPad can see this card.")
        #expect(
            CardEditorView.protectionFooter(for: .unprotected, idiom: .phone)
                == "Anyone using this iPhone can see this card.")
    }

    // The second route changes the protection setting and the first the collection, so each save edits another field.
    @Test(arguments: [false, true])
    func `An editor given a masked record starts with the stored name and keeps it`(
        isInLockedCollection: Bool
    ) async throws {
        try await withEditor(cardId: nil) { _, database in
            let preferences = AppPreferences(
                defaults: UserDefaults(suiteName: "CardEditorModelTests-\(UUID().uuidString)")!)
            preferences.archivedFolderId = 2
            let locked = try makeCollection("Editor Masked", .lockedVisible, in: database)
            let made = try CardMutations(database: database, preferences: preferences).create(
                CardDraft(
                    title: "Real name", boxId: isInLockedCollection ? locked : 0,
                    protectionMode: isInLockedCollection ? .unprotected : .lockedVisible),
                now: .now)
            let masked = try #require(
                try database.cardList(isSessionUnlocked: false).sections.flatMap(\.cards)
                    .first { $0.card.id == made.id })
            try #require(masked.isMasked)

            let model = CardEditorModel(card: masked.card, database: database, preferences: preferences)
            model.load()

            #expect(model.title == "Real name")
            #expect(!model.isDirty)
            if isInLockedCollection {
                model.protectionMode = .lockedVisible
            } else {
                model.boxId = locked
            }
            #expect(model.save(reconcile: {}))
            #expect(try cardRecord(made.id, database)?.title == "Real name")
        }
    }

    @Test func `A card can be named Protected`() async throws {
        try await withEditor { model, database in
            model.title = ProtectionPolicy.maskedTitle
            model.protectionMode = .lockedVisible
            #expect(model.save(reconcile: {}))
            #expect(try cardRecord(2, database)?.title == ProtectionPolicy.maskedTitle)

            let again = CardEditorModel(
                card: try cardRecord(2, database), database: database,
                preferences: AppPreferences(
                    defaults: UserDefaults(suiteName: "CardEditorModelTests-\(UUID().uuidString)")!))
            again.load()
            #expect(again.title == ProtectionPolicy.maskedTitle)
            #expect(again.canSave)
        }
    }

    @Test(arguments: [false, true])
    func `An editor that cannot read its card shows its alert and cannot save`(isGone: Bool) async throws {
        try await withEditor(cardId: nil) { _, database in
            let preferences = AppPreferences(
                defaults: UserDefaults(suiteName: "CardEditorModelTests-\(UUID().uuidString)")!)
            var masked = try #require(try cardRecord(2, database))
            masked.title = ProtectionPolicy.maskedTitle
            let model = CardEditorModel(card: masked, database: database, preferences: preferences)
            if isGone {
                try CardMutations(database: database, preferences: preferences).delete(id: 2)
            } else {
                try database.close()
            }

            model.load()

            #expect(model.alert != nil)
            #expect(model.title == "")
            #expect(!model.isDirty)
            model.title = "Typed"
            #expect(!model.canSave)
        }
    }

    @Test func editUnchangedWritesNothing() async throws {
        try await withEditor { model, database in
            let before = try #require(try cardRecord(2, database)).updatedAtTicks
            #expect(model.save(now: Date(timeIntervalSinceNow: 3600), reconcile: {}))
            let after = try #require(try cardRecord(2, database)).updatedAtTicks
            #expect(after == before)
        }
    }

    @Test func initialUserCollectionIsSelected() async throws {
        try await withEditor(cardId: nil) { _, database in
            let preferences = AppPreferences(defaults: UserDefaults(suiteName: "CardEditorModelTests-\(UUID().uuidString)")!)
            preferences.archivedFolderId = 2
            let box = try CollectionStore(database: database).create(name: "Initial Box", now: .now)
            let model = CardEditorModel(card: nil, initialBoxId: box.id, database: database, preferences: preferences)
            model.load()
            #expect(model.boxId == box.id)
            #expect(!model.isDirty)
        }
    }

    @Test(arguments: [Int64(1), Int64(2)])
    func initialSystemOrArchivedResetsToLoose(initialBoxId: Int64) async throws {
        try await withEditor(cardId: nil, initialBoxId: initialBoxId) { model, _ in
            #expect(model.boxId == 0)
            #expect(!model.isDirty)
            #expect(model.storedSystemBox == nil)
        }
    }

    @Test func existingCardIgnoresInitialBoxId() async throws {
        try await withEditor(cardId: 2, initialBoxId: 1) { model, _ in
            #expect(model.boxId == 0)
            #expect(!model.isDirty)
        }
    }

    @Test func editKeepsLegacyFields() async throws {
        try await withEditor(cardId: nil) { _, database in
            let preferences = AppPreferences(defaults: UserDefaults(suiteName: "CardEditorModelTests-\(UUID().uuidString)")!)
            preferences.archivedFolderId = 2
            let store = CollectionStore(database: database)
            let box = try store.create(name: "Legacy Box", now: .now)
            let mutations = CardMutations(database: database, preferences: preferences)
            let made = try mutations.create(
                CardDraft(title: "Legacy", boxId: box.id, protectionMode: .hidden), now: .now)
            try mutations.archive(id: made.id, now: .now, ownerVerified: false)
            let stored = try #require(try cardRecord(made.id, database))
            #expect(stored.preArchiveBoxId == box.id)
            let model = CardEditorModel(card: stored, database: database, preferences: preferences)
            model.load()
            model.title = "Legacy Renamed"
            #expect(model.save(reconcile: {}))
            let after = try #require(try cardRecord(made.id, database))
            #expect(after.title == "Legacy Renamed")
            #expect(after.preArchiveBoxId == box.id)
            #expect(after.protectionMode == .hidden)
            #expect(after.boxId == 2)
        }
    }

    @Test func archiveThenUnarchive() async throws {
        try await withEditor { model, database in
            #expect(model.archive(reconcile: {}))
            #expect(model.isArchived)
            let archived = try #require(try cardRecord(2, database))
            #expect(archived.boxId == 2)
            #expect(model.unarchive(reconcile: {}))
            #expect(!model.isArchived)
            #expect(model.boxId == 0)
        }
    }

    @Test func `Archive Card judges the stored card, not the pickers`() async throws {
        try await withEditor(cardId: nil) { _, database in
            let preferences = AppPreferences(defaults: UserDefaults(suiteName: "CardEditorModelTests-\(UUID().uuidString)")!)
            preferences.archivedFolderId = 2
            let locked = try makeCollection("Editor Archive", .lockedVisible, in: database)
            let made = try CardMutations(database: database, preferences: preferences)
                .create(CardDraft(title: "Stored", boxId: locked), now: .now)
            let model = CardEditorModel(card: made, database: database, preferences: preferences)
            model.load()
            model.boxId = 0
            model.protectionMode = .hidden
            #expect(model.archiveRequiresOwnerVerification)
            #expect(!model.archive(reconcile: {}))
            #expect(model.alert != nil)
            #expect(try cardRecord(made.id, database)?.boxId == locked)

            #expect(model.archive(ownerVerified: true, reconcile: {}))
            #expect(try cardRecord(made.id, database)?.boxId == 2)
        }
    }

    @Test func `An unsaved protected collection does not make Archive Card ask`() async throws {
        try await withEditor { model, database in
            let locked = try makeCollection("Editor Unsaved", .lockedVisible, in: database)
            model.load()
            model.boxId = locked
            #expect(!model.archiveRequiresOwnerVerification)
            #expect(!model.unarchiveRequiresOwnerVerification)
        }
    }

    @Test func `Unarchive Card asks when the card would be lowered, and waits for the check`() async throws {
        try await withEditor(cardId: nil) { _, database in
            // A Locked collection stands in for a protected Archived one, which no store call can make.
            let locked = try makeCollection("Editor Unarchive", .lockedVisible, in: database)
            let preferences = AppPreferences(defaults: UserDefaults(suiteName: "CardEditorModelTests-\(UUID().uuidString)")!)
            preferences.archivedFolderId = Int(locked)
            let made = try CardMutations(database: database, preferences: preferences)
                .create(CardDraft(title: "Archived", boxId: locked), now: .now)
            let model = CardEditorModel(card: made, database: database, preferences: preferences)
            model.load()
            #expect(model.unarchiveRequiresOwnerVerification)
            #expect(!model.unarchive(reconcile: {}))
            #expect(model.alert != nil)
            #expect(try cardRecord(made.id, database)?.boxId == locked)

            #expect(model.unarchive(ownerVerified: true, reconcile: {}))
            #expect(try cardRecord(made.id, database)?.boxId == 0)
        }
    }

    private func editor(
        _ cardId: Int64?, initialBoxId: Int64 = 0, in harness: ReminderHarness
    ) throws -> CardEditorModel {
        let model = CardEditorModel(
            card: try cardId.map { try harness.card($0) }, initialBoxId: initialBoxId, database: harness.database,
            preferences: harness.preferences)
        model.load()
        return model
    }

    @Test(arguments: [CardProtectionMode.lockedVisible, .hidden])
    func `A save that protects the card rebuilds its reminders`(mode: CardProtectionMode) async throws {
        try await withReminders { harness in
            let model = try editor(2, in: harness)
            model.protectionMode = mode

            let count = try await harness.rebuilds { reconcile in
                let saved = model.save(reconcile: reconcile)
                #expect(saved)
            }

            #expect(count == 1)
            #expect(harness.pendingBodies == [ReminderScheduler.protectedBody])
        }
    }

    @Test func `A save into a protected collection rebuilds the card's reminders`() async throws {
        try await withReminders { harness in
            let locked = try makeCollection("Editor Reminder", .lockedVisible, in: harness.database)
            let model = try editor(2, in: harness)
            model.boxId = locked

            let count = try await harness.rebuilds { reconcile in
                let saved = model.save(reconcile: reconcile)
                #expect(saved)
            }

            #expect(count == 1)
            #expect(harness.pendingBodies == [ReminderScheduler.protectedBody])
        }
    }

    @Test func `Save and Add Another rebuilds the reminders`() async throws {
        try await withReminders { harness in
            try harness.mutations.update(
                id: 2, with: CardDraft(title: "Fixture Card 1", boxId: 0, protectionMode: .lockedVisible), now: .now,
                ownerVerified: false)
            let model = try editor(nil, in: harness)
            model.title = "Another"

            let count = try await harness.rebuilds { reconcile in
                let saved = model.saveAndAddAnother(reconcile: reconcile)
                #expect(saved)
            }

            #expect(count == 1)
            #expect(harness.pendingBodies == [ReminderScheduler.protectedBody])
        }
    }

    @Test func `Archive Card and Unarchive Card rebuild the reminders`() async throws {
        try await withReminders { harness in
            _ = try await harness.protectCard()
            let model = try editor(2, in: harness)

            let archives = try await harness.rebuilds { reconcile in
                let archived = model.archive(ownerVerified: true, reconcile: reconcile)
                #expect(archived)
            }
            #expect(archives == 1)
            #expect(harness.pendingBodies == ["Fixture Prayer 1"])

            let unarchives = try await harness.rebuilds { reconcile in
                let unarchived = model.unarchive(reconcile: reconcile)
                #expect(unarchived)
            }
            #expect(unarchives == 1)
            #expect(harness.pendingBodies == [ReminderScheduler.protectedBody])
        }
    }

    @Test func `A refused or failed change starts no rebuild`() async throws {
        try await withReminders { harness in
            _ = try await harness.protectCard()
            let existing = try editor(2, in: harness)
            existing.boxId = 0
            let new = try editor(nil, in: harness)
            new.title = "Refused"

            let refused = try await harness.rebuilds { reconcile in
                let saved = existing.save(reconcile: reconcile)
                let archived = existing.archive(reconcile: reconcile)
                #expect(!saved && !archived)
            }
            try harness.failWrites()
            let failed = try await harness.rebuilds { reconcile in
                let saved = existing.save(ownerVerified: true, reconcile: reconcile)
                let created = new.save(reconcile: reconcile)
                let added = new.saveAndAddAnother(reconcile: reconcile)
                let archived = existing.archive(ownerVerified: true, reconcile: reconcile)
                #expect(!saved && !created && !added && !archived)
            }

            #expect(refused == 0)
            #expect(failed == 0)
        }
    }

    @Test func `A failed Unarchive Card starts no rebuild`() async throws {
        try await withReminders { harness in
            try harness.mutations.archive(id: 2, now: .now, ownerVerified: false)
            let model = try editor(2, in: harness)
            try harness.failWrites()

            let count = try await harness.rebuilds { reconcile in
                let unarchived = model.unarchive(reconcile: reconcile)
                #expect(!unarchived)
            }

            #expect(count == 0)
        }
    }

    @Test func prayerCountCountsAllPrayers() async throws {
        try await withEditor { model, _ in
            #expect(model.prayerCount == 2)
        }
    }

    @Test func failedSaveKeepsValues() async throws {
        try await withEditor(archivedFolderId: 0) { model, _ in
            let title = model.title
            #expect(!model.archive(reconcile: {}))
            #expect(model.alert != nil)
            #expect(model.title == title)
        }
    }
}
