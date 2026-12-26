import Foundation
import GRDB

public enum BackupArchiveError: Error, Equatable {
    case invalidBackup
    case insufficientStorage
}

public struct BackupRestoreResult: Equatable, Sendable {
    public let confidentialPayload: Data?
}

public struct BackupPrepareResult: Equatable, Sendable {
    public let copyURL: URL
    public let protectedCardsLeftOut: Bool
}

public struct BackupInspection: Equatable, Sendable {
    public let confidentialPayload: Data?
}

/// The `.pcrd` backup container, a ZIP archive shared with the MAUI app (`BackupService`).
/// Hand-rolled so no third-party package is needed; DEFLATE and CRC-32 come from `Gzip`.
public enum BackupArchive {
    public static let databaseEntry = "prayer_app.db"
    public static let confidentialEntry = "confidential.enc"
    public static let maxEntryBytes = 256 * 1024 * 1024

    private static let restoreName = "prayer_app_restore.db"
    private static let backupName = "prayer_app_backup.tmp"
    private static let localSignature: UInt32 = 0x0403_4B50
    private static let centralSignature: UInt32 = 0x0201_4B50
    private static let endSignature: UInt32 = 0x0605_4B50
    private static let dosDate: UInt16 = 0x0021

    // MARK: Export

    /// Matches the MAUI name, `DateTime.Now.ToString("yyyy-MM-dd")`.
    public static func fileName(for date: Date, timeZone: TimeZone = .current) -> String {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.calendar = Calendar(identifier: .gregorian)
        formatter.timeZone = timeZone
        formatter.dateFormat = "yyyy-MM-dd"
        return "practicing_prayer_\(formatter.string(from: date)).pcrd"
    }

    public static func export(databaseURL: URL, confidential: Data?, to exportDirectory: URL, now: Date = Date()) throws -> URL {
        let fileManager = FileManager.default
        try fileManager.createDirectory(at: exportDirectory, withIntermediateDirectories: true)
        for url in try fileManager.contentsOfDirectory(at: exportDirectory, includingPropertiesForKeys: nil)
        where url.pathExtension == "pcrd" {
            try fileManager.removeItem(at: url)
        }
        var items: [(name: String, data: Data)] = [(databaseEntry, try Data(contentsOf: databaseURL))]
        if let confidential { items.append((confidentialEntry, confidential)) }
        let destination = exportDirectory.appendingPathComponent(fileName(for: now))
        try archive(entries: items).write(to: destination, options: .atomic)
        return destination
    }

    // MARK: Restore

    /// Validates the archive and returns its confidential blob without touching any database.
    public static func inspect(archiveURL: URL) throws -> BackupInspection {
        let parsed = try entries(at: archiveURL)
        guard parsed[databaseEntry] != nil else { throw BackupArchiveError.invalidBackup }
        return BackupInspection(confidentialPayload: parsed[confidentialEntry])
    }

    private static func entries(at archiveURL: URL) throws -> [String: Data] {
        do {
            return try entries(of: Data(contentsOf: archiveURL))
        } catch {
            throw BackupArchiveError.invalidBackup
        }
    }

    public static func restore(
        archiveURL: URL,
        databaseURL: URL,
        upkeep: (PrayerDatabase) throws -> Void = { try SchemaUpkeep.run(on: $0) }
    ) throws -> BackupRestoreResult {
        let parsed = try entries(at: archiveURL)
        guard let database = parsed[databaseEntry] else { throw BackupArchiveError.invalidBackup }

        let fileManager = FileManager.default
        let directory = databaseURL.deletingLastPathComponent()
        let restoreURL = directory.appendingPathComponent(restoreName)
        let backupURL = directory.appendingPathComponent(backupName)
        try? fileManager.removeItem(at: restoreURL)
        try? fileManager.removeItem(at: backupURL)
        try database.write(to: restoreURL)

        let hadLive = fileManager.fileExists(atPath: databaseURL.path)
        var opened: PrayerDatabase?
        do {
            if hadLive { try fileManager.moveItem(at: databaseURL, to: backupURL) }
            try fileManager.moveItem(at: restoreURL, to: databaseURL)
            let restored = try PrayerDatabase(path: databaseURL.path)
            opened = restored
            try upkeep(restored)
            try restored.close()
            opened = nil
        } catch {
            try? opened?.close()
            try? fileManager.removeItem(at: restoreURL)
            if hadLive, fileManager.fileExists(atPath: backupURL.path) {
                try? fileManager.removeItem(at: databaseURL)
                try? fileManager.moveItem(at: backupURL, to: databaseURL)
            }
            throw error
        }
        try? fileManager.removeItem(at: backupURL)
        return BackupRestoreResult(confidentialPayload: parsed[confidentialEntry])
    }

    // MARK: Prepare

    /// Builds a checked and upgraded copy of the backup beside `databaseURL`, which is only ever
    /// measured. On a throw the copy is removed.
    public static func prepare(
        archiveURL: URL,
        databaseURL: URL,
        confidential: ConfidentialExportPayload? = nil,
        availableBytes: Int64,
        upkeep: (PrayerDatabase) throws -> Void = BackupArchive.prepareUpkeep
    ) throws -> BackupPrepareResult {
        let copyURL = databaseURL.deletingLastPathComponent().appendingPathComponent(restoreName)
        // Before the write: SQLite would replay a leftover journal into the new copy.
        removeDatabaseFiles(at: copyURL)
        let parsed = try entries(at: archiveURL)
        guard let database = parsed[databaseEntry] else { throw BackupArchiveError.invalidBackup }

        // The copy and the current data exist together during the swap.
        var required = Int64(database.count)
        if FileManager.default.fileExists(atPath: databaseURL.path) {
            let attributes = try FileManager.default.attributesOfItem(atPath: databaseURL.path)
            required += (attributes[.size] as? NSNumber)?.int64Value ?? 0
        }
        guard availableBytes >= required else { throw BackupArchiveError.insufficientStorage }

        do {
            try database.write(to: copyURL)
            let copy = try PrayerDatabase(path: copyURL.path)
            do {
                try check(copy)
                // A write-ahead-log file keeps its -wal and -shm after close. Both apps write DELETE.
                try copy.dbQueue.writeWithoutTransaction { try $0.execute(sql: "PRAGMA journal_mode = DELETE") }
                try upkeep(copy)
                try readEveryRow(of: copy)
                let leftOut = try !add(confidential, to: copy)
                try copy.close()
                // Apple's SQLite leaves this index behind after a write-ahead log; it holds no data.
                try? FileManager.default.removeItem(atPath: copyURL.path + "-shm")
                return BackupPrepareResult(copyURL: copyURL, protectedCardsLeftOut: leftOut)
            } catch {
                try? copy.close()
                throw error
            }
        } catch {
            removeDatabaseFiles(at: copyURL)
            throw prepareError(error)
        }
    }

    /// What launch runs on the database, except that a step which ran out of storage throws.
    @usableFromInline
    static func prepareUpkeep(_ database: PrayerDatabase) throws {
        var fullStorage: (any Error)?
        try SchemaUpkeep.run(on: database, failed: { error in
            if fullStorage == nil, isFullStorage(error) { fullStorage = error }
        })
        if let fullStorage { throw fullStorage }
        let now = Date()
        try TagStore(database: database).seedSystemTags(now: now)
        try UserColorStore(database: database).seedDefaults(now: now)
    }

    /// Runs before upkeep, which would create a missing table and hide that the data is gone.
    private static func check(_ database: PrayerDatabase) throws {
        try database.dbQueue.read { db in
            guard try String.fetchAll(db, sql: "PRAGMA integrity_check") == ["ok"],
                  try db.tableExists(PrayerCardRecord.databaseTableName),
                  try db.tableExists(PrayerRequestRecord.databaseTableName)
            else { throw BackupArchiveError.invalidBackup }
        }
    }

    private static func readEveryRow(of database: PrayerDatabase) throws {
        try database.dbQueue.read { db in
            _ = try PrayerCardRecord.fetchAll(db)
            _ = try PrayerRequestRecord.fetchAll(db)
            _ = try PrayerTagRecord.fetchAll(db)
            _ = try PrayerCardTagRecord.fetchAll(db)
            _ = try PrayerInteractionRecord.fetchAll(db)
            _ = try UserColorRecord.fetchAll(db)
            _ = try CardBoxRecord.fetchAll(db)
        }
    }

    /// False when the protected cards could not be added; the insert is one transaction, so none stay.
    private static func add(_ confidential: ConfidentialExportPayload?, to database: PrayerDatabase) throws -> Bool {
        guard let confidential else { return true }
        do {
            try ConfidentialBackupImporter.insert(confidential, into: database)
            return true
        } catch {
            if isFullStorage(error) { throw error }
            return false
        }
    }

    private static func isFullStorage(_ error: any Error) -> Bool {
        (error as? DatabaseError)?.resultCode == .SQLITE_FULL
            || (error as? CocoaError)?.code == .fileWriteOutOfSpace
    }

    private static func prepareError(_ error: any Error) -> any Error {
        if isFullStorage(error) { return BackupArchiveError.insufficientStorage }
        switch error {
        case is DatabaseError, is RowDecodingError, is RecordDecodingError, PrayerDatabaseError.notADatabase:
            return BackupArchiveError.invalidBackup
        default:
            return error
        }
    }

    private static func removeDatabaseFiles(at url: URL) {
        for suffix in ["", "-journal", "-wal", "-shm"] {
            try? FileManager.default.removeItem(atPath: url.path + suffix)
        }
    }

    // MARK: ZIP writer

    static func archive(entries items: [(name: String, data: Data)]) throws -> Data {
        var out = Data()
        var central = Data()
        for item in items {
            let name = Data(item.name.utf8)
            let crc = Gzip.crc32(item.data)
            let stored = item.data.isEmpty
            let payload = stored ? item.data : try Gzip.rawDeflate(item.data)
            let method: UInt16 = stored ? 0 : 8
            let offset = UInt32(out.count)

            out.appendLE(localSignature)
            out.appendLE(UInt16(20))
            out.appendLE(UInt16(0))
            out.appendLE(method)
            out.appendLE(UInt16(0))
            out.appendLE(dosDate)
            out.appendLE(crc)
            out.appendLE(UInt32(payload.count))
            out.appendLE(UInt32(item.data.count))
            out.appendLE(UInt16(name.count))
            out.appendLE(UInt16(0))
            out.append(name)
            out.append(payload)

            central.appendLE(centralSignature)
            central.appendLE(UInt16(20))
            central.appendLE(UInt16(20))
            central.appendLE(UInt16(0))
            central.appendLE(method)
            central.appendLE(UInt16(0))
            central.appendLE(dosDate)
            central.appendLE(crc)
            central.appendLE(UInt32(payload.count))
            central.appendLE(UInt32(item.data.count))
            central.appendLE(UInt16(name.count))
            central.appendLE(UInt16(0))
            central.appendLE(UInt16(0))
            central.appendLE(UInt16(0))
            central.appendLE(UInt16(0))
            central.appendLE(UInt32(0))
            central.appendLE(offset)
            central.append(name)
        }
        let centralOffset = UInt32(out.count)
        out.append(central)
        out.appendLE(endSignature)
        out.appendLE(UInt16(0))
        out.appendLE(UInt16(0))
        out.appendLE(UInt16(items.count))
        out.appendLE(UInt16(items.count))
        out.appendLE(UInt32(central.count))
        out.appendLE(centralOffset)
        out.appendLE(UInt16(0))
        return out
    }

    // MARK: ZIP reader

    private static let maxEntryCount = 16
    private static let expectedEntries: Set<String> = [databaseEntry, confidentialEntry]

    private struct CentralEntry {
        let name: String
        let method: Int
        let crc: Int
        let compressedSize: Int
        let size: Int
        let start: Int
    }

    /// Sizes, CRC, and offsets come from the central directory; the local header is used only to find
    /// where the data starts, because writers differ in the extra field they put there. Only the two
    /// expected entries are inflated, and `maxEntryBytes` bounds their combined inflated size.
    static func entries(of archive: Data, maxEntryBytes: Int = maxEntryBytes) throws -> [String: Data] {
        let bytes = [UInt8](archive)
        func u16(_ at: Int) throws -> Int {
            guard at >= 0, at + 2 <= bytes.count else { throw BackupArchiveError.invalidBackup }
            return Int(bytes[at]) | Int(bytes[at + 1]) << 8
        }
        func u32(_ at: Int) throws -> Int {
            try u16(at) | u16(at + 2) << 16
        }

        guard bytes.count >= 22 else { throw BackupArchiveError.invalidBackup }
        var end = bytes.count - 22
        let lowest = max(0, bytes.count - 22 - 0xFFFF)
        while end >= lowest, try u32(end) != Int(endSignature) { end -= 1 }
        guard end >= lowest else { throw BackupArchiveError.invalidBackup }

        let count = try u16(end + 10)
        let centralSize = try u32(end + 12)
        let centralStart = try u32(end + 16)
        var cursor = centralStart
        guard count != 0xFFFF, count <= maxEntryCount, centralSize != 0xFFFF_FFFF, centralStart != 0xFFFF_FFFF,
              centralStart + centralSize <= end
        else { throw BackupArchiveError.invalidBackup }

        var central = [CentralEntry]()
        var names = Set<String>()
        var ranges = [Range<Int>]()
        for _ in 0..<count {
            guard try u32(cursor) == Int(centralSignature) else { throw BackupArchiveError.invalidBackup }
            let flags = try u16(cursor + 8)
            let method = try u16(cursor + 10)
            let crc = try u32(cursor + 16)
            let compressedSize = try u32(cursor + 20)
            let size = try u32(cursor + 24)
            let nameLength = try u16(cursor + 28)
            let extraLength = try u16(cursor + 30)
            let commentLength = try u16(cursor + 32)
            let localOffset = try u32(cursor + 42)
            guard cursor + 46 + nameLength <= bytes.count else { throw BackupArchiveError.invalidBackup }
            let nameBytes = bytes[(cursor + 46)..<(cursor + 46 + nameLength)]
            guard let name = String(data: Data(nameBytes), encoding: .utf8) else { throw BackupArchiveError.invalidBackup }
            cursor += 46 + nameLength + extraLength + commentLength

            guard flags & 0x01 == 0, method == 0 || method == 8,
                  size != 0xFFFF_FFFF, compressedSize != 0xFFFF_FFFF,
                  try u32(localOffset) == Int(localSignature), names.insert(name).inserted
            else { throw BackupArchiveError.invalidBackup }
            let localNameLength = try u16(localOffset + 26)
            guard localNameLength == nameLength, localOffset + 30 + nameLength <= bytes.count,
                  bytes[(localOffset + 30)..<(localOffset + 30 + nameLength)].elementsEqual(nameBytes)
            else { throw BackupArchiveError.invalidBackup }
            let start = localOffset + 30 + localNameLength + (try u16(localOffset + 28))
            let finish = start + compressedSize
            guard finish <= centralStart else { throw BackupArchiveError.invalidBackup }
            ranges.append(localOffset..<finish)
            central.append(CentralEntry(
                name: name, method: method, crc: crc, compressedSize: compressedSize, size: size, start: start))
        }
        let ordered = ranges.sorted { $0.lowerBound < $1.lowerBound }
        for (previous, next) in zip(ordered, ordered.dropFirst()) where previous.upperBound > next.lowerBound {
            throw BackupArchiveError.invalidBackup
        }

        var result = [String: Data]()
        var inflatedTotal = 0
        for entry in central where expectedEntries.contains(entry.name) {
            guard entry.size <= maxEntryBytes - inflatedTotal else { throw BackupArchiveError.invalidBackup }
            let stored = Data(bytes[entry.start..<(entry.start + entry.compressedSize)])
            let data: Data
            if entry.method == 0 {
                data = stored
            } else {
                do {
                    data = entry.size == 0 ? Data() : try Gzip.rawInflate(stored, maxOutputBytes: entry.size)
                } catch {
                    throw BackupArchiveError.invalidBackup
                }
            }
            guard data.count == entry.size, Int(Gzip.crc32(data)) == entry.crc else {
                throw BackupArchiveError.invalidBackup
            }
            inflatedTotal += data.count
            result[entry.name] = data
        }
        return result
    }
}

private extension Data {
    mutating func appendLE(_ value: UInt16) {
        append(contentsOf: [UInt8(value & 0xFF), UInt8(value >> 8)])
    }

    mutating func appendLE(_ value: UInt32) {
        append(contentsOf: (0..<4).map { UInt8((value >> (8 * UInt32($0))) & 0xFF) })
    }
}
