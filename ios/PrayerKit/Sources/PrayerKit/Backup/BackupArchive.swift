import Foundation
import GRDB

public enum BackupArchiveError: Error, Equatable {
    case invalidBackup
    case insufficientStorage
    case putBackFailed
}

public struct BackupRestoreResult: Equatable, Sendable {
    public let confidentialPayload: Data?
}

public struct BackupSwap: Equatable, Sendable {
    let databaseURL: URL
    /// Nil when there was no live database.
    let oldURL: URL?
}

public struct BackupPrepareResult: Equatable, Sendable {
    public let copyURL: URL
    public let protectedCardsLeftOut: Bool
}

public struct BackupInspection: Equatable, Sendable {
    public let confidentialPayload: Data?
}

public enum LeftoverRecovery: Equatable, Sendable {
    case noLeftover
    case putBack
    case keptBoth
    case currentUnreadable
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

    /// The caller has closed the live database. It is replaced only once `upkeep` has run on the
    /// restored one.
    public static func restore(
        archiveURL: URL,
        databaseURL: URL,
        upkeep: (PrayerDatabase) throws -> Void = { try SchemaUpkeep.run(on: $0) }
    ) throws -> BackupRestoreResult {
        let inspection = try inspect(archiveURL: archiveURL)
        // This signature carries no free-space figure; a full disk still fails the write of the copy.
        let prepared = try prepare(archiveURL: archiveURL, databaseURL: databaseURL, availableBytes: .max)
        let swap = try swapIn(preparedURL: prepared.copyURL, databaseURL: databaseURL)
        do {
            let restored = try PrayerDatabase(path: databaseURL.path)
            defer { try? restored.close() }
            try upkeep(restored)
            try restored.close()
        } catch {
            try putBack(swap)
            throw error
        }
        finish(swap)
        return BackupRestoreResult(confidentialPayload: inspection.confidentialPayload)
    }

    // MARK: Swap

    /// Puts the closed copy at `databaseURL` and keeps the old file until `finish` or `putBack`.
    /// The caller has closed the live database. On a throw the copy is removed.
    public static func swapIn(preparedURL: URL, databaseURL: URL) throws -> BackupSwap {
        let fileManager = FileManager.default
        let backupURL = leftoverURL(beside: databaseURL)
        do {
            // A leftover can be the only copy of someone's data.
            if fileManager.fileExists(atPath: backupURL.path) { _ = try moveToKeptName(backupURL) }
            try foldSidecars(into: databaseURL)
            let oldURL = fileManager.fileExists(atPath: databaseURL.path) ? backupURL : nil
            if let oldURL { try fileManager.moveItem(at: databaseURL, to: oldURL) }
            let swap = BackupSwap(databaseURL: databaseURL, oldURL: oldURL)
            do {
                try fileManager.moveItem(at: preparedURL, to: databaseURL)
            } catch {
                if oldURL != nil { try putBack(swap) }
                throw error
            }
            return swap
        } catch {
            removeDatabaseFiles(at: preparedURL)
            throw error
        }
    }

    /// Removes the old file. Call it once the restored database has opened.
    public static func finish(_ swap: BackupSwap) {
        if let oldURL = swap.oldURL { try? FileManager.default.removeItem(at: oldURL) }
    }

    /// Ends a get-back, which keeps the old file under a kept name. A rename that fails leaves the file
    /// as a leftover, which the next launch or swap keeps.
    public static func finishKeeping(_ swap: BackupSwap) {
        if let oldURL = swap.oldURL { _ = try? moveToKeptName(oldURL) }
    }

    /// Removes the restored database, which the caller has closed, and returns the old file to its
    /// place. When the move fails the database path stays empty and the old file keeps its name.
    public static func putBack(_ swap: BackupSwap) throws {
        let fileManager = FileManager.default
        do {
            if let oldURL = swap.oldURL, !fileManager.fileExists(atPath: oldURL.path) {
                throw BackupArchiveError.putBackFailed
            }
            // A journal left by the restored database would be replayed into the old one.
            for suffix in ["-journal", "-wal", "-shm", ""] {
                let path = swap.databaseURL.path + suffix
                if fileManager.fileExists(atPath: path) { try fileManager.removeItem(atPath: path) }
            }
            if let oldURL = swap.oldURL { try fileManager.moveItem(at: oldURL, to: swap.databaseURL) }
        } catch {
            throw BackupArchiveError.putBackFailed
        }
    }

    /// Only the main file of a closed database moves. A -wal or journal left at its path would be replayed
    /// into the file that takes its place, so SQLite first writes what they hold into the main file.
    private static func foldSidecars(into url: URL) throws {
        let fileManager = FileManager.default
        let sidecars = ["-journal", "-wal", "-shm"].map { url.path + $0 }
        guard fileManager.fileExists(atPath: url.path), sidecars.contains(where: fileManager.fileExists) else { return }
        let database = try PrayerDatabase(path: url.path)
        do {
            try database.dbQueue.writeWithoutTransaction { db in
                // SQLite answers with the mode in force, which stays the old one when it can't switch.
                guard try String.fetchOne(db, sql: "PRAGMA journal_mode = DELETE") == "delete" else {
                    throw DatabaseError(resultCode: .SQLITE_BUSY)
                }
            }
        } catch {
            try? database.close()
            throw error
        }
        try database.close()
        for path in sidecars where fileManager.fileExists(atPath: path) { try fileManager.removeItem(atPath: path) }
    }

    static let keptPrefix = "prayer_app_kept_"

    static func moveToKeptName(_ url: URL) throws -> URL {
        let kept = url.deletingLastPathComponent()
            .appendingPathComponent("\(keptPrefix)\(UUID().uuidString).db")
        try FileManager.default.moveItem(at: url, to: kept)
        return kept
    }

    private static func leftoverURL(beside databaseURL: URL) -> URL {
        databaseURL.deletingLastPathComponent().appendingPathComponent(backupName)
    }

    // MARK: Launch recovery

    /// Run before anything opens or creates the database. A leftover replaces the current database
    /// only when that is missing, or holds nothing the person added while the leftover does.
    public static func recoverLeftover(databaseURL: URL) throws -> LeftoverRecovery {
        let fileManager = FileManager.default
        let leftover = leftoverURL(beside: databaseURL)
        guard fileManager.fileExists(atPath: leftover.path) else { return .noLeftover }
        let hasCurrent = fileManager.fileExists(atPath: databaseURL.path)
        if hasCurrent {
            guard let currentHoldsContent = try holdsAddedContent(at: databaseURL) else { return .currentUnreadable }
            if currentHoldsContent { return .keptBoth }
            guard try holdsAddedContent(at: leftover, checkingIntegrity: true) == true else { return .keptBoth }
        }
        do {
            // A stop between the two moves leaves no database, so the next run puts the leftover back.
            if hasCurrent {
                try foldSidecars(into: databaseURL)
                _ = try moveToKeptName(databaseURL)
            }
            try fileManager.moveItem(at: leftover, to: databaseURL)
        } catch {
            throw BackupArchiveError.putBackFailed
        }
        return .putBack
    }

    /// Sets a leftover aside so that no later run puts it back. Run it only after `keptBoth`, once
    /// the current database has opened.
    public static func keepLeftover(databaseURL: URL) throws {
        let leftover = leftoverURL(beside: databaseURL)
        if FileManager.default.fileExists(atPath: leftover.path) { _ = try moveToKeptName(leftover) }
    }

    /// Nil when the file can't be opened or read. A failed close throws, because no file may move
    /// under an open connection.
    private static func holdsAddedContent(at url: URL, checkingIntegrity: Bool = false) throws -> Bool? {
        guard let database = try? PrayerDatabase(path: url.path) else { return nil }
        let holds = try? database.dbQueue.read { db -> Bool in
            if checkingIntegrity, try String.fetchAll(db, sql: "PRAGMA integrity_check") != ["ok"] {
                throw BackupArchiveError.invalidBackup
            }
            // No upkeep has run yet, so a table or its IsSystem column can be missing.
            let prayers = PrayerRequestRecord.databaseTableName
            if try db.tableExists(prayers), try Row.fetchOne(db, sql: "SELECT 1 FROM \(prayers)") != nil {
                return true
            }
            for table in [PrayerCardRecord.databaseTableName, CardBoxRecord.databaseTableName]
            where try db.tableExists(table) {
                let hasFlag = try db.columns(in: table).contains { $0.name == "IsSystem" }
                let filter = hasFlag ? " WHERE IsSystem IS NOT 1" : ""
                if try Row.fetchOne(db, sql: "SELECT 1 FROM \(table)\(filter)") != nil { return true }
            }
            return false
        }
        try database.close()
        return holds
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
        let copyURL = restoreCopyURL(beside: databaseURL)
        // Before the write: SQLite would replay a leftover journal into the new copy.
        removeDatabaseFiles(at: copyURL)
        let parsed = try entries(at: archiveURL)
        guard let database = parsed[databaseEntry] else { throw BackupArchiveError.invalidBackup }
        try requireSpace(forCopyOf: Int64(database.count), beside: databaseURL, availableBytes: availableBytes)

        let leftOut = try checkedCopy(at: copyURL, write: { try database.write(to: copyURL) }, upkeep: upkeep) {
            try !add(confidential, to: $0)
        }
        return BackupPrepareResult(copyURL: copyURL, protectedCardsLeftOut: leftOut)
    }

    /// The same checked copy of a kept database file, which is only read.
    public static func prepare(keptURL: URL, databaseURL: URL, availableBytes: Int64) throws -> URL {
        let copyURL = restoreCopyURL(beside: databaseURL)
        removeDatabaseFiles(at: copyURL)
        let attributes = try FileManager.default.attributesOfItem(atPath: keptURL.path)
        try requireSpace(
            forCopyOf: (attributes[.size] as? NSNumber)?.int64Value ?? 0, beside: databaseURL,
            availableBytes: availableBytes)

        try checkedCopy(at: copyURL, write: { try Data(contentsOf: keptURL).write(to: copyURL) }) { _ in }
        return copyURL
    }

    private static func restoreCopyURL(beside databaseURL: URL) -> URL {
        databaseURL.deletingLastPathComponent().appendingPathComponent(restoreName)
    }

    /// The copy and the current data exist together during the swap.
    private static func requireSpace(forCopyOf size: Int64, beside databaseURL: URL, availableBytes: Int64) throws {
        var required = size
        if FileManager.default.fileExists(atPath: databaseURL.path) {
            let attributes = try FileManager.default.attributesOfItem(atPath: databaseURL.path)
            required += (attributes[.size] as? NSNumber)?.int64Value ?? 0
        }
        guard availableBytes >= required else { throw BackupArchiveError.insufficientStorage }
    }

    /// Has `write` put a database at `copyURL`, checks and upgrades it there, and runs `body` before it
    /// closes. On a throw the copy is removed.
    @discardableResult
    static func checkedCopy<T>(
        at copyURL: URL,
        write: () throws -> Void,
        upkeep: (PrayerDatabase) throws -> Void = BackupArchive.prepareUpkeep,
        body: (PrayerDatabase) throws -> T
    ) throws -> T {
        do {
            try write()
            let copy = try PrayerDatabase(path: copyURL.path)
            do {
                try check(copy)
                // A write-ahead-log file keeps its -wal and -shm after close. Both apps write DELETE.
                try copy.dbQueue.writeWithoutTransaction { try $0.execute(sql: "PRAGMA journal_mode = DELETE") }
                try upkeep(copy)
                try readEveryRow(of: copy)
                let result = try body(copy)
                try copy.close()
                // Apple's SQLite leaves this index behind after a write-ahead log; it holds no data.
                try? FileManager.default.removeItem(atPath: copyURL.path + "-shm")
                return result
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
        try SchemaUpkeep.runAtLaunch(
            on: database,
            failed: { error in
                if fullStorage == nil, isFullStorage(error) { fullStorage = error }
            },
            beforeSeeds: {
                if let fullStorage { throw fullStorage }
            })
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
