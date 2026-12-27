import Foundation
import PrayerKit

struct CardBulkResult: Equatable {
    let succeeded: Set<Int64>
    let errorMessage: String?
}

struct CardBulkActions {
    let database: PrayerDatabase
    let preferences: AppPreferences

    private var mutations: CardMutations { CardMutations(database: database, preferences: preferences) }

    // One check covers the selection, so one card that would be lowered is enough to ask.
    func moveRequiresOwnerVerification(_ ids: Set<Int64>, toBox boxId: Int64) -> Bool {
        ids.contains { (try? mutations.moveLowersProtection(id: $0, toBox: boxId)) ?? false }
    }

    func archiveRequiresOwnerVerification(_ ids: Set<Int64>) -> Bool {
        ids.contains { (try? mutations.archiveLowersProtection(id: $0)) ?? false }
    }

    func move(
        _ ids: Set<Int64>, toBox boxId: Int64, now: Date = .now, ownerVerified: Bool = false, reconcile: () -> Void
    ) -> CardBulkResult {
        rebuildingReminders(
            run(ids) { try mutations.move(id: $0, toBox: boxId, now: now, ownerVerified: ownerVerified) }, reconcile)
    }

    func archive(
        _ ids: Set<Int64>, now: Date = .now, ownerVerified: Bool = false, reconcile: () -> Void
    ) -> CardBulkResult {
        rebuildingReminders(
            run(ids) { try mutations.archive(id: $0, now: now, ownerVerified: ownerVerified) }, reconcile)
    }

    func delete(_ ids: Set<Int64>) -> CardBulkResult {
        run(ids) { try mutations.delete(id: $0) }
    }

    private func rebuildingReminders(_ result: CardBulkResult, _ reconcile: () -> Void) -> CardBulkResult {
        if !result.succeeded.isEmpty { reconcile() }
        return result
    }

    private func run(_ ids: Set<Int64>, _ work: (Int64) throws -> Void) -> CardBulkResult {
        var succeeded: Set<Int64> = []
        for id in ids.sorted() {
            do {
                try work(id)
                succeeded.insert(id)
            } catch {
                return CardBulkResult(succeeded: succeeded, errorMessage: error.localizedDescription)
            }
        }
        return CardBulkResult(succeeded: succeeded, errorMessage: nil)
    }
}
