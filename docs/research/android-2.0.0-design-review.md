# Android 2.0.0 design review

Issue #727. Every screen of the native Android app compared with the design set in `docs/designs/android-2-0-0-native-app/`.

| | |
| --- | --- |
| Review date | 2027-01-01 |
| Commit reviewed | `0901b8f5b7f230dc09f0305ccdb27d4f9060a1a8`, debug build |
| Phone | `pp_api36`, 1080 by 2424, 420 dpi |
| Tablet | `pp_tablet_api36`, 2560 by 1600, 320 dpi (1280 by 800 dp), landscape |
| Foldable | `pp_fold_api36`, 2076 by 2152, 390 dpi (852 by 883 dp unfolded), cover screen 1080 by 2424 |

The agents that reviewed built none of the app. The agent that wrote this record and read the source for the `code only` rows built none of it either.

The captures are in `screenshots/review-727/`, which git ignores. The test data is invented, and no capture holds a protected card, because a window that can show one refuses pictures.

## How a row was checked

- `capture`: a picture of the running app.
- `preview` with `tree`: an `android preview render` of the composable and the `android layout` tree of the running app, for a window that refuses pictures. A preview draws the page alone, without its pane or dialog.
- `code only`: the source file that was read at the commit reviewed. Paths are under `android/app/src/main/kotlin/com/multithreadedllc/prayercards/` unless they start with `android/`. A preview or tree named beside it is supporting evidence.

A result is `pass` or the IDs of the findings that show on that screen or state.

## What was compared

- The approved `.html` files in `docs/designs/android-2-0-0-native-app/screens/`. The `.png` files there are renders that builders added later and count as a second look.
- Where a device has no file for a screen: the other device's files with `spec.md` Gap resolutions, Type and measures, and Color roles.
- Where a screen has no file: `spec.md` Pattern to mirror and the iOS screen.
- Launch states: `docs/plans/2.0.0-android-native-brief.md` Shell and `ios/PrayerApp/AppShell.swift`.
- The status bar, the gesture area and the drawing of the praying hands are not findings. The design pictures of Prayer Time predate iOS 2.0.1 issues #755 and #756, which Android follows, so the collection's name in place of "Card 2 of 6" and "I Prayed" with a More options menu are not findings either.

## Findings

24 findings: 1 `crash`, 23 `other`. No finding is a data loss, a privacy leak or a missing 1.7.2 feature.

Each finding is filed in milestone "2.0.0 Android Release" and is built before the release work, whatever its severity (owner decision of 2027-01-01). Every finding needed a change.

| ID | Severity | Issue | Finding | Screens |
| --- | --- | --- | --- | --- |
| phone-1 | other | #808 | Some menus have the wrong color | Prayer row menu; Card with answered prayers open; Quick Add, New Card; New Card, Edit Card; Prayer Time menus; At 200% text: the Active/Answered/All, New Card/Existing Card and Off/Locked/Hidden menus |
| phone-2 | other | #808, #806 | Section labels are gray instead of green on three screens | Select Card; Collections search results; Prayer Time, Cards sheet |
| phone-3 | other | #809 | The words on the large buttons are smaller than drawn | Home; Quick Add; Quick Add, New Card; Card; Prayer; New Prayer, Edit Prayer; New Card, Edit Card; It's Been a While; Welcome; Confirm Import; Prayer Time; Prayer Time, finished; Backup & Restore |
| phone-4 | other | #810 | The time picker's colors are not from the app's palette | Time picker |
| phone-5 | other | #805 | A long tag name is cut at the top of the tag's page | Tag |
| phone-6 | other | #805 | Delete Collection and Delete Tag are at the left, other delete buttons are centered | New Collection, Edit Collection; New Tag, Edit Tag |
| phone-7 | other | #805 | The search bar and the three buttons under it are too close | Prayers; Tag |
| phone-8 | other | #807 | The Prayer Time tip covers the button it points at | Tip: Prayer Time |
| phone-9 | other | #810, #821 | The title Enter Passphrase is cut at 200% text | Enter Passphrase |
| phone-10 | other | #806 | In landscape, the Prayer Time menus open far from their button | Prayer Time menus (landscape) |
| phone-11 | other | #810 | At 200% text, two choices in the delete collection dialog run together | Delete collection dialog |
| phone-12 | other | #810, #805 | At 200% text, some fields have their label above and some inside the outline | New Prayer, Edit Prayer; Merge Cards; New Tag, Edit Tag; Duplicate Tag Name; Custom color dialog; App Settings; Set PIN; Protect Backup; Enter Passphrase |
| phone-13 | other | #810 | At 200% text, a prayer's details have label and value in swapped colors | Prayer |
| phone-14 | other | #806 | In landscape at 200% text, auto advance leaves no room for the prayer | Prayer Time, landscape, auto advance on |
| tab-1 | other | #810 | The time picker is as tall as the window | Time picker |
| tab-2 | other | #811 | A page opened from an editor is a second dialog over the first | Tag picker; Select Card |
| tab-3 | other | #808 | The marked first collection touches the search bar | Collections; Collection |
| tab-4 | other | #805 | The keyboard covers OK and Cancel of the custom color dialog | Custom color dialog; Custom color dialog on the phone, at 200% text |
| fold-1 | crash | #813 | The app closes when a half-folded foldable goes to the table posture with a collection open | Collections; Collection; Card; Prayer opened from a card; Select Cards; Delete collection dialog; New Prayer from a card; Prayer Time started from a collection |
| fold-2 | other | #814 | Menus and tips lie across the fold | Collections add menu; Tip: Create Your First Prayer Card; Tip: Collections; Tip: Add a Prayer; Card menu; Archived card and its menu; Repeat menu; Day of Month; Tag row menu; Prayer row menu |
| fold-3 | other | #816 | On a table, the keyboard hides the search field below the fold | Collections search results; Tag |
| fold-4 | other | #815 | Half-folded, the dark background of a sheet stops at the fold | What to pray sheet; Filter sheet; Move To sheet; Prayer Time, Cards sheet; Delete color sheet |
| fold-5 | other | #815 | Half-folded like a book, a wide message touches the edge of the screen | Delete prayer dialog; Duplicate Collection Name; Duplicate Tag Name; Custom color dialog; Restore Backup? |
| fold-6 | other | #812 | Default Reminder Time is a boxed field, drawn as a row | App Settings |

## Screen list

Built from `spec.md` Per-screen layout and Pattern to mirror, the launch states of the brief's Shell, and every screen, sheet and dialog that the code of `android/app` shows.

| # | Screen | How to reach it | Required states that apply |
| --- | --- | --- | --- |
| 1 | Opening (launch state) | Start the app cold | loading |
| 2 | Can't Open Your Prayers (launch state) | Seed `corrupt`, start the app | error |
| 3 | Restoring (launch state) | Restore a backup | loading |
| 4 | Welcome | Seed `fresh` | none |
| 5 | Tip: Create Your First Prayer Card | Welcome, Get Started | none |
| 6 | Tip: Collections | Save the first card of the tour | snackbar |
| 7 | Tip: Add a Prayer | Seed OnboardingStep=AddRequest, open a card | none |
| 8 | Tip: Prayer Time | Seed OnboardingStep=PrayerTimeHighlight | none |
| 9 | Clipboard question | Seed `fresh` with ShareHandoffPrompted=false and text on the clipboard | dialogs |
| 10 | No Shared Prayer Found | Clipboard question, Import | dialogs |
| 11 | Recently notified question | Start the activity with the REMINDER_TAP extra | dialogs |
| 12 | Home | Home tab | loading, empty, error, pressed, focused, snackbar |
| 13 | What to pray sheet | Home, Prayer Time | empty |
| 14 | Couldn't Start Prayer Time | Seed `empty`, Home, Prayer Time | dialogs |
| 15 | Choose Cards | What to pray, Choose Cards | empty search, disabled (Start), locked |
| 16 | By Tags | What to pray, By Tags | disabled (Start) |
| 17 | By Collection | What to pray, By Collection | locked |
| 18 | Quick Add | Home, Quick Add | disabled (Save), keyboard up |
| 19 | Quick Add, New Card | Quick Add, New Card | keyboard up |
| 20 | Discard changes | Close an editor after typing | dialogs |
| 21 | Select Card | Quick Add, Card field | empty search, locked |
| 22 | It's Been a While | Home, It's Been a While | empty |
| 23 | Unanswered | Home, Unanswered | empty |
| 24 | Active Cards | Home, Active Cards | empty |
| 25 | Answered on This Day | Home, Answered on This Day | none |
| 26 | Collections | Cards tab | loading, empty, empty search, empty filter, error, locked, pressed, focused, selected in two-pane list, snackbar |
| 27 | Collections add menu | Collections, + | none |
| 28 | Collections search results | Collections, type in Search Cards | empty search, keyboard up |
| 29 | Filter sheet | Collections or Prayers, Filter | none |
| 30 | Collection | Cards, Church | loading, empty, error, locked, selected in two-pane list, snackbar |
| 31 | Collection menu | Collection, More options | none |
| 32 | Select Cards | Long press a card in a collection | none |
| 33 | Select Cards menu | Select Cards, More options | none |
| 34 | Merge Cards | Select two cards, More options, Merge… | disabled (Merge), keyboard up |
| 35 | Move To sheet | Select Cards or a card's menu, Move To | none |
| 36 | Delete cards dialog | Select Cards, Delete | dialogs |
| 37 | Delete collection dialog | Collection menu, Delete Collection… | dialogs |
| 38 | Archived Cards | Cards, Archived Cards | empty |
| 39 | Archived card and its menu | Archived Cards, a card, More options | none |
| 40 | New Collection, Edit Collection | Collection menu, Edit Collection; + then New Collection | disabled (Save), keyboard up |
| 41 | Duplicate Collection Name | Save a collection with a name in use | dialogs |
| 42 | Card | Church, Sarah Mitchell | loading, empty, error, locked, disabled (Pray, Share), snackbar |
| 43 | Card with answered prayers open | Card, 2 Answered | none |
| 44 | Card menu | Card, More options | none |
| 45 | Delete card dialog | Card menu, Delete | dialogs |
| 46 | New Card, Edit Card | Collection, New Card; card, Edit Card | disabled (Save), keyboard up, locked note |
| 47 | Prayers | Prayers tab | loading, empty, empty search, empty filter, error, locked, pressed, focused, disabled (Pray), selected in two-pane list, snackbar |
| 48 | Prayer row menu | Long press a prayer | none |
| 49 | Prayer row swipes | Swipe a prayer | none |
| 50 | Delete prayer dialog | Prayer row menu or prayer, Delete | dialogs |
| 51 | Prayer | Card, a prayer | loading, error (Prayer Not Found), snackbar |
| 52 | New Prayer, Edit Prayer | Card or Prayers, New Prayer; prayer, Edit Prayer | disabled (Save), keyboard up, dialogs (Reminder) |
| 53 | Repeat menu | New Prayer, Remind Me, Repeat | none |
| 54 | Time picker | New Prayer, Time; App Settings, Default Reminder Time | keyboard up (typed time) |
| 55 | Date picker | New Prayer, Date | none |
| 56 | Day of Month | New Prayer, Monthly, Day of Month | none |
| 57 | Tag picker | Prayer editor, Tags | empty search (Create) |
| 58 | Tags | Tags tab | loading, empty, error, pressed, focused, selected in two-pane list, snackbar |
| 59 | Tag row menu | Long press a tag | none |
| 60 | Delete tag dialog | Tag row menu, Delete Tag | dialogs |
| 61 | Tag | Tags, Family | loading, empty, empty search, error, locked, snackbar |
| 62 | Recently Notified | Tags, Recently Notified | empty |
| 63 | New Tag, Edit Tag | Tags, New Tag; tag, Edit Tag | disabled (Save), keyboard up |
| 64 | Duplicate Tag Name | Save a tag with a name in use | dialogs |
| 65 | Custom color dialog | Edit Tag, + | dialogs, keyboard up |
| 66 | Delete color sheet | Edit Tag, long press a custom color, Delete Color | none |
| 67 | Prayer Time | A collection, Pray | disabled (Previous), snackbar, locked |
| 68 | Prayer Time, answered and auto advance | Mark Answered, then Auto Advance on | snackbar |
| 69 | Prayer Time, continued card | Small Group, Pray | none |
| 70 | Prayer Time menus | The timer button; More options on a prayer | none |
| 71 | Prayer Time, Cards sheet | Prayer Time, the collection's name | locked |
| 72 | Prayer Time, finished | Next on the last face | none |
| 73 | Couldn't Record Prayer | A failed write in Prayer Time | error, dialogs |
| 74 | Settings | Settings tab | none |
| 75 | App Settings | Settings, App Settings | notifications refused |
| 76 | Collections in Settings | Settings, Collections | loading, empty, error |
| 77 | Collection row menu in Settings | Long press a collection | none |
| 78 | Backup & Restore | Settings, Backup & Restore | loading (Restoring…) |
| 79 | Restore Backup? | Restore from Backup… | dialogs |
| 80 | Protected backup choice | Back Up Now with a protected card | none |
| 81 | Protect Backup | Protected backup choice, Protect with a Passphrase | disabled, keyboard up |
| 82 | Enter Passphrase | Restore a backup that has a passphrase | error (wrong passphrase) |
| 83 | Restore Complete, Restore Failed | End of a restore | dialogs |
| 84 | Backup failed | A failed write of the backup | dialogs |
| 85 | Help | Settings, Help | none |
| 86 | About | Settings, About | none |
| 87 | Set PIN | Cards, Show confidential cards, on a device with no screen lock and no PIN | disabled (Save), keyboard up |
| 88 | Enter PIN | The same, once a PIN is set | error (wrong PIN), keyboard up |
| 89 | Confirm Import | Open a share link, or share text to the app | keyboard up |
| 90 | Confirm Import, existing card | Confirm Import, Existing Card | locked |
| 91 | Unable to Import | Open a broken share link | dialogs |
| 92 | Couldn't Update Card | A failed change on a card's page | dialogs |
| 93 | Couldn't Update Cards | A failed change to selected cards | dialogs |
| 94 | Couldn't Merge Cards | A failed merge | dialogs |
| 95 | Couldn't Update Prayer | A failed change to a prayer on Prayers, a tag, a Home list or a prayer's page | dialogs |
| 96 | Couldn't Save | A failed save in Quick Add or an editor | dialogs |
| 97 | Can't Load Cards | A failed read of the card list in Quick Add or Confirm Import | dialogs |
| 98 | Couldn't Delete | A failed delete of a collection, or of a tag from its editor | dialogs |
| 99 | Couldn't Delete Tag | A failed delete on Tags or a tag's page | dialogs |
| 100 | Couldn't Mark Answered | A failed write in Prayer Time | dialogs |
| 101 | Couldn't Share | A failed share of a card or a prayer | dialogs |
| 102 | Reminder, time not in the future | Save a One Time reminder whose time has passed | dialogs |

## Phone (`pp_api36`)

### Phone: screens

| # | Screen | Mode | Compared with | How it was checked | Result |
| --- | --- | --- | --- | --- | --- |
| 1 | Opening (launch state) | light | brief Shell, AppShell.swift | code only: `AppShell.kt`; preview `OpeningPreview` | pass |
| 1 | Opening (launch state) | dark | brief Shell, AppShell.swift | code only: `AppShell.kt`; preview `OpeningPreview` | pass |
| 1 | Opening (launch state) | light, 200% text | brief Shell, AppShell.swift | code only: `AppShell.kt`; preview `OpeningPreview` | pass |
| 2 | Can't Open Your Prayers (launch state) | light | brief Shell, AppShell.swift | preview `FailedPreview`, tree `launch-failed` | pass |
| 2 | Can't Open Your Prayers (launch state) | dark | brief Shell, AppShell.swift | preview `FailedPreview`, tree `launch-failed` | pass |
| 2 | Can't Open Your Prayers (launch state) | light, 200% text | brief Shell, AppShell.swift | preview `FailedPreview`, tree `launch-failed` | pass |
| 3 | Restoring (launch state) | light | brief Shell, AppShell.swift | code only: `AppShell.kt`; preview `RestoringPreview` | pass |
| 3 | Restoring (launch state) | dark | brief Shell, AppShell.swift | code only: `AppShell.kt`; preview `RestoringPreview` | pass |
| 3 | Restoring (launch state) | light, 200% text | brief Shell, AppShell.swift | code only: `AppShell.kt`; preview `RestoringPreview` | pass |
| 4 | Welcome | light | phone-welcome-light | capture `welcome` | phone-3 |
| 4 | Welcome | dark | phone-welcome-dark | capture `welcome` | phone-3 |
| 4 | Welcome | light, 200% text | phone-welcome-largest-text | capture `welcome` | phone-3 |
| 5 | Tip: Create Your First Prayer Card | light | Pattern to mirror, no file: Onboarding | capture `tip-add-card` | pass |
| 5 | Tip: Create Your First Prayer Card | dark | Pattern to mirror, no file: Onboarding | capture `tip-add-card` | pass |
| 5 | Tip: Create Your First Prayer Card | light, 200% text | Pattern to mirror, no file: Onboarding | capture `tip-add-card` | pass |
| 6 | Tip: Collections | light | Pattern to mirror, no file: Cards | capture `tip-after-card` | pass |
| 6 | Tip: Collections | dark | Pattern to mirror, no file: Cards | capture `tip-after-card` | pass |
| 6 | Tip: Collections | light, 200% text | Pattern to mirror, no file: Cards | capture `tip-after-card` | pass |
| 7 | Tip: Add a Prayer | light | Pattern to mirror, no file: Onboarding | capture `tip-new-prayer` | pass |
| 7 | Tip: Add a Prayer | dark | Pattern to mirror, no file: Onboarding | capture `tip-new-prayer` | pass |
| 7 | Tip: Add a Prayer | light, 200% text | Pattern to mirror, no file: Onboarding | capture `tip-new-prayer` | pass |
| 8 | Tip: Prayer Time | light | Pattern to mirror, no file: Onboarding | capture `tip-prayer-time` | phone-8 |
| 8 | Tip: Prayer Time | dark | Pattern to mirror, no file: Onboarding | capture `tip-prayer-time` | phone-8 |
| 8 | Tip: Prayer Time | light, 200% text | Pattern to mirror, no file: Onboarding | capture `tip-prayer-time` | pass |
| 9 | Clipboard question | light | Pattern to mirror, no file: Sharing | capture `clipboard-prompt` | pass |
| 9 | Clipboard question | dark | Pattern to mirror, no file: Sharing | capture `clipboard-prompt` | pass |
| 9 | Clipboard question | light, 200% text | Pattern to mirror, no file: Sharing | capture `clipboard-prompt` | pass |
| 10 | No Shared Prayer Found | light | Pattern to mirror, no file: Sharing | capture `clipboard-nothing-found` | pass |
| 10 | No Shared Prayer Found | dark | Pattern to mirror, no file: Sharing | capture `clipboard-nothing-found` | pass |
| 10 | No Shared Prayer Found | light, 200% text | Pattern to mirror, no file: Sharing | capture `clipboard-nothing-found` | pass |
| 11 | Recently notified question | light | Pattern to mirror, no file: Notifications | capture `notified-prayers-dialog` | pass |
| 11 | Recently notified question | dark | Pattern to mirror, no file: Notifications | capture `notified-prayers-dialog` | pass |
| 11 | Recently notified question | light, 200% text | Pattern to mirror, no file: Notifications | capture `notified-prayers-dialog` | pass |
| 12 | Home | light | phone-home-light | capture `home` | phone-3 |
| 12 | Home | dark | phone-home-dark | capture `home` | phone-3 |
| 12 | Home | light, 200% text | phone-home-largest-text | capture `home` | phone-3 |
| 13 | What to pray sheet | light | phone-scope-sheet-light | capture `scope-sheet` | pass |
| 13 | What to pray sheet | dark | phone-scope-sheet-light, spec Type and measures, Color roles | capture `scope-sheet` | pass |
| 13 | What to pray sheet | light, 200% text | phone-scope-sheet-light, spec Type and measures, Color roles | capture `scope-sheet` | pass |
| 14 | Couldn't Start Prayer Time | light | Pattern to mirror, no file: PrayerTime | capture `home-empty-pray` | pass |
| 14 | Couldn't Start Prayer Time | dark | Pattern to mirror, no file: PrayerTime | capture `home-empty-pray` | pass |
| 14 | Couldn't Start Prayer Time | light, 200% text | Pattern to mirror, no file: PrayerTime | capture `home-empty-pray` | pass |
| 15 | Choose Cards | light | phone-choose-cards-light | capture `choose-cards` | pass |
| 15 | Choose Cards | dark | phone-choose-cards-dark | capture `choose-cards` | pass |
| 15 | Choose Cards | light, 200% text | phone-choose-cards-largest-text | capture `choose-cards` | pass |
| 16 | By Tags | light | Pattern to mirror, no file: ChooseTagsSheet | capture `by-tags` | pass |
| 16 | By Tags | dark | Pattern to mirror, no file: ChooseTagsSheet | capture `by-tags` | pass |
| 16 | By Tags | light, 200% text | Pattern to mirror, no file: ChooseTagsSheet | capture `by-tags` | pass |
| 17 | By Collection | light | Pattern to mirror, no file: ChooseCollectionSheet | capture `by-collection` | pass |
| 17 | By Collection | dark | Pattern to mirror, no file: ChooseCollectionSheet | capture `by-collection` | pass |
| 17 | By Collection | light, 200% text | Pattern to mirror, no file: ChooseCollectionSheet | capture `by-collection` | pass |
| 18 | Quick Add | light | phone-quick-add-light | capture `quick-add` | phone-3 |
| 18 | Quick Add | dark | phone-quick-add-dark | capture `quick-add` | phone-3 |
| 18 | Quick Add | light, 200% text | phone-quick-add-largest-text | capture `quick-add` | phone-1, phone-3 |
| 19 | Quick Add, New Card | light | phone-quick-add-light + Pattern to mirror, no file: QuickAdd | capture `quick-add-new-card` | phone-1, phone-3 |
| 19 | Quick Add, New Card | dark | phone-quick-add-dark + Pattern to mirror, no file: QuickAdd | capture `quick-add-new-card` | phone-1, phone-3 |
| 19 | Quick Add, New Card | light, 200% text | phone-quick-add-largest-text + Pattern to mirror, no file: QuickAdd | capture `quick-add-new-card` | phone-1, phone-3 |
| 20 | Discard changes | light | Pattern to mirror, no file: editors | capture `discard-dialog` | pass |
| 20 | Discard changes | dark | Pattern to mirror, no file: editors | capture `discard-dialog` | pass |
| 20 | Discard changes | light, 200% text | Pattern to mirror, no file: editors | capture `discard-dialog` | pass |
| 21 | Select Card | light | Pattern to mirror, no file: CardPickerView | capture `card-picker` | phone-2 |
| 21 | Select Card | dark | Pattern to mirror, no file: CardPickerView | capture `card-picker` | phone-2 |
| 21 | Select Card | light, 200% text | Pattern to mirror, no file: CardPickerView | capture `card-picker` | phone-2 |
| 22 | It's Been a While | light | Pattern to mirror, no file: Home | capture `home-been-a-while` | phone-3 |
| 22 | It's Been a While | dark | Pattern to mirror, no file: Home | capture `home-been-a-while` | phone-3 |
| 22 | It's Been a While | light, 200% text | Pattern to mirror, no file: Home | capture `home-been-a-while` | phone-3 |
| 23 | Unanswered | light | Pattern to mirror, no file: Home | capture `home-unanswered` | pass |
| 23 | Unanswered | dark | Pattern to mirror, no file: Home | capture `home-unanswered` | pass |
| 23 | Unanswered | light, 200% text | Pattern to mirror, no file: Home | capture `home-unanswered` | pass |
| 24 | Active Cards | light | Pattern to mirror, no file: Home | capture `home-active-cards` | pass |
| 24 | Active Cards | dark | Pattern to mirror, no file: Home | capture `home-active-cards` | pass |
| 24 | Active Cards | light, 200% text | Pattern to mirror, no file: Home | capture `home-active-cards` | pass |
| 25 | Answered on This Day | light | Pattern to mirror, no file: Home | capture `home-answered-on-this-day` | pass |
| 25 | Answered on This Day | dark | Pattern to mirror, no file: Home | capture `home-answered-on-this-day` | pass |
| 25 | Answered on This Day | light, 200% text | Pattern to mirror, no file: Home | capture `home-answered-on-this-day` | pass |
| 26 | Collections | light | phone-collections-light | capture `collections` | pass |
| 26 | Collections | dark | phone-collections-dark | capture `collections` | pass |
| 26 | Collections | light, 200% text | phone-collections-largest-text | capture `collections` | pass |
| 27 | Collections add menu | light | phone-collections-light + Pattern to mirror, no file: Cards | capture `collections-add-menu` | pass |
| 27 | Collections add menu | dark | phone-collections-dark + Pattern to mirror, no file: Cards | capture `collections-add-menu` | pass |
| 27 | Collections add menu | light, 200% text | phone-collections-largest-text + Pattern to mirror, no file: Cards | capture `collections-add-menu` | pass |
| 28 | Collections search results | light | Pattern to mirror, no file: Cards | capture `collections-search` | phone-2 |
| 28 | Collections search results | dark | Pattern to mirror, no file: Cards | capture `collections-search` | phone-2 |
| 28 | Collections search results | light, 200% text | Pattern to mirror, no file: Cards | capture `collections-search` | phone-2 |
| 29 | Filter sheet | light | Pattern to mirror, no file: Tags | capture `tag-filter-sheet` | pass |
| 29 | Filter sheet | dark | Pattern to mirror, no file: Tags | capture `tag-filter-sheet` | pass |
| 29 | Filter sheet | light, 200% text | Pattern to mirror, no file: Tags | capture `tag-filter-sheet` | pass |
| 30 | Collection | light | phone-collection-light | capture `collection` | pass |
| 30 | Collection | dark | phone-collection-dark | capture `collection` | pass |
| 30 | Collection | light, 200% text | phone-collection-largest-text | capture `collection` | pass |
| 31 | Collection menu | light | Pattern to mirror, no file: Cards | capture `collection-menu` | pass |
| 31 | Collection menu | dark | Pattern to mirror, no file: Cards | capture `collection-menu` | pass |
| 31 | Collection menu | light, 200% text | Pattern to mirror, no file: Cards | capture `collection-menu` | pass |
| 32 | Select Cards | light | phone-collection-select-light | capture `collection-select` | pass |
| 32 | Select Cards | dark | phone-collection-select-light, spec Type and measures, Color roles | capture `collection-select` | pass |
| 32 | Select Cards | light, 200% text | phone-collection-select-light, spec Type and measures, Color roles | capture `collection-select` | pass |
| 33 | Select Cards menu | light | Pattern to mirror, no file: Cards | capture `collection-select-menu` | pass |
| 33 | Select Cards menu | dark | Pattern to mirror, no file: Cards | capture `collection-select-menu` | pass |
| 33 | Select Cards menu | light, 200% text | Pattern to mirror, no file: Cards | capture `collection-select-menu` | pass |
| 34 | Merge Cards | light | Pattern to mirror, no file: Cards (iOS 2.0.1 issue #759) | capture `merge-cards` | pass |
| 34 | Merge Cards | dark | Pattern to mirror, no file: Cards (iOS 2.0.1 issue #759) | capture `merge-cards` | pass |
| 34 | Merge Cards | light, 200% text | Pattern to mirror, no file: Cards (iOS 2.0.1 issue #759) | capture `merge-cards` | phone-12 |
| 35 | Move To sheet | light | Pattern to mirror, no file: Cards | capture `move-to-sheet` | pass |
| 35 | Move To sheet | dark | Pattern to mirror, no file: Cards | capture `move-to-sheet` | pass |
| 35 | Move To sheet | light, 200% text | Pattern to mirror, no file: Cards | capture `move-to-sheet` | pass |
| 36 | Delete cards dialog | light | Pattern to mirror, no file: Cards | capture `delete-cards-dialog` | pass |
| 36 | Delete cards dialog | dark | Pattern to mirror, no file: Cards | capture `delete-cards-dialog` | pass |
| 36 | Delete cards dialog | light, 200% text | Pattern to mirror, no file: Cards | capture `delete-cards-dialog` | pass |
| 37 | Delete collection dialog | light | Pattern to mirror, no file: Cards | capture `delete-collection-dialog` | pass |
| 37 | Delete collection dialog | dark | Pattern to mirror, no file: Cards | capture `delete-collection-dialog` | pass |
| 37 | Delete collection dialog | light, 200% text | Pattern to mirror, no file: Cards | capture `delete-collection-dialog` | phone-11 |
| 38 | Archived Cards | light | phone-collection-light + Pattern to mirror, no file: Cards | capture `archived-cards` | pass |
| 38 | Archived Cards | dark | phone-collection-dark + Pattern to mirror, no file: Cards | capture `archived-cards` | pass |
| 38 | Archived Cards | light, 200% text | phone-collection-largest-text + Pattern to mirror, no file: Cards | capture `archived-cards` | pass |
| 39 | Archived card and its menu | light | phone-card-light + Pattern to mirror, no file: Cards | capture `archived-card`, `archived-card-menu` | phone-3 |
| 39 | Archived card and its menu | dark | phone-card-dark + Pattern to mirror, no file: Cards | capture `archived-card`, `archived-card-menu` | phone-3 |
| 39 | Archived card and its menu | light, 200% text | phone-card-largest-text + Pattern to mirror, no file: Cards | capture `archived-card`, `archived-card-menu` | phone-3 |
| 40 | New Collection, Edit Collection | light | Pattern to mirror, no file: Collections | capture `collection-editor`, `collection-editor-new` | phone-6 |
| 40 | New Collection, Edit Collection | dark | Pattern to mirror, no file: Collections | capture `collection-editor`, `collection-editor-new` | phone-6 |
| 40 | New Collection, Edit Collection | light, 200% text | Pattern to mirror, no file: Collections | capture `collection-editor`, `collection-editor-new` | phone-1, phone-6 |
| 41 | Duplicate Collection Name | light | Pattern to mirror, no file: Collections | capture `collection-duplicate-dialog` | pass |
| 41 | Duplicate Collection Name | dark | Pattern to mirror, no file: Collections | capture `collection-duplicate-dialog` | pass |
| 41 | Duplicate Collection Name | light, 200% text | Pattern to mirror, no file: Collections | capture `collection-duplicate-dialog` | pass |
| 42 | Card | light | phone-card-light | capture `card` | phone-3 |
| 42 | Card | dark | phone-card-dark | capture `card` | phone-3 |
| 42 | Card | light, 200% text | phone-card-largest-text | capture `card` | phone-3 |
| 43 | Card with answered prayers open | light | phone-card-light | capture `card-answered` | phone-3 |
| 43 | Card with answered prayers open | dark | phone-card-dark | capture `card-answered` | phone-3 |
| 43 | Card with answered prayers open | light, 200% text | phone-card-largest-text | capture `card-answered` | phone-3 |
| 44 | Card menu | light | Pattern to mirror, no file: Cards | capture `card-menu` | pass |
| 44 | Card menu | dark | Pattern to mirror, no file: Cards | capture `card-menu` | pass |
| 44 | Card menu | light, 200% text | Pattern to mirror, no file: Cards | capture `card-menu` | pass |
| 45 | Delete card dialog | light | Pattern to mirror, no file: Cards | capture `delete-card-dialog` | pass |
| 45 | Delete card dialog | dark | Pattern to mirror, no file: Cards | capture `delete-card-dialog` | pass |
| 45 | Delete card dialog | light, 200% text | Pattern to mirror, no file: Cards | capture `delete-card-dialog` | pass |
| 46 | New Card, Edit Card | light | Pattern to mirror, no file: Cards | capture `card-editor-new`, `card-editor` | phone-1, phone-3 |
| 46 | New Card, Edit Card | dark | Pattern to mirror, no file: Cards | capture `card-editor-new`, `card-editor` | phone-1, phone-3 |
| 46 | New Card, Edit Card | light, 200% text | Pattern to mirror, no file: Cards | capture `card-editor-new`, `card-editor` | phone-1, phone-3 |
| 47 | Prayers | light | phone-prayers-light | capture `prayers` | phone-7 |
| 47 | Prayers | dark | phone-prayers-dark | capture `prayers` | phone-7 |
| 47 | Prayers | light, 200% text | phone-prayers-largest-text | capture `prayers` | phone-1, phone-7 |
| 48 | Prayer row menu | light | spec Gap resolutions 6 | capture `prayer-row-menu` | phone-1 |
| 48 | Prayer row menu | dark | spec Gap resolutions 6 | capture `prayer-row-menu` | phone-1 |
| 48 | Prayer row menu | light, 200% text | spec Gap resolutions 6 | capture `prayer-row-menu` | phone-1 |
| 49 | Prayer row swipes | light | spec Gap resolutions 6 | capture `prayer-swipe-answer`, `prayer-swipe-delete` | pass |
| 49 | Prayer row swipes | dark | spec Gap resolutions 6 | capture `prayer-swipe-answer`, `prayer-swipe-delete` | pass |
| 49 | Prayer row swipes | light, 200% text | spec Gap resolutions 6 | capture `prayer-swipe-answer`, `prayer-swipe-delete` | pass |
| 50 | Delete prayer dialog | light | Pattern to mirror, no file: Prayers | capture `delete-prayer-dialog` | pass |
| 50 | Delete prayer dialog | dark | Pattern to mirror, no file: Prayers | capture `delete-prayer-dialog` | pass |
| 50 | Delete prayer dialog | light, 200% text | Pattern to mirror, no file: Prayers | capture `delete-prayer-dialog` | pass |
| 51 | Prayer | light | phone-prayer-light | capture `prayer` | phone-3 |
| 51 | Prayer | dark | phone-prayer-dark | capture `prayer` | phone-3 |
| 51 | Prayer | light, 200% text | phone-prayer-largest-text | capture `prayer` | phone-3, phone-13 |
| 52 | New Prayer, Edit Prayer | light | phone-new-prayer-light | capture `prayer-editor-reminder`, `prayer-editor` | phone-3 |
| 52 | New Prayer, Edit Prayer | dark | phone-new-prayer-light, spec Type and measures, Color roles | capture `prayer-editor-reminder`, `prayer-editor` | phone-3 |
| 52 | New Prayer, Edit Prayer | light, 200% text | phone-new-prayer-light, spec Type and measures, Color roles | capture `prayer-editor-reminder`, `prayer-editor` | phone-3, phone-12 |
| 53 | Repeat menu | light | Pattern to mirror, no file: Prayers | capture `prayer-editor-repeat-menu` | pass |
| 53 | Repeat menu | dark | Pattern to mirror, no file: Prayers | capture `prayer-editor-repeat-menu` | pass |
| 53 | Repeat menu | light, 200% text | Pattern to mirror, no file: Prayers | capture `prayer-editor-repeat-menu` | phone-12 |
| 54 | Time picker | light | spec Type and measures, Color roles | capture `time-picker` | phone-4 |
| 54 | Time picker | dark | spec Type and measures, Color roles | capture `time-picker` | phone-4 |
| 54 | Time picker | light, 200% text | spec Type and measures, Color roles | capture `time-picker` | phone-4 |
| 55 | Date picker | light | spec Type and measures, Color roles | capture `date-picker` | pass |
| 55 | Date picker | dark | spec Type and measures, Color roles | capture `date-picker` | pass |
| 55 | Date picker | light, 200% text | spec Type and measures, Color roles | capture `date-picker` | pass |
| 56 | Day of Month | light | Pattern to mirror, no file: Prayers | capture `day-of-month-picker` | pass |
| 56 | Day of Month | dark | Pattern to mirror, no file: Prayers | capture `day-of-month-picker` | pass |
| 56 | Day of Month | light, 200% text | Pattern to mirror, no file: Prayers | capture `day-of-month-picker` | pass |
| 57 | Tag picker | light | Pattern to mirror, no file: Tags | capture `tag-picker` | pass |
| 57 | Tag picker | dark | Pattern to mirror, no file: Tags | capture `tag-picker` | pass |
| 57 | Tag picker | light, 200% text | Pattern to mirror, no file: Tags | capture `tag-picker` | pass |
| 58 | Tags | light | phone-tags-light | capture `tags` | pass |
| 58 | Tags | dark | phone-tags-dark | capture `tags` | pass |
| 58 | Tags | light, 200% text | phone-tags-largest-text | capture `tags` | pass |
| 59 | Tag row menu | light | spec Gap resolutions 6 | capture `tag-row-menu` | pass |
| 59 | Tag row menu | dark | spec Gap resolutions 6 | capture `tag-row-menu` | pass |
| 59 | Tag row menu | light, 200% text | spec Gap resolutions 6 | capture `tag-row-menu` | pass |
| 60 | Delete tag dialog | light | Pattern to mirror, no file: Tags | capture `delete-tag-dialog` | pass |
| 60 | Delete tag dialog | dark | Pattern to mirror, no file: Tags | capture `delete-tag-dialog` | pass |
| 60 | Delete tag dialog | light, 200% text | Pattern to mirror, no file: Tags | capture `delete-tag-dialog` | pass |
| 61 | Tag | light | phone-tag-light | capture `tag` | phone-5, phone-7 |
| 61 | Tag | dark | phone-tag-dark | capture `tag` | phone-5, phone-7 |
| 61 | Tag | light, 200% text | phone-tag-largest-text | capture `tag` | phone-1, phone-7 |
| 62 | Recently Notified | light | phone-tag-light | capture `tag-recently-notified` | phone-7 |
| 62 | Recently Notified | dark | phone-tag-dark | capture `tag-recently-notified` | phone-7 |
| 62 | Recently Notified | light, 200% text | phone-tag-largest-text | capture `tag-recently-notified` | phone-7 |
| 63 | New Tag, Edit Tag | light | Pattern to mirror, no file: Tags | capture `tag-editor`, `tag-editor-new` | phone-6 |
| 63 | New Tag, Edit Tag | dark | Pattern to mirror, no file: Tags | capture `tag-editor`, `tag-editor-new` | phone-6 |
| 63 | New Tag, Edit Tag | light, 200% text | Pattern to mirror, no file: Tags | capture `tag-editor`, `tag-editor-new` | phone-6, phone-12 |
| 64 | Duplicate Tag Name | light | Pattern to mirror, no file: Tags | capture `tag-duplicate-dialog` | pass |
| 64 | Duplicate Tag Name | dark | Pattern to mirror, no file: Tags | capture `tag-duplicate-dialog` | pass |
| 64 | Duplicate Tag Name | light, 200% text | Pattern to mirror, no file: Tags | capture `tag-duplicate-dialog` | phone-12 |
| 65 | Custom color dialog | light | Pattern to mirror, no file: Tags (color dialog) | capture `custom-color-dialog` | pass |
| 65 | Custom color dialog | dark | Pattern to mirror, no file: Tags (color dialog) | capture `custom-color-dialog` | pass |
| 65 | Custom color dialog | light, 200% text | Pattern to mirror, no file: Tags (color dialog) | capture `custom-color-dialog` | phone-12 |
| 66 | Delete color sheet | light | Pattern to mirror, no file: Tags | capture `delete-color-dialog` | pass |
| 66 | Delete color sheet | dark | Pattern to mirror, no file: Tags | capture `delete-color-dialog` | pass |
| 66 | Delete color sheet | light, 200% text | Pattern to mirror, no file: Tags | capture `delete-color-dialog` | pass |
| 67 | Prayer Time | light | phone-prayer-time-light | capture `prayer-time-first` | phone-3 |
| 67 | Prayer Time | dark | phone-prayer-time-dark | capture `prayer-time-first` | phone-3 |
| 67 | Prayer Time | light, 200% text | phone-prayer-time-largest-text | capture `prayer-time-first` | phone-3 |
| 68 | Prayer Time, answered and auto advance | light | phone-prayer-time-answered-auto-light | capture `prayer-time-auto-on` | phone-3 |
| 68 | Prayer Time, answered and auto advance | dark | phone-prayer-time-answered-auto-dark | capture `prayer-time-auto-on` | phone-3 |
| 68 | Prayer Time, answered and auto advance | light, 200% text | phone-prayer-time-answered-auto-largest-text | capture `prayer-time-auto-on` | phone-3 |
| 69 | Prayer Time, continued card | light | phone-prayer-time-continued-light | capture `prayer-time-continued` | phone-3 |
| 69 | Prayer Time, continued card | dark | phone-prayer-time-continued-dark | capture `prayer-time-continued` | phone-3 |
| 69 | Prayer Time, continued card | light, 200% text | phone-prayer-time-continued-largest-text | capture `prayer-time-continued` | phone-3 |
| 70 | Prayer Time menus | light | Pattern to mirror, no file: PrayerTime (More options: iOS 2.0.1 issue #756) | capture `prayer-time-auto-menu`, `prayer-time-prayer-menu` | phone-1 |
| 70 | Prayer Time menus | dark | Pattern to mirror, no file: PrayerTime (More options: iOS 2.0.1 issue #756) | capture `prayer-time-auto-menu`, `prayer-time-prayer-menu` | phone-1 |
| 70 | Prayer Time menus | light, 200% text | Pattern to mirror, no file: PrayerTime (More options: iOS 2.0.1 issue #756) | capture `prayer-time-auto-menu`, `prayer-time-prayer-menu` | phone-1 |
| 71 | Prayer Time, Cards sheet | light | Pattern to mirror, no file: SessionCardsSheet (iOS 2.0.1 issue #755) | capture `prayer-time-cards-sheet` | phone-2 |
| 71 | Prayer Time, Cards sheet | dark | Pattern to mirror, no file: SessionCardsSheet (iOS 2.0.1 issue #755) | capture `prayer-time-cards-sheet` | phone-2 |
| 71 | Prayer Time, Cards sheet | light, 200% text | Pattern to mirror, no file: SessionCardsSheet (iOS 2.0.1 issue #755) | capture `prayer-time-cards-sheet` | phone-2 |
| 72 | Prayer Time, finished | light | phone-prayer-time-finished-light | capture `prayer-time-finished` | phone-3 |
| 72 | Prayer Time, finished | dark | phone-prayer-time-finished-dark | capture `prayer-time-finished` | phone-3 |
| 72 | Prayer Time, finished | light, 200% text | phone-prayer-time-finished-largest-text | capture `prayer-time-finished` | phone-3 |
| 73 | Couldn't Record Prayer | light | Pattern to mirror, no file: PrayerTime | code only: `prayertime/PrayerSessionView.kt`; preview `RecordingFailurePreview` | pass |
| 73 | Couldn't Record Prayer | dark | Pattern to mirror, no file: PrayerTime | code only: `prayertime/PrayerSessionView.kt`; preview `RecordingFailurePreview` | pass |
| 73 | Couldn't Record Prayer | light, 200% text | Pattern to mirror, no file: PrayerTime | code only: `prayertime/PrayerSessionView.kt`; preview `RecordingFailurePreview` | pass |
| 74 | Settings | light | phone-settings-light | capture `settings` | pass |
| 74 | Settings | dark | phone-settings-light, spec Type and measures, Color roles | capture `settings` | pass |
| 74 | Settings | light, 200% text | phone-settings-light, spec Type and measures, Color roles | capture `settings` | pass |
| 75 | App Settings | light | foldable-settings-app-settings-light + Pattern to mirror, no file: Settings | capture `app-settings`, `app-settings-refused` | pass |
| 75 | App Settings | dark | foldable-settings-app-settings-light + Pattern to mirror, no file: Settings, spec Type and measures, Color roles | capture `app-settings`, `app-settings-refused` | pass |
| 75 | App Settings | light, 200% text | foldable-settings-app-settings-light + Pattern to mirror, no file: Settings, spec Type and measures, Color roles | capture `app-settings`, `app-settings-refused` | phone-12 |
| 76 | Collections in Settings | light | Pattern to mirror, no file: Collections | capture `settings-collections` | pass |
| 76 | Collections in Settings | dark | Pattern to mirror, no file: Collections | capture `settings-collections` | pass |
| 76 | Collections in Settings | light, 200% text | Pattern to mirror, no file: Collections | capture `settings-collections` | pass |
| 77 | Collection row menu in Settings | light | Pattern to mirror, no file: Collections | capture `settings-collections-menu` | pass |
| 77 | Collection row menu in Settings | dark | Pattern to mirror, no file: Collections | capture `settings-collections-menu` | pass |
| 77 | Collection row menu in Settings | light, 200% text | Pattern to mirror, no file: Collections | capture `settings-collections-menu` | pass |
| 78 | Backup & Restore | light | Pattern to mirror, no file: Backup | capture `backup` | phone-3 |
| 78 | Backup & Restore | dark | Pattern to mirror, no file: Backup | capture `backup` | phone-3 |
| 78 | Backup & Restore | light, 200% text | Pattern to mirror, no file: Backup | capture `backup` | phone-3 |
| 79 | Restore Backup? | light | Pattern to mirror, no file: Backup | capture `restore-confirm-dialog` | pass |
| 79 | Restore Backup? | dark | Pattern to mirror, no file: Backup | capture `restore-confirm-dialog` | pass |
| 79 | Restore Backup? | light, 200% text | Pattern to mirror, no file: Backup | capture `restore-confirm-dialog` | pass |
| 80 | Protected backup choice | light | Pattern to mirror, no file: Backup | preview `BackupChoicePreview`, tree `protected-backup-choice` (screen shows only with a protected card) | pass |
| 80 | Protected backup choice | dark | Pattern to mirror, no file: Backup | preview `BackupChoicePreview`, tree `protected-backup-choice` (screen shows only with a protected card) | pass |
| 80 | Protected backup choice | light, 200% text | Pattern to mirror, no file: Backup | preview `BackupChoicePreview`, tree `protected-backup-choice` (screen shows only with a protected card) | pass |
| 81 | Protect Backup | light | phone-protect-backup-light | preview `ProtectBackupShownPreview`, tree `protected-passphrase` (screen shows only with a protected card) | pass |
| 81 | Protect Backup | dark | phone-protect-backup-light, spec Type and measures, Color roles | preview `ProtectBackupShownPreview`, tree `protected-passphrase` (screen shows only with a protected card) | pass |
| 81 | Protect Backup | light, 200% text | phone-protect-backup-light, spec Type and measures, Color roles | preview `ProtectBackupShownPreview`, tree `protected-passphrase` (screen shows only with a protected card) | phone-12 |
| 82 | Enter Passphrase | light | phone-protect-backup-light + Pattern to mirror, no file: Backup | code only: `android/app/src/main/kotlin/com/multithreadedllc/prayercards/backup/PassphraseSheet.kt`; preview `EnterPassphraseRefusedPreview` (screen shows only for a backup with protected cards) | pass |
| 82 | Enter Passphrase | dark | phone-protect-backup-light + Pattern to mirror, no file: Backup, spec Type and measures, Color roles | code only: `android/app/src/main/kotlin/com/multithreadedllc/prayercards/backup/PassphraseSheet.kt`; preview `EnterPassphraseRefusedPreview` (screen shows only for a backup with protected cards) | pass |
| 82 | Enter Passphrase | light, 200% text | phone-protect-backup-light + Pattern to mirror, no file: Backup, spec Type and measures, Color roles | code only: `android/app/src/main/kotlin/com/multithreadedllc/prayercards/backup/PassphraseSheet.kt`; preview `EnterPassphraseRefusedPreview` (screen shows only for a backup with protected cards) | phone-9, phone-12 |
| 83 | Restore Complete, Restore Failed | light | Pattern to mirror, no file: Backup | capture `restore-failed`, `restore-complete` | pass |
| 83 | Restore Complete, Restore Failed | dark | Pattern to mirror, no file: Backup | capture `restore-failed`, `restore-complete` | pass |
| 83 | Restore Complete, Restore Failed | light, 200% text | Pattern to mirror, no file: Backup | capture `restore-failed`, `restore-complete` | pass |
| 84 | Backup failed | light | Pattern to mirror, no file: Backup | code only: `backup/BackupRestoreView.kt`, `collections/CollectionDeleteFlow.kt`; preview `BackupFailedPreview` | pass |
| 84 | Backup failed | dark | Pattern to mirror, no file: Backup | code only: `backup/BackupRestoreView.kt`, `collections/CollectionDeleteFlow.kt`; preview `BackupFailedPreview` | pass |
| 84 | Backup failed | light, 200% text | Pattern to mirror, no file: Backup | code only: `backup/BackupRestoreView.kt`, `collections/CollectionDeleteFlow.kt`; preview `BackupFailedPreview` | pass |
| 85 | Help | light | Pattern to mirror, no file: Settings | capture `help` | pass |
| 85 | Help | dark | Pattern to mirror, no file: Settings | capture `help` | pass |
| 85 | Help | light, 200% text | Pattern to mirror, no file: Settings | capture `help` | pass |
| 86 | About | light | Pattern to mirror, no file: Settings | capture `about`, `about-log` | pass |
| 86 | About | dark | Pattern to mirror, no file: Settings | capture `about`, `about-log` | pass |
| 86 | About | light, 200% text | Pattern to mirror, no file: Settings | capture `about`, `about-log` | pass |
| 87 | Set PIN | light | Pattern to mirror, no file: Confidential | capture `set-pin` | pass |
| 87 | Set PIN | dark | Pattern to mirror, no file: Confidential | capture `set-pin` | pass |
| 87 | Set PIN | light, 200% text | Pattern to mirror, no file: Confidential | capture `set-pin` | phone-12 |
| 88 | Enter PIN | light | Pattern to mirror, no file: Confidential | capture `enter-pin` | pass |
| 88 | Enter PIN | dark | Pattern to mirror, no file: Confidential | capture `enter-pin` | pass |
| 88 | Enter PIN | light, 200% text | Pattern to mirror, no file: Confidential | capture `enter-pin` | pass |
| 89 | Confirm Import | light | Pattern to mirror, no file: Import | capture `confirm-import` | phone-1, phone-3 |
| 89 | Confirm Import | dark | Pattern to mirror, no file: Import | capture `confirm-import` | phone-1, phone-3 |
| 89 | Confirm Import | light, 200% text | Pattern to mirror, no file: Import | capture `confirm-import` | phone-1, phone-3 |
| 90 | Confirm Import, existing card | light | Pattern to mirror, no file: Import | capture `confirm-import-existing` | phone-3 |
| 90 | Confirm Import, existing card | dark | Pattern to mirror, no file: Import | capture `confirm-import-existing` | phone-3 |
| 90 | Confirm Import, existing card | light, 200% text | Pattern to mirror, no file: Import | capture `confirm-import-existing` | phone-1, phone-3 |
| 91 | Unable to Import | light | Pattern to mirror, no file: Sharing | capture `import-error` | pass |
| 91 | Unable to Import | dark | Pattern to mirror, no file: Sharing | capture `import-error` | pass |
| 91 | Unable to Import | light, 200% text | Pattern to mirror, no file: Sharing | capture `import-error` | pass |
| 92 | Couldn't Update Card | light | Pattern to mirror, no file: Cards | code only: `cards/CardDetailScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 92 | Couldn't Update Card | dark | Pattern to mirror, no file: Cards | code only: `cards/CardDetailScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 92 | Couldn't Update Card | light, 200% text | Pattern to mirror, no file: Cards | code only: `cards/CardDetailScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 93 | Couldn't Update Cards | light | Pattern to mirror, no file: Cards | code only: `cards/CollectionCardsView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 93 | Couldn't Update Cards | dark | Pattern to mirror, no file: Cards | code only: `cards/CollectionCardsView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 93 | Couldn't Update Cards | light, 200% text | Pattern to mirror, no file: Cards | code only: `cards/CollectionCardsView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 94 | Couldn't Merge Cards | light | Pattern to mirror, no file: Cards | code only: `cards/CollectionCardsView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 94 | Couldn't Merge Cards | dark | Pattern to mirror, no file: Cards | code only: `cards/CollectionCardsView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 94 | Couldn't Merge Cards | light, 200% text | Pattern to mirror, no file: Cards | code only: `cards/CollectionCardsView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 95 | Couldn't Update Prayer | light | Pattern to mirror, no file: Prayers | code only: `prayers/PrayersScreen.kt`, `prayers/PrayerDetailScreen.kt`, `home/HomeListScreen.kt`, `tags/TagPrayersScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 95 | Couldn't Update Prayer | dark | Pattern to mirror, no file: Prayers | code only: `prayers/PrayersScreen.kt`, `prayers/PrayerDetailScreen.kt`, `home/HomeListScreen.kt`, `tags/TagPrayersScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 95 | Couldn't Update Prayer | light, 200% text | Pattern to mirror, no file: Prayers | code only: `prayers/PrayersScreen.kt`, `prayers/PrayerDetailScreen.kt`, `home/HomeListScreen.kt`, `tags/TagPrayersScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 96 | Couldn't Save | light | Pattern to mirror, no file: editors | code only: `prayers/QuickAddView.kt`, `cards/CardEditorScreen.kt`, `collections/CollectionEditorScreen.kt`, `prayers/PrayerEditorScreen.kt`, `tags/TagEditorScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 96 | Couldn't Save | dark | Pattern to mirror, no file: editors | code only: `prayers/QuickAddView.kt`, `cards/CardEditorScreen.kt`, `collections/CollectionEditorScreen.kt`, `prayers/PrayerEditorScreen.kt`, `tags/TagEditorScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 96 | Couldn't Save | light, 200% text | Pattern to mirror, no file: editors | code only: `prayers/QuickAddView.kt`, `cards/CardEditorScreen.kt`, `collections/CollectionEditorScreen.kt`, `prayers/PrayerEditorScreen.kt`, `tags/TagEditorScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 97 | Can't Load Cards | light | Pattern to mirror, no file: QuickAdd | code only: `prayers/QuickAddView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 97 | Can't Load Cards | dark | Pattern to mirror, no file: QuickAdd | code only: `prayers/QuickAddView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 97 | Can't Load Cards | light, 200% text | Pattern to mirror, no file: QuickAdd | code only: `prayers/QuickAddView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 98 | Couldn't Delete | light | Pattern to mirror, no file: editors | code only: `collections/CollectionDeleteFlow.kt`, `tags/TagEditorScreen.kt` | pass |
| 98 | Couldn't Delete | dark | Pattern to mirror, no file: editors | code only: `collections/CollectionDeleteFlow.kt`, `tags/TagEditorScreen.kt` | pass |
| 98 | Couldn't Delete | light, 200% text | Pattern to mirror, no file: editors | code only: `collections/CollectionDeleteFlow.kt`, `tags/TagEditorScreen.kt` | pass |
| 99 | Couldn't Delete Tag | light | Pattern to mirror, no file: Tags | code only: `tags/TagsScreen.kt`, `tags/TagPrayersScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 99 | Couldn't Delete Tag | dark | Pattern to mirror, no file: Tags | code only: `tags/TagsScreen.kt`, `tags/TagPrayersScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 99 | Couldn't Delete Tag | light, 200% text | Pattern to mirror, no file: Tags | code only: `tags/TagsScreen.kt`, `tags/TagPrayersScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 100 | Couldn't Mark Answered | light | Pattern to mirror, no file: PrayerTime | code only: `prayertime/PrayerSessionView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 100 | Couldn't Mark Answered | dark | Pattern to mirror, no file: PrayerTime | code only: `prayertime/PrayerSessionView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 100 | Couldn't Mark Answered | light, 200% text | Pattern to mirror, no file: PrayerTime | code only: `prayertime/PrayerSessionView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 101 | Couldn't Share | light | Pattern to mirror, no file: Sharing | code only: `sharing/ShareSheet.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 101 | Couldn't Share | dark | Pattern to mirror, no file: Sharing | code only: `sharing/ShareSheet.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 101 | Couldn't Share | light, 200% text | Pattern to mirror, no file: Sharing | code only: `sharing/ShareSheet.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 102 | Reminder, time not in the future | light | Pattern to mirror, no file: Prayers | capture `reminder-past-dialog` | pass |
| 102 | Reminder, time not in the future | dark | Pattern to mirror, no file: Prayers | code only: `prayers/PrayerEditorScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 102 | Reminder, time not in the future | light, 200% text | Pattern to mirror, no file: Prayers | code only: `prayers/PrayerEditorScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |

### Phone: Prayer Time in landscape

Landscape Mode on. Compared with the portrait file of each state and with #727: the card fills the space between the top row and the buttons.

| State | Mode | Compared with | How it was checked | Result |
| --- | --- | --- | --- | --- |
| First card | light | phone-prayer-time-light | capture `landscape-first` | phone-3 |
| First card | dark | phone-prayer-time-dark | capture `landscape-first` | phone-3 |
| First card | light, 200% text | phone-prayer-time-largest-text | capture `landscape-first` | phone-3 |
| Prayer checked | light | phone-prayer-time-light | capture `landscape-checked` | phone-3 |
| Prayer checked | dark | phone-prayer-time-dark | capture `landscape-checked` | phone-3 |
| Prayer checked | light, 200% text | phone-prayer-time-largest-text | capture `landscape-checked` | phone-3 |
| Answered, snackbar | light | phone-prayer-time-answered-auto-light | capture `landscape-answered` | phone-3 |
| Answered, snackbar | dark | phone-prayer-time-answered-auto-dark | capture `landscape-answered` | phone-3 |
| Answered, snackbar | light, 200% text | phone-prayer-time-answered-auto-largest-text | capture `landscape-answered` | phone-3 |
| Auto advance on | light | phone-prayer-time-answered-auto-light | capture `landscape-auto-on` | phone-3 |
| Auto advance on | dark | phone-prayer-time-answered-auto-dark | capture `landscape-auto-on` | phone-3 |
| Auto advance on | light, 200% text | phone-prayer-time-answered-auto-largest-text | capture `landscape-auto-on` | phone-3, phone-14 |
| Paused | light | phone-prayer-time-answered-auto-light | capture `landscape-paused` | phone-3 |
| Paused | dark | phone-prayer-time-answered-auto-dark | capture `landscape-paused` | phone-3 |
| Paused | light, 200% text | phone-prayer-time-answered-auto-largest-text | capture `landscape-paused` | phone-3, phone-14 |
| Next card with auto advance | light | phone-prayer-time-answered-auto-light | capture `landscape-auto-next` | phone-3 |
| Next card with auto advance | dark | phone-prayer-time-answered-auto-dark | capture `landscape-auto-next` | phone-3 |
| Next card with auto advance | light, 200% text | phone-prayer-time-answered-auto-largest-text | capture `landscape-auto-next` | phone-3, phone-14 |
| Auto advance menu | light | portrait menu | capture `landscape-auto-menu` | phone-10 |
| Auto advance menu | dark | portrait menu | capture `landscape-auto-menu` | phone-10 |
| Auto advance menu | light, 200% text | portrait menu | capture `landscape-auto-menu` | phone-10 |
| More options menu | light | portrait menu | capture `landscape-prayer-menu` | phone-1, phone-10 |
| More options menu | dark | portrait menu | capture `landscape-prayer-menu` | phone-1, phone-10 |
| More options menu | light, 200% text | portrait menu | capture `landscape-prayer-menu` | phone-1, phone-10 |
| Continued card | light | phone-prayer-time-continued-light | capture `landscape-continued` | phone-3 |
| Continued card | dark | phone-prayer-time-continued-dark | capture `landscape-continued` | phone-3 |
| Continued card | light, 200% text | phone-prayer-time-continued-largest-text | capture `landscape-continued` | phone-3 |
| Cards sheet | light | iOS SessionCardsSheet | capture `landscape-cards-sheet` | phone-2 |
| Cards sheet | dark | iOS SessionCardsSheet | capture `landscape-cards-sheet` | phone-2 |
| Cards sheet | light, 200% text | iOS SessionCardsSheet | capture `landscape-cards-sheet` | phone-2 |
| Finished | light | phone-prayer-time-finished-light | capture `landscape-finished` | phone-3 |
| Finished | dark | phone-prayer-time-finished-dark | capture `landscape-finished` | phone-3 |
| Finished | light, 200% text | phone-prayer-time-finished-largest-text | capture `landscape-finished` | phone-3 |

### Phone: required states, light

`selected in a two-pane list` does not apply: the phone has one pane. A window that can show a locked card refuses pictures, so those rows use the tree and a preview, or were read from the code.

| Screen | State | How it was checked | Result |
| --- | --- | --- | --- |
| Opening | loading | code only: `AppShell.kt`; preview `OpeningPreview` | pass |
| Restoring | loading | code only: `AppShell.kt`; preview `RestoringPreview` | pass |
| Can't Open Your Prayers | error | preview `FailedPreview`, tree `launch-failed` | pass |
| Home | loading | code only: `home/HomeView.kt`, `prayertime/PrayerTimeSheet.kt`; preview `LoadingHomePreview` | phone-3 |
| Home | empty | capture `home-empty`, `home-no-active` | phone-3 |
| Home | error | capture `error-home` | pass |
| Home | pressed | capture `pressed-button` | phone-3 |
| Home | focused | capture `focus-home` | phone-3 |
| Home | snackbar | capture `snackbar-home` | phone-3 |
| Home | locked | code only: `home/HomeModel.kt`, `android/prayerkit/src/main/kotlin/com/multithreadedllc/prayercards/prayerkit/prayers/HomeMetrics.kt`; tree `protected-home`: counts leave locked cards out | pass |
| What to pray sheet | empty | capture `home-empty-pray` | pass |
| Tip: Collections | snackbar | capture `tip-after-card` | pass |
| Choose Cards | loading | code only: `prayertime/ChooseCardsSheet.kt`, `prayertime/ScopeLoader.kt`; preview `LoadingChooseCardsPreview` | pass |
| Choose Cards | empty search | capture `choose-cards-no-results` | pass |
| Choose Cards | error | code only: `prayertime/ChooseCardsSheet.kt`, `prayertime/ScopeLoader.kt`; preview `FailedChooseCardsPreview` | pass |
| Choose Cards | disabled (Start) | capture `choose-cards-none` | pass |
| Choose Cards | locked | code only: `prayertime/PrayerTimeLauncher.kt`; tree `protected-choose-cards`: no locked card is offered | pass |
| By Tags | disabled (Start) | capture `by-tags-none` | pass |
| By Collection | disabled (Start) | capture `by-collection-none` | pass |
| By Collection | locked | code only: `prayertime/ChooseCollectionSheet.kt`, `prayertime/PrayerTimeLauncher.kt`; preview `ChosenCollectionPreview` | pass |
| Quick Add | disabled (Save) | capture `quick-add-empty` | phone-3 |
| Quick Add | keyboard up | capture `quick-add-keyboard` | phone-3 |
| Quick Add, New Card | keyboard up | code only: `prayers/QuickAddView.kt`, `AdaptiveDialog.kt` | phone-3 |
| Select Card | empty search | capture `card-picker-no-results` | pass |
| Select Card | locked | tree `protected-card-picker`, preview `CardPickerPreview` | phone-2 |
| It's Been a While | empty | capture `empty-its` | pass |
| Unanswered | empty | capture `empty-unanswered` | pass |
| Active Cards | empty | capture `empty-active` | pass |
| Collections | loading | code only: `cards/CardsView.kt`, `ListScaffold.kt`; preview `LoadingCardsPreview` | pass |
| Collections | empty | capture `collections-empty` | pass |
| Collections | empty search | capture `collections-no-results` | pass |
| Collections | empty filter | capture `collections-no-match` | pass |
| Collections | error | capture `error-collections` | pass |
| Collections | locked | preview `LockedCollectionsPreview`, `HiddenCardResultsPreview`, tree `protected-collections` | pass |
| Collections | unlocked | preview `UnlockedCollectionsPreview`, capture `collections-unlocked` | pass |
| Collections | pressed | capture `pressed-row` | pass |
| Collections | focused | capture `focus-collections` | pass |
| Collections | snackbar | capture `snackbar-collections` | pass |
| Collections | keyboard up | capture `collections-search` | phone-2 |
| Collection | loading | code only: `cards/CollectionCardsView.kt`; preview `LoadingCollectionPreview` | pass |
| Collection | empty | capture `archived-empty` | pass |
| Collection | error | code only: `cards/CollectionCardsView.kt`; preview `FailedCollectionPreview` | pass |
| Collection | locked | preview `FilledCollectionPreview`, `HiddenCollectionPreview`, tree `protected-collection` | pass |
| Collection | snackbar | capture `snackbar-moved`, `snackbar-archived` | pass |
| Merge Cards | keyboard up | capture `keyboard-merge` | pass |
| Merge Cards | disabled (Merge) | capture `merge-empty` | pass |
| Move To sheet | locked | code only: `cards/MoveToCollectionSheet.kt`, `cards/CollectionNameLabel.kt`; preview `MoveToCollectionLockedPreview` | pass |
| Archived Cards | empty | capture `archived-empty` | pass |
| New Collection, Edit Collection | disabled (Save) | capture `collection-editor-new` | pass |
| New Collection, Edit Collection | keyboard up | capture `keyboard-collection-editor` | phone-6 |
| New Collection, Edit Collection | locked | code only: `collections/CollectionEditorScreen.kt`; preview `ProtectedCollectionPreview` | phone-6 |
| Card | loading | code only: `cards/CardDetailScreen.kt`; preview `LoadingCardPreview` | pass |
| Card | empty | capture `card-empty` | phone-3 |
| Card | error | code only: `cards/CardDetailScreen.kt`; preview `FailedCardPreview` | pass |
| Card | disabled (Pray, Share) | capture `card-empty` | phone-3 |
| Card | snackbar | capture `snackbar-card` | phone-3 |
| Card | locked | code only: `cards/CardDetailScreen.kt`, `cards/CardDetailModel.kt`, `prayertime/PrayerTimeStart.kt`; preview `HiddenCardPreview` | phone-3 |
| New Card, Edit Card | disabled (Save) | capture `card-editor-new-keyboard` | phone-3 |
| New Card, Edit Card | keyboard up | capture `card-editor-new-keyboard` | phone-3 |
| New Card, Edit Card | locked | preview `HiddenCardEditorPreview`, capture `card-editor-protection` | phone-3 |
| Prayers | loading | code only: `ListScaffold.kt`, `prayers/PrayersScreen.kt`; preview `LoadingListPreview` | phone-7 |
| Prayers | empty | capture `prayers-empty`, `prayers-no-active` | phone-7 |
| Prayers | empty search | capture `prayers-no-results` | phone-7 |
| Prayers | empty filter | capture `prayers-no-match` | phone-7 |
| Prayers | error | capture `error-prayers` | phone-7 |
| Prayers | locked | code only: `prayers/PrayersViewModel.kt`, `android/prayerkit/src/main/kotlin/com/multithreadedllc/prayercards/prayerkit/prayers/PrayerStore.kt`; tree `protected-prayers`: prayers of locked cards are left out | pass |
| Prayers | pressed | capture `pressed-prayers` | phone-7 |
| Prayers | focused | capture `focus-prayers` (ring on the Pray button and on a menu row) | phone-1, phone-7 |
| Prayers | disabled (Pray) | capture `prayers-answered` | phone-7 |
| Prayers | snackbar | capture `snackbar-prayers` | phone-7 |
| Prayers | keyboard up | capture `prayers-search` | phone-7 |
| Prayer | loading | code only: `prayers/PrayerDetailScreen.kt`; preview `LoadingPrayerPreview` | pass |
| Prayer | error | code only: `prayers/PrayerDetailScreen.kt`; preview `MissingPrayerPreview` | pass |
| Prayer | snackbar | capture `prayer-answered-snackbar` | phone-3 |
| New Prayer, Edit Prayer | disabled (Save) | capture `prayer-editor-new-empty` | pass |
| New Prayer, Edit Prayer | keyboard up | capture `prayer-editor-keyboard` | pass |
| New Prayer, Edit Prayer | dialogs | capture `reminder-past-dialog`, `discard-dialog` | pass |
| New Prayer, Edit Prayer | notifications refused | capture `prayer-editor-refused` | phone-3 |
| Time picker | keyboard up | capture `time-picker-keyboard` | phone-4 |
| Tag picker | empty search | capture `tag-picker-create` | pass |
| Tags | loading | code only: `tags/TagsScreen.kt`; preview `LoadingTagsPreview` | pass |
| Tags | empty | capture `tags-empty` | pass |
| Tags | error | capture `error-tags` | pass |
| Tags | pressed | capture `pressed-tags` | pass |
| Tags | focused | capture `focus-tags` | pass |
| Tags | snackbar | capture `snackbar-tags` | pass |
| Tags | locked | code only: `tags/TagsViewModel.kt`, `android/prayerkit/src/main/kotlin/com/multithreadedllc/prayercards/prayerkit/tags/TagStore.kt`; tree `protected-tags`: counts leave locked cards out | pass |
| Tag | loading | code only: `tags/TagPrayersScreen.kt`; preview `LoadingTagPrayersPreview` | phone-7 |
| Tag | empty | capture `tag-empty` | phone-5, phone-7 |
| Tag | empty search | capture `tag-no-results` | phone-7 |
| Tag | error | code only: `tags/TagPrayersScreen.kt`; preview `FailedTagPrayersPreview` | phone-7 |
| Tag | locked | code only: `tags/TagPrayersViewModel.kt`, `android/prayerkit/src/main/kotlin/com/multithreadedllc/prayercards/prayerkit/prayers/PrayerStore.kt`; tree `protected-tag`: prayers of locked cards are left out | pass |
| Tag | snackbar | capture `snackbar-tag` | phone-7 |
| Tag | keyboard up | capture `tag-no-results` | phone-7 |
| Recently Notified | empty | code only: `tags/TagPrayersScreen.kt` | phone-7 |
| New Tag, Edit Tag | disabled (Save) | capture `tag-editor-new` | pass |
| New Tag, Edit Tag | keyboard up | capture `keyboard-tag-editor` | pass |
| Custom color dialog | keyboard up, light | capture `keyboard-custom-color`, `keyboard-custom-color-typed`: Hex, Cancel and OK stay in view above the keyboard | pass |
| Custom color dialog | keyboard up, light, 200% text | capture `keyboard-custom-color`: Cancel and OK are behind the keyboard | tab-4 |
| Prayer Time | disabled (Previous) | capture `prayer-time-first` | phone-3 |
| Prayer Time | snackbar | capture `prayer-time-answered` | phone-3 |
| Prayer Time | error | code only: `prayertime/PrayerSessionView.kt`; preview `RecordingFailurePreview` | pass |
| Prayer Time | locked | code only: `prayertime/PrayerTimeLauncher.kt`; tree `protected-choose-cards`, `protected-scope`: locked cards cannot be chosen | pass |
| Collections in Settings | loading | code only: `collections/CollectionsView.kt`; preview `LoadingCollectionsPreview` | pass |
| Collections in Settings | empty | capture `settings-collections-empty` | pass |
| Collections in Settings | error | capture `error-settings-collections` | pass |
| Collections in Settings | locked | code only: `collections/CollectionsView.kt`, `collections/CollectionsViewModel.kt`; tree `protected-settings-collections` | pass |
| App Settings | notifications refused | capture `app-settings-refused` | pass |
| Backup & Restore | loading | code only: `backup/BackupRestoreView.kt`, `backup/RestoreSection.kt`; preview `BackupRestoreCheckingPreview` | phone-3 |
| Backup & Restore | error | capture `restore-failed`, preview `InvalidBackupPreview`, `GeneralFailurePreview` | pass |
| Backup & Restore | dialogs | capture `restore-confirm-dialog`, `restore-complete`, preview `EverythingPreview`, `ProtectedCardsLeftOutPreview`, `ProtectedCardsNotAddedPreview` | pass |
| Protect Backup | disabled, hidden | code only: `backup/PassphraseSheet.kt`; preview `ProtectBackupHiddenPreview` | pass |
| Protect Backup | error | code only: `backup/PassphraseSheet.kt`; preview `ProtectBackupRefusedPreview` | pass |
| Protect Backup | keyboard up | code only: `backup/PassphraseSheet.kt`, `EditorScaffold.kt`, `AdaptiveDialog.kt`; tree `protected-passphrase-keyboard` | pass |
| Enter Passphrase | loading | code only: `backup/PassphraseSheet.kt`; preview `EnterPassphraseCheckingPreview` | pass |
| Enter Passphrase | error | code only: `backup/PassphraseSheet.kt`; preview `EnterPassphraseRefusedPreview` | pass |
| Set PIN | disabled (Save) | capture `set-pin` | pass |
| Set PIN | keyboard up | capture `set-pin-keyboard-up`: both fields stay in view above the number pad. `set-pin-keyboard` shows the page before a field is tapped | pass |
| Set PIN | error | capture `set-pin-mismatch`, preview `SetPinMismatchedPreview` | pass |
| Enter PIN | keyboard up | capture `enter-pin-keyboard` | pass |
| Enter PIN | error | capture `enter-pin-wrong`, preview `EnterPinWrongPreview`, `EnterPinLockedPreview` | pass |
| Confirm Import | error | capture `import-error` | pass |
| Confirm Import | locked | code only: `import/ConfirmImportView.kt`, `prayers/QuickAddView.kt`, `cards/CardPickerView.kt`; preview `CardPickerPreview` (the same card picker) | phone-2 |
| Confirm Import | keyboard up | capture `keyboard-confirm-import`, `keyboard-confirm-import-details`: the field being typed in stays in view | pass |

## Tablet (`pp_tablet_api36`)

### Tablet: screens

| # | Screen | Mode | Compared with | How it was checked | Result |
| --- | --- | --- | --- | --- | --- |
| 1 | Opening (launch state) | light | brief Shell, AppShell.swift | code only: `AppShell.kt`; preview `OpeningPreview` | pass |
| 1 | Opening (launch state) | dark | brief Shell, AppShell.swift | code only: `AppShell.kt`; preview `OpeningPreview` | pass |
| 1 | Opening (launch state) | light, 200% text | brief Shell, AppShell.swift | code only: `AppShell.kt`; preview `OpeningPreview` | pass |
| 2 | Can't Open Your Prayers (launch state) | light | brief Shell, AppShell.swift | preview `FailedPreview`, tree `launch-failed` | pass |
| 2 | Can't Open Your Prayers (launch state) | dark | brief Shell, AppShell.swift | preview `FailedPreview`, tree `launch-failed` | pass |
| 2 | Can't Open Your Prayers (launch state) | light, 200% text | brief Shell, AppShell.swift | preview `FailedPreview`, tree `launch-failed` | pass |
| 3 | Restoring (launch state) | light | brief Shell, AppShell.swift | code only: `AppShell.kt`; preview `RestoringPreview` | pass |
| 3 | Restoring (launch state) | dark | brief Shell, AppShell.swift | code only: `AppShell.kt`; preview `RestoringPreview` | pass |
| 3 | Restoring (launch state) | light, 200% text | brief Shell, AppShell.swift | code only: `AppShell.kt`; preview `RestoringPreview` | pass |
| 4 | Welcome | light | phone-welcome-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `welcome` | phone-3 |
| 4 | Welcome | dark | phone-welcome-dark + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `welcome` | phone-3 |
| 4 | Welcome | light, 200% text | phone-welcome-largest-text + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `welcome` | phone-3 |
| 5 | Tip: Create Your First Prayer Card | light | Pattern to mirror, no file: Onboarding | capture `tip-add-card` | tab-3 |
| 5 | Tip: Create Your First Prayer Card | dark | Pattern to mirror, no file: Onboarding | capture `tip-add-card` | tab-3 |
| 5 | Tip: Create Your First Prayer Card | light, 200% text | Pattern to mirror, no file: Onboarding | capture `tip-add-card` | tab-3 |
| 6 | Tip: Collections | light | Pattern to mirror, no file: Cards | capture `tip-after-card` | pass |
| 6 | Tip: Collections | dark | Pattern to mirror, no file: Cards | capture `tip-after-card` | pass |
| 6 | Tip: Collections | light, 200% text | Pattern to mirror, no file: Cards | capture `tip-after-card` | pass |
| 7 | Tip: Add a Prayer | light | Pattern to mirror, no file: Onboarding | capture `tip-new-prayer` | pass |
| 7 | Tip: Add a Prayer | dark | Pattern to mirror, no file: Onboarding | capture `tip-new-prayer` | pass |
| 7 | Tip: Add a Prayer | light, 200% text | Pattern to mirror, no file: Onboarding | capture `tip-new-prayer` | pass |
| 8 | Tip: Prayer Time | light | Pattern to mirror, no file: Onboarding | capture `tip-prayer-time` | phone-8 |
| 8 | Tip: Prayer Time | dark | Pattern to mirror, no file: Onboarding | capture `tip-prayer-time` | phone-8 |
| 8 | Tip: Prayer Time | light, 200% text | Pattern to mirror, no file: Onboarding | capture `tip-prayer-time` | pass |
| 9 | Clipboard question | light | Pattern to mirror, no file: Sharing | capture `clipboard-prompt` | pass |
| 9 | Clipboard question | dark | Pattern to mirror, no file: Sharing | capture `clipboard-prompt` | pass |
| 9 | Clipboard question | light, 200% text | Pattern to mirror, no file: Sharing | capture `clipboard-prompt` | pass |
| 10 | No Shared Prayer Found | light | Pattern to mirror, no file: Sharing | capture `clipboard-nothing-found` | pass |
| 10 | No Shared Prayer Found | dark | Pattern to mirror, no file: Sharing | capture `clipboard-nothing-found` | pass |
| 10 | No Shared Prayer Found | light, 200% text | Pattern to mirror, no file: Sharing | capture `clipboard-nothing-found` | pass |
| 11 | Recently notified question | light | Pattern to mirror, no file: Notifications | capture `notified-prayers-dialog` | pass |
| 11 | Recently notified question | dark | Pattern to mirror, no file: Notifications | capture `notified-prayers-dialog` | pass |
| 11 | Recently notified question | light, 200% text | Pattern to mirror, no file: Notifications | capture `notified-prayers-dialog` | pass |
| 12 | Home | light | tablet-home-light + phone-home-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `home` | phone-3 |
| 12 | Home | dark | tablet-home-light + phone-home-dark + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `home` | phone-3 |
| 12 | Home | light, 200% text | tablet-home-light + phone-home-largest-text + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `home` | phone-3 |
| 13 | What to pray sheet | light | phone-scope-sheet-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `scope-sheet` | pass |
| 13 | What to pray sheet | dark | phone-scope-sheet-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `scope-sheet` | pass |
| 13 | What to pray sheet | light, 200% text | phone-scope-sheet-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `scope-sheet` | pass |
| 14 | Couldn't Start Prayer Time | light | Pattern to mirror, no file: PrayerTime | capture `home-empty-pray` | pass |
| 14 | Couldn't Start Prayer Time | dark | Pattern to mirror, no file: PrayerTime | capture `home-empty-pray` | pass |
| 14 | Couldn't Start Prayer Time | light, 200% text | Pattern to mirror, no file: PrayerTime | capture `home-empty-pray` | pass |
| 15 | Choose Cards | light | phone-choose-cards-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `choose-cards` | pass |
| 15 | Choose Cards | dark | phone-choose-cards-dark + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `choose-cards` | pass |
| 15 | Choose Cards | light, 200% text | phone-choose-cards-largest-text + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `choose-cards` | pass |
| 16 | By Tags | light | Pattern to mirror, no file: ChooseTagsSheet | capture `by-tags` | pass |
| 16 | By Tags | dark | Pattern to mirror, no file: ChooseTagsSheet | capture `by-tags` | pass |
| 16 | By Tags | light, 200% text | Pattern to mirror, no file: ChooseTagsSheet | capture `by-tags` | pass |
| 17 | By Collection | light | Pattern to mirror, no file: ChooseCollectionSheet | capture `by-collection` | pass |
| 17 | By Collection | dark | Pattern to mirror, no file: ChooseCollectionSheet | capture `by-collection` | pass |
| 17 | By Collection | light, 200% text | Pattern to mirror, no file: ChooseCollectionSheet | capture `by-collection` | pass |
| 18 | Quick Add | light | tablet-quick-add-light + phone-quick-add-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `quick-add` | phone-3 |
| 18 | Quick Add | dark | tablet-quick-add-light + phone-quick-add-dark + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `quick-add` | phone-3 |
| 18 | Quick Add | light, 200% text | tablet-quick-add-light + phone-quick-add-largest-text + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `quick-add` | phone-3 |
| 19 | Quick Add, New Card | light | tablet-quick-add-light + phone-quick-add-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `quick-add-new-card` | phone-1, phone-3 |
| 19 | Quick Add, New Card | dark | tablet-quick-add-light + phone-quick-add-dark + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `quick-add-new-card` | phone-1, phone-3 |
| 19 | Quick Add, New Card | light, 200% text | tablet-quick-add-light + phone-quick-add-largest-text + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `quick-add-new-card` | phone-1, phone-3 |
| 20 | Discard changes | light | Pattern to mirror, no file: editors | capture `discard-dialog` | pass |
| 20 | Discard changes | dark | Pattern to mirror, no file: editors | capture `discard-dialog` | pass |
| 20 | Discard changes | light, 200% text | Pattern to mirror, no file: editors | capture `discard-dialog` | pass |
| 21 | Select Card | light | Pattern to mirror, no file: CardPickerView | capture `card-picker` | phone-2, tab-2 |
| 21 | Select Card | dark | Pattern to mirror, no file: CardPickerView | capture `card-picker` | phone-2, tab-2 |
| 21 | Select Card | light, 200% text | Pattern to mirror, no file: CardPickerView | capture `card-picker` | phone-2, tab-2 |
| 22 | It's Been a While | light | Pattern to mirror, no file: Home | capture `home-been-a-while` | phone-3 |
| 22 | It's Been a While | dark | Pattern to mirror, no file: Home | capture `home-been-a-while` | phone-3 |
| 22 | It's Been a While | light, 200% text | Pattern to mirror, no file: Home | capture `home-been-a-while` | phone-3 |
| 23 | Unanswered | light | Pattern to mirror, no file: Home | capture `home-unanswered` | pass |
| 23 | Unanswered | dark | Pattern to mirror, no file: Home | capture `home-unanswered` | pass |
| 23 | Unanswered | light, 200% text | Pattern to mirror, no file: Home | capture `home-unanswered` | pass |
| 24 | Active Cards | light | Pattern to mirror, no file: Home | capture `home-active-cards` | pass |
| 24 | Active Cards | dark | Pattern to mirror, no file: Home | capture `home-active-cards` | pass |
| 24 | Active Cards | light, 200% text | Pattern to mirror, no file: Home | capture `home-active-cards` | pass |
| 25 | Answered on This Day | light | Pattern to mirror, no file: Home | capture `home-answered-on-this-day` | pass |
| 25 | Answered on This Day | dark | Pattern to mirror, no file: Home | capture `home-answered-on-this-day` | pass |
| 25 | Answered on This Day | light, 200% text | Pattern to mirror, no file: Home | capture `home-answered-on-this-day` | pass |
| 26 | Collections | light | tablet-collections-collection-light + phone-collections-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `collections` | tab-3 |
| 26 | Collections | dark | tablet-collections-collection-light + phone-collections-dark + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `collections` | tab-3 |
| 26 | Collections | light, 200% text | tablet-collections-collection-light + phone-collections-largest-text + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `collections` | tab-3 |
| 27 | Collections add menu | light | phone-collections-light + Pattern to mirror, no file: Cards + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `collections-add-menu` | tab-3 |
| 27 | Collections add menu | dark | phone-collections-dark + Pattern to mirror, no file: Cards + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `collections-add-menu` | tab-3 |
| 27 | Collections add menu | light, 200% text | phone-collections-largest-text + Pattern to mirror, no file: Cards + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `collections-add-menu` | tab-3 |
| 28 | Collections search results | light | Pattern to mirror, no file: Cards | capture `collections-search` | phone-2 |
| 28 | Collections search results | dark | Pattern to mirror, no file: Cards | capture `collections-search` | phone-2 |
| 28 | Collections search results | light, 200% text | Pattern to mirror, no file: Cards | capture `collections-search` | phone-2 |
| 29 | Filter sheet | light | Pattern to mirror, no file: Tags | capture `tag-filter-sheet` | pass |
| 29 | Filter sheet | dark | Pattern to mirror, no file: Tags | capture `tag-filter-sheet` | pass |
| 29 | Filter sheet | light, 200% text | Pattern to mirror, no file: Tags | capture `tag-filter-sheet` | pass |
| 30 | Collection | light | tablet-collections-collection-light + phone-collection-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `collection` | pass |
| 30 | Collection | dark | tablet-collections-collection-light + phone-collection-dark + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `collection` | pass |
| 30 | Collection | light, 200% text | tablet-collections-collection-light + phone-collection-largest-text + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `collection` | pass |
| 31 | Collection menu | light | Pattern to mirror, no file: Cards | capture `collection-menu` | pass |
| 31 | Collection menu | dark | Pattern to mirror, no file: Cards | capture `collection-menu` | pass |
| 31 | Collection menu | light, 200% text | Pattern to mirror, no file: Cards | capture `collection-menu` | pass |
| 32 | Select Cards | light | phone-collection-select-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `collection-select` | pass |
| 32 | Select Cards | dark | phone-collection-select-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `collection-select` | pass |
| 32 | Select Cards | light, 200% text | phone-collection-select-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `collection-select` | pass |
| 33 | Select Cards menu | light | Pattern to mirror, no file: Cards | capture `collection-select-menu` | pass |
| 33 | Select Cards menu | dark | Pattern to mirror, no file: Cards | capture `collection-select-menu` | pass |
| 33 | Select Cards menu | light, 200% text | Pattern to mirror, no file: Cards | capture `collection-select-menu` | pass |
| 34 | Merge Cards | light | Pattern to mirror, no file: Cards (iOS 2.0.1 issue #759) | capture `merge-cards` | pass |
| 34 | Merge Cards | dark | Pattern to mirror, no file: Cards (iOS 2.0.1 issue #759) | capture `merge-cards` | pass |
| 34 | Merge Cards | light, 200% text | Pattern to mirror, no file: Cards (iOS 2.0.1 issue #759) | capture `merge-cards` | phone-12 |
| 35 | Move To sheet | light | Pattern to mirror, no file: Cards | capture `move-to-sheet` | pass |
| 35 | Move To sheet | dark | Pattern to mirror, no file: Cards | capture `move-to-sheet` | pass |
| 35 | Move To sheet | light, 200% text | Pattern to mirror, no file: Cards | capture `move-to-sheet` | pass |
| 36 | Delete cards dialog | light | Pattern to mirror, no file: Cards | capture `delete-cards-dialog` | pass |
| 36 | Delete cards dialog | dark | Pattern to mirror, no file: Cards | capture `delete-cards-dialog` | pass |
| 36 | Delete cards dialog | light, 200% text | Pattern to mirror, no file: Cards | capture `delete-cards-dialog` | pass |
| 37 | Delete collection dialog | light | Pattern to mirror, no file: Cards | capture `delete-collection-dialog` | pass |
| 37 | Delete collection dialog | dark | Pattern to mirror, no file: Cards | capture `delete-collection-dialog` | pass |
| 37 | Delete collection dialog | light, 200% text | Pattern to mirror, no file: Cards | capture `delete-collection-dialog` | pass |
| 38 | Archived Cards | light | phone-collection-light + Pattern to mirror, no file: Cards + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `archived-cards` | pass |
| 38 | Archived Cards | dark | phone-collection-dark + Pattern to mirror, no file: Cards + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `archived-cards` | pass |
| 38 | Archived Cards | light, 200% text | phone-collection-largest-text + Pattern to mirror, no file: Cards + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `archived-cards` | pass |
| 39 | Archived card and its menu | light | phone-card-light + Pattern to mirror, no file: Cards + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `archived-card`, `archived-card-menu` | phone-3 |
| 39 | Archived card and its menu | dark | phone-card-dark + Pattern to mirror, no file: Cards + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `archived-card`, `archived-card-menu` | phone-3 |
| 39 | Archived card and its menu | light, 200% text | phone-card-largest-text + Pattern to mirror, no file: Cards + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `archived-card`, `archived-card-menu` | phone-3 |
| 40 | New Collection, Edit Collection | light | Pattern to mirror, no file: Collections | capture `collection-editor`, `collection-editor-new` | phone-6 |
| 40 | New Collection, Edit Collection | dark | Pattern to mirror, no file: Collections | capture `collection-editor`, `collection-editor-new` | phone-6 |
| 40 | New Collection, Edit Collection | light, 200% text | Pattern to mirror, no file: Collections | capture `collection-editor`, `collection-editor-new` | phone-6 |
| 41 | Duplicate Collection Name | light | Pattern to mirror, no file: Collections | capture `collection-duplicate-dialog` | pass |
| 41 | Duplicate Collection Name | dark | Pattern to mirror, no file: Collections | capture `collection-duplicate-dialog` | pass |
| 41 | Duplicate Collection Name | light, 200% text | Pattern to mirror, no file: Collections | capture `collection-duplicate-dialog` | pass |
| 42 | Card | light | tablet-collection-card-light + phone-card-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `card` | phone-3 |
| 42 | Card | dark | tablet-collection-card-dark + phone-card-dark + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `card` | phone-3 |
| 42 | Card | light, 200% text | tablet-collection-card-light + phone-card-largest-text + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `card` | phone-3 |
| 43 | Card with answered prayers open | light | phone-card-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `card-answered` | phone-3 |
| 43 | Card with answered prayers open | dark | phone-card-dark + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `card-answered` | phone-3 |
| 43 | Card with answered prayers open | light, 200% text | phone-card-largest-text + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `card-answered` | phone-3 |
| 44 | Card menu | light | Pattern to mirror, no file: Cards | capture `card-menu` | pass |
| 44 | Card menu | dark | Pattern to mirror, no file: Cards | capture `card-menu` | pass |
| 44 | Card menu | light, 200% text | Pattern to mirror, no file: Cards | capture `card-menu` | pass |
| 45 | Delete card dialog | light | Pattern to mirror, no file: Cards | capture `delete-card-dialog` | pass |
| 45 | Delete card dialog | dark | Pattern to mirror, no file: Cards | capture `delete-card-dialog` | pass |
| 45 | Delete card dialog | light, 200% text | Pattern to mirror, no file: Cards | capture `delete-card-dialog` | pass |
| 46 | New Card, Edit Card | light | Pattern to mirror, no file: Cards | capture `card-editor-new`, `card-editor` | phone-1, phone-3 |
| 46 | New Card, Edit Card | dark | Pattern to mirror, no file: Cards | capture `card-editor-new`, `card-editor` | phone-1, phone-3 |
| 46 | New Card, Edit Card | light, 200% text | Pattern to mirror, no file: Cards | capture `card-editor-new`, `card-editor` | phone-1, phone-3 |
| 47 | Prayers | light | tablet-prayers-prayer-light + phone-prayers-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayers` | phone-7 |
| 47 | Prayers | dark | tablet-prayers-prayer-light + phone-prayers-dark + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayers` | phone-7 |
| 47 | Prayers | light, 200% text | tablet-prayers-prayer-light + phone-prayers-largest-text + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayers` | phone-1, phone-7 |
| 48 | Prayer row menu | light | spec Gap resolutions 6 | capture `prayer-row-menu` | phone-1 |
| 48 | Prayer row menu | dark | spec Gap resolutions 6 | capture `prayer-row-menu` | phone-1 |
| 48 | Prayer row menu | light, 200% text | spec Gap resolutions 6 | capture `prayer-row-menu` | phone-1 |
| 49 | Prayer row swipes | light | spec Gap resolutions 6 | capture `prayer-swipe-answer`, `prayer-swipe-delete` | pass |
| 49 | Prayer row swipes | dark | spec Gap resolutions 6 | capture `prayer-swipe-answer`, `prayer-swipe-delete` | pass |
| 49 | Prayer row swipes | light, 200% text | spec Gap resolutions 6 | capture `prayer-swipe-answer`, `prayer-swipe-delete` | pass |
| 50 | Delete prayer dialog | light | Pattern to mirror, no file: Prayers | capture `delete-prayer-dialog` | pass |
| 50 | Delete prayer dialog | dark | Pattern to mirror, no file: Prayers | capture `delete-prayer-dialog` | pass |
| 50 | Delete prayer dialog | light, 200% text | Pattern to mirror, no file: Prayers | capture `delete-prayer-dialog` | pass |
| 51 | Prayer | light | tablet-prayers-prayer-light + phone-prayer-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer` | phone-3 |
| 51 | Prayer | dark | tablet-prayers-prayer-light + phone-prayer-dark + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer` | phone-3 |
| 51 | Prayer | light, 200% text | tablet-prayers-prayer-light + phone-prayer-largest-text + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer` | phone-3, phone-13 |
| 52 | New Prayer, Edit Prayer | light | phone-new-prayer-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-editor-reminder`, `prayer-editor` | phone-3 |
| 52 | New Prayer, Edit Prayer | dark | phone-new-prayer-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-editor-reminder`, `prayer-editor` | phone-3 |
| 52 | New Prayer, Edit Prayer | light, 200% text | phone-new-prayer-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-editor-reminder`, `prayer-editor` | phone-3, phone-12 |
| 53 | Repeat menu | light | Pattern to mirror, no file: Prayers | capture `prayer-editor-repeat-menu` | pass |
| 53 | Repeat menu | dark | Pattern to mirror, no file: Prayers | capture `prayer-editor-repeat-menu` | pass |
| 53 | Repeat menu | light, 200% text | Pattern to mirror, no file: Prayers | capture `prayer-editor-repeat-menu` | phone-12 |
| 54 | Time picker | light | spec Type and measures, Color roles | capture `time-picker`, `default-time-picker` | phone-4, tab-1 |
| 54 | Time picker | dark | spec Type and measures, Color roles | capture `time-picker`, `default-time-picker` | phone-4, tab-1 |
| 54 | Time picker | light, 200% text | spec Type and measures, Color roles | capture `time-picker`, `default-time-picker` | phone-4, tab-1 |
| 55 | Date picker | light | spec Type and measures, Color roles | capture `date-picker` | pass |
| 55 | Date picker | dark | spec Type and measures, Color roles | capture `date-picker` | pass |
| 55 | Date picker | light, 200% text | spec Type and measures, Color roles | capture `date-picker` | pass |
| 56 | Day of Month | light | Pattern to mirror, no file: Prayers | capture `day-of-month-picker` | pass |
| 56 | Day of Month | dark | Pattern to mirror, no file: Prayers | capture `day-of-month-picker` | pass |
| 56 | Day of Month | light, 200% text | Pattern to mirror, no file: Prayers | capture `day-of-month-picker` | pass |
| 57 | Tag picker | light | Pattern to mirror, no file: Tags | capture `tag-picker` | tab-2 |
| 57 | Tag picker | dark | Pattern to mirror, no file: Tags | capture `tag-picker` | tab-2 |
| 57 | Tag picker | light, 200% text | Pattern to mirror, no file: Tags | capture `tag-picker` | tab-2 |
| 58 | Tags | light | tablet-tags-tag-light + phone-tags-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `tags` | pass |
| 58 | Tags | dark | tablet-tags-tag-light + phone-tags-dark + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `tags` | pass |
| 58 | Tags | light, 200% text | tablet-tags-tag-light + phone-tags-largest-text + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `tags` | pass |
| 59 | Tag row menu | light | spec Gap resolutions 6 | capture `tag-row-menu` | pass |
| 59 | Tag row menu | dark | spec Gap resolutions 6 | capture `tag-row-menu` | pass |
| 59 | Tag row menu | light, 200% text | spec Gap resolutions 6 | capture `tag-row-menu` | pass |
| 60 | Delete tag dialog | light | Pattern to mirror, no file: Tags | capture `delete-tag-dialog` | pass |
| 60 | Delete tag dialog | dark | Pattern to mirror, no file: Tags | capture `delete-tag-dialog` | pass |
| 60 | Delete tag dialog | light, 200% text | Pattern to mirror, no file: Tags | capture `delete-tag-dialog` | pass |
| 61 | Tag | light | tablet-tags-tag-light + phone-tag-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `tag` | phone-7 |
| 61 | Tag | dark | tablet-tags-tag-light + phone-tag-dark + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `tag` | phone-7 |
| 61 | Tag | light, 200% text | tablet-tags-tag-light + phone-tag-largest-text + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `tag` | phone-1, phone-7 |
| 62 | Recently Notified | light | phone-tag-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `tag-recently-notified` | phone-7 |
| 62 | Recently Notified | dark | phone-tag-dark + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `tag-recently-notified` | phone-7 |
| 62 | Recently Notified | light, 200% text | phone-tag-largest-text + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `tag-recently-notified` | phone-7 |
| 63 | New Tag, Edit Tag | light | Pattern to mirror, no file: Tags | capture `tag-editor`, `tag-editor-new` | phone-6 |
| 63 | New Tag, Edit Tag | dark | Pattern to mirror, no file: Tags | capture `tag-editor`, `tag-editor-new` | phone-6 |
| 63 | New Tag, Edit Tag | light, 200% text | Pattern to mirror, no file: Tags | capture `tag-editor`, `tag-editor-new` | phone-6, phone-12 |
| 64 | Duplicate Tag Name | light | Pattern to mirror, no file: Tags | capture `tag-duplicate-dialog` | pass |
| 64 | Duplicate Tag Name | dark | Pattern to mirror, no file: Tags | capture `tag-duplicate-dialog` | pass |
| 64 | Duplicate Tag Name | light, 200% text | Pattern to mirror, no file: Tags | capture `tag-duplicate-dialog` | phone-12 |
| 65 | Custom color dialog | light | Pattern to mirror, no file: Tags (color dialog) | capture `custom-color-dialog` | pass |
| 65 | Custom color dialog | dark | Pattern to mirror, no file: Tags (color dialog) | capture `custom-color-dialog` | pass |
| 65 | Custom color dialog | light, 200% text | Pattern to mirror, no file: Tags (color dialog) | capture `custom-color-dialog` | phone-12 |
| 66 | Delete color sheet | light | Pattern to mirror, no file: Tags | capture `delete-color-dialog` | pass |
| 66 | Delete color sheet | dark | Pattern to mirror, no file: Tags | capture `delete-color-dialog` | pass |
| 66 | Delete color sheet | light, 200% text | Pattern to mirror, no file: Tags | capture `delete-color-dialog` | pass |
| 67 | Prayer Time | light | tablet-prayer-time-light + phone-prayer-time-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-time-first` | phone-3 |
| 67 | Prayer Time | dark | tablet-prayer-time-dark + phone-prayer-time-dark + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-time-first` | phone-3 |
| 67 | Prayer Time | light, 200% text | tablet-prayer-time-light + phone-prayer-time-largest-text + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-time-first` | phone-3 |
| 68 | Prayer Time, answered and auto advance | light | phone-prayer-time-answered-auto-light + tablet-prayer-time-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-time-auto-on` | phone-3 |
| 68 | Prayer Time, answered and auto advance | dark | phone-prayer-time-answered-auto-dark + tablet-prayer-time-dark + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-time-auto-on` | phone-3 |
| 68 | Prayer Time, answered and auto advance | light, 200% text | phone-prayer-time-answered-auto-largest-text + tablet-prayer-time-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-time-auto-on` | phone-3 |
| 69 | Prayer Time, continued card | light | phone-prayer-time-continued-light + tablet-prayer-time-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-time-continued` | phone-3 |
| 69 | Prayer Time, continued card | dark | phone-prayer-time-continued-dark + tablet-prayer-time-dark + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-time-continued` | phone-3 |
| 69 | Prayer Time, continued card | light, 200% text | phone-prayer-time-continued-largest-text + tablet-prayer-time-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-time-continued` | phone-3 |
| 70 | Prayer Time menus | light | Pattern to mirror, no file: PrayerTime (More options: iOS 2.0.1 issue #756) | capture `prayer-time-auto-menu`, `prayer-time-prayer-menu` | phone-1 |
| 70 | Prayer Time menus | dark | Pattern to mirror, no file: PrayerTime (More options: iOS 2.0.1 issue #756) | capture `prayer-time-auto-menu`, `prayer-time-prayer-menu` | phone-1 |
| 70 | Prayer Time menus | light, 200% text | Pattern to mirror, no file: PrayerTime (More options: iOS 2.0.1 issue #756) | capture `prayer-time-auto-menu`, `prayer-time-prayer-menu` | phone-1 |
| 71 | Prayer Time, Cards sheet | light | Pattern to mirror, no file: SessionCardsSheet (iOS 2.0.1 issue #755) | capture `prayer-time-cards-sheet` | phone-2 |
| 71 | Prayer Time, Cards sheet | dark | Pattern to mirror, no file: SessionCardsSheet (iOS 2.0.1 issue #755) | capture `prayer-time-cards-sheet` | phone-2 |
| 71 | Prayer Time, Cards sheet | light, 200% text | Pattern to mirror, no file: SessionCardsSheet (iOS 2.0.1 issue #755) | capture `prayer-time-cards-sheet` | phone-2 |
| 72 | Prayer Time, finished | light | phone-prayer-time-finished-light + tablet-prayer-time-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-time-finished` | phone-3 |
| 72 | Prayer Time, finished | dark | phone-prayer-time-finished-dark + tablet-prayer-time-dark + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-time-finished` | phone-3 |
| 72 | Prayer Time, finished | light, 200% text | phone-prayer-time-finished-largest-text + tablet-prayer-time-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-time-finished` | phone-3 |
| 73 | Couldn't Record Prayer | light | Pattern to mirror, no file: PrayerTime | code only: `prayertime/PrayerSessionView.kt`; preview `RecordingFailurePreview` | pass |
| 73 | Couldn't Record Prayer | dark | Pattern to mirror, no file: PrayerTime | code only: `prayertime/PrayerSessionView.kt`; preview `RecordingFailurePreview` | pass |
| 73 | Couldn't Record Prayer | light, 200% text | Pattern to mirror, no file: PrayerTime | code only: `prayertime/PrayerSessionView.kt`; preview `RecordingFailurePreview` | pass |
| 74 | Settings | light | phone-settings-light + spec Gap resolutions 9 | capture `settings` | pass |
| 74 | Settings | dark | phone-settings-light + spec Gap resolutions 9 + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `settings` | pass |
| 74 | Settings | light, 200% text | phone-settings-light + spec Gap resolutions 9 + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `settings` | pass |
| 75 | App Settings | light | foldable-settings-app-settings-light + Pattern to mirror, no file: Settings | capture `app-settings`, `app-settings-refused` | pass |
| 75 | App Settings | dark | foldable-settings-app-settings-light + Pattern to mirror, no file: Settings + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `app-settings`, `app-settings-refused` | pass |
| 75 | App Settings | light, 200% text | foldable-settings-app-settings-light + Pattern to mirror, no file: Settings + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `app-settings`, `app-settings-refused` | phone-12 |
| 76 | Collections in Settings | light | Pattern to mirror, no file: Collections | capture `settings-collections` | pass |
| 76 | Collections in Settings | dark | Pattern to mirror, no file: Collections | capture `settings-collections` | pass |
| 76 | Collections in Settings | light, 200% text | Pattern to mirror, no file: Collections | capture `settings-collections` | pass |
| 77 | Collection row menu in Settings | light | Pattern to mirror, no file: Collections | capture `settings-collections-menu` | pass |
| 77 | Collection row menu in Settings | dark | Pattern to mirror, no file: Collections | capture `settings-collections-menu` | pass |
| 77 | Collection row menu in Settings | light, 200% text | Pattern to mirror, no file: Collections | capture `settings-collections-menu` | pass |
| 78 | Backup & Restore | light | Pattern to mirror, no file: Backup | capture `backup` | phone-3 |
| 78 | Backup & Restore | dark | Pattern to mirror, no file: Backup | capture `backup` | phone-3 |
| 78 | Backup & Restore | light, 200% text | Pattern to mirror, no file: Backup | capture `backup` | phone-3 |
| 79 | Restore Backup? | light | Pattern to mirror, no file: Backup | capture `restore-confirm-dialog` | pass |
| 79 | Restore Backup? | dark | Pattern to mirror, no file: Backup | capture `restore-confirm-dialog` | pass |
| 79 | Restore Backup? | light, 200% text | Pattern to mirror, no file: Backup | capture `restore-confirm-dialog` | pass |
| 80 | Protected backup choice | light | Pattern to mirror, no file: Backup | preview `BackupChoicePreview`, tree `protected-backup-choice` (the window can show protected cards, so it refuses pictures) | pass |
| 80 | Protected backup choice | dark | Pattern to mirror, no file: Backup | preview `BackupChoicePreview`, tree `protected-backup-choice` (the window can show protected cards, so it refuses pictures) | pass |
| 80 | Protected backup choice | light, 200% text | Pattern to mirror, no file: Backup | preview `BackupChoicePreview`, tree `protected-backup-choice` (the window can show protected cards, so it refuses pictures) | pass |
| 81 | Protect Backup | light | phone-protect-backup-light + spec Gap resolutions 3, 8, Type and measures, Color roles | preview `ProtectBackupShownPreview`, tree `protected-passphrase` (the window can show protected cards, so it refuses pictures) | pass |
| 81 | Protect Backup | dark | phone-protect-backup-light + spec Gap resolutions 3, 8, Type and measures, Color roles | preview `ProtectBackupShownPreview`, tree `protected-passphrase` (the window can show protected cards, so it refuses pictures) | pass |
| 81 | Protect Backup | light, 200% text | phone-protect-backup-light + spec Gap resolutions 3, 8, Type and measures, Color roles | preview `ProtectBackupShownPreview`, tree `protected-passphrase` (the window can show protected cards, so it refuses pictures) | phone-12 |
| 82 | Enter Passphrase | light | phone-protect-backup-light + Pattern to mirror, no file: Backup + spec Gap resolutions 3, 8, Type and measures, Color roles | preview `EnterPassphraseRefusedPreview`, tree `enter-passphrase`, `enter-passphrase-refused` (the window can show protected cards, so it refuses pictures) | pass |
| 82 | Enter Passphrase | dark | phone-protect-backup-light + Pattern to mirror, no file: Backup + spec Gap resolutions 3, 8, Type and measures, Color roles | preview `EnterPassphraseRefusedPreview`, tree `enter-passphrase`, `enter-passphrase-refused` (the window can show protected cards, so it refuses pictures) | pass |
| 82 | Enter Passphrase | light, 200% text | phone-protect-backup-light + Pattern to mirror, no file: Backup + spec Gap resolutions 3, 8, Type and measures, Color roles | preview `EnterPassphraseRefusedPreview`, tree `enter-passphrase`, `enter-passphrase-refused` (the window can show protected cards, so it refuses pictures) | phone-12 |
| 83 | Restore Complete, Restore Failed | light | Pattern to mirror, no file: Backup | capture `restore-failed`, `restore-complete` | pass |
| 83 | Restore Complete, Restore Failed | dark | Pattern to mirror, no file: Backup | capture `restore-failed`, `restore-complete` | pass |
| 83 | Restore Complete, Restore Failed | light, 200% text | Pattern to mirror, no file: Backup | capture `restore-failed`, `restore-complete` | pass |
| 84 | Backup failed | light | Pattern to mirror, no file: Backup | code only: `backup/BackupRestoreView.kt`, `collections/CollectionDeleteFlow.kt`; preview `BackupFailedPreview` | pass |
| 84 | Backup failed | dark | Pattern to mirror, no file: Backup | code only: `backup/BackupRestoreView.kt`, `collections/CollectionDeleteFlow.kt`; preview `BackupFailedPreview` | pass |
| 84 | Backup failed | light, 200% text | Pattern to mirror, no file: Backup | code only: `backup/BackupRestoreView.kt`, `collections/CollectionDeleteFlow.kt`; preview `BackupFailedPreview` | pass |
| 85 | Help | light | Pattern to mirror, no file: Settings | capture `help` | pass |
| 85 | Help | dark | Pattern to mirror, no file: Settings | capture `help` | pass |
| 85 | Help | light, 200% text | Pattern to mirror, no file: Settings | capture `help` | pass |
| 86 | About | light | Pattern to mirror, no file: Settings | capture `about`, `about-log` | pass |
| 86 | About | dark | Pattern to mirror, no file: Settings | capture `about`, `about-log` | pass |
| 86 | About | light, 200% text | Pattern to mirror, no file: Settings | capture `about`, `about-log` | pass |
| 87 | Set PIN | light | Pattern to mirror, no file: Confidential | capture `set-pin` | pass |
| 87 | Set PIN | dark | Pattern to mirror, no file: Confidential | capture `set-pin` | pass |
| 87 | Set PIN | light, 200% text | Pattern to mirror, no file: Confidential | capture `set-pin` | phone-12 |
| 88 | Enter PIN | light | Pattern to mirror, no file: Confidential | capture `enter-pin` | pass |
| 88 | Enter PIN | dark | Pattern to mirror, no file: Confidential | capture `enter-pin` | pass |
| 88 | Enter PIN | light, 200% text | Pattern to mirror, no file: Confidential | capture `enter-pin` | pass |
| 89 | Confirm Import | light | Pattern to mirror, no file: Import | capture `confirm-import` | phone-1, phone-3 |
| 89 | Confirm Import | dark | Pattern to mirror, no file: Import | capture `confirm-import` | phone-1, phone-3 |
| 89 | Confirm Import | light, 200% text | Pattern to mirror, no file: Import | capture `confirm-import` | phone-1, phone-3 |
| 90 | Confirm Import, existing card | light | Pattern to mirror, no file: Import | capture `confirm-import-existing` | phone-3 |
| 90 | Confirm Import, existing card | dark | Pattern to mirror, no file: Import | capture `confirm-import-existing` | phone-3 |
| 90 | Confirm Import, existing card | light, 200% text | Pattern to mirror, no file: Import | capture `confirm-import-existing` | phone-1, phone-3 |
| 91 | Unable to Import | light | Pattern to mirror, no file: Sharing | capture `import-error` | pass |
| 91 | Unable to Import | dark | Pattern to mirror, no file: Sharing | capture `import-error` | pass |
| 91 | Unable to Import | light, 200% text | Pattern to mirror, no file: Sharing | capture `import-error` | pass |
| 92 | Couldn't Update Card | light | Pattern to mirror, no file: Cards | code only: `cards/CardDetailScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 92 | Couldn't Update Card | dark | Pattern to mirror, no file: Cards | code only: `cards/CardDetailScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 92 | Couldn't Update Card | light, 200% text | Pattern to mirror, no file: Cards | code only: `cards/CardDetailScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 93 | Couldn't Update Cards | light | Pattern to mirror, no file: Cards | code only: `cards/CollectionCardsView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 93 | Couldn't Update Cards | dark | Pattern to mirror, no file: Cards | code only: `cards/CollectionCardsView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 93 | Couldn't Update Cards | light, 200% text | Pattern to mirror, no file: Cards | code only: `cards/CollectionCardsView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 94 | Couldn't Merge Cards | light | Pattern to mirror, no file: Cards | code only: `cards/CollectionCardsView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 94 | Couldn't Merge Cards | dark | Pattern to mirror, no file: Cards | code only: `cards/CollectionCardsView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 94 | Couldn't Merge Cards | light, 200% text | Pattern to mirror, no file: Cards | code only: `cards/CollectionCardsView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 95 | Couldn't Update Prayer | light | Pattern to mirror, no file: Prayers | code only: `prayers/PrayersScreen.kt`, `prayers/PrayerDetailScreen.kt`, `home/HomeListScreen.kt`, `tags/TagPrayersScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 95 | Couldn't Update Prayer | dark | Pattern to mirror, no file: Prayers | code only: `prayers/PrayersScreen.kt`, `prayers/PrayerDetailScreen.kt`, `home/HomeListScreen.kt`, `tags/TagPrayersScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 95 | Couldn't Update Prayer | light, 200% text | Pattern to mirror, no file: Prayers | code only: `prayers/PrayersScreen.kt`, `prayers/PrayerDetailScreen.kt`, `home/HomeListScreen.kt`, `tags/TagPrayersScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 96 | Couldn't Save | light | Pattern to mirror, no file: editors | code only: `prayers/QuickAddView.kt`, `cards/CardEditorScreen.kt`, `collections/CollectionEditorScreen.kt`, `prayers/PrayerEditorScreen.kt`, `tags/TagEditorScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 96 | Couldn't Save | dark | Pattern to mirror, no file: editors | code only: `prayers/QuickAddView.kt`, `cards/CardEditorScreen.kt`, `collections/CollectionEditorScreen.kt`, `prayers/PrayerEditorScreen.kt`, `tags/TagEditorScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 96 | Couldn't Save | light, 200% text | Pattern to mirror, no file: editors | code only: `prayers/QuickAddView.kt`, `cards/CardEditorScreen.kt`, `collections/CollectionEditorScreen.kt`, `prayers/PrayerEditorScreen.kt`, `tags/TagEditorScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 97 | Can't Load Cards | light | Pattern to mirror, no file: QuickAdd | code only: `prayers/QuickAddView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 97 | Can't Load Cards | dark | Pattern to mirror, no file: QuickAdd | code only: `prayers/QuickAddView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 97 | Can't Load Cards | light, 200% text | Pattern to mirror, no file: QuickAdd | code only: `prayers/QuickAddView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 98 | Couldn't Delete | light | Pattern to mirror, no file: editors | code only: `collections/CollectionDeleteFlow.kt`, `tags/TagEditorScreen.kt` | pass |
| 98 | Couldn't Delete | dark | Pattern to mirror, no file: editors | code only: `collections/CollectionDeleteFlow.kt`, `tags/TagEditorScreen.kt` | pass |
| 98 | Couldn't Delete | light, 200% text | Pattern to mirror, no file: editors | code only: `collections/CollectionDeleteFlow.kt`, `tags/TagEditorScreen.kt` | pass |
| 99 | Couldn't Delete Tag | light | Pattern to mirror, no file: Tags | code only: `tags/TagsScreen.kt`, `tags/TagPrayersScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 99 | Couldn't Delete Tag | dark | Pattern to mirror, no file: Tags | code only: `tags/TagsScreen.kt`, `tags/TagPrayersScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 99 | Couldn't Delete Tag | light, 200% text | Pattern to mirror, no file: Tags | code only: `tags/TagsScreen.kt`, `tags/TagPrayersScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 100 | Couldn't Mark Answered | light | Pattern to mirror, no file: PrayerTime | code only: `prayertime/PrayerSessionView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 100 | Couldn't Mark Answered | dark | Pattern to mirror, no file: PrayerTime | code only: `prayertime/PrayerSessionView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 100 | Couldn't Mark Answered | light, 200% text | Pattern to mirror, no file: PrayerTime | code only: `prayertime/PrayerSessionView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 101 | Couldn't Share | light | Pattern to mirror, no file: Sharing | code only: `sharing/ShareSheet.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 101 | Couldn't Share | dark | Pattern to mirror, no file: Sharing | code only: `sharing/ShareSheet.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 101 | Couldn't Share | light, 200% text | Pattern to mirror, no file: Sharing | code only: `sharing/ShareSheet.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 102 | Reminder, time not in the future | light | Pattern to mirror, no file: Prayers | capture `reminder-past-dialog` | pass |
| 102 | Reminder, time not in the future | dark | Pattern to mirror, no file: Prayers | code only: `prayers/PrayerEditorScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 102 | Reminder, time not in the future | light, 200% text | Pattern to mirror, no file: Prayers | code only: `prayers/PrayerEditorScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |

### Tablet: required states, light

Two panes show on Cards, Prayers and Tags. The marked row of each is in the rows named `selected in two-pane list`.

| Screen | State | How it was checked | Result |
| --- | --- | --- | --- |
| Home | empty | capture `home-empty`, `home-no-active` | phone-3 |
| Home | error | capture `error-home` | pass |
| Home | pressed | capture `pressed-button` | phone-3 |
| Home | focused | capture `focus-home` | phone-3 |
| Home | snackbar | capture `snackbar-home` | phone-3 |
| Home | loading | code only: `home/HomeView.kt`, `prayertime/PrayerTimeSheet.kt`; preview `LoadingHomePreview` | phone-3 |
| Choose Cards | empty search | capture `choose-cards-no-results` | pass |
| Choose Cards | disabled (Start) | capture `choose-cards-none` | pass |
| Choose Cards | error | code only: `prayertime/ChooseCardsSheet.kt`, `prayertime/ScopeLoader.kt`; preview `FailedChooseCardsPreview` | pass |
| Choose Cards | loading | code only: `prayertime/ChooseCardsSheet.kt`, `prayertime/ScopeLoader.kt`; preview `LoadingChooseCardsPreview` | pass |
| By Tags | disabled (Start) | capture `by-tags-none` | pass |
| By Collection | disabled (Start) | capture `by-collection-none` | pass |
| Quick Add | keyboard up | capture `quick-add-keyboard` | phone-3 |
| Quick Add | disabled (Save) | capture `quick-add-empty` | phone-3 |
| Quick Add, New Card | keyboard up | code only: `prayers/QuickAddView.kt`, `AdaptiveDialog.kt` | phone-3 |
| Select Card | empty search | capture `card-picker-no-results` | tab-2 |
| It's Been a While | empty | capture `empty-its` | pass |
| Unanswered | empty | capture `empty-unanswered` | pass |
| Active Cards | empty | capture `empty-active` | pass |
| Collections | selected in two-pane list | capture `collections`, `collection`, `panes-contrast-collections` | tab-3 |
| Collections | empty | capture `collections-empty` | pass |
| Collections | empty search | capture `collections-no-results` | pass |
| Collections | empty filter | capture `collections-no-match` | pass |
| Collections | keyboard up | capture `collections-search` | phone-2 |
| Collections | error | capture `error-collections` | pass |
| Collections | loading | code only: `cards/CardsView.kt`, `ListScaffold.kt`; preview `LoadingCardsPreview` | pass |
| Collections | locked | tree `protected-collections`, preview `LockedCollectionsPreview`, `HiddenCardResultsPreview` | pass |
| Collections | unlocked | capture `collections-unlocked`, preview `UnlockedCollectionsPreview` | pass |
| Collections | pressed | capture `pressed-row` | pass |
| Collections | focused | capture `focus-collections` | pass |
| Collections | snackbar | capture `snackbar-collections` | pass |
| Collection | selected card in two-pane list | capture `card`, `panes-contrast-card` | pass |
| Collection | empty | capture `archived-empty` | pass |
| Collection | error | code only: `cards/CollectionCardsView.kt`; preview `FailedCollectionPreview` | pass |
| Collection | loading | code only: `cards/CollectionCardsView.kt`; preview `LoadingCollectionPreview` | pass |
| Collection | locked | tree `protected-collection`, preview `FilledCollectionPreview`, `HiddenCollectionPreview` | pass |
| Collection | snackbar | capture `snackbar-moved`, `snackbar-archived` | pass |
| Merge Cards | keyboard up | capture `keyboard-merge` | pass |
| Merge Cards | disabled (Merge) | capture `merge-empty` | pass |
| Move To sheet | locked | code only: `cards/MoveToCollectionSheet.kt`, `cards/CollectionNameLabel.kt`; preview `MoveToCollectionLockedPreview` | pass |
| New Collection, Edit Collection | keyboard up | capture `keyboard-collection-editor` | phone-6 |
| New Collection, Edit Collection | disabled (Save) | capture `collection-editor-new` | pass |
| New Collection, Edit Collection | locked | capture `collection-editor-protect`, preview `ProtectedCollectionPreview` | phone-6 |
| Card | empty, disabled (Pray, Share) | capture `card-empty` | phone-3 |
| Card | error | code only: `cards/CardDetailScreen.kt`; preview `FailedCardPreview` | pass |
| Card | loading | code only: `cards/CardDetailScreen.kt`; preview `LoadingCardPreview` | pass |
| Card | locked | code only: `cards/CardDetailScreen.kt`, `cards/CardDetailModel.kt`, `prayertime/PrayerTimeStart.kt`; preview `HiddenCardPreview` | phone-3 |
| Card | snackbar | capture `snackbar-card` | phone-3 |
| New Card, Edit Card | keyboard up, disabled (Save) | capture `card-editor-new-keyboard` | phone-3 |
| New Card, Edit Card | locked | capture `card-editor-protection`, preview `HiddenCardEditorPreview` | phone-3 |
| Prayers | selected in two-pane list | capture `panes-prayer`, `panes-contrast-prayer` | phone-7 |
| Prayers | empty | capture `prayers-empty`, `prayers-no-active` | phone-7 |
| Prayers | empty search | capture `prayers-no-results`, `panes-prayer-search-none` | phone-7 |
| Prayers | empty filter | capture `prayers-no-match` | phone-7 |
| Prayers | keyboard up | capture `prayers-search` | phone-7 |
| Prayers | error | capture `error-prayers` | phone-7 |
| Prayers | loading | code only: `ListScaffold.kt`, `prayers/PrayersScreen.kt`; preview `LoadingListPreview` | phone-7 |
| Prayers | pressed | capture `pressed-prayers` | phone-7 |
| Prayers | focused | capture `focus-prayers` | phone-1, phone-7 |
| Prayers | disabled (Pray) | capture `prayers-answered` | phone-7 |
| Prayers | snackbar | capture `snackbar-prayers` | phone-7 |
| Prayer | error | code only: `prayers/PrayerDetailScreen.kt`; preview `MissingPrayerPreview` | pass |
| Prayer | loading | code only: `prayers/PrayerDetailScreen.kt`; preview `LoadingPrayerPreview` | pass |
| Prayer | snackbar | capture `prayer-answered-snackbar` | phone-3 |
| New Prayer, Edit Prayer | keyboard up | capture `prayer-editor-keyboard` | phone-3 |
| New Prayer, Edit Prayer | disabled (Save) | capture `prayer-editor-new-empty` | phone-3 |
| New Prayer, Edit Prayer | dialogs | capture `reminder-past-dialog`, `discard-dialog` | pass |
| New Prayer, Edit Prayer | notifications refused | capture `prayer-editor-refused` | phone-3 |
| Time picker | keyboard up | capture `time-picker-keyboard` | phone-4 |
| Tag picker | empty search (Create) | capture `tag-picker-create` | tab-2 |
| Tags | selected in two-pane list | capture `tag`, `panes-contrast-tag` | pass |
| Tags | empty | capture `tags-empty` | pass |
| Tags | error | capture `error-tags` | pass |
| Tags | loading | code only: `tags/TagsScreen.kt`; preview `LoadingTagsPreview` | pass |
| Tags | snackbar | capture `snackbar-tags` | pass |
| Tag | empty | capture `tag-empty` | phone-7 |
| Tag | empty search, keyboard up | capture `tag-no-results` | phone-7 |
| Tag | error | code only: `tags/TagPrayersScreen.kt`; preview `FailedTagPrayersPreview` | phone-7 |
| Tag | loading | code only: `tags/TagPrayersScreen.kt`; preview `LoadingTagPrayersPreview` | phone-7 |
| Tag | snackbar | capture `snackbar-tag` | phone-7 |
| New Tag, Edit Tag | keyboard up | capture `keyboard-tag-editor` | phone-6 |
| New Tag, Edit Tag | disabled (Save) | capture `tag-editor-new` | pass |
| Custom color dialog | keyboard up | capture `keyboard-custom-color`, `keyboard-custom-color-scrolled` | tab-4 |
| Prayer Time | disabled (Previous) | capture `prayer-time-first` | phone-3 |
| Prayer Time | snackbar | capture `prayer-time-answered` | phone-3 |
| Collections in Settings | empty | capture `settings-collections-empty` | pass |
| Collections in Settings | error | capture `error-settings-collections` | pass |
| Collections in Settings | loading | code only: `collections/CollectionsView.kt`; preview `LoadingCollectionsPreview` | pass |
| App Settings | notifications refused | capture `app-settings-refused` | pass |
| Backup & Restore | loading | code only: `backup/BackupRestoreView.kt`, `backup/RestoreSection.kt`; preview `BackupRestoreCheckingPreview` | phone-3 |
| Backup & Restore | error | capture `restore-failed`, preview `InvalidBackupPreview`, `GeneralFailurePreview` | pass |
| Backup & Restore | dialogs | capture `restore-confirm-dialog`, `restore-complete`, preview `EverythingPreview`, `ProtectedCardsLeftOutPreview`, `ProtectedCardsNotAddedPreview` | pass |
| Protect Backup | keyboard up | code only: `backup/PassphraseSheet.kt`, `EditorScaffold.kt`, `AdaptiveDialog.kt`; tree `protected-passphrase-keyboard` | pass |
| Protect Backup | error, hidden | code only: `backup/PassphraseSheet.kt`; preview `ProtectBackupRefusedPreview`, `ProtectBackupHiddenPreview` | pass |
| Enter Passphrase | keyboard up | code only: `backup/PassphraseSheet.kt`, `EditorScaffold.kt`, `AdaptiveDialog.kt`; tree `enter-passphrase-keyboard` | pass |
| Enter Passphrase | error | tree `enter-passphrase-refused`, preview `EnterPassphraseRefusedPreview` | pass |
| Enter Passphrase | loading | code only: `backup/PassphraseSheet.kt`; preview `EnterPassphraseCheckingPreview` | pass |
| Set PIN | keyboard up | capture `set-pin-keyboard-up` | pass |
| Set PIN | disabled (Save) | capture `set-pin` | pass |
| Set PIN | error | capture `set-pin-mismatch`, preview `SetPinMismatchedPreview` | pass |
| Enter PIN | keyboard up | capture `enter-pin-keyboard` | pass |
| Enter PIN | error | capture `enter-pin-wrong`, preview `EnterPinWrongPreview`, `EnterPinLockedPreview` | pass |
| Confirm Import | keyboard up | capture `keyboard-confirm-import`, `keyboard-confirm-import-details` | phone-3 |
| Confirm Import | error | capture `import-error` | pass |

### Tablet: two panes, light

Compared with the tablet files, the iOS 2.0.0 split views and spec Gap resolutions 3.

| Screen | State | How it was checked | Result |
| --- | --- | --- | --- |
| Prayers | Nothing chosen: Select a Prayer | capture `panes-prayer-first` | phone-7 |
| Prayers | Back from a page opened in the right pane returns in that pane | capture `panes-prayer-card-link`, `panes-prayer-card-back`, `panes-prayer-tag-link` | pass |
| Prayers | Back from a prayer clears the right pane, then goes to Home | capture `panes-prayer-back`, `panes-prayer-back-2` | pass |
| Prayers | The open prayer is answered: it leaves Active, its page stays | capture `panes-prayer-answered` | pass |
| Prayers | The open prayer is deleted: Select a Prayer | capture `panes-prayer-delete-dialog`, `panes-prayer-deleted` | pass |
| Prayers | Search with no results keeps the open prayer | capture `panes-prayer-search-none` | phone-7 |
| Tags | Nothing chosen: Select a Tag | capture `panes-tag-first` | pass |
| Tags | Tag, a prayer, back, back | capture `panes-tag-prayer`, `panes-tag-prayer-back`, `panes-tag-back` | phone-7 |
| Cards | Card open beside its collection, then another card | capture `panes-card-second` | phone-3 |
| Cards | Card, a prayer, back | capture `panes-card-prayer`, `panes-card-prayer-back` | phone-3 |
| Cards | Back from a card to Collections, then to Home | capture `panes-card-back`, `panes-card-back-2` | pass |
| Cards | Select Cards in the left pane beside an open card | capture `panes-card-select`, `panes-card-select-back` | phone-3 |
| Rail | Tap the chosen tab again: its first screen | capture `panes-rail-cards`, `panes-rail-cards-again` | pass |
| All four lists | Raised contrast: the marked row has an outline | capture `panes-contrast-collections`, `panes-contrast-card`, `panes-contrast-prayer`, `panes-contrast-tag` | tab-3 on Collections |

### Tablet: findings of other devices that show here

| Phone finding | On the tablet | Seen in |
| --- | --- | --- |
| phone-1 | Yes | Prayer row menu, Collection field menu, More options menu of Prayer Time |
| phone-2 | Yes | Select Card, Collections search results, Cards sheet of Prayer Time |
| phone-3 | Yes | The same screens |
| phone-4 | Yes | Time picker, and Default Reminder Time in App Settings |
| phone-5 | No for the tag of the finding | Unreached people groups fits in the right pane. A name longer than the pane is still cut (read in the code) |
| phone-6 | Yes | Edit Collection, Edit Tag |
| phone-7 | Yes | Prayers and a tag's page |
| phone-8 | Yes, in light and dark | Tip: Prayer Time |
| phone-9 | No | The title Enter Passphrase fits in the 560 dp dialog at 200% text (tree) |
| phone-10 | No | Both Prayer Time menus open at their button, in every mode |
| phone-11 | No | At 200% text Delete All Cards & Prayers fits on one line, in a row of its own |
| phone-12 | Yes | The same screens at 200% text |
| phone-13 | Yes | Prayer at 200% text |
| phone-14 | No | Pause has a row of its own at 200% text, and the card keeps enough room to read the prayer |

## Foldable (`pp_fold_api36`)

Postures:

- `flat`: unfolded, upright. Folders `light`, `dark`, `largest-text`.
- `book`: half-folded, the fold upright at x 1038. Folders `book-light`, `book-dark`, `book-largest-text`.
- `table`: half-folded, turned, the fold level at y 1038. Folders `table-light`, `table-dark`, `table-largest-text`.

Each posture was confirmed from the device state, the rotation and the layout the app shows.

### Foldable: screens, flat

| # | Screen | Posture | Mode | Compared with | How it was checked | Result |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | Opening (launch state) | flat | light | brief Shell, AppShell.swift | code only: `AppShell.kt`; preview `OpeningPreview` | pass |
| 1 | Opening (launch state) | flat | dark | brief Shell, AppShell.swift | code only: `AppShell.kt`; preview `OpeningPreview` | pass |
| 1 | Opening (launch state) | flat | light, 200% text | brief Shell, AppShell.swift | code only: `AppShell.kt`; preview `OpeningPreview` | pass |
| 2 | Can't Open Your Prayers (launch state) | flat | light | brief Shell, AppShell.swift | preview `FailedPreview`, tree `launch-failed` | pass |
| 2 | Can't Open Your Prayers (launch state) | flat | dark | brief Shell, AppShell.swift | preview `FailedPreview`, tree `launch-failed` | pass |
| 2 | Can't Open Your Prayers (launch state) | flat | light, 200% text | brief Shell, AppShell.swift | preview `FailedPreview`, tree `launch-failed` | pass |
| 3 | Restoring (launch state) | flat | light | brief Shell, AppShell.swift | code only: `AppShell.kt`; preview `RestoringPreview` | pass |
| 3 | Restoring (launch state) | flat | dark | brief Shell, AppShell.swift | code only: `AppShell.kt`; preview `RestoringPreview` | pass |
| 3 | Restoring (launch state) | flat | light, 200% text | brief Shell, AppShell.swift | code only: `AppShell.kt`; preview `RestoringPreview` | pass |
| 4 | Welcome | flat | light | phone-welcome-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `welcome` | phone-3 |
| 4 | Welcome | flat | dark | phone-welcome-dark + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `welcome` | phone-3 |
| 4 | Welcome | flat | light, 200% text | phone-welcome-largest-text + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `welcome` | phone-3 |
| 5 | Tip: Create Your First Prayer Card | flat | light | Pattern to mirror, no file: Onboarding | capture `tip-add-card` | tab-3 |
| 5 | Tip: Create Your First Prayer Card | flat | dark | Pattern to mirror, no file: Onboarding | capture `tip-add-card` | tab-3 |
| 5 | Tip: Create Your First Prayer Card | flat | light, 200% text | Pattern to mirror, no file: Onboarding | capture `tip-add-card` | tab-3 |
| 6 | Tip: Collections | flat | light | Pattern to mirror, no file: Cards | capture `tip-after-card` | pass |
| 6 | Tip: Collections | flat | dark | Pattern to mirror, no file: Cards | capture `tip-after-card` | pass |
| 6 | Tip: Collections | flat | light, 200% text | Pattern to mirror, no file: Cards | capture `tip-after-card` | pass |
| 7 | Tip: Add a Prayer | flat | light | Pattern to mirror, no file: Onboarding | capture `tip-new-prayer` | pass |
| 7 | Tip: Add a Prayer | flat | dark | Pattern to mirror, no file: Onboarding | capture `tip-new-prayer` | pass |
| 7 | Tip: Add a Prayer | flat | light, 200% text | Pattern to mirror, no file: Onboarding | capture `tip-new-prayer` | pass |
| 8 | Tip: Prayer Time | flat | light | Pattern to mirror, no file: Onboarding | capture `tip-prayer-time` | phone-8 |
| 8 | Tip: Prayer Time | flat | dark | Pattern to mirror, no file: Onboarding | capture `tip-prayer-time` | phone-8 |
| 8 | Tip: Prayer Time | flat | light, 200% text | Pattern to mirror, no file: Onboarding | capture `tip-prayer-time` | pass |
| 9 | Clipboard question | flat | light | Pattern to mirror, no file: Sharing | capture `clipboard-prompt` | pass |
| 9 | Clipboard question | flat | dark | Pattern to mirror, no file: Sharing | capture `clipboard-prompt` | pass |
| 9 | Clipboard question | flat | light, 200% text | Pattern to mirror, no file: Sharing | capture `clipboard-prompt` | pass |
| 10 | No Shared Prayer Found | flat | light | Pattern to mirror, no file: Sharing | capture `clipboard-nothing-found` | pass |
| 10 | No Shared Prayer Found | flat | dark | Pattern to mirror, no file: Sharing | capture `clipboard-nothing-found` | pass |
| 10 | No Shared Prayer Found | flat | light, 200% text | Pattern to mirror, no file: Sharing | capture `clipboard-nothing-found` | pass |
| 11 | Recently notified question | flat | light | Pattern to mirror, no file: Notifications | capture `notified-prayers-dialog` | pass |
| 11 | Recently notified question | flat | dark | Pattern to mirror, no file: Notifications | capture `notified-prayers-dialog` | pass |
| 11 | Recently notified question | flat | light, 200% text | Pattern to mirror, no file: Notifications | capture `notified-prayers-dialog` | pass |
| 12 | Home | flat | light | foldable-home-light | capture `home` | phone-3 |
| 12 | Home | flat | dark | foldable-home-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `home` | phone-3 |
| 12 | Home | flat | light, 200% text | foldable-home-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `home` | phone-3 |
| 13 | What to pray sheet | flat | light | phone-scope-sheet-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `scope-sheet` | pass |
| 13 | What to pray sheet | flat | dark | phone-scope-sheet-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `scope-sheet` | pass |
| 13 | What to pray sheet | flat | light, 200% text | phone-scope-sheet-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `scope-sheet` | pass |
| 14 | Couldn't Start Prayer Time | flat | light | Pattern to mirror, no file: PrayerTime | capture `home-empty-pray` | pass |
| 14 | Couldn't Start Prayer Time | flat | dark | Pattern to mirror, no file: PrayerTime | capture `home-empty-pray` | pass |
| 14 | Couldn't Start Prayer Time | flat | light, 200% text | Pattern to mirror, no file: PrayerTime | capture `home-empty-pray` | pass |
| 15 | Choose Cards | flat | light | phone-choose-cards-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `choose-cards` | pass |
| 15 | Choose Cards | flat | dark | phone-choose-cards-dark + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `choose-cards` | pass |
| 15 | Choose Cards | flat | light, 200% text | phone-choose-cards-largest-text + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `choose-cards` | pass |
| 16 | By Tags | flat | light | Pattern to mirror, no file: ChooseTagsSheet | capture `by-tags` | pass |
| 16 | By Tags | flat | dark | Pattern to mirror, no file: ChooseTagsSheet | capture `by-tags` | pass |
| 16 | By Tags | flat | light, 200% text | Pattern to mirror, no file: ChooseTagsSheet | capture `by-tags` | pass |
| 17 | By Collection | flat | light | Pattern to mirror, no file: ChooseCollectionSheet | capture `by-collection` | pass |
| 17 | By Collection | flat | dark | Pattern to mirror, no file: ChooseCollectionSheet | capture `by-collection` | pass |
| 17 | By Collection | flat | light, 200% text | Pattern to mirror, no file: ChooseCollectionSheet | capture `by-collection` | pass |
| 18 | Quick Add | flat | light | phone-quick-add-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `quick-add` | phone-3 |
| 18 | Quick Add | flat | dark | phone-quick-add-dark + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `quick-add` | phone-3 |
| 18 | Quick Add | flat | light, 200% text | phone-quick-add-largest-text + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `quick-add` | phone-3 |
| 19 | Quick Add, New Card | flat | light | phone-quick-add-light + Pattern to mirror, no file: QuickAdd + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `quick-add-new-card` | phone-1, phone-3 |
| 19 | Quick Add, New Card | flat | dark | phone-quick-add-dark + Pattern to mirror, no file: QuickAdd + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `quick-add-new-card` | phone-1, phone-3 |
| 19 | Quick Add, New Card | flat | light, 200% text | phone-quick-add-largest-text + Pattern to mirror, no file: QuickAdd + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `quick-add-new-card` | phone-1, phone-3 |
| 20 | Discard changes | flat | light | Pattern to mirror, no file: editors | capture `discard-dialog` | pass |
| 20 | Discard changes | flat | dark | Pattern to mirror, no file: editors | capture `discard-dialog` | pass |
| 20 | Discard changes | flat | light, 200% text | Pattern to mirror, no file: editors | capture `discard-dialog` | pass |
| 21 | Select Card | flat | light | Pattern to mirror, no file: CardPickerView | capture `card-picker` | phone-2, tab-2 |
| 21 | Select Card | flat | dark | Pattern to mirror, no file: CardPickerView | capture `card-picker` | phone-2, tab-2 |
| 21 | Select Card | flat | light, 200% text | Pattern to mirror, no file: CardPickerView | capture `card-picker` | phone-2, tab-2 |
| 22 | It's Been a While | flat | light | Pattern to mirror, no file: Home | capture `home-been-a-while` | phone-3 |
| 22 | It's Been a While | flat | dark | Pattern to mirror, no file: Home | capture `home-been-a-while` | phone-3 |
| 22 | It's Been a While | flat | light, 200% text | Pattern to mirror, no file: Home | capture `home-been-a-while` | phone-3 |
| 23 | Unanswered | flat | light | Pattern to mirror, no file: Home | capture `home-unanswered` | pass |
| 23 | Unanswered | flat | dark | Pattern to mirror, no file: Home | capture `home-unanswered` | pass |
| 23 | Unanswered | flat | light, 200% text | Pattern to mirror, no file: Home | capture `home-unanswered` | pass |
| 24 | Active Cards | flat | light | Pattern to mirror, no file: Home | capture `home-active-cards` | pass |
| 24 | Active Cards | flat | dark | Pattern to mirror, no file: Home | capture `home-active-cards` | pass |
| 24 | Active Cards | flat | light, 200% text | Pattern to mirror, no file: Home | capture `home-active-cards` | pass |
| 25 | Answered on This Day | flat | light | Pattern to mirror, no file: Home | capture `home-answered-on-this-day` | pass |
| 25 | Answered on This Day | flat | dark | Pattern to mirror, no file: Home | capture `home-answered-on-this-day` | pass |
| 25 | Answered on This Day | flat | light, 200% text | Pattern to mirror, no file: Home | capture `home-answered-on-this-day` | pass |
| 26 | Collections | flat | light | foldable-collection-card-light (left pane before a card opens) | capture `collections` | tab-3 |
| 26 | Collections | flat | dark | foldable-collection-card-dark (left pane before a card opens) | capture `collections` | tab-3 |
| 26 | Collections | flat | light, 200% text | foldable-collection-card-light (left pane before a card opens) + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `collections` | tab-3 |
| 27 | Collections add menu | flat | light | phone-collections-light + Pattern to mirror, no file: Cards + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `collections-add-menu` | tab-3 |
| 27 | Collections add menu | flat | dark | phone-collections-dark + Pattern to mirror, no file: Cards + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `collections-add-menu` | tab-3 |
| 27 | Collections add menu | flat | light, 200% text | phone-collections-largest-text + Pattern to mirror, no file: Cards + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `collections-add-menu` | tab-3 |
| 28 | Collections search results | flat | light | Pattern to mirror, no file: Cards | capture `collections-search` | phone-2 |
| 28 | Collections search results | flat | dark | Pattern to mirror, no file: Cards | capture `collections-search` | phone-2 |
| 28 | Collections search results | flat | light, 200% text | Pattern to mirror, no file: Cards | capture `collections-search` | phone-2 |
| 29 | Filter sheet | flat | light | Pattern to mirror, no file: Tags | capture `tag-filter-sheet` | pass |
| 29 | Filter sheet | flat | dark | Pattern to mirror, no file: Tags | capture `tag-filter-sheet` | pass |
| 29 | Filter sheet | flat | light, 200% text | Pattern to mirror, no file: Tags | capture `tag-filter-sheet` | pass |
| 30 | Collection | flat | light | foldable-collection-card-light | capture `collection` | pass |
| 30 | Collection | flat | dark | foldable-collection-card-dark | capture `collection` | pass |
| 30 | Collection | flat | light, 200% text | foldable-collection-card-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `collection` | pass |
| 31 | Collection menu | flat | light | Pattern to mirror, no file: Cards | capture `collection-menu` | pass |
| 31 | Collection menu | flat | dark | Pattern to mirror, no file: Cards | capture `collection-menu` | pass |
| 31 | Collection menu | flat | light, 200% text | Pattern to mirror, no file: Cards | capture `collection-menu` | pass |
| 32 | Select Cards | flat | light | phone-collection-select-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `collection-select` | pass |
| 32 | Select Cards | flat | dark | phone-collection-select-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `collection-select` | pass |
| 32 | Select Cards | flat | light, 200% text | phone-collection-select-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `collection-select` | pass |
| 33 | Select Cards menu | flat | light | Pattern to mirror, no file: Cards | capture `collection-select-menu` | pass |
| 33 | Select Cards menu | flat | dark | Pattern to mirror, no file: Cards | capture `collection-select-menu` | pass |
| 33 | Select Cards menu | flat | light, 200% text | Pattern to mirror, no file: Cards | capture `collection-select-menu` | pass |
| 34 | Merge Cards | flat | light | Pattern to mirror, no file: Cards (iOS 2.0.1 issue #759) | capture `merge-cards` | pass |
| 34 | Merge Cards | flat | dark | Pattern to mirror, no file: Cards (iOS 2.0.1 issue #759) | capture `merge-cards` | pass |
| 34 | Merge Cards | flat | light, 200% text | Pattern to mirror, no file: Cards (iOS 2.0.1 issue #759) | capture `merge-cards` | phone-9, phone-12 |
| 35 | Move To sheet | flat | light | Pattern to mirror, no file: Cards | capture `move-to-sheet` | pass |
| 35 | Move To sheet | flat | dark | Pattern to mirror, no file: Cards | capture `move-to-sheet` | pass |
| 35 | Move To sheet | flat | light, 200% text | Pattern to mirror, no file: Cards | capture `move-to-sheet` | pass |
| 36 | Delete cards dialog | flat | light | Pattern to mirror, no file: Cards | capture `delete-cards-dialog` | pass |
| 36 | Delete cards dialog | flat | dark | Pattern to mirror, no file: Cards | capture `delete-cards-dialog` | pass |
| 36 | Delete cards dialog | flat | light, 200% text | Pattern to mirror, no file: Cards | capture `delete-cards-dialog` | pass |
| 37 | Delete collection dialog | flat | light | Pattern to mirror, no file: Cards | capture `delete-collection-dialog` | pass |
| 37 | Delete collection dialog | flat | dark | Pattern to mirror, no file: Cards | capture `delete-collection-dialog` | pass |
| 37 | Delete collection dialog | flat | light, 200% text | Pattern to mirror, no file: Cards | capture `delete-collection-dialog` | pass |
| 38 | Archived Cards | flat | light | phone-collection-light + Pattern to mirror, no file: Cards + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `archived-cards` | pass |
| 38 | Archived Cards | flat | dark | phone-collection-dark + Pattern to mirror, no file: Cards + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `archived-cards` | pass |
| 38 | Archived Cards | flat | light, 200% text | phone-collection-largest-text + Pattern to mirror, no file: Cards + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `archived-cards` | pass |
| 39 | Archived card and its menu | flat | light | phone-card-light + Pattern to mirror, no file: Cards + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `archived-card`, `archived-card-menu` | phone-3 |
| 39 | Archived card and its menu | flat | dark | phone-card-dark + Pattern to mirror, no file: Cards + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `archived-card`, `archived-card-menu` | phone-3 |
| 39 | Archived card and its menu | flat | light, 200% text | phone-card-largest-text + Pattern to mirror, no file: Cards + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `archived-card`, `archived-card-menu` | phone-3 |
| 40 | New Collection, Edit Collection | flat | light | Pattern to mirror, no file: Collections | capture `collection-editor`, `collection-editor-new` | phone-6 |
| 40 | New Collection, Edit Collection | flat | dark | Pattern to mirror, no file: Collections | capture `collection-editor`, `collection-editor-new` | phone-6 |
| 40 | New Collection, Edit Collection | flat | light, 200% text | Pattern to mirror, no file: Collections | capture `collection-editor`, `collection-editor-new` | phone-6, phone-9 |
| 41 | Duplicate Collection Name | flat | light | Pattern to mirror, no file: Collections | capture `collection-duplicate-dialog` | pass |
| 41 | Duplicate Collection Name | flat | dark | Pattern to mirror, no file: Collections | capture `collection-duplicate-dialog` | pass |
| 41 | Duplicate Collection Name | flat | light, 200% text | Pattern to mirror, no file: Collections | capture `collection-duplicate-dialog` | pass |
| 42 | Card | flat | light | foldable-collection-card-light | capture `card` | phone-3 |
| 42 | Card | flat | dark | foldable-collection-card-dark | capture `card` | phone-3 |
| 42 | Card | flat | light, 200% text | foldable-collection-card-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `card` | phone-3 |
| 43 | Card with answered prayers open | flat | light | phone-card-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `card-answered` | phone-3 |
| 43 | Card with answered prayers open | flat | dark | phone-card-dark + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `card-answered` | phone-3 |
| 43 | Card with answered prayers open | flat | light, 200% text | phone-card-largest-text + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `card-answered` | phone-3 |
| 44 | Card menu | flat | light | Pattern to mirror, no file: Cards | capture `card-menu` | pass |
| 44 | Card menu | flat | dark | Pattern to mirror, no file: Cards | capture `card-menu` | pass |
| 44 | Card menu | flat | light, 200% text | Pattern to mirror, no file: Cards | capture `card-menu` | pass |
| 45 | Delete card dialog | flat | light | Pattern to mirror, no file: Cards | capture `delete-card-dialog` | pass |
| 45 | Delete card dialog | flat | dark | Pattern to mirror, no file: Cards | capture `delete-card-dialog` | pass |
| 45 | Delete card dialog | flat | light, 200% text | Pattern to mirror, no file: Cards | capture `delete-card-dialog` | pass |
| 46 | New Card, Edit Card | flat | light | Pattern to mirror, no file: Cards | capture `card-editor-new`, `card-editor` | phone-1, phone-3 |
| 46 | New Card, Edit Card | flat | dark | Pattern to mirror, no file: Cards | capture `card-editor-new`, `card-editor` | phone-1, phone-3 |
| 46 | New Card, Edit Card | flat | light, 200% text | Pattern to mirror, no file: Cards | capture `card-editor-new`, `card-editor` | phone-1, phone-3 |
| 47 | Prayers | flat | light | foldable-prayers-prayer-light | capture `prayers` | phone-7 |
| 47 | Prayers | flat | dark | foldable-prayers-prayer-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayers` | phone-7 |
| 47 | Prayers | flat | light, 200% text | foldable-prayers-prayer-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayers` | phone-1, phone-7 |
| 48 | Prayer row menu | flat | light | spec Gap resolutions 6 | capture `prayer-row-menu` | phone-1 |
| 48 | Prayer row menu | flat | dark | spec Gap resolutions 6 | capture `prayer-row-menu` | phone-1 |
| 48 | Prayer row menu | flat | light, 200% text | spec Gap resolutions 6 | capture `prayer-row-menu` | phone-1 |
| 49 | Prayer row swipes | flat | light | spec Gap resolutions 6 | capture `prayer-swipe-answer`, `prayer-swipe-delete` | pass |
| 49 | Prayer row swipes | flat | dark | spec Gap resolutions 6 | capture `prayer-swipe-answer`, `prayer-swipe-delete` | pass |
| 49 | Prayer row swipes | flat | light, 200% text | spec Gap resolutions 6 | capture `prayer-swipe-answer`, `prayer-swipe-delete` | pass |
| 50 | Delete prayer dialog | flat | light | Pattern to mirror, no file: Prayers | capture `delete-prayer-dialog` | pass |
| 50 | Delete prayer dialog | flat | dark | Pattern to mirror, no file: Prayers | capture `delete-prayer-dialog` | pass |
| 50 | Delete prayer dialog | flat | light, 200% text | Pattern to mirror, no file: Prayers | capture `delete-prayer-dialog` | pass |
| 51 | Prayer | flat | light | foldable-prayers-prayer-light | capture `prayer` | phone-3 |
| 51 | Prayer | flat | dark | foldable-prayers-prayer-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer` | phone-3 |
| 51 | Prayer | flat | light, 200% text | foldable-prayers-prayer-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer` | phone-3, phone-13 |
| 52 | New Prayer, Edit Prayer | flat | light | phone-new-prayer-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-editor-reminder`, `prayer-editor` | phone-3 |
| 52 | New Prayer, Edit Prayer | flat | dark | phone-new-prayer-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-editor-reminder`, `prayer-editor` | phone-3 |
| 52 | New Prayer, Edit Prayer | flat | light, 200% text | phone-new-prayer-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-editor-reminder`, `prayer-editor` | phone-3, phone-12 |
| 53 | Repeat menu | flat | light | Pattern to mirror, no file: Prayers | capture `prayer-editor-repeat-menu` | pass |
| 53 | Repeat menu | flat | dark | Pattern to mirror, no file: Prayers | capture `prayer-editor-repeat-menu` | pass |
| 53 | Repeat menu | flat | light, 200% text | Pattern to mirror, no file: Prayers | capture `prayer-editor-repeat-menu` | phone-12 |
| 54 | Time picker | flat | light | spec Type and measures, Color roles | capture `time-picker`, `default-time-picker` | phone-4, tab-1 |
| 54 | Time picker | flat | dark | spec Type and measures, Color roles | capture `time-picker`, `default-time-picker` | phone-4, tab-1 |
| 54 | Time picker | flat | light, 200% text | spec Type and measures, Color roles | capture `time-picker`, `default-time-picker` | phone-4, tab-1 |
| 55 | Date picker | flat | light | spec Type and measures, Color roles | capture `date-picker` | pass |
| 55 | Date picker | flat | dark | spec Type and measures, Color roles | capture `date-picker` | pass |
| 55 | Date picker | flat | light, 200% text | spec Type and measures, Color roles | capture `date-picker` | pass |
| 56 | Day of Month | flat | light | Pattern to mirror, no file: Prayers | capture `day-of-month-picker` | pass |
| 56 | Day of Month | flat | dark | Pattern to mirror, no file: Prayers | capture `day-of-month-picker` | pass |
| 56 | Day of Month | flat | light, 200% text | Pattern to mirror, no file: Prayers | capture `day-of-month-picker` | pass |
| 57 | Tag picker | flat | light | Pattern to mirror, no file: Tags | capture `tag-picker` | tab-2 |
| 57 | Tag picker | flat | dark | Pattern to mirror, no file: Tags | capture `tag-picker` | tab-2 |
| 57 | Tag picker | flat | light, 200% text | Pattern to mirror, no file: Tags | capture `tag-picker` | tab-2 |
| 58 | Tags | flat | light | foldable-tags-tag-light | capture `tags` | pass |
| 58 | Tags | flat | dark | foldable-tags-tag-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `tags` | pass |
| 58 | Tags | flat | light, 200% text | foldable-tags-tag-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `tags` | pass |
| 59 | Tag row menu | flat | light | spec Gap resolutions 6 | capture `tag-row-menu` | pass |
| 59 | Tag row menu | flat | dark | spec Gap resolutions 6 | capture `tag-row-menu` | pass |
| 59 | Tag row menu | flat | light, 200% text | spec Gap resolutions 6 | capture `tag-row-menu` | pass |
| 60 | Delete tag dialog | flat | light | Pattern to mirror, no file: Tags | capture `delete-tag-dialog` | pass |
| 60 | Delete tag dialog | flat | dark | Pattern to mirror, no file: Tags | capture `delete-tag-dialog` | pass |
| 60 | Delete tag dialog | flat | light, 200% text | Pattern to mirror, no file: Tags | capture `delete-tag-dialog` | pass |
| 61 | Tag | flat | light | foldable-tags-tag-light | capture `tag` | phone-7 |
| 61 | Tag | flat | dark | foldable-tags-tag-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `tag` | phone-7 |
| 61 | Tag | flat | light, 200% text | foldable-tags-tag-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `tag` | phone-1, phone-7 |
| 62 | Recently Notified | flat | light | phone-tag-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `tag-recently-notified` | phone-7 |
| 62 | Recently Notified | flat | dark | phone-tag-dark + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `tag-recently-notified` | phone-7 |
| 62 | Recently Notified | flat | light, 200% text | phone-tag-largest-text + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `tag-recently-notified` | phone-7 |
| 63 | New Tag, Edit Tag | flat | light | Pattern to mirror, no file: Tags | capture `tag-editor`, `tag-editor-new` | phone-6 |
| 63 | New Tag, Edit Tag | flat | dark | Pattern to mirror, no file: Tags | capture `tag-editor`, `tag-editor-new` | phone-6 |
| 63 | New Tag, Edit Tag | flat | light, 200% text | Pattern to mirror, no file: Tags | capture `tag-editor`, `tag-editor-new` | phone-6, phone-12 |
| 64 | Duplicate Tag Name | flat | light | Pattern to mirror, no file: Tags | capture `tag-duplicate-dialog` | pass |
| 64 | Duplicate Tag Name | flat | dark | Pattern to mirror, no file: Tags | capture `tag-duplicate-dialog` | pass |
| 64 | Duplicate Tag Name | flat | light, 200% text | Pattern to mirror, no file: Tags | capture `tag-duplicate-dialog` | phone-12 |
| 65 | Custom color dialog | flat | light | Pattern to mirror, no file: Tags (color dialog) | capture `custom-color-dialog` | pass |
| 65 | Custom color dialog | flat | dark | Pattern to mirror, no file: Tags (color dialog) | capture `custom-color-dialog` | pass |
| 65 | Custom color dialog | flat | light, 200% text | Pattern to mirror, no file: Tags (color dialog) | capture `custom-color-dialog` | phone-12 |
| 66 | Delete color sheet | flat | light | Pattern to mirror, no file: Tags | capture `delete-color-dialog` | pass |
| 66 | Delete color sheet | flat | dark | Pattern to mirror, no file: Tags | capture `delete-color-dialog` | pass |
| 66 | Delete color sheet | flat | light, 200% text | Pattern to mirror, no file: Tags | capture `delete-color-dialog` | pass |
| 67 | Prayer Time | flat | light | foldable-prayer-time-light | capture `prayer-time-first` | phone-3 |
| 67 | Prayer Time | flat | dark | foldable-prayer-time-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-time-first` | phone-3 |
| 67 | Prayer Time | flat | light, 200% text | foldable-prayer-time-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-time-first` | phone-3 |
| 68 | Prayer Time, answered and auto advance | flat | light | phone-prayer-time-answered-auto-light + foldable-prayer-time-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-time-auto-on` | phone-3 |
| 68 | Prayer Time, answered and auto advance | flat | dark | phone-prayer-time-answered-auto-dark + foldable-prayer-time-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-time-auto-on` | phone-3 |
| 68 | Prayer Time, answered and auto advance | flat | light, 200% text | phone-prayer-time-answered-auto-largest-text + foldable-prayer-time-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-time-auto-on` | phone-3 |
| 69 | Prayer Time, continued card | flat | light | phone-prayer-time-continued-light + foldable-prayer-time-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-time-continued` | phone-3 |
| 69 | Prayer Time, continued card | flat | dark | phone-prayer-time-continued-dark + foldable-prayer-time-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-time-continued` | phone-3 |
| 69 | Prayer Time, continued card | flat | light, 200% text | phone-prayer-time-continued-largest-text + foldable-prayer-time-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-time-continued` | phone-3 |
| 70 | Prayer Time menus | flat | light | Pattern to mirror, no file: PrayerTime (More options: iOS 2.0.1 issue #756) | capture `prayer-time-auto-menu`, `prayer-time-prayer-menu` | phone-1 |
| 70 | Prayer Time menus | flat | dark | Pattern to mirror, no file: PrayerTime (More options: iOS 2.0.1 issue #756) | capture `prayer-time-auto-menu`, `prayer-time-prayer-menu` | phone-1 |
| 70 | Prayer Time menus | flat | light, 200% text | Pattern to mirror, no file: PrayerTime (More options: iOS 2.0.1 issue #756) | capture `prayer-time-auto-menu`, `prayer-time-prayer-menu` | phone-1 |
| 71 | Prayer Time, Cards sheet | flat | light | Pattern to mirror, no file: SessionCardsSheet (iOS 2.0.1 issue #755) | capture `prayer-time-cards-sheet` | phone-2 |
| 71 | Prayer Time, Cards sheet | flat | dark | Pattern to mirror, no file: SessionCardsSheet (iOS 2.0.1 issue #755) | capture `prayer-time-cards-sheet` | phone-2 |
| 71 | Prayer Time, Cards sheet | flat | light, 200% text | Pattern to mirror, no file: SessionCardsSheet (iOS 2.0.1 issue #755) | capture `prayer-time-cards-sheet` | phone-2 |
| 72 | Prayer Time, finished | flat | light | phone-prayer-time-finished-light + foldable-prayer-time-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-time-finished` | phone-3 |
| 72 | Prayer Time, finished | flat | dark | phone-prayer-time-finished-dark + foldable-prayer-time-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-time-finished` | phone-3 |
| 72 | Prayer Time, finished | flat | light, 200% text | phone-prayer-time-finished-largest-text + foldable-prayer-time-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-time-finished` | phone-3 |
| 73 | Couldn't Record Prayer | flat | light | Pattern to mirror, no file: PrayerTime | code only: `prayertime/PrayerSessionView.kt`; preview `RecordingFailurePreview` | pass |
| 73 | Couldn't Record Prayer | flat | dark | Pattern to mirror, no file: PrayerTime | code only: `prayertime/PrayerSessionView.kt`; preview `RecordingFailurePreview` | pass |
| 73 | Couldn't Record Prayer | flat | light, 200% text | Pattern to mirror, no file: PrayerTime | code only: `prayertime/PrayerSessionView.kt`; preview `RecordingFailurePreview` | pass |
| 74 | Settings | flat | light | foldable-settings-app-settings-light | capture `settings` | fold-6 |
| 74 | Settings | flat | dark | foldable-settings-app-settings-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `settings` | fold-6 |
| 74 | Settings | flat | light, 200% text | foldable-settings-app-settings-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `settings` | fold-6 |
| 75 | App Settings | flat | light | foldable-settings-app-settings-light | capture `app-settings`, `app-settings-refused` | fold-6 |
| 75 | App Settings | flat | dark | foldable-settings-app-settings-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `app-settings`, `app-settings-refused` | fold-6 |
| 75 | App Settings | flat | light, 200% text | foldable-settings-app-settings-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `app-settings`, `app-settings-refused` | phone-12, fold-6 |
| 76 | Collections in Settings | flat | light | Pattern to mirror, no file: Collections | capture `settings-collections` | pass |
| 76 | Collections in Settings | flat | dark | Pattern to mirror, no file: Collections | capture `settings-collections` | pass |
| 76 | Collections in Settings | flat | light, 200% text | Pattern to mirror, no file: Collections | capture `settings-collections` | pass |
| 77 | Collection row menu in Settings | flat | light | Pattern to mirror, no file: Collections | capture `settings-collections-menu` | pass |
| 77 | Collection row menu in Settings | flat | dark | Pattern to mirror, no file: Collections | capture `settings-collections-menu` | pass |
| 77 | Collection row menu in Settings | flat | light, 200% text | Pattern to mirror, no file: Collections | capture `settings-collections-menu` | pass |
| 78 | Backup & Restore | flat | light | Pattern to mirror, no file: Backup | capture `backup` | phone-3 |
| 78 | Backup & Restore | flat | dark | Pattern to mirror, no file: Backup | capture `backup` | phone-3 |
| 78 | Backup & Restore | flat | light, 200% text | Pattern to mirror, no file: Backup | capture `backup` | phone-3 |
| 79 | Restore Backup? | flat | light | Pattern to mirror, no file: Backup | capture `restore-confirm-dialog` | pass |
| 79 | Restore Backup? | flat | dark | Pattern to mirror, no file: Backup | capture `restore-confirm-dialog` | pass |
| 79 | Restore Backup? | flat | light, 200% text | Pattern to mirror, no file: Backup | capture `restore-confirm-dialog` | pass |
| 80 | Protected backup choice | flat | light | Pattern to mirror, no file: Backup | preview `BackupChoicePreview`, tree `protected-backup-choice` (the window can show protected cards, so it refuses pictures) | pass |
| 80 | Protected backup choice | flat | dark | Pattern to mirror, no file: Backup | preview `BackupChoicePreview`, tree `protected-backup-choice` (the window can show protected cards, so it refuses pictures) | pass |
| 80 | Protected backup choice | flat | light, 200% text | Pattern to mirror, no file: Backup | preview `BackupChoicePreview`, tree `protected-backup-choice` (the window can show protected cards, so it refuses pictures) | pass |
| 81 | Protect Backup | flat | light | phone-protect-backup-light + spec Gap resolutions 3, 8, Type and measures, Color roles | preview `ProtectBackupShownPreview`, tree `protected-passphrase` (the window can show protected cards, so it refuses pictures) | pass |
| 81 | Protect Backup | flat | dark | phone-protect-backup-light + spec Gap resolutions 3, 8, Type and measures, Color roles | preview `ProtectBackupShownPreview`, tree `protected-passphrase` (the window can show protected cards, so it refuses pictures) | pass |
| 81 | Protect Backup | flat | light, 200% text | phone-protect-backup-light + spec Gap resolutions 3, 8, Type and measures, Color roles | preview `ProtectBackupShownPreview`, tree `protected-passphrase` (the window can show protected cards, so it refuses pictures) | phone-9, phone-12 |
| 82 | Enter Passphrase | flat | light | phone-protect-backup-light + Pattern to mirror, no file: Backup + spec Gap resolutions 3, 8, Type and measures, Color roles | preview `EnterPassphraseRefusedPreview`, tree `enter-passphrase`, `enter-passphrase-refused` (the window can show protected cards, so it refuses pictures) | pass |
| 82 | Enter Passphrase | flat | dark | phone-protect-backup-light + Pattern to mirror, no file: Backup + spec Gap resolutions 3, 8, Type and measures, Color roles | preview `EnterPassphraseRefusedPreview`, tree `enter-passphrase`, `enter-passphrase-refused` (the window can show protected cards, so it refuses pictures) | pass |
| 82 | Enter Passphrase | flat | light, 200% text | phone-protect-backup-light + Pattern to mirror, no file: Backup + spec Gap resolutions 3, 8, Type and measures, Color roles | preview `EnterPassphraseRefusedPreview`, tree `enter-passphrase`, `enter-passphrase-refused` (the window can show protected cards, so it refuses pictures) | phone-9, phone-12 |
| 83 | Restore Complete, Restore Failed | flat | light | Pattern to mirror, no file: Backup | capture `restore-failed`, `restore-complete` | pass |
| 83 | Restore Complete, Restore Failed | flat | dark | Pattern to mirror, no file: Backup | capture `restore-failed`, `restore-complete` | pass |
| 83 | Restore Complete, Restore Failed | flat | light, 200% text | Pattern to mirror, no file: Backup | capture `restore-failed`, `restore-complete` | pass |
| 84 | Backup failed | flat | light | Pattern to mirror, no file: Backup | code only: `backup/BackupRestoreView.kt`, `collections/CollectionDeleteFlow.kt`; preview `BackupFailedPreview` | pass |
| 84 | Backup failed | flat | dark | Pattern to mirror, no file: Backup | code only: `backup/BackupRestoreView.kt`, `collections/CollectionDeleteFlow.kt`; preview `BackupFailedPreview` | pass |
| 84 | Backup failed | flat | light, 200% text | Pattern to mirror, no file: Backup | code only: `backup/BackupRestoreView.kt`, `collections/CollectionDeleteFlow.kt`; preview `BackupFailedPreview` | pass |
| 85 | Help | flat | light | Pattern to mirror, no file: Settings | capture `help` | pass |
| 85 | Help | flat | dark | Pattern to mirror, no file: Settings | capture `help` | pass |
| 85 | Help | flat | light, 200% text | Pattern to mirror, no file: Settings | capture `help` | pass |
| 86 | About | flat | light | Pattern to mirror, no file: Settings | capture `about`, `about-log` | pass |
| 86 | About | flat | dark | Pattern to mirror, no file: Settings | capture `about`, `about-log` | pass |
| 86 | About | flat | light, 200% text | Pattern to mirror, no file: Settings | capture `about`, `about-log` | pass |
| 87 | Set PIN | flat | light | Pattern to mirror, no file: Confidential | capture `set-pin` | pass |
| 87 | Set PIN | flat | dark | Pattern to mirror, no file: Confidential | capture `set-pin` | pass |
| 87 | Set PIN | flat | light, 200% text | Pattern to mirror, no file: Confidential | capture `set-pin` | phone-12 |
| 88 | Enter PIN | flat | light | Pattern to mirror, no file: Confidential | capture `enter-pin` | pass |
| 88 | Enter PIN | flat | dark | Pattern to mirror, no file: Confidential | capture `enter-pin` | pass |
| 88 | Enter PIN | flat | light, 200% text | Pattern to mirror, no file: Confidential | capture `enter-pin` | pass |
| 89 | Confirm Import | flat | light | Pattern to mirror, no file: Import | capture `confirm-import` | phone-1, phone-3 |
| 89 | Confirm Import | flat | dark | Pattern to mirror, no file: Import | capture `confirm-import` | phone-1, phone-3 |
| 89 | Confirm Import | flat | light, 200% text | Pattern to mirror, no file: Import | capture `confirm-import` | phone-1, phone-3 |
| 90 | Confirm Import, existing card | flat | light | Pattern to mirror, no file: Import | capture `confirm-import-existing` | phone-3 |
| 90 | Confirm Import, existing card | flat | dark | Pattern to mirror, no file: Import | capture `confirm-import-existing` | phone-3 |
| 90 | Confirm Import, existing card | flat | light, 200% text | Pattern to mirror, no file: Import | capture `confirm-import-existing` | phone-1, phone-3 |
| 91 | Unable to Import | flat | light | Pattern to mirror, no file: Sharing | capture `import-error` | pass |
| 91 | Unable to Import | flat | dark | Pattern to mirror, no file: Sharing | capture `import-error` | pass |
| 91 | Unable to Import | flat | light, 200% text | Pattern to mirror, no file: Sharing | capture `import-error` | pass |
| 92 | Couldn't Update Card | flat | light | Pattern to mirror, no file: Cards | code only: `cards/CardDetailScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 92 | Couldn't Update Card | flat | dark | Pattern to mirror, no file: Cards | code only: `cards/CardDetailScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 92 | Couldn't Update Card | flat | light, 200% text | Pattern to mirror, no file: Cards | code only: `cards/CardDetailScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 93 | Couldn't Update Cards | flat | light | Pattern to mirror, no file: Cards | code only: `cards/CollectionCardsView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 93 | Couldn't Update Cards | flat | dark | Pattern to mirror, no file: Cards | code only: `cards/CollectionCardsView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 93 | Couldn't Update Cards | flat | light, 200% text | Pattern to mirror, no file: Cards | code only: `cards/CollectionCardsView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 94 | Couldn't Merge Cards | flat | light | Pattern to mirror, no file: Cards | code only: `cards/CollectionCardsView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 94 | Couldn't Merge Cards | flat | dark | Pattern to mirror, no file: Cards | code only: `cards/CollectionCardsView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 94 | Couldn't Merge Cards | flat | light, 200% text | Pattern to mirror, no file: Cards | code only: `cards/CollectionCardsView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 95 | Couldn't Update Prayer | flat | light | Pattern to mirror, no file: Prayers | code only: `prayers/PrayersScreen.kt`, `prayers/PrayerDetailScreen.kt`, `home/HomeListScreen.kt`, `tags/TagPrayersScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 95 | Couldn't Update Prayer | flat | dark | Pattern to mirror, no file: Prayers | code only: `prayers/PrayersScreen.kt`, `prayers/PrayerDetailScreen.kt`, `home/HomeListScreen.kt`, `tags/TagPrayersScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 95 | Couldn't Update Prayer | flat | light, 200% text | Pattern to mirror, no file: Prayers | code only: `prayers/PrayersScreen.kt`, `prayers/PrayerDetailScreen.kt`, `home/HomeListScreen.kt`, `tags/TagPrayersScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 96 | Couldn't Save | flat | light | Pattern to mirror, no file: editors | code only: `prayers/QuickAddView.kt`, `cards/CardEditorScreen.kt`, `collections/CollectionEditorScreen.kt`, `prayers/PrayerEditorScreen.kt`, `tags/TagEditorScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 96 | Couldn't Save | flat | dark | Pattern to mirror, no file: editors | code only: `prayers/QuickAddView.kt`, `cards/CardEditorScreen.kt`, `collections/CollectionEditorScreen.kt`, `prayers/PrayerEditorScreen.kt`, `tags/TagEditorScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 96 | Couldn't Save | flat | light, 200% text | Pattern to mirror, no file: editors | code only: `prayers/QuickAddView.kt`, `cards/CardEditorScreen.kt`, `collections/CollectionEditorScreen.kt`, `prayers/PrayerEditorScreen.kt`, `tags/TagEditorScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 97 | Can't Load Cards | flat | light | Pattern to mirror, no file: QuickAdd | code only: `prayers/QuickAddView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 97 | Can't Load Cards | flat | dark | Pattern to mirror, no file: QuickAdd | code only: `prayers/QuickAddView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 97 | Can't Load Cards | flat | light, 200% text | Pattern to mirror, no file: QuickAdd | code only: `prayers/QuickAddView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 98 | Couldn't Delete | flat | light | Pattern to mirror, no file: editors | code only: `collections/CollectionDeleteFlow.kt`, `tags/TagEditorScreen.kt` | pass |
| 98 | Couldn't Delete | flat | dark | Pattern to mirror, no file: editors | code only: `collections/CollectionDeleteFlow.kt`, `tags/TagEditorScreen.kt` | pass |
| 98 | Couldn't Delete | flat | light, 200% text | Pattern to mirror, no file: editors | code only: `collections/CollectionDeleteFlow.kt`, `tags/TagEditorScreen.kt` | pass |
| 99 | Couldn't Delete Tag | flat | light | Pattern to mirror, no file: Tags | code only: `tags/TagsScreen.kt`, `tags/TagPrayersScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 99 | Couldn't Delete Tag | flat | dark | Pattern to mirror, no file: Tags | code only: `tags/TagsScreen.kt`, `tags/TagPrayersScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 99 | Couldn't Delete Tag | flat | light, 200% text | Pattern to mirror, no file: Tags | code only: `tags/TagsScreen.kt`, `tags/TagPrayersScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 100 | Couldn't Mark Answered | flat | light | Pattern to mirror, no file: PrayerTime | code only: `prayertime/PrayerSessionView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 100 | Couldn't Mark Answered | flat | dark | Pattern to mirror, no file: PrayerTime | code only: `prayertime/PrayerSessionView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 100 | Couldn't Mark Answered | flat | light, 200% text | Pattern to mirror, no file: PrayerTime | code only: `prayertime/PrayerSessionView.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 101 | Couldn't Share | flat | light | Pattern to mirror, no file: Sharing | code only: `sharing/ShareSheet.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 101 | Couldn't Share | flat | dark | Pattern to mirror, no file: Sharing | code only: `sharing/ShareSheet.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 101 | Couldn't Share | flat | light, 200% text | Pattern to mirror, no file: Sharing | code only: `sharing/ShareSheet.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 102 | Reminder, time not in the future | flat | light | Pattern to mirror, no file: Prayers | capture `reminder-past-dialog` | pass |
| 102 | Reminder, time not in the future | flat | dark | Pattern to mirror, no file: Prayers | code only: `prayers/PrayerEditorScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |
| 102 | Reminder, time not in the future | flat | light, 200% text | Pattern to mirror, no file: Prayers | code only: `prayers/PrayerEditorScreen.kt`, `collections/CollectionDeleteFlow.kt` | pass |

### Foldable: the six places, half-folded

Where the `foldable-` file shows the flat posture, the row was compared with its parts and with the placing the spec gives for the posture.


`fold-1` in a `table` row: the place looks right when it is opened in that posture, and the app closes when the posture changes to it while the place is open.

| Place | Posture | Mode | Compared with | How it was checked | Result |
| --- | --- | --- | --- | --- | --- |
| Prayer Time | book | light | foldable-prayer-time-book-light + spec Gap resolutions 10 and 11 | capture `place-prayer-time`, `place-prayer-time-2`, `place-prayer-time-3`, `place-prayer-time-auto` | phone-3 |
| Prayer Time | book | dark | foldable-prayer-time-book-dark + spec Gap resolutions 10 and 11 | capture `place-prayer-time`, `place-prayer-time-2`, `place-prayer-time-3`, `place-prayer-time-auto` | phone-3 |
| Prayer Time | book | light, 200% text | foldable-prayer-time-book-light + spec Gap resolutions 10 and 11 + spec Type and measures, Color roles | capture `place-prayer-time`, `place-prayer-time-2`, `place-prayer-time-3`, `place-prayer-time-auto` | phone-3 |
| Prayer Time | table | light | foldable-prayer-time-tabletop-light + spec Gap resolutions 10 and 11 | capture `place-prayer-time`, `place-prayer-time-2`, `place-prayer-time-3`, `place-prayer-time-auto` | pass |
| Prayer Time | table | dark | foldable-prayer-time-tabletop-dark + spec Gap resolutions 10 and 11 | capture `place-prayer-time`, `place-prayer-time-2`, `place-prayer-time-3`, `place-prayer-time-auto` | pass |
| Prayer Time | table | light, 200% text | foldable-prayer-time-tabletop-light + spec Gap resolutions 10 and 11 + spec Type and measures, Color roles | capture `place-prayer-time`, `place-prayer-time-2`, `place-prayer-time-3`, `place-prayer-time-auto` | pass |
| Settings | book | light | foldable-settings-app-settings-light + spec Gap resolutions 9 | capture `place-settings`, `place-settings-app`, `place-settings-collections`, `place-settings-backup`, `place-settings-help`, `place-settings-about` | phone-3, fold-6 |
| Settings | book | dark | foldable-settings-app-settings-light + spec Gap resolutions 9 + spec Type and measures, Color roles | capture `place-settings`, `place-settings-app`, `place-settings-collections`, `place-settings-backup`, `place-settings-help`, `place-settings-about` | phone-3, fold-6 |
| Settings | book | light, 200% text | foldable-settings-app-settings-light + spec Gap resolutions 9 + spec Type and measures, Color roles | capture `place-settings`, `place-settings-app`, `place-settings-collections`, `place-settings-backup`, `place-settings-help`, `place-settings-about` | phone-3, phone-12, fold-6 |
| Settings | table | light | foldable-settings-app-settings-light + spec Gap resolutions 9 | capture `place-settings`, `place-settings-app`, `place-settings-collections`, `place-settings-backup`, `place-settings-help`, `place-settings-about` | phone-3, fold-6 |
| Settings | table | dark | foldable-settings-app-settings-light + spec Gap resolutions 9 + spec Type and measures, Color roles | capture `place-settings`, `place-settings-app`, `place-settings-collections`, `place-settings-backup`, `place-settings-help`, `place-settings-about` | phone-3, fold-6 |
| Settings | table | light, 200% text | foldable-settings-app-settings-light + spec Gap resolutions 9 + spec Type and measures, Color roles | capture `place-settings`, `place-settings-app`, `place-settings-collections`, `place-settings-backup`, `place-settings-help`, `place-settings-about` | phone-3, phone-12, fold-6 |
| Collections with a collection | book | light | foldable-collection-card-light + spec Gap resolutions 8 and 9 | capture `place-collections`, `place-collection` | tab-3 |
| Collections with a collection | book | dark | foldable-collection-card-dark + spec Gap resolutions 8 and 9 | capture `place-collections`, `place-collection` | tab-3 |
| Collections with a collection | book | light, 200% text | foldable-collection-card-light + spec Gap resolutions 8 and 9 + spec Type and measures, Color roles | capture `place-collections`, `place-collection` | tab-3 |
| Collections with a collection | table | light | foldable-collection-card-light + spec Gap resolutions 8 and 9 | capture `place-collections`, `place-collection` | tab-3, fold-1 |
| Collections with a collection | table | dark | foldable-collection-card-dark + spec Gap resolutions 8 and 9 | capture `place-collections`, `place-collection` | tab-3, fold-1 |
| Collections with a collection | table | light, 200% text | foldable-collection-card-light + spec Gap resolutions 8 and 9 + spec Type and measures, Color roles | capture `place-collections`, `place-collection` | tab-3, fold-1 |
| A collection with a card | book | light | foldable-collection-card-light + spec Gap resolutions 8 and 9 | capture `place-card`, `place-card-back`, `place-card-back-2` | phone-3 |
| A collection with a card | book | dark | foldable-collection-card-dark + spec Gap resolutions 8 and 9 | capture `place-card`, `place-card-back`, `place-card-back-2` | phone-3 |
| A collection with a card | book | light, 200% text | foldable-collection-card-light + spec Gap resolutions 8 and 9 + spec Type and measures, Color roles | capture `place-card`, `place-card-back`, `place-card-back-2` | phone-3 |
| A collection with a card | table | light | foldable-collection-card-light + spec Gap resolutions 8 and 9 | capture `place-card`, `place-card-back`, `place-card-back-2` | phone-3, fold-1 |
| A collection with a card | table | dark | foldable-collection-card-dark + spec Gap resolutions 8 and 9 | capture `place-card`, `place-card-back`, `place-card-back-2` | phone-3, fold-1 |
| A collection with a card | table | light, 200% text | foldable-collection-card-light + spec Gap resolutions 8 and 9 + spec Type and measures, Color roles | capture `place-card`, `place-card-back`, `place-card-back-2` | phone-3, fold-1 |
| Prayers with a prayer | book | light | foldable-prayers-prayer-light + spec Gap resolutions 8 and 9 | capture `place-prayers`, `place-prayer` | phone-3, phone-7 |
| Prayers with a prayer | book | dark | foldable-prayers-prayer-light + spec Gap resolutions 8 and 9 + spec Type and measures, Color roles | capture `place-prayers`, `place-prayer` | phone-3, phone-7 |
| Prayers with a prayer | book | light, 200% text | foldable-prayers-prayer-light + spec Gap resolutions 8 and 9 + spec Type and measures, Color roles | capture `place-prayers`, `place-prayer` | phone-1, phone-3, phone-7, phone-13 |
| Prayers with a prayer | table | light | foldable-prayers-prayer-light + spec Gap resolutions 8 and 9 | capture `place-prayers`, `place-prayer` | phone-7 |
| Prayers with a prayer | table | dark | foldable-prayers-prayer-light + spec Gap resolutions 8 and 9 + spec Type and measures, Color roles | capture `place-prayers`, `place-prayer` | phone-7 |
| Prayers with a prayer | table | light, 200% text | foldable-prayers-prayer-light + spec Gap resolutions 8 and 9 + spec Type and measures, Color roles | capture `place-prayers`, `place-prayer` | phone-1, phone-7, phone-13 |
| Tags with a tag's prayers | book | light | foldable-tags-tag-light + spec Gap resolutions 8 and 9 | capture `place-tags`, `place-tag`, `place-tag-prayer` | phone-3, phone-7 |
| Tags with a tag's prayers | book | dark | foldable-tags-tag-light + spec Gap resolutions 8 and 9 + spec Type and measures, Color roles | capture `place-tags`, `place-tag`, `place-tag-prayer` | phone-3, phone-7 |
| Tags with a tag's prayers | book | light, 200% text | foldable-tags-tag-light + spec Gap resolutions 8 and 9 + spec Type and measures, Color roles | capture `place-tags`, `place-tag`, `place-tag-prayer` | phone-1, phone-3, phone-7, phone-13 |
| Tags with a tag's prayers | table | light | foldable-tags-tag-light + spec Gap resolutions 8 and 9 | capture `place-tags`, `place-tag`, `place-tag-prayer` | phone-7 |
| Tags with a tag's prayers | table | dark | foldable-tags-tag-light + spec Gap resolutions 8 and 9 + spec Type and measures, Color roles | capture `place-tags`, `place-tag`, `place-tag-prayer` | phone-7 |
| Tags with a tag's prayers | table | light, 200% text | foldable-tags-tag-light + spec Gap resolutions 8 and 9 + spec Type and measures, Color roles | capture `place-tags`, `place-tag`, `place-tag-prayer` | phone-1, phone-7, phone-13 |

### Foldable: sheets, dialogs, menus and messages, half-folded, light

Where a file shows the phone, the row was compared with its parts, and the placing with spec Gap resolutions 3 and 8 to 10.

| Opens from | What | Posture | Compared with | How it was checked | Result |
| --- | --- | --- | --- | --- | --- |
| Prayer Time (Home) | What to pray sheet | book | phone-scope-sheet-light | capture `scope-sheet` | fold-4 |
| Prayer Time (Home) | What to pray sheet | table | phone-scope-sheet-light | capture `scope-sheet` | fold-4 |
| Prayer Time (Home) | Choose Cards | book | phone-choose-cards-light | capture `choose-cards`, `choose-cards-none` | pass |
| Prayer Time (Home) | Choose Cards | table | phone-choose-cards-light | capture `choose-cards`, `choose-cards-none` | pass |
| Prayer Time (Home) | Choose Cards, empty search, keyboard up | book | phone-choose-cards-light | capture `choose-cards-no-results` | pass |
| Prayer Time (Home) | Choose Cards, empty search, keyboard up | table | phone-choose-cards-light | capture `choose-cards-no-results` | pass |
| Prayer Time (Home) | By Tags | book | Pattern to mirror, no file: ChooseTagsSheet | capture `by-tags`, `by-tags-none` | pass |
| Prayer Time (Home) | By Tags | table | Pattern to mirror, no file: ChooseTagsSheet | capture `by-tags`, `by-tags-none` | pass |
| Prayer Time (Home) | By Collection | book | Pattern to mirror, no file: ChooseCollectionSheet | capture `by-collection`, `by-collection-none` | pass |
| Prayer Time (Home) | By Collection | table | Pattern to mirror, no file: ChooseCollectionSheet | capture `by-collection`, `by-collection-none` | pass |
| Prayer Time | Cards sheet | book | Pattern to mirror, no file: SessionCardsSheet (iOS 2.0.1 issue #755) | capture `prayer-time-cards-sheet` | phone-2, fold-4 |
| Prayer Time | Cards sheet | table | Pattern to mirror, no file: SessionCardsSheet (iOS 2.0.1 issue #755) | capture `prayer-time-cards-sheet` | phone-2, fold-4 |
| Prayer Time | Auto Advance menu | book | Pattern to mirror, no file: PrayerTime | capture `prayer-time-auto-menu` | phone-1 |
| Prayer Time | Auto Advance menu | table | Pattern to mirror, no file: PrayerTime | capture `prayer-time-auto-menu` | phone-1 |
| Prayer Time | More options menu of a prayer | book | Pattern to mirror, no file: PrayerTime (iOS 2.0.1 issue #756) | capture `prayer-time-prayer-menu` | phone-1 |
| Prayer Time | More options menu of a prayer | table | Pattern to mirror, no file: PrayerTime (iOS 2.0.1 issue #756) | capture `prayer-time-prayer-menu` | phone-1 |
| Prayer Time | Snackbar: marked as answered | book | phone-prayer-time-answered-auto-light | capture `prayer-time-answered` | phone-3 |
| Prayer Time | Snackbar: marked as answered | table | phone-prayer-time-answered-auto-light | capture `prayer-time-answered` | pass |
| Prayer Time | Finished | book | phone-prayer-time-finished-light + spec Gap resolutions 10 | capture `prayer-time-finished` | phone-3 |
| Prayer Time | Finished | table | phone-prayer-time-finished-light + spec Gap resolutions 10 | capture `prayer-time-finished` | phone-3 |
| Home | Quick Add | book | phone-quick-add-light | capture `quick-add`, `quick-add-empty`, `quick-add-two`, `quick-add-two-2` | phone-3 |
| Home | Quick Add | table | phone-quick-add-light | capture `quick-add`, `quick-add-empty`, `quick-add-two`, `quick-add-two-2` | pass |
| Home | Quick Add, keyboard up | book | phone-quick-add-light | capture `quick-add-keyboard` | pass |
| Home | Quick Add, keyboard up | table | phone-quick-add-light | capture `quick-add-keyboard` | pass |
| Home | Quick Add, New Card | book | phone-quick-add-light | capture `quick-add-new-card` | phone-3 |
| Home | Quick Add, New Card | table | phone-quick-add-light | capture `quick-add-new-card` | pass |
| Home | Select Card | book | Pattern to mirror, no file: CardPickerView | capture `card-picker`, `card-picker-2` | phone-2, tab-2 |
| Home | Select Card | table | Pattern to mirror, no file: CardPickerView | capture `card-picker`, `card-picker-2` | phone-2 |
| Home | Select Card, empty search, keyboard up | book | Pattern to mirror, no file: CardPickerView | capture `card-picker-no-results` | tab-2 |
| Home | Select Card, empty search, keyboard up | table | Pattern to mirror, no file: CardPickerView | capture `card-picker-no-results` | tab-2 |
| Home | Discard changes | book | Pattern to mirror, no file: editors | capture `discard-dialog` | pass |
| Home | Discard changes | table | Pattern to mirror, no file: editors | capture `discard-dialog` | pass |
| Home | Confirm Import | book | Pattern to mirror, no file: Import | capture `confirm-import`, `confirm-import-2`, `confirm-import-existing` | phone-3 |
| Home | Confirm Import | table | Pattern to mirror, no file: Import | capture `confirm-import`, `confirm-import-2`, `confirm-import-existing` | pass |
| Home | Confirm Import, keyboard up | book | Pattern to mirror, no file: Import | capture `keyboard-confirm-import`, `keyboard-confirm-import-details` | pass |
| Home | Confirm Import, keyboard up | table | Pattern to mirror, no file: Import | capture `keyboard-confirm-import`, `keyboard-confirm-import-details` | pass |
| Settings | Restore Backup? | book | Pattern to mirror, no file: Backup | capture `restore-confirm-dialog` | fold-5 |
| Settings | Restore Backup? | table | Pattern to mirror, no file: Backup | capture `restore-confirm-dialog` | pass |
| Settings | Default Reminder Time, time picker | book | spec Type and measures, Color roles | capture `default-time-picker`, `time-picker-keyboard` | phone-4 |
| Settings | Default Reminder Time, time picker | table | spec Type and measures, Color roles | capture `default-time-picker`, `time-picker-keyboard` | phone-4 |
| Settings | Collection row menu | book | Pattern to mirror, no file: Collections | capture `settings-collections-menu` | pass |
| Settings | Collection row menu | table | Pattern to mirror, no file: Collections | capture `settings-collections-menu` | pass |
| Settings | Edit Collection | book | Pattern to mirror, no file: Collections | capture `settings-collections-edit` | phone-6 |
| Settings | Edit Collection | table | Pattern to mirror, no file: Collections | capture `settings-collections-edit` | phone-6 |
| Collections | Add menu | book | Pattern to mirror, no file: Cards | capture `collections-add-menu` | fold-2 |
| Collections | Add menu | table | Pattern to mirror, no file: Cards | capture `collections-add-menu` | pass |
| Collections | Filter sheet | book | Pattern to mirror, no file: Tags | capture `tag-filter-sheet`, `tag-filter-sheet-chosen` | fold-4 |
| Collections | Filter sheet | table | Pattern to mirror, no file: Tags | capture `tag-filter-sheet`, `tag-filter-sheet-chosen` | fold-4 |
| Collections | Empty filter | book | Pattern to mirror, no file: Cards | capture `collections-filtered`, `collections-no-match` | pass |
| Collections | Empty filter | table | Pattern to mirror, no file: Cards | capture `collections-filtered`, `collections-no-match` | pass |
| Collections | Search results, keyboard up | book | Pattern to mirror, no file: Cards | capture `collections-search` | phone-2 |
| Collections | Search results, keyboard up | table | Pattern to mirror, no file: Cards | capture `collections-search` | phone-2, fold-3 |
| Collections | Empty search, keyboard up | book | Pattern to mirror, no file: Cards | capture `collections-no-results` | pass |
| Collections | Empty search, keyboard up | table | Pattern to mirror, no file: Cards | capture `collections-no-results` | fold-3 |
| Collections | New Collection | book | Pattern to mirror, no file: Collections | capture `collection-editor-new`, `collection-editor-protect` | pass |
| Collections | New Collection | table | Pattern to mirror, no file: Collections | capture `collection-editor-new`, `collection-editor-protect` | pass |
| Collections | Duplicate Collection Name | book | Pattern to mirror, no file: Collections | capture `collection-duplicate-dialog` | fold-5 |
| Collections | Duplicate Collection Name | table | Pattern to mirror, no file: Collections | capture `collection-duplicate-dialog` | pass |
| Collections | Tip: Create Your First Prayer Card | book | Pattern to mirror, no file: Onboarding | capture `tip-add-card` | tab-3, fold-2 |
| Collections | Tip: Create Your First Prayer Card | table | Pattern to mirror, no file: Onboarding | capture `tip-add-card` | tab-3 |
| Collections | Tip: Collections | book | Pattern to mirror, no file: Cards | capture `tip-after-card` | fold-2 |
| Collections | Tip: Collections | table | Pattern to mirror, no file: Cards | capture `tip-after-card` | pass |
| Collections | Set PIN, also keyboard up | book | Pattern to mirror, no file: Confidential | capture `set-pin`, `set-pin-keyboard-up`, `set-pin-mismatch` | pass |
| Collections | Set PIN, also keyboard up | table | Pattern to mirror, no file: Confidential | capture `set-pin`, `set-pin-keyboard-up`, `set-pin-mismatch` | pass |
| Collections | Enter PIN, also keyboard up | book | Pattern to mirror, no file: Confidential | capture `enter-pin`, `enter-pin-keyboard`, `enter-pin-wrong` | pass |
| Collections | Enter PIN, also keyboard up | table | Pattern to mirror, no file: Confidential | capture `enter-pin`, `enter-pin-keyboard`, `enter-pin-wrong` | pass |
| Collections | Snackbar after unlocking | book | spec Gap resolutions 9 | capture `collections-unlocked` | pass |
| Collections | Snackbar after unlocking | table | spec Gap resolutions 9 | capture `collections-unlocked` | pass |
| Collections | Snackbar | book | spec Gap resolutions 9 | capture `snackbar-collections` | pass |
| Collections | Snackbar | table | spec Gap resolutions 9 | capture `snackbar-collections` | pass |
| A collection | Collection menu | book | Pattern to mirror, no file: Cards | capture `collection-menu` | pass |
| A collection | Collection menu | table | Pattern to mirror, no file: Cards | capture `collection-menu` | pass |
| A collection | Edit Collection, keyboard up | book | Pattern to mirror, no file: Collections | capture `collection-editor`, `keyboard-collection-editor` | phone-6 |
| A collection | Edit Collection, keyboard up | table | Pattern to mirror, no file: Collections | capture `collection-editor`, `keyboard-collection-editor` | phone-6 |
| A collection | Delete collection dialog | book | Pattern to mirror, no file: Cards | capture `delete-collection-dialog` | pass |
| A collection | Delete collection dialog | table | Pattern to mirror, no file: Cards | capture `delete-collection-dialog` | pass |
| A collection | Select Cards and its menu | book | phone-collection-select-light | capture `collection-select`, `collection-select-menu` | pass |
| A collection | Select Cards and its menu | table | phone-collection-select-light | capture `collection-select`, `collection-select-menu` | pass |
| A collection | Merge Cards, keyboard up | book | Pattern to mirror, no file: Cards (iOS 2.0.1 issue #759) | capture `merge-cards`, `merge-empty`, `keyboard-merge` | pass |
| A collection | Merge Cards, keyboard up | table | Pattern to mirror, no file: Cards (iOS 2.0.1 issue #759) | capture `merge-cards`, `merge-empty`, `keyboard-merge` | pass |
| A collection | Move To sheet | book | Pattern to mirror, no file: Cards | capture `move-to-sheet` | fold-4 |
| A collection | Move To sheet | table | Pattern to mirror, no file: Cards | capture `move-to-sheet` | fold-4 |
| A collection | Delete cards dialog | book | Pattern to mirror, no file: Cards | capture `delete-cards-dialog` | pass |
| A collection | Delete cards dialog | table | Pattern to mirror, no file: Cards | capture `delete-cards-dialog` | pass |
| A collection | New Card | book | Pattern to mirror, no file: Cards | capture `card-editor-new`, `card-editor-protection` | phone-3 |
| A collection | New Card | table | Pattern to mirror, no file: Cards | capture `card-editor-new`, `card-editor-protection` | pass |
| A collection | New Card, keyboard up | book | Pattern to mirror, no file: Cards | capture `card-editor-new-keyboard` | phone-3 |
| A collection | New Card, keyboard up | table | Pattern to mirror, no file: Cards | capture `card-editor-new-keyboard` | pass |
| Home | Collection field menu of Quick Add, New Card | book | Pattern to mirror, no file: Cards | capture `collection-field-menu` | phone-1 |
| Home | Collection field menu of Quick Add, New Card | table | Pattern to mirror, no file: Cards | capture `collection-field-menu` | phone-1 |
| A collection | Snackbars: archived, moved | book | spec Gap resolutions 9 | capture `snackbar-archived`, `snackbar-moved` | pass |
| A collection | Snackbars: archived, moved | table | spec Gap resolutions 9 | capture `snackbar-archived`, `snackbar-moved` | pass |
| A card | Card menu | book | Pattern to mirror, no file: Cards | capture `card-menu` | pass |
| A card | Card menu | table | Pattern to mirror, no file: Cards | capture `card-menu` | fold-2 |
| A card | Archived card menu | book | Pattern to mirror, no file: Cards | capture `archived-card-menu` | pass |
| A card | Archived card menu | table | Pattern to mirror, no file: Cards | capture `archived-card-menu` | fold-2 |
| A card | Prayer row menu | book | spec Gap resolutions 6 | capture `card-prayer-menu` | phone-1 |
| A card | Prayer row menu | table | spec Gap resolutions 6 | capture `card-prayer-menu` | phone-1, fold-2 |
| A card | Delete card dialog | book | Pattern to mirror, no file: Cards | capture `delete-card-dialog` | pass |
| A card | Delete card dialog | table | Pattern to mirror, no file: Cards | capture `delete-card-dialog` | pass |
| A card | Move To sheet | book | Pattern to mirror, no file: Cards | capture `card-move-to` | fold-4 |
| A card | Move To sheet | table | Pattern to mirror, no file: Cards | capture `card-move-to` | fold-4 |
| Prayers | New Prayer | book | phone-new-prayer-light | capture `prayer-editor-new-empty`, `prayer-editor-reminder`, `prayer-editor-reminder-2`, `prayer-editor-weekly` | phone-3 |
| Prayers | New Prayer | table | phone-new-prayer-light | capture `prayer-editor-new-empty`, `prayer-editor-reminder`, `prayer-editor-reminder-2`, `prayer-editor-weekly` | pass |
| Prayers | New Prayer, keyboard up | book | phone-new-prayer-light | capture `prayer-editor-keyboard` | pass |
| Prayers | New Prayer, keyboard up | table | phone-new-prayer-light | capture `prayer-editor-keyboard` | pass |
| Prayers | Repeat menu | book | Pattern to mirror, no file: Prayers | capture `prayer-editor-repeat-menu` | pass |
| Prayers | Repeat menu | table | Pattern to mirror, no file: Prayers | capture `prayer-editor-repeat-menu` | fold-2 |
| Prayers | Time picker | book | spec Type and measures, Color roles | capture `time-picker` | phone-4 |
| Prayers | Time picker | table | spec Type and measures, Color roles | capture `time-picker` | phone-4 |
| Prayers | Date picker | book | spec Type and measures, Color roles | capture `date-picker` | pass |
| Prayers | Date picker | table | spec Type and measures, Color roles | capture `date-picker` | pass |
| Prayers | Day of Month | book | Pattern to mirror, no file: Prayers | capture `day-of-month-picker` | pass |
| Prayers | Day of Month | table | Pattern to mirror, no file: Prayers | capture `day-of-month-picker` | fold-2 |
| Prayers | Reminder dialog | book | Pattern to mirror, no file: Prayers | capture `reminder-past-dialog` | pass |
| Prayers | Reminder dialog | table | Pattern to mirror, no file: Prayers | capture `reminder-past-dialog` | pass |
| A card | Tip: Add a Prayer | book | Pattern to mirror, no file: Onboarding | capture `tip-new-prayer` | pass |
| A card | Tip: Add a Prayer | table | Pattern to mirror, no file: Onboarding | capture `tip-new-prayer` | fold-2 |
| A card | Snackbar | book | spec Gap resolutions 9 | capture `snackbar-card` | phone-3 |
| A card | Snackbar | table | spec Gap resolutions 9 | capture `snackbar-card` | phone-3 |
| Prayers | Prayer row menu | book | spec Gap resolutions 6 | capture `prayer-row-menu` | phone-1, phone-7 |
| Prayers | Prayer row menu | table | spec Gap resolutions 6 | capture `prayer-row-menu` | phone-1, phone-7 |
| Prayers | Delete prayer dialog | book | Pattern to mirror, no file: Prayers | capture `delete-prayer-dialog`, `prayer-delete-dialog` | fold-5 |
| Prayers | Delete prayer dialog | table | Pattern to mirror, no file: Prayers | capture `delete-prayer-dialog`, `prayer-delete-dialog` | pass |
| Prayers | Empty search, keyboard up | book | phone-prayers-light + spec Gap resolutions 8 and 9 | capture `prayers-search`, `prayers-no-results` | phone-7 |
| Prayers | Empty search, keyboard up | table | phone-prayers-light + spec Gap resolutions 8 and 9 | capture `prayers-search`, `prayers-no-results` | phone-7 |
| Prayers | Empty filter | book | phone-prayers-light + spec Gap resolutions 8 and 9 | capture `prayers-no-match` | phone-7 |
| Prayers | Empty filter | table | phone-prayers-light + spec Gap resolutions 8 and 9 | capture `prayers-no-match` | phone-7 |
| Prayers | Snackbar | book | spec Gap resolutions 9 | capture `snackbar-prayers` | phone-7 |
| Prayers | Snackbar | table | spec Gap resolutions 9 | capture `snackbar-prayers` | phone-7 |
| A card | Edit Prayer | book | phone-new-prayer-light | capture `prayer-editor`, `prayer-editor-answered` | pass |
| A card | Edit Prayer | table | phone-new-prayer-light | capture `prayer-editor`, `prayer-editor-answered` | pass |
| A card | Tag picker | book | Pattern to mirror, no file: Tags | capture `tag-picker`, `tag-picker-create` | tab-2 |
| A card | Tag picker | table | Pattern to mirror, no file: Tags | capture `tag-picker`, `tag-picker-create` | tab-2 |
| Tags | Tag row menu | book | spec Gap resolutions 6 | capture `tag-row-menu` | pass |
| Tags | Tag row menu | table | spec Gap resolutions 6 | capture `tag-row-menu` | fold-2 |
| Tags | Tag menu | book | Pattern to mirror, no file: Tags | capture `tag-menu` | pass |
| Tags | Tag menu | table | Pattern to mirror, no file: Tags | capture `tag-menu` | pass |
| Tags | Delete tag dialog | book | Pattern to mirror, no file: Tags | capture `delete-tag-dialog` | pass |
| Tags | Delete tag dialog | table | Pattern to mirror, no file: Tags | capture `delete-tag-dialog` | pass |
| Tags | New Tag, Edit Tag, keyboard up | book | Pattern to mirror, no file: Tags | capture `tag-editor-new`, `tag-editor`, `keyboard-tag-editor` | phone-6 |
| Tags | New Tag, Edit Tag, keyboard up | table | Pattern to mirror, no file: Tags | capture `tag-editor-new`, `tag-editor`, `keyboard-tag-editor` | phone-6 |
| Tags | Duplicate Tag Name | book | Pattern to mirror, no file: Tags | capture `tag-duplicate-dialog` | fold-5 |
| Tags | Duplicate Tag Name | table | Pattern to mirror, no file: Tags | capture `tag-duplicate-dialog` | pass |
| Tags | Custom color dialog | book | Pattern to mirror, no file: Tags (color dialog) | capture `custom-color-dialog` | fold-5 |
| Tags | Custom color dialog | table | Pattern to mirror, no file: Tags (color dialog) | capture `custom-color-dialog` | pass |
| Tags | Custom color dialog, keyboard up | book | Pattern to mirror, no file: Tags (color dialog) | capture `keyboard-custom-color`, `keyboard-custom-color-scrolled` | tab-4 |
| Tags | Custom color dialog, keyboard up | table | Pattern to mirror, no file: Tags (color dialog) | capture `keyboard-custom-color`, `keyboard-custom-color-scrolled` | pass |
| Tags | Delete color: menu and sheet | book | Pattern to mirror, no file: Tags | capture `swatch-menu`, `delete-color-dialog` | fold-4 |
| Tags | Delete color: menu and sheet | table | Pattern to mirror, no file: Tags | capture `swatch-menu`, `delete-color-dialog` | fold-2, fold-4 |
| Tags | A tag's empty search, keyboard up | book | phone-tag-light + spec Gap resolutions 8 and 9 | capture `tag-no-results` | phone-7 |
| Tags | A tag's empty search, keyboard up | table | phone-tag-light + spec Gap resolutions 8 and 9 | capture `tag-no-results` | phone-7, fold-3 |
| Tags | Snackbars | book | spec Gap resolutions 9 | capture `snackbar-tags`, `snackbar-tag` | phone-7 |
| Tags | Snackbars | table | spec Gap resolutions 9 | capture `snackbar-tags`, `snackbar-tag` | phone-7 |
| Prayer Time | Couldn't Record Prayer dialog | book | Pattern to mirror, no file: PrayerTime | code only: `prayertime/PrayerSessionView.kt`, `AdaptiveDialog.kt` | pass |
| Prayer Time | Couldn't Record Prayer dialog | table | Pattern to mirror, no file: PrayerTime | code only: `prayertime/PrayerSessionView.kt`, `AdaptiveDialog.kt` | pass |
| Settings | Backup failed dialog | book | Pattern to mirror, no file: Backup | code only: `backup/BackupRestoreView.kt`, `collections/CollectionDeleteFlow.kt`, `AdaptiveDialog.kt` | pass |
| Settings | Backup failed dialog | table | Pattern to mirror, no file: Backup | code only: `backup/BackupRestoreView.kt`, `collections/CollectionDeleteFlow.kt`, `AdaptiveDialog.kt` | pass |
| A collection with a card | Couldn't Update Card dialog | book | Pattern to mirror, no file: Cards | code only: `cards/CardDetailScreen.kt`, `collections/CollectionDeleteFlow.kt`, `AdaptiveDialog.kt` | pass |
| A collection with a card | Couldn't Update Card dialog | table | Pattern to mirror, no file: Cards | code only: `cards/CardDetailScreen.kt`, `collections/CollectionDeleteFlow.kt`, `AdaptiveDialog.kt` | pass |
| A collection | Couldn't Update Cards dialog | book | Pattern to mirror, no file: Cards | code only: `cards/CollectionCardsView.kt`, `collections/CollectionDeleteFlow.kt`, `AdaptiveDialog.kt` | pass |
| A collection | Couldn't Update Cards dialog | table | Pattern to mirror, no file: Cards | code only: `cards/CollectionCardsView.kt`, `collections/CollectionDeleteFlow.kt`, `AdaptiveDialog.kt` | pass |
| A collection | Couldn't Merge Cards dialog | book | Pattern to mirror, no file: Cards | code only: `cards/CollectionCardsView.kt`, `collections/CollectionDeleteFlow.kt`, `AdaptiveDialog.kt` | pass |
| A collection | Couldn't Merge Cards dialog | table | Pattern to mirror, no file: Cards | code only: `cards/CollectionCardsView.kt`, `collections/CollectionDeleteFlow.kt`, `AdaptiveDialog.kt` | pass |
| Prayers | Couldn't Update Prayer dialog | book | Pattern to mirror, no file: Prayers | code only: `prayers/PrayersScreen.kt`, `prayers/PrayerDetailScreen.kt`, `home/HomeListScreen.kt`, `tags/TagPrayersScreen.kt`, `collections/CollectionDeleteFlow.kt`, `AdaptiveDialog.kt` | pass |
| Prayers | Couldn't Update Prayer dialog | table | Pattern to mirror, no file: Prayers | code only: `prayers/PrayersScreen.kt`, `prayers/PrayerDetailScreen.kt`, `home/HomeListScreen.kt`, `tags/TagPrayersScreen.kt`, `collections/CollectionDeleteFlow.kt`, `AdaptiveDialog.kt` | pass |
| Quick Add and editors | Couldn't Save dialog | book | Pattern to mirror, no file: editors | code only: `prayers/QuickAddView.kt`, `cards/CardEditorScreen.kt`, `collections/CollectionEditorScreen.kt`, `prayers/PrayerEditorScreen.kt`, `tags/TagEditorScreen.kt`, `collections/CollectionDeleteFlow.kt`, `AdaptiveDialog.kt` | pass |
| Quick Add and editors | Couldn't Save dialog | table | Pattern to mirror, no file: editors | code only: `prayers/QuickAddView.kt`, `cards/CardEditorScreen.kt`, `collections/CollectionEditorScreen.kt`, `prayers/PrayerEditorScreen.kt`, `tags/TagEditorScreen.kt`, `collections/CollectionDeleteFlow.kt`, `AdaptiveDialog.kt` | pass |
| Quick Add | Can't Load Cards dialog | book | Pattern to mirror, no file: QuickAdd | code only: `prayers/QuickAddView.kt`, `collections/CollectionDeleteFlow.kt`, `AdaptiveDialog.kt` | pass |
| Quick Add | Can't Load Cards dialog | table | Pattern to mirror, no file: QuickAdd | code only: `prayers/QuickAddView.kt`, `collections/CollectionDeleteFlow.kt`, `AdaptiveDialog.kt` | pass |
| Collections and Tags | Couldn't Delete dialog | book | Pattern to mirror, no file: editors | code only: `collections/CollectionDeleteFlow.kt`, `tags/TagEditorScreen.kt`, `AdaptiveDialog.kt` | pass |
| Collections and Tags | Couldn't Delete dialog | table | Pattern to mirror, no file: editors | code only: `collections/CollectionDeleteFlow.kt`, `tags/TagEditorScreen.kt`, `AdaptiveDialog.kt` | pass |
| Tags | Couldn't Delete Tag dialog | book | Pattern to mirror, no file: Tags | code only: `tags/TagsScreen.kt`, `tags/TagPrayersScreen.kt`, `collections/CollectionDeleteFlow.kt`, `AdaptiveDialog.kt` | pass |
| Tags | Couldn't Delete Tag dialog | table | Pattern to mirror, no file: Tags | code only: `tags/TagsScreen.kt`, `tags/TagPrayersScreen.kt`, `collections/CollectionDeleteFlow.kt`, `AdaptiveDialog.kt` | pass |
| Prayer Time | Couldn't Mark Answered dialog | book | Pattern to mirror, no file: PrayerTime | code only: `prayertime/PrayerSessionView.kt`, `collections/CollectionDeleteFlow.kt`, `AdaptiveDialog.kt` | pass |
| Prayer Time | Couldn't Mark Answered dialog | table | Pattern to mirror, no file: PrayerTime | code only: `prayertime/PrayerSessionView.kt`, `collections/CollectionDeleteFlow.kt`, `AdaptiveDialog.kt` | pass |
| A collection with a card | Couldn't Share dialog | book | Pattern to mirror, no file: Sharing | code only: `sharing/ShareSheet.kt`, `collections/CollectionDeleteFlow.kt`, `AdaptiveDialog.kt` | pass |
| A collection with a card | Couldn't Share dialog | table | Pattern to mirror, no file: Sharing | code only: `sharing/ShareSheet.kt`, `collections/CollectionDeleteFlow.kt`, `AdaptiveDialog.kt` | pass |

### Foldable: required states, light

Two panes show on Cards, Prayers, Tags and Settings. The marked row of each is in the rows named `selected in two-pane list`.

| Screen | State | Posture | Compared with | How it was checked | Result |
| --- | --- | --- | --- | --- | --- |
| Home | empty | flat | foldable-home-light | capture `home-empty`, `home-no-active` | phone-3 |
| Home | error | flat | foldable-home-light | capture `error-home` | pass |
| Home | pressed | flat | foldable-home-light | capture `pressed-button` | phone-3 |
| Home | focused | flat | foldable-home-light | capture `focus-home` | phone-3 |
| Home | snackbar | flat | foldable-home-light | capture `snackbar-home` | phone-3 |
| Home | loading | flat | foldable-home-light | code only: `home/HomeView.kt`, `prayertime/PrayerTimeSheet.kt`; preview `LoadingHomePreview` | phone-3 |
| Choose Cards | empty search | flat | phone-choose-cards-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `choose-cards-no-results` | pass |
| Choose Cards | disabled (Start) | flat | phone-choose-cards-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `choose-cards-none` | pass |
| Choose Cards | error | flat | phone-choose-cards-light + spec Gap resolutions 3, 8, Type and measures, Color roles | code only: `prayertime/ChooseCardsSheet.kt`, `prayertime/ScopeLoader.kt`; preview `FailedChooseCardsPreview` | pass |
| Choose Cards | loading | flat | phone-choose-cards-light + spec Gap resolutions 3, 8, Type and measures, Color roles | code only: `prayertime/ChooseCardsSheet.kt`, `prayertime/ScopeLoader.kt`; preview `LoadingChooseCardsPreview` | pass |
| By Tags | disabled (Start) | flat | Pattern to mirror, no file: ChooseTagsSheet | capture `by-tags-none` | pass |
| By Collection | disabled (Start) | flat | Pattern to mirror, no file: ChooseCollectionSheet | capture `by-collection-none` | pass |
| Quick Add | keyboard up | flat | phone-quick-add-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `quick-add-keyboard` | phone-3 |
| Quick Add | disabled (Save) | flat | phone-quick-add-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `quick-add-empty` | phone-3 |
| Quick Add, New Card | keyboard up | flat | phone-quick-add-light + spec Gap resolutions 3, 8, Type and measures, Color roles | code only: `prayers/QuickAddView.kt`, `AdaptiveDialog.kt` | phone-3 |
| Select Card | empty search | flat | Pattern to mirror, no file: CardPickerView | capture `card-picker-no-results` | tab-2 |
| It's Been a While | empty | flat | Pattern to mirror, no file: Home | capture `empty-its` | pass |
| Unanswered | empty | flat | Pattern to mirror, no file: Home | capture `empty-unanswered` | pass |
| Active Cards | empty | flat | Pattern to mirror, no file: Home | capture `empty-active` | pass |
| Collections | selected in two-pane list | flat | foldable-collection-card-light (left pane before a card opens) | capture `collections`, `collection`, `panes-contrast-collections` | tab-3 |
| Collections | empty | flat | foldable-collection-card-light (left pane before a card opens) | capture `collections-empty` | pass |
| Collections | empty search | flat | foldable-collection-card-light (left pane before a card opens) | capture `collections-no-results` | pass |
| Collections | empty filter | flat | foldable-collection-card-light (left pane before a card opens) | capture `collections-no-match` | pass |
| Collections | keyboard up | flat | foldable-collection-card-light (left pane before a card opens) | capture `collections-search` | phone-2 |
| Collections | error | flat | foldable-collection-card-light (left pane before a card opens) | capture `error-collections` | pass |
| Collections | loading | flat | foldable-collection-card-light (left pane before a card opens) | code only: `cards/CardsView.kt`, `ListScaffold.kt`; preview `LoadingCardsPreview` | pass |
| Collections | locked | flat | foldable-collection-card-light (left pane before a card opens) | tree `protected-collections`, preview `LockedCollectionsPreview`, `HiddenCardResultsPreview` | pass |
| Collections | unlocked | flat | foldable-collection-card-light (left pane before a card opens) | capture `collections-unlocked`, preview `UnlockedCollectionsPreview` | pass |
| Collections | pressed | flat | foldable-collection-card-light (left pane before a card opens) | capture `pressed-row` | pass |
| Collections | focused | flat | foldable-collection-card-light (left pane before a card opens) | capture `focus-collections` | pass |
| Collections | snackbar | flat | foldable-collection-card-light (left pane before a card opens) | capture `snackbar-collections` | pass |
| Collection | selected card in two-pane list | flat | foldable-collection-card-light | capture `card`, `panes-contrast-card` | pass |
| Collection | empty | flat | foldable-collection-card-light | capture `archived-empty` | pass |
| Collection | error | flat | foldable-collection-card-light | code only: `cards/CollectionCardsView.kt`; preview `FailedCollectionPreview` | pass |
| Collection | loading | flat | foldable-collection-card-light | code only: `cards/CollectionCardsView.kt`; preview `LoadingCollectionPreview` | pass |
| Collection | locked | flat | foldable-collection-card-light | tree `protected-collection`, preview `FilledCollectionPreview`, `HiddenCollectionPreview` | pass |
| Collection | snackbar | flat | foldable-collection-card-light | capture `snackbar-moved`, `snackbar-archived` | pass |
| Merge Cards | keyboard up | flat | Pattern to mirror, no file: Cards (iOS 2.0.1 issue #759) | capture `keyboard-merge` | pass |
| Merge Cards | disabled (Merge) | flat | Pattern to mirror, no file: Cards (iOS 2.0.1 issue #759) | capture `merge-empty` | pass |
| Move To sheet | locked | flat | Pattern to mirror, no file: Cards | code only: `cards/MoveToCollectionSheet.kt`, `cards/CollectionNameLabel.kt`; preview `MoveToCollectionLockedPreview` | pass |
| New Collection, Edit Collection | keyboard up | flat | Pattern to mirror, no file: Collections | capture `keyboard-collection-editor` | phone-6 |
| New Collection, Edit Collection | disabled (Save) | flat | Pattern to mirror, no file: Collections | capture `collection-editor-new` | pass |
| New Collection, Edit Collection | locked | flat | Pattern to mirror, no file: Collections | capture `collection-editor-protect`, preview `ProtectedCollectionPreview` | phone-6 |
| Card | empty, disabled (Pray, Share) | flat | foldable-collection-card-light | capture `card-empty` | phone-3 |
| Card | error | flat | foldable-collection-card-light | code only: `cards/CardDetailScreen.kt`; preview `FailedCardPreview` | pass |
| Card | loading | flat | foldable-collection-card-light | code only: `cards/CardDetailScreen.kt`; preview `LoadingCardPreview` | pass |
| Card | locked | flat | foldable-collection-card-light | code only: `cards/CardDetailScreen.kt`, `cards/CardDetailModel.kt`, `prayertime/PrayerTimeStart.kt`; preview `HiddenCardPreview` | phone-3 |
| Card | snackbar | flat | foldable-collection-card-light | capture `snackbar-card` | phone-3 |
| New Card, Edit Card | keyboard up, disabled (Save) | flat | Pattern to mirror, no file: Cards | capture `card-editor-new-keyboard` | phone-3 |
| New Card, Edit Card | locked | flat | Pattern to mirror, no file: Cards | capture `card-editor-protection`, preview `HiddenCardEditorPreview` | phone-3 |
| Prayers | selected in two-pane list | flat | foldable-prayers-prayer-light | capture `panes-prayer`, `panes-contrast-prayer` | phone-7 |
| Prayers | empty | flat | foldable-prayers-prayer-light | capture `prayers-empty`, `prayers-no-active` | phone-7 |
| Prayers | empty search | flat | foldable-prayers-prayer-light | capture `prayers-no-results`, `panes-prayer-search-none` | phone-7 |
| Prayers | empty filter | flat | foldable-prayers-prayer-light | capture `prayers-no-match` | phone-7 |
| Prayers | keyboard up | flat | foldable-prayers-prayer-light | capture `prayers-search` | phone-7 |
| Prayers | error | flat | foldable-prayers-prayer-light | capture `error-prayers` | phone-7 |
| Prayers | loading | flat | foldable-prayers-prayer-light | code only: `ListScaffold.kt`, `prayers/PrayersScreen.kt`; preview `LoadingListPreview` | phone-7 |
| Prayers | pressed | flat | foldable-prayers-prayer-light | capture `pressed-prayers` | phone-7 |
| Prayers | focused | flat | foldable-prayers-prayer-light | capture `focus-prayers` | phone-1, phone-7 |
| Prayers | disabled (Pray) | flat | foldable-prayers-prayer-light | capture `prayers-answered` | phone-7 |
| Prayers | snackbar | flat | foldable-prayers-prayer-light | capture `snackbar-prayers` | phone-7 |
| Prayer | error | flat | foldable-prayers-prayer-light | code only: `prayers/PrayerDetailScreen.kt`; preview `MissingPrayerPreview` | pass |
| Prayer | loading | flat | foldable-prayers-prayer-light | code only: `prayers/PrayerDetailScreen.kt`; preview `LoadingPrayerPreview` | pass |
| Prayer | snackbar | flat | foldable-prayers-prayer-light | capture `prayer-answered-snackbar` | phone-3 |
| New Prayer, Edit Prayer | keyboard up | flat | phone-new-prayer-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-editor-keyboard` | phone-3 |
| New Prayer, Edit Prayer | disabled (Save) | flat | phone-new-prayer-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-editor-new-empty` | phone-3 |
| New Prayer, Edit Prayer | dialogs | flat | phone-new-prayer-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `reminder-past-dialog`, `discard-dialog` | pass |
| New Prayer, Edit Prayer | notifications refused | flat | phone-new-prayer-light + spec Gap resolutions 3, 8, Type and measures, Color roles | capture `prayer-editor-refused` | phone-3 |
| Time picker | keyboard up | flat | spec Type and measures, Color roles | capture `time-picker-keyboard` | phone-4 |
| Tag picker | empty search (Create) | flat | Pattern to mirror, no file: Tags | capture `tag-picker-create` | tab-2 |
| Tags | selected in two-pane list | flat | foldable-tags-tag-light | capture `tag`, `panes-contrast-tag` | pass |
| Tags | empty | flat | foldable-tags-tag-light | capture `tags-empty` | pass |
| Tags | error | flat | foldable-tags-tag-light | capture `error-tags` | pass |
| Tags | loading | flat | foldable-tags-tag-light | code only: `tags/TagsScreen.kt`; preview `LoadingTagsPreview` | pass |
| Tags | snackbar | flat | foldable-tags-tag-light | capture `snackbar-tags` | pass |
| Tag | empty | flat | foldable-tags-tag-light | capture `tag-empty` | phone-7 |
| Tag | empty search, keyboard up | flat | foldable-tags-tag-light | capture `tag-no-results` | phone-7 |
| Tag | error | flat | foldable-tags-tag-light | code only: `tags/TagPrayersScreen.kt`; preview `FailedTagPrayersPreview` | phone-7 |
| Tag | loading | flat | foldable-tags-tag-light | code only: `tags/TagPrayersScreen.kt`; preview `LoadingTagPrayersPreview` | phone-7 |
| Tag | snackbar | flat | foldable-tags-tag-light | capture `snackbar-tag` | phone-7 |
| New Tag, Edit Tag | keyboard up | flat | Pattern to mirror, no file: Tags | capture `keyboard-tag-editor` | phone-6 |
| New Tag, Edit Tag | disabled (Save) | flat | Pattern to mirror, no file: Tags | capture `tag-editor-new` | pass |
| Custom color dialog | keyboard up | flat | Pattern to mirror, no file: Tags (color dialog) | capture `keyboard-custom-color`, `keyboard-custom-color-scrolled` | tab-4 |
| Prayer Time | disabled (Previous) | flat | foldable-prayer-time-light | capture `prayer-time-first` | phone-3 |
| Prayer Time | snackbar | flat | foldable-prayer-time-light | capture `prayer-time-answered` | phone-3 |
| Collections in Settings | empty | flat | Pattern to mirror, no file: Collections | capture `settings-collections-empty` | pass |
| Collections in Settings | error | flat | Pattern to mirror, no file: Collections | capture `error-settings-collections` | pass |
| Collections in Settings | loading | flat | Pattern to mirror, no file: Collections | code only: `collections/CollectionsView.kt`; preview `LoadingCollectionsPreview` | pass |
| App Settings | notifications refused | flat | foldable-settings-app-settings-light | capture `app-settings-refused` | fold-6 |
| Backup & Restore | loading | flat | Pattern to mirror, no file: Backup | code only: `backup/BackupRestoreView.kt`, `backup/RestoreSection.kt`; preview `BackupRestoreCheckingPreview` | phone-3 |
| Backup & Restore | error | flat | Pattern to mirror, no file: Backup | capture `restore-failed`, preview `InvalidBackupPreview`, `GeneralFailurePreview` | pass |
| Backup & Restore | dialogs | flat | Pattern to mirror, no file: Backup | capture `restore-confirm-dialog`, `restore-complete`, preview `EverythingPreview`, `ProtectedCardsLeftOutPreview`, `ProtectedCardsNotAddedPreview` | pass |
| Protect Backup | keyboard up | flat | phone-protect-backup-light + spec Gap resolutions 3, 8, Type and measures, Color roles | code only: `backup/PassphraseSheet.kt`, `EditorScaffold.kt`, `AdaptiveDialog.kt`; tree `protected-passphrase-keyboard` | pass |
| Protect Backup | error, hidden | flat | phone-protect-backup-light + spec Gap resolutions 3, 8, Type and measures, Color roles | code only: `backup/PassphraseSheet.kt`; preview `ProtectBackupRefusedPreview`, `ProtectBackupHiddenPreview` | pass |
| Enter Passphrase | keyboard up | flat | phone-protect-backup-light + Pattern to mirror, no file: Backup + spec Gap resolutions 3, 8, Type and measures, Color roles | code only: `backup/PassphraseSheet.kt`, `EditorScaffold.kt`, `AdaptiveDialog.kt`; tree `enter-passphrase-keyboard` | pass |
| Enter Passphrase | error | flat | phone-protect-backup-light + Pattern to mirror, no file: Backup + spec Gap resolutions 3, 8, Type and measures, Color roles | tree `enter-passphrase-refused`, preview `EnterPassphraseRefusedPreview` | pass |
| Enter Passphrase | loading | flat | phone-protect-backup-light + Pattern to mirror, no file: Backup + spec Gap resolutions 3, 8, Type and measures, Color roles | code only: `backup/PassphraseSheet.kt`; preview `EnterPassphraseCheckingPreview` | pass |
| Set PIN | keyboard up | flat | Pattern to mirror, no file: Confidential | capture `set-pin-keyboard-up` | pass |
| Set PIN | disabled (Save) | flat | Pattern to mirror, no file: Confidential | capture `set-pin` | pass |
| Set PIN | error | flat | Pattern to mirror, no file: Confidential | capture `set-pin-mismatch`, preview `SetPinMismatchedPreview` | pass |
| Enter PIN | keyboard up | flat | Pattern to mirror, no file: Confidential | capture `enter-pin-keyboard` | pass |
| Enter PIN | error | flat | Pattern to mirror, no file: Confidential | capture `enter-pin-wrong`, preview `EnterPinWrongPreview`, `EnterPinLockedPreview` | pass |
| Confirm Import | keyboard up | flat | Pattern to mirror, no file: Import | capture `keyboard-confirm-import`, `keyboard-confirm-import-details` | phone-3 |
| Confirm Import | error | flat | Pattern to mirror, no file: Import | capture `import-error` | pass |

### Foldable: two panes, light

Compared with the foldable files, the iOS 2.0.0 split views and spec Gap resolutions 3, 8 and 9.

| Screen | State | Posture | Compared with | How it was checked | Result |
| --- | --- | --- | --- | --- | --- |
| Prayers | Nothing chosen: Select a Prayer | flat | foldable-prayers-prayer-light | capture `panes-prayer-first` | phone-7 |
| Prayers | Back from a page opened in the right pane returns in that pane | flat | foldable-prayers-prayer-light | capture `panes-prayer-card-link`, `panes-prayer-card-back`, `panes-prayer-tag-link` | pass |
| Prayers | Back from a prayer clears the right pane, then goes to Home | flat | foldable-prayers-prayer-light | capture `panes-prayer-back`, `panes-prayer-back-2` | pass |
| Prayers | The open prayer is answered: it leaves Active, its page stays | flat | foldable-prayers-prayer-light | capture `panes-prayer-answered` | pass |
| Prayers | The open prayer is deleted: Select a Prayer | flat | foldable-prayers-prayer-light | capture `panes-prayer-delete-dialog`, `panes-prayer-deleted` | pass |
| Prayers | Search with no results keeps the open prayer | flat | foldable-prayers-prayer-light | capture `panes-prayer-search-none` | phone-7 |
| Tags | Nothing chosen: Select a Tag | flat | foldable-tags-tag-light | capture `panes-tag-first` | pass |
| Tags | Tag, a prayer, back, back | flat | foldable-tags-tag-light | capture `panes-tag-prayer`, `panes-tag-prayer-back`, `panes-tag-back` | phone-7 |
| Cards | Card open beside its collection, then another card | flat | spec Gap resolutions 3, 8 and 9 | capture `panes-card-second` | phone-3 |
| Cards | Card, a prayer, back | flat | spec Gap resolutions 3, 8 and 9 | capture `panes-card-prayer`, `panes-card-prayer-back` | phone-3 |
| Cards | Back from a card to Collections, then to Home | flat | spec Gap resolutions 3, 8 and 9 | capture `panes-card-back`, `panes-card-back-2` | pass |
| Cards | Select Cards in the left pane beside an open card | flat | spec Gap resolutions 3, 8 and 9 | capture `panes-card-select`, `panes-card-select-back` | phone-3 |
| Rail | Tap the chosen tab again: its first screen | flat | spec Gap resolutions 3, 8 and 9 | capture `panes-rail-cards`, `panes-rail-cards-again` | pass |
| All four lists | Raised contrast: the marked row has an outline | flat | spec Gap resolutions 3, 8 and 9 | capture `panes-contrast-collections`, `panes-contrast-card`, `panes-contrast-prayer`, `panes-contrast-tag` | tab-3 on Collections |
| Settings | Opens with App Settings chosen | flat | foldable-settings-app-settings-light | capture `settings`, `app-settings` | fold-6 |
| Settings | Collections, Backup & Restore, Help, About in the right pane | flat | foldable-settings-app-settings-light | capture `settings-collections`, `backup`, `help`, `about` | phone-3 on Backup & Restore |

### Foldable: what stays when the posture changes, light

Each place was opened flat and then taken through these changes: flat to book, table, flat in landscape, flat, closed, book, flat, flat in landscape, table, book, closed, table, closed, flat. Compared with docs/plans/2.0.0-android-native-brief.md, State kept through every resize.

| Place | What has to stay | Result | Pictures in `changes/` |
| --- | --- | --- | --- |
| Home | Screen | pass | `home-02-book-table`, `home-05-flat-closed` |
| Prayers | Screen | pass | `prayers-02-book-table` |
| Prayers with a prayer | Open prayer and marked row | pass | `prayer-02-book-table`, `prayer-05-flat-closed` |
| Prayers, text in the search | Text and results | pass | `search-prayers-02-book-table` |
| Tags | Screen | pass | `tags-02-book-table` |
| Tags with a tag's prayers | Open tag and marked row | pass | `tag-02-book-table`, `tag-05-flat-closed` |
| Settings, App Settings, Help, Collections in Settings | Open page and marked row | pass | `settings-02-book-table`, `help-02-book-table`, `app-settings-02-book-table`, `settings-collections-02-book-table` |
| Edit Tag | Dialog and its text | pass | `edit-tag-02-book-table` |
| Quick Add with typed text | Dialog, text, focus and keyboard | pass | `quick-add-02-book-table`, `quick-add-05-flat-closed` |
| What to pray sheet | Sheet | pass | `scope-02-book-table` |
| Choose Cards with two cards checked | Page and checks | pass | `choose-cards-02-book-table`, `choose-cards-05-flat-closed` |
| Prayer Time started from Home | Card, place in the session | pass | `pray-from-home-02-book-table`, `pray-from-home-07-table-closed` |
| Collections | Open collection and marked row | fold-1 on every change to table, the other changes pass | `collections-02-book-table`, `collections-07-book-flat` |
| A collection | Open collection | fold-1 on every change to table, the other changes pass | `collection-02-book-table` |
| A collection with a card | Open card and marked card | fold-1 on every change to table, the other changes pass | `card-02-book-table`, `card-07-book-flat` |
| Select Cards with two cards | Selection | fold-1 on every change to table, the other changes pass | `select-cards-02-book-table`, `select-cards-07-book-flat` |
| New Prayer from a card with typed text | Text | fold-1 on the change from book to table, flat to book passes | `new-prayer-01-flat-book`, `new-prayer-02-book-table` |
| Delete collection dialog | Dialog | fold-1 on the change from book to table, flat to book passes | `delete-dialog-02-book-table` |
| Prayer Time started from a collection | Card, place in the session | fold-1 on every change to table, the other changes pass | `prayer-time-03-table-flat90`, `prayer-time-07-book-flat` |

### Foldable: findings of other devices that show here

| Earlier finding | On the foldable | Seen in |
| --- | --- | --- |
| phone-1 | Yes, in all postures | Prayer row menu, Collection field menu, both menus of Prayer Time; at 200% text the Active menu of Prayers and of a tag |
| phone-2 | Yes, in all postures | Select Card, Collections search results, Cards sheet of Prayer Time |
| phone-3 | Yes, in all postures | The same screens. Previous and Next half-folded on a table are larger and have the right size |
| phone-4 | Yes, in all postures | Time picker, and Default Reminder Time in App Settings |
| phone-5 | No for the tag of the finding | Unreached people groups fits in the right pane. A longer name is still cut (read in the code) |
| phone-6 | Yes, in all postures | Edit Collection, Edit Tag |
| phone-7 | Yes, in all postures | Prayers and a tag's page |
| phone-8 | Yes, flat, in light and dark | Tip: Prayer Time |
| phone-9 | Yes, and on three more titles | At 200% text Enter Passphrase, Protect Backup, Merge 2 Cards and New Collection (Edit Collection too) are cut. The dialogs in the right half are narrower than the window of the phone. Same cause: EditorScaffold is called without titleLines |
| phone-10 | No | Both Prayer Time menus open at their button, in every posture |
| phone-11 | No | At 200% text Delete All Cards & Prayers fits on one line in a row of its own |
| phone-12 | Yes | The same screens at 200% text |
| phone-13 | Yes, in all postures | Prayer at 200% text |
| phone-14 | No | At 200% text Pause has a row of its own and the card keeps room for its prayers, in every posture |
| tab-1 | Only flat | Half-folded, both time pickers are as tall as what they hold |
| tab-2 | Yes, in all postures | Tag picker, Select Card. On a table the second dialog can cover the first completely |
| tab-3 | Yes, in all postures | Collections, when Loose Cards or the first collection is marked |
| tab-4 | Flat and like a book, not on a table | Custom color dialog. Like a book, the Hex field itself is behind the keyboard too. On a table the dialog fits above it |

## Looked at and not filed as findings

### Tablet

- The items of the rail are 60 dp apart, Material's own distance. tablet-home-light draws 72 dp. The spec gives the width of the rail only.
- The content of a dialog is 16 dp from its edge, the app's own measure. tablet-quick-add-light draws 24 dp. The spec gives the width of 560 dp only.
- The right pane is empty, without Select a Prayer, when there are no prayers to choose. iOS 2.0.0 does the same. Select a Collection and Select a Tag stay beside an error, also as on iOS.
- At 200% text a card in Prayer Time shows one prayer at a time, also on the tablet. The brief asks for it at the large text sizes.
- With key events of a real keyboard, a focus ring can show on Home in the rail behind a dialog: Set PIN, Enter PIN, the custom color dialog. Typing stays in the field. With touch it does not show. The cause was not found.
- At 200% text with the keyboard up, the text under No Results in Prayers goes below the keyboard. It shows when the keyboard closes.
- A tap on Show confidential cards opens Set PIN without the keyboard. iOS 2.0.0 does the same.

### Foldable

- Flat, sheets, messages and pickers are centered on the screen, so they lie across the fold. The issue speaks of a fold that separates the screen, and the fold of a flat device does not.
- Flat, the editors and the pages that open in the same kind of dialog (Choose Cards, Quick Add, Edit Prayer and others) are in the right half, about 370 dp wide. Spec Gap resolutions 3 asks for centered dialogs of 560 dp and does not speak of a fold. The comment in DialogRegion.kt says the side is on purpose: a centered dialog keeps to one side of an upright fold however it is held.
- The designs draw a thin line where the fold is. The app has none. It stands for the device.
- Half-folded like a book, the next card of Prayer Time has no I Prayed row. It cannot be used there, and iOS 2.0.0 shows it the same way.
- Half-folded on a table, a card of Prayer Time shows one prayer at a time, and Collections is below the collection that is open. Both agree with the iPhone Duo screens the spec names.
- Half-folded on a table, Home uses the upper half only, and its list scrolls there.
- Half-folded on a table, About is below the edge of the Settings list and shows after a scroll.
- A tap on the dark part outside an editor closes it, as on the other devices.
- At 200% text with the keyboard up, the add button of Prayers covers the end of the No Results text. Only the hint under the title is affected. Noted, not a finding.
- With key events of a real keyboard, a focus ring can show on Home in the rail behind a dialog. The tablet has the same.

## Limits of the review

- Opening, Restoring and the short loading states pass too fast for a picture, so they were read from the code.
- The failure dialogs and error states that need a database or file that fails midway were read from the code.
- No backup with a passphrase was made on the phone, so its Enter Passphrase was read from the code.
- Screens with unlocked protected cards were seen in previews only. On the foldable, screens with protected cards were checked flat only.
- The fingerprint, face and screen lock prompt belongs to the system. The devices have no screen lock, so the PIN path was used.
- The tablet was checked in landscape only, with no portrait or split screen.
- The foldable postures were set with the emulator's device state and rotation. A real hinge was not tried.
- The cover screen was used only to see what stays when the device is closed. Its screens have the phone layout.
