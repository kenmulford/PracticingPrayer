import PrayerKit

nonisolated enum CollectionRootState: Equatable { case normal, locked, hidden }

nonisolated struct CollectionRootSections {
    var user: [CardSection] = []
    var system: [CardSection] = []

    func contains(_ boxId: Int64) -> Bool {
        (user + system).contains { $0.boxId == boxId }
    }
}

/// A collection a list may name in the current session state.
nonisolated struct ListedCollection: Equatable, Sendable, Identifiable {
    let box: CardBoxRecord
    let isLocked: Bool

    var id: Int64 { box.id }
    var name: String { box.name }
}

/// The one place a collection list reads a box's protection. It never reads cards or prayers, so a
/// locked list reveals neither a count nor a masked prayer.
nonisolated enum CollectionProtection {
    static func listed(_ boxes: [CardBoxRecord], isSessionUnlocked: Bool) -> [ListedCollection] {
        boxes.compactMap { box in
            let state = rootState(of: box, isSessionUnlocked: isSessionUnlocked)
            return state == .hidden ? nil : ListedCollection(box: box, isLocked: state == .locked)
        }
    }

    /// The collections Move To offers, A to Z.
    static func moveTargets(_ database: PrayerDatabase, isSessionUnlocked: Bool) throws -> [ListedCollection] {
        let boxes = try CollectionStore(database: database).collections()
            .filter { !$0.isSystem }
            .sorted { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending }
        return listed(boxes, isSessionUnlocked: isSessionUnlocked)
    }

    /// What a move to `boxId` calls its destination.
    static func moveTargetName(_ database: PrayerDatabase, toBox boxId: Int64, isSessionUnlocked: Bool) -> String {
        if boxId == 0 { return String(localized: "Loose Cards") }
        let targets = (try? moveTargets(database, isSessionUnlocked: isSessionUnlocked)) ?? []
        return targets.first { $0.id == boxId }?.name ?? ""
    }

    static func rootState(of box: CardBoxRecord?, isSessionUnlocked: Bool) -> CollectionRootState {
        guard !isSessionUnlocked, let box else { return .normal }
        switch ProtectionPolicy.collectionMode(of: box) {
        case .lockedVisible: return .locked
        case .hidden: return .hidden
        case .unprotected: return .normal
        }
    }

    /// The collection open beside the list: the current one while its row stays unlocked, else the first unlocked
    /// row after its former place, else the first unlocked row. Both row lists are in the order shown.
    static func selection(
        among rows: [CardSection], shownBefore: [CardSection], current: Int64?, isSessionUnlocked: Bool
    ) -> Int64? {
        let unlocked = rows
            .filter { rootState(of: $0.box, isSessionUnlocked: isSessionUnlocked) == .normal }
            .map(\.boxId)
        guard let current else { return unlocked.first }
        if unlocked.contains(current) { return current }
        let following = shownBefore.map(\.boxId).drop { $0 != current }
        return following.first(where: unlocked.contains) ?? unlocked.first
    }

    static func rootSections(_ sections: [CardSection], isSessionUnlocked: Bool) -> CollectionRootSections {
        CollectionRootSections(
            user: sections.filter {
                $0.box?.isSystem != true
                    && rootState(of: $0.box, isSessionUnlocked: isSessionUnlocked) != .hidden
            },
            system: sections.filter { $0.box?.isSystem == true })
    }
}
