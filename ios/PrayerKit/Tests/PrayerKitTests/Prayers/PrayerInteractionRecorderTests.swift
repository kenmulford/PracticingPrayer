import Foundation
import GRDB
import Testing
@testable import PrayerKit

private func withDatabase(_ body: (PrayerDatabase) throws -> Void) throws {
    var root = URL(fileURLWithPath: #filePath)
    for _ in 0..<6 { root.deleteLastPathComponent() }
    let path = FileManager.default.temporaryDirectory
        .appendingPathComponent("pk_recorder_\(UUID().uuidString).db").path
    try FileManager.default.copyItem(atPath: root.appendingPathComponent("contracts/db/long-upgraded.db").path, toPath: path)
    defer {
        for suffix in ["", "-journal", "-wal", "-shm"] {
            try? FileManager.default.removeItem(atPath: path + suffix)
        }
    }
    let database = try PrayerDatabase(path: path)
    defer { try? database.close() }
    try body(database)
}

private let now = Date(timeIntervalSince1970: 1_800_000_000)

/// Three new prayers: the first two carry Recently Notified and another tag, the third only the other tag.
private func addFace(to database: PrayerDatabase) throws -> (prayers: [Int64], recent: Int64, other: Int64) {
    let tags = TagStore(database: database)
    try tags.seedSystemTags(now: now)
    let recent = try #require(try tags.recentlyNotifiedTagId())
    let other = try tags.createTag(name: "Recorder Fixture", color: "#123456", now: now).id
    let store = PrayerStore(database: database)
    let prayers = try [[recent, other], [recent, other], [other]].map {
        try store.create(PrayerDraft(prayerCardId: 2, title: "Face", tagIds: $0), now: now)
    }
    return (prayers, recent, other)
}

private func taggedPrayers(_ tag: Int64, in database: PrayerDatabase) throws -> Set<Int64> {
    try database.dbQueue.read {
        try Set(Int64.fetchAll(
            $0, sql: "SELECT PrayerRequestId FROM PrayerCardTag WHERE PrayerTagId = ?", arguments: [tag]))
    }
}

@Suite struct PrayerInteractionRecorderTests {
    @Test func `A face records each prayer once and clears only its Recently Notified tags`() throws {
        try withDatabase { database in
            let face = try addFace(to: database)
            try PrayerInteractionRecorder(database: database).recordPrayed(prayerIds: face.prayers, now: now)
            let counts = try face.prayers.map { try database.interactionCount(prayerId: $0) }
            #expect(counts == [1, 1, 1])
            try #expect(taggedPrayers(face.recent, in: database).isDisjoint(with: face.prayers))
            try #expect(taggedPrayers(face.other, in: database).isSuperset(of: face.prayers))
        }
    }

    @Test func `A write that fails part way through a face leaves no prayed entry and every tag`() throws {
        try withDatabase { database in
            let face = try addFace(to: database)
            try database.dbQueue.write {
                try $0.execute(sql: """
                    CREATE TEMP TRIGGER force_fail BEFORE INSERT ON PrayerInteraction \
                    WHEN NEW.PrayerId = \(face.prayers[1]) BEGIN SELECT RAISE(ABORT, 'forced'); END
                    """)
            }
            #expect(throws: (any Error).self) {
                try PrayerInteractionRecorder(database: database).recordPrayed(prayerIds: face.prayers, now: now)
            }
            let counts = try face.prayers.map { try database.interactionCount(prayerId: $0) }
            #expect(counts == [0, 0, 0])
            try #expect(taggedPrayers(face.recent, in: database).isSuperset(of: face.prayers.prefix(2)))
        }
    }
}
