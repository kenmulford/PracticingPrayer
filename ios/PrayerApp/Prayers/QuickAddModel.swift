import Accessibility
import Foundation
import Observation
import PrayerKit

@Observable
final class QuickAddModel {
    enum AddTo: Hashable, CaseIterable { case newCard, existingCard }

    struct PrayerEntry: Identifiable, Equatable {
        let id: UUID
        var title: String
        var details: String
    }

    typealias Saver = @Sendable (QuickAddRequest, Date) throws -> Int

    @ObservationIgnored private let database: PrayerDatabase
    @ObservationIgnored private let saver: Saver
    private let initialPrayers: [PrayerEntry]
    private let initialCardTitle: String
    private let preselectsSystemCard: Bool
    @ObservationIgnored var onTargetChange: (() -> Void)?

    var addTo: AddTo {
        didSet {
            guard addTo != oldValue else { return }
            switch addTo {
            case .existingCard:
                cardTitle = ""
                collectionId = 0
            case .newCard:
                cardTitle = initialCardTitle
                pickedCardId = nil
                pickedCardTitle = nil
            }
            onTargetChange?()
        }
    }
    var collectionId: Int64 = 0
    var cardTitle: String
    var selectedCardId: Int64? { targetsSystemCard ? systemCardId : pickedCardId }
    var selectedCardTitle: String? {
        targetsSystemCard ? systemCardTitle ?? String(localized: "Quick Add") : pickedCardTitle
    }
    private var pickedCardId: Int64?
    private var pickedCardTitle: String?
    private var systemCardId: Int64?
    private var systemCardTitle: String?
    /// Picking the Quick Add card in Select Card counts as the preselection, so a relock masks its title too.
    private var targetsSystemCard: Bool {
        preselectsSystemCard && addTo == .existingCard && (pickedCardId == nil || pickedCardId == systemCardId)
    }
    var prayers: [PrayerEntry]
    private(set) var collections: [ListedCollection] = []
    /// The selected collection when it is Hidden while locked, so the picker can keep it without its name.
    var hiddenCollectionId: Int64? { hiddenCollectionIds.contains(collectionId) ? collectionId : nil }
    private var hiddenCollectionIds: Set<Int64> = []
    private(set) var isSaving = false
    var errorMessage: String?
    var cardErrorMessage: String?

    init(
        database: PrayerDatabase, prayers: [PrayerEntry]? = nil, cardTitle: String = "", saver: Saver? = nil,
        preselectsSystemCard: Bool = false
    ) {
        let seeded = prayers ?? [Self.emptyEntry()]
        self.database = database
        self.initialPrayers = seeded
        self.initialCardTitle = cardTitle
        self.preselectsSystemCard = preselectsSystemCard
        self.addTo = preselectsSystemCard ? .existingCard : .newCard
        self.prayers = seeded
        self.cardTitle = cardTitle
        self.saver =
            saver ?? { request, now in
                try QuickAddSaver(database: database).save(request, now: now).savedCount
            }
    }

    var canSave: Bool {
        guard !isSaving, prayers.contains(where: { !Self.isBlank($0.title) }) else { return false }
        switch addTo {
        case .newCard: return !Self.isBlank(cardTitle)
        case .existingCard: return targetsSystemCard || pickedCardId != nil
        }
    }

    var isDirty: Bool {
        Self.signature(prayers) != Self.signature(initialPrayers)
            || cardTitle != initialCardTitle
            || (pickedCardId != nil && pickedCardId != systemCardId)
    }

    func loadCollections(isSessionUnlocked: Bool = false) {
        let boxes = ((try? CollectionStore(database: database).collections()) ?? []).filter { !$0.isSystem }
        collections = CollectionProtection.listed(boxes, isSessionUnlocked: isSessionUnlocked)
        hiddenCollectionIds = Set(boxes.map(\.id)).subtracting(collections.map(\.id))
    }

    func loadSystemCard(isSessionUnlocked: Bool = false) {
        guard preselectsSystemCard else { return }
        do {
            let system = try QuickAddSaver(database: database).systemCard()
            systemCardId = system?.card.id
            systemCardTitle = system.map {
                ProtectionPolicy.isAccessBlocked($0.card, box: $0.box, isSessionUnlocked: isSessionUnlocked)
                    ? ProtectionPolicy.maskedTitle : $0.card.title
            }
        } catch {
            // The title read before may be one a locked session must not show.
            systemCardTitle = nil
            cardErrorMessage = error.localizedDescription
        }
    }

    func addPrayer() {
        prayers.append(Self.emptyEntry())
    }

    func removePrayer(id: UUID) {
        guard prayers.count > 1 else { return }
        prayers.removeAll { $0.id == id }
    }

    func selectCard(id: Int64, title: String) {
        pickedCardId = id
        pickedCardTitle = title
        onTargetChange?()
    }

    /// Drops a pick that a locked session may not name. A card that can't be read counts as one.
    func clearProtectedPick() {
        guard !targetsSystemCard, let cardId = pickedCardId else { return }
        do {
            let card = try database.cardList(isSessionUnlocked: false).sections.flatMap(\.cards)
                .first { $0.card.id == cardId }
            if card?.isMasked == false { return }
        } catch {
            cardErrorMessage = error.localizedDescription
        }
        pickedCardId = nil
        pickedCardTitle = nil
        onTargetChange?()
    }

    func save(now: Date = .now) async -> Bool {
        guard canSave else { return false }
        isSaving = true
        defer { isSaving = false }
        errorMessage = nil
        let entries = prayers.map { QuickAddPrayer(title: $0.title, details: $0.details) }
        let write: @Sendable () throws -> Int
        if targetsSystemCard {
            let database = database
            write = { try QuickAddSaver(database: database).saveToSystemCard(entries, now: now).savedCount }
        } else {
            let target: QuickAddTarget
            switch addTo {
            case .newCard: target = .newCard(title: cardTitle, boxId: collectionId)
            case .existingCard: target = .existingCard(id: pickedCardId ?? 0)
            }
            let request = QuickAddRequest(target: target, prayers: entries)
            let saver = saver
            write = { try saver(request, now) }
        }
        do {
            let savedCount = try await Task.detached { try write() }.value
            let message =
                savedCount == 1
                ? String(localized: "Prayer saved")
                : String(localized: "\(savedCount) prayers saved")
            AccessibilityNotification.Announcement(message).post()
            return true
        } catch {
            errorMessage = error.localizedDescription
            return false
        }
    }

    private static func emptyEntry() -> PrayerEntry {
        PrayerEntry(id: UUID(), title: "", details: "")
    }

    private static func signature(_ entries: [PrayerEntry]) -> [[String]] {
        entries.map {
            [
                $0.id.uuidString, $0.title.trimmingCharacters(in: .whitespacesAndNewlines),
                $0.details.trimmingCharacters(in: .whitespacesAndNewlines),
            ]
        }
    }

    private static func isBlank(_ text: String) -> Bool {
        text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }
}
