import Observation
import PrayerKit
import SwiftUI

@Observable
final class TagsModel {
    @ObservationIgnored private let database: PrayerDatabase
    @ObservationIgnored private let isSessionUnlocked: () -> Bool
    @ObservationIgnored private let announce: @MainActor (String) -> Void

    private(set) var load: Result<[TagSummary], any Error>?
    var pendingDelete: PrayerTagRecord?
    var errorMessage: String?

    init(
        database: PrayerDatabase, isSessionUnlocked: @escaping () -> Bool = { false },
        announce: @escaping @MainActor (String) -> Void = HighPriorityAnnouncement.post
    ) {
        self.database = database
        self.isSessionUnlocked = isSessionUnlocked
        self.announce = announce
    }

    static func canDelete(_ tag: PrayerTagRecord) -> Bool {
        tag.isSystem != true
    }

    // The Tags path is the one record of what is open in every layout: the chosen tag first, then what is over it.
    static func chosenTagId(in path: [TagsRoute]) -> Int64? {
        guard case .tagPrayers(let id)? = path.first else { return nil }
        return id
    }

    static func path(_ path: [TagsRoute], choosing route: TagsRoute?) -> [TagsRoute] {
        guard route != path.first else { return path }
        return route.map { [$0] } ?? []
    }

    static func path(_ path: [TagsRoute], openingOver over: [TagsRoute]) -> [TagsRoute] {
        guard let chosen = path.first else { return [] }
        return [chosen] + over
    }

    static func keepingChosenTag(_ path: [TagsRoute]) -> [TagsRoute] {
        chosenTagId(in: path) == nil ? [] : path
    }

    static func path(_ path: [TagsRoute], among load: Result<[TagSummary], any Error>?) -> [TagsRoute] {
        guard case .success(let summaries)? = load, let chosen = chosenTagId(in: path),
            !summaries.contains(where: { $0.tag.id == chosen })
        else { return path }
        return []
    }

    func reload() {
        load = Result { try TagStore(database: database).tags(isSessionUnlocked: isSessionUnlocked()) }
    }

    func summary(id: Int64) -> TagSummary? {
        guard case .success(let summaries)? = load else { return nil }
        return summaries.first { $0.tag.id == id }
    }

    @discardableResult
    func confirmDelete() -> Bool {
        guard let tag = pendingDelete else { return false }
        defer {
            pendingDelete = nil
            reload()
        }
        do {
            try TagStore(database: database).deleteTag(id: tag.id)
            announce(String(localized: "Tag deleted"))
            return true
        } catch {
            errorMessage = error.localizedDescription
            return false
        }
    }
}
