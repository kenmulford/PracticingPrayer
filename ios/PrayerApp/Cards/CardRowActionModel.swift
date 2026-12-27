import Foundation
import Observation
import PrayerKit

enum CardRowAction: Hashable, CaseIterable {
    case pray, favorite, unfavorite, edit, moveTo, archive, unarchive, delete
}

enum CardRowIcon: Equatable {
    case prayingHands
    case system(String)
}

extension CardRowAction {
    var title: LocalizedStringResource {
        switch self {
        case .pray: "Pray"
        case .favorite: "Favorite"
        case .unfavorite: "Unfavorite"
        case .edit: "Edit"
        case .moveTo: "Move To…"
        case .archive: "Archive"
        case .unarchive: "Unarchive"
        case .delete: "Delete"
        }
    }

    /// The long press menu's Delete asks first, so it ends in an ellipsis. The swipe button keeps the short word.
    var menuTitle: LocalizedStringResource { self == .delete ? "Delete…" : title }

    var icon: CardRowIcon {
        switch self {
        case .pray: .prayingHands
        case .favorite: .system("star.fill")
        case .unfavorite: .system("star.slash")
        case .edit: .system("pencil")
        case .moveTo: .system("folder")
        case .archive: .system("archivebox")
        case .unarchive: .system("tray.and.arrow.up")
        case .delete: .system("trash")
        }
    }
}

@Observable
final class CardRowActionModel {
    private let title: String
    private let isFavorite: Bool
    private let isArchived: Bool
    private let isSystem: Bool
    private let isMasked: Bool
    private let activePrayerCount: Int

    init(title: String, isFavorite: Bool, isArchived: Bool, isSystem: Bool, isMasked: Bool, activePrayerCount: Int) {
        self.title = title
        self.isFavorite = isFavorite
        self.isArchived = isArchived
        self.isSystem = isSystem
        self.isMasked = isMasked
        self.activePrayerCount = activePrayerCount
    }

    convenience init(item: CardListItem, archivedFolderId: Int64) {
        self.init(
            title: item.card.title, isFavorite: item.card.isFavorite,
            isArchived: archivedFolderId != 0 && item.card.boxId == archivedFolderId,
            isSystem: item.card.isSystem == true, isMasked: item.isMasked,
            activePrayerCount: item.activePrayerCount ?? 0)
    }

    private var favoriteAction: CardRowAction { isFavorite ? .unfavorite : .favorite }
    private var archiveAction: CardRowAction { isArchived ? .unarchive : .archive }

    /// An unavailable item is left out, not disabled. The Quick Add card can only be prayed for and moved.
    var menuActions: [CardRowAction] {
        guard !isMasked else { return [] }
        let pray: [CardRowAction] = activePrayerCount > 0 ? [.pray] : []
        let rest: [CardRowAction] = isSystem ? [.moveTo] : [.edit, favoriteAction, .moveTo, archiveAction, .delete]
        return pray + rest
    }

    private var hasSwipeActions: Bool { !isSystem && !isMasked }

    var leadingActions: [CardRowAction] { hasSwipeActions ? [favoriteAction] : [] }

    var trailingActions: [CardRowAction] { hasSwipeActions ? [archiveAction, .delete] : [] }

    var deleteMessage: String {
        switch activePrayerCount {
        case 0: String(localized: "Delete “\(title)”?")
        case 1: String(localized: "Delete “\(title)” and its 1 prayer?")
        default: String(localized: "Delete “\(title)” and its \(activePrayerCount) prayers?")
        }
    }

    /// Move To has its own question, because the answer depends on the chosen collection.
    static func requiresOwnerVerification(
        _ action: CardRowAction, cardId: Int64, database: PrayerDatabase, preferences: AppPreferences
    ) -> Bool {
        let model = CardDetailModel(cardId: cardId, database: database, preferences: preferences)
        switch action {
        case .archive: return model.archiveRequiresOwnerVerification
        case .unarchive: return model.unarchiveRequiresOwnerVerification
        case .pray, .favorite, .unfavorite, .edit, .moveTo, .delete: return false
        }
    }

    static func moveRequiresOwnerVerification(
        cardId: Int64, toBox boxId: Int64, database: PrayerDatabase, preferences: AppPreferences
    ) -> Bool {
        CardDetailModel(cardId: cardId, database: database, preferences: preferences)
            .moveRequiresOwnerVerification(toBox: boxId)
    }

    static func perform(
        _ action: CardRowAction, cardId: Int64, database: PrayerDatabase, preferences: AppPreferences,
        isSessionUnlocked: Bool, ownerVerified: Bool = false,
        announce: @escaping @MainActor (String) -> Void = HighPriorityAnnouncement.post, reconcile: () -> Void
    ) -> String? {
        let model = CardDetailModel(
            cardId: cardId, database: database, preferences: preferences, isSessionUnlocked: isSessionUnlocked,
            announce: announce)
        model.load()
        switch action {
        case .favorite, .unfavorite: model.toggleFavorite()
        case .archive: model.archive(ownerVerified: ownerVerified, reconcile: reconcile)
        case .unarchive: model.unarchive(ownerVerified: ownerVerified, reconcile: reconcile)
        case .delete: if model.delete() { reconcile() }
        case .pray, .edit, .moveTo: return nil
        }
        return model.errorMessage
    }

    static func move(
        cardId: Int64, toBox boxId: Int64, database: PrayerDatabase, preferences: AppPreferences,
        isSessionUnlocked: Bool, ownerVerified: Bool = false,
        announce: @escaping @MainActor (String) -> Void = HighPriorityAnnouncement.post, reconcile: () -> Void
    ) -> String? {
        let model = CardDetailModel(
            cardId: cardId, database: database, preferences: preferences, isSessionUnlocked: isSessionUnlocked,
            announce: announce)
        model.load()
        model.move(toBox: boxId, ownerVerified: ownerVerified, reconcile: reconcile)
        return model.errorMessage
    }

    static func previewTitles(
        cardId: Int64, database: PrayerDatabase, preferences: AppPreferences, isSessionUnlocked: Bool
    ) -> [String] {
        let model = CardDetailModel(
            cardId: cardId, database: database, preferences: preferences, isSessionUnlocked: isSessionUnlocked)
        model.load()
        return model.activePrayers.prefix(3).map(\.title)
    }
}
