# Environment

<!--
Project doc (.project/). Cite as `.project/environment.md#<section>`. Declares what the
project's runtime and production environment looks like — the facts downstream tools ground
their data, test, and caching decisions in. It does NOT provision anything; it records the
model so issues don't drift. Fill every [TBD]; a section left [TBD] is treated as "not
specified." Humans own this file; tools propose, never rewrite. Keep the ## headings stable
— they are citation anchors.
-->

## Environments
Which environments exist (production, staging, test, local) and how they differ.
> Single on-device runtime — no production / staging / server tiers (the app is fully offline). Local dev plus CI (GitHub Actions, ubuntu-latest, unit tests only); a device or Android emulator for the Appium E2E of `PrayerApp/`. App identity `com.multithreadedllc.prayercards`.
> Native Android (`android/`): the CI job `Android Tests` runs `bash android/scripts/unit-tests.sh` with JDK 17. The UI tests run locally on the virtual devices `pp_api36`, `pp_tablet_api36` and `pp_fold_api36`.

## Data stores
Databases and other persistent stores: the engine(s), and the **topology** — separate prod / staging / test databases, or a shared one. **Test-data isolation:** how tests get a clean, isolated database (a dedicated test DB, a per-worker DB suffix, transactional rollback, truncate-on-start). This is the single biggest drift source if left unstated.
> One local SQLite database (`prayer_app.db`) on-device; no remote or shared DB. Tables: PrayerCard, PrayerRequest, PrayerTag, PrayerCardTag, PrayerInteraction, CardBox, UserColor.
> Native Android (`android/`): the same `prayer_app.db` in `filesDir`, opened with the bundled `androidx.sqlite` driver, with no schema change beyond `SchemaUpkeep`. Settings are in the default SharedPreferences file, the reminder alarm record in the `reminder_alarms` preferences, the PIN record and attempt state in `noBackupFilesDir` sealed with an Android Keystore key, the 1.7.2 PIN file is kept and diagnostics go to `filesDir/diagnostics.log`. `allowBackup` is false. Test-data isolation: each test that opens a database creates its own.
> In `PrayerApp/`, the `Prayer` model maps `[Table("PrayerRequest")]` and migrations are in `DBService.UpdateSchema()`. Test-data isolation: NSubstitute mocks `IDBService`, a static `SetDBService()` runs in each test constructor, and parallelization is disabled (`[assembly: CollectionBehavior(DisableTestParallelization = true)]`) because the model static `_dbService` is shared state.

## Caching
Whether caching exists and, if so, the layer and technology (in-memory, Redis, CDN), what is cached, and the invalidation policy. **"None" is a valid, drift-preventing answer** — record it explicitly.
> None beyond a per-service in-memory `_cache` (read → populate → return; write → null the cache → return). No Redis, CDN, or HTTP cache.

## Async & messaging
Background jobs, queues, streams, schedulers — or "none."
> Native Android (`android/`): Kotlin coroutines and `StateFlow`, with the blocking store calls on `Dispatchers.IO`; `PrayerDatabase.commits` tells readers of a change; reminders are `AlarmManager` alarms received by `ReminderAlarmReceiver` and rebuilt by `ReminderRebuildReceiver`. No WorkManager, queues or server jobs.
> In `PrayerApp/`, in-process only: a WeakReferenceMessenger (Community Toolkit) message bus for reactive cross-ViewModel sync (the records in `Messages/EntityChangedMessage.cs`, e.g. `PrayerChangedMessage`, `BulkChangedMessage`, `SessionRelockedMessage`); `IDispatcherTimer` for UI-thread timers (never `System.Timers.Timer`); local reminders via Plugin.LocalNotification behind `ILocalNotificationCenter` (`LocalNotificationCenterWrapper`). No queues, streams, or server jobs.

## External services & integrations
Third-party services the app depends on: auth / identity, payments, email / SMS, object storage, analytics, other APIs.
> None — privacy-first and fully offline. No auth / identity, payments, email / SMS, object storage, analytics, or backend APIs. Will NOT integrate with church CRM / ChMS. May add strategic online tools only where they deepen the experience without violating the privacy-first principle.

## Runtime & hosting
Where it runs and the runtime/version targets (hosting platform, language-runtime versions, regions). For mandated frameworks and packages, cross-reference `library-manifest.md`.
> On-device only: iOS (native app min 26.0, set in `ios/Configuration/Shared.xcconfig`; MAUI 1.7.x min 16.0) and Android (min API 24), built against the iOS 27 SDK / Android API 36 (the native Android app compiles with API 37 and targets API 36). No server hosting. App ID `com.multithreadedllc.prayercards`. For mandated frameworks and packages, see `library-manifest.md`. Native Android (`android/`): Kotlin 2.5.0 compiled for Java 17, `minSdk` 24, `targetSdk` 36, `compileSdk` 37, core library desugaring, Android Gradle Plugin 9.5.3 with Gradle 9.9.4. **MAUI iOS-simulator Debug builds require `-r iossimulator-arm64`** — it selects the simulator slice of the `libHostShortcuts.a` native lib; without it the native link step picks the device slice and fails (issue #150; the `build/HostShortcuts.targets` code fix that would remove the need for the explicit RID is deferred).
