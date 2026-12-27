# Changelog

Release notes for Practicing Prayer, newest first.

## 2.0.0 Review Fixes

- #580 Keep a Locked card's real name and close only protected pages on leaving the app
- #581 Fix the reminder banner crash, show reminders in the open app and stop past ones
- #582 Fill the screen with the Prayer Time card and order sessions by card name
- #583 Fix Cards on an iPad held upright
- #584 Keep the list columns still on a Duo and invite a first prayer
- #585 Fix custom colors in the tag editor
- #586 Show Send Diagnostic Info when there is something to send
- #587 Fill the page color behind the keyboard and bring back Home's large title
- #588 Fix the card preview, the tag pills and the reminder date
- #589 Fix symbols, title fields and pickers in the editors
- #590 Lay Settings out beside a Duo's fold and place its sheets and pages
- #591 Pick a protected card in Quick Add and Confirm Import

## 2.0.0 Accessibility

- #557 Add a high-priority announcement helper and use it for passphrase, PIN and lock messages
- #558 Announce refused notifications, a short passphrase and a re-added duplicate prayer
- #559 Announce the result of archiving, moving, favoriting and deleting one card
- #560 Announce Mark Answered, Mark Active and Delete Prayer wherever they are used
- #561 Announce Delete Tag from the tag editor and Delete Collection
- #562 Speak search and tag filter results in Cards, the card picker and Prayers
- #563 Use the app's readable colors for stars, checkmarks and secondary text on rows
- #564 Make field prompts and color swatch edges readable in the editors
- #565 Use the error red for destructive buttons and the tag creation error
- #566 Keep the Prayers list wide enough and in view on iPad in landscape
- #567 Show one More menu on a card, a collection and a tag's page
- #568 Give names their own line on three rows at the accessibility text sizes
- #569 Make the Enter PIN sheet scroll at the largest text size
- #570 Keep VoiceOver's place in Prayer Time when the card changes
- #571 Say what each row's count counts at every text size
- #572 Let Voice Control open a card by its name alone
- #573 Make a prayer's title a heading and keep focus on its status button
- #574 Outline the chosen card or row for Differentiate Without Color and Increase Contrast
- #575 Run the system's accessibility audit on every main screen as a UI test

## 2.0.0 Prayer Time and Sheets

- #533 Ask for the owner check when moving, archiving or unarchiving a card lowers its protection
- #534 Rebuild reminders after every change that protects a card, one rebuild at a time
- #535 Say what to do when a restore lacks storage or can't add the protected cards
- #536 Keep later edits when a new prayer was saved but its reminder failed
- #537 Schedule the reminders again when Allow Notifications is turned back on
- #538 Fire monthly reminders for day 29, 30 or 31 on the last day of shorter months
- #539 Offer the right prayers after a tap on a reminder
- #540 Show the Prayers list beside the prayer on iPad in portrait
- #541 Show the open page beside its list after unfolding a Duo
- #542 Show large Tags titles on iPad and the whole Collections title at the largest text size
- #543 Move a Prayer Time session by card faces
- #544 Say so when Prayer Time can't record a face, and record a face all or nothing
- #545 Draw Prayer Time as a stack of index cards on iPhone and iPad
- #546 Build Prayer Time's bars and completion screen as drawn on iPhone and iPad
- #547 Lay out Prayer Time for every iPhone Duo state
- #548 Update the Prayer Time and Auto Advance answers in Help
- #549 Use the system X and checkmark in every sheet
- #550 Make every remaining touch target at least 44 by 44 pt

## 2.0.0 Home, Cards and Tags

- #499 Give card lists the prayer previews and last prayed date the index cards show
- #500 Count only the active prayers a tag's page opens to
- #501 Add the index card palette and put the page color behind every screen
- #502 Add the praying hands symbol and use it only for Prayer Time and Pray
- #503 Build the shared index card for List rows
- #504 Add one shared helper that picks a layout from the view's size and the fold
- #505 Rebuild Home on iPhone as the Prayer Time button and the Today card
- #506 Add Home's second group of cards on iPad and an open Duo
- #507 Move collection actions onto the Collections screen and remove Manage Collections
- #508 Show a collection's cards as index cards and remove the expanding tile
- #509 Give a collection its toolbar, More menu and card long press menu
- #510 Show an opened card as one index card with Pray pinned at the bottom
- #511 Put Share, Edit and New Prayer in an opened card's toolbar
- #512 Open Cards on the first unlocked collection on iPad
- #513 Split Cards at the fold on an open Duo and keep the place on folding
- #514 Put the list above the fold and the open card below on a Duo half folded and held tall
- #515 Show every tag with a ringed dot in its color and a matching number
- #516 Give Edit Tag the system X and checkmark and readable color checkmarks
- #517 Open a tag's prayers from a tag on a prayer's page
- #518 Show tags beside the chosen tag's prayers on iPad and an open Duo
- #519 Lay out the Welcome sheet as rows with Get Started pinned at the bottom
- #520 Keep New Prayer visible in Prayers in every Duo state
- #521 Split Prayers at the fold on an open Duo
- #522 Update Help to the new buttons, menus and screens

## 2.0.0 Missing Pieces

- #486 Save prayers to the system Quick Add card from PrayerKit
- #487 Open Quick Add with the Quick Add card preselected
- #488 Keep the shared title when Confirm Import opens
- #489 State the 6-digit rule on the Set PIN sheet
- #490 Say "prayer" instead of "request" in all visible and spoken text
- #491 Rewrite the Help answers to match the native app

## 2.0.0 Data Loss and Privacy

- #473 Reset the app from RestoreFlow.restore so a restore never leaves the tabs on a closed database
- #474 Declare the .pcrd backup type so backup files can be selected in the restore picker
- #476 Check and prepare a backup on a separate copy in PrayerKit before the current data is touched
- #477 Keep the old database file through the swap and put it back when the restored one doesn't open
- #478 Add launch recovery of a leftover database file to PrayerKit
- #479 Use the safe restore and launch recovery in the app so a failed restore never loses data
- #480 Ask for the backup passphrase in a sheet and open the share sheet when it closes
- #481 Check the restore passphrase before replacing anything and show the restore result as a message
- #482 Leave Hidden collections out of every list while locked and mark Locked ones with a lock
- #483 Save a collection name that a Hidden collection uses without revealing it while locked
- #484 Keep unsaved text, focus and selection when a Duo is unfolded or folded

## 2.0.0 UX Feedback

**Theme:** Changes from hand use of TestFlight build 1001. The Cards tab opens on Collections in a three-column layout with 1.7.2-style card tiles, and protected collections stay locked on every surface. Lands on `ios-2.0-refactor`, not a release.

### ✨ Collections-first Cards tab

| Issue | PR | What |
|---|---|---|
| #449 List locked collections in Prayer Time's By Collection sheet | #461 | By Collection lists a Locked collection with a lock and no count, and Start asks for Face ID first |
| #452 Collapse answered prayers behind one Answered row on Card Detail | #461 | Answered prayers sit behind one collapsed "Answered" row with a count |
| #453 Draw the privacy cover and launch screen in brand green | #461 | The app-switcher cover and the launch screen use the brand green |
| #454 Make the Cards tab a three-column Collections, Collection Cards, Card Detail flow | #461 | The Cards tab opens on a Collections list; a collection opens its cards, and a card opens Card Detail. Search is visible at launch |
| #455 Lock and hide protected collections on the Collections root | #461 | A Locked collection shows a lock and no count and asks for Face ID to open; a Hidden collection is absent until unlocked |
| #456 Add a Prayer Time and Edit Collection menu to collection rows | #461 | Long-press a collection for Prayer Time or Edit Collection |
| #457 Add the Collection Cards toolbar and move Select Cards into it | #461 | Collection Cards has Pray, More (Select Cards) and Add Card, which preselects the collection |
| #458 Replace the root Add Card button with an Add menu | #461 | The root Add menu offers New Card and New Collection |
| #459 Show Collection Cards as expandable 1.7.2-style card tiles | #461 | Cards expand in place to show their actions, prayers and Add Prayer, and stay open across relaunch |

### 🔧 Fixes

| Issue | PR | What |
|---|---|---|
| #450 Make a tap anywhere on a Locked card row prompt for Face ID | #461 | A tap anywhere on a Locked card row asks for Face ID |
| #451 Put Archive outermost in the card trailing swipe | #461 | The trailing swipe shows Archive outermost, then Delete |

### Consumer notes

- Select Cards moved from the Cards root into Collection Cards, and select mode no longer runs on search or tag-filter results.
- New stored preference `ExpandedCardIds` (PrayerKit `AppPreferences.expandedCardIds`) holds the expanded tiles. `ExpandedSectionIds` is no longer read by the app.

### ⚖️ Post-run audit trail

Judgment-call PRs: none.

- The UI suite was not run at milestone end. It runs once at the end of the 2.0.0 epic, so the new and migrated XCUITests, including #450's full-row tap test, have compiled but not run.
- While locked, Prayer Time's All and Tags scopes, and Pray on Loose Cards, System and Archived, still prompt for Face ID only when protected prayers would join, as 1.7.2 does. The By Collection picker, the collection row menu and the Collection Cards Pray button on a user collection always prompt.

## 2.0.0 Share and import

**Theme:** Sharing cards and prayers, and bringing them in from links, `.prayercard` files, the share extension, Shortcuts and the clipboard, all on the native screens. Lands on `ios-2.0-refactor`, not a release.

### ✨ Features / enhancements

| Issue | PR | What |
|---|---|---|
| #428 Build the Confirm Import sheet with duplicate handling | #447 | Review an import before saving, choose its card, and add back prayers already on that card |
| #429 Rewrite the share extension in Swift | #447 | Share text from another app into Prayer App |
| #430 Move the Save to Prayer App Intent and shortcuts into the app target | #447 | The Save to Prayer shortcut and Siri phrases keep working after the upgrade |
| #431 Open Universal Links and .prayercard documents into Confirm Import | #447 | Share links and `.prayercard` files open Confirm Import, or "Unable to Import" when they can't be read |
| #432 Pick up a pending App Group import when the app becomes active | #447 | Text shared from the extension opens in Confirm Import when the app comes forward |
| #433 Share cards and prayers through ShareLink with the .prayercard fallback | #447 | Share from row menus, Card Detail and Prayer Detail; long cards share as a file; protected cards can't be shared |
| #434 Offer the first-launch clipboard import before onboarding | #447 | A share link on the clipboard at first launch offers to import it |

### ⚖️ Post-run audit trail

- The UI suite was not run at milestone end; it runs once at the end of the 2.0.0 epic.
- The share extension is checked by a hosted unit test; a hand check from another app runs at the end of the epic.

## 2.0.0 Confidential and backup

**Theme:** Protected cards behind device-owner authentication, an app-switcher privacy cover, and backup and restore on the native screens. Lands on `ios-2.0-refactor`, not a release.

### ✨ Features / enhancements

| Issue | PR | What |
|---|---|---|
| #423 Unlock confidential cards with device-owner authentication | #446 | Show Confidential unlocks protected cards with Face ID, Touch ID or the passcode; lowering protection asks again |
| #424 Cover the app-switcher snapshot when protected cards exist | #446 | The app icon and name hide card content in the app switcher |
| #425 Back Up Now with the optional passphrase | #446 | Share a backup, with protected cards encrypted by a passphrase |
| #426 Fall back to the app PIN with a persisted lockout | #446 | A 6-digit PIN unlocks protected cards when the device has no passcode |
| #427 Restore from a backup | #446 | Replace all data from a backup, restoring protected cards with the passphrase |

### ⚖️ Post-run audit trail

- The UI suite was not run at milestone end; it runs once at the end of the 2.0.0 epic.

## 2.0.0 Prayer Time, reminders, and onboarding

**Theme:** Prayer Time sessions, per-prayer reminders, and first-launch onboarding on the native screens. Lands on `ios-2.0-refactor`, not a release.

### ✨ Features / enhancements

| Issue | PR | What |
|---|---|---|
| #416 Prayer Time session pager | #445 | Page through prayers, marking each prayed or answered |
| #417 Reminder section in the Prayer Editor and Reminder row in Prayer Detail | #445 | Set a reminder on any prayer |
| #418 Auto-advance and the landscape setting in Prayer Time | #445 | A timed auto-advance with pause, and iPhone landscape during a session |
| #419 Launch Prayer Time from Home with the scope sheets | #445 | All Requests, Choose Cards, By Tags and By Collection |
| #420 Offer Prayer Time over Recently Notified when a notification is tapped | #445 | Tapping a reminder offers a session over recently notified prayers |
| #421 Start Prayer Time from Card Detail, the Prayers toolbar, and context menus | #445 | Pray from any card, list or row |
| #422 Onboarding with the welcome sheet and ordered tips | #445 | A Welcome sheet, three guided tips, and Take the Tour Again |

### 🐛 Fixes found at milestone end

- Deleting a prayer, card or collection left its reminder scheduled, and Tag Prayers answer toggles did not update reminders.

### ⚖️ Post-run audit trail

- The UI suite was not run at milestone end; it runs once at the end of the 2.0.0 epic.

## 2.0.0 Core UI

**Theme:** the native SwiftUI screens on top of `PrayerKit`: the five-tab shell, Home, cards, prayers, tags, collections and settings. Lands on `ios-2.0-refactor`, not a release.

### ✨ Features / enhancements

| Issue | PR | What |
|---|---|---|
| #396 App shell with a sidebar-adaptable five-tab TabView | #444 | Five tabs that become a sidebar on iPad, each with its own navigation stack |
| #397 Home screen with tiles and Answered on This Day | #444 | Overdue, Unanswered and Active Cards tiles plus Answered on This Day |
| #398 Quick Add sheet with the card picker | #444 | Add a prayer to any card from Home |
| #399 Prayer Cards list with collection sections and search | #444 | Cards grouped by collection in the 1.7.2 order, with search |
| #400 Tag picker with inline tag creation | #444 | Pick or create tags from any editor |
| #401 Settings root and App Settings | #444 | Settings, App Settings and the reminder options |
| #402 Card Detail with toolbar actions and Move To | #444 | Card Detail with favorite, archive, delete, share and Move To |
| #403 Filter Prayer Cards by tags | #444 | A toolbar menu filters the card list by tag |
| #404 Collections screen and Collection Editor | #444 | Create, rename, protect and delete collections |
| #405 Help screen with corrected FAQ copy | #444 | Help with the corrected FAQ |
| #406 About screen with diagnostics sharing | #444 | About with version details and a diagnostics share |
| #407 Card Editor sheet | #444 | One sheet for new and existing cards |
| #408 Select mode on Prayer Cards | #444 | Bulk Move To, Archive and Delete |
| #409 Prayers list with segments, search and row actions | #444 | Active and Answered segments, search, swipe actions |
| #410 Overdue, Unanswered and Active Cards lists | #444 | Each Home tile opens its list |
| #411 Swipe actions and context menu on card rows | #444 | Favorite, Archive, Delete, Edit and Move To from a row |
| #412 Prayer Detail | #444 | Answer, delete and tag chips |
| #413 Tags list and Tag Prayers | #444 | Tags with counts and each tag's prayers |
| #414 Prayer Editor sheet | #444 | One sheet for new and existing prayers, with Save and Add Another |
| #415 Tag Editor with color swatches and custom colors | #444 | Default swatches, custom colors and color delete |

### 🐛 Fixes found at milestone end

- Move To listed only Loose Cards, because its targets reached the sheet empty.
- Moving several cards at once crashed on the confirmation message.

### ⚖️ Post-run audit trail

- One UI test is skipped: `HomeListsUITests.testDeleteConfirmsAndCancelKeeps` loses its row after the delete dialog is dismissed. The cause is not found.
- `UpgradeGateTests.testUpgradeGate` runs only with `UPGRADE_GATE_EXPECTED` set and fails without it.
- Counts on Collections and Tags include Hidden cards while locked, and protection can be lowered without unlock. This matches 1.7.2 and is open for a decision.

## 2.0.0 Data and domain

**Theme:** `PrayerKit` carries the 1.7.2 data and domain rules in Swift, with share, backup, and archive formats proven both ways against MAUI. Lands on `ios-2.0-refactor`, not a release.

### ✨ Features / enhancements

| Issue | PR | What |
|---|---|---|
| #382 Run the 1.7.2 schema upkeep in PrayerKit | #443 | `SchemaUpkeep` runs the 13 idempotent 1.7.2 upkeep steps, adds `PrayerRequest.NotifyDate`, and backfills it |
| #383 Read the existing preferences through AppPreferences | #443 | `AppPreferences` reads and writes the 1.7.2 `UserDefaults` keys in place |
| #384 Query cards grouped by collection in the 1.7.2 order | #443 | `cardList` returns sections in 1.7.2 order; a NULL `BoxId` groups as Loose Cards |
| #385 Create, edit, answer, and query prayers | #443 | `PrayerStore` with request-level tags, segments, search, and a by-card query |
| #386 Manage tags and user colors | #443 | `TagStore` and `UserColorStore`; duplicate names surface as typed errors |
| #387 Encode and decode share links and .prayercard files | #443 | `ShareCodec` reads and writes links and files MAUI produces, checked by `contracts/share` fixtures in both suites |
| #388 Encrypt and decrypt confidential backups | #443 | `confidential.enc` interoperates with MAUI; `contracts/backup` fixtures decrypt in both suites |
| #389 Create, edit, favorite, move, archive, and delete cards | #443 | `CardMutations`; a card delete removes its prayers, interactions, and tag rows in one transaction |
| #390 Record prayed interactions and compute the Home metrics | #443 | `recordPrayed` and `homeMetrics` (overdue, last prayed, answered on this day) |
| #391 Apply the protection policy to card and prayer queries | #443 | `ProtectionPolicy` masks Locked cards as "Protected" and drops Hidden and filtered protected cards while locked |
| #392 Schedule reminders and reconcile every launch | #443 | `ReminderScheduler` clears MAUI-era requests once, then rebuilds one calendar trigger per notifying prayer each launch |
| #393 Export and restore .pcrd archives compatibly with MAUI | #443 | `BackupArchive` writes and restores `.pcrd` files MAUI reads, rolling back on failure |
| #394 Create, rename, protect, and delete collections | #443 | `CollectionStore`; Delete All and unassign each run in one transaction |
| #395 Resolve an import payload against new or existing cards | #443 | `ImportResolver` detects duplicates and saves a new card and its prayers in one transaction |

### Consumer notes

- iOS work lands on `ios-2.0-refactor`. The MAUI app still ships iOS and Android from `dev`.
- **Schema change on the native side:** upkeep adds `PrayerRequest.NotifyDate` when absent, as 1.7.2 does.
- `contracts/backup/` is un-ignored in `.gitignore` past the `Backup*/` rule.

### ⚖️ Post-run audit trail

Judgment-call PRs: none.

- An automated security review of the milestone's commits found four issues, fixed in this PR: unscrubbed free pages in the backup copy, uncapped gzip and ZIP inflation, unvalidated archive structure, and Home queries that ignored lock state.
- MAUI `BackupService.BuildScrubbedDbBytesAsync` has the same free-page gap; it is unchanged here.
- Reminders show the prayer title for protected cards, as 1.7.2 does.

## 2.0.0 Spike - upgrade in place

**Theme:** The native iOS app opens the 1.7.2 database and Keychain PIN in place after an App Store update, proven on Test iPad. Lands on `ios-2.0-refactor`, not a release.

### ✨ Features / enhancements

| Issue | PR | What |
|---|---|---|
| #372 Scaffold the native iOS project and the PrayerKit package under ios/ | #442 | `ios/PrayerApp.xcodeproj` keeps the bundle ID and App Group, and `ios/PrayerKit` is a local Swift package for data and domain code |
| #373 Create the shared contracts/ fixture folder and move the pending-import golden into it | #442 | `contracts/` holds fixtures both apps read; the pending-import golden moved there |
| #374 Point the driver profile and standing docs at the native app | #442 | The driver profile and `.project/` docs cover `ios/**` and the Swift test suite |
| #375 Add a macOS swift test CI job with per-tree path filters | #442 | CI runs the PrayerKit suite on macOS when `ios/**` or `contracts/**` changes |
| #376 Capture the fresh-install and long-upgraded 1.7.2 database fixtures | #442 | `contracts/db/fresh-install.db` and `long-upgraded.db` (1.0.0 upgraded to 1.7.2) with pinned row counts |
| #377 Read and verify the existing Keychain PIN record natively | #442 | `PinHasher` and `PinRecord` read the MAUI Keychain item and verify PBKDF2-SHA256 hashes both apps produce |
| #378 Open the existing prayer_app.db in place with GRDB and a TicksDate codec | #442 | GRDB 7.11.1 opens the MAUI file in place; `TicksDate` reads .NET ticks stored as INTEGER or digit TEXT |
| #379 Map the seven tables to Codable records and prove round trips against both fixture DBs | #442 | Seven GRDB records round-trip both fixtures byte-exact, and the MAUI suite reads `native-written.db` |
| #380 Add local-only device backup read tests that skip when the backup is absent | #442 | `PP_DEVICE_BACKUP_DB` points both suites at a local backup, opened read-only; absent, the tests skip |
| #381 Pass the spike upgrade-in-place gate for data and PIN on Test iPad | #442 | `ios/scripts/upgrade-gate.sh` installs 1.7.2, seeds it, installs native over it, and checks counts and PIN. `LegacySceneDelegate` restores the 1.7.2 scene session, which left upgraded installs on a black screen |

### Consumer notes

- iOS work lands on `ios-2.0-refactor`. The MAUI app still ships iOS and Android from `dev`.
- **No schema changes** to the app database.

### ⚖️ Post-run audit trail

Judgment-call PRs: none.

- `long-upgraded.db` starts from 1.0.0 with a scene patch, because 1.0.0 does not launch on iOS 27 unpatched.
- The upgrade gate runs by hand on Test iPad; CI does not run it.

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
