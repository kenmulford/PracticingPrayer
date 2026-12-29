import PrayerKit

/// What a lock may not leave on screen. Read from the database each time, because the copy a screen holds can
/// predate the card turning protected. A record that is missing or can't be read counts as protected.
struct ProtectedContent {
    /// Nil while there is no database to query, which hides everything.
    private let database: PrayerDatabase?

    init(database: PrayerDatabase) {
        self.database = database
    }

    init(_ services: AppServices) {
        database = services.phase == .open ? services.database : nil
    }

    func hidesCard(_ id: Int64) -> Bool {
        (try? readHidesCard(id)) ?? true
    }

    /// `hidesCard` for a caller that reports a failed read.
    func readHidesCard(_ id: Int64) throws -> Bool {
        try database?.effectiveProtectionMode(ofCard: id) != .unprotected
    }

    func hidesPrayer(_ id: Int64) -> Bool {
        hidesAnyPrayer([id])
    }

    func hidesAnyPrayer(_ ids: [Int64]) -> Bool {
        let visible = lockedSessionPrayerIds()
        return ids.contains { !visible.contains($0) }
    }

    private func lockedSessionPrayerIds() -> Set<Int64> {
        let visible = database.flatMap {
            try? PrayerStore(database: $0)
                .prayers(segment: .all, isSessionUnlocked: false, includingArchivedCards: true)
        }
        return Set(visible?.map(\.record.id) ?? [])
    }

    func storedCollection(_ id: Int64) -> CardBoxRecord? {
        database.flatMap { try? CollectionStore(database: $0).collections().first { $0.id == id } }
    }

    /// A Locked collection keeps its name, so only a Hidden one is taken away.
    func hidesCollection(_ id: Int64) -> Bool {
        guard let box = storedCollection(id) else { return true }
        return CollectionProtection.rootState(of: box, isSessionUnlocked: false) == .hidden
    }

    func hides(_ route: HomeRoute) -> Bool {
        switch route {
        case .card(let id): hidesCard(id)
        case .prayer(let id): hidesPrayer(id)
        case .overdue, .unanswered, .activeCards, .answeredOnThisDay, .tagPrayers: false
        }
    }

    func hides(_ route: CardsRoute) -> Bool {
        switch route {
        case .card(let id): hidesCard(id)
        case .prayer(let id): hidesPrayer(id)
        case .tagPrayers: false
        }
    }

    func hides(_ route: PrayersRoute) -> Bool {
        switch route {
        case .card(let id): hidesCard(id)
        case .prayer(let id): hidesPrayer(id)
        case .tagPrayers: false
        }
    }

    func hides(_ route: TagsRoute) -> Bool {
        switch route {
        case .card(let id): hidesCard(id)
        case .prayer(let id): hidesPrayer(id)
        case .tagPrayers, .openedTag: false
        }
    }
}
