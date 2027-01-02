# PracticingPrayer — guidance for AI coding agents

This file is committed and public. Machine-local, personal instructions (cross-machine handoffs, vault routing) live in `CLAUDE.local.md`, which is gitignored and loaded automatically alongside this file.

## Apps

| Tree | App | Ships |
|---|---|---|
| `PrayerApp/` | .NET MAUI, all platforms in 1.7.x | The 1.7.x app, removed after 2.0.0 is live on Play |
| `ios/` | Native SwiftUI, with domain logic in `ios/PrayerKit` | iPhone and iPad from 2.0.0 on (epic #441) |
| `android/` | Native Kotlin and Jetpack Compose, with domain logic in `android/prayerkit` | Android from 2.0.0 on |

`PrayerApp/` stays, unedited, until 2.0.0 is live on Play. The `prayer-app-*` skills describe only `PrayerApp/`. For `ios/`, follow `.project/conventions.md#File & folder layout` and `.project/design-philosophy.md#Layering & boundaries`, and copy the nearest existing screen. For `android/`, follow the same two sections and copy the nearest existing screen.

`android/` is the native Kotlin and Jetpack Compose Android app:

- Build: `./gradlew :app:assembleDebug`, run from `android/`.
- Unit tests and lint: `bash android/scripts/unit-tests.sh`.
- UI tests: `bash android/scripts/ui-tests.sh`, on the virtual devices `pp_api36`, `pp_tablet_api36` and `pp_fold_api36`.
- Version code: `2_000_000 + git rev-list --count HEAD`.

## Branching & merge discipline

The full branch model and contribution process are in [CONTRIBUTING.md](CONTRIBUTING.md) — that is the source of truth. Operational essentials for agents:

- **`master` and `dev` are branch-protected.** You cannot push to them directly. Every change reaches them through a pull request that passes the required `Unit Tests` CI check and is **squash-merged** (one commit per PR).
- **Never edit `dev` or `master` directly.** Before any edit, confirm `git branch --show-current` is not `dev`/`master`; if it is, create a branch first.
- **Branch from the right base:**
  - `feature/*`, `fix/*`, `release/*` → branch from `dev`
  - `hotfix/*` → branch from `master`
  - Android 2.0.0 work → branch from `android-2.0-refactor`, not `dev`, and open its pull requests into `android-2.0-refactor`
- **One concern per branch.** If a new concern surfaces mid-branch, branch separately off the appropriate base.
- **PR flow:** push the branch → `gh pr create --base <dev|master|android-2.0-refactor> --fill` → wait for CI green → `gh pr merge --squash --delete-branch`.
- **Closing issues:** `dev` is the default branch, so `Closes #N` in a PR auto-closes the issue when it merges into `dev`.
- **Dependabot** opens PRs against `dev`, the default branch. Version updates are configured in `.github/dependabot.yml`.
- **`release/*` and `hotfix/*` merge twice:** into `master` (then tag the release) **and** back into `dev`, so the fix isn't lost in the next release. Agents open these pull requests and stop. The maintainer merges into `master`, tags and publishes the GitHub Release, because publishing one ships to the stores (`.github/workflows/release.yml`).
- **`release/*` is optional ceremony:** cut one only when `dev` must keep moving while a build is frozen for stabilization / App Store review; otherwise `dev → master` directly is equivalent.
- **Commits are squashed**, so the PR title/description become the landed commit message — write them release-quality.

## Working in this codebase

- Read the file you're changing plus its direct callers/callees before editing.
- New behavior lands with tests; pure refactors are fine under existing green coverage.
- Before opening a PR, run the tests of the app the change touches. For epic #441 and any other change under `ios/`, run `swift test --package-path ios/PrayerKit` and no .NET tests, because they cover only the MAUI app in `PrayerApp/`. For a change under `android/`, run `bash android/scripts/unit-tests.sh`. For a change to `PrayerApp/` or the shared `contracts/`, run `bash scripts/unit-tests.sh`, which runs the .NET, Swift and Android suites.
- After a change in `ios/PrayerApp`, also run the app tests on `Test iPad`: `xcodebuild test -project ios/PrayerApp.xcodeproj -scheme PrayerApp -destination 'platform=iOS Simulator,name=Test iPad' -only-testing:PrayerAppTests`. The UI tests (`PrayerAppUITests`) run once at the end of the epic.
- Architecture and naming conventions: [ARCHITECTURE.md](ARCHITECTURE.md).
- Domain knowledge lives in **project skills** under [`.claude/skills/`](.claude/skills/) (`prayer-app-*`: database, viewmodels, views, services, navigation, theming, accessibility, ui-testing, unit-testing, platform, models). They auto-discover in Claude Code — consult the relevant one before working in that area.
- Source files are UTF-8 **without a BOM**. Some agent/editor file-write tooling injects a UTF-8 BOM into `.cs` files — byte-check changed files and strip any leading BOM before committing (the build and tests pass with a stray BOM, so nothing else catches it).

## E2E test isolation (non-negotiable)

The `PrayerApp.UITests` suite shares one Appium session and one seeded SQLite database (seeded **once** in `TestDataSeed.SeedAsync`, `noReset=true`, never re-seeded — see the `AppiumSetup` #164 block). A test that passes alone but fails inside the full suite ("in-suite drift") is almost always one of these two rules being broken — and the fix is the rule, **not** a longer timeout:

1. **Namespaced, self-owned test data.** A test that needs a pre-existing card, request, or collection must seed its **own uniquely-named** fixture (suffix it with the test's name) in `TestDataSeed`, and touch only that data. Never read data another test can mutate, and never let a destructive test (delete / move) operate on a shared fixture — a deleted or moved shared card silently breaks every test that runs after it. Keep the one-time seed; do **not** re-seed per test, which would trade away the suite's speed.

2. **Every test starts on Home.** Begin each test from a known nav root (the Home tab) so a prior test's deep navigation is never a precondition for the next. `ResetAppUIState` + `EnsureOnTab` must reliably land on Home first; nav-state must never leak between tests.

Both rules apply to the Android UI tests too (`android/app/src/androidTest` and `android/processdeath`): a test touches only data it seeded itself, and starts on Home.

## Simulators (shared with ios-budget-app)

This Mac keeps exactly five iOS simulators, shared with the ios-budget-app repo. Never create, boot, or address any other simulator, and never delete or rename these five. Address them by name. All five run the same iOS version, and the E2E default is `IOS_VERSION` in `PrayerApp.UITests/Infrastructure/TestConfig.cs` and `run-e2e-mac.sh`.

| Name | Device | Use |
|---|---|---|
| `Dev iPhone` | iPhone 17 Pro Max | Hand checks and App Store iPhone screenshots, both repos |
| `Dev iPad` | iPad Pro 13-inch (M5) | Hand checks and App Store iPad screenshots, both repos |
| `Test iPhone` | iPhone 17 Pro | ios-budget-app automated tests only |
| `Test iPad` | iPad (A16) | PracticingPrayer tests only (`IOS_SIMULATOR` default) |
| `Dev Duo` | iPhone Duo | Duo hand checks and screenshots |

- The `PrayerApp.UITests` E2E suite needs an iPad: the iPhone keyboard has no dismiss button, so `DismissKeyboardIfPresent` fails.
- Shut down any simulator you booted for hand checks when you finish.
- All three Android virtual devices, `pp_api36`, `pp_tablet_api36` and `pp_fold_api36`, are outside this set. `android/scripts/create-avds.sh` creates the tablet and the foldable where they are missing.

## Building issues (milestone-driver)

This repo uses [milestone-suite](https://github.com/kenmulford/milestone-suite). The driver's profile is `.milestone-config/driver.json` and the standing docs are in `.project/`.

- `/milestone-driver:solve-milestone <number or exact title>` builds a milestone in the order of its Wave list and merges one pull request into the `integrationBranch` of `driver.json`. `/milestone-driver:solve-issue <n>` does the same for one issue.
- The gates run `unitTestCmd`, and `e2eTestCmd` when an issue has the `ui` label.
- Only the `milestone-driver:implementer` agent edits `PrayerApp/**`, `PrayerApp.Tests/**`, `PrayerApp.UITests/**`, `ios/**` and `android/**`. The plugin's hook blocks the main session, so dispatch the implementer.
- An issue the driver can't build is parked with a question. Decisions listed in `.project/design-philosophy.md#One-way doors` stop and ask.

Non-negotiables: the Android app is native Kotlin and Jetpack Compose under `android/`, compiled with API 37 and targeting API 36. The iOS app is native Swift 6 under `ios/`, built with Xcode 27 and the iOS 27 SDK, minimum iOS 26.0.
