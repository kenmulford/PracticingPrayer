import Foundation

public struct ReminderRequest: Equatable, Sendable {
    public var identifier: String
    public var title: String
    public var body: String
    public var dateComponents: DateComponents
    public var repeats: Bool

    public init(identifier: String, title: String, body: String, dateComponents: DateComponents, repeats: Bool) {
        self.identifier = identifier
        self.title = title
        self.body = body
        self.dateComponents = dateComponents
        self.repeats = repeats
    }
}

/// Pure schedule math ported from the MAUI app's `NotificationHelper` and `NotificationService.ScheduleAsync`.
/// Dates are local wall-clock values, so all day arithmetic goes through the supplied calendar.
public enum ReminderTrigger {
    static let notificationTitle = "Practicing Prayer"
    static let recentWindow: TimeInterval = 24 * 60 * 60

    static func identifier(for record: PrayerRequestRecord) -> String {
        record.prayerFrequency == .monthly ? "monthly_\(record.id)" : "\(record.id)"
    }

    /// The prayer a reminder was written for, from any identifier `requests` writes. Nil for any other.
    public static func prayerId(inIdentifier identifier: String) -> Int64? {
        identifier.wholeMatch(of: /(?:monthly_)?([0-9]+)(?:_(?:[1-9]|1[0-2]))?/).flatMap { Int64($0.1) }
    }

    static func firstFireTime(createdAt: Date, hour: Int, minute: Int, calendar: Calendar) -> Date {
        let sameDay = atTime(createdAt, hour: hour, minute: minute, calendar: calendar)
        return createdAt < sameDay ? sameDay : addDays(1, to: sameDay, calendar: calendar)
    }

    /// The day of a weekly reminder with none stored, 0 (Sunday) to 6. It counts from the first fire and not from the
    /// current day, because reminders are rebuilt at every launch.
    public static func firstFireWeekday(createdAt: Date, hour: Int, minute: Int, calendar: Calendar) -> Int {
        let fire = firstFireTime(createdAt: createdAt, hour: hour, minute: minute, calendar: calendar)
        return calendar.component(.weekday, from: fire) - 1
    }

    public static func oneTimeFire(
        notifyDate: Date?, createdAt: Date, hour: Int, minute: Int, calendar: Calendar
    ) -> Date {
        if let notifyDate {
            return atTime(notifyDate, hour: hour, minute: minute, calendar: calendar)
        }
        return firstFireTime(createdAt: createdAt, hour: hour, minute: minute, calendar: calendar)
    }

    /// Feb 29 maps to Feb 28 in non-leap years.
    static func yearlyFireOn(year: Int, notifyDate: Date, hour: Int, minute: Int, calendar: Calendar) -> Date {
        let month = calendar.component(.month, from: notifyDate)
        let day = min(calendar.component(.day, from: notifyDate), daysInMonth(year: year, month: month, calendar: calendar))
        return calendar.date(from: DateComponents(year: year, month: month, day: day, hour: hour, minute: minute))
            ?? notifyDate
    }

    /// The next yearly fire strictly after `now`.
    static func nextYearlyFire(notifyDate: Date, hour: Int, minute: Int, now: Date, calendar: Calendar) -> Date {
        let year = calendar.component(.year, from: now)
        let thisYear = yearlyFireOn(year: year, notifyDate: notifyDate, hour: hour, minute: minute, calendar: calendar)
        return thisYear > now
            ? thisYear
            : yearlyFireOn(year: year + 1, notifyDate: notifyDate, hour: hour, minute: minute, calendar: calendar)
    }

    /// The latest fire at or before `now`; weekly and yearly step by fixed 7 and 365 day intervals as in 1.7.2.
    static func mostRecentFireTime(
        firstFire: Date, frequency: PrayerFrequency, now: Date, hour: Int, minute: Int, calendar: Calendar
    ) -> Date? {
        guard firstFire <= now else { return nil }
        switch frequency {
        case .daily:
            let today = atTime(now, hour: hour, minute: minute, calendar: calendar)
            return now >= today ? today : addDays(-1, to: today, calendar: calendar)
        case .weekly:
            return mostRecentByInterval(firstFire: firstFire, days: 7, now: now, calendar: calendar)
        case .monthly:
            let day = calendar.component(.day, from: firstFire)
            return mostRecentMonthly(day: day, now: now, hour: hour, minute: minute, calendar: calendar)
                .flatMap { $0 >= firstFire ? $0 : nil }
        case .yearly:
            return mostRecentByInterval(firstFire: firstFire, days: 365, now: now, calendar: calendar)
        case .oneTime:
            return firstFire
        }
    }

    /// Empty when nothing is due; otherwise the prayer's main reminder comes first.
    static func requests(
        for record: PrayerRequestRecord, hour: Int, minute: Int, now: Date, calendar: Calendar
    ) throws -> [ReminderRequest] {
        let createdAt = try Date(ticks: record.createdAtTicks)
        var notifyDate: Date?
        if let ticks = record.notifyDateTicks { notifyDate = try Date(ticks: ticks) }

        let components: DateComponents
        let repeats: Bool
        var monthDay: Int?
        switch record.prayerFrequency {
        case .daily:
            components = DateComponents(hour: hour, minute: minute)
            repeats = true
        case .weekly:
            let day: Int
            if let stored = record.notifyDayOfWeek, (0...6).contains(stored) {
                day = stored
            } else {
                day = firstFireWeekday(createdAt: createdAt, hour: hour, minute: minute, calendar: calendar)
            }
            components = DateComponents(hour: hour, minute: minute, weekday: day + 1)
            repeats = true
        case .monthly:
            let configured = record.notifyDayOfMonth ?? 0
            let day = configured > 0 ? configured : calendar.component(.day, from: createdAt)
            components = DateComponents(day: day, hour: hour, minute: minute)
            repeats = true
            monthDay = day
        case .oneTime:
            let fire = oneTimeFire(notifyDate: notifyDate, createdAt: createdAt, hour: hour, minute: minute, calendar: calendar)
            guard fire > now else { return [] }
            components = fullComponents(fire, calendar: calendar)
            repeats = false
        case .yearly:
            let anchor = notifyDate
                ?? calendar.startOfDay(for: firstFireTime(createdAt: createdAt, hour: hour, minute: minute, calendar: calendar))
            let fire = nextYearlyFire(notifyDate: anchor, hour: hour, minute: minute, now: now, calendar: calendar)
            components = fullComponents(fire, calendar: calendar)
            repeats = false
        }
        let main = ReminderRequest(
            identifier: identifier(for: record), title: notificationTitle, body: record.title,
            dateComponents: components, repeats: repeats)
        guard let monthDay else { return [main] }
        return [main] + shortMonthRequests(main, day: monthDay, hour: hour, minute: minute, now: now, calendar: calendar)
    }

    // A repeating day trigger skips every month that lacks the day. Each shorter month gets its own reminder rather
    // than all twelve, because iOS keeps only 64 pending per app. February's length changes by year, so it is dated
    // for one February at a time and a later rebuild moves it on.
    private static func shortMonthRequests(
        _ main: ReminderRequest, day: Int, hour: Int, minute: Int, now: Date, calendar: Calendar
    ) -> [ReminderRequest] {
        guard (29...31).contains(day) else { return [] }
        let year = calendar.component(.year, from: now)
        return (1...12).compactMap { month in
            var request = main
            request.identifier = "\(main.identifier)_\(month)"
            if month == 2 {
                guard let fire = nextEndOfFebruary(hour: hour, minute: minute, now: now, calendar: calendar),
                    calendar.component(.day, from: fire) < day
                else { return nil }
                request.dateComponents = fullComponents(fire, calendar: calendar)
                request.repeats = false
            } else {
                let length = daysInMonth(year: year, month: month, calendar: calendar)
                guard length < day else { return nil }
                request.dateComponents = DateComponents(month: month, day: length, hour: hour, minute: minute)
            }
            return request
        }
    }

    /// The next last day of February at the reminder time, strictly after `now`.
    private static func nextEndOfFebruary(hour: Int, minute: Int, now: Date, calendar: Calendar) -> Date? {
        let year = calendar.component(.year, from: now)
        for candidate in [year, year + 1] {
            let day = daysInMonth(year: candidate, month: 2, calendar: calendar)
            if let fire = calendar.date(from: DateComponents(year: candidate, month: 2, day: day, hour: hour, minute: minute)),
                fire > now
            {
                return fire
            }
        }
        return nil
    }

    /// Matching is strict, because a repeating trigger skips a month that lacks its day and never rolls into the next.
    static func nextFire(_ request: ReminderRequest, after now: Date, calendar: Calendar) -> Date? {
        request.repeats
            ? calendar.nextDate(after: now, matching: request.dateComponents, matchingPolicy: .strict)
            : calendar.date(from: request.dateComponents)
    }

    /// Ids of notifying, unanswered prayers whose scheduled fire fell within the last 24 hours and that have not been
    /// prayed since that fire. A chosen-day fire from before its reminder was set does not count.
    static func recentlyNotifiedIds(
        _ records: [PrayerRequestRecord], defaultHour: Int, defaultMinute: Int, now: Date, calendar: Calendar,
        lastPrayedTicks: [Int64: Int64] = [:], reminderSetTicks: [Int64: Int64] = [:]
    ) throws -> [Int64] {
        var result: [Int64] = []
        for record in records where record.canNotify && !record.isAnswered {
            let hour = record.notifyHour ?? defaultHour
            let minute = record.notifyMinute ?? defaultMinute
            let createdAt = try Date(ticks: record.createdAtTicks)
            func isStillDue(_ fire: Date) -> Bool {
                now.timeIntervalSince(fire) <= recentWindow && lastPrayedTicks[record.id].map { $0 < fire.ticks } ?? true
            }

            if let fire = chosenDayFire(record, hour: hour, minute: minute, now: now, calendar: calendar) {
                if fire >= createdAt && fire.ticks >= reminderSetTicks[record.id, default: 0] && isStillDue(fire) {
                    result.append(record.id)
                }
                continue
            }

            if let ticks = record.notifyDateTicks,
                record.prayerFrequency == .oneTime || record.prayerFrequency == .yearly
            {
                let notifyDate = try Date(ticks: ticks)
                var fire: Date
                if record.prayerFrequency == .oneTime {
                    fire = oneTimeFire(notifyDate: notifyDate, createdAt: createdAt, hour: hour, minute: minute, calendar: calendar)
                } else {
                    let year = calendar.component(.year, from: now)
                    fire = yearlyFireOn(year: year, notifyDate: notifyDate, hour: hour, minute: minute, calendar: calendar)
                    if fire > now {
                        fire = yearlyFireOn(year: year - 1, notifyDate: notifyDate, hour: hour, minute: minute, calendar: calendar)
                    }
                }
                if fire >= createdAt && fire <= now && isStillDue(fire) {
                    result.append(record.id)
                }
                continue
            }

            let firstFire = firstFireTime(createdAt: createdAt, hour: hour, minute: minute, calendar: calendar)
            guard firstFire <= now else { continue }
            if let recent = mostRecentFireTime(
                firstFire: firstFire, frequency: record.prayerFrequency, now: now,
                hour: hour, minute: minute, calendar: calendar),
                isStillDue(recent)
            {
                result.append(record.id)
            }
        }
        return result
    }

    /// The latest fire at or before `now` of a weekly or monthly reminder, by the day `requests` schedules it for.
    /// Nil without a chosen day in range.
    private static func chosenDayFire(
        _ record: PrayerRequestRecord, hour: Int, minute: Int, now: Date, calendar: Calendar
    ) -> Date? {
        switch record.prayerFrequency {
        case .weekly:
            guard let day = record.notifyDayOfWeek, (0...6).contains(day) else { return nil }
            return mostRecentWeekly(weekday: day + 1, now: now, hour: hour, minute: minute, calendar: calendar)
        case .monthly:
            guard let day = record.notifyDayOfMonth, (1...31).contains(day) else { return nil }
            return mostRecentMonthly(day: day, now: now, hour: hour, minute: minute, calendar: calendar)
        case .daily, .yearly, .oneTime:
            return nil
        }
    }

    private static func mostRecentWeekly(weekday: Int, now: Date, hour: Int, minute: Int, calendar: Calendar) -> Date {
        let daysBack = (calendar.component(.weekday, from: now) - weekday + 7) % 7
        let day = addDays(-daysBack, to: now, calendar: calendar)
        let fire = atTime(day, hour: hour, minute: minute, calendar: calendar)
        return fire <= now
            ? fire
            : atTime(addDays(-7, to: day, calendar: calendar), hour: hour, minute: minute, calendar: calendar)
    }

    private static func atTime(_ day: Date, hour: Int, minute: Int, calendar: Calendar) -> Date {
        calendar.date(bySettingHour: hour, minute: minute, second: 0, of: day) ?? day
    }

    private static func addDays(_ days: Int, to date: Date, calendar: Calendar) -> Date {
        calendar.date(byAdding: .day, value: days, to: date) ?? date
    }

    private static func daysInMonth(year: Int, month: Int, calendar: Calendar) -> Int {
        guard let first = calendar.date(from: DateComponents(year: year, month: month, day: 1)),
            let range = calendar.range(of: .day, in: .month, for: first)
        else { return 28 }
        return range.count
    }

    private static func fullComponents(_ date: Date, calendar: Calendar) -> DateComponents {
        let parts = calendar.dateComponents([.year, .month, .day, .hour, .minute], from: date)
        return DateComponents(year: parts.year, month: parts.month, day: parts.day, hour: parts.hour, minute: parts.minute)
    }

    private static func mostRecentByInterval(firstFire: Date, days: Int, now: Date, calendar: Calendar) -> Date {
        let elapsed = calendar.dateComponents([.day], from: firstFire, to: now).day ?? 0
        let candidate = addDays((elapsed / days) * days, to: firstFire, calendar: calendar)
        return candidate > now ? addDays(-days, to: candidate, calendar: calendar) : candidate
    }

    /// A month that lacks `dayOfMonth` fires on its last day.
    private static func mostRecentMonthly(day dayOfMonth: Int, now: Date, hour: Int, minute: Int, calendar: Calendar) -> Date? {
        for offset in [0, -1] {
            guard let shifted = calendar.date(byAdding: .month, value: offset, to: now) else { continue }
            let year = calendar.component(.year, from: shifted)
            let month = calendar.component(.month, from: shifted)
            let day = min(dayOfMonth, daysInMonth(year: year, month: month, calendar: calendar))
            guard let fire = calendar.date(from: DateComponents(year: year, month: month, day: day, hour: hour, minute: minute))
            else { continue }
            if fire <= now { return fire }
        }
        return nil
    }
}
