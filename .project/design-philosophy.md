# Design philosophy

<!--
Part of your project docs (.project/). Tools read and cite this file as
`.project/design-philosophy.md#<section>`. Fill every [TBD]. A section left as
[TBD] is treated as "not specified" — tools fall back to inferred repo
convention rather than ground on a placeholder. Humans own this file; tools may
*propose* changes but never rewrite it. Keep the ## headings stable — they are
citation anchors. Add new sections by appending, not renaming.
-->

## Architectural stance
What kind of system is this, and what does it fundamentally optimize for?
> Layered MVVM client for personal prayer & worship — prayer cards, prayer requests, and prayer-time sessions. Optimizes for privacy, stability, and UX above all: fully offline, no accounts, no backend, no social features. Core loop is prayer cards → prayer requests → prayer time; tags, colors, and organization serve personalization, not the core.
> The Android app is native Kotlin and Jetpack Compose under `android/`, and the 1.7.x app in `PrayerApp/` is .NET MAUI.

## Layering & boundaries
The layers and the allowed dependency directions — what may depend on what, and what must never.
> In `PrayerApp/`: Views (XAML) → ViewModels (CommunityToolkit.Mvvm) → Services (singletons, cached) → Models (Active Record, SQLite) → IDBService/DBService. Strict downward dependency; a layer never reaches around its neighbor. ViewModels take services by constructor injection (registered `AddTransient` in `MauiProgram.cs`) and keep a parameterless constructor that chains to it via `IPlatformApplication.Current!.Services.GetRequiredService<>()`, so tests inject fakes and XAML can still construct them. Models carry persistence via a static `IDBService` set in `MauiProgram.cs`.
> The native iOS app under `ios/` has one dependency direction, the `PrayerApp` app target to `PrayerKit`; the app target takes no package dependency but `PrayerKit`, and `PrayerKit` never imports SwiftUI, so domain logic runs under `swift test` with no view code.
> The native Android app under `android/` has one dependency direction, the `app` module to `prayerkit`; `prayerkit` never imports Compose or the Android UI framework, so domain logic runs in plain JVM tests. `AppServices` passes dependencies in by constructor.

## What we optimize for
Ranked priorities, and the explicit non-goals that follow from them.
> Ranked: 1) security & privacy, 2) stability, 3) UX. Non-goals that follow: no cloud sync / accounts / backend, no social features, no church CRM/ChMS integration (others don't need this data), no premature generalization. Tags / colors / organization are personalization, never core.

## One-way doors
Decisions that require human sign-off *before* they're made — irreversible or expensive-to-reverse choices.
> Require human sign-off before they're made: adding any third-party dependency (PAUSE — see `library-manifest.md`); SQLite schema / migration changes (`DBService.UpdateSchema()`); anything introducing a network, account, or backend dependency (violates privacy-first); the display-version bump at a release milestone. Build SDKs are non-negotiable: MAUI .NET 10 for `PrayerApp/`, Xcode 27 / iOS 27 SDK (native app minimum iOS 26.0), Android API 36 (the native Android app compiles with API 37 and targets API 36).
> Native Android (`android/`) also needs sign-off for: a schema change beyond `SchemaUpkeep`; the settings file or its keys; the PIN record; the application ID, signing key or launcher alias; the notification channel ID; the version code formula; `minSdk`.

## Error & failure philosophy
How the system handles and surfaces failure: fail-open vs fail-closed, the user-facing error policy, logging expectations.
> Fail safe for user data — never lose a prayer or card. Surface user-facing errors via `DisplayAlertAsync` in `PrayerApp/`; being offline-only, there is no network-error class. Build-time version stamping fails loudly on a shallow clone rather than shipping a wrong version. Diagnostic instrumentation (e.g. PerfLog) is commented out, not deleted, so a future debug pass re-enables it with one revert.
> Native Android (`android/`): a failed list shows its error state with a retry; a PIN record that cannot be read never reads as no PIN; a database that fails to open gets its own screen; a restore keeps the old data until the restored database opens; logs carry the exception class only.

## Testing philosophy
What we test, at what level, and what "verified" means before a change is done.
> TDD-first for new behavior (red→green); test-after only for pure refactors under green. In `PrayerApp/`, unit-test all non-MAUI logic (ViewModels, Services, Models) in `PrayerApp.Tests` (net10.0, links source files, NSubstitute mocks `IDBService`). One Appium E2E per user-visible flow in `PrayerApp.UITests` (`run-uitests.ps1`). A bug fix starts with a failing test. "Verified" = unit suite green plus, for UI-touching changes, the E2E gate.
> Native Android (`android/`): JVM tests and lint (`bash android/scripts/unit-tests.sh`) cover `prayerkit` and the app's state holders; instrumented Compose tests and the `processdeath` module (`bash android/scripts/ui-tests.sh`) cover the screens and process death; the `contracts/` fixtures check the formats shared with the other apps, and `android/scripts/upgrade-gate.sh` checks an upgrade over 1.7.2.
