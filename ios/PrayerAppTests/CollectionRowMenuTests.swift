import PrayerKit
import Testing
@testable import PrayerApp

private func box(isSystem: Bool) -> CardBoxRecord {
    CardBoxRecord(
        id: 1, name: "Box", isSystem: isSystem, systemKey: nil, sortOrder: 0,
        protectAllCards: false, cardProtectionMode: .unprotected,
        createdAtTicks: 0, updatedAtTicks: 0)
}

struct CollectionRowMenuTests {
    @Test func `An own collection with something to pray for gets every item in order`() {
        #expect(CollectionRowMenu.actions(for: box(isSystem: false), canPray: true) == [.pray, .edit, .delete])
    }

    @Test func `Prayer Time is left out when there is nothing to pray for`() {
        #expect(CollectionRowMenu.actions(for: box(isSystem: false), canPray: false) == [.edit, .delete])
    }

    @Test(arguments: [false, true])
    func `Loose Cards and system collections get no menu`(canPray: Bool) {
        #expect(CollectionRowMenu.actions(for: nil, canPray: canPray).isEmpty)
        #expect(CollectionRowMenu.actions(for: box(isSystem: true), canPray: canPray).isEmpty)
    }
}
