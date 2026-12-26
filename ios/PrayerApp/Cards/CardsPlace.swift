import PrayerKit

/// Where the person is on Cards, which decides what folding a Duo shows.
nonisolated struct CardsPlace: Equatable, Sendable {
    enum Shown: Equatable, Sendable { case list, collection, page }

    /// True while the selected collection is one the app filled in, with no tap since.
    private(set) var isCollectionAutomatic = false

    mutating func appSelectedCollection() { isCollectionAutomatic = true }
    mutating func personTapped() { isCollectionAutomatic = false }

    /// `pages` starts with the open card. `rows` is the collections list, which decides what is still there to show.
    func shownOnFolding(
        pages: [CardsRoute], collection: Int64?, rows: [CardSection], database: PrayerDatabase,
        isSessionUnlocked: Bool
    ) -> Shown {
        if case .card(let id) = pages.first,
            let mode = try? database.effectiveProtectionMode(ofCard: id),
            isSessionUnlocked || mode == .unprotected
        {
            return .page
        }
        guard !isCollectionAutomatic, let collection,
            CollectionProtection.selection(
                among: rows, shownBefore: [], current: collection, isSessionUnlocked: isSessionUnlocked) == collection
        else { return .list }
        return .collection
    }
}
