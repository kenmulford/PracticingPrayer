import Foundation
import GRDB
import PrayerKit
import Testing

@testable import PrayerApp

private nonisolated let lockCardOne = "UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 1"
private let changed = Date(timeIntervalSince1970: 1_797_772_440)

private func setPermissions(_ permissions: Int, _ url: URL) throws {
    try FileManager.default.setAttributes([.posixPermissions: permissions], ofItemAtPath: url.path)
}

private struct Harness {
    let directory: URL
    let services: AppServices
    let flow: GetBackFlow
    let owner = CountingAuthenticator(.success)
    let announcements = RecordedAnnouncements()

    var live: URL { directory.appendingPathComponent("live.db") }
    var leftover: URL { directory.appendingPathComponent("prayer_app_backup.tmp") }
    var preparedCopy: URL { directory.appendingPathComponent("prayer_app_restore.db") }

    init(
        openStep: @escaping AppServices.OpenStep = { try AppServices.openPrepared(path: $0) },
        freeSpace: @escaping @Sendable (URL) -> Int64? = { RestoreFlow.availableCapacity(in: $0) }
    ) async throws {
        directory = FileManager.default.temporaryDirectory
            .appendingPathComponent("GetBackFlowTests-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        let live = directory.appendingPathComponent("live.db")
        try FileManager.default.copyItem(at: repoRoot.appendingPathComponent("contracts/db/fresh-install.db"), to: live)
        services = AppServices(databasePath: live.path, authenticator: owner, openStep: openStep)
        await services.open()
        let announcements = announcements
        flow = GetBackFlow(services: services, freeSpace: freeSpace, announce: { announcements.record($0) })
        try markCurrent()
    }

    // Apart from the async init, where `write` would be the async one.
    private func markCurrent() throws {
        try services.database.dbQueue.write { db in
            try db.execute(sql: "UPDATE PrayerCard SET Title = 'Current' WHERE Id = 1")
        }
    }

    /// A kept file whose card 1 is named `title`, last changed `age` seconds before `changed`.
    @discardableResult
    func kept(_ title: String = "Earlier", age: TimeInterval = 0, _ sql: String? = nil) throws -> URL {
        let url = directory.appendingPathComponent("prayer_app_kept_\(UUID().uuidString).db")
        try FileManager.default.copyItem(at: repoRoot.appendingPathComponent("contracts/db/long-upgraded.db"), to: url)
        try execute("UPDATE PrayerCard SET Title = '\(title)' WHERE Id = 1", on: url)
        if let sql { try execute(sql, on: url) }
        try FileManager.default.setAttributes(
            [.modificationDate: changed.addingTimeInterval(-age)], ofItemAtPath: url.path)
        return url
    }

    func execute(_ sql: String, on url: URL) throws {
        let database = try PrayerDatabase(path: url.path)
        try database.dbQueue.write { db in try db.execute(sql: sql) }
        try database.close()
    }

    /// The newest kept file, once the flow has read the list.
    func newest() async throws -> KeptDatabase {
        await flow.load()
        return try #require(flow.files?.first)
    }

    func getBack() async throws {
        let file = try await newest()
        flow.start(file)
        await flow.confirm(file)
    }

    func cardOneTitle(at url: URL? = nil) throws -> String? {
        let database = try url.map { try PrayerDatabase(path: $0.path) } ?? services.database
        defer { if url != nil { try? database.close() } }
        return try database.dbQueue.read { db in
            try String.fetchOne(db, sql: "SELECT Title FROM PrayerCard WHERE Id = 1")
        }
    }

    func keptFiles() throws -> [URL] {
        try FileManager.default.contentsOfDirectory(atPath: directory.path)
            .filter { $0.hasPrefix("prayer_app_kept_") }.sorted()
            .map { directory.appendingPathComponent($0) }
    }

    func exists(_ url: URL) -> Bool {
        FileManager.default.fileExists(atPath: url.path)
    }

    func expectNothingChanged(generation: Int, keptFiles count: Int = 1) throws {
        try #require(services.phase == .open)
        #expect(services.databaseGeneration == generation)
        #expect(try cardOneTitle() == "Current")
        #expect(try keptFiles().count == count)
        #expect(!exists(preparedCopy))
        #expect(!exists(leftover))
        #expect(flow.phase == .idle)
        #expect(services.restoreCompletion == nil)
    }
}

@Suite struct GetBackFlowTests {
    @Test func `The list is nil until it is read, and empty with no kept file`() async throws {
        let harness = try await Harness()
        #expect(harness.flow.files == nil)

        await harness.flow.load()

        #expect(harness.flow.files == [])
    }

    @Test func `Getting a kept file back replaces the data and keeps the current data`() async throws {
        let harness = try await Harness()
        let chosen = try harness.kept()
        let before = try Data(contentsOf: chosen)
        let generation = harness.services.databaseGeneration

        try await harness.getBack()

        try #require(harness.services.phase == .open)
        #expect(harness.services.databaseGeneration == generation + 1)
        #expect(try harness.cardOneTitle() == "Earlier")
        #expect(harness.services.restoreFailure == nil)
        #expect(harness.services.restoreCompletion == .earlierData)
        #expect(harness.services.restoreCompletion.map { String(localized: $0.message) }
            == "Your earlier data is back. The data it replaced is listed in Backup & Restore.")
        #expect(try Data(contentsOf: chosen) == before)
        #expect(try FileManager.default.attributesOfItem(atPath: chosen.path)[.modificationDate] as? Date == changed)
        let kept = try harness.keptFiles()
        #expect(kept.count == 2)
        let replaced = try #require(kept.first { $0.lastPathComponent != chosen.lastPathComponent })
        #expect(try harness.cardOneTitle(at: replaced) == "Current")
        #expect(!harness.exists(harness.preparedCopy))
        #expect(!harness.exists(harness.leftover))
        #expect(harness.flow.phase == .idle)
        #expect(harness.announcements.messages == ["Restoring"])
        #expect(harness.owner.calls == 0)
        await harness.flow.load()
        #expect(harness.flow.files?.count == 2)
    }

    @Test func `Cancel changes nothing`() async throws {
        let harness = try await Harness()
        try harness.kept()
        let file = try await harness.newest()
        let generation = harness.services.databaseGeneration

        harness.flow.start(file)
        #expect(harness.flow.confirming == file)
        #expect(harness.flow.isBusy)
        harness.flow.cancel()

        #expect(harness.flow.confirming == nil)
        try harness.expectNothingChanged(generation: generation)
    }

    @Test func `A passed owner check gets the data back and leaves the app locked`() async throws {
        let harness = try await Harness()
        try harness.kept()
        try harness.execute(lockCardOne, on: harness.live)

        try await harness.getBack()

        #expect(harness.owner.calls == 1)
        #expect(!harness.services.confidential.isUnlocked)
        #expect(harness.services.restoreCompletion == .earlierData)
        #expect(try harness.cardOneTitle() == "Earlier")
    }

    @Test func `A failed or cancelled owner check changes nothing and shows no alert`() async throws {
        let harness = try await Harness()
        try harness.kept()
        try harness.execute(lockCardOne, on: harness.live)
        harness.owner.outcome = .failed
        let generation = harness.services.databaseGeneration

        try await harness.getBack()

        #expect(harness.owner.calls == 1)
        #expect(harness.services.restoreFailure == nil)
        #expect(harness.announcements.messages.isEmpty)
        try harness.expectNothingChanged(generation: generation)
    }

    @Test(arguments: [
        lockCardOne,
        "UPDATE PrayerCard SET ProtectionMode = 2 WHERE Id = 2",
        "INSERT INTO CardBox (Name, IsSystem, SortOrder, ProtectAllCards, CardProtectionMode, CreatedAt, UpdatedAt) "
            + "VALUES ('Private', 0, 0, 1, 1, 638000000000000000, 638000000000000000)",
    ])
    func `Protection in any kept file alone asks for the owner check`(sql: String) async throws {
        let harness = try await Harness()
        try harness.kept()
        // Not the file that is chosen.
        try harness.kept("Older", age: 60, sql)
        harness.owner.outcome = .failed
        let generation = harness.services.databaseGeneration

        try await harness.getBack()

        #expect(harness.owner.calls == 1)
        try harness.expectNothingChanged(generation: generation, keptFiles: 2)
    }

    @Test func `An unlocked app is not asked`() async throws {
        let harness = try await Harness()
        try harness.kept("Earlier", lockCardOne)
        #expect(await harness.services.confidential.authenticate(reason: "Open protected card"))

        try await harness.getBack()

        #expect(harness.owner.calls == 1)
        #expect(harness.services.restoreCompletion == .earlierData)
    }

    @Test func `Nothing protected asks for nothing, and a damaged file is not protected`() async throws {
        let harness = try await Harness()
        try harness.kept()
        let damaged = harness.directory.appendingPathComponent("prayer_app_kept_damaged.db")
        try Data("not a database".utf8).write(to: damaged)
        try FileManager.default.setAttributes(
            [.modificationDate: changed.addingTimeInterval(-60)], ofItemAtPath: damaged.path)
        harness.owner.outcome = .passcodeNotSet
        var pinRequests = 0
        harness.services.confidential.pinFallback = {
            pinRequests += 1
            return false
        }

        try await harness.getBack()

        #expect(harness.owner.calls == 0)
        #expect(pinRequests == 0)
        #expect(harness.services.restoreCompletion == .earlierData)
    }

    @Test func `A kept file that can't be read asks for nothing`() async throws {
        let harness = try await Harness()
        let unread = try harness.kept()
        try setPermissions(0, unread)
        defer { try? setPermissions(0o644, unread) }
        let generation = harness.services.databaseGeneration

        try await harness.getBack()

        #expect(harness.flow.files?.first?.reading == .unread)
        #expect(harness.owner.calls == 0)
        #expect(harness.services.restoreFailure == .general)
        try harness.expectNothingChanged(generation: generation)
    }

    @Test func `Current data that can't be read asks for nothing`() async throws {
        let harness = try await Harness()
        try harness.kept()
        try harness.execute("DROP TABLE CardBox", on: harness.live)

        try await harness.getBack()

        #expect(harness.owner.calls == 0)
        #expect(harness.services.restoreCompletion == .earlierData)
    }

    @Test func `A folder that can't be listed asks for nothing`() async throws {
        let harness = try await Harness()
        try harness.kept()
        let file = try await harness.newest()
        // Its files can still be opened and renamed, so only the listing fails.
        try setPermissions(0o300, harness.directory)
        defer { try? setPermissions(0o755, harness.directory) }

        harness.flow.start(file)
        await harness.flow.confirm(file)

        #expect(harness.owner.calls == 0)
        #expect(harness.services.restoreCompletion == .earlierData)
    }

    @Test(arguments: [false, true])
    func `Protection that can be read asks while a kept file can't be`(isInCurrentData: Bool) async throws {
        let harness = try await Harness()
        let unread = try harness.kept()
        try harness.kept("Older", age: 60, isInCurrentData ? nil : lockCardOne)
        if isInCurrentData { try harness.execute(lockCardOne, on: harness.live) }
        try setPermissions(0, unread)
        defer { try? setPermissions(0o644, unread) }
        harness.owner.outcome = .failed
        let generation = harness.services.databaseGeneration

        try await harness.getBack()

        #expect(harness.flow.files?.first?.reading == .unread)
        #expect(harness.owner.calls == 1)
        try harness.expectNothingChanged(generation: generation, keptFiles: 2)
    }

    @Test func `A protected kept file asks while the current data can't be read`() async throws {
        let harness = try await Harness()
        try harness.kept("Earlier", lockCardOne)
        try harness.execute("DROP TABLE CardBox", on: harness.live)
        harness.owner.outcome = .failed
        let generation = harness.services.databaseGeneration

        try await harness.getBack()

        #expect(harness.owner.calls == 1)
        try harness.expectNothingChanged(generation: generation)
    }

    @Test(arguments: [0, nil] as [Int64?])
    func `Too little storage changes nothing`(available: Int64?) async throws {
        let harness = try await Harness(freeSpace: { _ in available })
        try harness.kept()
        let generation = harness.services.databaseGeneration

        try await harness.getBack()

        try harness.expectNothingChanged(generation: generation)
        #expect(harness.services.restoreFailure == .insufficientStorage)
    }

    @Test func `A damaged file changes nothing and another can still be got back`() async throws {
        let harness = try await Harness()
        let damaged = try harness.kept("Damaged", "DROP TABLE PrayerRequest")
        try harness.kept("Older", age: 60)
        let before = try Data(contentsOf: damaged)
        let generation = harness.services.databaseGeneration

        try await harness.getBack()

        try harness.expectNothingChanged(generation: generation, keptFiles: 2)
        #expect(harness.services.restoreFailure == .damagedEarlierData)
        #expect(harness.services.restoreFailure.map { String(localized: $0.message) }
            == "This earlier data is damaged and can't be opened. Your data wasn't changed.")
        #expect(try Data(contentsOf: damaged) == before)

        harness.services.showsRestoreFailure = false
        let older = try #require(harness.flow.files?.last)
        await harness.flow.confirm(older)

        #expect(try harness.cardOneTitle() == "Older")
        #expect(harness.services.restoreCompletion == .earlierData)
    }

    @Test func `A failed open puts the current data back`() async throws {
        let script = OpenScript()
        let harness = try await Harness(openStep: script.step)
        try harness.kept()
        script.arm { _ in throw CocoaError(.fileReadCorruptFile) }
        let generation = harness.services.databaseGeneration

        try await harness.getBack()

        try #require(harness.services.phase == .open)
        #expect(harness.services.databaseGeneration == generation + 1)
        #expect(try harness.cardOneTitle() == "Current")
        #expect(harness.services.restoreFailure == .general)
        #expect(harness.services.restoreCompletion == nil)
        #expect(try harness.keptFiles().count == 1)
        #expect(!harness.exists(harness.leftover))
        #expect(harness.flow.phase == .idle)
    }

    @Test func `A put-back that fails keeps the current data for Try Again`() async throws {
        let script = OpenScript()
        let harness = try await Harness(openStep: script.step)
        try harness.kept()
        // A locked directory in the chosen database's place can't be removed, so the put-back fails.
        script.arm { path in
            try FileManager.default.removeItem(atPath: path)
            try FileManager.default.createDirectory(atPath: path, withIntermediateDirectories: false)
            try setImmutable(true, path)
            throw CocoaError(.fileReadCorruptFile)
        }
        defer { try? setImmutable(false, harness.live.path) }

        try await harness.getBack()

        #expect(harness.services.phase == .failed)
        #expect(harness.services.restoreFailure == .general)
        #expect(try harness.cardOneTitle(at: harness.leftover) == "Current")

        try setImmutable(false, harness.live.path)
        try FileManager.default.removeItem(at: harness.live)
        await harness.services.open()

        try #require(harness.services.phase == .open)
        #expect(try harness.cardOneTitle() == "Current")
        #expect(try harness.keptFiles().count == 1)
    }
}
