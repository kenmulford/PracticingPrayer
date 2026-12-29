Status: approved 2026-12-28
Brief: docs/designs/earlier-data-found-in-backup-and-restore/brief.md

## Flows

- Get earlier data back: `backup-and-restore`, `get-back-confirmation`, the owner check when it applies, the Restoring overlay, then `get-back-result` over Home
- Cancel: `backup-and-restore`, `get-back-confirmation`, `backup-and-restore`
- Owner check cancelled or failed: `backup-and-restore`, `get-back-confirmation`, the owner check, `backup-and-restore`, with nothing changed and no alert
- Damaged file, or a failure before the swap: `backup-and-restore`, `get-back-confirmation`, the owner check when it applies, `get-back-result`, `backup-and-restore`
- Failure during the swap, with the current data put back: the same steps, then `get-back-result` over Home, because the tabs are rebuilt as after a restore today
- Failure during the swap, with the current data not put back: `get-back-result` over today's "Can't Open Your Prayers" page, whose Try Again puts it back

## Per-screen layout

### backup-and-restore

The existing Backup & Restore page, with a list of kept data that a person can get back.

A `Form` with the Backup and Restore sections as they are today, then an "Earlier data found" section with one row per kept file, newest first. A row stacks the date and time, the counts ("12 cards, 48 prayers") in secondary text, and the Get Back button, so it holds at the largest text size. Section footer: "Older data kept on this device. Getting it back replaces your current data." iPhone, iPad and iPhone Duo keep today's Settings layouts.

### get-back-confirmation

Confirms that the chosen earlier data replaces the current data.

A system alert over Backup & Restore. Title: "Get Back This Data?" Message: "The data from Dec 20, 2026 at 8:14 AM will replace all your current data. Nothing is merged. Your current data is kept, so you can get it back too." The date and time are the row's. Buttons: Cancel and Get Back.

### get-back-result

Says how getting the data back ended.

A system alert with OK. Done, over Home: "Restore Complete", "Your earlier data is back. The data it replaced is listed in Backup & Restore." Not done, over Backup & Restore, or over Home when the swap had begun, titled "Restore Failed", with one of three messages. General: "Your data wasn't changed. Restart the app and try again." Storage: "Your data wasn't changed. Free up some storage, then try again." Damaged: "This earlier data is damaged and can't be opened. Your data wasn't changed."

## Required states

- `backup-and-restore`: empty: with no kept file the section is absent, header and footer included. Loading: the section appears once the kept files are read, with nothing in its place before then, and the existing Restoring overlay covers the app while data is got back. Error: a damaged file's row shows its date and time and Get Back, with no counts. Disabled: every Get Back button while a backup or a restore runs.
- `get-back-confirmation`: empty: does not apply. Loading: the Restoring overlay follows it. Error: a cancelled or failed owner check returns to the page with nothing changed and no alert. Disabled: never.
- `get-back-result`: empty: does not apply. Loading: the Restoring overlay, before the alert. Error: the Restore Failed alert with the general, storage or damaged message. Disabled: never.

## Affordances

| Screen | Platform | Control | Action |
|---|---|---|---|
| backup-and-restore | iOS | `Button("Back Up Now", systemImage: "arrow.up.doc")` | Back up the current data. Unchanged |
| backup-and-restore | iOS | `Button(role: .destructive)` | Restore from Backup…, which starts a restore from a file. Unchanged. The confirm step is today's Restore Backup? alert |
| backup-and-restore | iOS | `Button("Get Back")` | Ask to get back that row's kept file. Borderless style, 44 pt touch area, VoiceOver label "Get Back" followed by the row's date and time |
| get-back-confirmation | iOS | `Button("Get Back", role: .destructive)` | Replace the current data with the chosen kept file (DESTRUCTIVE). The confirm step is this alert, then the owner check when it applies |
| get-back-confirmation | iOS | `Button("Cancel", role: .cancel)` | Close with nothing changed |
| get-back-result | iOS | `alert(_:isPresented:presenting:actions:message:)` | OK closes the message |

## Pattern to mirror

The frames fix layout and words, and the app's own pattern decides navigation.

- `backup-and-restore`: `ios/PrayerApp/Backup/BackupRestoreView.swift`
- `get-back-confirmation`: `ios/PrayerApp/Backup/RestoreSection.swift`
- `get-back-result`: the alerts of `ios/PrayerApp/AppShell.swift`

## Gap resolutions

| Question | Resolution |
|---|---|
| Whether Get Back needs the owner check | Only when the app is locked and the current data or a kept file holds a Locked or Hidden card or collection, because older data can hold a card from before it was protected. It runs after the confirmation. When nothing is protected, nothing is asked: no Face ID, no PIN and no PIN setup (the maintainer, 2026-12-28). A damaged kept file does not count as protected. It uses `ConfidentialSession.verifyOwner(reason:)` in `ios/PrayerApp/Confidential/ConfidentialSession.swift`, which leaves the app locked |
| What the two counts include | Every card and prayer the person added, archived cards and answered prayers included. The app's built-in cards are left out (the maintainer, 2026-12-28) |
| What a row shows while locked when everything in its file is Locked or Hidden | The date and time, "0 cards, 0 prayers" and Get Back, because the brief allows no note that something was left out |
