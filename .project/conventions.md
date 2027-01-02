# Conventions

<!--
Project doc (.project/). Cite as `.project/conventions.md#<section>`. This is the file the
implementer and coherence-reviewer lean on hardest — "reuse conventions" and
"does this fit the app?" both resolve here. Prefer pointing at a canonical
exemplar in the codebase (path:line) over prose. Keep ## headings stable — they
are citation anchors.
-->

## Naming
Files, types, functions, tests, branches.
> PascalCase types; `*ViewModel` / `*Page` / `*Service` suffixes in `PrayerApp/`; SQLite table names via `[Table("…")]` in `PrayerApp/`. Tests mirror the unit name + `Tests`. Branches: `feature/*`, `fix/*`, `release/*` off `dev`; `hotfix/*` off `master` (see CONTRIBUTING.md). Source files are UTF-8 without a BOM.
> Native Android (`android/`): PascalCase types and composables; state holders end in `ViewModel` or `Model`, screen files in `Screen` or `View`, test classes in `Tests`; a type ported from `ios/` keeps its Swift name; the package root is `com.multithreadedllc.prayercards`.

## File & folder layout
Where things go, and the shape of a feature.
> `PrayerApp/` holds `Views/`, `ViewModels/`, `Services/`, `Models/`, `Behaviors/`, `Converters/`, `Helpers/`, `Messages/`, `Resources/Styles/`, `Platforms/`. Views are grouped by feature (`Views/Prayer`, `Views/PrayerCard`, `Views/PrayerTime`, `Views/Tags`, `Views/Boxes`, `Views/Confidential`, `Views/Settings`, `Views/Onboarding`, `Views/Backup`, plus shared controls in `Views/Shared`). Unit tests in `PrayerApp.Tests/` (source linked via `<Compile Include>`); Appium E2E in `PrayerApp.UITests/`.
> Native iOS tree: `ios/PrayerApp/` (app target, SwiftUI views grouped by feature: `Home`, `Prayers`, `Cards`, `Collections`, `Tags`, `PrayerTime`, `Reminders`, `Onboarding`, `Confidential`, `Backup`, `Sharing`, `Settings`), `ios/PrayerKit/` (local SwiftPM package, no SwiftUI; `Sources/PrayerKit/<domain>/`, `Tests/PrayerKitTests/`), `ios/PrayerAppTests/`, `ios/PrayerAppUITests/` (XCUITest), `ios/Configuration/` (`.xcconfig`, Info.plist), `ios/PrayerApp.xcodeproj`; domain folder names match on both sides of the package boundary and an empty domain folder holds a `.gitkeep`, never a stub; `contracts/` at the repo root holds wire-format fixtures shared by the .NET and Swift suites (`contracts/app-group/pending-import.golden.json`).
> Native Android tree: `android/app/` (Jetpack Compose; `src/main/kotlin/com/multithreadedllc/prayercards/` holds the shell and shared components at its root, features in `backup`, `cards`, `collections`, `confidential`, `home`, `import`, `notifications`, `onboarding`, `prayers`, `prayertime`, `reminders`, `settings`, `sharing`, `tags`, and `ui/` with `ui/theme/`; `src/test/` JVM tests, `src/androidTest/` Compose UI tests), `android/prayerkit/` (Kotlin JVM module, no Compose or Android UI import; `src/main/kotlin/com/multithreadedllc/prayercards/prayerkit/<domain>/`, `src/test/`), `android/processdeath/` (tests that end the app's process), `android/scripts/`, `android/gradle/libs.versions.toml`. The Kotlin suites read the same `contracts/` fixtures.

## Test patterns
Where tests live, how they're named, fixtures/factories, and what a good test looks like.
> `PrayerApp.Tests` targets `net10.0` and LINKS source files from the main project (not a project reference — the main project targets mobile only); add a matching `<Compile Include>` for each new non-MAUI service or model. NSubstitute mocks `IDBService`; `SetDBService()` runs in each test constructor. xUnit, parallelization disabled. TDD red→green for new behavior. Run: `dotnet test PrayerApp.Tests/PrayerApp.Tests.csproj`.
> Native Android (`android/`): JUnit 4 JVM tests with hand-written fakes and no mocking library, `kotlinx-coroutines-test` for coroutines and the bundled SQLite driver for databases. Compose UI tests are instrumented (`android/app/src/androidTest`), each seeds its own data, and one that launches the app starts on Home. Run: `bash android/scripts/unit-tests.sh` and `bash android/scripts/ui-tests.sh`.

## Canonical exemplars (mirror these)
The reference implementations to copy when building something similar. Point at real code.

| For… | Mirror | Notes |
|---|---|---|
| A new page + ViewModel | `PrayerApp/Views/Prayer/PrayerListPage.xaml` (+ `.xaml.cs` + ViewModel) | PageSync OnAppearing load; ISyncableViewModel; compiled bindings (`x:DataType`) |
| A grouped / card CollectionView | `PrayerApp/Views/PrayerCard/PrayerCardsPage.xaml` | CollectionView grouping; `PrayerCardBorder`; empty / loading states |
| A service (cache + message bus) | `PrayerApp/Services/` (singleton services) | `_cache` nulled on write; WeakReferenceMessenger publish cascade |
| A settings / form page | `PrayerApp/Views/Settings/AppSettingsPage.xaml` | label-above-field, full-width forms |
| A native list screen + model | `ios/PrayerApp/Tags/TagsView.swift` + `TagsModel.swift` | `@Observable` model, actions in `TagsToolbar.swift` |
| A native editor sheet | `ios/PrayerApp/Tags/TagEditorView.swift` + `TagEditorModel.swift` | Presented with `.sheet` |
| A native store | `ios/PrayerKit/Sources/PrayerKit/Tags/TagStore.swift` | GRDB, no SwiftUI import |
| An Android list screen + state holder | `android/app/src/main/kotlin/com/multithreadedllc/prayercards/tags/TagsScreen.kt` + `TagsViewModel.kt` | `StateFlow` state, injected dispatcher |
| An Android editor screen | `android/app/src/main/kotlin/com/multithreadedllc/prayercards/tags/TagEditorScreen.kt` + `TagEditorModel.kt` | `EditorScaffold` |
| An Android store | `android/prayerkit/src/main/kotlin/com/multithreadedllc/prayercards/prayerkit/tags/TagStore.kt` | `androidx.sqlite`, no Android UI import |
| An Android JVM test | `android/app/src/test/kotlin/com/multithreadedllc/prayercards/tags/TagsViewModelTests.kt` | hand-written fakes |
| An Android Compose UI test | `android/app/src/androidTest/kotlin/com/multithreadedllc/prayercards/tags/TagEditorScreenTests.kt` | its own database per test |

## Commits & PRs
Message format and PR expectations.
> Squash-merge, one commit per PR — the PR title/description become the landed commit message (write them release-quality). `feature/*` → PR `--base dev`; the `Unit Tests` CI check must pass. `master` and `dev` are branch-protected (no direct push). `dev` is the default branch, so `Closes #N` auto-closes the issue on merge to `dev`. See CONTRIBUTING.md.

## Versioning
Does the project follow semantic versioning? If so, **where the version lives** (e.g. `pyproject.toml`, `package.json`, `*.csproj`, a `VERSION` file) and the **bump cadence** (per feature / milestone). When semver is on, `milestone-driver` applies the bump per PR and `milestone-feeder` names milestones as versions so the driver can derive the target.
> SemVer. Native Android (`android/`): the version name is `versionName` in `android/app/build.gradle.kts` and is bumped by hand at release milestones; the version code is `2_000_000 + git rev-list --count HEAD` (a shallow clone fails the build), is **not** part of the tag, and the offset keeps it above every MAUI build. `Directory.Build.props` still versions `PrayerApp/`. Release record is canonical in GitHub: tag the marketing version with a `v` prefix (e.g. `v1.7.2`; tags before `v1.7.1` are unprefixed) on `master`, publish a GitHub Release, and close the milestone. Note: milestone-driver's auto-bump targets `.claude-plugin/plugin.json`, which this app does not use — version bumps here are manual.
>
> Native iOS (`ios/`): `MARKETING_VERSION` in `ios/Configuration/Shared.xcconfig` is bumped by hand at release milestones. **Build number: Xcode manages it at upload.** `CURRENT_PROJECT_VERSION` stays `1` there, and the Organizer's "Manage version and build number" distribution option sets each upload's build number, so never bump it by hand (Apple, Preparing your app for distribution, "Set the version number and build string"). Read the build number on the Organizer's review screen before uploading: Xcode can keep `1` while App Store Connect holds higher builds of the same version, and TestFlight then lists the new build below them until they are expired. The app and the share extension both read it from `Shared.xcconfig`, so their build numbers always match.

## Collection lists under protection
How the native app names collections while protection is on.
> A list or picker that names collections builds them with `CollectionProtection.listed` and draws each name with `CollectionNameLabel` (`ios/PrayerApp/Cards/MoveToCollectionSheet.swift`), so Hidden ones are left out and Locked ones are marked while locked.

## Sheets that survive a fold
Where the native app attaches sheets that hold unsaved work.
> An editor or choice sheet opened from a page or button that folding a Duo rebuilds is presented from the screen's root, as `detailEditorSheets()` does (`ios/PrayerApp/DetailEditorSheets.swift`), so it keeps its unsaved text and selections.

## Reminder rebuilds
How the native app schedules reminders again after a change.
> App code rebuilds reminders through `AppServices` (`reconcileReminders()` or `reminders`, `ios/PrayerApp/AppServices.swift`) and never through a `ReminderScheduler` of its own, because only that path runs one rebuild at a time.

## Card changes that lower protection
How the native app asks for the owner check before a card loses protection.
> A view that saves, moves, archives or unarchives an existing card asks whether the change lowers protection and runs the write through `ConfidentialSession.changeCard(lowering:)` (`ios/PrayerApp/Confidential/ConfidentialSession.swift`), passing its answer on as `ownerVerified`, as `ios/PrayerApp/Cards/CardDetailView.swift` does.

## Announcements as focus moves
How the native app posts a message VoiceOver speaks while focus is moving.
> A message VoiceOver speaks as focus moves is posted through `HighPriorityAnnouncement.post` (`ios/PrayerApp/HighPriorityAnnouncement.swift`), because it cuts off a message at the default priority. A model or flow takes it as an `announce` parameter that defaults to it, so a test can record the message, as `ios/PrayerApp/Tags/TagsModel.swift` does.

## Toolbar overflow actions
Where the native app puts the actions that do not fit a page's toolbar.
> On iOS 27 a page's overflow actions go in `ToolbarOverflowMenu`, and a More menu of the app's own is built only for earlier systems, because it can land inside the system's More menu (`ios/PrayerApp/Cards/CardDetailView.swift`).

## Field placeholders
How the native app draws the placeholder of a text field.
> A visible text field passes its placeholder as a `prompt` styled with `.secondaryText`, because the system placeholder color is too faint (`ios/PrayerApp/Tags/TagEditorView.swift`).

## Destructive buttons on a page
How the native app draws a destructive button in a form or list.
> A destructive button in a form or list page keeps the destructive role and draws its `Text` label in `.errorRed`, because the system red is too faint in light (`ios/PrayerApp/Backup/PassphraseSheet.swift`).

## Android stored names under test
How the Android app names what it stores on the device or registers with the system.
> An Android class that owns a SharedPreferences file or a system ID takes its name as a parameter that defaults to the real one, so a test uses its own and leaves the app's alone (`android/app/src/main/kotlin/com/multithreadedllc/prayercards/confidential/PinRecord.kt`).

## String catalog order
How a new text entry goes into the native app's string catalog.
> A new entry goes in Finder order (`localizedStandardCompare`: case ignored, numbers by value) and in Xcode's spacing (`"key" : {`), because Xcode rewrites a catalog that differs when the project is opened and leaves uncommitted changes behind (`ios/PrayerApp/Localizable.xcstrings`). This prints `true` from the repo root when both hold: `swift -e 'import Foundation; let d = FileManager.default.contents(atPath: "ios/PrayerApp/Localizable.xcstrings")!; print(try JSONSerialization.data(withJSONObject: JSONSerialization.jsonObject(with: d), options: [.prettyPrinted, .sortedKeys, .withoutEscapingSlashes]) == d)'`

## Kotlin enum entries
How the Android code names enum entries and maps them to stored values.
> Kotlin enum entries are PascalCase, and a stored or wire string is mapped by a property instead of by the entry name (`OnboardingStage.persistedStep` in `android/prayerkit/src/main/kotlin/com/multithreadedllc/prayercards/prayerkit/onboarding/OnboardingCoordinator.kt`).

## Shared prayerkit test helpers
Where the Android module keeps the test helpers its test files share.
> A prayerkit test helper that two or more test files need is declared once, as internal, in `TestSupport.kt` (`withContractCopy` in `android/prayerkit/src/test/kotlin/com/multithreadedllc/prayercards/prayerkit/TestSupport.kt`).

## Failed reads that a newer read replaced (Android)
What a canceled read writes when it still fails.
> A ViewModel or model read that a newer read can cancel calls `currentCoroutineContext().ensureActive()` in its general catch block before writing a failure state (`android/app/src/main/kotlin/com/multithreadedllc/prayercards/tags/TagsViewModel.kt`).

## Session lock in view model reads (Android)
What a view model does with rows and names read while the session was unlocked.
> A ViewModel whose state holds names or rows read with the session unlocked takes `session.isUnlocked` into its one query flow, and drops those rows in the session collector as a lock comes and discards an unlocked result that returns after one, both decided by `ConfidentialSession.isOutdated` (`android/app/src/main/kotlin/com/multithreadedllc/prayercards/tags/TagsViewModel.kt`).

## TalkBack's place on a page (Android)
How the Android app lets TalkBack be brought back to a control or row.
> A control a person returns to carries `Modifier.keepsFocus(name)`, and a list row carries `Modifier.talkBackStop` with the id name that its list passes in `ListRows`, because TalkBack is brought back by that name (`keepsFocus("new-tag")` and `TagRow` in `android/app/src/main/kotlin/com/multithreadedllc/prayercards/tags/TagsScreen.kt`).

## Sheets and spinners with animations removed (Android)
What the Android app draws for a bottom sheet and a circular spinner.
> A bottom sheet is `AppModalBottomSheet` and a circular spinner is `AppProgressIndicator`, never the material3 call, so both respect the removed-animations setting (`android/app/src/main/kotlin/com/multithreadedllc/prayercards/tags/TagFilterMenu.kt`).
