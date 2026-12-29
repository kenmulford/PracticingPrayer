import Foundation
import GRDB
import Testing
import UserNotifications
@testable import PrayerKit

struct NotificationPromptPolicyTests {
    private func decide(
        status: UNAuthorizationStatus = .notDetermined, allow: Bool = true, hasReminder: Bool = true, clear: Bool = true
    ) -> Bool {
        NotificationPromptPolicy.shouldRequest(
            status: status, allowNotifications: allow, hasReminder: hasReminder, isPresentationClear: clear)
    }

    @Test func requestsWhenUndeterminedEnabledWithReminderAndClear() {
        #expect(decide())
    }

    @Test(arguments: [UNAuthorizationStatus.authorized, .denied, .provisional])
    func skipsOnceTheUserHasAnswered(status: UNAuthorizationStatus) {
        #expect(!decide(status: status))
    }

    @Test func skipsWhenNotificationsAreOffInPreferences() {
        #expect(!decide(allow: false))
    }

    @Test func skipsWithoutAnyReminder() {
        #expect(!decide(hasReminder: false))
    }

    @Test func `A reminder on an archived card is no reason to ask`() throws {
        var root = URL(fileURLWithPath: #filePath)
        for _ in 0..<6 { root.deleteLastPathComponent() }
        let path = FileManager.default.temporaryDirectory.appendingPathComponent("pk_prompt_\(UUID().uuidString).db").path
        try FileManager.default.copyItem(atPath: root.appendingPathComponent("contracts/db/long-upgraded.db").path, toPath: path)
        defer {
            for suffix in ["", "-journal", "-wal", "-shm"] { try? FileManager.default.removeItem(atPath: path + suffix) }
        }
        let database = try PrayerDatabase(path: path)
        defer { try? database.close() }
        func run(_ sql: String) throws {
            try database.dbQueue.write { try $0.execute(sql: sql) }
        }
        try run("UPDATE PrayerRequest SET CanNotify = (Id = 5)")
        #expect(NotificationPromptPolicy.hasReminder(in: database))

        try run("UPDATE PrayerCard SET BoxId = (SELECT Id FROM CardBox WHERE SystemKey = 'archived') WHERE Id = 2")
        #expect(!NotificationPromptPolicy.hasReminder(in: database))

        try run("UPDATE PrayerCard SET BoxId = 0 WHERE Id = 2")
        #expect(NotificationPromptPolicy.hasReminder(in: database))
    }

    @Test func waitsWhileAnotherPresentationIsUp() {
        #expect(!decide(clear: false))
    }

    @Test func readsRemindersOnlyWhenTheCheapChecksPass() {
        var reads = 0
        let counted: () -> Bool = { reads += 1; return true }
        _ = NotificationPromptPolicy.shouldRequest(
            status: .authorized, allowNotifications: true, hasReminder: counted(), isPresentationClear: true)
        _ = NotificationPromptPolicy.shouldRequest(
            status: .notDetermined, allowNotifications: false, hasReminder: counted(), isPresentationClear: true)
        #expect(reads == 0)
        _ = NotificationPromptPolicy.shouldRequest(
            status: .notDetermined, allowNotifications: true, hasReminder: counted(), isPresentationClear: true)
        #expect(reads == 1)
    }
}
