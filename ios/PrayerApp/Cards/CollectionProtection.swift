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

    static func rootState(of box: CardBoxRecord?, isSessionUnlocked: Bool) -> CollectionRootState {
        guard !isSessionUnlocked, let box else { return .normal }
        switch ProtectionPolicy.collectionMode(of: box) {
        case .lockedVisible: return .locked
        case .hidden: return .hidden
        case .unprotected: return .normal
        }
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
