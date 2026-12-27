import Foundation
import Testing
import PrayerKit
@testable import PrayerApp

@Suite struct AppSettingsTests {
    private let preferences = AppPreferences(defaults: UserDefaults(suiteName: "AppSettingsTests-\(UUID().uuidString)")!)

    @Test func reminderTimeWritesHourAndMinute() {
        let time = Calendar.current.date(bySettingHour: 7, minute: 30, second: 0, of: .now)!
        preferences.defaultReminderTime = time
        #expect(preferences.defaultNotifyHour == 7)
        #expect(preferences.defaultNotifyMinute == 30)
    }

    @Test func reminderTimeReadsStoredHourAndMinute() {
        preferences.defaultNotifyHour = 21
        preferences.defaultNotifyMinute = 45
        let parts = Calendar.current.dateComponents([.hour, .minute], from: preferences.defaultReminderTime)
        #expect(parts.hour == 21)
        #expect(parts.minute == 45)
    }

    @MainActor
    @Test(arguments: [(true, ["Fixture Prayer 1"]), (false, [])])
    func `A granted answer stores the switch as on and schedules the reminders there are`(
        turnedOn: Bool, scheduled: [String]
    ) async throws {
        try await withReminders(allowNotifications: false, turnedOn: turnedOn) { harness in
            try #require(harness.pendingBodies.isEmpty)
            var isOn = true

            await AppSettingsView.notificationsAnswered(
                granted: true, isOn: &isOn, preferences: harness.preferences,
                rebuild: { harness.services.reconcileReminders() })?.value

            #expect(isOn)
            #expect(harness.preferences.allowNotifications)
            #expect(harness.pendingBodies == scheduled)
        }
    }

    @MainActor
    @Test func `A denied answer turns the switch off and schedules nothing`() async throws {
        try await withReminders(allowNotifications: false) { harness in
            // On, as it is before anything is stored.
            harness.preferences.allowNotifications = true
            var isOn = true

            let rebuild = AppSettingsView.notificationsAnswered(
                granted: false, isOn: &isOn, preferences: harness.preferences,
                rebuild: { harness.services.reconcileReminders() })

            #expect(rebuild == nil)
            #expect(!isOn)
            #expect(!harness.preferences.allowNotifications)
            #expect(harness.pendingBodies.isEmpty)
        }
    }

    @MainActor
    @Test func `An answer after the switch went off stores nothing and schedules nothing`() async throws {
        try await withReminders(allowNotifications: false) { harness in
            var isOn = false

            let rebuild = AppSettingsView.notificationsAnswered(
                granted: true, isOn: &isOn, preferences: harness.preferences,
                rebuild: { harness.services.reconcileReminders() })
            await rebuild?.value

            #expect(rebuild == nil)
            #expect(!harness.preferences.allowNotifications)
            #expect(harness.pendingBodies.isEmpty)
        }
    }

    @MainActor
    @Test func `Turning the switch off while the rebuild is part way leaves nothing pending`() async throws {
        try await withReminders(allowNotifications: false) { harness in
            var isOn = true
            var clears = 0
            harness.center.holdNextRemoval()
            let turningOn = AppSettingsView.notificationsAnswered(
                granted: true, isOn: &isOn, preferences: harness.preferences,
                rebuild: { harness.services.reconcileReminders() })
            for _ in 0..<200 where !harness.center.isHolding { try await Task.sleep(for: .milliseconds(10)) }
            try #require(harness.center.isHolding)

            let turningOff = AppSettingsView.notificationsTurnedOff(
                preferences: harness.preferences,
                rebuild: { harness.services.reconcileReminders() },
                clear: {
                    await harness.center.removeAllPendingRequests()
                    clears += 1
                })
            // The first clear has to land before the held rebuild adds, or it would hide what that rebuild adds.
            for _ in 0..<200 where clears == 0 { try await Task.sleep(for: .milliseconds(10)) }
            try #require(clears == 1)
            harness.center.release()
            await turningOn?.value
            await turningOff.value

            #expect(!harness.preferences.allowNotifications)
            #expect(harness.pendingBodies.isEmpty)
        }
    }
}
