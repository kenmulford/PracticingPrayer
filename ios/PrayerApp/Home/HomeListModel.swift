import Foundation
import Observation
import PrayerKit

enum HomeListScope: Hashable { case overdue, unanswered, activeCards, answeredOnThisDay }

struct HomeListSection: Identifiable, Equatable {
    let id: Int64
    let title: String?
    let items: [PrayerListItem]
}

@Observable
final class HomeListModel {
    private let scope: HomeListScope
    private let database: PrayerDatabase
    private let overdueDayThreshold: Int
    private let isSessionUnlocked: () -> Bool
    private let now: () -> Date
    private let announce: @MainActor (String) -> Void

    private(set) var sections: [HomeListSection]?
    private(set) var loadFailed = false
    var pendingDelete: PrayerListItem?
    var errorMessage: String?

    init(
        scope: HomeListScope, database: PrayerDatabase, overdueDayThreshold: Int,
        isSessionUnlocked: @escaping () -> Bool = { false }, now: @escaping () -> Date = { .now },
        announce: @escaping @MainActor (String) -> Void = HighPriorityAnnouncement.post
    ) {
        self.scope = scope
        self.database = database
        self.overdueDayThreshold = overdueDayThreshold
        self.isSessionUnlocked = isSessionUnlocked
        self.now = now
        self.announce = announce
    }

    var isEmpty: Bool { sections?.allSatisfy { $0.items.isEmpty } ?? true }

    func load() {
        do {
            let listed = try store.prayers(
                segment: scope == .answeredOnThisDay ? .answered : .active, isSessionUnlocked: isSessionUnlocked())
            switch scope {
            case .overdue:
                let overdue = try database.overduePrayers(
                    now: now(), overdueDayThreshold: overdueDayThreshold, isSessionUnlocked: isSessionUnlocked())
                sections = [HomeListSection(id: 0, title: nil, items: listed.items(withIds: overdue.map(\.id)))]
            case .answeredOnThisDay:
                let answered = try database.answeredOnThisDay(now: now(), isSessionUnlocked: isSessionUnlocked())
                sections = [HomeListSection(id: 0, title: nil, items: listed.items(withIds: answered.map(\.id)))]
            case .unanswered:
                sections = [HomeListSection(id: 0, title: nil, items: listed)]
            case .activeCards:
                var order: [Int64] = []
                var grouped: [Int64: [PrayerListItem]] = [:]
                for item in listed {
                    let cardId = item.record.prayerCardId
                    if grouped[cardId] == nil { order.append(cardId) }
                    grouped[cardId, default: []].append(item)
                }
                sections = order.map { id in
                    let items = grouped[id] ?? []
                    return HomeListSection(id: id, title: items.first?.cardTitle, items: items)
                }
            }
            loadFailed = false
        } catch {
            loadFailed = true
        }
    }

    func setAnswered(_ item: PrayerListItem, answered: Bool) {
        let message = answered
            ? String(localized: "Prayer marked as answered") : String(localized: "Prayer marked as active")
        perform(announcing: message) {
            if answered {
                try store.markAnswered(id: item.record.id, now: now())
            } else {
                try store.markActive(id: item.record.id, now: now())
            }
        }
    }

    func confirmDelete() {
        guard let item = pendingDelete else { return }
        pendingDelete = nil
        perform(announcing: String(localized: "Prayer deleted")) { try store.delete(id: item.record.id) }
    }

    private var store: PrayerStore { PrayerStore(database: database) }

    private func perform(announcing result: String, _ change: () throws -> Void) {
        do {
            try change()
            load()
            announce(result)
        } catch {
            errorMessage = error.localizedDescription
            load()
        }
    }
}
