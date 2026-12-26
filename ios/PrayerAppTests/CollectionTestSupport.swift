import Foundation
import PrayerKit

func makeCollection(
    _ name: String, _ mode: CardProtectionMode, in database: PrayerDatabase
) throws -> Int64 {
    let store = CollectionStore(database: database)
    let box = try store.create(name: name, now: .now)
    if mode != .unprotected {
        try store.setProtection(id: box.id, protectAllCards: true, mode: mode, now: .now, ownerVerified: true)
    }
    return box.id
}
