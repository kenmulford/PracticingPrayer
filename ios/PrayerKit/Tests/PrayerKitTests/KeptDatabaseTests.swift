import Foundation
import GRDB
import Testing

@testable import PrayerKit

private let liveName = "prayer_app.db"
private let stamp: Int64 = 638_000_000_000_000_000
private let archivedBox = "(SELECT Id FROM CardBox WHERE SystemKey = 'archived')"

private func card(_ id: Int, box: String = "0", protection: Int = 0, isSystem: Bool = false) -> String {
    """
    INSERT INTO PrayerCard (Id, Title, CanNotify, PrayerFrequency, IsAnswered, IsFavorite, IsSystem, IsImported,
        ProtectionMode, BoxId, CreatedAt, UpdatedAt)
    VALUES (\(id), 'Card \(id)', 0, 1, 0, 0, \(isSystem ? 1 : 0), 0, \(protection), \(box), \(stamp), \(stamp))
    """
}

private func prayer(on card: Int, isAnswered: Bool = false) -> String {
    """
    INSERT INTO PrayerRequest (PrayerCardId, Title, CanNotify, PrayerFrequency, IsAnswered, CreatedAt, UpdatedAt)
    VALUES (\(card), 'Prayer on \(card)', 0, 1, \(isAnswered ? 1 : 0), \(stamp), \(stamp))
    """
}

private func collection(_ id: Int, mode: Int) -> String {
    """
    INSERT INTO CardBox (Id, Name, IsSystem, SortOrder, ProtectAllCards, CardProtectionMode, CreatedAt, UpdatedAt)
    VALUES (\(id), 'Collection \(id)', 0, 0, \(mode == 0 ? 0 : 1), \(mode), \(stamp), \(stamp))
    """
}

private let plainCard = [card(10), prayer(on: 10)]

enum Protection: CaseIterable {
    case lockedCard, hiddenCard, lockedCollection, hiddenCollection

    /// Card 20 and its two prayers, protected in this way.
    fileprivate var statements: [String] {
        let prayers = [prayer(on: 20), prayer(on: 20, isAnswered: true)]
        return switch self {
        case .lockedCard: [card(20, protection: 1)] + prayers
        case .hiddenCard: [card(20, protection: 2)] + prayers
        case .lockedCollection: [collection(100, mode: 1), card(20, box: "100")] + prayers
        case .hiddenCollection: [collection(100, mode: 2), card(20, box: "100")] + prayers
        }
    }
}

@Suite struct KeptDatabaseTests {
    private func workDirectory() throws -> URL {
        let url = FileManager.default.temporaryDirectory
            .appendingPathComponent("pk_kept_\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        return url
    }

    private func database(at url: URL, _ statements: [String]) throws {
        let database = try PrayerDatabase.openOrCreate(path: url.path)
        try SchemaUpkeep.runAtLaunch(on: database)
        try database.dbQueue.write { db in
            for sql in statements { try db.execute(sql: sql) }
        }
        try database.close()
    }

    private func kept(_ name: String, in directory: URL, _ statements: [String], changed: Date? = nil) throws -> URL {
        let url = directory.appendingPathComponent("prayer_app_kept_\(name).db")
        try database(at: url, statements)
        if let changed { try setChanged(changed, url) }
        return url
    }

    private func setChanged(_ date: Date, _ url: URL) throws {
        try FileManager.default.setAttributes([.modificationDate: date], ofItemAtPath: url.path)
    }

    private func changed(_ url: URL) throws -> Date {
        try #require(try FileManager.default.attributesOfItem(atPath: url.path)[.modificationDate] as? Date)
    }

    private func list(_ directory: URL) throws -> [KeptDatabase] {
        try BackupArchive.keptDatabases(beside: directory.appendingPathComponent(liveName))
    }

    private func counts(_ file: KeptDatabase, unlocked: Bool = false) -> [Int]? {
        file.counts(isSessionUnlocked: unlocked).map { [$0.cards, $0.prayers] }
    }

    private func titles(at url: URL) throws -> [String] {
        let database = try PrayerDatabase(path: url.path)
        defer { try? database.close() }
        return try database.dbQueue.read { try String.fetchAll($0, sql: "SELECT Title FROM PrayerCard ORDER BY Id") }
    }

    @Test func `No kept file lists nothing`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        for name in [liveName, "prayer_app_backup.tmp", "prayer_app_restore.db", "prayer_app_kept_a.db-journal"] {
            try Data("x".utf8).write(to: directory.appendingPathComponent(name))
        }

        #expect(try list(directory).isEmpty)
    }

    @Test func `One kept file is listed with its date and counts, and stays unchanged`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let copies = try workDirectory()
        defer { try? FileManager.default.removeItem(at: copies) }
        let date = Date(timeIntervalSince1970: 1_797_772_440)
        let url = try kept("a", in: directory, plainCard + [card(11), prayer(on: 11), prayer(on: 11)], changed: date)
        let before = try Data(contentsOf: url)

        let files = try BackupArchive.keptDatabases(
            beside: directory.appendingPathComponent(liveName), workDirectory: copies)

        let file = try #require(files.first)
        #expect(files.count == 1)
        #expect(file.url.lastPathComponent == url.lastPathComponent)
        #expect(file.lastChanged == date)
        #expect(counts(file) == [2, 3])
        #expect(!file.holdsProtected)
        #expect(try Data(contentsOf: url) == before)
        #expect(try changed(url) == date)
        #expect(try fileNames(in: directory) == [url.lastPathComponent])
        #expect(try fileNames(in: copies).isEmpty)
    }

    @Test func `Several kept files are listed newest first`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        for (name, seconds) in [("a", 2_000.0), ("b", 3_000), ("c", 1_000)] {
            _ = try kept(name, in: directory, plainCard, changed: Date(timeIntervalSince1970: seconds))
        }

        #expect(
            try list(directory).map(\.url.lastPathComponent)
                == ["prayer_app_kept_b.db", "prayer_app_kept_a.db", "prayer_app_kept_c.db"])
    }

    @Test func `Archived cards and answered prayers count, and built-in cards don't`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        _ = try kept(
            "a", in: directory,
            plainCard + [
                card(11, box: archivedBox), prayer(on: 11), prayer(on: 10, isAnswered: true),
                // A prayer the person added to a built-in card is theirs.
                card(12, isSystem: true), prayer(on: 12),
            ])

        #expect(counts(try #require(try list(directory).first)) == [2, 4])
    }

    @Test(arguments: Protection.allCases)
    func `A protected card and its prayers are counted only while unlocked`(protection: Protection) throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        _ = try kept("a", in: directory, plainCard + protection.statements)

        let file = try #require(try list(directory).first)

        #expect(counts(file) == [1, 1])
        #expect(counts(file, unlocked: true) == [2, 3])
        #expect(file.holdsProtected)
    }

    @Test func `A file whose cards are all protected keeps its row with zero counts`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        _ = try kept("a", in: directory, Protection.lockedCard.statements)

        #expect(counts(try #require(try list(directory).first)) == [0, 0])
    }

    @Test func `A protected collection with no card counts as protected`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        _ = try kept("a", in: directory, plainCard + [collection(100, mode: 2)])

        let file = try #require(try list(directory).first)

        #expect(file.holdsProtected)
        #expect(counts(file) == [1, 1])
    }

    @Test(arguments: [
        [], Protection.lockedCard.statements, [collection(100, mode: 1)],
    ])
    func `An open database is protected when a card or a collection is`(statements: [String]) throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let live = directory.appendingPathComponent(liveName)
        try database(at: live, plainCard + statements)
        let opened = try PrayerDatabase(path: live.path)
        defer { try? opened.close() }

        #expect(KeptDatabase.holdsProtected(in: opened) == !statements.isEmpty)
    }

    @Test func `A damaged kept file is listed without counts and leaves the others`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let garbage = directory.appendingPathComponent("prayer_app_kept_garbage.db")
        try Data(repeating: 7, count: 8192).write(to: garbage)
        try setChanged(Date(timeIntervalSince1970: 3_000), garbage)
        _ = try kept(
            "untabled", in: directory, ["DROP TABLE PrayerRequest"], changed: Date(timeIntervalSince1970: 2_000))
        _ = try kept("good", in: directory, plainCard, changed: Date(timeIntervalSince1970: 1_000))
        let before = try Data(contentsOf: garbage)

        let files = try list(directory)

        #expect(files.map(\.reading).prefix(2) == [.damaged, .damaged])
        #expect(files.map { counts($0) } == [nil, nil, [1, 1]])
        #expect(files.map(\.holdsProtected) == [false, false, false])
        #expect(files.first?.lastChanged == Date(timeIntervalSince1970: 3_000))
        #expect(try Data(contentsOf: garbage) == before)
    }

    @Test func `An open database that can't be read holds nothing known to be protected`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let live = directory.appendingPathComponent(liveName)
        try database(at: live, plainCard + ["DROP TABLE CardBox"])
        let opened = try PrayerDatabase(path: live.path)
        defer { try? opened.close() }

        #expect(!KeptDatabase.holdsProtected(in: opened))
    }

    @Test func `A kept file that can't be read is not called damaged and holds nothing known to be protected`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let url = try kept("a", in: directory, plainCard)
        try FileManager.default.setAttributes([.posixPermissions: 0], ofItemAtPath: url.path)
        defer { try? FileManager.default.setAttributes([.posixPermissions: 0o644], ofItemAtPath: url.path) }

        let file = try #require(try list(directory).first)

        #expect(file.reading == .unread)
        #expect(!file.holdsProtected)
        #expect(counts(file) == nil)
    }

    @Test func `A file from before IsSystem is counted from an upgraded copy`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let url = directory.appendingPathComponent("prayer_app_kept_old.db")
        let queue = try DatabaseQueue(path: url.path)
        try queue.write { db in
            try db.execute(sql: """
                CREATE TABLE PrayerCard (Id integer primary key autoincrement not null, Title varchar(100),
                    CanNotify integer, PrayerFrequency integer, IsAnswered integer, CreatedAt bigint, UpdatedAt bigint);
                CREATE TABLE PrayerRequest (Id integer primary key autoincrement not null, PrayerCardId integer,
                    Title varchar(100), Details varchar(1000), CanNotify integer, PrayerFrequency integer,
                    IsAnswered integer, CreatedAt bigint, UpdatedAt bigint);
                INSERT INTO PrayerCard (Title, CreatedAt, UpdatedAt) VALUES ('Quick Add', \(stamp), \(stamp));
                INSERT INTO PrayerCard (Title, CreatedAt, UpdatedAt) VALUES ('Mine', \(stamp), \(stamp))
                """)
        }
        try queue.close()
        let before = try Data(contentsOf: url)

        #expect(counts(try #require(try list(directory).first)) == [1, 0])
        #expect(try Data(contentsOf: url) == before)
    }

    @Test func `Getting a kept file back leaves it unchanged and keeps the current data`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let live = directory.appendingPathComponent(liveName)
        try database(at: live, [card(1)])
        let date = Date(timeIntervalSince1970: 1_000)
        let chosen = try kept("a", in: directory, [card(2)], changed: date)
        let current = try Data(contentsOf: live)
        let earlier = try Data(contentsOf: chosen)

        let copy = try BackupArchive.prepare(keptURL: chosen, databaseURL: live, availableBytes: .max)
        let swap = try BackupArchive.swapIn(preparedURL: copy, databaseURL: live)
        BackupArchive.finishKeeping(swap)

        #expect(try titles(at: live) == ["Card 2"])
        #expect(try Data(contentsOf: chosen) == earlier)
        #expect(try changed(chosen) == date)
        let others = try keptNames(in: directory).filter { $0 != chosen.lastPathComponent }
        #expect(others.count == 1)
        #expect(try Data(contentsOf: directory.appendingPathComponent(#require(others.first))) == current)
        #expect(try fileNames(in: directory) == Set([liveName, chosen.lastPathComponent] + others))
        #expect(try list(directory).count == 2)
    }

    @Test func `A get-back stopped before the rename keeps both at the next launch`() throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let live = directory.appendingPathComponent(liveName)
        try database(at: live, [card(1)])
        let chosen = try kept("a", in: directory, [card(2)])
        let current = try Data(contentsOf: live)
        let copy = try BackupArchive.prepare(keptURL: chosen, databaseURL: live, availableBytes: .max)
        _ = try BackupArchive.swapIn(preparedURL: copy, databaseURL: live)

        #expect(try BackupArchive.recoverLeftover(databaseURL: live) == .keptBoth)
        try BackupArchive.keepLeftover(databaseURL: live)

        #expect(try titles(at: live) == ["Card 2"])
        let others = try keptNames(in: directory).filter { $0 != chosen.lastPathComponent }
        #expect(try others.map { try Data(contentsOf: directory.appendingPathComponent($0)) } == [current])
    }

    @Test(arguments: [
        (Int64.max, "DROP TABLE PrayerCard", BackupArchiveError.invalidBackup),
        (0, "", BackupArchiveError.insufficientStorage),
    ])
    func `A kept file that can't be prepared leaves no copy and changes nothing`(
        available: Int64, damage: String, expected: BackupArchiveError
    ) throws {
        let directory = try workDirectory()
        defer { try? FileManager.default.removeItem(at: directory) }
        let live = directory.appendingPathComponent(liveName)
        try database(at: live, [card(1)])
        let chosen = try kept("a", in: directory, damage.isEmpty ? [] : [damage])
        let before = try [Data(contentsOf: live), Data(contentsOf: chosen)]

        #expect(throws: expected) {
            try BackupArchive.prepare(keptURL: chosen, databaseURL: live, availableBytes: available)
        }

        #expect(try [Data(contentsOf: live), Data(contentsOf: chosen)] == before)
        #expect(try fileNames(in: directory) == [liveName, chosen.lastPathComponent])
    }
}
