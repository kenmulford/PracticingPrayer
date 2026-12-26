import Foundation
import GRDB
import Testing

@testable import PrayerKit

private func repoRoot() -> URL {
    var url = URL(fileURLWithPath: #filePath)
    for _ in 0..<5 { url.deleteLastPathComponent() }
    return url
}

private let sevenTables = ["PrayerCard", "PrayerRequest", "PrayerTag", "PrayerCardTag", "PrayerInteraction", "UserColor", "CardBox"]

private let legacySchema = [
    #"CREATE TABLE "PrayerCard" ("Id" integer primary key autoincrement not null, "Title" varchar(100), "CanNotify" integer, "PrayerFrequency" integer, "IsAnswered" integer, "CreatedAt" bigint, "UpdatedAt" bigint)"#,
    #"CREATE TABLE "PrayerRequest" ("Id" integer primary key autoincrement not null, "PrayerCardId" integer, "Title" varchar(100), "Details" varchar(1000), "CanNotify" integer, "PrayerFrequency" integer, "IsAnswered" integer, "CreatedAt" bigint, "UpdatedAt" bigint)"#,
    #"CREATE TABLE "PrayerTag" ("Id" integer primary key autoincrement not null, "Name" varchar(100), "Color" varchar(9), "CreatedAt" bigint, "UpdatedAt" bigint)"#,
    #"CREATE TABLE "PrayerCardTag" ("Id" integer primary key autoincrement not null, "PrayerCardId" integer, "PrayerTagId" integer, "CreatedAt" bigint)"#,
    #"CREATE TABLE "PrayerInteraction" ("Id" integer primary key autoincrement not null, "PrayerId" integer, "InteractionType" varchar(50), "InteractionAt" bigint, "CreatedAt" bigint, "UpdatedAt" bigint)"#,
    #"CREATE TABLE "UserColor" ("Id" integer primary key autoincrement not null, "HexValue" varchar, "CreatedAt" bigint)"#,
    #"CREATE TABLE "CardBox" ("Id" integer primary key autoincrement not null, "Name" varchar(50), "IsSystem" integer, "SystemKey" varchar(20), "SortOrder" integer, "CreatedAt" bigint, "UpdatedAt" bigint)"#,
]

private func le16(_ data: Data, _ at: Int) -> Int { Int(data[at]) | Int(data[at + 1]) << 8 }
private func le32(_ data: Data, _ at: Int) -> Int { le16(data, at) | le16(data, at + 2) << 16 }

private func put32(_ data: inout Data, _ at: Int, _ value: Int) {
    for shift in 0..<4 { data[at + shift] = UInt8((value >> (8 * shift)) & 0xFF) }
}

/// Offsets of each central-directory header in an archive written by `BackupArchive.archive`
/// (no extra fields, no comments).
private func centralHeaders(_ data: Data) -> [Int] {
    let end = data.count - 22
    var cursor = le32(data, end + 16)
    var offsets: [Int] = []
    for _ in 0..<le16(data, end + 10) {
        offsets.append(cursor)
        cursor += 46 + le16(data, cursor + 28)
    }
    return offsets
}

private struct ForcedFailure: Error {}

private let copyNames = ["", "-journal", "-wal", "-shm"].map { "prayer_app_restore.db" + $0 }
private let originalTitle = "Original card"
private let keptBackup = Data("kept".utf8)

private func protectedPayload(prayerID: Int64 = 900, title: String = "Protected card") -> ConfidentialExportPayload {
    let ticks: Int64 = 638_000_000_000_000_000
    let card = PrayerCardRecord(
        id: 900, title: title, canNotify: false, prayerFrequency: .daily, isAnswered: false, isFavorite: false,
        isSystem: false, isImported: false, protectionMode: .lockedVisible, boxId: 0, preArchiveBoxId: nil,
        systemKey: nil, createdAtTicks: ticks, updatedAtTicks: ticks)
    let prayer = PrayerRequestRecord(
        id: prayerID, prayerCardId: 900, title: "Protected prayer", details: nil, canNotify: false,
        prayerFrequency: .daily, isAnswered: false, answeredAtTicks: nil, notifyHour: 9, notifyMinute: 0,
        notifyDayOfWeek: -1, notifyDayOfMonth: -1, notifyDateTicks: nil, isImported: false,
        createdAtTicks: ticks, updatedAtTicks: ticks)
    return ConfidentialExportPayload(cards: [card], prayers: [prayer], interactions: [], tagJunctions: [])
}

/// Stops the database from growing, so the next write that needs a new page fails with `SQLITE_FULL`.
private func capPages(_ database: PrayerDatabase) throws {
    try database.dbQueue.writeWithoutTransaction { db in
        let pages = try Int.fetchOne(db, sql: "PRAGMA page_count") ?? 0
        try db.execute(sql: "PRAGMA max_page_count = \(pages)")
    }
}

@Suite struct BackupArchiveTests {
    private func workDirectory() throws -> URL {
        let url = FileManager.default.temporaryDirectory
            .appendingPathComponent("pk_backup_\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        return url
    }

    private func fixtureCopy(_ file: String, into directory: URL) throws -> URL {
        let destination = directory.appendingPathComponent("live-\(UUID().uuidString).db")
        try FileManager.default.copyItem(
            at: repoRoot().appendingPathComponent("contracts/db/\(file)"), to: destination)
        return destination
    }

    private func snapshot(_ database: PrayerDatabase) throws -> [String: [Row]] {
        try database.dbQueue.read { db in
            var result = [String: [Row]]()
            for name in sevenTables {
                result[name] = try Row.fetchAll(db, sql: #"SELECT * FROM "\#(name)" ORDER BY Id"#)
            }
            return result
        }
    }

    private func snapshot(of url: URL) throws -> [String: [Row]] {
        let database = try PrayerDatabase(path: url.path)
        defer { try? database.close() }
        return try snapshot(database)
    }

    /// A restored database holds the rows as the prepare step upgraded them.
    private func upgradeAsPrepareDoes(_ url: URL) throws {
        let database = try PrayerDatabase(path: url.path)
        defer { try? database.close() }
        try BackupArchive.prepareUpkeep(database)
    }

    private func legacyDatabase(in directory: URL) throws -> URL {
        let url = directory.appendingPathComponent("legacy.db")
        let queue = try DatabaseQueue(path: url.path)
        try queue.write { db in
            for sql in legacySchema { try db.execute(sql: sql) }
        }
        try queue.close()
        return url
    }

    @Test func exportWritesDatabaseOnlyArchive() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let source = try fixtureCopy("long-upgraded.db", into: directory)
        let exports = directory.appendingPathComponent("exports", isDirectory: true)
        try FileManager.default.createDirectory(at: exports, withIntermediateDirectories: true)

        let utc = TimeZone(identifier: "UTC")!
        let date = Date(timeIntervalSince1970: 1_793_188_800)
        #expect(BackupArchive.fileName(for: date, timeZone: utc) == "practicing_prayer_2026-10-28.pcrd")

        let url = try BackupArchive.export(databaseURL: source, confidential: nil, to: exports, now: date)
        #expect(url.deletingLastPathComponent().standardizedFileURL == exports.standardizedFileURL)
        #expect(url.pathExtension == "pcrd")
        let entries = try BackupArchive.entries(of: Data(contentsOf: url))
        #expect(Set(entries.keys) == ["prayer_app.db"])
        #expect(entries["prayer_app.db"] == (try Data(contentsOf: source)))
    }

    @Test func exportIncludesConfidentialEntry() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let source = try fixtureCopy("long-upgraded.db", into: directory)
        let payload = Data((0..<300).map { UInt8($0 % 251) })
        let url = try BackupArchive.export(databaseURL: source, confidential: payload, to: directory)
        let entries = try BackupArchive.entries(of: Data(contentsOf: url))
        #expect(entries["confidential.enc"] == payload)
        #expect(entries["prayer_app.db"] != nil)
    }

    @Test func exportRemovesStalePcrdFiles() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let source = try fixtureCopy("long-upgraded.db", into: directory)
        let exports = directory.appendingPathComponent("exports", isDirectory: true)
        try FileManager.default.createDirectory(at: exports, withIntermediateDirectories: true)
        try Data([1]).write(to: exports.appendingPathComponent("old.pcrd"))
        try Data([2]).write(to: exports.appendingPathComponent("keep.txt"))

        _ = try BackupArchive.export(databaseURL: source, confidential: nil, to: exports)

        #expect(!FileManager.default.fileExists(atPath: exports.appendingPathComponent("old.pcrd").path))
        #expect(FileManager.default.fileExists(atPath: exports.appendingPathComponent("keep.txt").path))
    }

    @Test func restoresMauiMadeFixture() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let live = try fixtureCopy("fresh-install.db", into: directory)
        let archive = repoRoot().appendingPathComponent("contracts/backup/maui-made.pcrd")

        let result = try BackupArchive.restore(archiveURL: archive, databaseURL: live, upkeep: { _ in })

        #expect(result.confidentialPayload == nil)
        let restored = try snapshot(of: live)
        let source = try fixtureCopy("long-upgraded.db", into: directory)
        try upgradeAsPrepareDoes(source)
        #expect(try restored == snapshot(of: source))
        #expect(!FileManager.default.fileExists(atPath: directory.appendingPathComponent("prayer_app_backup.tmp").path))
    }

    @Test func inspectRejectsNonZip() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let url = directory.appendingPathComponent("not-a-backup.pcrd")
        try Data("not a backup".utf8).write(to: url)
        #expect(throws: BackupArchiveError.invalidBackup) { try BackupArchive.inspect(archiveURL: url) }
    }

    @Test func inspectRejectsZipWithoutDatabaseEntry() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let url = directory.appendingPathComponent("no-db.pcrd")
        try BackupArchive.archive(entries: [("confidential.enc", Data("sealed".utf8))]).write(to: url)
        #expect(throws: BackupArchiveError.invalidBackup) { try BackupArchive.inspect(archiveURL: url) }
    }

    @Test func inspectReturnsConfidentialPayload() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let source = try fixtureCopy("long-upgraded.db", into: directory)
        let payload = Data("sealed-bytes".utf8)
        let url = try BackupArchive.export(databaseURL: source, confidential: payload, to: directory)
        #expect(try BackupArchive.inspect(archiveURL: url).confidentialPayload == payload)
    }

    @Test func restoreReturnsConfidentialPayload() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let source = try fixtureCopy("long-upgraded.db", into: directory)
        let payload = Data("sealed-bytes".utf8)
        let url = try BackupArchive.export(databaseURL: source, confidential: payload, to: directory)
        let live = try fixtureCopy("fresh-install.db", into: directory)

        let result = try BackupArchive.restore(archiveURL: url, databaseURL: live, upkeep: { _ in })

        #expect(result.confidentialPayload == payload)
    }

    @Test func rejectsNonZip() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let live = try fixtureCopy("fresh-install.db", into: directory)
        let before = try Data(contentsOf: live)
        let bogus = directory.appendingPathComponent("bogus.pcrd")
        try Data("not a zip at all, just text".utf8).write(to: bogus)

        #expect(throws: BackupArchiveError.invalidBackup) {
            try BackupArchive.restore(archiveURL: bogus, databaseURL: live, upkeep: { _ in })
        }
        #expect(try Data(contentsOf: live) == before)
        #expect(!FileManager.default.fileExists(atPath: directory.appendingPathComponent("prayer_app_backup.tmp").path))
        #expect(!FileManager.default.fileExists(atPath: directory.appendingPathComponent("prayer_app_restore.db").path))
    }

    @Test func rejectsZipWithoutDatabaseEntry() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let live = try fixtureCopy("fresh-install.db", into: directory)
        let before = try Data(contentsOf: live)
        let archive = directory.appendingPathComponent("no-db.pcrd")
        try BackupArchive.archive(entries: [("confidential.enc", Data([1, 2, 3]))]).write(to: archive)

        #expect(throws: BackupArchiveError.invalidBackup) {
            try BackupArchive.restore(archiveURL: archive, databaseURL: live, upkeep: { _ in })
        }
        #expect(try Data(contentsOf: live) == before)
        #expect(!FileManager.default.fileExists(atPath: directory.appendingPathComponent("prayer_app_backup.tmp").path))
    }

    @Test func rejectsEntryAboveLimit() throws {
        let data = try BackupArchive.archive(entries: [("prayer_app.db", Data(repeating: 7, count: 64))])
        #expect(throws: BackupArchiveError.invalidBackup) {
            try BackupArchive.entries(of: data, maxEntryBytes: 10)
        }
        #expect(try BackupArchive.entries(of: data)["prayer_app.db"] == Data(repeating: 7, count: 64))
    }

    @Test func entriesIgnoresUnexpectedNames() throws {
        let data = try BackupArchive.archive(entries: [
            ("junk.bin", Data(repeating: 1, count: 100)), ("prayer_app.db", Data(repeating: 2, count: 64)),
            ("confidential.enc", Data(repeating: 3, count: 32)), ("zzz.txt", Data(repeating: 4, count: 10)),
        ])
        let entries = try BackupArchive.entries(of: data)
        #expect(Set(entries.keys) == ["prayer_app.db", "confidential.enc"])
        #expect(entries["prayer_app.db"] == Data(repeating: 2, count: 64))
    }

    @Test func restoreIgnoresUnexpectedEntry() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let source = try fixtureCopy("long-upgraded.db", into: directory)
        let archive = directory.appendingPathComponent("extra.pcrd")
        try BackupArchive.archive(entries: [
            ("readme.txt", Data("hello".utf8)), ("prayer_app.db", try Data(contentsOf: source)),
        ]).write(to: archive)
        let live = try fixtureCopy("fresh-install.db", into: directory)

        let result = try BackupArchive.restore(archiveURL: archive, databaseURL: live, upkeep: { _ in })

        #expect(result.confidentialPayload == nil)
        try upgradeAsPrepareDoes(source)
        #expect(try snapshot(of: live) == snapshot(of: source))
    }

    @Test func rejectsMoreThanSixteenEntries() throws {
        let many = (0..<17).map { ("extra\($0).txt", Data([UInt8($0)])) }
        #expect(throws: BackupArchiveError.invalidBackup) {
            try BackupArchive.entries(of: try BackupArchive.archive(entries: [("prayer_app.db", Data([9]))] + many))
        }
        let sixteen = (0..<15).map { ("extra\($0).txt", Data([UInt8($0)])) }
        let ok = try BackupArchive.archive(entries: [("prayer_app.db", Data([9]))] + sixteen)
        #expect(try BackupArchive.entries(of: ok).keys.contains("prayer_app.db"))
    }

    @Test func rejectsLocalNameThatDiffersFromCentralName() throws {
        var data = try BackupArchive.archive(entries: [("prayer_app.db", Data(repeating: 5, count: 64))])
        data[30] = UInt8(ascii: "q")
        #expect(throws: BackupArchiveError.invalidBackup) { try BackupArchive.entries(of: data) }
    }

    @Test func rejectsEntryRangesThatOverlap() throws {
        var data = try BackupArchive.archive(entries: [
            ("prayer_app.db", Data((0..<400).map { UInt8($0 % 251) })), ("confidential.enc", Data(repeating: 1, count: 200)),
        ])
        let first = centralHeaders(data)[0]
        put32(&data, first + 20, le32(data, first + 20) + 40)
        #expect(throws: BackupArchiveError.invalidBackup) { try BackupArchive.entries(of: data) }
    }

    @Test func rejectsEntryRangeThatReachesCentralDirectory() throws {
        var data = try BackupArchive.archive(entries: [("prayer_app.db", Data((0..<400).map { UInt8($0 % 251) }))])
        let only = centralHeaders(data)[0]
        put32(&data, only + 20, le32(data, only + 20) + 10)
        #expect(throws: BackupArchiveError.invalidBackup) { try BackupArchive.entries(of: data) }
    }

    @Test func keepsRunningTotalOfInflatedBytes() throws {
        let data = try BackupArchive.archive(entries: [
            ("prayer_app.db", Data(repeating: 1, count: 600)), ("confidential.enc", Data(repeating: 2, count: 600)),
        ])
        #expect(throws: BackupArchiveError.invalidBackup) { try BackupArchive.entries(of: data, maxEntryBytes: 1000) }
        #expect(try BackupArchive.entries(of: data, maxEntryBytes: 1200).count == 2)
    }

    @Test func bombEntryUnderDeclaredCapIsRejected() throws {
        var data = try BackupArchive.archive(entries: [("prayer_app.db", Data(repeating: 0, count: 8 * 1_048_576))])
        #expect(data.count < 100_000)
        let only = centralHeaders(data)[0]
        put32(&data, only + 24, 1000)
        #expect(throws: BackupArchiveError.invalidBackup) { try BackupArchive.entries(of: data, maxEntryBytes: 1_048_576) }
    }

    @Test func failureAfterSwapRestoresOriginal() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let live = try fixtureCopy("fresh-install.db", into: directory)
        let before = try Data(contentsOf: live)
        let archive = repoRoot().appendingPathComponent("contracts/backup/maui-made.pcrd")
        let preCounts: RowCounts = try {
            let database = try PrayerDatabase(path: live.path)
            defer { try? database.close() }
            return try database.rowCounts()
        }()

        #expect(throws: ForcedFailure.self) {
            try BackupArchive.restore(archiveURL: archive, databaseURL: live, upkeep: { _ in throw ForcedFailure() })
        }

        let database = try PrayerDatabase(path: live.path)
        defer { try? database.close() }
        #expect(try database.rowCounts() == preCounts)
        #expect(try Data(contentsOf: live) == before)
        #expect(!FileManager.default.fileExists(atPath: directory.appendingPathComponent("prayer_app_backup.tmp").path))
    }

    @Test func `Restore keeps a leftover backup under a kept name`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let current = try currentDatabase(in: directory)
        let archive = repoRoot().appendingPathComponent("contracts/backup/maui-made.pcrd")

        _ = try BackupArchive.restore(archiveURL: archive, databaseURL: current)

        let kept = try keptNames(in: directory)
        #expect(kept.count == 1)
        #expect(try Data(contentsOf: directory.appendingPathComponent(try #require(kept.first))) == keptBackup)
        #expect(!exists("prayer_app_backup.tmp", in: directory))
    }

    @Test func `A restore that cannot put back keeps the old file and creates no database`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let current = try currentDatabase(in: directory, leftover: false)
        let before = try Data(contentsOf: current)
        let old = directory.appendingPathComponent("prayer_app_backup.tmp")
        let archive = repoRoot().appendingPathComponent("contracts/backup/maui-made.pcrd")
        defer { try? setImmutable(false, old) }

        #expect(throws: BackupArchiveError.putBackFailed) {
            try BackupArchive.restore(
                archiveURL: archive, databaseURL: current,
                upkeep: { _ in
                    try setImmutable(true, old)
                    throw ForcedFailure()
                })
        }

        try setImmutable(false, old)
        #expect(!exists("prayer_app.db", in: directory))
        #expect(try Data(contentsOf: old) == before)
        #expect(try cardTitles(of: old) == [originalTitle])
    }

    // MARK: swap

    @Test func `Swap-in keeps the old file until finish`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let current = try currentDatabase(in: directory, leftover: false)
        let before = try Data(contentsOf: current)
        let prepared = try preparedCopy(in: directory)
        let restored = try Data(contentsOf: prepared)
        let old = directory.appendingPathComponent("prayer_app_backup.tmp")

        let swap = try BackupArchive.swapIn(preparedURL: prepared, databaseURL: current)

        #expect(try Data(contentsOf: current) == restored)
        #expect(try Data(contentsOf: old) == before)
        #expect(!exists("prayer_app_restore.db", in: directory))

        BackupArchive.finish(swap)

        #expect(try fileNames(in: directory) == ["prayer_app.db"])
        #expect(try Data(contentsOf: current) == restored)
    }

    @Test func `A live write-ahead log is folded into the old file and left beside neither database`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        // A copy taken while the writer is open holds its commit only in the -wal, as a killed app leaves it.
        let elsewhere = directory.appendingPathComponent("elsewhere", isDirectory: true)
        try FileManager.default.createDirectory(at: elsewhere, withIntermediateDirectories: true)
        let source = try currentDatabase(in: elsewhere, leftover: false)
        let current = directory.appendingPathComponent("prayer_app.db")
        let writer = try DatabaseQueue(path: source.path)
        try writer.writeWithoutTransaction { db in
            try db.execute(sql: "PRAGMA journal_mode = WAL")
            try db.execute(sql: "PRAGMA wal_autocheckpoint = 0")
            try db.execute(sql: "UPDATE PrayerCard SET Title = 'Only in the log'")
        }
        for suffix in ["", "-wal"] {
            try FileManager.default.copyItem(atPath: source.path + suffix, toPath: current.path + suffix)
        }
        try writer.close()
        let prepared = try preparedCopy(in: directory)
        let restored = try Data(contentsOf: prepared)

        let swap = try BackupArchive.swapIn(preparedURL: prepared, databaseURL: current)

        #expect(try fileNames(in: directory) == ["elsewhere", "prayer_app.db", "prayer_app_backup.tmp"])
        #expect(try Data(contentsOf: current) == restored)

        try BackupArchive.putBack(swap)

        #expect(try fileNames(in: directory) == ["elsewhere", "prayer_app.db"])
        #expect(try cardTitles(of: current) == ["Only in the log"])
    }

    @Test func `Put-back returns the original cards`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let current = try currentDatabase(in: directory, leftover: false)
        let before = try Data(contentsOf: current)
        let swap = try BackupArchive.swapIn(preparedURL: preparedCopy(in: directory), databaseURL: current)
        // A journal the restored database left behind would be replayed into the old one.
        try Data("stale".utf8).write(to: directory.appendingPathComponent("prayer_app.db-journal"))

        try BackupArchive.putBack(swap)

        #expect(try fileNames(in: directory) == ["prayer_app.db"])
        #expect(try Data(contentsOf: current) == before)
        #expect(try cardTitles(of: current) == [originalTitle])
    }

    @Test(arguments: [true, false])
    func `A swap with no live database makes no old file`(finishes: Bool) throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let current = directory.appendingPathComponent("prayer_app.db")
        let prepared = try preparedCopy(in: directory)

        let swap = try BackupArchive.swapIn(preparedURL: prepared, databaseURL: current)

        #expect(try fileNames(in: directory) == ["prayer_app.db"])
        if finishes {
            BackupArchive.finish(swap)
            #expect(try fileNames(in: directory) == ["prayer_app.db"])
        } else {
            try BackupArchive.putBack(swap)
            #expect(try fileNames(in: directory).isEmpty)
        }
    }

    @Test func `Swap-in renames a leftover and no step touches it`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let current = try currentDatabase(in: directory)
        let earlier = directory.appendingPathComponent("prayer_app_kept_earlier.db")
        try Data("earlier".utf8).write(to: earlier)

        let first = try BackupArchive.swapIn(preparedURL: preparedCopy(in: directory), databaseURL: current)
        let kept = try #require(keptNames(in: directory).first { $0 != earlier.lastPathComponent })
        BackupArchive.finish(first)
        let second = try BackupArchive.swapIn(preparedURL: preparedCopy(in: directory), databaseURL: current)
        try BackupArchive.putBack(second)

        #expect(try fileNames(in: directory) == ["prayer_app.db", kept, earlier.lastPathComponent])
        #expect(try Data(contentsOf: directory.appendingPathComponent(kept)) == keptBackup)
        #expect(try Data(contentsOf: earlier) == Data("earlier".utf8))
    }

    @Test func `Kept names never repeat`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let leftover = directory.appendingPathComponent("prayer_app_backup.tmp")

        let kept = try ["first", "second"].map { contents in
            try Data(contents.utf8).write(to: leftover)
            return try BackupArchive.moveToKeptName(leftover)
        }

        #expect(kept[0] != kept[1])
        #expect(try kept.map { try Data(contentsOf: $0) } == [Data("first".utf8), Data("second".utf8)])
        #expect(try fileNames(in: directory) == Set(kept.map(\.lastPathComponent)))
    }

    @Test func `Swap-in throws when the leftover cannot be renamed`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let current = try currentDatabase(in: directory)
        let before = try Data(contentsOf: current)
        let prepared = try preparedCopy(in: directory)
        let leftover = directory.appendingPathComponent("prayer_app_backup.tmp")
        try setImmutable(true, leftover)
        defer { try? setImmutable(false, leftover) }

        #expect(throws: (any Error).self) {
            try BackupArchive.swapIn(preparedURL: prepared, databaseURL: current)
        }

        #expect(try fileNames(in: directory) == ["prayer_app.db", "prayer_app_backup.tmp"])
        try expectUntouched(current, before)
    }

    @Test func `Swap-in puts the old file back when the copy cannot be moved`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let current = try currentDatabase(in: directory, leftover: false)
        let before = try Data(contentsOf: current)
        let missing = directory.appendingPathComponent("prayer_app_restore.db")

        #expect(throws: CocoaError.self) {
            try BackupArchive.swapIn(preparedURL: missing, databaseURL: current)
        }

        #expect(try fileNames(in: directory) == ["prayer_app.db"])
        #expect(try Data(contentsOf: current) == before)
        #expect(try cardTitles(of: current) == [originalTitle])
    }

    @Test func `A put-back that cannot move the old file keeps it`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let current = try currentDatabase(in: directory, leftover: false)
        let before = try Data(contentsOf: current)
        let swap = try BackupArchive.swapIn(preparedURL: preparedCopy(in: directory), databaseURL: current)
        let old = directory.appendingPathComponent("prayer_app_backup.tmp")
        try setImmutable(true, old)
        defer { try? setImmutable(false, old) }

        #expect(throws: BackupArchiveError.putBackFailed) { try BackupArchive.putBack(swap) }

        #expect(try fileNames(in: directory) == ["prayer_app_backup.tmp"])
        #expect(try Data(contentsOf: old) == before)
    }

    @Test func `Put-back leaves the restored database when the old file is missing`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let current = try currentDatabase(in: directory, leftover: false)
        let prepared = try preparedCopy(in: directory)
        let restored = try Data(contentsOf: prepared)
        let swap = try BackupArchive.swapIn(preparedURL: prepared, databaseURL: current)
        try FileManager.default.removeItem(at: directory.appendingPathComponent("prayer_app_backup.tmp"))

        #expect(throws: BackupArchiveError.putBackFailed) { try BackupArchive.putBack(swap) }

        #expect(try Data(contentsOf: current) == restored)
    }

    @Test(arguments: [
        (
            """
            DELETE FROM PrayerTag WHERE LOWER(Name) = 'recently notified';
            ALTER TABLE PrayerTag DROP COLUMN UpdatedAt
            """,
            "PrayerTag"
        ),
        ("DELETE FROM UserColor; ALTER TABLE UserColor DROP COLUMN CreatedAt", "UserColor"),
    ])
    func `Put-back after an open step fails returns the original cards`(damage: String, table: String) throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let current = try currentDatabase(in: directory, leftover: false)
        let originals = try cardsAndPrayers(of: current)
        let swap = try BackupArchive.swapIn(
            preparedURL: preparedCopy(in: directory, damage), databaseURL: current)

        let restored = try PrayerDatabase(path: current.path)
        try SchemaUpkeep.run(on: restored)
        let failure = #expect(throws: DatabaseError.self) {
            if table == "PrayerTag" {
                try TagStore(database: restored).seedSystemTags(now: Date())
            } else {
                try UserColorStore(database: restored).seedDefaults(now: Date())
            }
        }
        try restored.close()
        try BackupArchive.putBack(swap)

        #expect(failure?.message?.contains(table) == true)
        #expect(try cardsAndPrayers(of: current) == originals)
        #expect(try cardTitles(of: current) == [originalTitle])
    }

    @Test func restoredOlderSchemaGainsColumns() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let legacy = try legacyDatabase(in: directory)
        let url = try BackupArchive.export(databaseURL: legacy, confidential: nil, to: directory)
        let live = try fixtureCopy("fresh-install.db", into: directory)

        _ = try BackupArchive.restore(archiveURL: url, databaseURL: live)

        let database = try PrayerDatabase(path: live.path)
        defer { try? database.close() }
        try database.dbQueue.read { db in
            let columns = try Row.fetchAll(db, sql: #"PRAGMA table_info("PrayerRequest")"#).map { $0["name"] as String }
            #expect(columns.contains("NotifyDate"))
        }
    }

    // MARK: prepare

    private func execute(_ sql: String, on url: URL) throws {
        let queue = try DatabaseQueue(path: url.path)
        try queue.writeWithoutTransaction { try $0.execute(sql: sql) }
        try queue.close()
    }

    private func currentDatabase(in directory: URL, leftover: Bool = true) throws -> URL {
        let url = directory.appendingPathComponent("prayer_app.db")
        try FileManager.default.copyItem(
            at: repoRoot().appendingPathComponent("contracts/db/fresh-install.db"), to: url)
        try execute("UPDATE PrayerCard SET Title = '\(originalTitle)'", on: url)
        if leftover { try keptBackup.write(to: directory.appendingPathComponent("prayer_app_backup.tmp")) }
        return url
    }

    /// A closed copy where the prepare step leaves it, changed by `sql`.
    private func preparedCopy(in directory: URL, _ sql: String = "SELECT 1") throws -> URL {
        let url = directory.appendingPathComponent("prayer_app_restore.db")
        try FileManager.default.copyItem(
            at: repoRoot().appendingPathComponent("contracts/db/long-upgraded.db"), to: url)
        try execute(sql, on: url)
        return url
    }

    private func cardTitles(of url: URL) throws -> [String] {
        try cardsAndPrayers(of: url)[0].map { $0["Title"] as String }
    }

    private func source(_ sql: String, in directory: URL) throws -> URL {
        let url = try fixtureCopy("long-upgraded.db", into: directory)
        try execute(sql, on: url)
        return url
    }

    private func backup(of database: Data, in directory: URL) throws -> URL {
        let url = directory.appendingPathComponent("\(UUID().uuidString).pcrd")
        try BackupArchive.archive(entries: [("prayer_app.db", database)]).write(to: url)
        return url
    }

    private func backup(of database: URL, in directory: URL) throws -> URL {
        try backup(of: Data(contentsOf: database), in: directory)
    }

    private func cardsAndPrayers(of url: URL) throws -> [[Row]] {
        let database = try PrayerDatabase(path: url.path)
        defer { try? database.close() }
        return try database.dbQueue.read { db in
            try ["PrayerCard", "PrayerRequest"].map {
                try Row.fetchAll(db, sql: "SELECT Id, Title FROM \($0) ORDER BY Id")
            }
        }
    }

    private func copyFiles(in directory: URL) -> [String] {
        copyNames.filter { exists($0, in: directory) }
    }

    private func exists(_ name: String, in directory: URL) -> Bool {
        FileManager.default.fileExists(atPath: directory.appendingPathComponent(name).path)
    }

    private func expectUntouched(_ current: URL, _ before: Data) throws {
        #expect(try Data(contentsOf: current) == before)
        #expect(try cardsAndPrayers(of: current)[0].map { $0["Title"] as String } == [originalTitle])
        let kept = current.deletingLastPathComponent().appendingPathComponent("prayer_app_backup.tmp")
        #expect(try Data(contentsOf: kept) == keptBackup)
    }

    private func expectFailure(
        _ error: BackupArchiveError, current: URL, _ prepare: () throws -> BackupPrepareResult
    ) throws {
        let before = try Data(contentsOf: current)
        #expect(throws: error) { try prepare() }
        #expect(copyFiles(in: current.deletingLastPathComponent()).isEmpty)
        try expectUntouched(current, before)
    }

    @Test(arguments: ["maui-made.pcrd", "native-made.pcrd", "long-upgraded.db"])
    func `Prepares a contract backup`(_ file: String) throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let current = try currentDatabase(in: directory)
        let before = try Data(contentsOf: current)
        let archive =
            file.hasSuffix(".db")
            ? try backup(of: repoRoot().appendingPathComponent("contracts/db/\(file)"), in: directory)
            : repoRoot().appendingPathComponent("contracts/backup/\(file)")
        let source = directory.appendingPathComponent("source.db")
        try #require(try BackupArchive.entries(of: Data(contentsOf: archive))["prayer_app.db"]).write(to: source)

        let result = try BackupArchive.prepare(archiveURL: archive, databaseURL: current, availableBytes: .max)

        #expect(result.copyURL.path == directory.appendingPathComponent("prayer_app_restore.db").path)
        #expect(!result.protectedCardsLeftOut)
        #expect(copyFiles(in: directory) == ["prayer_app_restore.db"])
        #expect(try cardsAndPrayers(of: result.copyURL) == cardsAndPrayers(of: source))
        try expectUntouched(current, before)
    }

    @Test func `Prepares a backup with no cards or prayers`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let current = try currentDatabase(in: directory)
        let before = try Data(contentsOf: current)
        let empty = try source(
            "DELETE FROM PrayerCard; DELETE FROM PrayerRequest; DELETE FROM PrayerCardTag; DELETE FROM PrayerInteraction",
            in: directory)

        let result = try BackupArchive.prepare(
            archiveURL: backup(of: empty, in: directory), databaseURL: current, availableBytes: .max)

        #expect(try cardsAndPrayers(of: result.copyURL) == [[], []])
        try expectUntouched(current, before)
    }

    @Test(arguments: [2, legacySchema.count])
    func `Prepares an older backup`(tableCount: Int) throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let current = try currentDatabase(in: directory)
        let older = directory.appendingPathComponent("older.db")
        let queue = try DatabaseQueue(path: older.path)
        try queue.write { db in
            for sql in legacySchema.prefix(tableCount) { try db.execute(sql: sql) }
            try db.execute(sql: """
                INSERT INTO PrayerCard VALUES (1, 'Old card', 0, 1, 0, 638000000000000000, 638000000000000000);
                INSERT INTO PrayerRequest VALUES (1, 1, 'Old prayer', NULL, 0, 1, 0, 638000000000000000, 638000000000000000)
                """)
        }
        try queue.close()

        let result = try BackupArchive.prepare(
            archiveURL: backup(of: older, in: directory), databaseURL: current, availableBytes: .max)

        #expect(try cardsAndPrayers(of: result.copyURL) == cardsAndPrayers(of: older))
        let copy = try PrayerDatabase(path: result.copyURL.path)
        defer { try? copy.close() }
        let (columns, tables) = try copy.dbQueue.read { db in
            (try db.columns(in: "PrayerRequest").map(\.name), try sevenTables.filter { try db.tableExists($0) })
        }
        #expect(columns.contains("NotifyDate"))
        #expect(tables == sevenTables)
    }

    @Test func `Adds protected cards to the copy`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let current = try currentDatabase(in: directory)
        let before = try Data(contentsOf: current)
        let source = try fixtureCopy("long-upgraded.db", into: directory)
        let payload = protectedPayload()

        let result = try BackupArchive.prepare(
            archiveURL: backup(of: source, in: directory), databaseURL: current, confidential: payload,
            availableBytes: .max)

        #expect(!result.protectedCardsLeftOut)
        let copy = try PrayerDatabase(path: result.copyURL.path)
        defer { try? copy.close() }
        let (card, prayer) = try copy.dbQueue.read { db in
            (try PrayerCardRecord.fetchOne(db, key: 900), try PrayerRequestRecord.fetchOne(db, key: 900))
        }
        #expect(card == payload.cards[0])
        #expect(prayer == payload.prayers[0])
        try expectUntouched(current, before)
    }

    @Test func `Leaves protected cards out when they cannot be added`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let current = try currentDatabase(in: directory)
        let before = try Data(contentsOf: current)
        let source = try fixtureCopy("long-upgraded.db", into: directory)

        // Prayer 1 is already in the backup, so the insert fails after card 900 went in.
        let result = try BackupArchive.prepare(
            archiveURL: backup(of: source, in: directory), databaseURL: current,
            confidential: protectedPayload(prayerID: 1), availableBytes: .max)

        #expect(result.protectedCardsLeftOut)
        #expect(try cardsAndPrayers(of: result.copyURL) == cardsAndPrayers(of: source))
        #expect(copyFiles(in: directory) == ["prayer_app_restore.db"])
        try expectUntouched(current, before)
    }

    @Test(arguments: [
        Data("not a zip at all, just text".utf8),
        try BackupArchive.archive(entries: [("confidential.enc", Data([1, 2, 3]))]),
        try BackupArchive.archive(entries: [("prayer_app.db", Data("not a database".utf8))]),
        try BackupArchive.archive(entries: [("prayer_app.db", Data(repeating: 7, count: 8192))]),
    ])
    func `Refuses an archive that holds no database`(_ contents: Data) throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let current = try currentDatabase(in: directory)
        let archive = directory.appendingPathComponent("bad.pcrd")
        try contents.write(to: archive)

        try expectFailure(.invalidBackup, current: current) {
            try BackupArchive.prepare(archiveURL: archive, databaseURL: current, availableBytes: .max)
        }
    }

    @Test func `Refuses a damaged card page`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let current = try currentDatabase(in: directory)
        let source = try fixtureCopy("long-upgraded.db", into: directory)
        let queue = try DatabaseQueue(path: source.path)
        let (pageSize, rootPage) = try queue.read { db in
            (try #require(try Int.fetchOne(db, sql: "PRAGMA page_size")),
             try #require(try Int.fetchOne(db, sql: "SELECT rootpage FROM sqlite_master WHERE name = 'PrayerCard'")))
        }
        try queue.close()
        var bytes = try Data(contentsOf: source)
        bytes.replaceSubrange(
            (rootPage - 1) * pageSize..<rootPage * pageSize, with: Data(repeating: 0xAB, count: pageSize))
        let archive = try backup(of: bytes, in: directory)

        try expectFailure(.invalidBackup, current: current) {
            try BackupArchive.prepare(archiveURL: archive, databaseURL: current, availableBytes: .max)
        }
    }

    @Test func `Refuses a zero-byte database`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let current = try currentDatabase(in: directory)
        let archive = try backup(of: Data(), in: directory)

        try expectFailure(.invalidBackup, current: current) {
            try BackupArchive.prepare(archiveURL: archive, databaseURL: current, availableBytes: .max)
        }
    }

    @Test(arguments: [
        "ALTER TABLE PrayerCard RENAME TO OtherCard",
        "ALTER TABLE PrayerRequest RENAME TO OtherRequest",
    ])
    func `Refuses a database without a required table`(_ sql: String) throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let current = try currentDatabase(in: directory)
        let archive = try backup(of: source(sql, in: directory), in: directory)

        try expectFailure(.invalidBackup, current: current) {
            try BackupArchive.prepare(archiveURL: archive, databaseURL: current, availableBytes: .max)
        }
    }

    @Test(arguments: [
        "UPDATE PrayerCard SET Title = NULL",
        "UPDATE PrayerCard SET PrayerFrequency = 99",
        "ALTER TABLE PrayerCard RENAME COLUMN CreatedAt TO Created",
        "UPDATE PrayerRequest SET CreatedAt = 'never'",
        "UPDATE PrayerTag SET Name = NULL",
        "UPDATE PrayerCardTag SET CreatedAt = NULL",
        "UPDATE PrayerInteraction SET InteractionAt = NULL",
        "UPDATE UserColor SET HexValue = NULL",
        "UPDATE CardBox SET CardProtectionMode = 9",
    ])
    func `Refuses a row that its record cannot read`(_ sql: String) throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let current = try currentDatabase(in: directory)
        let archive = try backup(of: source(sql, in: directory), in: directory)

        try expectFailure(.invalidBackup, current: current) {
            try BackupArchive.prepare(archiveURL: archive, databaseURL: current, availableBytes: .max)
        }
    }

    @Test func `Requires room for the copy and the current database`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let current = try currentDatabase(in: directory)
        let source = try fixtureCopy("long-upgraded.db", into: directory)
        let archive = try backup(of: source, in: directory)
        let required = Int64(try Data(contentsOf: source).count + Data(contentsOf: current).count)

        try expectFailure(.insufficientStorage, current: current) {
            try BackupArchive.prepare(archiveURL: archive, databaseURL: current, availableBytes: required - 1)
        }
        _ = try BackupArchive.prepare(archiveURL: archive, databaseURL: current, availableBytes: required)
    }

    @Test func `Full storage in a logged upkeep step is insufficient storage`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let current = try currentDatabase(in: directory)
        // Upkeep has to create this index again, which needs a new page.
        let unindexed = try source("DROP INDEX PrayerCardTag_PrayerRequestId; VACUUM", in: directory)
        let archive = try backup(of: unindexed, in: directory)

        try expectFailure(.insufficientStorage, current: current) {
            try BackupArchive.prepare(
                archiveURL: archive, databaseURL: current, availableBytes: .max,
                upkeep: { database in
                    try capPages(database)
                    try BackupArchive.prepareUpkeep(database)
                })
        }

        // Restore and launch call `run` without `failed`, and keep logging and continuing.
        let database = try PrayerDatabase(path: unindexed.path)
        defer { try? database.close() }
        try capPages(database)
        var logged: [String] = []
        try SchemaUpkeep.run(on: database, log: { logged.append($0) })
        #expect(logged.count == 1)
        #expect(logged.first?.hasPrefix("PrayerCardTag_PrayerRequestId:") == true)
    }

    @Test func `Full storage while adding protected cards is insufficient storage`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let current = try currentDatabase(in: directory)
        let archive = try backup(of: fixtureCopy("long-upgraded.db", into: directory), in: directory)

        try expectFailure(.insufficientStorage, current: current) {
            try BackupArchive.prepare(
                archiveURL: archive, databaseURL: current,
                confidential: protectedPayload(title: String(repeating: "x", count: 100_000)),
                availableBytes: .max,
                upkeep: { database in
                    try BackupArchive.prepareUpkeep(database)
                    try capPages(database)
                })
        }
    }

    @Test(arguments: [
        DatabaseError(resultCode: .SQLITE_FULL) as any Error & Sendable,
        CocoaError(.fileWriteOutOfSpace),
    ])
    func `A full storage error is insufficient storage`(_ error: any Error & Sendable) throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let current = try currentDatabase(in: directory)
        let archive = try backup(of: fixtureCopy("long-upgraded.db", into: directory), in: directory)

        try expectFailure(.insufficientStorage, current: current) {
            try BackupArchive.prepare(
                archiveURL: archive, databaseURL: current, availableBytes: .max, upkeep: { _ in throw error })
        }
    }

    @Test func `Rethrows other errors and removes only the copy`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let current = try currentDatabase(in: directory)
        let before = try Data(contentsOf: current)
        let archive = try backup(of: fixtureCopy("long-upgraded.db", into: directory), in: directory)
        let names = Set(try FileManager.default.contentsOfDirectory(atPath: directory.path))
        for name in copyNames { try Data("stale".utf8).write(to: directory.appendingPathComponent(name)) }

        #expect(throws: ForcedFailure.self) {
            try BackupArchive.prepare(
                archiveURL: archive, databaseURL: current, availableBytes: .max,
                upkeep: { _ in throw ForcedFailure() })
        }

        #expect(Set(try FileManager.default.contentsOfDirectory(atPath: directory.path)) == names)
        try expectUntouched(current, before)
    }

    @Test func `Replaces files left by an earlier run`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let current = try currentDatabase(in: directory)
        let source = try fixtureCopy("long-upgraded.db", into: directory)
        let archive = try backup(of: source, in: directory)
        for name in copyNames { try Data("stale".utf8).write(to: directory.appendingPathComponent(name)) }

        let result = try BackupArchive.prepare(
            archiveURL: archive, databaseURL: current, availableBytes: .max,
            upkeep: { _ in #expect(copyFiles(in: directory) == ["prayer_app_restore.db"]) })

        #expect(copyFiles(in: directory) == ["prayer_app_restore.db"])
        #expect(try cardsAndPrayers(of: result.copyURL) == cardsAndPrayers(of: source))
    }

    @Test func `Closes a write-ahead-log backup without sidecars`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let current = try currentDatabase(in: directory)
        let archive = try backup(of: source("PRAGMA journal_mode = WAL", in: directory), in: directory)

        _ = try BackupArchive.prepare(archiveURL: archive, databaseURL: current, availableBytes: .max)

        #expect(copyFiles(in: directory) == ["prayer_app_restore.db"])
    }

    @Test func `Text in a notify hour only fails the date backfill`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let current = try currentDatabase(in: directory)
        let sql = "UPDATE PrayerRequest SET NotifyHour = 'noon', NotifyDate = NULL, PrayerFrequency = 0"
        let archive = try backup(of: source(sql, in: directory), in: directory)

        _ = try BackupArchive.prepare(archiveURL: archive, databaseURL: current, availableBytes: .max)
    }

    @Test func `Out-of-range reminder times in a backup fall back to nine o'clock`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let current = try currentDatabase(in: directory)
        // Created at 08:00, so only an hour of nine keeps the reminder on the same day.
        let sql = """
            UPDATE PrayerRequest SET NotifyHour = \(Int64.max), NotifyMinute = \(Int64.max), NotifyDate = NULL,
                PrayerFrequency = 0, CreatedAt = 637999488000000000
            """
        let archive = try backup(of: source(sql, in: directory), in: directory)

        let result = try BackupArchive.prepare(archiveURL: archive, databaseURL: current, availableBytes: .max)

        let copy = try PrayerDatabase(path: result.copyURL.path)
        defer { try? copy.close() }
        let dates = try copy.dbQueue.read { db in
            try Int64.fetchAll(db, sql: "SELECT DISTINCT NotifyDate FROM PrayerRequest")
        }
        #expect(dates == [637_999_200_000_000_000])
    }

    @Test func `Prepares when there is no current database`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let source = try fixtureCopy("long-upgraded.db", into: directory)
        let archive = try backup(of: source, in: directory)
        let current = directory.appendingPathComponent("prayer_app.db")

        let result = try BackupArchive.prepare(
            archiveURL: archive, databaseURL: current,
            availableBytes: Int64(try Data(contentsOf: source).count))

        #expect(try cardsAndPrayers(of: result.copyURL) == cardsAndPrayers(of: source))
        #expect(!FileManager.default.fileExists(atPath: current.path))
        #expect(!FileManager.default.fileExists(atPath: directory.appendingPathComponent("prayer_app_backup.tmp").path))
    }

    @Test(.enabled(if: ProcessInfo.processInfo.environment["PP_WRITE_BACKUP_FIXTURES"] == "1"))
    func writeNativeArchiveFixture() throws {
        let root = repoRoot()
        let database = try Data(contentsOf: root.appendingPathComponent("contracts/db/native-written.db"))
        let archive = try BackupArchive.archive(entries: [("prayer_app.db", database)])
        try archive.write(to: root.appendingPathComponent("contracts/backup/native-made.pcrd"))
    }
}
