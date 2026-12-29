import Observation
import PrayerKit
import UserNotifications

@Observable
final class NotificationTapHandler: NSObject, UNUserNotificationCenterDelegate {
    static let shared = NotificationTapHandler()
    static let foregroundOptions: UNNotificationPresentationOptions = [.banner, .list, .sound]

    enum Answer: Equatable {
        /// A protected prayer's page, in a session that is now unlocked.
        case page(prayerId: Int64)
        /// The prayers to offer in Prayer Time, none when nothing is to show.
        case offer([PrayerListItem])
    }

    var hasPendingTap = false
    /// An import that presented while a taken tap is answered would come ahead of its unlock or its alert.
    private(set) var holdsImports = false
    @ObservationIgnored private var tappedIdentifier: String?

    // Not the `async` forms: they call the system's completion handler off the main thread, where UIKit aborts.
    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse,
        withCompletionHandler completionHandler: @escaping @Sendable () -> Void
    ) {
        let identifier = response.notification.request.identifier
        Task { @MainActor in
            tapped(identifier)
            completionHandler()
        }
    }

    func tapped(_ identifier: String) {
        tappedIdentifier = identifier
        hasPendingTap = true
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
    func answerTap(_ services: AppServices) async -> Answer {
        // Read before anything waits, so a later tap does not change which prayer this one opens.
        let tapped = tappedIdentifier.flatMap(ReminderTrigger.prayerId(inIdentifier:))
        tappedIdentifier = nil
        defer { holdsImports = false }
        await services.reconcileReminders().value
        guard services.phase == .open else { return .offer([]) }
        if let tapped, Self.isProtected(prayerId: tapped, database: services.database),
            await services.confidential.authenticate(reason: "Open protected prayer")
        {
            // The app can lock again, or a restore can start, before the page opens.
            guard services.phase == .open, !services.isShowingRestoreResult, services.confidential.isUnlocked
            else { return .offer([]) }
            return .page(prayerId: tapped)
        }
        // A restore can also start while the unlock is up.
        guard services.phase == .open else { return .offer([]) }
        return .offer(Self.recentlyNotifiedPrayers(database: services.database))
    }

    private static func isProtected(prayerId: Int64, database: PrayerDatabase) -> Bool {
        let prayers = (try? PrayerStore(database: database)
            .prayers(segment: .all, isSessionUnlocked: true, includingArchivedCards: true)) ?? []
        guard let prayer = prayers.first(where: { $0.record.id == prayerId }) else { return false }
        return ProtectedContent(database: database).hidesCard(prayer.record.prayerCardId)
    }

    static func recentlyNotifiedPrayers(database: PrayerDatabase) -> [PrayerListItem] {
        guard let id = try? TagStore(database: database).recentlyNotifiedTagId() else { return [] }
        return (try? PrayerStore(database: database)
            .prayers(segment: .active, tagIds: [id], isSessionUnlocked: false, includingArchivedCards: false)) ?? []
    }
}
