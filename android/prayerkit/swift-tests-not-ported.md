# Swift tests with no Kotlin test

Every other test in `ios/PrayerKit/Tests` has a Kotlin test of the same name under `android/`.

- `matchesGolden` (`ios/PrayerKit/Tests/PrayerKitTests/Sharing/PendingImportWriterTests.swift`): the brief's "Not carried over" drops the share extension and its handoff (`docs/plans/2.0.0-android-native-brief.md (### Not carried over)`).
- `unwritableContainerLogsIoFail` (`ios/PrayerKit/Tests/PrayerKitTests/Sharing/PendingImportWriterTests.swift`): the brief's "Not carried over" drops the share extension and its handoff (`docs/plans/2.0.0-android-native-brief.md (### Not carried over)`).
- `lineFormatWithoutCount` (`ios/PrayerKit/Tests/PrayerKitTests/Sharing/ImportBreadcrumbLogTests.swift`): the brief's "Not carried over" drops the share extension and its handoff (`docs/plans/2.0.0-android-native-brief.md (### Not carried over)`).
- `lineFormatWithCount` (`ios/PrayerKit/Tests/PrayerKitTests/Sharing/ImportBreadcrumbLogTests.swift`): the brief's "Not carried over" drops the share extension and its handoff (`docs/plans/2.0.0-android-native-brief.md (### Not carried over)`).
- `appendsDoNotTruncate` (`ios/PrayerKit/Tests/PrayerKitTests/Sharing/ImportBreadcrumbLogTests.swift`): the brief's "Not carried over" drops the share extension and its handoff (`docs/plans/2.0.0-android-native-brief.md (### Not carried over)`).
- `missingContainerIsSilent` (`ios/PrayerKit/Tests/PrayerKitTests/Sharing/ImportBreadcrumbLogTests.swift`): the brief's "Not carried over" drops the share extension and its handoff (`docs/plans/2.0.0-android-native-brief.md (### Not carried over)`).
- `Only the 64 reminders that fire soonest are left pending` (`ios/PrayerKit/Tests/PrayerKitTests/Reminders/ReminderSchedulerTests.swift`): the limit of 64 pending notifications exists only on iOS (`ios/PrayerKit/Sources/PrayerKit/Reminders/ReminderScheduler.swift (static let pendingLimit = 64)`).
- `A later boot past the armed uptime owes the rest by uptime` (`ios/PrayerKit/Tests/PrayerKitTests/Confidential/PinAttemptTrackerTests.swift`): Android stores the boot count, which shows that restart, so the wall clock decides it (`android/prayerkit/src/main/kotlin/com/multithreadedllc/prayercards/prayerkit/confidential/PinAttemptTracker.kt (private fun secondsSinceArmed)`).
