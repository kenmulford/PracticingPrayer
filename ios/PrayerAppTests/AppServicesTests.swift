import Foundation
import PrayerKit
import Testing
@testable import PrayerApp

private final class RecordingCenter: ReminderCenter, @unchecked Sendable {
    private let lock = NSLock()
    private var removals = 0
    var removeAllCount: Int { lock.withLock { removals } }

    func removeAllPendingRequests() async { lock.withLock { removals += 1 } }
    func add(_ request: ReminderRequest) async throws {}
}

private func isolatedPreferences() -> AppPreferences {
    AppPreferences(defaults: UserDefaults(suiteName: "AppServicesTests-\(UUID().uuidString)")!)
}

private func tempPath(_ name: String) -> String {
    FileManager.default.temporaryDirectory.appendingPathComponent("AppServicesTests-\(UUID().uuidString)-\(name)").path
}

private let upgradedFixture = URL(fileURLWithPath: #filePath)
    .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    .appendingPathComponent("contracts/db/long-upgraded.db")

@Suite struct AppServicesTests {
    @Test func freshInstallCreatesTheDatabaseAndSeedsBoxes() async throws {
        let path = tempPath("prayer_app.db")
        defer { try? FileManager.default.removeItem(atPath: path) }
        let preferences = isolatedPreferences()
        let services = AppServices(preferences: preferences, databasePath: path, reminderCenter: RecordingCenter())

        await services.open()

        #expect(services.phase == .open)
        let keys = try await services.database.dbQueue.read { try String.fetchAll($0, sql: "SELECT SystemKey FROM CardBox ORDER BY Id") }
        #expect(keys == ["system", "archived"])
        #expect(preferences.archivedFolderId == 2)
    }

    @Test func openRunsSchemaUpkeepOnAnUpgradedDatabase() async throws {
        let path = tempPath("upgraded.db")
        try FileManager.default.copyItem(at: upgradedFixture, to: URL(fileURLWithPath: path))
        defer { try? FileManager.default.removeItem(atPath: path) }
        let services = AppServices(preferences: isolatedPreferences(), databasePath: path, reminderCenter: RecordingCenter())
        await services.open()

        let columns = try await services.database.dbQueue.read { db in try db.columns(in: "PrayerRequest").map(\.name) }
        #expect(columns.contains("NotifyDate"))
        let seeded = try await services.database.dbQueue.read { try Int.fetchOne($0, sql: "SELECT COUNT(*) FROM CardBox WHERE SystemKey = 'archived'") }
        #expect(seeded == 1)
    }

    @Test func openSetsArchivedFolderIdFromTheArchivedBox() async throws {
        let path = tempPath("archived.db")
        try FileManager.default.copyItem(at: upgradedFixture, to: URL(fileURLWithPath: path))
        defer { try? FileManager.default.removeItem(atPath: path) }
        let preferences = isolatedPreferences()
        preferences.archivedFolderId = 0
        let services = AppServices(preferences: preferences, databasePath: path, reminderCenter: RecordingCenter())
        await services.open()

        let id = try await services.database.dbQueue.read { try Int.fetchOne($0, sql: "SELECT Id FROM CardBox WHERE SystemKey = 'archived'") }
        #expect(id != nil)
        #expect(preferences.archivedFolderId == id)
    }

    @Test func reopenRefreshesArchivedFolderId() async throws {
        let folder = try ownFolder()
        defer { try? FileManager.default.removeItem(at: folder) }
        let path = folder.appendingPathComponent("prayer_app.db")
        try FileManager.default.copyItem(at: upgradedFixture, to: path)
        let copy = folder.appendingPathComponent("copy.db")
        try FileManager.default.copyItem(at: upgradedFixture, to: copy)
        let preferences = isolatedPreferences()
        let services = AppServices(preferences: preferences, databasePath: path.path, reminderCenter: RecordingCenter())
        await services.open()
        preferences.archivedFolderId = 0

        try await services.replaceDatabase(with: copy)

        #expect(preferences.archivedFolderId != 0)
    }

    @Test func `Open recovers a leftover when the database is missing`() async throws {
        let folder = try ownFolder()
        defer { try? FileManager.default.removeItem(at: folder) }
        let database = folder.appendingPathComponent("prayer_app.db")
        let leftover = folder.appendingPathComponent("prayer_app_backup.tmp")
        try makeLeftover(at: leftover, title: "Leftover")
        let services = AppServices(
            preferences: isolatedPreferences(), databasePath: database.path, reminderCenter: RecordingCenter())

        await services.open()

        try #require(services.phase == .open)
        #expect(try cardOneTitle(services) == "Leftover")
        #expect(!FileManager.default.fileExists(atPath: leftover.path))
    }

    @Test func `Open fails and creates nothing when a leftover cannot be put back`() async throws {
        let folder = try ownFolder()
        defer { try? FileManager.default.removeItem(at: folder) }
        let database = folder.appendingPathComponent("prayer_app.db")
        let leftover = folder.appendingPathComponent("prayer_app_backup.tmp")
        try makeLeftover(at: leftover, title: "Leftover")
        try FileManager.default.setAttributes([.immutable: true], ofItemAtPath: leftover.path)
        defer { try? FileManager.default.setAttributes([.immutable: false], ofItemAtPath: leftover.path) }
        let services = AppServices(
            preferences: isolatedPreferences(), databasePath: database.path, reminderCenter: RecordingCenter())

        await services.open()

        #expect(services.phase == .failed)
        #expect(!FileManager.default.fileExists(atPath: database.path))
        #expect(FileManager.default.fileExists(atPath: leftover.path))
    }

    @Test(arguments: [false, true])
    func `Open sets aside a kept leftover`(renameFails: Bool) async throws {
        let folder = try ownFolder()
        defer { try? FileManager.default.removeItem(at: folder) }
        let database = folder.appendingPathComponent("prayer_app.db")
        let leftover = folder.appendingPathComponent("prayer_app_backup.tmp")
        try FileManager.default.copyItem(at: upgradedFixture, to: database)
        try makeLeftover(at: leftover, title: "Leftover")
        try FileManager.default.setAttributes([.immutable: renameFails], ofItemAtPath: leftover.path)
        defer { try? FileManager.default.setAttributes([.immutable: false], ofItemAtPath: leftover.path) }
        let services = AppServices(
            preferences: isolatedPreferences(), databasePath: database.path, reminderCenter: RecordingCenter())

        await services.open()

        try #require(services.phase == .open)
        #expect(try cardOneTitle(services) != "Leftover")
        #expect(FileManager.default.fileExists(atPath: leftover.path) == renameFails)
        let kept = try FileManager.default.contentsOfDirectory(atPath: folder.path)
            .filter { $0.hasPrefix("prayer_app_kept_") }
        #expect(kept.count == (renameFails ? 0 : 1))
    }

    private func ownFolder() throws -> URL {
        let folder = URL(fileURLWithPath: tempPath("folder"), isDirectory: true)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        return folder
    }

    private func makeLeftover(at url: URL, title: String) throws {
        try FileManager.default.copyItem(at: upgradedFixture, to: url)
        let database = try PrayerDatabase(path: url.path)
        try database.dbQueue.write { db in
            try db.execute(sql: "UPDATE PrayerCard SET Title = ? WHERE Id = 1", arguments: [title])
        }
        try database.close()
    }

    private func cardOneTitle(_ services: AppServices) throws -> String? {
        try services.database.dbQueue.read { db in
            try String.fetchOne(db, sql: "SELECT Title FROM PrayerCard WHERE Id = 1")
        }
    }

    @MainActor
    @Test(arguments: [false, true])
    func `A rebuild waits for the one before it, so a held one can't put a title back`(
        secondAwaitsReminders: Bool
    ) async throws {
        try await withReminders { harness in
            try #require(harness.pendingBodies == ["Fixture Prayer 1"])
            harness.center.holdNextRemoval()
            let first = harness.services.reconcileReminders()
            for _ in 0..<200 where !harness.center.isHolding { try await Task.sleep(for: .milliseconds(10)) }
            try #require(harness.center.isHolding)

            let locked = try makeCollection("Overlap Locked", .lockedVisible, in: harness.database)
            try harness.mutations.move(id: 2, toBox: locked, now: .now, ownerVerified: false)
            let second = Task {
                if secondAwaitsReminders {
                    try await harness.services.reminders.reconcile(now: .now)
                } else {
                    await harness.services.reconcileReminders().value
                }
            }
            // Long enough for the second rebuild to finish if nothing made it wait.
            try await Task.sleep(for: .milliseconds(300))
            harness.center.release()
            await first.value
            try await second.value

            #expect(harness.pendingBodies == [ReminderScheduler.protectedBody])
        }
    }

    @MainActor
    @Test func `A failed rebuild throws to its caller, and the next one still runs`() async throws {
        try await withReminders { harness in
            try await harness.database.dbQueue.write { try $0.execute(sql: "ALTER TABLE PrayerRequest RENAME TO Away") }
            await #expect(throws: (any Error).self) {
                try await harness.services.reminders.reconcile(now: .now)
            }
            await harness.services.reconcileReminders().value
            try await harness.database.dbQueue.write { try $0.execute(sql: "ALTER TABLE Away RENAME TO PrayerRequest") }

            let locked = try makeCollection("Failure Locked", .lockedVisible, in: harness.database)
            try harness.mutations.move(id: 2, toBox: locked, now: .now, ownerVerified: false)
            await harness.services.reconcileReminders().value

            #expect(harness.pendingBodies == [ReminderScheduler.protectedBody])
        }
    }

    @MainActor
    @Test(arguments: [(true, false), (false, true)])
    func `A rebuild with no reminder turned on, or notifications off, leaves nothing pending`(
        allowNotifications: Bool, turnedOn: Bool
    ) async throws {
        try await withReminders(allowNotifications: allowNotifications, turnedOn: turnedOn) { harness in
            let locked = try makeCollection("Quiet Locked", .lockedVisible, in: harness.database)
            try harness.mutations.move(id: 2, toBox: locked, now: .now, ownerVerified: false)
            await harness.services.reconcileReminders().value

            #expect(harness.pendingBodies.isEmpty)
        }
    }

    @Test func openReconcilesRemindersOnce() async throws {
        let path = tempPath("reconcile.db")
        try FileManager.default.copyItem(at: upgradedFixture, to: URL(fileURLWithPath: path))
        defer { try? FileManager.default.removeItem(atPath: path) }
        let center = RecordingCenter()
        let preferences = isolatedPreferences()
        let services = AppServices(preferences: preferences, databasePath: path, reminderCenter: center)
        await services.open()

        // Wait for the launch reconcile: the first run clears MAUI-era requests and sets the migrated flag.
        for _ in 0..<200 where !preferences.nativeRemindersMigrated { try await Task.sleep(for: .milliseconds(25)) }

        #expect(preferences.nativeRemindersMigrated)
        #expect(center.removeAllCount >= 1)
    }
}
