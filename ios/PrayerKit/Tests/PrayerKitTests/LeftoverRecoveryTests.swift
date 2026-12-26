import Foundation
import GRDB
import Testing

@testable import PrayerKit

private let liveName = "prayer_app.db"
private let leftoverName = "prayer_app_backup.tmp"

private let addedCard = "INSERT INTO PrayerCard (Title, IsSystem) VALUES ('Added card', 0)"
private let addedPrayer = """
    INSERT INTO PrayerRequest (PrayerCardId, Title)
    VALUES ((SELECT Id FROM PrayerCard WHERE IsSystem = 1), 'Added prayer')
    """
private let addedCollection = "INSERT INTO CardBox (Name, IsSystem) VALUES ('Added collection', 0)"
private let deleteEverythingAdded = """
    DELETE FROM PrayerRequest;
    DELETE FROM PrayerCard WHERE IsSystem IS NOT 1;
    DELETE FROM CardBox WHERE IsSystem IS NOT 1
    """

private func repoRoot() -> URL {
    var url = URL(fileURLWithPath: #filePath)
    for _ in 0..<5 { url.deleteLastPathComponent() }
    return url
}

@Suite struct LeftoverRecoveryTests {
    private func workDirectory() throws -> URL {
        let url = FileManager.default.temporaryDirectory
            .appendingPathComponent("pk_recovery_\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        return url
    }

    private func fixtureCopy(_ file: String, to destination: URL) throws {
        try FileManager.default.copyItem(at: repoRoot().appendingPathComponent("contracts/db/\(file)"), to: destination)
    }

    /// What a fresh install holds, a system card included, then `sql`.
    private func freshDatabase(at url: URL, _ sql: String? = nil) throws {
        let database = try PrayerDatabase.openOrCreate(path: url.path)
        try SchemaUpkeep.run(on: database)
        let now = Date()
        try TagStore(database: database).seedSystemTags(now: now)
        try UserColorStore(database: database).seedDefaults(now: now)
        try database.dbQueue.write { db in
            try db.execute(sql: "INSERT INTO PrayerCard (Title, IsSystem) VALUES ('Quick Add', 1)")
            if let sql { try db.execute(sql: sql) }
        }
        try database.close()
    }

    private func execute(_ sql: String, on url: URL) throws {
        let queue = try DatabaseQueue(path: url.path)
        try queue.writeWithoutTransaction { try $0.execute(sql: sql) }
        try queue.close()
    }

    private func cardTitles(of database: PrayerDatabase) throws -> [String] {
        try database.dbQueue.read { try String.fetchAll($0, sql: "SELECT Title FROM PrayerCard ORDER BY Id") }
    }

    private func fileNames(in directory: URL) throws -> Set<String> {
        Set(try FileManager.default.contentsOfDirectory(atPath: directory.path))
    }

    private func keptFiles(in directory: URL) throws -> [URL] {
        try fileNames(in: directory)
            .filter { $0.hasPrefix("prayer_app_kept_") && $0.hasSuffix(".db") }
            .map { directory.appendingPathComponent($0) }
    }

    private func setImmutable(_ immutable: Bool, _ url: URL) throws {
        var url = url
        var values = URLResourceValues()
        values.isUserImmutable = immutable
        try url.setResourceValues(values)
    }

    private func setWritable(_ writable: Bool, _ directory: URL) throws {
        try FileManager.default.setAttributes(
            [.posixPermissions: writable ? 0o755 : 0o555], ofItemAtPath: directory.path)
    }

    private func expectBothKeptAsTheyWere(_ expected: LeftoverRecovery, in directory: URL) throws {
        let live = directory.appendingPathComponent(liveName)
        let leftover = directory.appendingPathComponent(leftoverName)
        let before = try [Data(contentsOf: live), Data(contentsOf: leftover)]

        let result = try BackupArchive.recoverLeftover(databaseURL: live)

        #expect(result == expected)
        #expect(try fileNames(in: directory) == [liveName, leftoverName])
        #expect(try [Data(contentsOf: live), Data(contentsOf: leftover)] == before)
    }

    @Test func missingCurrentDatabaseGetsTheLeftoverBack() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let live = directory.appendingPathComponent(liveName)
        let leftover = directory.appendingPathComponent(leftoverName)
        try fixtureCopy("long-upgraded.db", to: leftover)
        let original = try PrayerDatabase(path: leftover.path)
        let titles = try cardTitles(of: original)
        try original.close()

        let result = try BackupArchive.recoverLeftover(databaseURL: live)

        #expect(result == .putBack)
        #expect(try fileNames(in: directory) == [liveName])
        let reopened = try PrayerDatabase.openOrCreate(path: live.path)
        defer { try? reopened.close() }
        #expect(!titles.isEmpty)
        #expect(try cardTitles(of: reopened) == titles)
    }

    @Test(arguments: [addedCard, addedPrayer, addedCollection])
    func emptyCurrentDatabaseIsReplacedByALeftoverHoldingOneAddedThing(_ added: String) throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let live = directory.appendingPathComponent(liveName)
        let leftover = directory.appendingPathComponent(leftoverName)
        try freshDatabase(at: live)
        try freshDatabase(at: leftover, added)
        let empty = try Data(contentsOf: live)
        let old = try Data(contentsOf: leftover)

        let result = try BackupArchive.recoverLeftover(databaseURL: live)

        #expect(result == .putBack)
        #expect(try Data(contentsOf: live) == old)
        let kept = try keptFiles(in: directory)
        #expect(kept.count == 1)
        #expect(try Data(contentsOf: #require(kept.first)) == empty)
        #expect(try fileNames(in: directory) == Set([liveName] + kept.map(\.lastPathComponent)))
    }

    @Test(arguments: [
        addedCard, addedPrayer, addedCollection,
        "INSERT INTO PrayerCard (Title, IsSystem) VALUES ('Card of unknown kind', NULL)",
    ])
    func currentDatabaseWithOneAddedThingKeepsBothFiles(_ added: String) throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        try freshDatabase(at: directory.appendingPathComponent(liveName), added)
        try fixtureCopy("long-upgraded.db", to: directory.appendingPathComponent(leftoverName))

        try expectBothKeptAsTheyWere(.keptBoth, in: directory)
    }

    @Test(arguments: ["PrayerCard", "CardBox"])
    func tableWithoutIsSystemCountsEveryRowAsAdded(table: String) throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        try execute(
            "CREATE TABLE \(table) (Id integer primary key, Name text); INSERT INTO \(table) (Name) VALUES ('Old')",
            on: directory.appendingPathComponent(liveName))
        try fixtureCopy("long-upgraded.db", to: directory.appendingPathComponent(leftoverName))

        try expectBothKeptAsTheyWere(.keptBoth, in: directory)
    }

    @Test func currentDatabaseWithNoTablesIsReplaced() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let live = directory.appendingPathComponent(liveName)
        try Data().write(to: live)
        try fixtureCopy("long-upgraded.db", to: directory.appendingPathComponent(leftoverName))

        #expect(try BackupArchive.recoverLeftover(databaseURL: live) == .putBack)
        #expect(try keptFiles(in: directory).map { try Data(contentsOf: $0) } == [Data()])
    }

    @Test(arguments: [Data("not a database".utf8), Data(repeating: 7, count: 8192)])
    func unreadableCurrentDatabaseKeepsBothFiles(_ contents: Data) throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        try contents.write(to: directory.appendingPathComponent(liveName))
        try fixtureCopy("long-upgraded.db", to: directory.appendingPathComponent(leftoverName))

        try expectBothKeptAsTheyWere(.currentUnreadable, in: directory)
    }

    /// The damage is in an index the added-content read never touches, so only the integrity check
    /// can notice it.
    @Test func damagedLeftoverIsNotPutBackOverAnEmptyDatabase() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        try freshDatabase(at: directory.appendingPathComponent(liveName))
        let leftover = directory.appendingPathComponent(leftoverName)
        try fixtureCopy("long-upgraded.db", to: leftover)
        let queue = try DatabaseQueue(path: leftover.path)
        let (pageSize, rootPage) = try queue.read { db in
            (try #require(try Int.fetchOne(db, sql: "PRAGMA page_size")),
             try #require(try Int.fetchOne(db, sql: "SELECT rootpage FROM sqlite_master WHERE name = 'PrayerTag_Name'")))
        }
        try queue.close()
        var bytes = try Data(contentsOf: leftover)
        bytes.replaceSubrange(
            (rootPage - 1) * pageSize..<rootPage * pageSize, with: Data(repeating: 0xAB, count: pageSize))
        try bytes.write(to: leftover)
        let damaged = try PrayerDatabase(path: leftover.path)
        #expect(try !cardTitles(of: damaged).isEmpty)
        try damaged.close()

        try expectBothKeptAsTheyWere(.keptBoth, in: directory)
    }

    @Test(arguments: [Data("not a database".utf8), Data()])
    func unreadableOrBlankLeftoverIsNotPutBack(_ contents: Data) throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        try freshDatabase(at: directory.appendingPathComponent(liveName))
        try contents.write(to: directory.appendingPathComponent(leftoverName))

        try expectBothKeptAsTheyWere(.keptBoth, in: directory)
    }

    @Test func leftoverWithNothingAddedLeavesTheEmptyDatabase() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        try freshDatabase(at: directory.appendingPathComponent(liveName))
        try freshDatabase(at: directory.appendingPathComponent(leftoverName))

        try expectBothKeptAsTheyWere(.keptBoth, in: directory)
    }

    @Test(arguments: [true, false])
    func noLeftoverChangesNothing(hasCurrent: Bool) throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let live = directory.appendingPathComponent(liveName)
        if hasCurrent { try freshDatabase(at: live) }
        let names = try fileNames(in: directory)
        let before = try? Data(contentsOf: live)

        #expect(try BackupArchive.recoverLeftover(databaseURL: live) == .noLeftover)
        try BackupArchive.keepLeftover(databaseURL: live)

        #expect(try fileNames(in: directory) == names)
        #expect((try? Data(contentsOf: live)) == before)
    }

    @Test func keptLeftoverDoesNotComeBackOnceEveryCardIsDeleted() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let live = directory.appendingPathComponent(liveName)
        let leftover = directory.appendingPathComponent(leftoverName)
        try freshDatabase(at: live, addedCard)
        try fixtureCopy("long-upgraded.db", to: leftover)
        let old = try Data(contentsOf: leftover)

        #expect(try BackupArchive.recoverLeftover(databaseURL: live) == .keptBoth)
        try BackupArchive.keepLeftover(databaseURL: live)

        let kept = try keptFiles(in: directory)
        #expect(kept.count == 1)
        #expect(try Data(contentsOf: #require(kept.first)) == old)
        #expect(try fileNames(in: directory) == Set([liveName] + kept.map(\.lastPathComponent)))

        try execute(deleteEverythingAdded, on: live)
        let emptied = try Data(contentsOf: live)

        #expect(try BackupArchive.recoverLeftover(databaseURL: live) == .noLeftover)
        #expect(try Data(contentsOf: live) == emptied)
        #expect(try Data(contentsOf: #require(kept.first)) == old)
    }

    @Test(arguments: [true, false])
    func failedPutBackThrowsAndALaterRunPutsTheLeftoverBack(hasCurrent: Bool) throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let live = directory.appendingPathComponent(liveName)
        let leftover = directory.appendingPathComponent(leftoverName)
        if hasCurrent { try freshDatabase(at: live) }
        try fixtureCopy("long-upgraded.db", to: leftover)
        let names = try fileNames(in: directory)
        let old = try Data(contentsOf: leftover)
        try setWritable(false, directory)
        defer { try? setWritable(true, directory) }

        #expect(throws: BackupArchiveError.putBackFailed) {
            try BackupArchive.recoverLeftover(databaseURL: live)
        }

        #expect(try fileNames(in: directory) == names)
        #expect(try Data(contentsOf: leftover) == old)
        try setWritable(true, directory)
        #expect(try BackupArchive.recoverLeftover(databaseURL: live) == .putBack)
        #expect(try Data(contentsOf: live) == old)
    }

    @Test func secondMoveThatFailsLeavesNoDatabaseForTheNextRunToFill() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let live = directory.appendingPathComponent(liveName)
        let leftover = directory.appendingPathComponent(leftoverName)
        try freshDatabase(at: live)
        try fixtureCopy("long-upgraded.db", to: leftover)
        let empty = try Data(contentsOf: live)
        let old = try Data(contentsOf: leftover)
        try setImmutable(true, leftover)
        defer { try? setImmutable(false, leftover) }

        #expect(throws: BackupArchiveError.putBackFailed) {
            try BackupArchive.recoverLeftover(databaseURL: live)
        }

        #expect(!FileManager.default.fileExists(atPath: live.path))
        #expect(try Data(contentsOf: leftover) == old)
        #expect(try keptFiles(in: directory).map { try Data(contentsOf: $0) } == [empty])
        try setImmutable(false, leftover)
        #expect(try BackupArchive.recoverLeftover(databaseURL: live) == .putBack)
        #expect(try Data(contentsOf: live) == old)
        #expect(try keptFiles(in: directory).map { try Data(contentsOf: $0) } == [empty])
    }

    @Test func keepLeftoverThrowsWhenTheRenameFails() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let live = directory.appendingPathComponent(liveName)
        let leftover = directory.appendingPathComponent(leftoverName)
        try fixtureCopy("long-upgraded.db", to: leftover)
        let old = try Data(contentsOf: leftover)
        try setImmutable(true, leftover)
        defer { try? setImmutable(false, leftover) }

        #expect(throws: CocoaError.self) { try BackupArchive.keepLeftover(databaseURL: live) }

        #expect(try fileNames(in: directory) == [leftoverName])
        #expect(try Data(contentsOf: leftover) == old)
    }
}
