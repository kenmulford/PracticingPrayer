# Android 2.0.0: behavior review of the native app

Review date: 2027-01-01. Reviewer: agents that built none of the app.

| What | Commit |
|---|---|
| Native Android app that was run | `97e3fc4044589b185b5f0b3519344772f8b99a67` |
| Native Android code that was read | `0901b8f5` |
| iOS 2.0.0, the expected behavior (code read from a copy of its own) | `eeac08f1`, the merge of pull request #595 |
| iOS 2.0.1 with #772, read from `origin/dev` (also checked, at the maintainer's request of 2027-01-01) | not recorded |
| 1.7.2 | tag `v1.7.2`, `PrayerApp/` |

Devices used: the emulators `pp_api36` and `pp_tablet_api36`, one at a time.

## What was not run

- The app of 1.7.2 was run on `pp_api36` only for PROT-4, PRIV-6, LINK-15, SETT-2 and the bundle of reminders (run-8, rows REMA-19 and REMA-20). Every other comparison with 1.7.2 is with its code.
- The 1.7.2 APK and the native APK are signed with different keys, unlike the pair that the upgrade gate builds.
- The iOS app was not run, and no simulator was booted. Every comparison with iOS, and every `same` that rests on iOS, is with its code.
- `pp_fold_api36` was not used, so no fold behavior was run. Two-pane layouts were checked only where a row names `pp_tablet_api36`.
- SETT-2 opened the settings file and database of 1.7.2 in the native app, because the two builds have different signers. #729 proves the upgrade in place.
- The merged manifest of the release build was not read. #729 repeats the exported component rows on it.
- Collation, case folding and white space of rare characters depend on the platform's own tables and were not checked beyond the rows.
- Behavior that only a vendor's Android adds, such as battery limits on alarms, was not checked.

The exported activity, the activity alias, the receivers, and incoming links, files, selected text and shared text were audited by code with `android-skills:android-intent-security` and run where a row does not say otherwise (rows INTE-1 to INTE-20, TEXT-4 for input over 262,144 bytes).

## How to read the rows

- Each row states the native app at `97e3fc40`, or at the commit that the row names. A fix made after that commit is not shown.
- `same`: the native app was exercised and does what the expected behavior says.
- `changed by brief`: the heading or D number of `docs/plans/2.0.0-android-native-brief.md` that decides it, and the design spec heading where the design set decides it.
- `differs`: the app behaves another way, or lacks the behavior. The row names the finding, a kept one included, or the closed issue that decided it.
- `unverified:`: what was not run and why.
- An empty "Device and steps" cell means `pp_api36` with the native app. Screenshots that a row names are not in the repository.

Rows with a run result: 625. `same` 513, `differs` 54, `missing` 3, `changed by brief` 50, `unverified` 5. The three `missing` rows are features of 1.7.2 that both native apps dropped (backlog #793, #794 and #795). The iOS 2.0.1 rows are counted apart, below.

## Findings

The maintainer decided on 2027-01-01 that the findings are built before the release, in milestone "2.0.0 Android Release", with the exceptions below. This replaces the rule that sent severity `other` to milestone "2.0.1 Android". Three features of 1.7.2 that both native apps dropped are backlog issues with no milestone (code-2, code-4, code-5). code-6, code-10 and code-12 have no issue and stay as they are, because iOS behaves the same.

| Finding | Severity | What is wrong | Rows | Issue |
| --- | --- | --- | --- | --- |
| code-1 | other | A repeating reminder stops when it comes due while the database cannot be opened | EDGE-1 | #797 |
| code-2 | missing 1.7.2 feature | The passphrase sheet does not say how strong the passphrase is | BACK-8 | backlog #793 |
| code-3 | missing 1.7.2 feature | Several tags cannot be typed at once with commas | TAGS-26 | #804 |
| code-4 | missing 1.7.2 feature | An imported card has no mark | OLDC-1 | backlog #794 |
| code-5 | missing 1.7.2 feature | Cards of different collections cannot be selected together | OLDC-3 | backlog #795 |
| code-6 | other | A backup without a passphrase gives no warning that protected cards are readable | BACK-6, PRIV-18 | none: kept equal to iOS |
| code-7 | other | Turning a reminder off and on again loses its schedule | PEDT-12 | #798 |
| code-8 | other | Changing a reminder from Yearly to Never keeps a date in the past | PEDT-15 | #798 |
| code-9 | other | Nothing explains why the name of "Recently Notified" cannot be changed, and system cards have no badge | TAGS-7, OLDC-2 | #805 |
| code-10 | other | Quick Add needs a card title where 1.7.2 used the first prayer's title | QADD-6 | none: kept equal to iOS |
| code-11 | other | After an import the saved card does not open | IMPO-15, EDGE-16 | #802 |
| code-12 | other | No PIN is asked for after protected cards are restored on a phone with no screen lock | REST-21 | none: kept equal to iOS |
| code-13 | other | Deleting an added-back prayer drops it from "Already on This Card" | IMPO-13 | #803 |
| run-1 | crash | Another app can stop the app at launch with an extra of its own class | INTE-7 | #835 |
| run-2 | data loss | Another app can make the app delete its whole database, or write it out unprotected, through a launch extra | INTE-7 | #835 |
| run-3 | other | Reminders stop without a word when "Alarms & reminders" is turned off, until the app is opened | EDGE-3 | #834 |
| run-4 | privacy leak | A notification that is already shown keeps the prayer's title after its card is protected, and stays after the prayer is deleted or answered | PRIV-5, PRIV-6 | #830 |
| run-5 | other | A web address shared to the app becomes a prayer titled "https" | TEXT-9 | #822 |
| run-6 | privacy leak | A backup protected with a passphrase still holds the names of Hidden and Locked collections in readable form | PRIV-19 | #826 |
| run-7 | other | Setting the clock back during a PIN lockout leaves Enter PIN counting down for days until it is closed | PINS-11 | #823 |
| run-8 | other | Tapping a bundle of two or more reminders opens the app without the Pray Now question | REMA-19, REMA-20 | #824 |
| run-9 | other | A text of only a zero-width space opens an import with an invisible prayer | PARS-22 | #828 |
| run-10 | other | A file from an app that does not answer blocks every later share link and file, with nothing shown | INTE-14 | #827 |
| run-11 | other | Search does not find ß when ss is typed | PRAY-7 | #833 |
| run-12 | other | Counts over 999 show without the thousands separator | PDET-3 | #829 |
| run-13 | other | A tag filter with no matching card does not show which tags filter the page | COLL-17 | #831 |
| INTE-20 | other | Device to device copy of the app's data (already filed when the review was made) | INTE-20 | #773 |
| kept-1 | other | A failed first read offers Retry, iOS shows an error only | PDET-11 | none: kept, because Android offers a retry |
| kept-2 | other | A reminder that is switched off keeps its stored values | PEDT-11 | none: kept, because stored values are kept |
| kept-3 | other | A Monthly or Yearly reminder with no stored day shows the day it fires on | PEDT-14 | none: kept, because the day it fires on is shown |
| kept-4 | other | The editor of a deleted prayer closes, iOS opens an empty form | PEDT-24 | none: kept, because Android says more or closes, iOS opens an empty form |
| kept-5 | other | Quick Add says why the collections cannot be read | QADD-13 | none: kept, because Android says more |
| kept-6 | other | Archiving the card that is open beside its list closes its page | CPAG-21 | none: kept, because the closed page is the archived card |
| kept-7 | other | A save that fails halfway can be tried again, iOS would report a duplicate name | BEDT-11 | none: kept, because Android keeps more |
| kept-8 | other | Delete in the collection editor is announced, iOS announces it only from the list | BEDT-18 | none: kept, because Android says more |
| kept-9 | other | The auto advance timer waits behind the list of cards and behind an error | PTAA-10 | none: kept, because nothing is recorded behind a dialog |
| kept-10 | other | A backup holds no deleted text, an iOS backup can | BACK-10 | none: kept, because no deleted text leaves the phone |
| kept-11 | other | A backup that holds a trigger or a view is refused, iOS accepts it | REST-11 | none: kept, because a stricter check |
| kept-12 | other | A backup with a huge round count is refused, iOS refuses only 0 or less | REST-15 | none: kept, because a stricter check |
| kept-13 | other | A Greek capital matches its small letter in the check for prayers already on the card, also at the end of a word | EDGE-12 | none: kept, because Android finds more |

## Fixes checked in the app

Findings of the code reading, and other fixes, that were built before `97e3fc40` and checked in it. "row fix" is a fix that has no code finding.

| Finding | Issue | Result | What was seen |
|---|---|---|---|
| code-1 | #797 | holds | Editors save once and report a failure (EDGE-1, REMA-23 as iOS 2.0.1) |
| code-7, code-8 | #798 | holds | Checked with the reminder rows after a time and time zone change |
| code-3 | #804 | holds | Urgent, Job, Wor typed: two tags checked, Wor stays (TAGS-26) |
| code-9 | #805 | holds | TAGS-7 |
| code-11 | #802 | holds | IMPO-15 |
| code-13 | #803 | holds | IMPO-13 |
| code-2 | #793 | not built, backlog | No strength words (BACK-8) |
| code-4 | #794 | not built, backlog | No Imported mark (OLDC-1) |
| code-5 | #795 | not built, backlog | OLDC-3 |
| code-6, code-10, code-12 | none | kept equal to iOS by decision | BACK-6, PRIV-18, REST-21 |
| row fix | #799 | holds | The tap on a reminder of a protected card asks the owner first. A tap on the system's bundle of two or more asks nothing (run-8) |
| row fix | #800 | holds | Earlier data found lists date, 9 cards, 30 prayers. A damaged file shows its date only |
| row fix | #801 | holds | Get Back puts the data back and lists the replaced data. A damaged file changes nothing |
| row fix | #806 | holds | Menu stands at its button and reads in full in landscape at 200%. The menu with auto advance running was pictured at normal size only. Pictures D-806*.png |
| row fix | #807 | holds | Tour offered after a link opened the app first (ONBO-12) |
| row fix | #808 | holds | Menus and collection names, light and dark. D-808-810-light.png, D-808-810-dark.png, D-808-tablet.png |
| row fix | #809 | holds | Words of the 56 dp buttons, normal and 200%. D-808-810-light.png, D-808-810-200.png |
| row fix | #810 | holds | Time picker colors and size on phone and tablet, labels above fields and dialog spacing at 200%. The passphrase titles at 200% were not pictured, because that page is a secure window. D-808-810-200.png, D-810-tablet.png |
| row fix | #811 | holds | Tags and Select Card open in the editor's dialog on the tablet, Back and the scrim return, typed text kept. D-811-tags.png, D-811-card.png |

## Behaviors

### Home

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| HOME-1 | Unanswered counts active prayers, Quick Add card included | iOS | same | Ann 2 active and 1 answered, 1 by Quick Add: Unanswered 3 |  |
| HOME-2 | Active Cards counts distinct cards with an active prayer | iOS | same | Active Cards 2 with an empty card Ben |  |
| HOME-3 | Prayers of archived cards in Home counts | iOS, 1.7.2 | differs (decided by #642) | Ann archived: Unanswered 1, Android leaves archived cards out (#642) |  |
| HOME-4 | Protected cards leave the counts while locked | iOS | same | Locked {'last': 'Last prayed today', 'It’s Been a While': 0, 'Unanswered': 3, 'Active Cards': 1}, unlocked {'last': 'Last prayed today', 'It’s Been a While': 0, 'Unanswered': 7, 'Active Cards': 5}, locked again {'last': 'Last prayed today', 'It’s Been a While': 0, 'Unanswered': 3, 'Active Cards': 1} |  |
| HOME-5 | Last prayed counts protected prayers too | iOS | same | Only Lena's prayer prayed today, locked: Last prayed today |  |
| HOME-6 | Relock drops counts, keeps the last prayed line | iOS | same | After the launcher and back: {'last': 'Last prayed today', 'It’s Been a While': 0, 'Unanswered': 3, 'Active Cards': 1} |  |
| HOME-7 | Last prayed wording: today, yesterday, date, date with year | iOS | same | 'Last prayed today', 'yesterday', 'December 27, 2026' and 'November 27, 2025'; the year shows because it is not this year's | Prayed today, 1, 5 and 400 days ago |
| HOME-8 | Yesterday goes by calendar day, not 24 hours | iOS | same | Prayed 23:50, clock 00:10: Last prayed yesterday |  |
| HOME-9 | Never prayed wording | iOS | same | Not prayed yet |  |
| HOME-10 | Overdue cutoff is strictly older than N days | iOS, 1.7.2 | same | N is 30: 31 days listed, 29 not: count 4 |  |
| HOME-11 | Never-prayed prayer is not overdue | iOS | same | Never prayed, 70 days old: It's Been a While 0 |  |
| HOME-12 | It's Been a While layout and order | iOS | differs (decided by #670) | Grouped by card, longest wait first: A1, A2, B1, B31 |  |
| HOME-13 | It's Been a While row second line | iOS | differs (decided by #670) | Rows show ['A1, Last prayed November 12, 2026', 'Last prayed November 12, 2026', 'A2, Last prayed November 22, 2026'] |  |
| HOME-14 | Pray button on It's Been a While | iOS | differs (decided by #670) | Pray at the bottom |  |
| HOME-15 | Answered on This Day: same month and day, earlier year | iOS, 1.7.2 | same | One year ago counted, today's not: 1 |  |
| HOME-16 | Feb 29 answer shows only on Feb 29 | iOS, 1.7.2 | same | Feb 28 2027, Mar 1 2027, Feb 29 2028: [None, None, 1] |  |
| HOME-17 | Answered on This Day row hides at 0 | iOS | same | No row 'Answered on This Day' without such answers |  |
| HOME-18 | Prayer Time button with nothing to pray | iOS | changed by brief (What the app does; design spec, Affordances) | Every prayer answered, Prayer Time: 'There are no active prayers to pray for.' |  |
| HOME-19 | Each count row opens its list | iOS | same | Active Cards lists ['One', 'Quick', 'Two'] under ['Ann', 'Quick Add'] |  |
| HOME-20 | 1.7.2 tiles opened tabs, and Last Prayed started Prayer Time | 1.7.2 only | changed by brief (Home) | A tap on 'Last prayed today' opens nothing |  |
| HOME-21 | 1.7.2 hint text for zero counts | 1.7.2 only | changed by brief (Home) | Empty: rows show 0, no hint text |  |
| HOME-22 | Home list rows offer Share, Mark, Delete, no Pray or Edit | iOS | same | Long press menu: ['Share', 'Mark Answered', 'Delete'] |  |
| HOME-23 | Empty and failed words of Home lists | iOS | same | Last prayer answered from Unanswered: 'No Unanswered Prayers' |  |
| HOME-24 | Home list delete question after relock | iOS | same | Question open, launcher, back: ['Navigate up', 'Unanswered', 'Momone, Mom', 'Momone', 'Mom', 'Momthree, Mom'] |  |
| HOME-25 | Home shows one pane on wide screens | iOS | changed by brief (Android conventions) | Tablet: Home is one pane, ['Prayer Time', 'Not prayed yet', 'Today', 'Friday, January 1', 'It’s Been a While, 0 prayers', 'It’s Been a While', '0', 'Unanswered, 5 prayers'] [tab-home.png] | pp_tablet_api36 |

### Prayers list

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| PRAY-1 | Segments Active, Answered, All, starting on Active | iOS | same | Opens on Active 6, Answered 1, All 7 |  |
| PRAY-2 | Prayers of archived cards in the list and search | iOS, 1.7.2 | differs (decided by #651) | Archived Ann's Knee is neither listed nor found |  |
| PRAY-3 | Order: card title, prayer title, id | iOS | same | Order by card, then title: ['A', 'ann', 'b', 'ann', 'A', 'Ben', 'b', 'Ben', 'Knee', 'Carl', 'Straße', 'Carl'] |  |
| PRAY-4 | Search trims and matches title or card title | iOS | same | ' ANN ' finds ann's prayers: ['A', 'b'] |  |
| PRAY-5 | Search does not cover details | iOS | same | A word of the details finds nothing: ['No Results for “surgery”', 'No Results for “surgery”'] |  |
| PRAY-6 | Whitespace-only search | iOS | same | Three spaces keep the whole list: 6 |  |
| PRAY-7 | Case folding of special letters | iOS | differs (run-11, #833) | STRASSE gives No Results, Stra finds it. iOS finds both (run-11) | Search STRASSE and then Stra for a prayer Straße, twice; run-11 |
| PRAY-8 | Several tags are OR-ed | iOS | same | Fam or Work: ['Knee', 'Straße'] |  |
| PRAY-9 | Filtered empty state | iOS | same | Unused tag: ['No Matching Prayers', 'No prayers have the selected tags.', 'No Matching Prayers. Filtered by Unused'] |  |
| PRAY-10 | Empty state per segment, Add Prayer only on Active | iOS | same | Active (True, True), Answered (False, True), All (False, True) (Add Prayer, text) |  |
| PRAY-11 | Row Pray is off for an answered prayer | iOS | same | Answered row's menu: Pray dimmed, Share, Mark Active, Edit, Delete on |  |
| PRAY-12 | Full swipe to delete | iOS | same | Full swipe to the start asks ['Delete “Swipe”?', 'Cancel', 'Delete Prayer'], nothing deleted yet |  |
| PRAY-13 | Mark and delete messages | iOS | same | 'Prayer marked as answered', 'Prayer marked as active', 'Prayer deleted' | Mark, mark back, delete |
| PRAY-14 | Delete takes interactions and tag links | iOS, 1.7.2 | same | Orphan links and interactions after the delete: 00; tag row ['Fam'] |  |
| PRAY-15 | Delete and mark answered rebuild reminders | iOS | same | Two daily reminders in 3 minutes: alarms [('2027-01-01 14:03:00', '0'), ('2027-01-01 14:03:00', '0')], after the delete [('2027-01-01 14:03:00', '0')], after Mark Answered []. Notifications at the time: [] |  |
| PRAY-16 | Mark answered stores today at start of day | iOS | same | AnsweredAt stored 2027-01-01 00:00:00 |  |
| PRAY-17 | Write failure message | iOS | same | 'Couldn't Update Prayer' with OK, the row stays active |  |
| PRAY-18 | Deleted tag leaves the filter | iOS | same | Tag of the filter deleted: list is whole again, 6 rows |  |
| PRAY-19 | Delete question after relock | iOS | same | Delete question for a protected prayer is gone after leaving and returning |  |
| PRAY-20 | State after process death | iOS | same | Segment All, search and tag filter all back after the process ended |  |

### Prayer page

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| PDET-1 | Blank details are hidden | iOS | same | Details of spaces: no details text on the page |  |
| PDET-2 | Prayed line only above 0 | iOS | same | ['1 time since Nov 22, 2026'] |  |
| PDET-3 | Large count formatting | iOS | differs (run-12, #829) | 1200 times since Nov 22, 2026. iOS writes 1,200 (run-12) | Prayer with 1,200 prayed entries, twice; run-12 |
| PDET-4 | Reminder summary for a missing weekday or day | iOS, 1.7.2 | same | Weekly with no weekday: ['Weekly at 9:00 AM'] |  |
| PDET-5 | Answered row, imported Source row | iOS | same | ['Answered', 'Source', 'Imported'] |  |
| PDET-6 | Tag opens the tag's page | 1.7.2 | changed by brief (Prayers and a prayer) | Tag Fam opens the tag's page |  |
| PDET-7 | Mark Answered keeps the page open | 1.7.2 | changed by brief (Prayers and a prayer) | The page stays and offers Mark Active |  |
| PDET-8 | Delete closes the page | iOS | same | Deleted: list without it, ['Prayer deleted'] |  |
| PDET-9 | Archived card's prayer still opens | iOS | same | An archived card's prayer opens |  |
| PDET-10 | Gone prayer | iOS | same | Shows: ['Navigate up', 'Prayer Not Found', 'Prayer deleted']. A restored page is closed and the list shows | Knee open in Prayers, deleted from its card in Cards, back to Prayers; and a page restored after its prayer went |
| PDET-11 | First read fails | iOS | differs (kept-1) | The list says "Can't Load Prayers" with Retry | A row the app cannot read (CreatedAt null) |
| PDET-12 | Lock with a protected prayer open | iOS | same | Lena's page closed, Mom's page stays open |  |
| PDET-13 | Protected page after process death | iOS | same | See PRIV-14: page did not return after the process ended |  |

### Prayer editor and reminder section

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| PEDT-1 | Save needs a title and a card | iOS | same | Save: title of spaces False, title without card False, with card True |  |
| PEDT-2 | 1.7.2 let a blank title be saved | 1.7.2 only | changed by brief (What the app does) | Title emptied: Save is off |  |
| PEDT-3 | Title trimmed, details stored as typed | iOS | same | Stored 'Knee2' and the details with their outer spaces | Title ' Knee2 ', details ' line ' |
| PEDT-4 | Line breaks in the title | iOS | same | Pasted a, line break, b: 'a b'. c and Enter typed: 'a bc' |  |
| PEDT-5 | No length limit | iOS | same | Title and details of 5,000 letters saved whole (length 4999/5000, title trimmed) |  |
| PEDT-6 | Default card | iOS | same | From Ann's page the card is Ann: Card, Ann |  |
| PEDT-7 | Unsaved changes question | iOS | same | One letter more: the question comes. Back to the old text: closes without a question |  |
| PEDT-8 | Reminder defaults | iOS | same | Remind Me on: Never, 1/1/27, 7:30 AM; Weekly: Friday |  |
| PEDT-9 | Past one-time reminder refused | iOS | same | 'Pick a future date and time for this reminder.', editor stays |  |
| PEDT-10 | Old past reminder left alone saves | iOS | same | Prayer with a past one-time reminder: title changed and saved |  |
| PEDT-11 | Stored values of a switched-off reminder | iOS | differs (kept-2) | 1.7.2 row Weekly 6:00 off, title changed: columns kept Knee7//0/2/6/0/3///0//2 |  |
| PEDT-12 | Turning a stored reminder on again restores it | 1.7.2 only | same | Saved Weekly 6:00, off, saved, on again: Weekly, Wednesday, 6:00 AM (code-7, #798 holds) |  |
| PEDT-13 | Weekly with no stored weekday in the editor | 1.7.2 | changed by brief (Reminders) | Weekly, weekday -1, made on a Saturday: editor ['Sunday'], next alarm [('2027-01-03 06:00:00', '+1h0m0s0ms')] |  |
| PEDT-14 | Yearly with no date, Monthly with no day | iOS | differs (kept-3) | Monthly with day -1, made on Dec 5: shows ['Monthly', 'Day of Month', '5', 'Time', '6:00 AM'], alarm [('2027-01-05 06:00:00', '+1h0m0s0ms')] |  |
| PEDT-15 | Yearly to Never with a past date | 1.7.2 only | same | Yearly Mar 3 2024 to Never: date moves to 2027-03-03 and it saves (code-8, #798 holds) |  |
| PEDT-16 | How that past date is drawn | iOS | same | Date shows ['3/3/24'] | Yearly reminder dated March 3, 2024 in the editor |
| PEDT-17 | Permission asked when the reminder is turned on | iOS | same | Refused: the switch is off again, ['Notifications are turned off in Settings.'] |  |
| PEDT-18 | Answered On limits | iOS | same | Tomorrow is dimmed in the picker |  |
| PEDT-19 | Editing an answered prayer keeps its date | iOS | same | Answered Jan 5, 2026, title changed: still 2026-01-05 |  |
| PEDT-20 | Save and Add Another resets | iOS | same | Only the card stays: ['Close', 'New Prayer', 'Save', 'Card, Ann', 'Title', 'Details', 'Remind Me', 'Answered']; focus True |  |
| PEDT-21 | Save messages | iOS | same | ['Prayer saved. Reminder on.'] |  |
| PEDT-22 | Tags are saved with the prayer | 1.7.2 | changed by brief (Prayers and a prayer) | Tag checked, closed with Discard Changes: 0 links stored |  |
| PEDT-23 | Retry after a failed save makes no second prayer | iOS | same | "Couldn't Save" each time and one prayer in the database | Save of an answered prayer with a write that fails, twice |
| PEDT-24 | Editor opened on a gone prayer | iOS | differs (kept-4) | The editor closes and the list shows | Prayer deleted under its open editor, process restarted |
| PEDT-25 | Lock with a protected prayer in the editor | iOS | same | Editor of a protected prayer is closed after a lock |  |
| PEDT-26 | Draft after process death | iOS | same | Process ended: title and tag still in the editor |  |
| PEDT-27 | Editor left open over midnight | iOS | same | Answered On 1/1/27 on 2027-01-02 | Editor open at 23:58, Answered at 00:02 |

### Quick Add

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| QADD-1 | Opens on Existing Card with the Quick Add card | 1.7.2 | changed by brief (Quick Add and Confirm Import) | Opens on ['Close', 'Quick Add', 'Save', 'Add To', 'New Card', 'Existing Card', 'Card, Quick Add', 'Prayer 1'] |  |
| QADD-2 | Quick Add card is made when missing | iOS | same | No Quick Add card before: Quick Add/1/Knee |  |
| QADD-3 | Needs one title, blank ones are skipped | iOS | same | 'A', a blank title with details, 'B': ['2 prayers saved'] |  |
| QADD-4 | Title and details trimmed | iOS, 1.7.2 | same | Stored 'A' and 'x ...' without outer spaces | Title ' A ', details ' x ' |
| QADD-5 | New card needs a title | iOS | same | New Card with no Card Title: Save dimmed |  |
| QADD-6 | Blank Card Title takes the first prayer's title | 1.7.2 only | changed by brief (What the app does) | Save stays dimmed (code-10). Kept equal to iOS by the decision in the review fixes of 2027-01-01 | New Card, prayer 'Knee', no Card Title |
| QADD-7 | New card goes to Loose Cards | iOS, 1.7.2 | same | New card in Loose Cards: Zed/0, ['Prayer saved'] |  |
| QADD-8 | Switching the target clears the other side | iOS | same | Card Title is empty after Existing Card and back |  |
| QADD-9 | The last prayer cannot be removed | iOS | same | Two prayers: ['Delete Prayer 1', 'Delete Prayer 2'] |  |
| QADD-10 | No reminder, no interaction | iOS | same | No Prayed row, reminder Off | Quick Add prayer opened |
| QADD-11 | Unsaved changes check | iOS | same | Nothing or only spaces closes with no question, 'A' asks |  |
| QADD-12 | Picking only a collection asks nothing | iOS | same | Only a collection chosen: closes with no question |  |
| QADD-13 | Collections cannot be read | iOS | differs (kept-5) | Dialog "Can't Load Cards" with the reason and OK | Collections with an unreadable row |
| QADD-14 | Protected pick is cleared at lock | iOS | same | After a lock the pick is gone and 'A' stays |  |
| QADD-15 | Masked card in the picker | iOS | same | Locked card shows 'Protected', unlock asked, cancel changes nothing |  |

### Tags

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| TAGS-1 | Order: system tag first, then natural name order | iOS | same | ['Recently Notified', 'family', 'Week 2', 'Week 10', 'Work'] |  |
| TAGS-2 | Count is active prayers shown to the session | iOS | same | family on 2 active, 1 answered, 1 archived: ['0 prayers', 'family', '2', '2 prayers'] |  |
| TAGS-3 | Archived cards' prayers in tag counts and pages | iOS | differs (decided by #657) | The archived card's prayer is not counted |  |
| TAGS-4 | Edit the system tag from the list | iOS | changed by brief (What the app does; design spec, Affordances) | Long press on Recently Notified: no menu |  |
| TAGS-5 | Swipe on a tag row | iOS | changed by brief (What the app does; design spec, Affordances) | Long press: ['Edit Tag', 'Delete Tag']. No swipe actions, a sideways drag that ends on the row opens it |  |
| TAGS-6 | System tag cannot be renamed or deleted | iOS, 1.7.2 | same | Name fixed, no Delete Tag, color saved: #2E5A9A ['Tag saved'] |  |
| TAGS-7 | Note on the system tag's editor | 1.7.2 only | same | The note shows under Name (code-9, #805 holds) |  |
| TAGS-8 | Name needed and trimmed | iOS | same | Spaces: Save dimmed; ' Gym ' saved as Gym/#B84040 |  |
| TAGS-9 | Duplicate name | iOS, 1.7.2 | same | ['Duplicate Tag Name', "A tag named 'Work' already exists. Please choose a different name.", 'OK'] |  |
| TAGS-10 | Same name in another case | iOS, 1.7.2 | same | Editor saves 'work' beside 'Work' as iOS; the picker offers no Create for 'work' |  |
| TAGS-11 | New tag starts on red | iOS, 1.7.2 | same | New tag untouched color: Gym/#B84040, red |  |
| TAGS-12 | Custom color control | iOS | changed by brief (Tags) | OK adds one swatch (10 to 11), Cancel none |  |
| TAGS-13 | Invalid hex | 1.7.2 | same | 12345: OK dimmed; #1f6e8d taken |  |
| TAGS-14 | Existing color is not added twice | iOS, 1.7.2 | same | b84040 adds no swatch |  |
| TAGS-15 | Delete Color in use asks for a replacement | iOS | same | ['Close sheet', 'Drag handle', 'Delete “Blue 2 of 2”?']; Teal picked: Work is now Work/#1E7870, color gone |  |
| TAGS-16 | Delete Color not in use asks first | iOS | same | Unused color: ['Delete “Dark Blue”?', 'Cancel', 'Delete Color'], then it is gone (left: #B84040,#B35A20,#7A4020,#1E7870,#2E5A9A,#663C8C,#8C3860,#505050,#1F6E8D) |  |
| TAGS-17 | A default color cannot be deleted | iOS, 1.7.2 | same | Long press on Red: no menu |  |
| TAGS-18 | Color use cannot be read | iOS | unverified: needs a build whose tag read throws |  |  |
| TAGS-19 | Discarding keeps a saved custom color | iOS | same | Discarded tag, the custom color stays |  |
| TAGS-20 | Delete a tag | iOS, 1.7.2 | same | 'It will be removed from all prayers.', prayers stay, 'Tag deleted' |  |
| TAGS-21 | Tag's page: search and segments | iOS | same | Answered and 'do': only Done |  |
| TAGS-22 | Tag's page closes when its tag is deleted | iOS | same | Tag deleted from its page: the list shows, ['Tag deleted'] |  |
| TAGS-23 | Lock on a tag's page | iOS | same | Lena's prayer is gone after a lock, the search 'e' stays |  |
| TAGS-24 | Picker creates and checks a tag | iOS | same | Hope created and checked: ['Navigate up', 'Search', 'Search or Create Tags', 'family', 'Hope', 'Work', 'Created tag Hope'] |  |
| TAGS-25 | Picker leaves out the system tag | iOS, 1.7.2 | same | ['Navigate up', 'Recently Notified', 'Search', 'Clear text', 'Create Recently Notified'] |  |
| TAGS-26 | Typing several tags with commas | 1.7.2 only | same | Typed 'Urgent, Job, Wor': Exams has Urgent, Job, 'Wor' stays as typed. #804 holds |  |
| TAGS-27 | Filter and Clear Filter | iOS | same | With only the system tag Filter enabled=True; Clear Filter shows with two tags and brings all back |  |
| TAGS-28 | Tag editor after process death | iOS | same | Name and color back after the process ended: Recently Notified/#505050, family/#B84040, Work/#B84040, Hop/#2E5A9A |  |

### Collections, search, counts

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| COLL-1 | Order: Loose Cards, own collections A to Z, System, Archived | iOS Cards/CollectionProtection.swift rootSections | same | ['Loose Cards', 'Alpha', 'beta', 'Empty', 'gamma', 'System', 'Archived Cards'] |  |
| COLL-2 | Loose Cards row only when it has a visible card | iOS PK/Cards cardList | same | No loose card: no Loose Cards row |  |
| COLL-3 | Empty own collection still listed | iOS PK/Cards cardList | same | Empty is listed with 0: ['Empty', '0', '0 cards'] |  |
| COLL-4 | System row only when it has a card, Archived row always | iOS PK/Cards cardList | same | Quick Add in Family: no System row, Archived Cards stays |  |
| COLL-5 | Name of the archived row | iOS Cards/CardsView.swift CollectionRow | changed by brief (Collections, a collection, a card) | The row says Archived Cards |  |
| COLL-6 | Row count leaves out Hidden cards, counts Locked ones while locked | iOS PK/Cards cardList | same | Family 3 while locked, 4 after: ['Filter', 'Hide confidential cards', 'Collections', 'Search', 'Search Cards', 'Family', '4', '4 cards', 'Secret', '1', '1 card', 'Work', '1', '1 card', 'System', '1', '1 card', 'Archived Cards', '0', '0 cards', 'Confidential cards unlocked', 'Add a card or a collection'] |  |
| COLL-7 | Locked collection row shows a lock and no count | iOS CardsView.swift LockedCollectionRow | same | ['Filter', 'Show confidential cards', 'Collections', 'Search', 'Search Cards', 'Family', '3', '3 cards', 'Work, locked', 'Work', 'System', '1', '1 card', 'Archived Cards', '0', '0 cards', 'Add a card or a collection'] |  |
| COLL-8 | Tap on a Locked collection asks to unlock, then opens | iOS CardsView.swift openProtectedCollection | same | The phone's check appears; passed: Work opens with Boss. Cancelled: the list stays, nothing opens | Locked, tap Work, enter the phone PIN; again and go back |
| COLL-9 | Long press menu on a collection row (Prayer Time, Edit, Delete) | iOS CardsView.swift CollectionRowMenu | changed by brief (What the app does; design spec, Affordances) | Long press on a row opens no menu |  |
| COLL-10 | No cards at all: "No Prayer Cards" with Add Card, even with collections | iOS CardsView.swift | same | ['Filter', 'Show confidential cards', 'Collections', 'Search', 'Search Cards', 'No Prayer Cards', 'Add Card', 'Add a card or a collection'] |  |
| COLL-11 | Search matches card titles, ignores case, trims, keeps accents apart | iOS PK/Cards CardListFilter | same | ' mOm ' finds Mom; 'jose' does not find the accented name, the accented text does |  |
| COLL-12 | Search covers Quick Add and archived cards | iOS PK/Cards | same | nell under 'Archived · 1', quick under System: ['quick', 'Search', 'Clear text', 'System · 1'] |  |
| COLL-13 | While locked, search or a tag filter drops Locked and Hidden cards | iOS PK/Cards | same | Locked: no results for Lena, Hugo, Boss, Alex; unlocked: each is found |  |
| COLL-14 | Result header is name and matching count | iOS CardsView.swift | same | ['Filter', 'Hide confidential cards', 'Collections', ' mOm ', 'Search', 'Clear text', 'Family · 1', 'Mom'] |  |
| COLL-15 | Actions on a search result row (menu, swipes) | iOS Cards/CardRowActions.swift | changed by brief (What the app does; design spec, Affordances) | No actions. A sideways drag that ends on the row counts as a tap and opens the card, as Android rows do | Search 'Mom', swipe the row both ways, long press |
| COLL-16 | Tag filter: any of the chosen tags, active prayers only | iOS CardsView.swift, PK/Cards | same | Filter Health and Job: only Mom |  |
| COLL-17 | Filter with no match says "No Matching Cards" and names the filter | iOS CardsView.swift | differs (run-13, #831) | No Matching Cards, No cards have a prayer with the selected tags., Clear Filter. The line Filtered by … is missing, which iOS keeps (run-13) | Filter Cards by a tag that no prayer has, twice; run-13 |
| COLL-18 | Search text and filter return after process death | no iOS rule | same | Same search text and same row 'Family · 1, Mom', session locked | Search 'Mom', Home, am kill, reopen from Recents |
| COLL-19 | Add menu: New Card, New Collection | iOS Cards/CardsToolbar.swift | same | New Card and New Collection, each opens its editor: ['Close', 'New Collection', 'Save', 'Name'] |  |
| COLL-20 | Settings > Collections shows a count for a Locked collection too | iOS Collections/CollectionsView.swift | same | Locked: ['Work, locked', 'Work', '1'], Secret not listed |  |
| COLL-21 | Settings > Collections: trailing swipe deletes | iOS CollectionsView.swift swipeActions | changed by brief (What the app does; design spec, Gap resolution 6) | Long press: ['Edit Collection', 'Delete Collection…']. No swipe actions, a sideways drag that ends on the row opens it |  |

### A collection's page and selecting

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| CPAG-1 | Card order: favorite first, then title, then id | iOS PK/Cards | same | Order: ['Zoe, Favorite, No prayers yet', 'Dad, No prayers yet', 'Protected, locked', 'Mom, 3 active prayers, Momone, Momthree', 'Sam, 1 active prayer, Oldsam', 'Sam, 1 active prayer, Newsam'] |  |
| CPAG-2 | A masked card keeps the place of its real title | iOS PK/Cards | same | Locked: Zoe, Dad, Protected, Mom. Unlocked: ['Zoe', 'Dad', 'Lena', 'Mom', 'Sam'] |  |
| CPAG-3 | Preview: 2 prayers, then "… and N more prayers" | iOS Cards/CollectionCard.swift | same | Momone, Momthree and "… and 1 more prayer" [CPAG-3.png] | Mom with 3 active prayers |
| CPAG-4 | "No prayers yet" against "No active prayers" | iOS CollectionCard.swift | same | No prayers yet on an empty card, after one answered prayer: ['Dad, No active prayers'] |  |
| CPAG-5 | Masked card text and speech | iOS CollectionCard.swift | same | Text and speech: ['Protected, locked']; 'Lena' nowhere |  |
| CPAG-6 | Tap on a masked card unlocks, then opens | iOS Cards/CollectionCardsView.swift | same | Cancelled: stays on Family. Passed: ['Navigate up', 'New Prayer', 'Edit Card', 'More options', 'Lena, Family, Not prayed yet', 'Lena', 'Family', 'Not prayed yet'] |  |
| CPAG-7 | Long press on a card | iOS CardRowActions.swift contextMenu | changed by brief (Collections, a collection, a card; design spec, Gap resolution 5) | ['Close', '1 Selected', 'Move To', 'Archive', 'Delete', 'More options'] |  |
| CPAG-8 | Row menu items Pray, Share, Edit, Favorite, Move To, Archive, Delete | iOS CardRowActionModel.swift menuActions | changed by brief (Collections, a collection, a card) | Long press selects. Page: New Prayer, Edit Card, Share, Pray, and in More options ['Favorite', 'Move To…', 'Archive', 'Delete…', 'Search Prayers'] | Long press Mom; open her |
| CPAG-9 | Row swipes: Favorite, and Archive or Delete | iOS CardRowActions.swift swipeActions | changed by brief (What the app does; design spec, Gap resolution 6) | No actions. A sideways drag that ends on the card opens it, as an Android row does | Swipe Mom both ways |
| CPAG-10 | Collection menu: Select Cards, Edit Collection, Delete Collection | iOS Cards/CardsToolbar.swift | same | Family: three items. System ['Select Cards'], Archived ['Select Cards'] |  |
| CPAG-11 | Pray shown only with an unmasked card that has an active prayer | iOS CollectionCardsView.swift canPray | same | Pray is there but off for a collection with no active prayer and for one with only a masked card, on for Family: {'Dadonly': False, 'Lockonly': False, 'Family': True, 'System': False} |  |
| CPAG-12 | New Card on the page files into that collection | iOS CardsView.swift | same | In Family the editor says Family, in Archived: ['Close', 'New Card', 'Save', 'Title', 'Loose Cards', 'Collection', 'Protection', 'Locked', 'Hidden', 'Off', 'Anyone using this device can see this card.', 'Save and Add Another'] |  |
| CPAG-13 | Masked cards cannot be selected | iOS CollectionCardsView.swift | same | Tap on the Protected card: ['Close', '1 Selected', 'Move To', 'Archive'] |  |
| CPAG-14 | Quick Add can be selected and moved, not archived or deleted | iOS CollectionCardsView.swift mutableItems | same | Quick Add selected: Move To, Archive, Delete enabled=(True, False, False) |  |
| CPAG-15 | Archive in selection needs no question | iOS archiveSelected | same | No question: ['Navigate up', 'Family', 'Pray', 'More options', 'Protected, locked', 'Archived 2 cards', 'New Card'] |  |
| CPAG-16 | Bulk delete question counts active prayers only | iOS CollectionCardsView.swift confirmationDialog | same | 'Delete 2 Cards?' with '3 active prayers' (2 answered not counted). Cancel keeps both |  |
| CPAG-17 | Bulk run stops at the first failure and keeps the rest selected | iOS Cards/CardBulkActions.swift | same | Fault on the second write: ["Couldn't Update Cards", 'Error code: 1811, message: disk', 'OK']; Aa archived; then ['Close', '2 Selected'] |  |
| CPAG-18 | One owner check for the whole selection, only when protection drops | iOS archiveRequiresOwnerVerification | same | Two cards Work to Family: one check; cancelled nothing moved, passed both moved. Mom into Work: no check |  |
| CPAG-19 | Merge… in the selection menu | not in iOS 2.0.0, not in 1.7.2 | differs (decided by #760) | Menu: ['Merge…'] |  |
| CPAG-20 | Count and "Selection cancelled" are spoken | iOS selectionTitle | same | '1 Selected', '2 Selected', then 'Selection cancelled' | TalkBack on, two cards selected, Back, words read from TalkBack's log |
| CPAG-21 | Bulk archive with the card open beside the list | iOS archiveSelected | differs (kept-6) | Ben's page closes, the two panes show Collections and Church, 'Archived 1 card' [CPAG-21.png] | pp_tablet_api36. Tablet, Church beside Ben, Ben selected, Archive |
| CPAG-22 | Selection after process death | no iOS rule | same | After the process ended Mom is still selected: ['Close', '1 Selected', 'Move To']; the Protected card is not |  |

### A card's page

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| CARD-1 | Menu: Favorite, Move To…, Archive or Unarchive, Delete… | iOS Cards/CardDetailView.swift | same | More options: ['Favorite', 'Move To…', 'Archive', 'Delete…', 'Search Prayers']. Pray, Share and Edit are buttons on the page |  |
| CARD-2 | Quick Add card: no Edit, Share, Favorite, Archive or Delete, and a note | iOS CardDetailModel.swift canShowShare | same | Page: ['Navigate up', 'New Prayer', 'More options', 'Quick Add, System, Not prayed yet', 'Quick Add', 'System', 'Not prayed yet', "This is the Quick Add card, so it can't be edited, favorited, archived, or deleted.", 'No Prayers', 'Add a prayer to this card.', 'New Prayer', 'Pray']; menu: ['Move To…', 'Search Prayers'] |  |
| CARD-3 | Favorite toggles, is announced and reorders | iOS toggleFavorite | same | ['Card favorited'], Mom first: ['Mom, Favorite, 3 active prayers, Momone, Momthree', 'Dad, No prayers yet'], again: ['Card unfavorited'] |  |
| CARD-4 | Archive closes the page, Unarchive keeps it | iOS CardDetailView.swift | same | Archive: back to Family, ['Archived 1 card']. Unarchive: the page stays, ['Mom, Family, Not prayed yet'] |  |
| CARD-5 | Unarchive goes to the old collection, or Loose Cards if it is gone | iOS PK/Cards/CardMutations.swift | same | Family deleted, unarchived: ['Mom, Loose Cards, Not prayed yet'] |  |
| CARD-6 | Moving an archived card out with Move To | iOS CardMutations.swift | same | Archived Mom moved to Alpha: ['Mom, Alpha, Not prayed yet'], menu ['Favorite', 'Move To…', 'Archive', 'Delete…', 'Search Prayers'] |  |
| CARD-7 | Delete question counts all prayers | iOS CardDetailView.swift | same | ['Delete “Mom”?', 'This also deletes its 5 prayers.', 'Cancel', 'Delete Card'] |  |
| CARD-8 | Delete removes prayers, history, tag links and reminders | iOS PK/Prayers/PrayerStore.swift deleteRows | same | Alarms 1 then 0, prayers/tag links/history left: 0/0/0 |  |
| CARD-9 | Share only on an unprotected card | iOS ShareItemBuilder.isShareable | same | Unlocked: Lena Share False, Boss Share False, Mom Share True |  |
| CARD-10 | Share with no active prayer is shown but off | iOS CardDetailModel.swift shareItem | same | Share on Dad: shown, enabled=False |  |
| CARD-11 | Search inside the card | iOS CardDetailView.swift searchable | differs (decided by #664) | Search field opens from More options, Search Prayers |  |
| CARD-12 | Search on a card with no prayers | iOS rowsBelowCard | differs (decided by #664) | ['Navigate up', 'New Prayer', 'Edit Card', 'Share', 'More options', 'Dad, Family, Not prayed yet', 'Dad', 'Family', 'Not prayed yet', 'No Results for “zz”', 'Check the spelling or try a new search.', 'zz', 'Search', 'Clear text', 'Pray'] |  |
| CARD-13 | Card turned protected while its page is open | iOS CardDetailModel.swift | same | Locked saved: the page stays with Mom and without Share, after Home and return the page is closed: ['Navigate up', 'Family', 'Pray', 'More options', 'Dad, No prayers yet'] |  |
| CARD-14 | A Hidden collection's name is not on the page while locked | iOS CardDetailModel.swift | same | Open page named Secret while unlocked; after the lock: ['Filter', 'Show confidential cards', 'Collections', 'Search', 'Search Cards', 'Family'] |  |
| CARD-15 | A page whose card was deleted elsewhere | iOS first load stays blank | same | The card's page is gone; the prayer page under it says 'Prayer Not Found' as iOS, Back shows the list. Not blank | Open a prayer and its card from Prayers, delete the card in Cards, return to Prayers |
| CARD-16 | Failed write shows a dialog and keeps the old state | iOS errorMessage | same | ["Couldn't Update Card", 'Error code: 1811, message: disk', 'OK']; page then: ['Mom, Family, Not prayed yet', 'Mom'] |  |

### Card editor

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| CEDT-1 | Empty or all-space title turns Save off | iOS Cards/CardEditorModel.swift | same | Three spaces: Save enabled=False |  |
| CEDT-2 | Title is stored trimmed | iOS CardEditorModel.swift | same | Stored [Nora], ['Work, locked', 'Card saved'] |  |
| CEDT-3 | No title length limit | iOS CardMutations.swift | same | 300 letters kept: 300 |  |
| CEDT-4 | A pasted line break becomes a space, Enter ends editing | iOS NameField.swift | same | Pasted 'Aunt(line break)May', Enter: stored 41756E74204D6179/Aunt May |  |
| CEDT-5 | Two cards may have the same title | iOS CardMutations.swift | same | Two 'Sam' saved without a question |  |
| CEDT-6 | Save and Add Another keeps the collection, resets title and protection | iOS CardEditorModel.swift | same | Title empty, collection Family, protection Off |  |
| CEDT-7 | Close or Back with changes asks | iOS CardEditorView.swift | same | Back with a change asks: Discard Changes, Keep Editing. Undone: closes |  |
| CEDT-8 | Archive or Delete in the editor ignores unsaved edits | iOS CardEditorModel.swift | same | Archived as Mom, the edit to Mum is dropped |  |
| CEDT-9 | "Card saved" even with no change | iOS CardEditorModel.swift | same | ['Card saved'] |  |
| CEDT-10 | Lowering protection asks for the owner even when unlocked | iOS CardEditorModel.swift | same | Phone's check; cancelled: the editor is open, still Locked |  |
| CEDT-11 | Hidden to Locked also counts as lowering | iOS ProtectionPolicy.isLowering | same | Hidden to Locked: the check. Locked to Hidden: none, saved |  |
| CEDT-12 | Editor of a protected card closes on a lock | iOS CardEditorView.swift | same | Editor closed after the lock: ['Navigate up', 'Family', 'Pray', 'More options', 'Dad, No prayers yet'] |  |
| CEDT-13 | Editor of a new card stays on a lock | iOS CardEditorView.swift | same | New Card 'Nora' still there |  |
| CEDT-14 | Typed text after process death | no iOS rule | same | Process ended with Off: 'Nora' is back. With Hidden chosen: the editor is closed, ['Filter', 'Show confidential cards', 'Collections', 'Search'] |  |

### Collection editor and deleting a collection

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| BEDT-1 | Empty, all-space or over 50 characters turns Save off | iOS PK/Cards/CollectionStore.swift validated | same | Save for empty, spaces, 51, 50 letters, 50 emoji: [False, False, False, True, True] |  |
| BEDT-2 | An old name over 50 blocks even a protection change | iOS CollectionEditorModel.swift | same | 60 letter name, protection on: Save False, 49 letters: True |  |
| BEDT-3 | Duplicate name alert | iOS CollectionEditorModel.swift | same | {'Family': ['Duplicate Collection Name', "A collection named 'Family' already exists. Please choose a different name.", True], 'Archived': ['Duplicate Collection Name', "A collection named 'Archived' already exists. Please choose a different name.", True], 'System': ['Duplicate Collection Name', "A collection named 'System' already exists. Please choose a different name.", True]} |  |
| BEDT-4 | Duplicate check is case sensitive | iOS index CardBox_Name | same | 'family' beside 'Family' saved: ['Family', '3', '3 cards', 'family', '0', '0 cards', 'Work, locked'] |  |
| BEDT-5 | Hidden name while locked gives way: "Family 2" | iOS renameHiddenCollection | same | Locked, new 'Secret': saved without a question. Unlocked: ['Secret', 'Secret 2'] |  |
| BEDT-6 | The same while unlocked gives the alert | iOS renameHiddenCollection callers | same | ['Duplicate Collection Name', "A collection named 'Secret' already exists. Please choose a different name."] |  |
| BEDT-7 | A 50 letter hidden name keeps the limit | iOS renameHiddenCollection | same | Hidden one is renamed to 48 letters and ' 2', the new one keeps the 50 |  |
| BEDT-8 | Cards take the collection's setting only with no own setting | iOS PK/Confidential ProtectionPolicy | same | Family Hidden: gone while locked. Lena's own Locked stays: ['Locked', 'The card shows as “Protected” until you unlock with your fingerprint, face or screen lock.', 'Confidential cards unlocked'] |  |
| BEDT-9 | Lowering collection protection asks for the owner | iOS CollectionEditorModel.swift | same | The phone's check; cancelled: nothing saved, editor open |  |
| BEDT-10 | A lock closes the editor of a Hidden collection only | iOS CollectionEditorView.swift | same | Editor of Work stays after a lock, that of Secret closes |  |
| BEDT-11 | Retry after a name saved but protection failed | iOS would report a duplicate name | differs (kept-7) | ["Couldn't Save", 'Error code: 1811, message: disk'], then Save again: 1 collection 'Fresh', ['Fresh, locked', 'Work, locked', 'Collection saved'] |  |
| BEDT-12 | Delete choices | iOS deleteCollectionDialog | same | ['Delete “Family”?', 'Delete All Cards & Prayers', 'Cancel', 'Unassign Cards'] |  |
| BEDT-13 | Unassign Cards | iOS CollectionStore.delete | same | Loose Cards: ['Navigate up', 'Loose Cards', 'Pray', 'More options', 'Dad, No prayers yet', 'Mom, 3 active prayers, Momone, Momthree', 'Collection deleted', 'New Card'] |  |
| BEDT-14 | Unassign from a protected collection drops that protection | iOS CollectionStore.delete | same | Work deleted with Unassign after the check, locked: ['Navigate up', 'Loose Cards', 'Pray', 'More options', 'Boss, 1 active prayer, Bossprayer', 'New Card'] |  |
| BEDT-15 | Delete All removes cards and prayers, not archived cards from it | iOS CollectionStore.delete | same | Cards left Quick Add,Dad,Kay, Mom's prayers 0, Dad unarchived to Loose Cards |  |
| BEDT-16 | Delete All with a protected card inside, while locked | iOS CollectionDeleteFlow.swift delete | differs (decided by #662 and #699) | Locked, Hugo inside: the phone's check first; cancelled: all stays |  |
| BEDT-17 | Protected collection asks for the owner before a delete | iOS requiresOwnerVerificationToDelete | same | The phone's check; cancelled: Work stays |  |
| BEDT-18 | "Collection deleted" from the editor's Delete | iOS announces only in CollectionDeleteFlow | differs (kept-8) | Delete in the editor says ['Collection deleted'] |  |
| BEDT-19 | System and Archived cannot be edited or deleted | iOS CollectionRowMenu.actions | same | Long press and tap on System: no menu, no editor |  |

### Move To and card picker

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| MOVE-1 | Order: Loose Cards, then A to Z, no System or Archived | iOS CollectionProtection.moveTargets | same | Order ['Close sheet', 'Drag handle', 'Move To', 'Loose Cards', 'Alpha', 'Family', 'Secret', 'Work'], no System, no Archived |  |
| MOVE-2 | While locked: Hidden left out, Locked shown with a lock | iOS moveTargets | same | Locked: ['Close sheet', 'Drag handle', 'Move To', 'Loose Cards', 'Alpha', 'Family', 'Work, locked', 'Work']. Unlocked: ['Close sheet', 'Drag handle', 'Move To', 'Loose Cards', 'Alpha', 'Family', 'Secret', 'Work'] |  |
| MOVE-3 | Moving into protection needs no check | iOS moveLowersProtection | same | Mom into Work, locked: no check; then ['Navigate up', 'New Prayer', 'Edit Card', 'More options', 'Mom, Work, Not prayed yet', 'Mom', 'Work', 'Not prayed yet'] |  |
| MOVE-4 | Moving out asks when protection drops | iOS moveLowersProtection | same | Lena (own Locked) to Alpha: no check. Boss out of Work: the phone's check, cancelled: stays |  |
| MOVE-5 | Result message names the target, unless it became hidden | iOS moveTargetName | same | 'Moved 1 card to Alpha'. Into Secret: ['Moved 1 card to Secret'], after a lock nothing names Secret |  |
| MOVE-6 | A lock while the sheet is open removes Hidden names | iOS DetailEditorSheets.swift | same | Secret in the sheet while unlocked; after the screen was off and on: ['Close sheet', 'Drag handle', 'Move To', 'Loose Cards', 'Family', 'Work, locked', 'Work'] |  |
| MOVE-7 | Picker, locked: Locked row says "Protected", unlocks, picks | iOS Cards/CardPickerView.swift | same | Passed: Lena is picked, typed text kept |  |
| MOVE-8 | Picker search never finds a protected name while locked | iOS CardPickerView.swift | same | Locked, picker, 'Lena': ['Navigate up', 'Select Card', 'Lena', 'Search', 'Clear text', 'No Results for “Lena”', 'Check the spelling or try a new search.', 'No Results for “Lena”'] |  |
| MOVE-9 | A protected pick is cleared on a lock | iOS CardPickerView.swift | same | After a lock the card is no longer named, the text stays |  |

### Protection, lock, process death, secure window

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| PROT-1 | Show or Hide Confidential, with announcement | iOS Confidential/ConfidentialSession.swift toggle | same | 'Confidential cards unlocked', then 'Confidential cards locked' without a question | Tap the lock, pass the check, tap again |
| PROT-2 | Locked at every launch | iOS ConfidentialSession.swift | same | After unlock, stop, open: Lena is 'Protected' |  |
| PROT-3 | Locks when the app leaves the foreground | iOS AppShell.swift scenePhase background | same | Home and return: locked |  |
| PROT-4 | A glance at Recents | 1.7.2 App.xaml.cs OnWindowDeactivated | same | Native stays unlocked after a glance and locks when the app is left for the launcher. 1.7.2 does the same on Android 16: Lena and Hugo still show after the glance, and the cards are masked after Home | pp_api36 and 1.7.2. Unlocked on Cards, Recents opened for 1.5 s and 4 s, Back. Native and 1.7.2 with the same data |
| PROT-5 | Screen off locks | iOS background | same | Screen off and on: locked |  |
| PROT-6 | A rotation does not lock | no iOS rule | same | Still unlocked and the same page | Unlock, open Lena, rotate |
| PROT-7 | A lock closes the page of a protected card or prayer, in every tab | iOS CardsView.swift relockCount, DetailEditorSheets.swift | same | Lena open in Cards and her prayer in Prayers; after the lock Prayers shows ['Prayer Time', 'Filter', 'Show confidential cards', 'Answered', 'All', 'Active'], Cards shows ['Navigate up', 'Family', 'Pray', 'More options', 'Dad, No prayers yet', 'Protected, locked'] |  |
| PROT-8 | A lock closes the open page of a Locked or Hidden collection | iOS CardsView.swift CollectionProtection.selection | same | Work open, lock: ['Filter', 'Show confidential cards', 'Collections'] |  |
| PROT-9 | A lock closes an open delete question for a Hidden collection | iOS CollectionDeleteFlow.pending | same | Question with Secret open, screen off and on: ['Filter', 'Show confidential cards', 'Collections', 'Search', 'Search Cards'] |  |
| PROT-10 | Settings returns to its opening page after a lock | brief, Settings screens | same | Settings > Collections, Home, return: ['App Settings', 'Collections', 'Backup & Restore', 'Help', 'About'] |  |
| PROT-11 | Process death never brings back a protected page | no iOS rule | same | Lena's page open, process ended, reopened from Recents: no Lena in four reads of the screen, app locked |  |
| PROT-12 | Screenshots and Recents are blank when any protected card exists | 1.7.2 MauiProgram.cs FLAG_SECURE | same | Black share: {'locked': 1.0, 'unlocked': 1.0, 'sheet': 1.0, 'empty protected collection': 1.0, 'L': 1.0, 'off': 0.0, 'deleted': 0.0} |  |
| PROT-13 | A protected collection with no cards does not blank the screen | iOS PrivacyCoverPolicy | same | Screenshots show the app in 12 of 13 pictures; one was black in the first seconds after a start, when the app is still asking the database | Only Work, Locked and empty |
| PROT-14 | PIN when the device has no screen lock | iOS PinFallbackFlow.swift | same | Set PIN 135790 unlocks, Secret shows |  |
| PROT-15 | Cancelled check changes nothing | iOS ConfidentialSession.swift | same | Still locked, no message | Cancel the phone's check |

### 1.7.2 card features

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| OLDC-1 | "Imported" mark on a card | 1.7.2 PrayerCardsPage.xaml, AccessibleCardHeader | missing (code-4, backlog #794) | No 'Imported' mark. Backlog #794 | Import a shared card, open its collection |
| OLDC-2 | "System" badge on a card | 1.7.2 PrayerCardsPage.xaml | changed by brief (What the app does) | No 'System' badge; the title 'System' and a note stand there. Left out by decision (#805: only the tag note is added) | Open System > Quick Add |
| OLDC-3 | Select cards from several collections at once | 1.7.2 PrayerCardsViewModel | missing (code-5, backlog #795) | Selection is inside one collection. Backlog #795 | Collections: select cards |
| OLDC-4 | Question before archiving | 1.7.2 "Archive Card?", "Archive Cards?" | differs (decided by #665) | Archives at once, no question | Archive Mom |
| OLDC-5 | Cards open in place, sections fold | 1.7.2 PrayerCardsPage.xaml | changed by brief (Collections, a collection, a card) | Each opens a page | Tap Family, then Mom |
| OLDC-6 | Sharing an unlocked protected card | 1.7.2 CanShare | changed by brief (Protected cards) | No Share on a protected card | Unlocked, open Lena |

### Shell and navigation

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| SHEL-1 | Five tabs in order Home, Cards, Prayers, Tags, Settings | iOS AppTab | same | ['Home', 'Cards', 'Prayers', 'Tags', 'Settings'], Home's page shows |  |
| SHEL-2 | Each tab keeps its own page stack | iOS AppShell paths | same | Sarah's page still shows |  |
| SHEL-3 | Tapping the chosen tab returns to its first screen, then scrolls to top | iOS system tab behavior | same | On Sarah's page Cards returns to Collections; on a scrolled Collections it goes to the top |  |
| SHEL-4 | System back: one page up, then Home, then leaves the app | brief, Android conventions | changed by brief (Android conventions) | Back: [['Navigate up', 'Church', 'Pray'], ['Filter', 'Show confidential cards', 'Collections'], ['Prayer Time', 'Not prayed yet', 'Today'], 'left the app: com.google.android.apps.nexuslauncher/.NexusLauncherActivity'] |  |
| SHEL-5 | Back in Prayer Time closes the session and records nothing for the face on screen | iOS Close button | same | Home shows 'Not prayed yet', no entry in the history | Start All Prayers, Back on card 1 |
| SHEL-6 | Back on the choice sheet, Choose Cards, By Tags, By Collection | iOS dismiss | same | Back closes each; opened again nothing is checked: {'Choose Cards…': [], 'By Tags…': [], 'By Collection…': []} |  |
| SHEL-7 | No page opens over an open editor | iOS sheets | same | The editor is still on top with 'Abc' after the phone was locked and unlocked |  |
| SHEL-8 | Opening state and failed state with Try Again | iOS AppShell `.opening`, `.failed` | same | 'Can't Open Your Prayers' with Try Again; file put back, Try Again: ['Prayer Time', 'Not prayed yet', 'Today'] |  |
| SHEL-9 | A replaced database clears every stack and shows Home | iOS restore | same | Dad was open on Cards. After the restore Cards shows Collections |  |
| SHEL-10 | Tab and pages survive process death | Android need, iOS does not restore | changed by brief (D2) | Process ended, reopened: ['Navigate up', 'New Prayer', 'Edit Card', 'Share', 'More options', 'Sarah, Church, Not prayed yet'] |  |
| SHEL-11 | A lock cuts pages of protected cards, others stay | iOS `closeProtectedContent` | same | Ben's page is gone after a lock (['Navigate up', 'Church', 'Pray', 'More options']), Sarah's stays |  |
| SHEL-12 | A lock closes the Collections page in Settings only | iOS AppShell onChange isUnlocked | same | Collections closes to the Settings list, Help stays: ['Navigate up', 'Help', 'Take the Tour Again', 'How do I create a prayer card?'] |  |
| SHEL-13 | The notification question waits for a clear screen | iOS `isSheetUp` loop | same | Editor open: no question. After it closed: ['Prayer Time', 'Would you like to pray for your recently notified prayers now?', 'Cancel', 'Pray Now'] |  |

### Prayer Time: starting

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| PTST-1 | Choices: All Prayers, Choose Cards, By Tags, By Collection, the last two only with prayers | iOS PrayerTimeLauncherModifier | same | Four rows with base B. Tag removed: ['Close sheet', 'Drag handle', 'Prayer Time', 'All Prayers', 'Choose Cards…', 'By Collection…'] |  |
| PTST-2 | Home button with nothing to pray | iOS HomeView `.disabled(unanswered == 0)` | changed by brief (What the app does; design spec, Affordances) | Empty data: the message shows |  |
| PTST-3 | Locked, and every active prayer is protected | 1.7.2 `LaunchPrayerTimeAsync` plus `AuthenticateAsync` | differs (decided by #683 and #703) | ['There are no active prayers to pray for.'] |  |
| PTST-4 | All Prayers leaves out Archived Cards | iOS `items(.all)`, 1.7.2 same | same | Ben archived: [['Loose Cards', 'Zoe', 'Travel'], ['Church', 'Sarah', '1 of 2', 'Job'], ['Church', 'Sarah', '2 of 2', 'Surgery'], ['Family', 'Anna', 'Sleep', 'Card 3 of 4. Anna'], ['System', 'Quick Add', 'Inquick', 'Card 4 of 4. Quick Add'], ["You've prayed through all your cards", 'Done', 'Prayer session complete']] |  |
| PTST-5 | By Tags leaves out Archived Cards | iOS `items(.tags)` | differs (decided by #685) | Anna archived, Urgent: [['Sarah', 'Job'], ['Done', 'Prayer session complete']] |  |
| PTST-6 | Several tags means any of them | iOS `tagIds.isDisjoint` | same | Urgent and Work: [['Ben', 'Exams'], ['Sarah', 'Job', 'Card 2 of 3. Sarah'], ['Anna', 'Sleep', 'Card 3 of 3. Anna'], ['Done', 'Prayer session complete']] |  |
| PTST-7 | Choose Cards lists only cards with active prayers, not archived, not masked | iOS `eligibleCards` | same | ['Close', 'Choose Cards', 'Start', 'Search', 'Search Cards', 'Loose Cards', 'Zoe', '1', '1 prayer', 'Church', 'Sarah', '2', '2 prayers', 'Family', 'Anna', '1', '1 prayer'] |  |
| PTST-8 | Choose Cards says how many are checked | iOS `subtitle(forSelected:)`, 1.7.2 `StartButtonText` | differs (decided by #684) | Two checked, no count: ['Close', 'Choose Cards', 'Start', 'Search', 'Search Cards'] |  |
| PTST-9 | Checked cards hidden by a search still count | iOS ChooseCardsSheet | same | Sarah, then Zoe found by search: [['Zoe', 'Travel'], ['Sarah', '1 of 2'], ['Sarah', '2 of 2'], ['Done', 'Prayer session complete']] |  |
| PTST-10 | Start is off until something is chosen | iOS `.disabled(selected.isEmpty)` | same | Start before and after a choice: {'Choose Cards…': (False, True), 'By Tags…': (False, True), 'By Collection…': (False, True)} |  |
| PTST-11 | A Locked collection is listed with a lock and no count | iOS `collectionOptions` | same | ['Close', 'By Collection', 'Start', 'Church', '3', '3 prayers', 'Family, locked', 'Family'] |  |
| PTST-12 | A Hidden collection is not listed while locked | iOS `rootState` | same | ['Close', 'By Collection', 'Start', 'Church', '3', '3 prayers'] |  |
| PTST-13 | Owner check on every start with protected prayers, also unlocked | iOS `verifyOwner`, 1.7.2 #255 | same | Unlocked already, the check still appears; passed: [['Zoe', 'Travel'], ['Ben', 'Exams'], ['Sarah', '1 of 2'], ['Sarah', '2 of 2'], ['Anna', 'Sleep'], ['Done', 'Prayer session complete']] |  |
| PTST-14 | Cancelled owner check starts with the unprotected prayers | iOS `items(for:session:)` | same | Cancelled: [['Zoe', 'Travel'], ['Sarah', '1 of 2'], ['Sarah', '2 of 2'], ['Anna', 'Sleep'], ['Done', 'Prayer session complete']] |  |
| PTST-15 | A chosen scope with no readable prayer starts nothing | iOS `PrayerSession.init?` | same | Locked Family chosen, the phone's check cancelled: ['Prayer Time', 'Not prayed yet', 'Today', 'Friday, January 1'] |  |
| PTST-16 | A failed read shows an error and no session | iOS alert | same | ["Couldn't Start Prayer Time", 'Error code: 1, message: no such table: PrayerRequest', 'OK'] |  |
| PTST-17 | Session order | iOS PrayerStore `loadItems` | differs (decided by #676 and #683) | Order: ['Zoe', 'Sarah', 'Sarah', 'Anna', 'Quick Add', 'Done'] |  |
| PTST-18 | Prayers on one card run by title | iOS `precedesOnCard` | same | Job above Surgery: Sarah 1 of 2 Job, 2 of 2 Surgery, or together upright |  |
| PTST-19 | It's Been a While keeps its own order | iOS `.prayers(ids)` | same | Session from that list starts with Ann's A1, the longest wait |  |

### Prayer Time: in the session

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| PTSE-1 | "Card 2 of 6" at the top | iOS `countText`, brief | differs (decided by #676) | Top shows the collection: ['Close Prayer Time', 'Loose Cards', 'Auto advance'] |  |
| PTSE-2 | Go to any card from the top, by collection | not in iOS 2.0.0 | differs (decided by #676) | List ['Close sheet', 'Drag handle', 'Loose Cards', 'Zoe', 'Church', 'Ben', 'Sarah']. Anna chosen: ['Family', 'Anna', 'Sleep', 'Card 4 of 4. Anna']. Left card recorded: Travel:1 |  |
| PTSE-3 | Prayers that do not fit go to another face, "1 of 2" | iOS `faceRanges` | same | Faces ['1 of 6', '2 of 6', '3 of 6', '4 of 6', '5 of 6', '6 of 6', 'Prayer session complete'], all 14 prayers once: 12 titles |  |
| PTSE-4 | One prayer for each face at the large text sizes | iOS `isAccessibilitySize` | same | ['Church', 'Sarah', '1 of 2', 'Job', 'Card 2 of 2. Sarah. 1 of 2'], ['Church', 'Sarah', '2 of 2', 'Surgery', 'Card 2 of 2. Sarah. 2 of 2'] |  |
| PTSE-5 | Edges under the card, up to three, one for each face left | iOS `edgeCount` | same | See the picture PTSE-3-1 |  |
| PTSE-6 | Mark a prayer answered and undo it | iOS circle, `toggleAnswered` | differs (decided by #678) | Menu ['Mark Answered'], then ['Mark Active']; no circle |  |
| PTSE-7 | A prayer answered in the session stays on its face and is still recorded | iOS `next` uses `face.items` | same | Job stays on the face, answered (1/1), history Exams:1 Job:1 Surgery:1 Travel:1 |  |
| PTSE-8 | Marking answered stops its reminder | iOS `reconcile()` | same | Marked answered: alarms left [] |  |
| PTSE-9 | A failed mark shows an error and changes nothing | iOS `errorMessage` | same | ["Couldn't Mark Answered", 'Error code: 1811, message: disk', 'OK'] |  |
| PTSE-10 | Next records the face, then moves | iOS `next` | differs (decided by #678) | Nothing checked: all prayers of the face. Only Job checked on Sarah: Exams:1 Job:1 Travel:2 |  |
| PTSE-11 | Recording clears Recently Notified | iOS `recordPrayed` | same | After praying them Recently Notified holds: '' |  |
| PTSE-12 | Failed recording: Try Again or Continue Without Recording | iOS recordingFailure | same | ["Couldn't Record Prayer", 'Error code: 1811, message: disk', 'Try Again', 'Continue Without Recording']; Try Again shows it again; Continue: Ben, history empty |  |
| PTSE-13 | Two fast taps on Next record once | iOS runs on the main thread | same | Next tapped twice at once on Zoe: Travel:1, page ['Ben', 'Exams'] |  |
| PTSE-14 | Previous records nothing | iOS `previous` | same | Next, Previous: Travel:1 |  |
| PTSE-15 | Back then forward records again | iOS and 1.7.2 | same | Next, Previous, Next: Travel:2 |  |
| PTSE-16 | Previous is off on the first face and absent at the end | iOS `isFirst`, `barControls` | same | First face: Previous enabled=False. End: only Done |  |
| PTSE-17 | Swipe left is next, right is previous, short drags do nothing | iOS `IndexCardSwipe`, 50 pt | same | left Zoe to Ben, right Zoe, short drag Zoe |  |
| PTSE-18 | End text | iOS fixed text | differs (decided by #676) | ["You've reached the end of your cards", 'Done', 'Prayer session complete'] |  |
| PTSE-19 | Previous from the end goes back to the last face | iOS swipe | same | Swipe right at the end: ['Family', 'Anna', 'Sleep', 'Card 4 of 4. Anna'] |  |
| PTSE-20 | Cards cross-fade with animations removed | iOS Reduce Motion, brief | same | With animations removed the card fades in place, with them it slides | Remove animations on, Next, filmed; the same with animations |
| PTSE-21 | A rotation or fold keeps the face with the first prayer | iOS `regroup` | same | Landscape face began with P01 title; after turns: ['Church', 'Sarah', '3 of 14', 'P01 title', 'Long details of this prayer that go on for a while so that it needs more lines on the card. Long details of this prayer that go on for a while so that it needs more lines on the card. '] |  |
| PTSE-22 | Phone opens in landscape and can be turned | brief, 1.7.2 `LockLandscape` | changed by brief (Prayer Time) | Phone upright, start: opens in landscape (2424x1080) |  |
| PTSE-23 | Landscape Mode off keeps portrait | brief | changed by brief (Prayer Time) | Landscape Mode off: portrait 1080x2424, also with the phone turned sideways |  |
| PTSE-24 | The phone returns to portrait after Prayer Time | iOS, 1.7.2 `ApplyDefault` | same | Home is upright again after the session |  |
| PTSE-25 | The screen is not kept on | iOS and 1.7.2 have no keep-awake code | same | Screen timeout 15 s, card left open 24 s: mWakefulness=Asleep |  |
| PTSE-26 | A lock closes a session that holds a protected prayer | iOS `holdsProtectedPrayers` | same | With a prayer of Locked Ben: Home shows. Without: the session stays on Zoe |  |
| PTSE-27 | Session after process death | iOS does not restore it | changed by brief (D2) | Process ended on card 3 with auto advance on: ['Church', 'Sarah', '1 of 2', 'Job', 'Resume'], Resume shows |  |

### Prayer Time: auto advance

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| PTAA-1 | Off at the start of every session | iOS | same | 35 seconds: still Zoe, nothing recorded |  |
| PTAA-2 | 30 seconds, 1 minute, 2 minutes. The choice is kept | iOS `autoInterval` | same | 1 Minute chosen, closed, started again: stored ['60'], menu [('', ['CHECKED'])] |  |
| PTAA-3 | A stored value outside the three counts as 30 | iOS `autoInterval(stored:)` | same | The menu shows 30 Seconds checked [PTAA-3.png] | AutoModeIntervalSeconds 45 stored, Prayer Time started |
| PTAA-4 | The timer records and moves as Next does | iOS | same | Card 2 (Ben) after about 29 seconds, Travel:1 recorded |  |
| PTAA-5 | Last card: records, shows the end, turns off | iOS | same | Last card: recorded, end shown; swiped back: auto advance off, ['Close Prayer Time', 'Family', 'Auto advance', 'Anna', 'Sleep'] |  |
| PTAA-6 | Pause holds, Resume starts a full interval | iOS | same | Paused 38 seconds: still Ben. Resume: moved after 29 seconds |  |
| PTAA-7 | Leaving the app pauses it, returning leaves it paused | iOS scenePhase | same | After Home for a while: Zoe, ['Resume'] |  |
| PTAA-8 | Rotation does not pause it | iOS | same | After a turn: ['Pause'] |  |
| PTAA-9 | A failed recording pauses it | iOS `isPaused` | same | One dialog after 30 seconds: ["Couldn't Record Prayer", 'Error code: 1811, message: disk', 'Try Again']. Then ['Resume'] |  |
| PTAA-10 | The timer waits while the list of cards or a mark error is open | iOS has no hold for a mark error | differs (kept-9) | No move and no record behind the list | Auto advance on, list of cards open 40 seconds |
| PTAA-11 | Seconds left on screen | 1.7.2 `CountdownDisplay` only | changed by brief (What the app does; design spec, Gap resolution 14) | No seconds shown: ['Close Prayer Time', 'Church', 'Auto advance', 'Ben', 'Exams', 'More options, Exams', 'I Prayed, Exams', 'I Prayed', 'Previous', 'Pause', 'Next'] |  |

### Reminders: times

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| REMT-1 | Never (one time), future | iOS ReminderTrigger | same | One note 'Travel', no alarm left for it afterwards, none the next day | Travel, Never, a few minutes ahead |
| REMT-2 | One time in the past sets no alarm | iOS, 1.7.2 `fire <= Now` return | same | One time at 9:00, opened at 10:00: alarms [] |  |
| REMT-3 | Daily, next time today or tomorrow | iOS | same | Daily 9:00, opened at 10:00: 2027-01-02 09:00:00, at 8:00: 2027-01-01 09:00:00 |  |
| REMT-4 | Weekly with a stored weekday | iOS | same | Weekly Saturday 9:00, Friday: 2027-01-02, after it: [('2027-01-09 09:00:00', '+1h0m0s0ms')] |  |
| REMT-5 | Weekly without a stored weekday | iOS 2.0.0 uses the next time from now | changed by brief (Reminders and notifications) | Alarm Sunday Jan 3, the weekday of its first fire (Sunday Dec 6) | Weekly 6:00 with no weekday, made on Saturday Dec 5 at 8:00 |
| REMT-6 | Monthly day 29, 30 or 31 in a short month | iOS clamp | same | Monthly 31: April 2: 2027-04-30 09:00:00, February 2: 2027-02-28 09:00:00, after April 30: 2027-05-31 09:00:00 |  |
| REMT-7 | Yearly on February 29 | iOS, 1.7.2 `NextYearlyFire` | same | Yearly Feb 29: in January 2027: [('2027-02-28 09:00:00', '+1h0m0s0ms')], in January 2028: [('2028-02-29 09:00:00', '+1h0m0s0ms')] |  |
| REMT-8 | Year end | iOS | same | December 31 23:00, daily: 2027-01-01 09:00:00, monthly 5: 2027-01-05 09:00:00 |  |
| REMT-9 | Missing hour or minute uses Default Reminder Time | iOS | same | Null hour and minute, default 7:30: [('2027-01-01 07:30:00', '+1h0m0s0ms')] |  |
| REMT-10 | Clock goes forward over the time | iOS | same | Daily 2:30, opened March 13: [('2027-03-14 03:00:00', '+1h0m0s0ms')] |  |
| REMT-11 | Clock goes back over the time | iOS | same | Daily 1:30, opened November 6: one alarm at ['2027-11-07 05:30:00+00:00'], the first 1:30 (EDT) |  |
| REMT-12 | Time zone change rebuilds the alarms | iOS calendar triggers, brief | same | Chicago: 2027-01-04 09:00:00, New York: 2027-01-04 09:00:00, without opening the app |  |
| REMT-13 | Time set by hand rebuilds the alarms | brief | same | Clock set by hand to 8:58:40, daily 9:00: [('1', 'Practicing Prayer', 'Job')] at 09:01:00, alarms then [('2027-01-03 09:00:00', '+1h0m0s0ms')] |  |

### Reminders: alarms, notifications, permission

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| REMA-1 | Alarms return after an update from 1.7.2 without opening | brief, upgrade contract | same | the alarms of the native app were set after the update, before anything started the app | release APK of `669a5fe2` installed over 1.7.2 by `android/scripts/upgrade-gate.sh` |
| REMA-2 | Alarms return after a reboot | brief | same | Reminder at 15:56, restarted, app not opened: shown by 15:58 (inexact alarm) |  |
| REMA-3 | Exact when allowed, otherwise inexact while idle | brief D12 | changed by brief (D12) | The alarm is inexact with a window; the note came 0 to 3 minutes late in the runs above | Alarms & reminders not allowed, app opened |
| REMA-4 | Doze | brief D12 | same | Came 55 s after its time while the phone was in deep idle | Daily reminder 3 minutes ahead, screen off, force-idle |
| REMA-5 | Two reminders in the same minute both show, once each | iOS separate requests | same | Two notifications at once, titles Practicing Prayer, texts Job and Exams, each once; next alarms set for tomorrow | Job and Exams daily at the same minute, app closed |
| REMA-6 | A reminder missed while the phone was off | iOS system | same | The note came once, when Android told the app about the start, 3 minutes after the unlock on this emulator. Nothing before the unlock | Phone with a PIN restarting over 18:11, unlocked at 18:19 |
| REMA-7 | Answered prayer gets none | iOS `.active` | same | Answered: its alarm goes (7 to 6), active again: back (7), answered at the time: no note |  |
| REMA-8 | Deleted prayer with a pending alarm | iOS rebuild | same | Surgery deleted before its time: no note |  |
| REMA-9 | Archived card's prayers | iOS and 1.7.2 still remind | differs (decided by #613 and #687) | Anna archived: no note |  |
| REMA-10 | Protected prayer says "Time to pray" | iOS generic body | same | The note says 'Time to pray'. After the check Exams' page opens without a question, Back: ['Prayer Time', 'Not prayed yet', 'Today'] (#799 holds) | Exams on Locked Ben fires, tap, pass the check |
| REMA-11 | Protection added after the alarm was set | iOS rebuild | same | Ben locked after the alarm was set: [('0', None, None), ('3', 'Practicing Prayer', 'Time to pray'), ('5', 'Practicing Prayer', 'Travel'), ('7', 'Practicing Prayer', 'Time to pray')] |  |
| REMA-12 | Allow Notifications off removes pending and shown ones | iOS `notificationsTurnedOff` | same | One shown, one pending, switched off: notes [], alarms [] |  |
| REMA-13 | Allow Notifications on again rebuilds | iOS | same | On again: [('2027-01-01 19:00:00', '0')] |  |
| REMA-14 | Permission refused in the system: note and Open Settings | iOS | same | Note ['Notifications', 'Allow Notifications', 'Notifications are turned off in Settings.'], button opens com.android.settings/.Settings$AppNotificationSettingsActivity |  |
| REMA-15 | No permission question on a new install with no reminder | iOS NotificationPromptPolicy | same | New install, Get Started: ['Create Your First Prayer Card', 'Give it a name , a person, a topic, or a place.', 'Close', 'Filter'], no system question |  |
| REMA-16 | The question comes when the first reminder is turned on | iOS | same | System question at the first reminder: ['Allow Practicing Prayer to send you notifications?', 'Allow', 'Don’t allow'] |  |
| REMA-17 | Updated person with reminders and no decision is asked once on a clear screen | iOS `requestNotificationPermissionIfNeeded` | same | Reminders and no decision: ['Allow Practicing Prayer to send you notifications?', 'Allow', 'Don’t allow'] |  |
| REMA-18 | That question closed without a choice | iOS turns the setting off on every no | differs (decided by #688) | Closed with Back. App Settings: [('', ['CHECKED']), ('', ['CHECKED']), ('', ['SELECTED'])] |  |
| REMA-19 | Tap question with Cancel and Pray Now | iOS AppShell alert, brief | same | App background: ['Prayer Time', 'Would you like to pray for your recently notified prayers now?', 'Cancel', 'Pray Now'] | run-8 |
| REMA-20 | Pray Now opens the Recently Notified prayers | iOS | same | Job and Travel fired, Pray Now: [['Zoe', 'Travel'], ['Sarah', 'Job', 'Card 2 of 2. Sarah'], ['Done', 'Prayer session complete']] | run-8 |
| REMA-21 | No question when only protected prayers were notified | iOS, brief | same | Only Exams on Locked Ben fired, tapped: the phone's check (#799). Cancelled: the app opens, no question: ['Prayer Time', 'Not prayed yet', 'Today'] |  |
| REMA-22 | Recently Notified holds 24 hours, unanswered, not prayed since | iOS `recentlyNotifiedIds` | same | Job fired: Job. 25 hours later: '' |  |
| REMA-23 | Recently Notified for weekly and monthly follows the day the prayer was created | iOS 2.0.0 same, brief "Not carried over" #529 | same | Recently Notified lists Job for the day it fired and a tap asks Pray Now, as iOS 2.0.1 (#797 holds). The behavior list expected the old rule | Created on a Wednesday, weekly on today's weekday; the note comes |
| REMA-24 | A failed read or write while rebuilding | iOS logs and leaves alarms | same | Rebuild with an unreadable row: alarms before [('2027-01-01 19:06:00', '+44m27s948ms')], after [('2027-01-01 19:06:00', '+44m27s948ms')] |  |

### Onboarding

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| ONBO-1 | Welcome on first launch, Get Started opens Cards | iOS WelcomeSheet | same | Cards with the tip ['Create Your First Prayer Card', 'Give it a name , a person, a topic, or a place.'] |  |
| ONBO-2 | Skip Tour ends the tour for good | iOS `skip` | same | After Skip Tour and a new start: no Welcome, no tour tip |  |
| ONBO-3 | Tip order: card, prayer, Prayer Time | iOS stages | same | New Prayer opened: tip 2 goes. Home: ['Prayer Time', 'Pray through your prayers one by one.'] |  |
| ONBO-4 | Doing a later step first does not move the tour | iOS `guard self.stage == stage` | same | After Quick Add and Prayer Time on Home: ['Create Your First Prayer Card'] |  |
| ONBO-5 | The tip's Close moves to the next step | iOS `watch` | same | Tip 1 closed, a card opened: ['Add a Prayer', 'Add your first prayer to this card.'] |  |
| ONBO-6 | The step survives a restart | iOS stored stage | same | After a stop: ['Add a Prayer', 'Add your first prayer to this card.'] |  |
| ONBO-7 | 1.7.2 steps are mapped | iOS `OnboardingStage(step:)` | same | Tip 1 shows on Cards | OnboardingStep NameCard stored as 1.7.2 stores it, app opened on Cards |
| ONBO-8 | The tour reaches Prayer Time with nothing to pray | iOS disabled button | changed by brief (What the app does; design spec, Affordances) | Nothing to pray: ["Couldn't Start Prayer Time", 'There are no active prayers to pray for.'], the tip stays ['Prayer Time'] |  |
| ONBO-9 | Collections tip once, after the card tip | iOS `bannerDismissed` | same | Tour skipped, one card: ['Collections', 'Collections help you organize your cards.', 'Close']; closed, new start: [] |  |
| ONBO-10 | Opened from a share link: Welcome waits | iOS `markDeepLinkSession` | same | By a link: no Welcome, ['Prayer Time', 'Not prayed yet', 'Today']. Next start: ['Welcome to Practicing Prayer', "Let's set up your first prayer card.", 'Got a shared prayer? Tap the link again to open it here.'] |  |
| ONBO-11 | Take the Tour Again | iOS `replay` | same | Take the Tour Again, Get Started: ['Create Your First Prayer Card', 'Give it a name , a person, a topic, or a place.']; cards kept: 1 |  |
| ONBO-12 | Take the Tour Again after a share link opened the app | 1.7.2 `Reset` worked, iOS 2.0.0 does not | same | Opened by a link, form closed, Help, Take the Tour Again: ['Welcome to Practicing Prayer', "Let's set up your first prayer card.", 'Got a shared prayer? Tap the link again to open it here.'] (#807 holds) |  |
| ONBO-13 | A closing screen at the end of the tour | 1.7.2 OnboardingCompletePopup | changed by brief (Onboarding) | Tip ['Prayer Time', 'Pray through your prayers one by one.'], tour finished in Prayer Time: nothing more shows |  |

### Settings, Help, About, diagnostic log

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| SETT-1 | Defaults: notifications on, 9:00, 30 days, landscape on | iOS AppPreferences | same | Notifications on, 9:00 AM, 30 days, Landscape on: [['CHECKED'], ['CHECKED'], ['SELECTED']] |  |
| SETT-2 | 1.7.2 values are kept | brief, Settings keys | same | 1.7.2 set to 45 days, 7:15 AM and notifications off, its settings file and database opened by the native app (the kit's two builds have different signers, so adb cannot update in place): the app shows ['It’s Been a While After 45 Days'], the switch is off, stored [('AllowNotifications', 'false'), ('DefaultNotifyMinute', '15'), ('OverdueDayThreshold', '45'), ('DefaultNotifyHour', '7')] [SETT-2.png] |  |
| SETT-3 | Days go from 1 to 365 | iOS Stepper | same | [(['It’s Been a While After 1 Day'], False), (['It’s Been a While After 365 Days'], False)] |  |
| SETT-4 | A stored 0 or less counts as 1 | iOS `max(1, ...)` | same | Stored 0, Travel prayed 3 days ago, others new: {'last': 'Last prayed December 29, 2026', 'It’s Been a While': 1, 'Unanswered': 5, 'Active Cards': 4} |  |
| SETT-5 | A stored value over 365, such as 400 from 1.7.2 | 1.7.2 had no top limit | same | Stored 400: ['It’s Been a While After 400 Days'], More days enabled=False, Fewer days: ['It’s Been a While After 365 Days'] |  |
| SETT-6 | Empty or typed number | 1.7.2 number entry | changed by brief (Settings screens) | No field, only Fewer days and More days |  |
| SETT-7 | Holding plus or minus keeps counting | iOS Stepper repeats | differs (decided by #672) | More days held 3 seconds: ['It’s Been a While After 31 Days'] |  |
| SETT-8 | Default Reminder Time applies to new reminders | iOS | same | Default 7:30 used for a new reminder |  |
| SETT-9 | Landscape Mode row on phones only, with a footer | brief | changed by brief (Settings screens) | Row and footer on the phone. Tablet: no row ([]) | pp_tablet_api36 |
| SETT-10 | Help holds the questions, one open at a time or many | iOS `Set` of open rows | same | Two questions open at once: ['Tap the "Cards" tab, tap the plus button, "Add", t', 'Open a card and tap "New Prayer". Enter a "Title" '] |  |
| SETT-11 | Help has "Can I merge cards?" | iOS has 13 questions | differs (decided by #760) | 14 questions, one is ['Can I merge cards?'] |  |
| SETT-12 | About: version, build, description, Privacy Policy, Website | iOS AboutView | same | ['Version 2.0.0 (2000962)']; both links open the browser |  |
| SETT-13 | Send Diagnostic Info only when the log has entries | iOS, brief | same | After a crash: the row shows, the share sheet sends diagnostics.log |  |
| SETT-14 | The log keeps 100 entries in the 1.7.2 file | 1.7.2, brief | same | 120 entries put in the file, launched, one crash: 100 entries stay, the oldest kept is number ['21'] |  |
| SETT-15 | The log holds no exception message | brief | changed by brief (Settings screens) | The crash's message is not in the file: class and stack only |  |
| SETT-16 | ANR and native crashes are added at the next launch | brief, iOS MetricKit | same | ANR, two starts: 1, 1 entries. Native crash, two starts: 2, 2 |  |
| SETT-17 | Handled errors that 1.7.2 logged | 1.7.2 `Diagnostics.ResolveLog()` in catch blocks | changed by brief (Settings screens) | Failed save: ["Couldn't Save", 'Error code: 1811, message: disk'], log holds 0 letters |  |

### Sharing out

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| SHAR-1 | Prayer share text: link, blank line, title, details, footer | iOS Sharing/ShareItemBuilder.swift `prayer` | same | 'https://practicingprayerapp.com/share/r?v=2&d=z.H4sIAAAAAAAA ... pqUqlBQllqXmKNUCAMWaoboyAAAA\n\nSafe travel\nMom flies Friday\n\n(Shared via Practicing Prayer)' |  |
| SHAR-2 | Prayer without details | as the row above | same | 'Uyg1KLS5RqAaMOGFMbAAAA\n\nRest\n\n(Shared via Practicing Prayer)' |  |
| SHAR-3 | Card share text: title and "+ n prayers" | iOS `card` | same | 'T3osAAAA\n\nFamily\n+ 3 prayers\n\n(Shared via Practicing Prayer)' |  |
| SHAR-4 | One prayer uses the singular | iOS `card` | same | 'ANtKt1I4AAAA\n\nOne\n+ 1 prayer\n\n(Shared via Practicing Prayer)' |  |
| SHAR-5 | Word "prayer" in place of 1.7.2's "request" | 1.7.2 Services/DeepLinkService.cs | changed by brief (Copy) | Word 'request' nowhere in the text |  |
| SHAR-6 | Card shares only unanswered prayers with a title | iOS `card` filter, 1.7.2 same | same | Payload: {'requests': [{'notes': '', 'title': 'Rest'}, {'notes': 'Mom flies Friday', 'title': 'Safe travel'}, {'notes': '', 'title': 'Third'}], 'title': 'Family'} |  |
| SHAR-7 | Card with only answered prayers | iOS returns nil, item disabled | same | Share enabled=False |  |
| SHAR-8 | No tags in any share | iOS PrayerKit Sharing/ShareCodec.swift | same | Payload holds only: {'notes': 'Mom flies Friday', 'title': 'Safe travel'} |  |
| SHAR-9 | No reminder, answered state or dates in a share | as the row above | same | Payload: {'notes': 'Mom flies Friday', 'title': 'Safe travel'} |  |
| SHAR-10 | Link up to 1,800 characters | iOS ShareCodec, 1.7.2 same | same | Link of 140 characters |  |
| SHAR-11 | `.prayercard` file when longer | as the row above | same | 5,000 characters go as a file, 3199 bytes, and it opens in Confirm Import again |  |
| SHAR-12 | Exact link or file boundary | iOS and Android compress differently | same | Random words of 1,800 to 2,100 characters: {1800: ('link', 1627), 1900: ('link', 1710), 1950: ('link', 1747), 2000: ('link', 1786), 2050: ('file', 1338), 2100: ('file', 1367)}. The longest link and the first file both open in Confirm Import. iOS side not run |  |
| SHAR-13 | File name cleaning | iOS `sanitizedFileName` | same | MomDad week 1.prayercard |  |
| SHAR-14 | Name with nothing usable | as the row above | same | shared-prayer.prayercard |  |
| SHAR-15 | Very long file name | iOS does not cut, native cuts to 255 bytes | same | Name of 255 bytes, ends with .prayercard |  |
| SHAR-16 | Protected card cannot be shared | iOS `isShareable`, Brief Protected cards | same | Unlocked: no Share on Lena (Locked), her prayer, Hugo (Hidden) or Alex (Secret collection). Mom has Share |  |
| SHAR-17 | Protection read again at the tap | iOS builds the item when the row loads | same | Card made Locked behind the open page, then Share: no share sheet, screen ['Navigate up', 'New Prayer', 'Edit Card', 'More options', 'Sarah, Church, Not prayed yet', 'Sarah'] |  |
| SHAR-18 | Quick Add card cannot be shared from its page | iOS `canShowShare`, 1.7.2 `ShareAsync` | same | Quick Add card: no Share, its prayer: Share |  |
| SHAR-19 | Share in a card row's long-press menu | iOS Cards/CardRowActions.swift | changed by brief (Collections, a collection, a card) | Selecting starts; Share is on the card's page | Long press a card |
| SHAR-20 | Share in a prayer row's menu | iOS Prayers/PrayerRowActions.swift | same | Long press, Share: the sheet opens, 'iTnsqHAAAAA\n\nThird\n\n(Shared via Practicing Prayer)' |  |
| SHAR-21 | Share text on error | iOS disables the item | same | Storage full, a card of 6 KB: ["Couldn't Share", 'write failed: ENOSPC (No space left on device)', 'OK'] |  |
| SHAR-22 | The app is not among its own share targets | iOS extension takes text | same | 'Save to Prayer' is not in the share sheet |  |
| SHAR-23 | Shared file stays until the next share | iOS temp file | same | cache/prayercards holds 1 file |  |

### Incoming links and files

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| LINK-1 | Link opens Confirm Import, app closed | iOS Sharing/InboundShareHandler.swift `handle` | same | App closed: ['Close', 'Confirm Import', 'Save', 'Add To', 'Existing Card', 'New Card', 'Rest', 'Card Title'] |  |
| LINK-2 | Link opens Confirm Import, app open | as the row above | same | Tags open: ['Close', 'Confirm Import', 'Save', 'Fam2', 'Card Title', 'Loose Cards', 'Collection', 'Prayer 1'] |  |
| LINK-3 | Only `/share` on the site is taken | iOS InboundShareRoute | same | /privacy: com.android.chrome/org.chromium.chrome.browser.ChromeTabbedActivity, a /share link lists the app: 1 |  |
| LINK-4 | Old links with title, notes, requests | iOS ShareCodec, contracts/share | same | Old prayer link: Rest, Sleep well. Old card link: ['Fam', 'A one', 'n', 'B two'] |  |
| LINK-5 | Newer version payload | iOS `.newerVersion` | same | ['Unable to Import', 'This prayer was shared from a newer version of Practicing Prayer. Please update the app to import it.', 'OK'] |  |
| LINK-6 | Wrong base64 | iOS `.invalid` | same | ['Unable to Import', 'The shared prayer link appears to be invalid or incomplete.', 'OK'] |  |
| LINK-7 | Truncated link | as the row above | same | ['Unable to Import', 'The shared prayer link appears to be invalid or incomplete.', 'OK'] |  |
| LINK-8 | Card link that is damaged | as the row above | same | ['Unable to Import', 'The shared prayer card link appears to be invalid or incomplete.', 'OK'] |  |
| LINK-9 | Trailing text after the data | as the row above | same | ['Close', 'Confirm Import', 'Save', 'Add To'] |  |
| LINK-10 | Blank title is ignored | iOS `.empty` | same | Blank title: ['Prayer Time', 'Not prayed yet', 'Today'] |  |
| LINK-11 | Gzip bomb, 1 MB output cap | iOS PrayerKit Gzip | same | ['Unable to Import', 'The shared prayer card file appears to be invalid.', 'OK'] |  |
| LINK-12 | File larger than the file cap | iOS `readCapped` | same | ['Unable to Import', 'The shared prayer card file appears to be invalid.', 'OK'] |  |
| LINK-13 | File that cannot be read | iOS `.invalidFile`, 1.7.2 silent | same | ['Unable to Import', 'The shared prayer card file appears to be invalid.', 'OK'] |  |
| LINK-14 | File from Files or a mail app | 1.7.2 manifest | same | Files types it as unknown, so tapping it does nothing and the app is not offered. With the right type Confirm Import opens. 1.7.2 has the same filter; the brief keeps it | Downloaded .prayercard tapped in Files, and the same file opened with type application/x-prayercard |
| LINK-15 | Files and links from iOS and 1.7.2 | contracts/share | same | A card shared by 1.7.2 on this emulator and the iOS and 1.7.2 samples of contracts/share all open in Confirm Import with their prayers in order: {'1.7.2 card': 8, 'swift-card': 9, 'swift-request': 5, 'legacy-card': 9, 'legacy-request': 5, 'oversize file': 9} |  |
| LINK-16 | Two imports in a row | iOS queue | same | A's form True, after Save B's: ['Close', 'Confirm Import', 'Save', 'Add To', 'Existing Card', 'New Card', 'Bbb', 'Card Title'] |  |
| LINK-17 | Same item twice in a row is asked once | iOS `enqueue` | same | Sent twice: one form, then ['Navigate up', 'New Prayer', 'Edit Card'] |  |
| LINK-18 | Link then file keep their order | iOS runs at once | same | File first, then the link: ['Close', 'Confirm Import', 'Save', 'Add To', 'Existing Card', 'New Card', 'Aaa', 'Card Title'] |  |
| LINK-19 | Arrives with an editor open | iOS depends on sheet presentation | same | Editor kept 'Work'; Confirm Import opened after Save |  |
| LINK-20 | Arrives with a dialog or menu open | as the row above | same | Delete question stayed; after Cancel Confirm Import opened |  |
| LINK-21 | Arrives during Prayer Time | iOS waits | same | Prayer Time stays (['Close Prayer Time', 'Loose Cards', 'Auto advance', 'Aaa']), after Close: ['Close', 'Confirm Import', 'Save'] |  |
| LINK-22 | Arrives during a restore | iOS waits | same | Link sent during Restoring: ['Restoring…', 'Restoring'], then ['Restore Complete', 'Everything in this backup was restored.'], after OK ['Close', 'Confirm Import', 'Save', 'Add To', 'Existing Card', 'New Card'] |  |
| LINK-23 | Link on first launch holds back Welcome | iOS OnboardingCoordinator `markDeepLinkSession` | same | First start by a link: Confirm Import without Welcome, next start: Welcome |  |
| LINK-24 | File or text on first launch | iOS sets it only for links | same | First start by a file: ['Welcome to Practicing Prayer', "Let's set up your first prayer card."], then ['Close', 'Confirm Import', 'Save', 'Add To', 'Existing Card', 'New Card', 'Filec', 'Card Title'] |  |
| LINK-25 | Queued items after the process dies | iOS memory only | same | Link queued behind Prayer Time, process ended: ['Prayer Time', 'Not prayed yet', 'Today'] |  |

### Selected text, shared text, clipboard

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| TEXT-1 | Selected text opens the form | 1.7.2 MauiProgram.cs, D15 | same | ['Imported Jan 1', 'Prayer 1', 'Pray for Ann', 'Title', 'Details', 'Add Prayer'] |  |
| TEXT-2 | "Save to Prayer" in the share sheet | iOS ShareExtension, D15 | changed by brief (D15) | Listed: com.multithreadedllc.prayercards/crc6425c6d21f3599989c.MainActivity, form opens: ['Imported Jan 1', 'Prayer 1', 'Pray for Ann', 'Title', 'Details', 'Add Prayer'] |  |
| TEXT-3 | Blank text | iOS extension "Couldn't save. Try again.", 1.7.2 silent | changed by brief (D15) | ['Unable to Import', "There's no text to save. Try again with a longer selection.", 'OK'] |  |
| TEXT-4 | Limit is 262,144 bytes of UTF-8, not characters | iOS PendingImportWriter | same | 262,143 bytes open Confirm Import, 262,146 bytes give the too-long message. 262,144 letters a and 131,072 letters é never reach the app: Android itself drops an intent of that size, and the app comes to the front with nothing shown | Test app sent 87,381 and 87,382 letters あ, 3 bytes each |
| TEXT-5 | Too much text | iOS extension fails in its own sheet | changed by brief (Sharing and importing) | ['Unable to Import', 'That prayer is too long to save from the share sheet. Try a shorter selection.', 'OK'] |  |
| TEXT-6 | Text put in one Unicode form | iOS writer | same | A name with a separate accent is found on a card that has the composed one |  |
| TEXT-7 | Windows-1252 or other non-UTF-8 bytes | iOS "unsupported" | same | ['Imported Jan 1', 'Prayer 1', 'café', 'Title', 'Details', 'Add Prayer'] |  |
| TEXT-8 | A shared text file with no text extra | iOS extension text only | same | A text file with no text extra: 'Unable to Import', "There's no text to save. Try again with a longer selection." |  |
| TEXT-9 | Sharing a web page address | iOS takes plain text only | differs (run-5, #822) | Title 'https', the address in Details (run-5) | Shared 'https://example.com/some/page?x=1' as text, and a sentence with an address; run-5 |
| TEXT-10 | Clipboard prompt conditions | iOS ClipboardHandoffCoordinator | same | Link on the clipboard, first start: ['Did someone share a prayer with you?', 'Import it from your clipboard.', 'Cancel', 'Import'] |  |
| TEXT-11 | Any plain text raises the prompt | iOS asks only for a probable web address, 1.7.2 any text | changed by brief (Sharing and importing) | ['No Shared Prayer Found', 'Tap the link you received to open it.', 'OK'] |  |
| TEXT-12 | Clipboard is read only after Import | iOS, 1.7.2 | same | Read after Import: form ['Close', 'Confirm Import', 'Save', 'Add To', 'Existing Card', 'New Card', 'Zed', 'Card Title'] |  |
| TEXT-13 | Asked once | iOS `ShareHandoffPrompted` | same | Cancelled, stopped, opened: ['Welcome to Practicing Prayer', "Let's set up your first prayer card.", 'Got a shared prayer? Tap the link again to open it here.'] |  |
| TEXT-14 | Empty clipboard does not use up the one ask | iOS | same | Empty clipboard: ['Welcome to Practicing Prayer']. Link copied, opened again: the prompt |  |
| TEXT-15 | Not asked when a link opened the app | iOS | same | Opened by a link: ['Close', 'Confirm Import', 'Save'] |  |
| TEXT-16 | Link must start the clipboard text | iOS ClipboardShareLink | same | ['No Shared Prayer Found', 'Tap the link you received to open it.', 'OK'] |  |

### Text parser

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| PARS-1 | Bullets `-` `*` `•` | iOS TextSelectionParser.swift | same | Three lines with -, *, •: Ann, Ben, Cal; the end of the form: ['Ann', 'Title', 'Details', 'Prayer 2', 'Delete Prayer 2', 'Ben', 'Title', 'Details', 'Prayer 3', 'Delete Prayer 3', 'Cal', 'Title', 'Details', 'Add Prayer'] |  |
| PARS-2 | Numbering `1.` and `1)` | as the row above | same | ['Imported Jan 1', 'Prayer 1', 'Delete Prayer 1', 'Ann', 'Title', 'Details', 'Prayer 2', 'Delete Prayer 2', 'Ben', 'Title', 'Details'] (2 prayers) |  |
| PARS-3 | Numbers in other scripts | as the row above | same | ['Imported Jan 1', 'Prayer 1', 'Delete Prayer 1', 'Ann', 'Title', 'Details', 'Prayer 2', 'Delete Prayer 2', 'Ben', 'Title', 'Details'] |  |
| PARS-4 | Blank lines split blocks | as the row above | same | ['Imported Jan 1', 'Prayer 1', 'Delete Prayer 1', 'Ann', 'Title', 'Details', 'Prayer 2', 'Delete Prayer 2', 'Ben', 'Title', 'Details'] (2 prayers) |  |
| PARS-5 | Blank line that holds spaces or tabs | as the row above | same | ['Imported Jan 1', 'Prayer 1', 'Delete Prayer 1', 'Ann', 'Title', 'Details', 'Prayer 2', 'Delete Prayer 2', 'Ben', 'Title', 'Details'] (2 prayers) |  |
| PARS-6 | CRLF and lone CR | as the row above | same | ['Imported Jan 1', 'Prayer 1', 'Delete Prayer 1', 'Ann', 'Title', 'Details', 'Prayer 2', 'Delete Prayer 2', 'Ben', 'Title', 'Details'] (2 prayers) |  |
| PARS-7 | Two lines, second sentence-shaped | as the row above | same | ['Imported Jan 1', 'Prayer 1', "Ann's surgery", 'Title', 'It is on Tuesday, at nine', 'Details', 'Add Prayer'] (1 prayers) |  |
| PARS-8 | Same but second line has a bullet | as the row above | same | ['Imported Jan 1', 'Prayer 1', 'Delete Prayer 1', "Ann's surgery", 'Title', 'Details', 'Prayer 2', 'Delete Prayer 2', 'Tuesday', 'Title', 'Tuesday, at nine', 'Details'] (2 prayers) |  |
| PARS-9 | Split at the first `, ; : - —` | as the row above | same | ['Imported Jan 1', 'Prayer 1', 'Surgery', 'Title', 'Surgery: Tuesday 9am', 'Details', 'Add Prayer'] (1 prayers) |  |
| PARS-10 | Hyphen inside a word splits | same, also 1.7.2 | same | ['Imported Jan 1', 'Prayer 1', 'My father', 'Title', 'My father-in-law', 'Details', 'Add Prayer'] (1 prayers) |  |
| PARS-11 | More than 6 words | as the row above | same | ['Imported Jan 1', 'Prayer 1', 'Please pray for my brother', 'Title', 'Please pray for my brother this week', 'Details', 'Add Prayer'] (1 prayers) |  |
| PARS-12 | ALL CAPS first line is the card title | as the row above | same | ['Prayer List', 'Prayer 1', 'Delete Prayer 1', 'Ann', 'Title', 'Details', 'Prayer 2', 'Delete Prayer 2', 'Ben', 'Title', 'Details'] (2 prayers) |  |
| PARS-13 | Short acronyms stay | as the row above | same | ['FBC Youth', 'Prayer 1', 'Ann', 'Title', 'Details', 'Add Prayer'] (1 prayers) |  |
| PARS-14 | Last of several caps lines wins | as the row above | same | ['Monday', 'Prayer 1', 'Ann', 'Title', 'Details', 'Add Prayer'] (1 prayers) |  |
| PARS-15 | Caps with nothing after them | as the row above | same | ['Imported Jan 1', 'Prayer 1', 'PRAY FOR ANN', 'Title', 'Details', 'Add Prayer'] (1 prayers) |  |
| PARS-16 | Default card title | iOS ImportResolver | same | ['Imported Jan 1', 'Prayer 1', 'Ann', 'Title', 'Details', 'Add Prayer'] (1 prayers) |  |
| PARS-17 | 100-character title, rest in Details | as the row above | same | ['Imported Jan 1', 'Prayer 1', 'xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx', 'Title', 'xxxxxxxxxxxxxxxxxxxx', 'Details', 'Add Prayer'] (1 prayers) |  |
| PARS-18 | Limit counts visible characters, 1.7.2 UTF-16 units | as the row above | same | ['Imported Jan 1', 'Prayer 1', '👨\u200d👩\u200d👧\u200d👦👨\u200d👩\u200d👧\u200d👦👨\u200d👩\u200d👧\u200d👦👨\u200d👩\u200d👧\u200d👦👨\u200d👩\u200d👧\u200d👦👨\u200d👩\u200d👧\u200d👦👨\u200d👩\u200d👧\u200d👦👨\u200d👩\u200d👧\u200d👦👨\u200d👩\u200d', 'Title', '👨\u200d👩\u200d👧\u200d👦', 'Details', 'Add Prayer'] (1 prayers) |  |
| PARS-19 | Unicode spaces collapse | as the row above | same | ['Imported Jan 1', 'Prayer 1', 'Ann Lee', 'Title', 'Details', 'Add Prayer'] |  |
| PARS-20 | Right-to-left text | as the row above | same | ['Imported Jan 1', 'Prayer 1', 'صلاة من أجل أمي', 'Title', 'Details', 'Add Prayer'] |  |
| PARS-21 | Curly quotes become straight | as the row above | same | ['Imported Jan 1', 'Prayer 1', "Ann's test", 'Title', 'Details', 'Add Prayer'] |  |
| PARS-22 | Zero-width space only | iOS trim set may differ | differs (run-9, #828) | Confirm Import opens with an invisible title and Save stores it. iOS says that there is no text | Share U+200B alone, Save; run-9 |

### Confirm Import

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| IMPO-1 | Opens on New Card with Card Title filled | iOS Import/ConfirmImportModel.swift | same | Confirm Import on New Card, the name in Card Title, Loose Cards | Card link opened with cards present |
| IMPO-2 | One shared prayer names the card | iOS | same | Card Title and prayer: ['Close', 'Confirm Import', 'Save', 'Add To', 'Existing Card', 'New Card', 'Rest', 'Card Title', 'Loose Cards', 'Collection', 'Prayer 1', 'Rest', 'Title', 'Sleep well', 'Details', 'Add Prayer'] |  |
| IMPO-3 | New Card needs a title | iOS, 1.7.2 | same | Card Title empty: Save enabled=False |  |
| IMPO-4 | Pick an existing card with search | 1.7.2 had a collection filter | changed by brief (Quick Add and Confirm Import) | Search 'Fam': ['Navigate up', 'Select Card', 'Fam', 'Search', 'Clear text', 'Family'] |  |
| IMPO-5 | Duplicates set aside | iOS `rematch`, 1.7.2 | same | ['Card, Family', 'Prayer 1', 'Fresh', 'Title', 'Details', 'Already on This Card (4)', 'SAFE TRAVEL', 'Already on this card', 'Add SAFE TRAVEL', 'Add', "Ann's test", 'Already on this card', "Add Ann's test", 'Add', 'José', 'Already on this card', 'Add José', 'Add', 'Done one', 'Already on this card', 'Add Done one', 'Add', "These won't be added."] |  |
| IMPO-6 | Case ignored | iOS match key | same | 'SAFE TRAVEL' is set aside; the form holds only Fresh |  |
| IMPO-7 | Extra spaces and curly quotes ignored | as the row above | same | 'Ann's test' is set aside; the form holds only Fresh |  |
| IMPO-8 | Composed and separate accents match | as the row above | same | Set aside under Already on This Card | Import 'José' with a separate accent onto the card that has the composed name |
| IMPO-9 | Answered prayers count as duplicates | as the row above | same | 'Done one' is set aside; the form holds only Fresh |  |
| IMPO-10 | Everything already there | iOS | same | ['Everything in this share is already on Family.'], Save enabled=False |  |
| IMPO-11 | Add puts one back at the end | iOS `addBack` | same | It joins as the last prayer, leaves the list, Save is on. 'Added SAFE TRAVEL' is a spoken message, read in the code | Tap Add beside SAFE TRAVEL |
| IMPO-12 | Picking the same card again after Add | iOS re-sorts, 1.7.2 and native keep | differs (decided by #618) | Same card picked again: the added one stays in the form, ['Already on This Card (3)', 'Already on this card'] |  |
| IMPO-13 | Deleting an added-back prayer returns it to the list | 1.7.2 `RemovePrayerCommand` | same | Added-back prayer deleted: ['Already on This Card (4)', 'Already on this card', 'Already on this card', 'Already on this card', 'Already on this card'] (code-13, #803 holds) |  |
| IMPO-14 | Lookup of the card's prayers fails | iOS silent, 1.7.2 alert | differs (decided by #618) | ["Can't Load Cards", 'OK'] |  |
| IMPO-15 | After Save the new card opens | 1.7.2 `SaveAsync` went to the card | same | From Home, saved: the new card's page shows: ['Navigate up', 'New Prayer', 'Edit Card', 'Share', 'More options', 'Rest, Loose Cards, Not prayed yet', 'Rest'] (code-11, #802 holds) |  |
| IMPO-16 | Locked card in the picker | iOS CardPickerView, 1.7.2 | same | Protected row, check passed: ['Card, Health', 'Prayer 1', 'New edited', 'Title'] |  |
| IMPO-17 | Cancelled unlock | as the row above | same | see QADD-15 |  |
| IMPO-18 | Hidden card | as the row above | same | Locked: absent, also by search. Unlocked: listed as Diary |  |
| IMPO-19 | Protected pick dropped when the app locks | as the row above | same | After Home and return: ['Card, None', 'Prayer 1', 'New edited'], Save off, text kept |  |
| IMPO-20 | Imported mark | iOS resolver `save` | same | Source: Imported on the page |  |
| IMPO-21 | One transaction | as the row above | same | Target card deleted before Save: ["Couldn't Save", 'The import could not be saved', 'OK'], prayers written: 0 |  |
| IMPO-22 | Unsaved changes ask once | iOS, Brief | same | ['Keep Editing', 'Discard Changes'] |  |
| IMPO-23 | Form survives process death | iOS loses it | same | Process ended, reopened: the same form and text |  |

### Backup

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| BACK-1 | Back Up Now opens the save picker | iOS share sheet, D14 | changed by brief (D14) | System save picker with ['practicing_prayer_2027-01-01.pcrd'] |  |
| BACK-2 | Name and date | iOS BackupArchive `export` | same | ['practicing_prayer_2027-01-01.pcrd'] |  |
| BACK-3 | Empty database | as the row above | same | ['Restore Complete', 'Everything in this backup was restored.', 'OK'] |  |
| BACK-4 | Protected cards raise the choice | iOS BackupExportFlow | same | ['Close sheet', 'Drag handle', 'This backup includes confidential cards', 'Protect with a Passphrase', 'Continue Unencrypted', 'Cancel'] |  |
| BACK-5 | Unencrypted holds everything readable | Brief, 1.7.2 | same | Continue Unencrypted, unzipped: the database holds [('Quick Add,Mom,Dad,Boss,Alex,Lena,Hugo',)] |  |
| BACK-6 | Second warning before a plain backup | 1.7.2 `ExportAsync` | differs (code-6, no issue: kept as iOS by decision) | Continue Unencrypted goes straight to the picker, with no second question. Kept equal to iOS by decision (code-6) |  |
| BACK-7 | Passphrase of 12 or more | iOS PassphrasePolicy | same | 11 characters: Save False, 12: Save True |  |
| BACK-8 | Passphrase strength words | 1.7.2 PassphrasePromptPopup | missing (code-2, backlog #793) | 12 letters: no strength words, only the length rule. Decided, backlog #793 |  |
| BACK-9 | Encrypted backup holds no protected text | iOS ScrubbedDatabase | same | No protected text in the file | as PRIV-19 |
| BACK-10 | Plain backup holds no deleted text | iOS archives the live file | differs (kept-10) | ZEBRA88 added and deleted: not in the file |  |
| BACK-11 | Cancel at the choice, passphrase or picker | iOS | same | Cancel at the choice, Close at the passphrase and Back at the picker: page idle, no file, cache empty |  |
| BACK-12 | Write fails | iOS alert | same | A drive that stops taking bytes after 64 KB: ['Backup failed', 'OK']. Left on the drive: total 0 [BACK-12.png] |  |
| BACK-13 | A card protected after the check | iOS re-check | unverified: the time between the check and the export is a few milliseconds and cannot be hit by hand |  |  |
| BACK-14 | Success message | 1.7.2 and iOS have a share sheet | same | After saving: ['Navigate up', 'Backup & Restore', 'Backup', 'Back Up Now', 'Export your prayer data to a file you can restore on another device.', 'Restore', 'Restore from Backup…', 'Replace all current data with a previously exported backup. This cannot be undone.'] |  |
| BACK-15 | Process ends while the picker is open | none on iOS | same | Picker open, am kill (process then: ''), saved: ['prayer_app.db'] |  |

### Restore

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| REST-1 | Warning first | iOS RestoreSection | same | Warning with both texts |  |
| REST-2 | Cancel at the warning or picker | iOS | same | Cancel at the warning and Back at the picker: data unchanged |  |
| REST-3 | Plain backup restores | iOS | same | Restore Complete, then Home |  |
| REST-4 | Passphrase asked before anything is replaced | 1.7.2 replaced first | changed by brief (Backup and restore) | Passphrase sheet ['Close', 'Enter Passphrase', 'Restore', 'Passphrase', 'Show passphrase', 'This backup includes protected cards. Enter its passphrase to restore everything.', 'Restore Without Protected Cards', 'Replaces all your current data, including protected cards, with everything else in this backup.'], then closed: data unchanged, files ['prayer_app.db'] |  |
| REST-5 | Wrong passphrase | iOS | same | Wrong passphrase: 'That passphrase isn't right. Nothing was replaced. Try again.', page stays, field empty |  |
| REST-6 | Restore Without Protected Cards | iOS | same | ['Restore Complete', "The protected cards in this backup weren't restored. To include them, restore it again with the passphrase.", 'OK'], cards Mom,Dad |  |
| REST-7 | Protected cards come back protected | iOS | same | Lena is Locked again, Hugo Hidden, the app stays locked |  |
| REST-8 | Protected cards fail to insert | iOS | same | Prayers of the protected part share one id: ['Restore Complete', "Your passphrase is correct, but the protected cards couldn't be restored. Everything else was restored. Keep this backup file.", 'OK'], cards Mom,Dad |  |
| REST-9 | Corrupt file | iOS InvalidBackup | same | This file doesn't appear to be a valid Practicing Prayer backup. Data unchanged |  |
| REST-10 | Foreign database in the ZIP | iOS `check` | same | This file doesn't appear to be a valid Practicing Prayer backup. Data unchanged |  |
| REST-11 | Backup with a trigger or view | iOS accepts | differs (kept-11) | A backup with a view is refused: This file doesn't appear to be a valid Practicing Prayer backup. |  |
| REST-12 | Backup from a newer version | iOS accepts extra columns | same | Two spare columns: ['Restore Complete', 'Everything in this backup was restored.', 'OK'], cards Sarah,Ben,Anna,Zoe |  |
| REST-13 | Zip-slip name | iOS reads two names only | same | Names ../../slip.txt: ['Restore Complete', 'Everything in this backup was restored.', 'OK'], no such file written anywhere in the app's folder ('') |  |
| REST-14 | More than 16 entries, over 256 MB | iOS | same | 17 entries: This file doesn't appear to be a valid Practicing Prayer backup. |  |
| REST-15 | Encrypted part with a huge round count | iOS only refuses 0 or less | differs (kept-12) | 2,000,000,000 rounds: This file doesn't appear to be a valid Practicing Prayer backup. in under 10 s |  |
| REST-16 | Too little storage | iOS | same | About 10 MB free, a 10.7 MB database in a small file: ['Restore Failed', "Your data wasn't changed. Free up some storage, then try again.", 'OK']. Data unchanged, files ['prayer_app.db', 'prayer_app_kept_junk.db', 'prayer_app_kept_24d07a15-aa4e-4a38-b55a-cd9001c84fd8.db', 'prayer_app_kept_e6433169-5d8d-4e26-b123-bd4a1a80824a.db', 'prayer_app_kept_64ed7ffb-787a-45fc-9a2b-519110fdfd3c.db'] |  |
| REST-17 | Storage fills while the picked file is copied | iOS same | same | About 8 MB free, a 30 MB file: ['Restore Failed', "This file doesn't appear to be a valid Practicing Prayer backup.", 'OK']. Data unchanged. Words as iOS |  |
| REST-18 | Settings stay | iOS | same | It's Been a While set to 28 days and Landscape Mode turned over before the restore: ['It’s Been a While After 28 Days'] after it |  |
| REST-19 | Onboarding stays | iOS | same | After the restore: ['Prayer Time', 'Not prayed yet', 'Today'], no Welcome |  |
| REST-20 | PIN stays and is not in the backup | iOS | same | PIN 135790 set, a backup restored: Enter PIN, 135790 opens |  |
| REST-21 | PIN set up after protected cards restore | 1.7.2 `EnsurePinConfiguredAsync` | differs (code-12, no issue: kept as iOS by decision) | New phone without a screen lock: no PIN asked after the restore (['Prayer Time', 'Not prayed yet']), Set PIN at the first Show confidential cards. Kept as iOS by decision (code-12) |  |
| REST-22 | Reminders rebuilt | iOS | same | Alarms before [], after the restore [('2027-01-02 07:15:00', '0')] |  |
| REST-23 | Screens of old data close | iOS selects Home | same | After OK Home shows (True), and Cards is on its first screen (True) |  |
| REST-24 | Temp files gone | iOS | same | Left in cache and files: [] |  |

### Interrupted restore at launch

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| RLCH-1 | Stopped before the swap | iOS BackupArchive `recoverLeftover` | same | Old data, no error | Force stop at 0.15 s and 0.5 s after Restore |
| RLCH-2 | Stopped with the old file set aside | as the row above | same | Only prayer_app_backup.tmp there, opened: cards Sarah,Ben,Anna,Zoe, files ['prayer_app.db'] |  |
| RLCH-3 | Both files present | as the row above | same | Live and set-aside file with other data: the live one opens (Sarah Mitchell,Pastor David,Small Group,…), files ['prayer_app.db', 'prayer_app_kept_24d07a15-aa4e-4a38-b55a-cd9001c84fd8.db', 'prayer_app_kept_e6433169-5d8d-4e26-b123-bd4a1a80824a.db']. With equal data: ['prayer_app.db', 'prayer_app_kept_24d07a15-aa4e-4a38-b55a-cd9001c84fd8.db'] |  |
| RLCH-4 | Kept file never deleted | iOS, Brief | same | After three launches: ['prayer_app.db', 'prayer_app_kept_24d07a15-aa4e-4a38-b55a-cd9001c84fd8.db', 'prayer_app_kept_e6433169-5d8d-4e26-b123-bd4a1a80824a.db'] |  |
| RLCH-5 | Checked copy left behind | iOS same | same | prayer_app_restore.db stays beside the database and the next restore replaces it | Force stop at 0.9 s and 1.3 s |
| RLCH-6 | Swap fails | iOS General | same | The database file was made immovable: ['Restore Failed', "Your data wasn't changed. Restart the app and try again.", 'OK'], data unchanged, files ['prayer_app.db', 'prayer_app_kept_junk.db', 'prayer_app_kept_24d07a15-aa4e-4a38-b55a-cd9001c84fd8.db', 'prayer_app_kept_e6433169-5d8d-4e26-b123-bd4a1a80824a.db', 'prayer_app_kept_64ed7ffb-787a-45fc-9a2b-519110fdfd3c.db'] |  |

### PIN and unlock

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| PINS-1 | Phone with a screen lock: system prompt | iOS DeviceOwnerAuthenticating | same | Show confidential cards opens the phone's own prompt (mCurrentFocus=Window{757a211 u0 BiometricPrompt}). The phone's PIN unlocks. No fingerprint or face is set up on the emulator |  |
| PINS-2 | App PIN after a cancelled prompt | 1.7.2 `AuthenticateCoreAsync` | changed by brief (D7) | Prompt closed with Back: still locked, no app PIN asked: ['Filter', 'Show confidential cards', 'Collections', 'Search', 'Search Cards'] |  |
| PINS-3 | No screen lock, no PIN: Set PIN | iOS PinFallbackFlow `run` | same | Set PIN with PIN and Confirm PIN: ['Close', 'Set PIN', 'Save', 'PIN', 'Choose a 6-digit PIN. It opens your protected cards when this device has no screen lock.', 'Confirm PIN'] |  |
| PINS-4 | PINs that differ | iOS | same | 123456 and 123457: 'PINs don't match.'; Save: {} |  |
| PINS-5 | Six digits 0 to 9 only | iOS `sanitized` | same | The field holds 123456 | Typed 12a34567 |
| PINS-6 | Enter PIN submits at six digits and clears | iOS EnterPinSheet | same | Wrong PIN submits by itself: 'Incorrect PIN. 4 attempts left.', field: ['PIN, 0 of 6 digits entered'] |  |
| PINS-7 | Fifth failure locks 30 seconds | iOS PinAttemptTracker | same | ['Too many attempts. Try again in 0:28.', 'Too many attempts. Try again later.'] |  |
| PINS-8 | Lock doubles to 30 minutes | iOS | same | Next failure after the lock: ['Too many attempts. Try again in 1:58.', 'Too many attempts. Try again later.'] |  |
| PINS-9 | Right PIN resets the count | iOS | same | 4 wrong, 1 right, lock, 1 wrong: 4 attempts left |  |
| PINS-10 | Lock survives a restart of the app | 1.7.2 memory only | changed by brief (PIN) | After force stop still locked: ['Too many attempts. Try again in 0:20.'] |  |
| PINS-11 | Clock set back during a lock | iOS extends the lock | differs (run-7, #823) | The sheet shows 1441:36 and 525600:54 and does not end on its own (run-7). Opened again it is right | Clock a day and a year back during a lock with Enter PIN open, by adb and by leaving the app; run-7 |
| PINS-12 | Clock set forward during a lock | iOS, by uptime | same | Clock a day ahead: still ['Too many attempts. Try again in 0:46.'] |  |
| PINS-13 | Reboot during a lock | iOS uses the clock | same | Lock of 116 s left before the restart, ['Too many attempts. Try again in 1:14.'] after 36 s |  |
| PINS-14 | 1.7.2 PIN works after the update | D8 | same | the PIN set in 1.7.2 opened the protected card and a wrong PIN did not | release APK of `669a5fe2` installed over 1.7.2 by `android/scripts/upgrade-gate.sh` |
| PINS-15 | Old PIN file kept | D8 | same | the 1.7.2 PIN file was in place after the PIN had moved to the app's own record | `UpgradeGateTests` on the install that `android/scripts/upgrade-gate.sh` updated from 1.7.2, at `669a5fe2` |
| PINS-16 | PIN record unreadable | Brief PIN | same | Enter PIN opens with "Couldn't verify PIN. Try again." The right PIN 135790 gives the same words and nothing unlocks. Set PIN never shows | PIN record in the app's folder cut to 7 bytes, without reading it |
| PINS-17 | Record that is not valid text | iOS reads it as no PIN | unverified: the record is sealed with the app's own key, so a record with other text cannot be made from outside |  |  |
| PINS-18 | Cancel the PIN screen | iOS `cancel` | same | Back closes Set PIN, cards stay locked |  |
| PINS-19 | Locks when the app leaves the screen | iOS `.background` | same | Locked after Home and return |  |
| PINS-20 | Owner asked again to lower protection | iOS `verifyOwner` | same | Unlocked, Lena from Locked to Off: the prompt came (Focus=Window{90eea14 u0 BiometricPrompt}), mode 1 before and 0 after the PIN |  |
| PINS-21 | Unlock on Android 7 to 8.1 | D7 and D10 | unverified: no device of that version |  |  |

### Privacy on every surface (Locked and Hidden, on a card and on a collection)

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| PRIV-1 | Lists, search, pickers, tag pages and counts read protection in one read with the data | brief, Protected cards | same | 'No Results for …' each time, 16 searches | Lena, Hugo, Boss, Alex and Secret searched, locked, in Cards, Prayers, the card picker and Choose Cards |
| PRIV-2 | Home counts and lists while locked | brief, Protected cards | same | Counts locked {'last': 'Not prayed yet', 'It’s Been a While': 0, 'Unanswered': 3, 'Active Cards': 1}. The opened lists: ['Mom', 'Momone', 'Momone, Mom', 'Momthree', 'Momthree, Mom', 'Momtwo', 'Momtwo, Mom'] |  |
| PRIV-3 | Prayer Time scopes while locked | brief, Prayer Time | same | Choose Cards: ['Family', 'Mom']. By Collection: ['Close', 'By Collection', 'Start', 'Family', '3', '3 prayers', 'Work, locked', 'Work'] |  |
| PRIV-4 | Notification of a protected prayer | brief, Reminders and notifications | same | Notifications: ['Momone', 'Momtwo', 'Time to pray', 'Time to pray', 'Time to pray'] | Daily reminders on Mom, Lena (Locked), Hugo (Hidden) and Boss (in a Locked collection), app unlocked before they came |
| PRIV-5 | A notification already shown when its card becomes protected | brief, Protected cards | differs (run-4, #830) | Both titles stay in the shade, also after a relaunch (run-4) | Mom's two reminders shown, then Mom set to Locked; run-4 |
| PRIV-6 | A notification already shown when its prayer is answered or deleted | 1.7.2 NotificationService `Cancel` | differs (run-4, #830) | All three stay (run-4) | Shown reminders of Job, Exams and Sleep, then answered, deleted, reminder off; run-4 |
| PRIV-7 | Snackbars never name a Hidden card or collection after a lock | brief, Protected cards | same | Mom moved to Secret, left at once and back: ['Navigate up', 'Family', 'Pray', 'More options', 'Dad, No prayers yet', 'Protected, locked', 'Card saved', 'New Card'] |  |
| PRIV-8 | Name of a collection just created as Hidden, or renamed | #728 | same | New Collection Grace, Hidden, saved while locked: texts with the name []. Renamed Mercy, locked: [] |  |
| PRIV-9 | New collection with Hidden chosen, process ends before Save | #728 | same | The editor comes back with Grace and Hidden. Judged right: nothing is saved yet, and the editor also stays open over a lock while the process lives, as on iOS. The new card editor drops its text in the same case, which is stricter | New Collection Grace, Hidden, Home, process ended, opened from Recents |
| PRIV-10 | New card with Hidden chosen, process ends before Save | #728 | same | New Card Nora, Hidden, process ended: ['Filter', 'Show confidential cards', 'Collections', 'Search', 'Search Cards', 'Family'] |  |
| PRIV-11 | Recents picture and screenshots while any protected card exists | #728, 1.7.2 FLAG_SECURE | same | Black on all tabs, menus, sheet, dialog, editors, pickers, passphrase page. At launch only the splash icon is not black. Recents shows a black card | L only: screenshots on 17 windows and ten frames of a cold start, and Recents |
| PRIV-12 | The flag goes on with the first protected card and off with the last | 1.7.2, iOS PrivacyCoverPolicy | same | Black share with Lena 1.0, after her Off 0.0 |  |
| PRIV-13 | TalkBack and the accessibility tree of a masked card | brief, Protected cards | same | The accessibility tree of Cards, Family, Work, Select Card and By Collection: none of the protected names or prayers. A masked card reads ['Protected, locked'] |  |
| PRIV-14 | Saved state holds no protected text | brief, Protected cards | same | Process ended with Lena's prayer, its editor and Lena's card editor open: none came back and no protected name was in four reads after reopening (True True True) |  |
| PRIV-15 | Log lines hold no name or text | brief, Settings screens | same | Two minutes of use with Lena and Hugo, edits, new prayers and an import: no name in the app's 203 log lines or its diagnostics file (0 lines of other system processes name them) |  |
| PRIV-16 | Error dialogs show the exception's own message | iOS `localizedDescription` | same | The dialog shows SQLite's own text, 'Error code: 1811, message: ...', as iOS shows its error text. SQLite's own messages name columns, not values, so no prayer text came | A write that fails with an SQLite error (trigger in the test database) |
| PRIV-17 | Search text typed while unlocked stays after a lock | no rule | same | Searched Hugo while unlocked, left and came back: ['Filter', 'Show confidential cards', 'Collections', 'Hugo', 'Search', 'Clear text', 'No Results for “Hugo”', 'Check the spelling or try a new search.']. The typed word stays in the field and in 'No Results for', as iOS |  |
| PRIV-18 | A plain backup while locked asks for no owner | iOS and 1.7.2 same | same | Cards locked, Continue Unencrypted: no owner check, and the file holds Lena and Hugo. As iOS (code-6) |  |
| PRIV-19 | Passphrase backup holds no protected text | #728 | differs (run-6, #826) | No Lena, Hugo, Boss, Alex or their prayers. The collection names Secret and Work are readable (run-6) | Passphrase backup of F, W, S, L and H, unzipped and searched; run-6 |
| PRIV-20 | Decrypted cards left by a restore that was stopped | iOS same gap | same | prayer_app_restore.db stayed at 0.9 s and 1.3 s and held no protected title. From 1.38 s on the swap was done. iOS has the same gap | 2,500 protected prayers, force stop at ten points between 0.15 s and 1.8 s |
| PRIV-21 | Lock while a Delete All question is open | #662 | same | Delete Collection, ['Delete All Cards & Prayers']: the phone's prompt comes. Closed: nothing deleted (4 cards), screen ['Navigate up', 'Family', 'Pray', 'More options', 'Dad, No prayers yet'] |  |

### Intents and exported components (audit by code, skill android-intent-security)

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| INTE-1 | Exported activity: alias `crc6425c6d21f3599989c.MainActivity` | brief, Identity | same | Exported of the app itself: only the alias crc6425c6d21f3599989c.MainActivity, with the launcher, https /share, content file, process text and send filters. MainActivity has exported=false | aapt2 dump xmltree of the APK |
| INTE-2 | Exported `androidx.profileinstaller.ProfileInstallReceiver` | library | same | ProfileInstallReceiver is exported and guarded by android.permission.DUMP | aapt2 |
| INTE-3 | Exported `androidx.activity.ComponentActivity` and `androidx.compose.ui.tooling.PreviewActivity` | debug libraries | same | both are exported in the debug APK only. The release APK exports the launcher alias and `androidx.profileinstaller.ProfileInstallReceiver`, which needs `android.permission.DUMP` | aapt2 on the debug APK and on the release APK of `669a5fe2` |
| INTE-4 | Receivers for alarm, boot, update, time and time zone | brief, Reminders | same | The shell's broadcast to the alarm receiver is taken without effect, and another app gets a SecurityException. Both have exported=false. Alarm, boot, time and zone changes reach them (REMA rows) | am broadcast from the shell user and from the test app's user |
| INTE-5 | Providers | skill | same | Both file providers and the startup provider have exported=false. They serve cache/diagnostics and cache/prayercards only | aapt2 and res/xml |
| INTE-6 | PendingIntents | skill | same | The two pending intents of the app (tap, alarm) name their class and are FLAG_IMMUTABLE | Read in the code |
| INTE-7 | An extra of an unknown class | skill, #728 malformed input | differs (run-1, #835; run-2, #835) | Closed: BadParcelableException stops the app every time. Open: the form or 'There's no text to save' shows (run-1). A text extra named awaitedFile makes the app delete its database (run-2) | Test app sent VIEW, SEND, PROCESS_TEXT and MAIN with a Parcelable and a Serializable extra of its own class, as an extra, as the text and as the reminder extras, app closed and open; run-1 |
| INTE-8 | EXTRA_TEXT of a wrong type | skill | same | ['Unable to Import', "There's no text to save. Try again with a longer selection.", 'OK'] |  |
| INTE-9 | A nested intent extra | skill | same | A link with an intent extra for Settings: the app stays in front (['Confirm Import']) |  |
| INTE-10 | The reminder tap extra sent by another app | skill | same | Tap extra alone: ['Prayer Time', 'Not prayed yet', 'Today']. With Lena's prayer: ['1', '2', '3']. With an unknown id: ['1', '2', '3']. No protected name |  |
| INTE-11 | VIEW with http, file or another scheme | skill | same | file: ['Prayer Time', 'Not prayed yet', 'Today']. http: ['Prayer Time', 'Not prayed yet', 'Today'] |  |
| INTE-12 | VIEW with https on another host | skill | same | example.com: ['Prayer Time', 'Not prayed yet', 'Today'] |  |
| INTE-13 | A content address of the app's own provider | skill | same | The app's own log address: ['Unable to Import', 'The shared prayer card file appears to be invalid.', 'OK'] |  |
| INTE-14 | A provider that never answers | skill | differs (run-10, #827) | No message while the file is read. The good link and a good file never open until the app is stopped (36 s waited). Shared text still opens, because it has its own queue. Stopped and opened again: the link opens | A provider of the test app that never answers openFile, then a good link, a text and a good file, twice; run-10 |
| INTE-15 | A provider that sends without end | skill | same | ['Unable to Import', 'The shared prayer card file appears to be invalid.', 'OK'] |  |
| INTE-16 | Text of 262,144 bytes and one more | #728 | same | Saved with a title of 100 letters and details of 87,281. Prayer pages and the list open after it | As TEXT-4, form scrolled and saved |
| INTE-17 | Process text and send, app opened from Recents afterward | skill | same | Save to Prayer, saved, closed by Back, opened from Recents: ['Prayer Time', 'Not prayed yet']. Process ended between: ['Prayer Time', 'Not prayed yet'] |  |
| INTE-18 | Rotation after an import intent | Android | same | Tablet: link, form closed, turned and turned back: ['Prayer Time', 'Not prayed yet'], ['Prayer Time', 'Not prayed yet'] | pp_tablet_api36 |
| INTE-19 | No INTERNET permission | brief, 9. Release | same | No INTERNET: POST_NOTIFICATIONS, RECEIVE_BOOT_COMPLETED, SCHEDULE_EXACT_ALARM, USE_BIOMETRIC only. The release APK is checked by #729 | aapt2 dump permissions of the debug APK |
| INTE-20 | Device to device copy of the app's data | #773 | differs (known, #773) | Known and open as #773 |  |

### More edge cases from the code

| Id | Behavior | Source | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| EDGE-1 | A repeating reminder fires while the database cannot be opened | iOS repeating triggers | same | Database unreadable: notes [('0', None, None), ('1', 'Practicing Prayer', 'Time to pray'), ('5', 'Practicing Prayer', 'Time to pray')], next alarm [('2027-01-02 18:08:00', '0')]. The repeating one goes on (#797 holds) |  |
| EDGE-2 | An alarm that fires during a restore | no rule | same | Alarm due 2 s after Restore was tapped. Notifications [], []. Alarms after [] |  |
| EDGE-3 | Access to exact alarms taken away | brief D12 | differs (run-3, #834) | Alarm list empty at once, no notification at the time, came after opening (run-3) | Exact alarms allowed, daily reminder, then access taken away, app not opened; run-3 |
| EDGE-4 | Notifications allowed again in system settings after "Don't allow" | iOS same | same | Refused at the question: the switch is off or noted ['Allow Notifications', 'Notifications are turned off in Settings.', 'Open Settings', 'It’s Been a While', 'It’s Been a While After 30 Days']. Allowed in the system: ['Allow Notifications', 'It’s Been a While', 'It’s Been a While After 30 Days', 'Fewer days', 'More days'], alarms [('2027-01-01 19:06:00', '+44m47s841ms')]; a reminder set then: [], alarms [('2027-01-0 |  |
| EDGE-5 | Time zone change to the east past the reminder time | iOS same | same | 8:30 in Chicago to New York (9:30): note [], next 2027-01-05 09:00:00 |  |
| EDGE-6 | Confirm Import with no storage left | iOS needs no file | same | Confirm Import opens both times. Save answers "Couldn't Save", 'The import could not be saved'; the form stays | Storage filled to 8 KB, share link opened with the app open and closed, then Save |
| EDGE-7 | Shared text after the task is swiped away | no rule | same | Task removed with the form open: the draft file stays (True). Opened again: ['Prayer Time', 'Not prayed yet', 'Today'], file then: True |  |
| EDGE-8 | Backup and restore with the session unlocked before the picker | iOS has no such stop | same | Session unlocked before the picker: file whole, restore with the passphrase says Restore Complete, Lena Locked, Hugo Hidden, Boss and Alex back |  |
| EDGE-9 | 1.7.2 PIN lockout on Android 7 and on a phone without BOOT_COUNT | brief, PIN | unverified: no device of that version |  |  |
| EDGE-10 | A very large library | 1.7.2 and iOS | same | 200 cards with 10 prayers each: Collections in 3.6 s, Prayers in 3.3 s with reading the screen, order ['Prayer 000-0', 'Prayer 000-1', 'Prayer 000-2'], search '199-7' gives 3 row, 'Card 15' 7. Frames: {'Total frames rendered': '535', 'Janky frames': '156 (29.16%)', '90th percentile': '65ms', '99th percentile': '200ms'}. No ANR |  |
| EDGE-11 | Names with emoji, accents and punctuation in order | iOS localized compare | same | Android: #1, 🙏 Team, elan, Élan, Week 10, Week 2, Zoe. iOS by code: #1, 🙏 Team, elan, Élan, Week 10, Week 2, Zoe | Collections with these names |
| EDGE-12 | Greek capitals against small letters | iOS lowercased | differs (kept-13) | Android sets the Greek prayer aside as already on the card and takes STRASSE as new. iOS by code sets neither aside, because Swift makes no final sigma | Card with ΠΡΟΣΕΥΧΗ ΤΗΣ ΑΝΝΑΣ and Straße, import προσευχη της αννας and STRASSE |
| EDGE-13 | System language other than English | brief, Copy | same | App language German: text stays English, dates follow (Freitag, 1. Januar, ['22.11.2026']), ['Weekly on Sonntag at 18:30'] [EDGE-13.png] |  |
| EDGE-14 | 24-hour clock | brief, Copy | same | 24-hour time on: page ['Daily at 18:30'], editor ['18:30'], App Settings ['09:00'], the picker has no AM and PM [EDGE-14.png] |  |
| EDGE-15 | First weekday | iOS calendar | same | The list starts with Sonntag and is always Sunday first, as iOS (weekdaySymbols). The alarm is set for 2027-01-03 18:30, a Sunday | App in German, Monday first, weekly reminder on Sunday at 18:30 |
| EDGE-16 | After Quick Add saves | 1.7.2 ConfirmImportViewModel `SaveAsync` | same | Form closes, '2 prayers saved' on Home, as iOS; 1.7.2 went to Cards. Quick Add was not part of fix #802 |  |

## iOS 2.0.1

52 rows: `same` 11, `unverified` 41. "By code" is the reading at `0901b8f5`, before the fixes. Its six `missing` rows (RM-2, RM-3, RM-4, BK-1, BK-2, ST-1) were deferred by the brief, "Not carried over". Five were checked in the app after their fixes, and RM-3 was not run.

### iOS 2.0.1: Prayer Time

| Id | iOS 2.0.1 behavior | By code | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| i201-PT-1 | The top row shows the name of the collection the current card is in, with a down arrow. "Card 2 of 6" is gone. Loose Cards for none. Plain text, no button, when the session has one card | same by code | unverified: read in the code only, not run |  |  |
| i201-PT-2 | The name opens the sheet "Cards": cards under collection headers, in session order, "Prayed" under a card whose prayers are all recorded, check and selected state on the current card | same by code | unverified: read in the code only, not run |  |  |
| i201-PT-3 | The sheet opens scrolled to the current card | same by code | unverified: read in the code only, not run |  |  |
| i201-PT-4 | Choosing a card goes to its first face and records the face that is left. The current card closes the sheet and records nothing | same by code | unverified: read in the code only, not run |  |  |
| i201-PT-5 | If recording fails on the way to a chosen card, Try Again and Continue go to that card | same by code | unverified: read in the code only, not run |  |  |
| i201-PT-6 | The auto advance countdown waits while the sheet is open | same by code | unverified: read in the code only, not run |  |  |
| i201-PT-7 | What a screen reader says for the collection name: iOS hint "Shows your cards by collection" | platform convention | unverified: read in the code only, not run |  |  |
| i201-PT-8 | Cards run by collection, then card name, then prayer. An overdue session keeps the order of its list | same by code | unverified: read in the code only, not run |  |  |
| i201-PT-9 | "I Prayed" checkbox under each prayer, praying hands plus a small check, room kept for the check, spoken "I Prayed, <title>" with its state | same by code | unverified: read in the code only, not run |  |  |
| i201-PT-10 | With any prayer checked on a face, only checked ones are recorded, and "Only checked prayers will count as prayed." shows in room that is always kept | same by code | unverified: read in the code only, not run |  |  |
| i201-PT-11 | A More button per prayer holds Mark Answered or Mark Active, and the prayer stays on the card | platform convention | unverified: read in the code only, not run |  |  |
| i201-PT-12 | An answered prayer shows "Answered" with a round check | platform convention | unverified: read in the code only, not run |  |  |
| i201-PT-13 | "<title> marked as answered" or "marked as active" is announced at once | platform convention | unverified: read in the code only, not run |  |  |
| i201-PT-14 | The end says "You've reached the end of your cards" when a card was never shown, and otherwise that all were prayed for | same by code | unverified: read in the code only, not run |  |  |
| i201-PT-15 | A long card is split with room for the answered mark and the checked line, so marking a prayer moves nothing | same by code | unverified: read in the code only, not run |  |  |
| i201-PT-16 | A swipe that starts on the checkbox or More button moves the card and does not press the control | needs a run | same | Swipe begun on More: Ben, begun on I Prayed: Ben; not checked afterwards [None], no menu |  |
| i201-PT-17 | With Landscape Mode on, a phone opens Prayer Time in landscape and can then be turned to portrait | needs a run | same | Opened in landscape, the emulator's turn: [(2424, 1080), (2424, 1080), (2424, 1080), (1080, 2424), (2424, 1080)] |  |
| i201-PT-18 | Coming back from another app keeps landscape | needs a run | same | Home, another app, back: landscape (2424, 1080), same card ['Church', 'Sarah', '1 of 14']. After the process ended: (2424, 1080) ['Church', 'Sarah', '1 of 14'] |  |
| i201-PT-19 | "Couldn't Start Prayer Time" shows when the collections cannot be read, from every Pray button and from "Pray Now" | same by code | unverified: read in the code only, not run |  |  |

### iOS 2.0.1: Merge cards

| Id | iOS 2.0.1 behavior | By code | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| i201-MG-1 | "Merge…" in selection mode, enabled from two selected cards that are not system cards | platform convention | unverified: read in the code only, not run |  |  |
| i201-MG-2 | Page titled "Merge N Cards": Name starts as the first selected card, then the names in selection order, then the warning that the originals are deleted | same by code | unverified: read in the code only, not run |  |  |
| i201-MG-3 | "The new card will be Locked." or "Hidden." only when a prayer gains protection | same by code | unverified: read in the code only, not run |  |  |
| i201-MG-4 | Merge is off for a blank name. A changed name is not lost by accident | platform convention | unverified: read in the code only, not run |  |  |
| i201-MG-5 | Result: collection of the first card, favorite if any was, strongest protection, unarchive target kept, all prayers moved, originals deleted, one write | same by code | unverified: read in the code only, not run |  |  |
| i201-MG-6 | "Merged N cards into <name>", selection ends, reminders are rebuilt once | platform convention | unverified: read in the code only, not run |  |  |
| i201-MG-7 | "Couldn't Merge Cards" on failure, and nothing is changed | same by code | unverified: read in the code only, not run |  |  |
| i201-MG-8 | Beside a list, an open original is replaced by the new card, and stays shut when that card is protected and the app is locked | needs a run | same | Tablet: Ben open beside Church, Ben and Sarah merged to Both: Both's page stands in Ben's place (['Both, 3 active prayers, Exams, Job', 'Merged 2 cards into Both', 'Both, Church, Not prayed yet']). The protected and locked half is read in the code only [i201-MG-8.png] | pp_tablet_api36 |
| i201-MG-9 | A lock closes the page only when it names a protected card | same by code | unverified: read in the code only, not run |  |  |

### iOS 2.0.1: Home lists

| Id | iOS 2.0.1 behavior | By code | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| i201-HL-1 | "It's Been a While" explains itself: "You haven't prayed for these in more than N days." | same by code | same | ["You haven't prayed for these in more than 30 days."] | Opened It's Been a While |
| i201-HL-2 | Grouped by collection, then card, longest wait first at every level | same by code | unverified: read in the code only, not run |  |  |
| i201-HL-3 | Each row says when it was last prayed for, in Home's words, also to a screen reader, in place of the card name | same by code | unverified: read in the code only, not run |  |  |
| i201-HL-4 | A "Pray" button at the bottom prays for exactly the listed prayers in list order, and the list reloads afterwards | same by code | same | Pray starts with the listed prayers in list order |  |
| i201-HL-5 | The day setting is read at each load | same by code | unverified: read in the code only, not run |  |  |

### iOS 2.0.1: Archived cards

| Id | iOS 2.0.1 behavior | By code | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| i201-AR-1 | Prayers of archived cards are left out of Home's counts and lists, and of Answered on This Day | same by code | unverified: read in the code only, not run |  |  |
| i201-AR-2 | Left out of the Prayers tab, a tag's page and tag counts | same by code | unverified: read in the code only, not run |  |  |
| i201-AR-3 | Left out of Prayer Time for All Prayers and By Tags, kept when the archived card or its collection is chosen | same by code | unverified: read in the code only, not run |  |  |
| i201-AR-4 | No reminder, no Recently Notified mark and no permission question because of them | same by code | unverified: read in the code only, not run |  |  |
| i201-AR-5 | An archived prayer's page and editor still open, and a lock does not take it for a protected one | same by code | unverified: read in the code only, not run |  |  |

### iOS 2.0.1: Reminders and notifications

| Id | iOS 2.0.1 behavior | By code | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| i201-RM-1 | A weekly reminder with no stored weekday keeps the weekday of its first fire, and the editor shows that day (#579) | same by code | unverified: read in the code only, not run |  |  |
| i201-RM-2 | Recently Notified follows the weekday or day of the month that was chosen, also on the last day of a shorter month (#529) | missing | same | Row REMA-23 (#797 holds) |  |
| i201-RM-3 | A fire from before the reminder was set does not count. The set time is stored under `ReminderSetTicks` and survives a later title change (#529) | missing | unverified: read in the code only, not run |  |  |
| i201-RM-4 | Tapping the reminder of a protected prayer asks to unlock ("Open protected prayer") and opens that prayer's page (#551) | missing | same | Row REMA-10 (#799 holds) |  |
| i201-RM-5 | If that unlock is cancelled, or the prayer is not protected, the usual question is asked | same by code | unverified: read in the code only, not run |  |  |

### iOS 2.0.1: Backup & Restore

| Id | iOS 2.0.1 behavior | By code | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| i201-BK-1 | "Earlier data found" lists each kept older database with date, card count and prayer count, newest first, and is absent with none (#526) | missing | same | Fixes checked in the app, #800 |  |
| i201-BK-2 | "Get Back" asks, asks the owner when protected data is involved, replaces the data, keeps the current data as another kept file, and says what happened (#526) | missing | same | Fixes checked in the app, #801 |  |
| i201-BK-3 | Restore is busy while the chosen file is read | same by code | unverified: read in the code only, not run |  |  |

### iOS 2.0.1: Tour, settings and help

| Id | iOS 2.0.1 behavior | By code | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| i201-ST-1 | "Take the Tour Again" works after a share link opened the app (#528) | missing | same | Row ONBO-12 (#807 holds) |  |
| i201-ST-2 | The switch is named "Landscape Mode", on phones only, with a text that says Prayer Time opens in landscape | platform convention | unverified: read in the code only, not run |  |  |
| i201-ST-3 | Help has "Can I merge cards?" after "Can I move a prayer to a different card?" | platform convention | unverified: read in the code only, not run |  |  |
| i201-ST-4 | The Prayer Time answer covers the collection name, "I Prayed", Mark Answered and landscape | platform convention | unverified: read in the code only, not run |  |  |

### iOS 2.0.1: PIN and privacy

| Id | iOS 2.0.1 behavior | By code | Result | What was seen | Device and steps |
| --- | --- | --- | --- | --- | --- |
| i201-PN-1 | A lockout after five wrong PINs cannot be lengthened or shortened by changing the clock, and after a restart lasts at most its own length (#771, #772 on dev) | platform convention | unverified: read in the code only, not run |  |  |
| i201-PN-2 | Quick Add drops a picked card that became protected when the app locks, also an archived one | same by code | unverified: read in the code only, not run |  |  |

### iOS 2.0.1: left out

| Change | Reason |
|---|---|
| Fold bar room, `FoldLayout`, `FoldBarRoom` (#592) | iPhone Duo only. Android has its own fold rules (#714 to #724) |
| Share extension stays open with Close after a failed save (#527) | iOS extension. Android has a share target inside the app. Brief, Not carried over |
| Two pending shared texts handed over in turn, `handOffCount` (#531) | iOS app group hand-off. Android has one queue in the process, InboundShareHandler.kt |
| Error texts of the Import Text shortcut | iOS App Shortcut. Brief, Not carried over |
| Landscape on iPhone (#599), #597, #764 | iOS window handling, apart from PT-17 and PT-18 |
| Upgrade gate checks, tests (#492, #493), project and version files | No person sees them |
| `ProtectedCardName`, `PrayButton`, `storedCard`, `QuickAddSystemCard` (#496, #593) | Refactoring with the same screens |

## Questions

The iOS code is the expected behavior wherever the brief says something else, and the shipped iOS code answers each difference. Rows 1 to 15 are those differences. The other tables list iOS rules the brief does not state, and places where the Android app follows a later issue than the brief. "Android" is what the code at `0901b8f5` did.

### The brief says something else than the iOS code

| # | Brief heading | The brief says | iOS 2.0.0 code | Android |
|---|---|---|---|---|
| 1 | Collections, a collection, a card | The Quick Add and system cards offer only Pray and Move To (`CardRowActionModel.swift`) | Pray only when the card has an active prayer. The Quick Add row's menu also offers Share (`CardRowActions.swift`) | No row menu. The card's page has Pray and Move To, and never Share for Quick Add |
| 2 | Collections, a collection, a card | A long press also starts selecting | A long press opens the row menu and never starts selecting | Follows the brief |
| 3 | Collections, a collection, a card | "Archived Cards" apart | The row shows the stored name "Archived" | The row says "Archived Cards", the page "Archived" |
| 4 | Collections, a collection, a card | Delete with the prayer count | Two counts: all prayers on the card's page, active prayers in the row menu and in bulk delete | Follows iOS |
| 5 | Prayers and a prayer | Pray, Share and Edit are in the long-press menu | The lists opened from Home pass no Pray and no Edit | Follows iOS |
| 6 | Prayer Time | Opens in landscape, with a footer under Landscape Mode, on phones only | Rotation is only allowed. The label is "Allow Landscape", with no such footer, and the row also shows on iPad (`OrientationPolicy`) | Follows the brief and 1.7.2 |
| 7 | Prayer Time | Edges of up to three remaining cards | The edges count the faces left, not the cards (`IndexCardStack.edgeCount`) | Follows iOS |
| 8 | Prayer Time | By Tags and By Collection show only when they have prayers to pray | A Locked collection is listed while locked even with no active prayer | Follows iOS |
| 9 | Settings screens | After the app locks, Settings returns to its opening page | Only when Collections is the open page (`AppShell.swift`) | Follows iOS |
| 10 | Decisions, D7 | Same rule as iOS and as 1.7.2 | True for iOS. 1.7.2 asked for the app PIN after a failed or cancelled system check | Follows iOS. That route is gone for people who used it |
| 11 | The upgrade contract, PIN | The lockout is as on iOS and safe against a clock set back | A clock set back a year extends the iOS lockout to a year | The time left is capped at one full lock |
| 12 | Sharing and importing | The clipboard prompt shows for text on the clipboard | Only when the clip looks like a web address (`probableWebURL`) | Any plain text, as in 1.7.2 and #621 |
| 13 | The upgrade contract, Database | No `PRAGMA journal_mode` is ever written | `BackupArchive.swift` writes `PRAGMA journal_mode = DELETE` on its copies | Follows the brief |
| 14 | Settings screens | The app also logs where the iOS app does | Only MetricKit crashes and hangs are logged | Crashes, ANRs and native crashes |
| 15 | Not carried over | The other 2.0.1 issues concern iOS code or the iPhone Duo alone | #756, #757, #758 and #759 change behavior and are not in iOS 2.0.0 | Built on Android (#760 and others) |

### iOS rules the brief does not state

| # | Area | iOS 2.0.0 code | Android |
|---|---|---|---|
| 16 | Home | Prayer Time is disabled at 0 unanswered | Enabled, and a message shows (design spec, Affordances) |
| 17 | Collections | A collection row has a menu with Prayer Time, Edit and Delete | None (design spec, Affordances) |
| 18 | A collection | A card row has swipes for Favorite, Archive and Delete | None (design spec, Gap resolution 6) |
| 19 | A card | A search field on the page | Search Prayers in the menu (#664) |
| 20 | Settings, Collections | A swipe deletes | Long press only (#667) |
| 21 | Tags | The system tag can be edited from the list | Only from its own page |
| 22 | Tags, custom color | A swatch is saved 600 ms after each pick | Saved on OK |
| 23 | Sharing and importing | Two more errors exist: "There's no text to save..." and "That prayer is too long to save from the share sheet..." | Shows both |
| 24 | Confirm Import | Picking the same card again sets added-back prayers aside again | Keeps them in the form, as 1.7.2 and #618 |

### The brief matches iOS, and the Android app follows a later issue

The brief needs a line for each, or the next reader will report them as faults.

| # | The brief and iOS | Android | Decided by |
|---|---|---|---|
| 25 | Session order by card name, then prayer title | By collection first | #676, #683 |
| 26 | "Card 2 of 6" at the top. The design spec says it too | The collection's name, which opens a list to go to any card | #676 |
| 27 | A circle marks a prayer answered. The design spec mentions it too | "I Prayed" checkbox, Mark Answered in the menu | #678 |
| 28 | Next records every prayer on the face | With any box checked, only the checked ones | #678 |
| 29 | One end text | A second text when cards were skipped | #676 |
| 30 | Prayers of archived cards count, show, can be searched and remind | They do none of these | #613, #642, #651, #657, #687 |
| 31 | It's Been a While lists oldest first with the card's name | Grouped by collection, with the last prayed date and Pray | #670 |
| 32 | No merging of cards, 13 Help questions | Merge, 14 questions | #760 |
| 33 | Delete All Cards & Prayers on an unprotected collection asks for no owner | Asks when it holds a protected card while locked | #662, #699 |

### Open for the maintainer

Row 30 reaches people who update from 1.7.2: a reminder on an archived card's prayer stops with no notice. The goal of the brief says "Nobody loses ... a reminder". Should the release notes say so, or should those reminders stay?
