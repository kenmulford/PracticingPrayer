import Foundation
import Observation
import PrayerKit

enum HomeListScope: Hashable { case overdue, unanswered, activeCards, answeredOnThisDay }

struct HomeListCollection: Equatable {
    let name: String
    let isLocked: Bool
}

struct HomeListSection: Identifiable, Equatable {
    let id: Int64
    let title: String?
    let items: [PrayerListItem]
    /// Set on a collection's first card only.
    var collection: HomeListCollection?
}

@Observable
final class HomeListModel {
    private let scope: HomeListScope
    private let database: PrayerDatabase
    private let overdueDayThreshold: () -> Int
    private let isSessionUnlocked: () -> Bool
    private let now: () -> Date
    private let announce: @MainActor (String) -> Void

    private(set) var sections: [HomeListSection]?
    /// Nil outside It's Been a While, as `lastPrayedLines` is empty.
    private(set) var explanation: String?
    private(set) var lastPrayedLines: [Int64: String] = [:]
    private(set) var loadFailed = false
    var pendingDelete: PrayerListItem?
    var errorMessage: String?

    /// The day setting is read at each load, so a list left open follows a change to it.
    init(
        scope: HomeListScope, database: PrayerDatabase, overdueDayThreshold: @escaping @autoclosure () -> Int,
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

    var prayScope: PrayerTimeScope? {
        let listed = PrayerTimeScope.activePrayers(in: (sections ?? []).flatMap(\.items))
        guard scope == .overdue, case .prayers(let ids) = listed else { return listed }
        return .overdue(ids)
    }

    func load() {
        do {
            let listed = try store.prayers(
                segment: scope == .answeredOnThisDay ? .answered : .active, isSessionUnlocked: isSessionUnlocked(),
                includingArchivedCards: false)
            switch scope {
            case .overdue:
                try loadOverdue(from: listed)
            case .answeredOnThisDay:
                let answered = try database.answeredOnThisDay(now: now(), isSessionUnlocked: isSessionUnlocked())
                sections = [HomeListSection(id: 0, title: nil, items: listed.items(withIds: answered.map(\.id)))]
            case .unanswered:
                sections = [HomeListSection(id: 0, title: nil, items: listed)]
            case .activeCards:
                sections = cardSections(listed)
            }
            loadFailed = false
        } catch {
            loadFailed = true
        }
    }

    private func loadOverdue(from listed: [PrayerListItem]) throws {
        let days = max(1, overdueDayThreshold())
        let now = now()
        let overdue = try database.overdueWithLastPrayed(
            now: now, overdueDayThreshold: days, isSessionUnlocked: isSessionUnlocked())
        sections = try collectionSections(listed.items(withIds: overdue.map(\.record.id)))
        lastPrayedLines = Dictionary(
            uniqueKeysWithValues: overdue.map { ($0.record.id, HomeModel.lastPrayedText($0.lastPrayed, now: now)) })
        explanation = String(localized: "You haven't prayed for these in more than \(days) days.")
    }

    /// One section per card, in the order the cards first appear.
    private func cardSections(_ items: [PrayerListItem]) -> [HomeListSection] {
        var order: [Int64] = []
        var grouped: [Int64: [PrayerListItem]] = [:]
        for item in items {
            let cardId = item.record.prayerCardId
            if grouped[cardId] == nil { order.append(cardId) }
            grouped[cardId, default: []].append(item)
        }
        return order.map { id in
            let items = grouped[id] ?? []
            return HomeListSection(id: id, title: items.first?.cardTitle, items: items)
        }
    }

    /// The card sections gathered by collection, in the order the collections first appear.
    private func collectionSections(_ items: [PrayerListItem]) throws -> [HomeListSection] {
        let isUnlocked = isSessionUnlocked()
        let list = try database.cardList(isSessionUnlocked: isUnlocked)
        let named = CollectionProtection.listed(list.sections.compactMap(\.box), isSessionUnlocked: isUnlocked)
        let boxIds = Dictionary(
            uniqueKeysWithValues: list.sections.flatMap { section in
                section.cards.map { ($0.card.id, section.boxId) }
            })
        var order: [Int64] = []
        var grouped: [Int64: [HomeListSection]] = [:]
        for section in cardSections(items) {
            let boxId = boxIds[section.id] ?? 0
            if grouped[boxId] == nil { order.append(boxId) }
            grouped[boxId, default: []].append(section)
        }
        return order.flatMap { boxId in
            var sections = grouped[boxId] ?? []
            sections[0].collection =
                boxId == 0
                ? HomeListCollection(name: String(localized: "Loose Cards"), isLocked: false)
                : named.first { $0.id == boxId }.map { HomeListCollection(name: $0.name, isLocked: $0.isLocked) }
            return sections
        }
    }

    func setAnswered(_ item: PrayerListItem, answered: Bool) {
        perform(announcing: HighPriorityAnnouncement.prayerMarked(answered: answered)) {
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
