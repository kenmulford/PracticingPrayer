# Changelog

Release notes for Practicing Prayer, newest first.

## 2.0.0 Android Release

- #726 Turn on the full UI suite and make it pass on all three virtual devices
- #727 Review every screen on the three virtual devices against the design set
- #728 Review every behavior of 1.7.2 and iOS 2.0.0 against the native app
- #729 Shrink the release build with R8 and pass the upgrade gate on it
- #730 Set the version code and check the release bundle before upload
- #731 Build and upload the native Android bundle from fastlane and release.yml
- #732 Capture the Play Store screenshots of the native app
- #733 Write the Play listing text, release notes and data safety answers
- #734 Describe the native Android app in the standing docs and prepare the merge into dev
- #797 Keep repeating reminders going without the database and date Recently Notified by the day a reminder fired
- #798 Keep a saved reminder's schedule when it is turned on again or changed from Yearly to Never
- #799 Unlock and open the prayer when the reminder of a protected prayer is tapped
- #800 List the earlier data that recovery kept in Backup & Restore
- #801 Get back earlier data from Backup & Restore
- #802 Open the card after an import is saved
- #803 Return a deleted added-back prayer to Already on This Card
- #804 Add several tags by typing commas in the tag picker
- #805 Fix the tag pages: fixed name note, long names, color dialog, labels and spacing
- #806 Fix Prayer Time's landscape buttons, menu position and group names
- #807 Fix Take the Tour Again after a share link and the Prayer Time tip that covers its button
- #808 Give every menu the menu color and fix section labels and spacing on Cards
- #809 Make the words on the 56 dp buttons 16 sp
- #810 Fix the time picker, dialogs and field labels at large text
- #811 Show the tag picker and Select Card in the editor's own dialog on wide windows
- #812 Draw Default Reminder Time as a row on Android App Settings
- #813 Stop the app closing when a foldable goes to the table posture with a collection open
- #814 Keep every menu and tour tip on one side of a separating fold on Android
- #815 Dim the whole screen behind a sheet and keep messages 16 dp from the edges on a half-folded device
- #816 Keep the search field and its results above the keyboard on a half-folded table
- #821 Show every editor title in full at 200% text
- #822 Keep a shared web address whole in the prayer title on Android
- #823 Count Enter PIN's lockout down on the boot clock on Android
- #824 Ask Pray Now after a tap on a group of reminders
- #826 Keep Hidden collection names out of the readable database of a passphrase backup
- #827 Bound the read of a shared file so a provider that does not answer cannot block later links and files
- #828 Count a zero-width space as empty in shared text and every title field
- #829 Write every count with the locale's digit grouping in the Android app
- #830 Remove a shown Android reminder when its prayer is protected, deleted, answered, turned off or set again
- #831 Show the Filtered by line on Cards when a tag filter matches no card
- #833 Match ss and ß in every Android search
- #834 Keep reminders coming after Alarms & reminders is turned off on Android
- #835 Keep launch extras out of saved state and delete only the app's own export files

## 2.0.0 Android Accessibility

- #735 Speak how many results a search or tag filter leaves
- #736 Stack counts and turn connected buttons into a menu at large text
- #737 Make Home and the navigation bar work with TalkBack and the largest text
- #738 Make Quick Add and Confirm Import work with TalkBack and the largest text
- #739 Make Collections and a collection's cards work with TalkBack and the largest text
- #740 Make a card, its editors and Move To work with TalkBack and the largest text
- #741 Make prayer rows and a prayer's page work with TalkBack and the largest text
- #742 Make the prayer editor and card picker work with TalkBack and the largest text
- #743 Make Tags, the tag editor and the tag filter work with TalkBack and the largest text
- #744 Speak each Prayer Time move and keep TalkBack's place on the card
- #745 Make Prayer Time and its choice sheets work at the largest text
- #746 Make Settings, Welcome and the tips work with TalkBack and the largest text
- #747 Make the PIN screens and locking work with TalkBack and the largest text
- #748 Make backup and restore work with TalkBack and the largest text
- #749 Meet the contrast limits and mark chosen items with more than color
- #750 Stop movement across the app when animations are removed
- #751 Keep TalkBack's place when a list reloads
- #752 Make two panes and folded layouts work with TalkBack and the largest text
- #753 Run the accessibility checks on every main screen in a UI test
- #791 Keep typed text of protected new cards and Quick Add out of Android saved state

## 2.0.0 Android Foldables and tablets

- #710 Add the tablet and foldable virtual devices and a fold helper for UI tests
- #711 Show the navigation rail from 600 dp and read the window's width and fold in one place
- #712 Keep Home and the other one-pane screens in a 600 dp column off a half-fold
- #713 Show Prayers beside the open prayer on wide windows and at a fold
- #714 Show Collections beside a collection, and a collection beside its card
- #715 Choose what each Cards pane shows when nothing was tapped, a filter empties the list, or the device folds
- #716 Show Tags beside the open tag's prayers on wide windows and at a fold
- #717 Show editors as centered dialogs on wide windows and keep dialogs and sheets off the fold
- #718 Show Settings as a list and a page around the fold and one 600 dp column elsewhere
- #719 Fill wide and unfolded windows with the Prayer Time card and keep the prayer on screen through a resize
- #720 Lay out Prayer Time half-folded like a book
- #721 Lay out Prayer Time half-folded on a table with large buttons below the fold
- #722 Let tablets and unfolded foldables rotate and resize with no letterboxing
- #723 Keep every page, list position, search, filter and selection through a resize and a background stop
- #724 Keep typed text and a Prayer Time session through a resize and a background stop without saving protected text
- #725 Support a hardware keyboard and a mouse on every screen
- #785 Run Android lint in the unit test script and fail on lint errors
- #786 Keep the Android passphrase dialog's window always secure
- #789 Keep a dialog's screenshot protection when the fold stops separating the screen

## 2.0.0 Android Share and import

- #617 Share a prayer or a card as a link or a .prayercard file
- #618 Build Confirm Import with Already on This Card and Add back
- #619 Open share links and .prayercard files in Confirm Import
- #620 Import selected text and add the Save to Prayer share target
- #621 Offer to import a share link from the clipboard on first launch

## 2.0.0 Android Protected cards and backup

- #692 Add the confidential session: unlock with the system prompt and lock when the app leaves the foreground
- #693 Move the 1.7.2 PIN record once to storage the app owns
- #694 Add Set PIN and Enter PIN with the lockout
- #695 Mask protected cards and collections in Collections and add Show or Hide Confidential
- #696 Make Home, Prayers, Tags and the prayer page follow the confidential session
- #697 Add Protection to the card editor and read the stored card, never the mask
- #698 Ask the owner before a move, archive or unarchive lowers a card's protection
- #699 Add Protect All Cards to the collection editor and hide protected names in Settings
- #700 Make the card picker unlock protected cards in Quick Add and the prayer editor
- #701 Close only the screens that show protected content when the app locks
- #702 Blank screenshots and the recent apps picture while any protected card exists
- #703 Ask the owner before Prayer Time includes protected prayers
- #704 Show "Time to pray" for a protected prayer's reminder
- #705 Add Backup & Restore with Back Up Now
- #706 Add the passphrase dialog and protect a backup with it
- #707 Recover a leftover restore file at launch before anything opens the database
- #708 Replace the database safely in a restore and show the result
- #709 Restore from a backup file, with its passphrase or without protected cards
- #775 Cap an Android PIN lockout at its own length after a restart
- #776 Refuse crafted Android backups and keep deleted text out of unencrypted backups

## 2.0.0 Android Prayer Time, reminders and onboarding

- #676 Pray through a card's prayers in Prayer Time, from Pray to the end screen
- #677 Continue a long Prayer Time card on another face without splitting a prayer
- #678 Add an "I Prayed" checkbox in Prayer Time, and mark a prayer answered from its own menu
- #679 Swipe between Prayer Time cards and show the edges of the cards still to come
- #680 Advance Prayer Time automatically at a chosen interval, with Pause and Resume
- #681 Open Prayer Time in landscape on phones and keep every other screen in portrait
- #682 Start Prayer Time from a collection, the Prayers list and a prayer's menu
- #683 Choose what to pray from Home's Prayer Time button, starting with All Prayers
- #684 Pick the cards to pray in Choose Cards
- #685 Start Prayer Time by tags or by collection
- #686 Post each reminder when it is due and set its next alarm
- #687 Rebuild reminders after a change, a restart or a clock change, and refresh Recently Notified
- #688 Ask for notification permission when a reminder needs it, and offer Open Settings when refused
- #689 Offer Prayer Time for recently notified prayers when a notification is tapped
- #690 Show the Welcome screen on first run and from Take the Tour Again
- #691 Guide a new person with the three tour tips and the Collections tip
- #774 Skip only a damaged prayer in a reminder rebuild and schedule every other reminder
- #777 Remove every pending alarm when reminders are off, even if the database read fails

## 2.0.0 Android Core UI

- #645 Port the iOS strings to `strings.xml` with Android wording
- #646 Build the theme, icons, tag dot and index card component
- #647 Build the app shell with five destinations, launch states and system back
- #648 Add the adaptive launcher icon and the in-app artwork
- #649 Build the shared list parts: states, search, count rows and snackbar
- #650 Build the shared editor frame, name field and date and time fields
- #651 Build the Prayers list with search, segments and row actions
- #652 Build the prayer page
- #653 Build the Select Card picker
- #654 Build the tag picker that also creates a tag
- #655 Build the prayer editor for new and existing prayers
- #656 Add the reminder fields and the past-reminder refusal to the prayer editor
- #657 Build the Tags list
- #658 Build a tag's prayers page
- #659 Build the tag editor with its color swatches
- #660 Add the custom color dialog and Delete Color to the tag editor
- #661 Build the Collections list with card search
- #662 Build the collection editor and the delete collection flow
- #663 Build the collection page with its index cards
- #664 Build the card page with its actions and the Move To sheet
- #665 Add card selection with Move To, Archive and Delete to a collection
- #666 Build the card editor
- #667 Build the Collections page in Settings
- #668 Add the tag filter to Prayers and Collections
- #669 Build Home with the Today card
- #670 Build the four lists that Home opens
- #671 Build Quick Add
- #672 Build the Settings list and App Settings
- #673 Build the Help page
- #674 Build the About page with Send Diagnostic Info
- #675 Write crashes and ANRs to the diagnostic log without private text
- #760 Merge selected cards into one new card

## 2.0.0 Android Data and domain

- #622 Port the seven database records and the shared read, write and ordering helpers to `prayerkit`
- #623 Port `SchemaUpkeep` and prove it against the contract databases
- #624 Port `ProtectionPolicy` and `PrivacyCoverPolicy`
- #625 Port `PrayerStore`: create, edit, delete, answer and list prayers
- #626 Port `AppPreferences` over the 1.7.2 settings keys
- #627 Port `CardMutations`: create, edit, favorite, move, archive and delete cards
- #628 Port the card list: sorting, filtering and masking
- #629 Port `CollectionStore` with the Hidden collection name rule
- #630 Port the tag and color stores and the launch upkeep that seeds them
- #631 Port `HomeMetrics` and `PrayerInteractionRecorder`
- #632 Port `QuickAddSaver`
- #633 Port the share format: `ShareCodec`, link routing and the clipboard link check
- #634 Port `ImportResolver`: find duplicates and save an import
- #635 Port `TextSelectionParser` and `SharePayloadClassifier`
- #636 Port the PIN record and the wrong-attempt lockout
- #637 Port the encrypted backup payload: `ConfidentialBackupCrypto`, its JSON and `PassphrasePolicy`
- #638 Port the `.pcrd` container: write, read and inspect a backup archive
- #639 Port `BackupExporter` with the scrubbed copy
- #640 Port the restore check: prepare a verified copy of a backup
- #641 Port the restore swap, put-back and leftover recovery at launch
- #642 Port the Recently Notified rebuild, `NotificationPromptPolicy` and `NotificationTapHandler`
- #643 Port `OnboardingCoordinator`
- #644 Prove the whole port on an aged database and account for every Swift test

## 2.0.0 Android Spike: upgrade in place

- #604 Create the `android/` Gradle project with the `prayerkit` and `app` modules and their test scripts
- #605 Run the Android tests in CI and in `scripts/unit-tests.sh`, and name the native Android app in `CLAUDE.md`
- #606 Seed a real 1.7.2 install from `upgrade-gate.sh` and record what it leaves behind
- #607 Open the 1.7.2 database in place and show its row counts on one plain screen
- #608 Port `TicksDate` and `PrayerRequestRecord` so 1.7.2 dates and reminder fields read exactly
- #609 Port `ReminderTrigger` to compute each reminder's next fire time
- #610 Read the 1.7.2 settings file through `AppPreferences`
- #611 Read the PIN record 1.7.2 stored and verify a PIN against it
- #612 Keep 1.7.2's launcher entry, intent filters, permissions and notification channel
- #613 Port the `ReminderScheduler` planning that decides which alarms should be pending
- #614 Rebuild alarms on launch and after the update, and clear 1.7.2's leftovers
- #615 Install the native app over 1.7.2 in `upgrade-gate.sh` and assert that nothing is lost
- #616 List what 1.6.0 to 1.7.1 stored differently from 1.7.2 and test each difference

## 2.0.1 iOS

**Theme:** Fixes and additions to the native iPhone and iPad app after 2.0.0. Every change is under `ios/`, and Android is unchanged.

- #492 Name the passphrase field test like the other Swift Testing tests
- #493 Seed test collections with the shared makeCollection helper
- #496 Coherence: Quick Add's locked title rule, and test names from milestone 34
- #526 Give people a way to get back a database that recovery kept
- #527 Keep the share sheet open long enough to read a failed save
- #528 Start the tour again after a share link was opened
- #529 Mark Recently Notified by the day the reminder fires
- #531 Show the import sheet when Save to Prayer runs with the app open
- #551 Ask to unlock when a protected prayer's reminder is tapped
- #579 Keep a weekly reminder without a stored weekday on one weekday
- #592 Line up the search field with the rows on a half folded Duo
- #593 Reuse the shared helpers that Review Fixes repeats
- #755 Go to any card in Prayer Time by its collection
- #756 Add an "I Prayed" checkbox in Prayer Time and keep Mark Answered apart from it
- #757 Organize the It's Been a While list by collection and card, with last prayed dates and Pray
- #758 Show archived cards' prayers only in Archived Cards, and stop their reminders
- #759 Merge several cards into one
- #766 Draw the "I Prayed" checkbox as praying hands
- #771 Stop iOS from keeping or reviving a PIN lockout that is over

## v2.0.0 - Native iPhone, iPad and Android apps

**Theme:** The app is rebuilt natively, in Swift and SwiftUI under `ios/` for iPhone and iPad (epic #441) and in Kotlin and Jetpack Compose under `android/` for Android. Each installs over the previous version and keeps the person's data.

| Area | What |
|---|---|
| Home and Cards | Cards open by collection and are drawn as index cards. iPad, an open iPhone Duo and wide Android screens show the list beside the open page |
| Prayer Time | A session moves through a stack of index cards, by scope, tag or collection |
| Prayers and Tags | Each tag has a ringed dot in its color and opens to its prayers |
| Privacy | Locked and Hidden cards and collections stay protected on every screen. iPhone and iPad ask for Face ID or the PIN. Android asks for a fingerprint, face or screen lock, or for the PIN on a device with no screen lock |
| Backup and restore | A backup is checked on a separate copy before the current data is replaced, and a failed restore puts the current data back |
| Share and import | Links, `.prayercard` files and the clipboard open the same Confirm Import page. So do the share extension and Shortcuts on iPhone and iPad, and selected or shared text on Android |
| Reminders | Monthly reminders for day 29, 30 or 31 fire on the last day of shorter months |
| Accessibility | VoiceOver and Voice Control on iPhone and iPad, TalkBack on Android, layouts for the largest text sizes, and shapes beside color |

### iPhone and iPad consumer notes (upgrading from 1.7.2, or from 1.7.0 on the App Store)

- The last App Store version is 1.7.0, so iPad rotation from 1.7.2 is also new to iPhone and iPad users.
- On iPhone, Prayer Time still opens in landscape while Landscape Mode is on, and can now be turned to portrait.
- The minimum is iOS 26.0 and iPadOS 26.0.
- **No schema changes** to the app database.
- The update keeps the data, PIN, settings and finished onboarding.

### Android consumer notes (upgrading from 1.7.2)

- The update keeps the data, PIN, settings, reminders and finished onboarding.
- **No schema changes** to the app database.
- The minimum stays Android 7.0 (API 24).
- The app no longer has the `INTERNET`, `ACCESS_NETWORK_STATE`, `WAKE_LOCK`, `VIBRATE` and `USE_FINGERPRINT` permissions.

## v1.7.2 - Android Play Console fixes and iPad rotation

**Theme:** Android builds now shrink and optimize their code with R8. On Android 15 and later, Material Components no longer reach the deprecated bar-color APIs Play Console flags. Pages keep content clear of the system bars, keyboard, and display cutouts. Tablets request rotation and phones stay portrait.

| Issue | PR | What |
|---|---|---|
| #343 Android: enable R8 for Release builds | #366 | Release sets `AndroidLinkTool` to `r8` and `AndroidR8ObfuscationMode` to `private-members`, so the bundle ships R8 mapping and build-metadata files. Debug stays on D8. `Platforms/Android/proguard.cfg` stops R8 from optimizing away public fields .NET bindings read over JNI, and `scripts/check-r8-jni-members.cs` fails the release lane when a bound member is missing from the bundle's DEX |
| #358 Android: bump Material Components to 1.14 to drop deprecated setStatusBarColor calls | #366 | A direct Android-only reference pins `Xamarin.Google.Android.Material` 1.14.0.6 over MAUI's transitive 1.12.0.5, so `Window.setStatusBarColor` / `setNavigationBarColor` run only below API 35. The Kotlin wrapper packages (`Activity.Ktx` 1.13.0.1, `Collection.Ktx` 1.6.0.1, `Fragment.Ktx` 1.8.9.3, `Lifecycle.*` 2.11.0.1, `SavedState.SavedState.Ktx` 1.5.0.1) are pinned to the binding release of the AndroidX libraries they wrap, so restore has no NU1608 |
| #357 Android: handle edge-to-edge insets on Android 15+ (nav bar, keyboard, cutouts) | #366 | Eight pages set `SafeAreaEdges` with bottom `All` on Android so content clears the navigation bar and the keyboard: PrayerCardPage, PrayerDetailPage, BoxDetailPage, TagDetailPage, AppSettingsPage, ConfirmImportPage, PrayerListPage, and PrayerCardsPage. ConfirmImportPage and RestoreProgressPage gain Android-only values (`Container` on RestoreProgressPage); their iOS value stays `None`. The other pages keep their iOS value. Display cutouts are covered by PrayerTimePage's existing `Container`. The app sets Android's soft input mode to Resize (MAUI defaults it to Pan, which skips keyboard padding), so the keyboard shrinks these pages instead of covering them |
| #261 Idiom-aware orientation: tablets rotate, phones stay portrait | #366 | MainActivity no longer declares android:screenOrientation, which clears Play's Android 16 large-screen finding. At launch and when leaving Prayer Time, the policy requests rotation on tablets (Android smallest width 600dp or more, and iPad) and portrait on phones. Prayer Time still opens in landscape, and leaving it asks UIKit to re-read the allowed orientations so an iPad can rotate back. Tablet landscape uses the phone layouts. On iPad, the PIN and passphrase prompts move above the keyboard so their buttons stay reachable in landscape |
| #360 Android: card tap handler stacks per resume, so a Locked card opens several PIN popups | #366 | The native card and tag-swatch touch handlers attach once per native view (`NativeAttachGuard`), the HandlerChanged subscription is idempotent, concurrent `AuthenticateAsync` callers share one in-flight prompt, and every popup closes through `TryCloseAsync`, which logs the toolkit's `InvalidOperationException` instead of crashing the process |
| #361 Android: one-time and monthly reminders never post when exact alarms are not granted | #368 | Android reminders schedule with a 1-hour `AllowedDelay`. Without `SCHEDULE_EXACT_ALARM` (denied by default on Android 14+) the alarm fires about 2 minutes late, and the plugin's 1-minute default dropped it |
| #363 iPad: PIN and passphrase popups clip or over-grow while lifted above the keyboard | #368 | `KeyboardLiftBehavior` attaches to the Popup and sets the toolkit's `Popup.Margin`, so the panel moves. The lift is the keyboard's overlap with the window. Its keyboard observers live from `Loaded` to `Unloaded`, so closed popups no longer lift later ones |
| #364 Popup close results and gesture guards | #368 | A refused popup close skips its follow-up action and clears the popup's result. `PopupResultGate` ignores a second result tap while the close is in flight. The iOS tag-swatch long-press attaches once per native view |
| #365 E2E: Box detail back press only closes the keyboard on Android | #368 | `Boxes_ProtectAllCards_RadiosSelectAndPersist` closes the Android keyboard before the back press |
| #367 E2E: Cards_DecorativeElements_MarkedNotImportant depends on a collection being expanded | #368 | The accessibility check accepts the collection triangle expanded (▼) or collapsed (▷), so it no longer depends on collection state left by earlier tests |

### Consumer notes (upgrading from 1.7.1)

- Building any head requires workload set 10.0.402: run `dotnet workload restore` from the repo root.
- The orientation policy requests rotation on iPad outside Prayer Time and portrait on iPhone.
- **No schema changes** to the app database.

## v1.7.1 - Android dark-mode dialog crashes

**Theme:** On Android, the collection picker and the default reminder time picker no longer crash in dark mode.

| Issue | PR | What |
|---|---|---|
| #353 Android: Material dialogs crash in dark mode (collection picker, reminder time) | #354 | The app's `Maui.SplashTheme` overrides now inherit `Maui.MainTheme.NoActionBar` and set `maui_splash`, so MAUI swaps to its Material theme and Material dialogs resolve `colorSurface`. The dark-mode status bar stays #212121 |

### Consumer notes (upgrading from 1.7.0)

- Android only. iOS code is unchanged.
- In dark mode, App Settings rows now use the same spacing as light mode.
- **No schema changes** to the app database.

## v1.6.2 - Xcode 27 / iOS 27 SDK toolchain

**Theme:** The app builds and ships with Xcode 27 and the iOS 27 SDK on the .NET for iOS 27.0.10722 workload, keeping minimum iOS 16.0, and the five sheet-style pages now open as iOS page sheets on iPhone and iPad.

### ✨ Xcode 27 toolchain

| Issue | PR | What |
|---|---|---|
| #321 Pin .NET SDK 10.0.401 and workload set 10.0.401.1 for local and CI builds | #329 | `global.json` pins SDK 10.0.401 and `workloadVersion` 10.0.401.1; `dotnet workload restore` installs the set with no `--version` argument, locally and in CI |
| #322 Select the E2E iOS simulator by UDID and default to iPad (A16) on iOS 27.0 | #329 | `run-e2e-mac.sh` resolves one simulator by name + iOS version and drives it by UDID; it stops when none or several match, or when another simulator is booted. Defaults are iPad (A16) on iOS 27.0 |
| #323 Bump Microsoft.Maui.Controls to 10.0.110 | #329 | Controls 10.0.110 in the app and test projects; CommunityToolkit.Maui 14.0.1, Plugin.LocalNotification 14.0.0, and Oscore.Maui.Biometric 2.5.1 are unchanged |
| #324 Run the release iOS job on Xcode 27.0 | #329 | The release iOS job runs on the `xcode-27` image with Xcode 27.0 |
| #328 Present the five IPageSheetModal pages as iOS page sheets | #329 | Confirm import, the tag picker, and the three Prayer Time pages open as page sheets on iPhone and iPad (they presented full-screen before). Swipe down dismisses: a staged import is discarded, tags already added stay, and Prayer Time returns no result. Restore progress stays full-screen |
| #325 Build iOS with Xcode version validation on and pass the iOS 27 regression | #329 | iOS builds run with Xcode version validation on; the Debug simulator build and Release `ios-arm64` IPA build on Xcode 27.0 |
| #326 Update the project docs to the Xcode 27 / iOS 27 SDK toolchain | #329 | `CLAUDE.md` and `.project/` docs name the Xcode 27 / iOS 27 SDK build (minimum iOS 16.0) and the Controls 10.0.110 pin |
| #327 Bump the display version to 1.6.2 | #329 | `ApplicationDisplayVersion` is 1.6.2 |

### Consumer notes (upgrading from 1.6.1)

- Building iOS requires Xcode 27.0. Building any head requires .NET SDK 10.0.4xx and workload set 10.0.401.1: run `dotnet workload restore` from the repo root.
- Minimum iOS stays 16.0 and minimum Android stays API 24.
- E2E runs need exactly one booted simulator; `run-e2e-mac.sh` stops and names any other booted one.
- Android: Controls 10.0.110 applies a toolbar item's `SemanticProperties.Description`, so TalkBack announces the overflow button as "More actions" ("Cancel" in card multi-select), and UITests find it by that description.
- **No schema changes** to the app database.

### ⚖️ Post-run audit trail

Judgment-call PRs: none.

- The E2E gate passed on 2026-10-08 via `run-e2e-mac.sh` at the branch tip: Android on the `pp_api36` emulator (26 passed, 1 skipped) and iOS on the iPad (A16) iOS 27.0 simulator (21 passed, 6 skipped).
- Not verified on an iOS 27 device: the Share Extension and the `ImportTextIntent` shortcut. Not verified: App Store Connect accepting a build from the `xcode-27` image.

## v1.6.1 - Share and import fixes

**Theme:** The app can pick up a shared prayer from the clipboard after an install, and importing into an existing card skips requests already on it while the import card picker now masks protected cards when locked.

### ✨ Share and import

| Issue | PR | What |
|---|---|---|
| #311 Offer a clipboard import of a shared prayer on first launch | #315 | At the onboarding welcome step, when the clipboard holds text (Android) or a web link (iOS), the app asks "Did someone share a prayer with you?"; Import hands the share URL at the start of the clipboard text (cut at the first whitespace) to the share-link handler when it is a request or card link with a payload; anything else shows "No shared prayer found". A handed-off link skips the welcome popup, and the welcome popup gains the line "Got a shared prayer? Tap the link again to open it here." |
| #313 Skip requests already on the target card when importing to an existing card | #315 | Importing to an existing card lists requests whose titles already match (ignoring case, curly versus straight quotes, and repeated or edge whitespace) under "Already on this card"; "+ Add" moves one back to To import. When every request is already on the card, Save is disabled and the page says so |
| #314 Bump the display version to 1.6.1 | #315 | `ApplicationDisplayVersion` is 1.6.1 |

### 🔧 Fixes

| Issue | PR | What |
|---|---|---|
| #312 Mask protected cards in the import card picker while the session is locked | #315 | While the session is locked, the import card picker omits Hidden cards and shows LockedVisible cards as "Protected" with the lock glyph; tapping one authenticates first. In Quick Add the Quick Add card stays listed and preselected, shows as "Protected" when it is protected, and saves without unlocking |

### Consumer notes

- Requires Android 7.0 (API 24) or later, up from Android 5.0 (API 21): Google Play's automatic protection rejects a lower minimum. Existing installs on Android 5 and 6 stay on 1.6.0; new installs on those versions are no longer possible.
- The website's share page copies the share link to the clipboard when a store button is tapped. A share whose link would exceed 1800 characters goes out as a `.prayercard` file, carries no link, and does not survive an install.
- The prompt appears at most once per install (`ShareHandoffPrompted` preference). On Android any clipboard text triggers it, so an unrelated clip spends the one offer.
- Tapping Import reads the clipboard, which shows the OS paste notice (Android 12+) or the Allow Paste alert (iOS 16+).
- If the duplicate check fails, the page alerts and lists every request under To import.
- **No schema changes** to the app database.

### ⚖️ Post-run audit trail

Judgment-call PRs: none.

- No E2E test exercises the #311 import path on any platform; it is covered by unit tests with a mocked clipboard. The E2E gate passed on 2026-10-08 via `run-e2e-mac.sh`: Android on the `pp_api36` emulator (26 passed, 1 skipped) and iOS on the iPad (A16) iOS 26.5 simulator (21 passed, 6 skipped).
- Not verified on a real device: no paste notice before Import on Android 12+ or iOS, and whether the iOS web-link probe matches a copied multi-line share message.
