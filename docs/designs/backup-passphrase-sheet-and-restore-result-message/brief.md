# Backup passphrase sheet and restore result message

The sheet that asks for a passphrase when backing up or restoring protected cards, and the message shown after a restore, in the native iOS app: `ios/PrayerApp/Backup/BackupRestoreView.swift`, `ios/PrayerApp/Backup/RestoreSection.swift`, `ios/PrayerApp/AppShell.swift`. Part of 2.0.0, epic #441, release blockers 2 and 4 of `docs/plans/2.0.0-ios-build-handoff.md`. Native SwiftUI, minimum iOS 26.0. The Android app is out of scope.

## Today

- Both passphrase prompts are alerts. The backup share sheet opens while the alert is still closing, so iOS usually drops it.
- Cancel, or a wrong passphrase, still replaces all data and leaves the protected cards out, with no visible message.
- The result of a restore is only spoken by VoiceOver.

## Requirements: passphrase sheet

- One sheet design with two uses, Protect Backup and Enter Passphrase. It replaces both alerts, because a sheet can hold an error under the field and has an `onDismiss` that sharing can start from.
- It is a system sheet with a grouped `Form` in a `NavigationStack`, an inline title, the system X (`Button(role: .close)`) and checkmark (`Button(role: .confirm)`), from `.project/design-system.md`, Sheets.
- The passphrase field has focus when the sheet opens, so the keyboard is up.
- The passphrase field has a show and hide button, the eye symbol, in both uses, because a typo in Protect Backup can't be recovered from (the maintainer, 2026-12-25). The passphrase is hidden by default. The button has a 44 pt touch area and the VoiceOver label "Show passphrase" or "Hide passphrase", and tapping it keeps the text and the focus.
- Protect Backup: title "Protect Backup". Field "Passphrase". Text under it: "At least 12 characters. You'll need this passphrase to restore your protected cards. We can't recover it for you." The checkmark is disabled below 12 characters. X makes no backup.
- Enter Passphrase: title "Enter Passphrase". Field "Passphrase". Text under it: "This backup includes protected cards. Enter its passphrase to restore everything." The checkmark, read by VoiceOver as "Restore", is disabled while the field is empty.
- Below that, in its own group, a "Restore Without Protected Cards" button. Text under it: "Replaces all your current data, including protected cards, with everything else in this backup."
- X and swiping down stop the restore, with nothing replaced (the maintainer, 2026-12-25).
- A wrong passphrase keeps the sheet open and asks again before anything is replaced (the maintainer, 2026-12-25). The field is emptied and keeps focus. The text under it becomes "That passphrase isn't right. Nothing was replaced. Try again." with a warning symbol, in the error color.
- While the passphrase is checked, a progress indicator replaces the checkmark, and the field and button are disabled.

## Requirements: restore result message

- A system alert over Home, because the tabs are rebuilt after a restore and open on Home. It has one button, OK.
- Everything restored: title "Restore Complete", message "Everything in this backup was restored."
- Protected cards left out: title "Restore Complete", message "The protected cards in this backup weren't restored. To include them, restore it again with the passphrase."
- Failed: title "Restore Failed", message "Your data wasn't changed. Restart the app and try again." (the maintainer, 2026-12-25). It is true for every failure, because the restore keeps the old data until the restored data opens: blocker 25 of the handoff.

## Devices to draw

- iPhone 440 by 956 pt. iPad portrait 1032 by 1376 pt and landscape 1376 by 1032 pt. Duo closed 466 by 678 pt, open wide 951 by 669 pt, open tall 669 by 951 pt, half folded wide and half folded tall.
- Each in light, dark and the largest text size, accessibility5.
- Held wide, the sheet sits on the trailing side of the fold with `.presentationPlacement(.trailing)`. Half folded, neither the sheet nor the alert crosses the fold.
- On a closed Duo the system puts the sheet's X and checkmark on the trailing rail. On an open Duo they are in the sheet's top bar.

## Out of scope

- The "This backup includes confidential cards" choice, the "Restore Backup?" confirmation, the file picker and the "Restoring" overlay keep today's design.
- An invalid backup file keeps today's alert on Backup & Restore.
