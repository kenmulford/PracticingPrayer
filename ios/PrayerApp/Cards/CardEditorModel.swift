import Accessibility
import Foundation
import Observation
import PrayerKit

@Observable
final class CardEditorModel {
    enum Outcome { case saved, archived, unarchived, deleted }

    @ObservationIgnored private let database: PrayerDatabase
    @ObservationIgnored private let preferences: AppPreferences
    @ObservationIgnored private var original: PrayerCardRecord?
    @ObservationIgnored private var originalBoxId: Int64
    @ObservationIgnored private var originalMode: CardProtectionMode
    @ObservationIgnored private var boxesById: [Int64: CardBoxRecord] = [:]
    @ObservationIgnored private var isSessionUnlocked: Bool
    @ObservationIgnored private var hasReadStoredCard = false

    var title: String
    var boxId: Int64
    var protectionMode: CardProtectionMode
    var alert: String?

    private(set) var collections: [ListedCollection] = []
    private(set) var storedSystemBox: CardBoxRecord?
    private(set) var prayerCount = 0

    /// The stored name, which a record handed in by a locked screen masks. Empty when it can't be read.
    private(set) var storedTitle = ""
    private(set) var isUnreadable = false

    /// The stored and chosen collections that are Hidden while locked, so the picker keeps them without names.
    var hiddenBoxIds: [Int64] {
        (originalBoxId == boxId ? [boxId] : [originalBoxId, boxId]).filter {
            CollectionProtection.rootState(of: boxesById[$0], isSessionUnlocked: isSessionUnlocked) == .hidden
        }
    }

    init(
        card: PrayerCardRecord?, initialBoxId: Int64 = 0, database: PrayerDatabase, preferences: AppPreferences,
        isSessionUnlocked: Bool = false
    ) {
        self.isSessionUnlocked = isSessionUnlocked
        self.database = database
        self.preferences = preferences
        self.original = card
        let startBoxId = card.map { $0.boxId ?? 0 } ?? initialBoxId
        self.originalBoxId = startBoxId
        self.originalMode = card?.protectionMode ?? .unprotected
        self.title = card?.title ?? ""
        self.boxId = startBoxId
        self.protectionMode = card?.protectionMode ?? .unprotected
    }

    var isNew: Bool { original == nil }

    private var archivedFolderId: Int64 { Int64(preferences.archivedFolderId) }

    var isArchived: Bool { archivedFolderId != 0 && boxId == archivedFolderId }

    var canSave: Bool { !isUnreadable && !trimmedTitle.isEmpty }

    var isDirty: Bool {
        !isUnreadable
            && (title != (original?.title ?? "") || boxId != originalBoxId || protectionMode != originalMode)
    }

    /// Saving that lowers the effective protection needs a fresh device-owner check.
    var requiresOwnerVerification: Bool {
        guard let original else { return false }
        var edited = original
        edited.boxId = boxId
        edited.protectionMode = protectionMode
        return ProtectionPolicy.isLowering(
            from: ProtectionPolicy.effectiveMode(of: original, box: boxesById[originalBoxId]),
            to: ProtectionPolicy.effectiveMode(of: edited, box: boxesById[boxId]))
    }

    private var trimmedTitle: String { title.trimmingCharacters(in: .whitespacesAndNewlines) }

    private var mutations: CardMutations { CardMutations(database: database, preferences: preferences) }

    func load() {
        readStoredCard()
        do {
            let all = try CollectionStore(database: database).collections()
            boxesById = Dictionary(all.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
            let choices = all
                .filter { !$0.isSystem && $0.id != archivedFolderId }
                .sorted { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending }
            collections = CollectionProtection.listed(choices, isSessionUnlocked: isSessionUnlocked)
            // A new card can only start in a user collection; System and Archived fall back to Loose Cards.
            // A Hidden collection is still one, so this reads every choice, listed or not.
            if original == nil, boxId != 0, !choices.contains(where: { $0.id == boxId }) {
                boxId = 0
                originalBoxId = 0
            }
            storedSystemBox = all.first { $0.id == originalBoxId && ($0.isSystem || $0.id == archivedFolderId) }
            if let original {
                prayerCount = try PrayerStore(database: database).prayers(cardId: original.id).count
            }
        } catch {
            alert = error.localizedDescription
        }
    }

    // The caller's record can be masked, and saving it would replace the real name. Read once, so that a later
    // load keeps what the person typed.
    private func readStoredCard() {
        guard let id = original?.id, !hasReadStoredCard else { return }
        hasReadStoredCard = true
        do {
            guard let stored = try storedRecord(id: id) else { throw CardMutationError.cardNotFound(id) }
            original = stored
            originalBoxId = stored.boxId ?? 0
            originalMode = stored.protectionMode ?? .unprotected
            storedTitle = stored.title
            title = stored.title
            boxId = originalBoxId
            protectionMode = originalMode
        } catch {
            isUnreadable = true
            title = ""
            alert = error.localizedDescription
        }
    }

    /// True when the lock takes this card away, so its editor closes. Otherwise the collections are listed as a
    /// locked session names them.
    func sessionLocked() -> Bool {
        if let original, ProtectedContent(database: database).hidesCard(original.id) { return true }
        isSessionUnlocked = false
        load()
        return false
    }

    func save(now: Date = .now, ownerVerified: Bool = false, reconcile: () -> Void) -> Bool {
        guard canSave else { return false }
        return perform {
            if let original {
                if isDirty {
                    try mutations.update(
                        id: original.id,
                        with: CardDraft(title: trimmedTitle, boxId: boxId, protectionMode: protectionMode), now: now,
                        ownerVerified: ownerVerified)
                }
            } else {
                _ = try mutations.create(
                    CardDraft(title: trimmedTitle, boxId: boxId, protectionMode: protectionMode), now: now)
            }
            reconcile()
            AccessibilityNotification.Announcement(String(localized: "Card saved")).post()
        }
    }

    func saveAndAddAnother(now: Date = .now, reconcile: () -> Void) -> Bool {
        guard isNew, canSave else { return false }
        return perform {
            _ = try mutations.create(
                CardDraft(title: trimmedTitle, boxId: boxId, protectionMode: protectionMode), now: now)
            reconcile()
            AccessibilityNotification.Announcement(String(localized: "Card saved")).post()
            title = ""
            protectionMode = .unprotected
        }
    }

    // Archive Card and Unarchive Card write the stored card, so the pickers' unsaved values have no part here.
    var archiveRequiresOwnerVerification: Bool {
        guard let original else { return false }
        return (try? mutations.archiveLowersProtection(id: original.id)) ?? false
    }

    var unarchiveRequiresOwnerVerification: Bool {
        guard let original else { return false }
        return (try? mutations.unarchiveLowersProtection(id: original.id)) ?? false
    }

    func archive(now: Date = .now, ownerVerified: Bool = false, reconcile: () -> Void) -> Bool {
        guard let original else { return false }
        return perform {
            try mutations.archive(id: original.id, now: now, ownerVerified: ownerVerified)
            reconcile()
            try refreshStoredBox(id: original.id)
        }
    }

    func unarchive(now: Date = .now, ownerVerified: Bool = false, reconcile: () -> Void) -> Bool {
        guard let original else { return false }
        return perform {
            try mutations.unarchive(id: original.id, now: now, ownerVerified: ownerVerified)
            reconcile()
            try refreshStoredBox(id: original.id)
        }
    }

    func delete() -> Bool {
        guard let original else { return false }
        return perform { try mutations.delete(id: original.id) }
    }

    private func storedRecord(id: Int64) throws -> PrayerCardRecord? {
        let list = try database.cardList(isSessionUnlocked: true)
        return list.sections.lazy.compactMap({ $0.cards.first { $0.card.id == id }?.card }).first
    }

    private func refreshStoredBox(id: Int64) throws {
        guard let record = try storedRecord(id: id) else { return }
        original = record
        originalBoxId = record.boxId ?? 0
        boxId = originalBoxId
    }

    private func perform(_ work: () throws -> Void) -> Bool {
        do {
            try work()
            return true
        } catch {
            alert = error.localizedDescription
            return false
        }
    }
}
