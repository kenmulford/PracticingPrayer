Status: approved 2026-12-26
Brief: docs/designs/backup-passphrase-sheet-and-restore-result-message/brief.md

## Flows

- Back up with a passphrase: `passphrase-iphone`, then the system share sheet
- Restore a protected backup: `passphrase-iphone`, `result-iphone`. The same on each device
- Wrong passphrase: `passphrase-iphone` stays open and asks again
- Fold during entry: `passphrase-duo-closed`, `passphrase-duo-open`, `passphrase-duo-half-folded`, with the typed text and focus kept

## Per-screen layout

### passphrase-iphone

The passphrase sheet on iPhone.

440 by 956 pt. The sheet fills the width and the keyboard is up. Cases: Protect Backup, Enter Passphrase, a wrong passphrase, and checking. The first three in light, dark and the largest text size.

### passphrase-ipad

The passphrase sheet on iPad.

Portrait 1032 by 1376 pt and landscape 1376 by 1032 pt. The sheet is a centered card, 580 pt wide, clear of the keyboard. Cases: Protect Backup, Enter Passphrase, a wrong passphrase, and checking. The first three in light, dark and the largest text size.

### passphrase-duo-closed

The passphrase sheet on a closed Duo.

466 by 678 pt. X and the checkmark are on the trailing rail, where the system puts them. Cases: Protect Backup, Enter Passphrase, a wrong passphrase, and checking. The first three in light, dark and the largest text size.

### passphrase-duo-open

The passphrase sheet on an open, flat Duo.

Held wide 951 by 669 pt and held tall 669 by 951 pt. Held wide, the sheet is on the trailing side of the fold, 440 pt wide. Held tall, the system places it. Cases: Protect Backup, Enter Passphrase, a wrong passphrase, and checking. The first three in light, dark and the largest text size.

### passphrase-duo-half-folded

The passphrase sheet on a half folded Duo.

Held wide 951 by 669 pt and held tall 669 by 951 pt. Held wide, as flat. Held tall, the sheet is above the fold and the keyboard below it. Cases: Protect Backup, Enter Passphrase, a wrong passphrase, and checking. The first three in light, dark and the largest text size.

### result-iphone

The restore result message on iPhone.

440 by 956 pt. The alert is centered over Home. Cases: everything restored, protected cards left out, failed. Each in light, dark and the largest text size.

### result-ipad

The restore result message on iPad.

Portrait 1032 by 1376 pt and landscape 1376 by 1032 pt. The alert is centered over Home. Cases: everything restored, protected cards left out, failed. Each in light, dark and the largest text size.

### result-duo-closed

The restore result message on a closed Duo.

466 by 678 pt. The alert is centered over Home. Cases: everything restored, protected cards left out, failed. Each in light, dark and the largest text size.

### result-duo-open

The restore result message on an open, flat Duo.

Held wide 951 by 669 pt and held tall 669 by 951 pt. Held wide, the alert is on the trailing side of the fold. Held tall, it is centered. Cases: everything restored, protected cards left out, failed. Each in light, dark and the largest text size.

### result-duo-half-folded

The restore result message on a half folded Duo.

Held wide 951 by 669 pt and held tall 669 by 951 pt. The system places the alert. Held wide, it is on the leading side of the fold. Held tall, it is below the fold. Cases: everything restored, protected cards left out, failed. Each in light, dark and the largest text size.

## Required states

- `passphrase-iphone`: empty: the field is empty and focused and the checkmark is disabled. Loading: a spinner replaces the checkmark, the field and button are disabled, X still works. Error: the field is emptied and the text under it says the passphrase isn't right. Disabled: the checkmark below 12 characters in Protect Backup, or with an empty field in Enter Passphrase.
- `passphrase-ipad`: empty: the field is empty and focused and the checkmark is disabled. Loading: a spinner replaces the checkmark, the field and button are disabled, X still works. Error: the field is emptied and the text under it says the passphrase isn't right. Disabled: the checkmark below 12 characters in Protect Backup, or with an empty field in Enter Passphrase.
- `passphrase-duo-closed`: empty: the field is empty and focused and the checkmark is disabled. Loading: a spinner replaces the checkmark, the field and button are disabled, X still works. Error: the field is emptied and the text under it says the passphrase isn't right. Disabled: the checkmark below 12 characters in Protect Backup, or with an empty field in Enter Passphrase.
- `passphrase-duo-open`: empty: the field is empty and focused and the checkmark is disabled. Loading: a spinner replaces the checkmark, the field and button are disabled, X still works. Error: the field is emptied and the text under it says the passphrase isn't right. Disabled: the checkmark below 12 characters in Protect Backup, or with an empty field in Enter Passphrase.
- `passphrase-duo-half-folded`: empty: the field is empty and focused and the checkmark is disabled. Loading: a spinner replaces the checkmark, the field and button are disabled, X still works. Error: the field is emptied and the text under it says the passphrase isn't right. Disabled: the checkmark below 12 characters in Protect Backup, or with an empty field in Enter Passphrase.
- `result-iphone`: empty: does not apply. Loading: today's Restoring overlay, before the alert. Error: the Restore Failed alert. Disabled: never.
- `result-ipad`: empty: does not apply. Loading: today's Restoring overlay, before the alert. Error: the Restore Failed alert. Disabled: never.
- `result-duo-closed`: empty: does not apply. Loading: today's Restoring overlay, before the alert. Error: the Restore Failed alert. Disabled: never.
- `result-duo-open`: empty: does not apply. Loading: today's Restoring overlay, before the alert. Error: the Restore Failed alert. Disabled: never.
- `result-duo-half-folded`: empty: does not apply. Loading: today's Restoring overlay, before the alert. Error: the Restore Failed alert. Disabled: never.

## Affordances

| Screen | Platform | Control | Action |
|---|---|---|---|
| passphrase-iphone | iOS | `SecureField` | Enter the passphrase. Focused on open. Return does what an enabled checkmark does |
| passphrase-iphone | iOS | `Button` | Show or hide the passphrase, the eye symbol at the trailing end of the field. Hidden by default. 44 pt touch area, VoiceOver label "Show passphrase" or "Hide passphrase", and the text and focus stay |
| passphrase-iphone | iOS | `Button(role: .close)` | Close. No backup is made, and a restore stops with nothing replaced. Swiping down does the same |
| passphrase-iphone | iOS | `Button(role: .confirm)` | Protect Backup, or Restore everything (DESTRUCTIVE). The confirm step is today's Restore Backup? alert, shown before the file picker |
| passphrase-iphone | iOS | `Button(role: .destructive)` | Restore Without Protected Cards (DESTRUCTIVE). The confirm step is today's Restore Backup? alert, shown before the file picker |
| passphrase-ipad | iOS | `SecureField` | Enter the passphrase. Focused on open. Return does what an enabled checkmark does |
| passphrase-ipad | iOS | `Button` | Show or hide the passphrase, the eye symbol at the trailing end of the field. Hidden by default. 44 pt touch area, VoiceOver label "Show passphrase" or "Hide passphrase", and the text and focus stay |
| passphrase-ipad | iOS | `Button(role: .close)` | Close. No backup is made, and a restore stops with nothing replaced. Swiping down does the same |
| passphrase-ipad | iOS | `Button(role: .confirm)` | Protect Backup, or Restore everything (DESTRUCTIVE). The confirm step is today's Restore Backup? alert, shown before the file picker |
| passphrase-ipad | iOS | `Button(role: .destructive)` | Restore Without Protected Cards (DESTRUCTIVE). The confirm step is today's Restore Backup? alert, shown before the file picker |
| passphrase-duo-closed | iOS | `SecureField` | Enter the passphrase. Focused on open. Return does what an enabled checkmark does |
| passphrase-duo-closed | iOS | `Button` | Show or hide the passphrase, the eye symbol at the trailing end of the field. Hidden by default. 44 pt touch area, VoiceOver label "Show passphrase" or "Hide passphrase", and the text and focus stay |
| passphrase-duo-closed | iOS | `Button(role: .close)` | Close. No backup is made, and a restore stops with nothing replaced. Swiping down does the same |
| passphrase-duo-closed | iOS | `Button(role: .confirm)` | Protect Backup, or Restore everything (DESTRUCTIVE). The confirm step is today's Restore Backup? alert, shown before the file picker |
| passphrase-duo-closed | iOS | `Button(role: .destructive)` | Restore Without Protected Cards (DESTRUCTIVE). The confirm step is today's Restore Backup? alert, shown before the file picker |
| passphrase-duo-open | iOS | `SecureField` | Enter the passphrase. Focused on open. Return does what an enabled checkmark does |
| passphrase-duo-open | iOS | `Button` | Show or hide the passphrase, the eye symbol at the trailing end of the field. Hidden by default. 44 pt touch area, VoiceOver label "Show passphrase" or "Hide passphrase", and the text and focus stay |
| passphrase-duo-open | iOS | `Button(role: .close)` | Close. No backup is made, and a restore stops with nothing replaced. Swiping down does the same |
| passphrase-duo-open | iOS | `Button(role: .confirm)` | Protect Backup, or Restore everything (DESTRUCTIVE). The confirm step is today's Restore Backup? alert, shown before the file picker |
| passphrase-duo-open | iOS | `Button(role: .destructive)` | Restore Without Protected Cards (DESTRUCTIVE). The confirm step is today's Restore Backup? alert, shown before the file picker |
| passphrase-duo-open | iOS | `presentationPlacement(.trailing)` | Keep the sheet off the fold when held wide |
| passphrase-duo-half-folded | iOS | `SecureField` | Enter the passphrase. Focused on open. Return does what an enabled checkmark does |
| passphrase-duo-half-folded | iOS | `Button` | Show or hide the passphrase, the eye symbol at the trailing end of the field. Hidden by default. 44 pt touch area, VoiceOver label "Show passphrase" or "Hide passphrase", and the text and focus stay |
| passphrase-duo-half-folded | iOS | `Button(role: .close)` | Close. No backup is made, and a restore stops with nothing replaced. Swiping down does the same |
| passphrase-duo-half-folded | iOS | `Button(role: .confirm)` | Protect Backup, or Restore everything (DESTRUCTIVE). The confirm step is today's Restore Backup? alert, shown before the file picker |
| passphrase-duo-half-folded | iOS | `Button(role: .destructive)` | Restore Without Protected Cards (DESTRUCTIVE). The confirm step is today's Restore Backup? alert, shown before the file picker |
| passphrase-duo-half-folded | iOS | `presentationPlacement(.trailing)` | Keep the sheet off the fold when held wide |
| result-iphone | iOS | `alert` | OK closes the message |
| result-ipad | iOS | `alert` | OK closes the message |
| result-duo-closed | iOS | `alert` | OK closes the message |
| result-duo-open | iOS | `alert` | OK closes the message |
| result-duo-half-folded | iOS | `alert` | OK closes the message |

## Pattern to mirror

The frames fix layout and words, and the app's own pattern decides navigation.

- `passphrase-iphone`: `ios/PrayerApp/Confidential/SetPinSheet.swift`
- `passphrase-ipad`: `ios/PrayerApp/Confidential/SetPinSheet.swift`
- `passphrase-duo-closed`: `ios/PrayerApp/Confidential/SetPinSheet.swift`
- `passphrase-duo-open`: `ios/PrayerApp/Confidential/SetPinSheet.swift`
- `passphrase-duo-half-folded`: `ios/PrayerApp/Confidential/SetPinSheet.swift`
- `result-iphone`: the alerts of `ios/PrayerApp/AppShell.swift`
- `result-ipad`: the alerts of `ios/PrayerApp/AppShell.swift`
- `result-duo-closed`: the alerts of `ios/PrayerApp/AppShell.swift`
- `result-duo-open`: the alerts of `ios/PrayerApp/AppShell.swift`
- `result-duo-half-folded`: the alerts of `ios/PrayerApp/AppShell.swift`

## Gap resolutions

| Question | Resolution |
|---|---|
| Which red for the error and the destructive button | `#B3261E` in light and `#FF8A80` in dark, the red of the approved Home, Cards and Tags screens, because system red on the light page is under 4.5:1 |
| Sheet background before step 3 adds the palette | The system's grouped background in step 1, then the page color with step 3 |
| A check that ends after X or a swipe | It restores nothing |
| A protected part that is damaged, not a wrong passphrase | Nothing is replaced, and today's invalid backup alert shows |
| Right passphrase, but the protected cards can't be added | The message for protected cards left out |
| Other prompts while the result shows | They wait until OK |
| Where the system puts the alert on a half folded Duo | Checked on Dev Duo with iOS 27.3: on the leading side of the fold held wide and below the fold held tall. The drawings show that, and the app doesn't force a position |
| Where the system puts the sheet on a Duo held tall and half folded | Drawn above the fold, with the keyboard below it |
| A mistyped passphrase in Protect Backup | The show and hide button, in both uses (the maintainer, 2026-12-25) |
| Text under Restore Without Protected Cards | "Replaces all your current data, including protected cards, with everything else in this backup." (the maintainer, 2026-12-25) |
