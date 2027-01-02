# Library manifest

<!--
Project doc (.project/). Cite as `.project/library-manifest.md#<section>`. The
implementer's "new dependency = PAUSE" gate reads this; the coherence-reviewer
flags a new library that duplicates one listed here. Keep it current. Keep ##
headings stable — they are citation anchors.
-->

## Runtime & frameworks
The platform/runtime and primary frameworks, with versions. (Mirror these into milestone-driver `nonNegotiables` where they're hard constraints.)
> Native Android app (`android/`, the Android app from 2.0.0 on): Kotlin 2.5.0 and Jetpack Compose, compiled with API 37 and targeting API 36, minimum Android API 24. The 1.7.x app in `PrayerApp/`: .NET MAUI 10 (TFMs `net10.0-android`, `net10.0-ios`), built against the iOS 27 SDK / Android API 36, minimum supported iOS 16.0. Native iOS app: Swift 6, minimum iOS 26.0. Hard constraint (milestone-driver `nonNegotiables`): the Android app is native Kotlin and Jetpack Compose under `android/`; the iOS app is native Swift under `ios/`.

## Approved libraries (by purpose)
One approved choice per purpose, so a redundant alternative is easy to spot.

| Purpose | Library | Notes |
|---|---|---|
| MVVM | CommunityToolkit.Mvvm 8.4.1 | `ObservableObject` only — explicit `SetProperty` + `new (Async)RelayCommand`; no source generators |
| MAUI controls & behaviors | CommunityToolkit.Maui 14.0.1 (+ .Core) | Requires `Microsoft.Maui.Controls >= 10.0.41` (pinned 10.0.110) — do not downgrade |
| Local database | sqlite-net-base 1.9.172 + SQLitePCLRaw.bundle_e_sqlite3 3.0.3 | Active Record model pattern. `-base`, not `-pcl`, because `-pcl` pulls the vulnerable `lib.e_sqlite3` 2.1.x (NU1903); provider registered by `SQLitePCL.Batteries_V2.Init()` in `MauiProgram.cs` |
| Local notifications | Plugin.LocalNotification 14.0.0 | Per-platform reminders, called through `ILocalNotificationCenter` / `LocalNotificationCenterWrapper` |
| Biometric auth | Oscore.Maui.Biometric 2.5.1 | Confidential Cards unlock (#251, MIT); C# namespace `Maui.Biometric` |
| Android Material Components (version override) | Xamarin.Google.Android.Material 1.14.0.6 + AndroidX Ktx wrappers (`Activity.Ktx` 1.13.0.1, `Collection.Ktx` 1.6.0.1, `Fragment.Ktx` 1.8.9.3, `Lifecycle.*` 2.11.0.1, `SavedState.SavedState.Ktx` 1.5.0.1) | Android only. Overrides MAUI's transitive 1.12.0.5 so Material never calls `Window.setStatusBarColor` on Android 15+ (#358); wrappers match their AndroidX base so restore has no NU1608. Re-check, and drop if redundant, on each MAUI bump |
| HTTP factory | Microsoft.Extensions.Http 10.0.5 | Only for strategic privacy-safe online tools; offline by default |
| Logging | Microsoft.Extensions.Logging.Debug 10.0.5 | Debug-output logger only |
| Unit testing | xUnit 2.9.2 (VSTest runner) + NSubstitute 5.3.0 | Parallelization disabled (shared static `_dbService`) |
| Local database (native iOS, PrayerKit) | GRDB.swift 7.11.1 | Opens the existing SQLite file unchanged from Swift, with records and migrations; MIT license, open source; the approved database library (sqlite-net) is .NET only and cannot be called from Swift; approved in the 2.0.0 plan, epic #441, Persistence decision (GRDB over the existing SQLite file), 2026-10-28. |
| Language and UI toolkit (native Android) | Kotlin 2.5.0, Jetpack Compose through Compose BOM 2026.06.01 (`ui` 1.11.4, `material3` 1.4.0), `androidx.activity:activity-compose` 1.13.1 | Native Android. Apache 2.0. Compose 1.12 needs compileSdk 37. Decisions D1 to D19 named in these rows are in `docs/plans/2.0.0-android-native-brief.md#Decisions` (D1) |
| File sharing, package info and notifications (native Android) | `androidx.core:core` 1.18.0 | Native Android. Apache 2.0. `FileProvider`, `PackageInfoCompat` and `NotificationCompat`, at the version `activity-compose` already resolves. 1.19 needs compileSdk 37 |
| Navigation (native Android) | `androidx.navigation3:navigation3-runtime` and `navigation3-ui` 1.2.2, and `androidx.lifecycle:lifecycle-viewmodel-navigation3` 2.10.0 | Native Android. Apache 2.0. The lifecycle artifact scopes a `ViewModel` to its Navigation 3 entry, and 2.11 needs compileSdk 37 (D2) |
| Adaptive layout (native Android) | `androidx.compose.material3.adaptive:adaptive`, `adaptive-layout`, `adaptive-navigation` and `adaptive-navigation3` 1.3.0, `material3-adaptive-navigation-suite` 1.4.0 (Compose BOM), `androidx.window:window` 1.5.1 | Native Android. Apache 2.0. `adaptive-navigation3` 1.3.0 is its only stable release and needs compileSdk 37 (D3) |
| Local database (native Android, prayerkit) | `androidx.sqlite:sqlite` and `sqlite-bundled` 2.7.1 | Native Android. Apache 2.0. Hand-written SQL over the MAUI file as it is (D4) |
| Biometric auth (native Android) | `androidx.biometric:biometric` 1.1.0 | Native Android. Apache 2.0. 1.4.0 needs compileSdk 36.1 (D7). A Gradle constraint raises its transitive `androidx.fragment` to 1.8.9 (Apache 2.0). |
| Reading the 1.7.2 PIN (native Android) | `androidx.security:security-crypto` 1.1.0 | Native Android. Apache 2.0. Deprecated, and used only to read the file MAUI wrote (D8) |
| JSON and coroutines (native Android) | `kotlinx-serialization-json` 1.13.0, `kotlinx-coroutines-core` and `kotlinx-coroutines-android` 1.11.0 | Native Android. Apache 2.0 (D9) |
| Java APIs on Android 7 (native Android) | `com.android.tools:desugar_jdk_libs` 2.1.5 | Native Android. GPL 2.0 with the Classpath Exception. Core library desugaring for API 24 (D10) |
| Testing (native Android) | JUnit 4.13.2, `kotlinx-coroutines-test` 1.11.0, `androidx.test` `core`, `runner` and `rules` 1.7.0, `androidx.test.ext:junit` 1.3.0, `androidx.test.uiautomator:uiautomator` 2.4.1, Compose `ui-test-junit4`, `ui-test-junit4-accessibility` and `ui-test-manifest` 1.11.4 (Compose BOM) | Native Android. JUnit is EPL 1.0, the rest Apache 2.0 (D19) |

## Adding a dependency (the gate)
A new dependency is a PAUSE, not an autonomous call. Record what it buys, its license / OSS status, and why nothing approved suffices; a human approves before it's added.
> A new dependency is a PAUSE, not an autonomous call (milestone-driver implementer rule). Record what it buys, its license / OSS status, and why nothing approved suffices; open a GitHub issue labeled `needs decision` and get human approval before adding. Privacy-first: reject anything that phones home.

## Avoid / banned
Libraries explicitly not to use, and why.
> No analytics / telemetry SDKs, no account / auth / backend SDKs, no social-network SDKs (OS-native share sheets are fine — not a social feature), no cloud-sync libraries. Avoid obsolete MAUI APIs: `DisplayAlert` (use `DisplayAlertAsync`), `System.Timers.Timer` (use `IDispatcherTimer`), `Shell.PushModalAsync` (use `Shell.Current.Navigation.PushModalAsync`).
> Native Android: no Room, DataStore, Hilt or other injection library, Firebase, analytics or crash SDK, WorkManager, Accompanist, image loading library or `material-icons-extended` (`docs/plans/2.0.0-android-native-brief.md#Decisions`).
