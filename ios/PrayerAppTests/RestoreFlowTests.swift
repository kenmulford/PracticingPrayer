import Foundation
import GRDB
import os
import PrayerKit
import Testing

@testable import PrayerApp

let repoRoot = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
private let passphrase = "correct horse battery"
private let mauiBackup = repoRoot.appendingPathComponent("contracts/backup/maui-made.pcrd")

nonisolated func setImmutable(_ immutable: Bool, _ path: String) throws {
    try FileManager.default.setAttributes([.immutable: immutable], ofItemAtPath: path)
}

/// Lets a test change what the open step does for the first open after it is armed.
nonisolated final class OpenScript: Sendable {
    private struct State {
        var armed: (@Sendable (String) throws -> Void)?
        var opens = 0
    }

    private let state = OSAllocatedUnfairLock(initialState: State())

    var opens: Int { state.withLock { $0.opens } }

    func arm(_ action: @escaping @Sendable (String) throws -> Void) {
        state.withLock { $0.armed = action }
    }

    var step: AppServices.OpenStep {
        { path in
            let action = self.state.withLock { state in
                state.opens += 1
                defer { state.armed = nil }
                return state.armed
            }
            try action?(path)
            return try AppServices.openPrepared(path: path)
        }
    }
}

private struct Harness {
    let directory: URL
    let services: AppServices
    let flow: RestoreFlow
    let announcements = RecordedAnnouncements()

    var live: URL { directory.appendingPathComponent("live.db") }
    var leftover: URL { directory.appendingPathComponent("prayer_app_backup.tmp") }
    var preparedCopy: URL { directory.appendingPathComponent("prayer_app_restore.db") }

    init(
        openStep: @escaping AppServices.OpenStep = { try AppServices.openPrepared(path: $0) },
        freeSpace: @escaping @Sendable (URL) -> Int64? = { RestoreFlow.availableCapacity(in: $0) }
    ) async throws {
        directory = FileManager.default.temporaryDirectory
            .appendingPathComponent("RestoreFlowTests-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        let live = directory.appendingPathComponent("live.db")
        try FileManager.default.copyItem(at: repoRoot.appendingPathComponent("contracts/db/fresh-install.db"), to: live)
        services = AppServices(databasePath: live.path, openStep: openStep)
        await services.open()
        let announcements = announcements
        flow = RestoreFlow(
            services: services, importDirectory: directory.appendingPathComponent("imports"), freeSpace: freeSpace,
            announce: { announcements.record($0) })
    }

    func fixtureCopy(_ name: String) throws -> URL {
        let copy = directory.appendingPathComponent("\(UUID().uuidString).db")
        try FileManager.default.copyItem(at: repoRoot.appendingPathComponent("contracts/db/\(name)"), to: copy)
        return copy
    }

    func execute(_ sql: String, on url: URL) throws {
        let database = try PrayerDatabase(path: url.path)
        try database.dbQueue.write { db in try db.execute(sql: sql) }
        try database.close()
    }

    func backup(of database: URL, confidential: Data? = nil) throws -> URL {
        try BackupArchive.export(
            databaseURL: database, confidential: confidential,
            to: directory.appendingPathComponent("exports-\(UUID().uuidString)"))
    }

    func protectedExport() throws -> URL {
        let source = try fixtureCopy("long-upgraded.db")
        try execute("UPDATE PrayerCard SET ProtectionMode = 1 WHERE Id = 2", on: source)
        let database = try PrayerDatabase(path: source.path)
        defer { try? database.close() }
        return try BackupExporter.export(
            database: database, passphrase: passphrase, to: directory.appendingPathComponent("exports"))
    }

    func backup(protectedPart: Data) throws -> URL {
        try backup(of: fixtureCopy("long-upgraded.db"), confidential: protectedPart)
    }

    // Enough key rounds that the check is still running while a second restore gets to its sheet.
    func slowProtectedExport() throws -> URL {
        let empty = ConfidentialExportPayload(cards: [], prayers: [], interactions: [], tagJunctions: [])
        return try backup(
            protectedPart: ConfidentialBackupCrypto.encrypt(
                empty.toJSON(), passphrase: passphrase, iterations: 3_000_000))
    }

    func startCheck(_ attempt: String = passphrase) async throws -> Task<Void, Never> {
        let check = Task { await flow.check(passphrase: attempt) }
        while !flow.isChecking, flow.isPromptingPassphrase { await Task.yield() }
        try #require(flow.isChecking)
        return check
    }

    func hasCard(_ id: Int64) throws -> Bool {
        try services.database.dbQueue.read { db in
            try Int.fetchOne(db, sql: "SELECT COUNT(*) FROM PrayerCard WHERE Id = ?", arguments: [id]) == 1
        }
    }

    func markOriginalData() throws {
        try services.database.dbQueue.write { db in
            try db.execute(sql: "UPDATE PrayerCard SET Title = 'Original' WHERE Id = 1")
        }
    }

    func cardOneTitle() throws -> String? {
        try services.database.dbQueue.read { db in
            try String.fetchOne(db, sql: "SELECT Title FROM PrayerCard WHERE Id = 1")
        }
    }

    // An unfinalized statement makes `close()` throw.
    func holdStatement() throws -> Any {
        try services.database.dbQueue.read { db -> Any in
            try db.makeStatement(sql: "SELECT * FROM PrayerCard")
        }
    }

    func exists(_ url: URL) -> Bool {
        FileManager.default.fileExists(atPath: url.path)
    }

    func expectOriginalDataUntouched(generation: Int) throws {
        try #require(services.phase == .open)
        #expect(services.databaseGeneration == generation)
        #expect(try cardOneTitle() == "Original")
        #expect(!exists(preparedCopy))
        #expect(!exists(leftover))
        #expect(flow.phase == .idle)
    }
}

@Suite struct RestoreFlowTests {
    @Test func invalidFileFailsBeforeSwap() async throws {
        let harness = try await Harness()
        let bad = harness.directory.appendingPathComponent("bad.pcrd")
        try Data("not a backup".utf8).write(to: bad)
        let generation = harness.services.databaseGeneration

        await harness.flow.picked(.success(bad))

        #expect(harness.flow.failure == .invalidBackup)
        #expect(harness.flow.phase == .idle)
        #expect(harness.services.databaseGeneration == generation)
    }

    @Test(arguments: [
        "DROP TABLE PrayerTag; CREATE TABLE PrayerTag (Id integer primary key, Name varchar(100))",
        "DROP TABLE UserColor; CREATE TABLE UserColor (Id integer primary key)",
    ])
    func `Backup that cannot open keeps the original cards`(damage: String) async throws {
        let harness = try await Harness()
        try harness.markOriginalData()
        let source = try harness.fixtureCopy("long-upgraded.db")
        try harness.execute(damage, on: source)
        let archive = try harness.backup(of: source)
        #expect(throws: (any Error).self) { try AppServices.openPrepared(path: source.path) }
        let generation = harness.services.databaseGeneration

        await harness.flow.picked(.success(archive))

        try harness.expectOriginalDataUntouched(generation: generation)
    }

    @Test func `Rejected backup changes nothing`() async throws {
        let harness = try await Harness()
        try harness.markOriginalData()
        let source = try harness.fixtureCopy("long-upgraded.db")
        try harness.execute("DROP TABLE PrayerRequest", on: source)
        let generation = harness.services.databaseGeneration

        await harness.flow.picked(.success(try harness.backup(of: source)))

        try harness.expectOriginalDataUntouched(generation: generation)
        #expect(harness.flow.failure == .invalidBackup)
        #expect(harness.services.restoreFailure == nil)
        #expect(harness.services.restoreCompletion == nil)
    }

    @Test(arguments: [0, nil] as [Int64?])
    func `Too little storage stops before the swap`(available: Int64?) async throws {
        let harness = try await Harness(freeSpace: { _ in available })
        try harness.markOriginalData()
        let generation = harness.services.databaseGeneration

        await harness.flow.picked(.success(mauiBackup))

        try harness.expectOriginalDataUntouched(generation: generation)
        #expect(harness.services.restoreFailure == .insufficientStorage)
        #expect(harness.services.restoreFailure.map { String(localized: $0.message) }
            == "Your data wasn't changed. Free up some storage, then try again.")
        #expect(harness.services.restoreCompletion == nil)
        #expect(harness.flow.failure == nil)
    }

    // A get-back started meanwhile would share the restore copy.
    @Test func `A restore is busy while its file is read`() async throws {
        let harness = try await Harness()
        let picked = Task { await harness.flow.picked(.success(mauiBackup)) }
        await Task.yield()

        #expect(harness.flow.isBusy)
        await picked.value
    }

    @Test func `Restoring covers the prepare step`() async throws {
        let harness = try await Harness(freeSpace: { _ in
            Thread.sleep(forTimeInterval: 0.5)
            return 0
        })

        let restore = Task { await harness.flow.picked(.success(mauiBackup)) }
        try await Task.sleep(for: .milliseconds(150))

        #expect(harness.services.phase == .restoring)
        await restore.value
        #expect(harness.services.phase == .open)
    }

    @Test func `Failed close keeps the database open`() async throws {
        let harness = try await Harness()
        try harness.markOriginalData()
        let live = harness.services.database
        let statement = try harness.holdStatement()
        let generation = harness.services.databaseGeneration

        await harness.flow.picked(.success(mauiBackup))

        try withExtendedLifetime(statement) {
            try harness.expectOriginalDataUntouched(generation: generation)
            #expect(harness.services.database === live)
            #expect(harness.services.restoreFailure == .general)
            #expect(harness.services.restoreFailure.map { String(localized: $0.message) }
                == "Your data wasn't changed. Restart the app and try again.")
        }
    }

    @Test func confidentialArchiveAsksPassphrase() async throws {
        let harness = try await Harness()
        await harness.flow.picked(.success(try harness.protectedExport()))
        #expect(harness.flow.phase == .promptingPassphrase)
        #expect(harness.flow.isBusy)
    }

    @Test func validArchiveRestores() async throws {
        let harness = try await Harness()
        try harness.markOriginalData()
        let generation = harness.services.databaseGeneration
        await harness.flow.picked(.success(mauiBackup))
        #expect(harness.flow.phase == .idle)
        #expect(harness.flow.failure == nil)
        try #require(harness.services.phase == .open)
        #expect(harness.services.databaseGeneration == generation + 1)
        #expect(harness.services.restoreFailure == nil)
        #expect(harness.services.restoreCompletion == .everything)
        #expect(harness.services.restoreCompletion.map { String(localized: $0.message) }
            == "Everything in this backup was restored.")
        #expect(try harness.cardOneTitle() != "Original")
        #expect(!harness.exists(harness.preparedCopy))
        #expect(!harness.exists(harness.leftover))
    }

    @Test func `Finish that fails still restores`() async throws {
        let script = OpenScript()
        let harness = try await Harness(openStep: script.step)
        try harness.markOriginalData()
        let leftover = harness.leftover.path
        script.arm { _ in try setImmutable(true, leftover) }
        defer { try? setImmutable(false, leftover) }

        await harness.flow.picked(.success(mauiBackup))

        try #require(harness.services.phase == .open)
        #expect(harness.services.restoreFailure == nil)
        #expect(try harness.cardOneTitle() != "Original")
        #expect(harness.exists(harness.leftover))
    }

    @Test func `A failed swap resets on the original data`() async throws {
        let harness = try await Harness()
        try harness.markOriginalData()
        await harness.flow.picked(.success(try harness.protectedExport()))
        // A leftover that can't be renamed makes the swap throw, after the live database has closed.
        try Data().write(to: harness.leftover)
        try setImmutable(true, harness.leftover.path)
        defer { try? setImmutable(false, harness.leftover.path) }
        let generation = harness.services.databaseGeneration

        await harness.flow.restore()

        try #require(harness.services.phase == .open)
        #expect(harness.services.databaseGeneration == generation + 1)
        #expect(try harness.cardOneTitle() == "Original")
        #expect(harness.services.restoreFailure == .general)
        #expect(harness.services.restoreCompletion == nil)
        #expect(!harness.exists(harness.preparedCopy))
        #expect(harness.flow.phase == .idle)
    }

    @Test func `Failed open puts the old data back`() async throws {
        let script = OpenScript()
        let harness = try await Harness(openStep: script.step)
        try harness.markOriginalData()
        script.arm { _ in throw CocoaError(.fileReadCorruptFile) }
        let generation = harness.services.databaseGeneration

        await harness.flow.picked(.success(mauiBackup))

        try #require(harness.services.phase == .open)
        #expect(try harness.cardOneTitle() == "Original")
        #expect(harness.services.databaseGeneration == generation + 1)
        #expect(harness.services.restoreFailure == .general)
        #expect(!harness.exists(harness.leftover))
        #expect(harness.flow.phase == .idle)
    }

    @Test func `Failed put-back keeps the old file for the next open`() async throws {
        let script = OpenScript()
        let harness = try await Harness(openStep: script.step)
        try harness.markOriginalData()
        // A locked directory in the restored database's place can't be removed, so the put-back fails.
        script.arm { path in
            try FileManager.default.removeItem(atPath: path)
            try FileManager.default.createDirectory(atPath: path, withIntermediateDirectories: false)
            try setImmutable(true, path)
            throw CocoaError(.fileReadCorruptFile)
        }
        defer { try? setImmutable(false, harness.live.path) }
        let generation = harness.services.databaseGeneration
        let opens = script.opens

        await harness.flow.picked(.success(mauiBackup))

        #expect(harness.services.phase == .failed)
        #expect(harness.services.databaseGeneration == generation + 1)
        #expect(harness.services.restoreFailure == .general)
        #expect(harness.exists(harness.leftover))
        #expect(script.opens == opens + 1)

        try setImmutable(false, harness.live.path)
        try FileManager.default.removeItem(at: harness.live)
        await harness.services.open()

        try #require(harness.services.phase == .open)
        #expect(try harness.cardOneTitle() == "Original")
        #expect(!harness.exists(harness.leftover))
    }

    @Test func `Nothing staged does not reset`() async throws {
        let harness = try await Harness()
        let generation = harness.services.databaseGeneration

        harness.flow.start()
        harness.flow.cancel()
        await harness.flow.picked(.failure(CocoaError(.userCancelled)))
        await harness.flow.restore()

        #expect(harness.services.databaseGeneration == generation)
        #expect(harness.services.phase == .open)
        #expect(!harness.exists(harness.preparedCopy))
        #expect(harness.flow.phase == .idle)
        #expect(harness.flow.failure == nil)
    }

    @Test func `Restore without protected cards reports them left out`() async throws {
        let harness = try await Harness()
        try harness.markOriginalData()
        let generation = harness.services.databaseGeneration
        await harness.flow.picked(.success(try harness.protectedExport()))

        harness.flow.restoreWithoutProtected()
        #expect(!harness.flow.isPromptingPassphrase)
        #expect(harness.flow.isBusy)
        #expect(harness.services.databaseGeneration == generation)
        await harness.flow.passphraseSheetDismissed()

        #expect(harness.services.databaseGeneration == generation + 1)
        #expect(try harness.cardOneTitle() != "Original")
        #expect(try harness.hasCard(2) == false)
        #expect(harness.services.restoreCompletion == .protectedCardsLeftOut)
        #expect(harness.services.restoreCompletion.map { String(localized: $0.message) }
            == "The protected cards in this backup weren't restored. To include them, restore it again with the passphrase.")
        #expect(harness.flow.failure == nil)
        #expect(harness.flow.phase == .idle)
    }

    @Test func `Wrong passphrase replaces nothing and a right one then restores everything`() async throws {
        let harness = try await Harness()
        try harness.markOriginalData()
        let generation = harness.services.databaseGeneration
        await harness.flow.picked(.success(try harness.protectedExport()))

        await harness.flow.check(passphrase: "not the right passphrase")

        #expect(harness.flow.isWrongPassphrase)
        #expect(harness.flow.isPromptingPassphrase)
        #expect(!harness.flow.isChecking)
        #expect(harness.services.databaseGeneration == generation)
        #expect(try harness.cardOneTitle() == "Original")
        let refusal = "That passphrase isn't right. Nothing was replaced. Try again."
        #expect(harness.announcements.messages == [refusal])

        await harness.flow.check(passphrase: "still not the passphrase")
        #expect(harness.announcements.messages == [refusal, refusal])

        await harness.flow.check(passphrase: passphrase)
        await harness.flow.passphraseSheetDismissed()

        #expect(harness.services.databaseGeneration == generation + 1)
        #expect(try harness.hasCard(2))
        #expect(harness.services.restoreCompletion == .everything)
        #expect(harness.announcements.messages == [refusal, refusal])
    }

    enum Drop: CaseIterable { case close, swipe, newerRestore }

    @Test(arguments: Drop.allCases)
    func `A dropped check announces nothing`(drop: Drop) async throws {
        let harness = try await Harness()
        await harness.flow.picked(.success(try harness.slowProtectedExport()))
        let check = try await harness.startCheck("not the right passphrase")

        switch drop {
        case .close:
            harness.flow.cancel()
        case .swipe:
            harness.flow.isPromptingPassphrase = false
        case .newerRestore:
            harness.flow.cancel()
            await harness.flow.picked(.success(try harness.protectedExport()))
            try #require(harness.flow.isPromptingPassphrase)
        }
        await check.value

        #expect(harness.announcements.messages.isEmpty)
    }

    @Test(arguments: [false, true])
    func `Closing the sheet replaces nothing`(swiped: Bool) async throws {
        let harness = try await Harness()
        try harness.markOriginalData()
        let generation = harness.services.databaseGeneration
        await harness.flow.picked(.success(try harness.protectedExport()))

        if swiped {
            harness.flow.isPromptingPassphrase = false
        } else {
            harness.flow.cancel()
        }
        await harness.flow.passphraseSheetDismissed()

        try harness.expectOriginalDataUntouched(generation: generation)
        #expect(!harness.flow.isBusy)
        #expect(harness.flow.failure == nil)
        #expect(harness.services.restoreCompletion == nil)
    }

    @Test func `Late sheet dismissal keeps a new restore`() async throws {
        let harness = try await Harness()
        await harness.flow.picked(.success(try harness.protectedExport()))
        harness.flow.cancel()
        harness.flow.start()

        await harness.flow.passphraseSheetDismissed()

        #expect(harness.flow.phase == .confirming)
    }

    @Test func `Check that ends after X restores nothing`() async throws {
        let harness = try await Harness()
        try harness.markOriginalData()
        let generation = harness.services.databaseGeneration
        await harness.flow.picked(.success(try harness.protectedExport()))
        let check = try await harness.startCheck()

        harness.flow.cancel()
        #expect(!harness.flow.isChecking)
        await check.value
        await harness.flow.passphraseSheetDismissed()

        try harness.expectOriginalDataUntouched(generation: generation)
        #expect(harness.services.restoreCompletion == nil)
    }

    @Test func `Check from a closed sheet leaves a new restore alone`() async throws {
        let harness = try await Harness()
        try harness.markOriginalData()
        let generation = harness.services.databaseGeneration
        await harness.flow.picked(.success(try harness.slowProtectedExport()))
        let oldCheck = try await harness.startCheck()
        harness.flow.cancel()
        await harness.flow.picked(.success(try harness.protectedExport()))
        try #require(harness.flow.isPromptingPassphrase)

        await oldCheck.value

        #expect(harness.flow.isPromptingPassphrase)
        #expect(!harness.flow.isWrongPassphrase)
        #expect(harness.services.databaseGeneration == generation)
        #expect(try harness.cardOneTitle() == "Original")
    }

    @Test(arguments: [false, true])
    func `Damaged protected part replaces nothing`(decrypts: Bool) async throws {
        let harness = try await Harness()
        try harness.markOriginalData()
        let generation = harness.services.databaseGeneration
        let damaged = decrypts
            ? try ConfidentialBackupCrypto.encrypt("not a payload", passphrase: passphrase)
            : Data([1, 2, 3])
        await harness.flow.picked(.success(try harness.backup(protectedPart: damaged)))

        await harness.flow.check(passphrase: passphrase)

        #expect(!harness.flow.isPromptingPassphrase)
        #expect(!harness.flow.isWrongPassphrase)
        #expect(harness.announcements.messages.isEmpty)
        // The alert waits for the sheet to close.
        #expect(harness.flow.failure == nil)
        await harness.flow.passphraseSheetDismissed()

        #expect(harness.flow.failure == .invalidBackup)
        try harness.expectOriginalDataUntouched(generation: generation)
        #expect(harness.services.restoreCompletion == nil)
    }

    @Test func `OK clears the restore result`() async throws {
        let harness = try await Harness()
        await harness.flow.picked(.success(mauiBackup))
        #expect(harness.services.showsRestoreCompletion)
        #expect(harness.services.isShowingRestoreResult)

        harness.services.showsRestoreCompletion = false

        #expect(harness.services.restoreCompletion == nil)
        #expect(!harness.services.isShowingRestoreResult)
        harness.services.restoreFailure = .general
        #expect(harness.services.showsRestoreFailure)
        #expect(harness.services.isShowingRestoreResult)

        harness.services.showsRestoreFailure = false

        #expect(harness.services.restoreFailure == nil)
        #expect(!harness.services.isShowingRestoreResult)
    }

    @Test func `Protected cards that cannot be added are reported`() async throws {
        let harness = try await Harness()
        try harness.markOriginalData()
        // Prayer 1 is already in the backup, so the insert fails after card 900 went in.
        let ticks: Int64 = 638_000_000_000_000_000
        let card = PrayerCardRecord(
            id: 900, title: "Protected card", canNotify: false, prayerFrequency: .daily, isAnswered: false,
            isFavorite: false, isSystem: false, isImported: false, protectionMode: .lockedVisible, boxId: 0,
            preArchiveBoxId: nil, systemKey: nil, createdAtTicks: ticks, updatedAtTicks: ticks)
        let prayer = PrayerRequestRecord(
            id: 1, prayerCardId: 900, title: "Protected prayer", details: nil, canNotify: false,
            prayerFrequency: .daily, isAnswered: false, answeredAtTicks: nil, notifyHour: 9, notifyMinute: 0,
            notifyDayOfWeek: -1, notifyDayOfMonth: -1, notifyDateTicks: nil, isImported: false,
            createdAtTicks: ticks, updatedAtTicks: ticks)
        let payload = ConfidentialExportPayload(cards: [card], prayers: [prayer], interactions: [], tagJunctions: [])
        let archive = try harness.backup(
            protectedPart: ConfidentialBackupCrypto.encrypt(payload.toJSON(), passphrase: passphrase))

        await harness.flow.picked(.success(archive))
        await harness.flow.check(passphrase: passphrase)
        await harness.flow.passphraseSheetDismissed()

        #expect(harness.services.restoreCompletion == .protectedCardsNotAdded)
        #expect(harness.services.restoreCompletion.map { String(localized: $0.message) }
            == "Your passphrase is correct, but the protected cards couldn't be restored. "
            + "Everything else was restored. Keep this backup file.")
        #expect(harness.services.restoreFailure == nil)
        #expect(try harness.cardOneTitle() != "Original")
        #expect(try harness.hasCard(2))
        #expect(try harness.hasCard(900) == false)
    }

    @Test func `A swap holds the restoring phase`() async throws {
        let script = OpenScript()
        let harness = try await Harness(openStep: script.step)
        let services = harness.services
        let copy = try harness.fixtureCopy("fresh-install.db")
        script.arm { _ in Thread.sleep(forTimeInterval: 0.5) }

        let swap = Task { try await services.replaceDatabase(with: copy) }
        try await Task.sleep(for: .milliseconds(150))

        #expect(services.phase == .restoring)
        try await swap.value
        #expect(services.phase == .open)
    }

    @Test func correctPassphraseRestoresConfidential() async throws {
        let harness = try await Harness()
        await harness.flow.picked(.success(try harness.protectedExport()))
        await harness.flow.check(passphrase: passphrase)
        // SwiftUI may write false back for a close the flow started, which must not cancel.
        harness.flow.isPromptingPassphrase = false
        await harness.flow.passphraseSheetDismissed()
        #expect(try harness.hasCard(2))
        #expect(harness.flow.failure == nil)
        #expect(harness.services.restoreCompletion == .everything)
    }
}
