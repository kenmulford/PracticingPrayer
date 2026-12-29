# Earlier data found in Backup and Restore

Issue #526, milestone "2.0.1 iOS". Native iOS app only, SwiftUI, minimum iOS 26.0. When an interrupted restore leaves an older database beside newer data, the app keeps both, uses the newer one and renames the older file to `prayer_app_kept_<id>.db`. No screen shows that file. This change lets a person see each kept database and get it back.

## Decisions (the maintainer, 2026-12-28)

- An "Earlier data found" section in Settings > Backup & Restore, below Restore. It shows only when a kept file exists, so it has no empty state.
- One row for each kept file, newest first, with a "Get Back" button that asks for confirmation.
- Getting it back replaces the current data, with no merging. The current data is kept as a new `prayer_app_kept_<id>.db`, so it can be got back too. The chosen kept file stays unchanged.
- Each row shows the date and time last changed, the number of cards and the number of prayers.
- Get Back uses the existing Restoring overlay. It is disabled during a backup or a restore. If it fails, an alert says that the current data was not changed.

## Requirements (issue #526)

- A kept file is never deleted, by this screen, a launch or a restore.
- While the app is locked, nothing in a kept file that is Locked or Hidden, by its own setting or by its collection, is named, shown or counted. There is no placeholder row and no note that something was left out.
- A damaged kept file is still listed, with no card or prayer details. Trying to get it back changes nothing, and an alert says that this earlier data is damaged and can't be opened and that the current data was not changed. The other kept files can still be got back.

## Screens

The existing Backup & Restore screen, on iPhone, iPad and iPhone Duo. The rest of that screen does not change.