import Foundation
import GRDB
import UserNotifications
import os

public protocol ReminderCenter: Sendable {
    func removeAllPendingRequests() async
    func add(_ request: ReminderRequest) async throws
}

public struct SystemReminderCenter: ReminderCenter {
    public init() {}

    public func removeAllPendingRequests() async {
        UNUserNotificationCenter.current().removeAllPendingNotificationRequests()
    }

    public func add(_ request: ReminderRequest) async throws {
        let content = UNMutableNotificationContent()
        content.title = request.title
        content.body = request.body
        content.sound = .default
        let trigger = UNCalendarNotificationTrigger(dateMatching: request.dateComponents, repeats: request.repeats)
        try await UNUserNotificationCenter.current().add(
            UNNotificationRequest(identifier: request.identifier, content: content, trigger: trigger))
    }
}

/// Rebuilds the pending local notifications from the database; safe to run on every launch.
public struct ReminderScheduler {
    public static let protectedBody = "Time to pray"
    static let pendingLimit = 64

    private let database: PrayerDatabase
    private let preferences: AppPreferences
    private let center: any ReminderCenter
    private let calendar: Calendar
    private let log: (String) -> Void

    public init(
        database: PrayerDatabase, preferences: AppPreferences, center: any ReminderCenter,
        calendar: Calendar = .current, log: @escaping (String) -> Void = ReminderScheduler.logError
    ) {
        self.database = database
        self.preferences = preferences
        self.center = center
        self.calendar = calendar
        self.log = log
    }

    public func reconcile(now: Date) async throws {
        // Runs before the AllowNotifications check so MAUI-era requests never survive the first native launch.
        if !preferences.nativeRemindersMigrated {
            await center.removeAllPendingRequests()
            preferences.nativeRemindersMigrated = true
        }

        // Reminders are not UI, so protected prayers still schedule, with a generic body so the title never shows on the lock screen.
        let records = try remindablePrayers()

        do {
            try recomputeRecentlyNotified(records, now: now)
        } catch {
            log("Recently Notified recompute failed: \(error)")
        }

        guard preferences.allowNotifications else { return }

        let requests = try await scheduledRequests(records, now: now)
        await center.removeAllPendingRequests()
        for request in requests {
            do {
                try await center.add(request)
            } catch {
                log("Scheduling \(request.identifier) failed: \(error)")
            }
        }
    }

    /// Identifiers `reconcile` would leave pending, without touching the center, preferences or database.
    public func pendingIdentifiers(now: Date) async throws -> Set<String> {
        guard preferences.allowNotifications else { return [] }
        return Set(try await scheduledRequests(remindablePrayers(), now: now).map(\.identifier))
    }

    private func remindablePrayers() throws -> [PrayerRequestRecord] {
        try PrayerStore(database: database)
            .prayers(segment: .active, isSessionUnlocked: true, includingArchivedCards: false)
            .map(\.record)
    }

    private func scheduledRequests(_ records: [PrayerRequestRecord], now: Date) async throws -> [ReminderRequest] {
        let protectedCardIds = try await database.dbQueue.read { db in
            ProtectionPolicy.blockedCardIds(
                cards: try PrayerCardRecord.fetchAll(db), boxes: try CardBoxRecord.fetchAll(db), isSessionUnlocked: false)
        }

        var requests: [ReminderRequest] = []
        for record in records where record.canNotify {
            do {
                let hour = record.notifyHour ?? preferences.defaultNotifyHour
                let minute = record.notifyMinute ?? preferences.defaultNotifyMinute
                for var request in try ReminderTrigger.requests(
                    for: record, hour: hour, minute: minute, now: now, calendar: calendar)
                {
                    if protectedCardIds.contains(record.prayerCardId) { request.body = ReminderScheduler.protectedBody }
                    requests.append(request)
                }
            } catch {
                log("Scheduling prayer \(record.id) failed: \(error)")
            }
        }
        return soonest(requests, now: now)
    }

    // iOS keeps only 64 pending per app, so the ones that fire soonest stay and a later rebuild adds the others.
    private func soonest(_ requests: [ReminderRequest], now: Date) -> [ReminderRequest] {
        guard requests.count > Self.pendingLimit else { return requests }
        return requests.enumerated()
            .map { entry in
                (fire: ReminderTrigger.nextFire(entry.element, after: now, calendar: calendar) ?? .distantFuture,
                 offset: entry.offset, request: entry.element)
            }
            .sorted { ($0.fire, $0.offset) < ($1.fire, $1.offset) }
            .prefix(Self.pendingLimit)
            .map(\.request)
    }

    public static func logError(_ message: String) {
        Logger(subsystem: "PrayerKit", category: "Reminders").error("\(message, privacy: .public)")
    }

    private func recomputeRecentlyNotified(_ records: [PrayerRequestRecord], now: Date) throws {
        try database.dbQueue.write { db in
            guard let tagId = try Int64.fetchOne(
                db, sql: "SELECT Id FROM PrayerTag WHERE LOWER(Name) = LOWER(?)",
                arguments: [TagStore.recentlyNotifiedName])
            else { return }
            var lastPrayedTicks: [Int64: Int64] = [:]
            let rows = try Row.fetchAll(
                db,
                sql: """
                    SELECT PrayerId, MAX(InteractionAt) AS LastPrayedAt FROM PrayerInteraction
                    WHERE InteractionType = 'Prayed' GROUP BY PrayerId
                    """)
            for row in rows {
                if let id: Int64 = row["PrayerId"], let at: Int64 = row["LastPrayedAt"] { lastPrayedTicks[id] = at }
            }
            let ids = try ReminderTrigger.recentlyNotifiedIds(
                records, defaultHour: preferences.defaultNotifyHour, defaultMinute: preferences.defaultNotifyMinute,
                now: now, calendar: calendar, lastPrayedTicks: lastPrayedTicks,
                reminderSetTicks: reminderSetTicks(records))
            try db.execute(sql: "DELETE FROM PrayerCardTag WHERE PrayerTagId = ?", arguments: [tagId])
            for id in ids {
                try db.execute(
                    sql: "INSERT INTO PrayerCardTag (PrayerCardId, PrayerTagId, PrayerRequestId, CreatedAt) VALUES (0, ?, ?, ?)",
                    arguments: [tagId, id, now.ticks])
            }
        }
    }

    // The database holds only a prayer's last edit, which a later title change moves past a fire that did happen, so
    // the edit time is kept from the first rebuild that sees each schedule.
    private func reminderSetTicks(_ records: [PrayerRequestRecord]) -> [Int64: Int64] {
        let stored = preferences.reminderSetTicks
        var kept: [String: Int64] = [:]
        var result: [Int64: Int64] = [:]
        for record in records where record.canNotify {
            let times = [record.notifyDayOfWeek, record.notifyDayOfMonth, record.notifyHour, record.notifyMinute]
                .map { $0.map(String.init) ?? "" }
                .joined(separator: ",")
            let key = "\(record.id):\(record.prayerFrequency.rawValue):\(times)"
            let ticks = stored[key] ?? record.updatedAtTicks
            kept[key] = ticks
            result[record.id] = ticks
        }
        preferences.reminderSetTicks = kept
        return result
    }
}
