import Foundation
import Observation
import PrayerKit

@Observable
final class MergeCardsModel {
    @ObservationIgnored private let mutations: CardMutations
    @ObservationIgnored private let reconcile: () -> Void
    @ObservationIgnored private let announce: @MainActor (String) -> Void

    /// In the order they were selected.
    let cards: [PrayerCardRecord]
    let addedProtection: CardProtectionMode?
    var name: String
    var failure: String?
    @ObservationIgnored private let startingName: String

    init(
        database: PrayerDatabase, preferences: AppPreferences, cards: [PrayerCardRecord],
        reconcile: @escaping () -> Void,
        announce: @escaping @MainActor (String) -> Void = HighPriorityAnnouncement.post
    ) {
        mutations = CardMutations(database: database, preferences: preferences)
        self.reconcile = reconcile
        self.announce = announce
        self.cards = cards
        addedProtection = (try? mutations.mergePlan(cards.map(\.id)))?.addedProtection
        startingName = cards.first?.title ?? ""
        name = startingName
    }

    var isDirty: Bool { name != startingName }

    /// Keeps the order the cards were selected in: those no longer selected drop out, and the new ones join in
    /// the order `selected` lists them.
    static func selectionOrder(_ previous: [Int64], selected: [Int64]) -> [Int64] {
        let kept = previous.filter(Set(selected).contains)
        let known = Set(kept)
        return kept + selected.filter { !known.contains($0) }
    }

    /// The system card is left out, so it is never merged and never names the new card.
    static func cards(_ items: [CardListItem], selectionOrder: [Int64]) -> [PrayerCardRecord] {
        let mergeable = Dictionary(
            items.filter { $0.card.isSystem != true }.map { ($0.card.id, $0.card) },
            uniquingKeysWith: { first, _ in first })
        return selectionOrder.compactMap { mergeable[$0] }
    }

    var canMerge: Bool { !name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }

    /// The new card's id, or nil when nothing was written.
    func merge(now: Date = .now) -> Int64? {
        guard canMerge else { return nil }
        do {
            let id = try mutations.merge(cards.map(\.id), title: name, now: now)
            reconcile()
            announce(String(localized: "Merged \(cards.count) cards into \(name)"))
            return id
        } catch {
            failure = error.localizedDescription
            return nil
        }
    }
}
