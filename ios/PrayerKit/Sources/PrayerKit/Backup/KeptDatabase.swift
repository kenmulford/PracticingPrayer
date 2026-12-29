import Foundation
import GRDB

/// A database that was set aside as `prayer_app_kept_<id>.db`, which nothing deletes.
public struct KeptDatabase: Equatable, Identifiable, Sendable {
    public enum Reading: Equatable, Sendable {
        case read(Contents)
        /// It fails the checks a restore runs.
        case damaged
        /// The checks didn't finish, so nothing is known about what it holds.
        case unread
    }

    public struct Contents: Equatable, Sendable {
        let cards: [PrayerCardRecord]
        let boxes: [CardBoxRecord]
        let prayerCardIds: [Int64]
    }

    public struct Counts: Equatable, Sendable {
        public let cards: Int
        public let prayers: Int
    }

    public let url: URL
    public let lastChanged: Date
    public let reading: Reading

    public var id: URL { url }

    /// What the person added, less what is protected while locked. Nil when the file wasn't read.
    public func counts(isSessionUnlocked: Bool) -> Counts? {
        guard case .read(let contents) = reading else { return nil }
        let blocked = ProtectionPolicy.blockedCardIds(
            cards: contents.cards, boxes: contents.boxes, isSessionUnlocked: isSessionUnlocked)
        return Counts(
            cards: contents.cards.count { $0.isSystem != true && !blocked.contains($0.id) },
            prayers: contents.prayerCardIds.count { !blocked.contains($0) })
    }

    /// Whether what was read holds a Locked or Hidden card or collection. A file that wasn't read,
    /// damaged or not, holds none that is known.
    public var holdsProtected: Bool {
        guard case .read(let contents) = reading else { return false }
        return Self.isProtected(cards: contents.cards, boxes: contents.boxes)
    }

    /// False for a database that can't be read, because nothing in it is known to be protected.
    public static func holdsProtected(in database: PrayerDatabase) -> Bool {
        do {
            let (cards, boxes) = try database.dbQueue.read { db in
                (try PrayerCardRecord.fetchAll(db), try CardBoxRecord.fetchAll(db))
            }
            return isProtected(cards: cards, boxes: boxes)
        } catch {
            return false
        }
    }

    private static func isProtected(cards: [PrayerCardRecord], boxes: [CardBoxRecord]) -> Bool {
        PrivacyCoverPolicy.hasProtectedCards(cards: cards, boxes: boxes)
            || boxes.contains { ProtectionPolicy.collectionMode(of: $0) != .unprotected }
    }
}

extension BackupArchive {
    /// The kept files beside `databaseURL`, newest first. Each is read from a copy in `workDirectory`,
    /// which is removed, so the file and its date don't change.
    public static func keptDatabases(
        beside databaseURL: URL, workDirectory: URL = FileManager.default.temporaryDirectory
    ) throws -> [KeptDatabase] {
        let directory = databaseURL.deletingLastPathComponent()
        let files = try FileManager.default.contentsOfDirectory(
            at: directory, includingPropertiesForKeys: [.contentModificationDateKey])
        return try files
            .filter { $0.lastPathComponent.hasPrefix(keptPrefix) && $0.pathExtension == "db" }
            .map { url in
                let values = try url.resourceValues(forKeys: [.contentModificationDateKey])
                return (url: url, lastChanged: values.contentModificationDate ?? .distantPast)
            }
            .sorted { $0.lastChanged > $1.lastChanged }
            .map {
                KeptDatabase(url: $0.url, lastChanged: $0.lastChanged, reading: reading(of: $0.url, in: workDirectory))
            }
    }

    private static func reading(of url: URL, in workDirectory: URL) -> KeptDatabase.Reading {
        let folder = workDirectory.appendingPathComponent("kept-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: folder) }
        do {
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            let copy = folder.appendingPathComponent(databaseEntry)
            let contents = try checkedCopy(at: copy, write: { try Data(contentsOf: url).write(to: copy) }) {
                try $0.dbQueue.read { db in
                    KeptDatabase.Contents(
                        cards: try PrayerCardRecord.fetchAll(db), boxes: try CardBoxRecord.fetchAll(db),
                        prayerCardIds: try PrayerRequestRecord.fetchAll(db).map(\.prayerCardId))
                }
            }
            return .read(contents)
        } catch BackupArchiveError.invalidBackup {
            return .damaged
        } catch {
            return .unread
        }
    }
}
