import PrayerKit
import SwiftUI
import UIKit
import UserNotifications

struct AppSettingsView: View {
    private let preferences: AppPreferences

    @State private var allowNotifications: Bool
    @State private var reminderTime: Date
    @State private var overdueDays: Int
    @State private var allowLandscape: Bool
    @State private var authorization: UNAuthorizationStatus = .notDetermined

    @Environment(AppServices.self) private var services
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.openURL) private var openURL

    init(preferences: AppPreferences) {
        self.preferences = preferences
        self.allowNotifications = preferences.allowNotifications
        self.reminderTime = preferences.defaultReminderTime
        self.overdueDays = preferences.overdueDayThreshold
        self.allowLandscape = preferences.prayerTimeLandscape
    }

    var body: some View {
        Form {
            Section {
                Toggle("Allow Notifications", isOn: $allowNotifications)
                    .accessibilityIdentifier("appSettings.allowNotifications")
                    .scrollRow(1)
                if allowNotifications {
                    DatePicker("Default Reminder Time", selection: $reminderTime, displayedComponents: .hourAndMinute)
                        .accessibilityIdentifier("appSettings.reminderTime")
                        .scrollRow(2)
                }
            } header: {
                Text("Notifications")
                    .foregroundStyle(.secondaryText)
                    .accessibilityAddTraits(.isHeader)
            } footer: {
                notificationsFooter
            }

            Section {
                Stepper(value: $overdueDays, in: 1...365) {
                    Text("It’s Been a While After \(overdueDays) Days").monospacedDigit()
                }
                .scrollRow(3)
            } header: {
                Text("It’s Been a While")
                    .foregroundStyle(.secondaryText)
                    .accessibilityAddTraits(.isHeader)
            } footer: {
                Text("Prayers not prayed within this many days appear in your It’s Been a While list on the home page.")
                    .foregroundStyle(.secondaryText)
            }

            Section {
                Toggle("Landscape Mode", isOn: $allowLandscape)
                    .accessibilityIdentifier("appSettings.allowLandscape")
                    .scrollRow(4)
            } header: {
                Text("Prayer Time")
                    .foregroundStyle(.secondaryText)
                    .accessibilityAddTraits(.isHeader)
            } footer: {
                Text("On iPhone, Prayer Time opens in landscape, and you can turn it to portrait. When this is off, it stays in portrait.")
                    .foregroundStyle(.secondaryText)
            }

            #if DEBUG
            Section {
                DeveloperSettingsRows()
            } header: {
                Text(verbatim: "Developer")
                    .foregroundStyle(.secondaryText)
                    .accessibilityAddTraits(.isHeader)
            }
            #endif
        }
        .keepsScroll("appSettings", rows: allowNotifications ? [1, 2, 3, 4] : [1, 3, 4])
        .frame(maxWidth: 700)
        .pageColor()
        .navigationTitle("App Settings")
        .navigationBarTitleDisplayMode(.inline)
        .task { authorization = await NotificationAuthorization.status() }
        .onChange(of: scenePhase) { _, phase in
            guard phase == .active else { return }
            Task { authorization = await NotificationAuthorization.status() }
        }
        .onChange(of: allowNotifications) { _, isOn in
            if isOn {
                Task {
                    let granted = await NotificationAuthorization.request()
                    let status = await NotificationAuthorization.status()
                    authorization = status
                    Self.notificationsAnswered(
                        granted: granted, status: status, isOn: &allowNotifications, preferences: preferences,
                        rebuild: { services.reconcileReminders() })
                }
            } else {
                Self.notificationsTurnedOff(
                    preferences: preferences, rebuild: { services.reconcileReminders() },
                    clear: NotificationAuthorization.clearAll)
            }
        }
        .onChange(of: reminderTime) { _, time in preferences.defaultReminderTime = time }
        .onChange(of: overdueDays) { _, days in preferences.overdueDayThreshold = days }
        .onChange(of: allowLandscape) { _, isOn in preferences.prayerTimeLandscape = isOn }
    }

    /// `isOn` is the switch as it is now, so one turned off while the permission request was up takes no answer.
    /// The preference is stored before the rebuild starts, because a rebuild schedules nothing while it is off.
    @discardableResult
    static func notificationsAnswered(
        granted: Bool, status: UNAuthorizationStatus, isOn: inout Bool, preferences: AppPreferences,
        rebuild: () -> Task<Void, Never>,
        announce: @MainActor (String) -> Void = HighPriorityAnnouncement.post
    ) -> Task<Void, Never>? {
        guard isOn else { return nil }
        preferences.allowNotifications = granted
        guard granted else {
            isOn = false
            if status == .denied { announce(String(localized: "Notifications are turned off in Settings.")) }
            return nil
        }
        return rebuild()
    }

    /// A rebuild reads the preference once, so one already past that read adds its requests after the first clear.
    /// The rebuild asked for here ends after it, and the second clear takes those requests away.
    @discardableResult
    static func notificationsTurnedOff(
        preferences: AppPreferences, rebuild: () -> Task<Void, Never>,
        clear: @escaping @MainActor () async -> Void
    ) -> Task<Void, Never> {
        preferences.allowNotifications = false
        let rebuilding = rebuild()
        // Immediate, so the first clear does not wait for a later turn of the main actor.
        return Task.immediate {
            await clear()
            await rebuilding.value
            if !preferences.allowNotifications { await clear() }
        }
    }

    @ViewBuilder
    private var notificationsFooter: some View {
        if authorization == .denied {
            VStack(alignment: .leading, spacing: 8) {
                Text("Notifications are turned off in Settings.")
                    .foregroundStyle(.secondaryText)
                PageActionButton(title: "Open Settings") {
                    if let url = URL(string: UIApplication.openNotificationSettingsURLString) {
                        openURL(url)
                    }
                }
                // The footer's own font is 13 pt, too small for the accent on the page color.
                .font(.body)
                .accessibilityIdentifier("appSettings.openSettings")
            }
        } else if allowNotifications {
            Text("New reminders start at this time.")
                .foregroundStyle(.secondaryText)
        }
    }
}
