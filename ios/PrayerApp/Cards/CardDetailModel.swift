import Foundation
import Observation
import PrayerKit

@Observable
final class CardDetailModel {
    @ObservationIgnored let cardId: Int64
    @ObservationIgnored private let database: PrayerDatabase
    @ObservationIgnored private let preferences: AppPreferences
    @ObservationIgnored private let announce: @MainActor (String) -> Void
    @ObservationIgnored private(set) var isSessionUnlocked: Bool

    private(set) var card: PrayerCardRecord?
    private(set) var collectionName = ""
    private(set) var isProtected = false
    private(set) var isHiddenCard = false
    private(set) var lastPrayed: Date?
    private(set) var isMutating = false
    var searchText = ""
    var errorMessage: String?
    private(set) var shareItem: ShareItem?
    var shareError: String?
    var canShowShare: Bool { !isSystem && !isProtected }
    var isSystem: Bool { card?.isSystem ?? false }
    var isArchived: Bool {
        let folder = Int64(preferences.archivedFolderId)
        return folder != 0 && card?.boxId == folder
    }
    private(set) var prayerCount = 0
    private(set) var activePrayerCount = 0
    var canPray: Bool { activePrayerCount > 0 }
    private(set) var activePrayers: [PrayerRequestRecord] = []
    private(set) var answeredPrayers: [PrayerRequestRecord] = []
    /// Set once a loaded card is gone from the database, so its page closes: a save from it would fail.
    private(set) var isCardDeleted = false

    init(
        cardId: Int64, database: PrayerDatabase, preferences: AppPreferences, isSessionUnlocked: Bool = false,
        announce: @escaping @MainActor (String) -> Void = HighPriorityAnnouncement.post
    ) {
        self.isSessionUnlocked = isSessionUnlocked
        self.cardId = cardId
        self.database = database
        self.preferences = preferences
        self.announce = announce
    }

    func setSessionUnlocked(_ unlocked: Bool) {
        guard unlocked != isSessionUnlocked else { return }
        isSessionUnlocked = unlocked
        load()
    }

    func load() {
        do {
            let id = cardId
            var found = find(id, in: try database.cardList(isSessionUnlocked: isSessionUnlocked))
            // A page already showing the card keeps reading it once its collection turns Hidden. Stale or masked
            // fields would otherwise be written back by the next save from this page.
            if card != nil, found?.item.isMasked ?? true {
                guard let stored = find(id, in: try database.cardList(isSessionUnlocked: true)) else {
                    isCardDeleted = true
                    return
                }
                if isHidden(stored.section.box) { found = stored }
            }
            guard let (section, item) = found else { return }
            let record = item.card
            card = record
            isProtected = !ShareItemBuilder.isShareable(record, box: section.box)
            collectionName = isHidden(section.box) ? "" : section.box?.name ?? String(localized: "Loose Cards")
            isHiddenCard = ProtectionPolicy.effectiveMode(of: record, box: section.box) == .hidden
            lastPrayed = try database.lastPrayed(cardId: cardId)

            let all = try PrayerStore(database: database).prayers(cardId: cardId).map(\.record)
            prayerCount = all.count
            do {
                shareItem = try ShareItemBuilder.card(record, prayers: all)
            } catch {
                shareItem = nil
                shareError = error.localizedDescription
            }
            activePrayerCount = all.filter { !$0.isAnswered }.count
            let query = searchText.trimmingCharacters(in: .whitespacesAndNewlines)
            let matching = query.isEmpty ? all : all.filter { $0.title.range(of: query, options: .caseInsensitive) != nil }
            activePrayers = matching.filter { !$0.isAnswered }
            answeredPrayers = matching.filter(\.isAnswered)
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    private func isHidden(_ box: CardBoxRecord?) -> Bool {
        CollectionProtection.rootState(of: box, isSessionUnlocked: isSessionUnlocked) == .hidden
    }

    private func find(_ id: Int64, in list: CardList) -> (section: CardSection, item: CardListItem)? {
        list.sections.lazy.compactMap { section in
            section.cards.first { $0.card.id == id }.map { (section: section, item: $0) }
        }.first
    }

    private var mutations: CardMutations { CardMutations(database: database, preferences: preferences) }
    private var prayers: PrayerStore { PrayerStore(database: database) }

    func toggleFavorite(now: Date = .now) {
        guard let card else { return }
        let message = card.isFavorite ? String(localized: "Card unfavorited") : String(localized: "Card favorited")
        mutate(announcing: message) { try mutations.setFavorite(id: cardId, !card.isFavorite, now: now) }
    }

    // A change the write would refuse answers false, so its error shows without a prompt.
    func moveRequiresOwnerVerification(toBox boxId: Int64) -> Bool {
        (try? mutations.moveLowersProtection(id: cardId, toBox: boxId)) ?? false
    }

    var archiveRequiresOwnerVerification: Bool {
        (try? mutations.archiveLowersProtection(id: cardId)) ?? false
    }

    var unarchiveRequiresOwnerVerification: Bool {
        (try? mutations.unarchiveLowersProtection(id: cardId)) ?? false
    }

    func move(toBox boxId: Int64, now: Date = .now, ownerVerified: Bool = false, reconcile: () -> Void) {
        let destination = boxId == 0
            ? String(localized: "Loose Cards")
            : (try? CollectionProtection.moveTargets(database, isSessionUnlocked: isSessionUnlocked))?
                .first { $0.id == boxId }?.name ?? ""
        mutate(announcing: String(localized: "Moved \(1) cards to \(destination)")) {
            try mutations.move(id: cardId, toBox: boxId, now: now, ownerVerified: ownerVerified)
            reconcile()
        }
    }

    @discardableResult
    func archive(now: Date = .now, ownerVerified: Bool = false, reconcile: () -> Void) -> Bool {
        mutate(announcing: String(localized: "Archived \(1) cards")) {
            try mutations.archive(id: cardId, now: now, ownerVerified: ownerVerified)
            reconcile()
        }
    }

    func unarchive(now: Date = .now, ownerVerified: Bool = false, reconcile: () -> Void) {
        mutate(announcing: String(localized: "Unarchived \(1) cards")) {
            try mutations.unarchive(id: cardId, now: now, ownerVerified: ownerVerified)
            reconcile()
        }
    }

    func delete() -> Bool {
        mutate(announcing: String(localized: "Deleted \(1) cards")) { try mutations.delete(id: cardId) }
    }

    func markAnswered(prayerId: Int64, now: Date = .now) {
        mutate(announcing: HighPriorityAnnouncement.prayerMarked(answered: true)) {
            try prayers.markAnswered(id: prayerId, now: now)
        }
    }

    func markActive(prayerId: Int64, now: Date = .now) {
        mutate(announcing: HighPriorityAnnouncement.prayerMarked(answered: false)) {
            try prayers.markActive(id: prayerId, now: now)
        }
    }

    func deletePrayer(id: Int64) {
        mutate(announcing: String(localized: "Prayer deleted")) { try prayers.delete(id: id) }
    }

    @discardableResult
    private func mutate(announcing result: String, _ work: () throws -> Void) -> Bool {
        guard !isMutating else { return false }
        isMutating = true
        defer { isMutating = false }
        do {
            try work()
            load()
            announce(result)
            return true
        } catch {
            errorMessage = error.localizedDescription
            return false
        }
    }
}
