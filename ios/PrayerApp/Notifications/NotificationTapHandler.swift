import Observation
import PrayerKit
import UserNotifications

@Observable
final class NotificationTapHandler: NSObject, UNUserNotificationCenterDelegate {
    static let shared = NotificationTapHandler()
    static let foregroundOptions: UNNotificationPresentationOptions = [.banner, .list, .sound]

    var hasPendingTap = false
    /// An import that presented while a taken tap rebuilds would come ahead of the tap's alert.
    private(set) var holdsImports = false

    // Not the `async` forms: they call the system's completion handler off the main thread, where UIKit aborts.
    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse,
        withCompletionHandler completionHandler: @escaping @Sendable () -> Void
    ) {
        Task { @MainActor in
            hasPendingTap = true
            completionHandler()
        }
    }

    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter, willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping @Sendable (UNNotificationPresentationOptions) -> Void
    ) {
        Task { @MainActor in completionHandler(Self.foregroundOptions) }
    }

    func takeTap(isImportOnScreen: Bool) {
        hasPendingTap = false
        holdsImports = !isImportOnScreen
    }

    /// Rebuilds first, because the Recently Notified tag is only as current as the last rebuild.
    func prayersToOffer(_ services: AppServices) async -> [PrayerListItem] {
        defer { holdsImports = false }
        await services.reconcileReminders().value
        guard services.phase == .open else { return [] }
        return Self.recentlyNotifiedPrayers(database: services.database)
    }

    static func recentlyNotifiedPrayers(database: PrayerDatabase) -> [PrayerListItem] {
        guard let id = try? TagStore(database: database).recentlyNotifiedTagId() else { return [] }
        return (try? PrayerStore(database: database)
            .prayers(segment: .active, tagIds: [id], isSessionUnlocked: false, includingArchivedCards: false)) ?? []
    }
}
