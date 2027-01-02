# Practicing Prayer — Architecture

> Architecture, conventions, and known gotchas for the Practicing Prayer codebase.

This document covers the native Kotlin and Jetpack Compose Android app in `android/`, which ships from 2.0.0 on, and the .NET MAUI app in `PrayerApp/`, the 1.7.x app. The native iOS app is in `ios/`. Its layout is in [.project/conventions.md](.project/conventions.md) and its layering in [.project/design-philosophy.md](.project/design-philosophy.md).

---

## Vision

- Digital tool for personal prayer/worship — prayer cards, requests, prayer time sessions
- Privacy-first: fully offline, no accounts, no backend, no social features
- Will NOT integrate with Church CRM/ChMS systems — others don't need access to this data
- Core loop: **prayer cards → prayer requests → prayer time**. Everything else supports this.
- Tags, colors, and organization features serve user personalization — not the core
- Audience: niche app store listing for anyone seeking a prayer journaling tool
- May integrate with strategic online tools that deepen the experience without violating privacy-first principle
- Priorities: security, stability, UX above all

---

## Tech Stack

**Native Android (`android/`)**, with library versions from `android/gradle/libs.versions.toml`:

| Package                  | Version    | Notes                                   |
| ------------------------ | ---------- | --------------------------------------- |
| Kotlin                   | 2.5.0      | Java 17                                 |
| Android Gradle Plugin    | 9.5.3      | Gradle 9.9.4 wrapper                    |
| Jetpack Compose BOM      | 2026.06.01 | Material 3                              |
| Navigation 3             | 1.2.2      | one back stack per tab                  |
| Lifecycle                | 2.10.0     | view models per navigation entry        |
| Material 3 Adaptive      | 1.3.0      | list and detail panes                   |
| Window                   | 1.5.1      | window size and fold                    |
| androidx.sqlite          | 2.7.1      | bundled driver                          |
| Biometric                | 1.1.0      | unlock for Confidential Cards           |
| Security Crypto          | 1.1.0      | reads the 1.7.2 PIN record              |
| kotlinx.coroutines       | 1.11.0     |                                         |
| kotlinx.serialization    | 1.13.0     |                                         |
| JUnit                    | 4.13.2     | unit tests                              |

**The 1.7.x app (`PrayerApp/`)**:

| Package                  | Version | Notes                                                            |
| ------------------------ | ------- | ---------------------------------------------------------------- |
| .NET MAUI                | 10      | `net10.0-android`, `net10.0-ios`                                 |
| CommunityToolkit.Mvvm    | 8.4.1   | `ObservableObject` only — explicit `SetProperty` + `new (Async)RelayCommand`; no source generators |
| CommunityToolkit.Maui    | 14.0.1  | Requires `Microsoft.Maui.Controls >= 10.0.41` — do not downgrade |
| sqlite-net-base          | 1.9.172 | Active Record model pattern; with SQLitePCLRaw.bundle_e_sqlite3 3.0.3 |
| Plugin.LocalNotification | 14.0.0  | Local push notifications                                         |
| Oscore.Maui.Biometric    | 2.5.1   | Biometric unlock for Confidential Cards                          |
| xUnit                    | 2.9.2   | Unit tests                                                       |
| NSubstitute              | 5.3.0   | Test mocking                                                     |

---

## Architecture

**Native Android (`android/`)**

```
android/app (Jetpack Compose)
  └── android/prayerkit (Kotlin JVM: domain and data)
        └── SQLite (androidx.sqlite)
```

- The one dependency direction is `app` to `prayerkit`. `prayerkit` imports no Compose or Android UI framework class: it is a Kotlin JVM module with no Android dependency, and `ModuleBoundaryTest` checks it.
- `android/processdeath` is a third module, of instrumented tests that end the app's process.
- `AppServices` holds the stores and services and takes them by constructor injection. `PracticingPrayerApplication` builds it, and there is no injection library.
- View models hold screen state, mostly as `StateFlow`, and call the blocking stores on an injected dispatcher. A screen's view model is scoped to its navigation entry.
- Navigation 3: `Navigator` keeps one back stack per tab (`AppTab`: Home, Cards, Prayers, Tags, Settings), and `AppShell.kt` shows it in a `NavDisplay`.
- `FoldLayout` picks the layout from the window size and the fold.

**Data from 1.7.2, used in place**

- **Database:** `filesDir/prayer_app.db`, the same file, with no schema change beyond `SchemaUpkeep`.
- **Settings:** the default SharedPreferences file, with the same keys. The native app adds `NativeRemindersMigrated` and `ReminderSetTicks`.
- **PIN:** the 1.7.2 PIN record is read once from the MAUI secure storage file, moved to a file in `noBackupFilesDir` that a key in the Android Keystore seals, and the old file is kept. A file that cannot be read is an error and never reads as no PIN.
- **Reminders:** alarms are rebuilt from the database, one per prayer: when the database opens, after a change, when an alarm fires, and after an app update, a restart, a time or time zone change or a grant of exact alarm access. Notifications post on the `prayer_reminders` channel, and the 1.7.2 plugin's alarms are cancelled once.

**The 1.7.x app (`PrayerApp/`)**

```
Views (XAML)
  └── ViewModels (CommunityToolkit.Mvvm)
        └── Services (singletons, cached)
              └── Models (Active Record, SQLite)
                    └── IDBService / DBService
```

- **Models** carry persistence via a static `IDBService` reference set in `MauiProgram.cs`. Each model has `SaveAsync()`, `DeleteAsync()`, `LoadAsync(id)`, `LoadAllAsync()`, plus type-specific queries.
- **Services** are registered as singletons. Cache pattern: read → populate `_cache` → return; write → null `_cache` → return.
- **ViewModels** take services by constructor injection (registered `AddTransient` in `MauiProgram.cs`) and keep a parameterless constructor that chains to it via `IPlatformApplication.Current!.Services.GetRequiredService<>()`, so unit tests inject fakes and XAML can still construct them.
- **Messaging**: services publish the records in `Messages/EntityChangedMessage.cs` through the injected `IMessenger`; ViewModels re-sync on them.
- **Navigation**: Shell with 5 tabs (Home, Cards, Prayers, Tags, Settings). ViewModels navigate and show dialogs through `INavigationService` (`ShellNavigationService`), whose `PushModalOnUiThreadAsync` / `PushModalWithNavigationBarAsync` wrap `Shell.Current.Navigation.PushModalAsync`. Route params via `IQueryAttributable.ApplyQueryAttributes()`.

---

## Database Schema

| Table               | Key columns                                                                                                     |
| ------------------- | --------------------------------------------------------------------------------------------------------------- |
| `PrayerCard`        | Id, Title, CanNotify, PrayerFrequency, IsAnswered, IsFavorite, IsSystem, IsImported, ProtectionMode, BoxId, PreArchiveBoxId, SystemKey, CreatedAt, UpdatedAt |
| `PrayerRequest`     | Id, PrayerCardId (FK), Title, Details, CanNotify, PrayerFrequency, NotifyHour, NotifyMinute, NotifyDayOfWeek, NotifyDayOfMonth, NotifyDate, IsImported, IsAnswered, AnsweredAt, CreatedAt, UpdatedAt |
| `PrayerTag`         | Id, Name, Color (hex, nullable), IsSystem, CreatedAt, UpdatedAt                                                 |
| `PrayerCardTag`     | Id, PrayerCardId (FK), PrayerTagId (FK), PrayerRequestId (FK), CreatedAt                                        |
| `PrayerInteraction` | Id, PrayerId (FK), InteractionType, InteractionAt, CreatedAt, UpdatedAt                                         |
| `CardBox`           | Id, Name, IsSystem, SystemKey, SortOrder, ProtectAllCards, CardProtectionMode, CreatedAt, UpdatedAt             |
| `UserColor`         | Id, HexValue, IsDefault, CreatedAt                                                                              |

- `android/` opens the same tables and changes the schema only in `SchemaUpkeep.kt`
- The `PrayerApp/` `Prayer` model uses `[Table("PrayerRequest")]` — the SQLite table is `PrayerRequest`, not `Prayer`
- In `PrayerApp/`, schema migrations live in `DBService.UpdateSchema()`

---

## Conventions

### Git

- Feature branches off `dev`, PRs target `dev`, `master` updated at release milestones
- Branch naming: `feature/<short-name>` (e.g., `feature/f7-home-personalization`)

### Styling

`android/` takes its colors and type from `ui/theme/` (see [.project/design-system.md](.project/design-system.md)). In `PrayerApp/`:

- Full light and dark mode support via `AppThemeBinding` — never hardcode hex in XAML or C#
- Use `StaticResource` color tokens from `Resources/Styles/Colors.xaml`
- Card borders: `Style="{StaticResource PrayerCardBorder}"` on every card-wrapping `Border`
- Named styles for reusable patterns in `Resources/Styles/Styles.xaml`
- Any time a new style is defined in code, always verify the key exists in Styles.xaml or Colors.xaml.

### Forms

In `PrayerApp/`:

- Label above field, both full-width (`VerticalStackLayout` with `FormLabel` above input)
- Never use side-by-side label+field layout

---

## Testing

- `android/prayerkit/src/test` and `android/app/src/test` hold JVM tests (JUnit 4, hand-written fakes, no mocking library), run with Android lint by `bash android/scripts/unit-tests.sh`. The `prayerkit` tests read the shared fixtures in `contracts/`.
- `android/app/src/androidTest` holds Compose UI tests and `android/processdeath` the tests that end the app's process. `bash android/scripts/ui-tests.sh` runs both on the virtual devices `pp_api36`, `pp_tablet_api36` and `pp_fold_api36`.
- `PrayerApp.Tests/` targets `net10.0` — links source files from main project (not project reference, since main targets mobile only)
- NSubstitute mocks `IDBService`; static `SetDBService()` called per-test constructor
- Parallelization disabled (`[assembly: CollectionBehavior(DisableTestParallelization = true)]`) — model static `_dbService` is shared state
- When adding a new non-MAUI service/model, add a matching `<Compile Include>` in `PrayerApp.Tests.csproj`
- CI: `.github/workflows/ci.yml` runs `Unit Tests`, `Android Build` (the Android head of `PrayerApp/`), `Android Tests` and `Swift Tests` on push to `master`/`dev`/`feature/**`/`fix/**`/`release/**`/`hotfix/**` and on PRs to `master`/`dev`. On a PR, each job runs its test or build steps only when the files it covers change
- Release: publishing a GitHub Release runs `.github/workflows/release.yml`, which runs the `android release` lane of `fastlane/Fastfile`. The lane builds the signed App Bundle of `android/app` with Gradle, checks it with `android/scripts/release-check.sh` against the highest version code on Play, and uploads it to the Play production track as a draft, which a person sends for review in the Play Console. The native iOS app is archived and uploaded from the Xcode Organizer
- Dependabot (`.github/dependabot.yml`) opens weekly grouped minor/patch PRs against `dev` for NuGet, Bundler and GitHub Actions
- Running the Appium UI test suite is documented in [docs/RUNNING_UITESTS.md](docs/RUNNING_UITESTS.md)

---

## Known Gotchas

These apply to `PrayerApp/`, except the PAT scope row.

| Gotcha                             | Detail                                                                       |
| ---------------------------------- | ---------------------------------------------------------------------------- |
| `Shell.PushModalAsync` removed     | Use `Shell.Current.Navigation.PushModalAsync(page)`                          |
| `DisplayAlert` deprecated          | Use `DisplayAlertAsync` instead                                              |
| Timers must use `IDispatcherTimer` | Not `System.Timers.Timer` — MAUI requires UI thread timers                   |
| Package version lock               | `CommunityToolkit.Maui 14.0.1` requires `Microsoft.Maui.Controls >= 10.0.41` |
| Prayer table name mismatch         | `Prayer` model → `[Table("PrayerRequest")]` SQLite table                     |
| SQLite page size warning           | XA0141 re: Android 16 16KB pages — third-party issue, no action needed       |
| PAT scope for CI                   | Pushing `.github/workflows/` requires `workflow` scope on GitHub PAT         |
| BindableLayout + AppThemeBinding   | `AppThemeBinding` inside a keyed Style doesn't reliably propagate to all BindableLayout children. Use inline color bindings for BoxView/dividers inside BindableLayout DataTemplates. Exception to the "no inline colors" rule. |
| Cross-context bindings (XC0045/XC0023) | Never use `x:DataType="{x:Null}"` — trades one warning for another across MAUI versions. Use code-behind `Tapped` handler + pattern-match `BindingContext` instead. See `TagPickerPage.xaml.cs OnSuggestionTapped`. |

---

## Key Files

- `android/app/src/main/kotlin/com/multithreadedllc/prayercards/AppServices.kt`: the app's stores, services and state
- `android/app/src/main/kotlin/com/multithreadedllc/prayercards/AppShell.kt` and `Navigator.kt` beside it: the shell and navigation
- `android/prayerkit/src/main/kotlin/com/multithreadedllc/prayercards/prayerkit/data/SchemaUpkeep.kt`: the Android schema upkeep
- `android/gradle/libs.versions.toml`: Android library versions
- `android/scripts/`: Android test, virtual device, upgrade and release-check scripts
- `docs/plans/2.0.0-android-native-brief.md` and `docs/designs/android-2-0-0-native-app/`: the Android rebuild brief and designs
- `docs/plans/` — active screenshot runbooks (completed plans archived to `docs/archive/`)
- `docs/plans/app-store-screenshots.md` — iOS screenshot runbook (devices, seed data, capture commands)
- `docs/plans/UX-22-android-screenshots.md` — Android screenshot runbook (emulators, seed data, adb commands)
- `screenshots/` (gitignored, local only, because captures are build artifacts): app store screenshots and `android/prayer_app_seed.db`
- `docs/research/` — investigation notes
- `docs/RUNNING_UITESTS.md` — Appium UI test suite setup and running guide
- `docs/archive/` — completed plan/spec docs (historical reference)
