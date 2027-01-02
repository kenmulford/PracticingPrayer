# Practicing Prayer

[![License: GPL-3.0](https://img.shields.io/badge/license-GPL--3.0-blue.svg)](LICENSE.txt)
[![CI](https://github.com/kenmulford/PracticingPrayer/actions/workflows/ci.yml/badge.svg)](https://github.com/kenmulford/PracticingPrayer/actions/workflows/ci.yml)

A privacy-first prayer journal for iOS and Android. Prayer cards, prayer requests, and a focused "Prayer Time" session — all stored locally on your device. No accounts, no cloud sync, no analytics, no backend.

> **Status:** Active project. Available on Google Play and the App Store · [practicingprayerapp.com](https://practicingprayerapp.com)

<p align="center">
  <a href="https://apps.apple.com/us/app/practicing-prayer/id6760680234"><img src="https://tools.applemediaservices.com/api/badges/download-on-the-app-store/black/en-us?size=250x83" alt="Download on the App Store" height="60"></a>
  &nbsp;
  <a href="https://play.google.com/store/apps/details?id=com.multithreadedllc.prayercards"><img src="https://play.google.com/intl/en_us/badges/static/images/badges/en_badge_web_generic.png" alt="Get it on Google Play" height="60"></a>
</p>

<p align="center">
  <img src="https://raw.githubusercontent.com/kenmulford/PracticingPrayer/a0fc2950153688daf63a8bff354196715d8348a2/screenshots/android/phone/light/01-home-dashboard.png" alt="Home dashboard, light mode" width="300">
  <img src="https://raw.githubusercontent.com/kenmulford/PracticingPrayer/a0fc2950153688daf63a8bff354196715d8348a2/screenshots/android/phone/dark/01-home-dashboard.png" alt="Home dashboard, dark mode" width="300">
</p>

## What it is

Practicing Prayer organizes prayer around three primitives:

- **Prayer cards** — a topic, person, or theme you return to over time
- **Prayer requests** — specific items inside a card, with answered/unanswered state and a date when answered
- **Prayer time** — a focused session that walks through your cards and requests

Everything lives in a local SQLite database. There are no user accounts, no telemetry, and nothing leaves the device unless you explicitly export or share. Tags, colors, and collections exist for personal organization, but the three primitives above are the core loop.

## Privacy

Practicing Prayer is offline-first by design:

- **All data is stored locally** in a SQLite database on the device. No cloud sync, no remote backup.
- **No accounts.** No sign-up, no login, no identity. The app does not know who you are.
- **No telemetry, no analytics.** The app makes no network requests for usage tracking, crash reporting, or any other purpose.
- **No backend.** There is no server-side component to this project.
- **No third-party integrations** with church management or social platforms.
- **Sharing is opt-in.** When you tap "share", the OS share sheet is invoked with a payload you control. The app never shares without your explicit action.
- **Notifications are local.** Prayer reminders are scheduled on-device via the OS notification system; they do not require network access.

## Tech stack

From 2.0.0 on, the apps that ship are `android/` and `ios/`:

- **`android/`**: native Kotlin and Jetpack Compose with Material 3, Navigation 3, `androidx.sqlite`, and the domain logic in `android/prayerkit`
- **`ios/`**: native Swift and SwiftUI with GRDB, and the domain logic in `ios/PrayerKit`

The 1.7.x app in `PrayerApp/` uses:

- **.NET MAUI 10** targeting `net10.0-android` and `net10.0-ios`
- **CommunityToolkit.Mvvm** — `ObservableObject` + explicit `SetProperty` / `RelayCommand`
- **CommunityToolkit.Maui** — popups and platform helpers
- **sqlite-net-pcl** — Active Record-style model layer
- **Plugin.LocalNotification** — local prayer reminders
- **xUnit + NSubstitute** — unit tests

`PrayerApp/` stays, unedited, until 2.0.0 is live on Play.

## Build and run

From 2.0.0 on, `android/` and `ios/` are the apps that ship.

### Android (`android/`)

You'll need JDK 17 and the Android SDK with API 37, found through `ANDROID_HOME`. Run the build from `android/`:

```bash
./gradlew :app:assembleDebug
```

Run the tests from the repo root:

```bash
# JVM tests and Android lint
bash android/scripts/unit-tests.sh

# UI tests on the virtual devices pp_api36, pp_tablet_api36 and pp_fold_api36
bash android/scripts/ui-tests.sh
```

The version code is `2_000_000 + git rev-list --count HEAD`, so the app builds only from a full clone. A release build is signed when `ANDROID_KEYSTORE_PATH`, `ANDROID_SIGNING_STORE_PASS` and `ANDROID_SIGNING_KEY_PASS` are all set.

### iOS (`ios/`)

Open `ios/PrayerApp.xcodeproj` with Xcode 27. Run the domain tests with:

```bash
swift test --package-path ios/PrayerKit
```

### The 1.7.x app (`PrayerApp/`)

You'll need a .NET 10.0.4xx SDK (`global.json` pins the band) with the MAUI workloads at workload set 10.0.402, which `global.json` also pins. Run the install from the repo root so it picks up that pin:

```bash
dotnet workload install maui
```

Then, from the repo root:

```bash
# Android (emulator or USB-debugging device)
dotnet build PrayerApp/PrayerApp.csproj -t:Run -f net10.0-android

# iOS (macOS + Xcode 27.0 required)
dotnet build PrayerApp/PrayerApp.csproj -t:Run -f net10.0-ios
# For an iOS Simulator Debug build/run, add -r iossimulator-arm64 — it selects the
# simulator native-lib slice; without it the link step fails (see issue #150).
```

Release builds of `PrayerApp/` for Android are signed via environment variables — see the `AndroidSigningStorePass` / `AndroidSigningKeyPass` block in `PrayerApp/PrayerApp.csproj`.

## Project layout

```
android/                Native Android app (ships from 2.0.0 on)
  app/                  Jetpack Compose app
  prayerkit/            Domain logic, with no Compose or Android UI imports
  processdeath/         Tests that end the app's process
  scripts/              Test and release-check scripts
ios/                    Native iOS app (ships from 2.0.0 on)
  PrayerApp/            SwiftUI app
  PrayerKit/            Domain logic, with no SwiftUI
contracts/              Wire-format fixtures shared by the test suites
PrayerApp/              The 1.7.x app (.NET MAUI)
  Models/               Active Record models (SQLite-backed)
  Services/             Singletons: DBService, PrayerService, etc.
  ViewModels/           MVVM layer (CommunityToolkit.Mvvm)
  Views/                XAML pages + code-behind
  Resources/Styles/     Color tokens and named styles
  Platforms/            Android- and iOS-specific code
PrayerApp.Tests/        xUnit unit tests (links source files from main project)
PrayerApp.UITests/      Appium-based UI tests
docs/                   Plans, research notes, screenshot runbooks
screenshots/            App store screenshots (gitignored, local only)
```

Architecture, conventions, and known gotchas are documented in [ARCHITECTURE.md](ARCHITECTURE.md).

## Contributing

This started as (and primarily remains) a personal project. Issues and pull requests are welcome, but I make no commitments on response time or scope. If you fork it for your own use, that's exactly what the GPL-3.0 license is for.

- **Bug reports** and **feature requests** go through the [issue templates](https://github.com/kenmulford/PracticingPrayer/issues/new/choose) — they prompt for the details I need to act on them.
- **Pull requests** — see [CONTRIBUTING.md](CONTRIBUTING.md) for branch conventions, test expectations, and labels.
- **Personal questions** and **prayer stories** are better handled privately — email [practicingprayerapp@gmail.com](mailto:practicingprayerapp@gmail.com) instead of opening an issue.

## License

[GPL-3.0](LICENSE.txt) © Multithreaded LLC
