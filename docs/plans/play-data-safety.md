# Play data safety answers for 2.0.0 (Android)

Enter these in Play Console under App content, Data safety. The release lane uploads none of them.

**Privacy policy URL:** https://practicingprayerapp.com/privacy

**Result:** the app collects and shares no user data type.

## What was checked

Checked on 2027-01-01 against the code at commit `0a9f1f40`:

- The merged manifest of the release build (`./gradlew :app:processReleaseManifest`).
- The library list of the release build (`./gradlew :app:sdkReleaseDependencyData`).
- The code under `android/`, with the `android-skills:play-policy-insights` audit.
- The privacy policy at the URL above, which loaded and says "Last updated: December 2026".
- Google's definitions of "collected", "shared" and their exemptions: https://support.google.com/googleplay/android-developer/answer/10787469

The question wording comes from Google's sample CSV on that page. The account questions are newer than the sample, so their wording comes from public exports of the form. `unverified:` the wording and order your Play Console shows.

## Data collection and security

| Question | Answer | Reason |
|---|---|---|
| Does your app collect or share any of the required user data types? | **No** | The app has no `INTERNET` permission, so it sends nothing itself. A share link, a `.prayercard` file, a backup or the diagnostic log leaves only when the person starts it in the system share sheet or file picker. **Confirm on entry:** see "Share links". |
| Is all of the user data collected by your app encrypted in transit? | Not asked | The first answer is No. |
| Which of the following methods of account creation does your app support? Select all that apply. | **My app does not allow users to create an account** | The app has no sign-up, sign-in or account. The PIN only opens protected cards on the device. `unverified:` whether the form shows this question after a No. |
| Describe the method of account creation that your app supports | Not asked | "Other" is not chosen above. |
| Add a link that users can use to request that their account and associated data be deleted | Not asked | There is no account. |
| Can users log in to your app with accounts created outside of the app? | **No** | There is no log in. |
| How are these accounts created? | Not asked | The answer above is No. |
| Describe how these accounts are created | Not asked | The answer above is No. |
| Do you provide a way for users to request that their data is deleted? | Not asked | The first answer is No. If the form shows it, answer **No**: the developer holds no data, and the person deletes prayers in the app or uninstalls it. |
| Delete data URL | Not asked | The answer above is not Yes. |

## Data types

The form asks which types are collected or shared only after a Yes to the first question, so every row is not asked. The reason column says why none would apply.

| Data type | Answer | Reason |
|---|---|---|
| Location | Not asked | The app reads no location and has no location permission. |
| Personal info | Not asked | Prayers can hold names and religious beliefs. They stay in the app's database unless the person shares them. |
| Financial info | Not asked | The app takes no payment. |
| Health and fitness | Not asked | Prayers can mention health. They stay in the app's database unless the person shares them. |
| Messages | Not asked | The app reads no email or messages. Outside text reaches it only when the person opens a link or file, selects or shares text, or imports from the clipboard. |
| Photos and videos | Not asked | The app reads none. |
| Audio files | Not asked | The app records and reads none. |
| Files and docs | Not asked | The app reads only the file the person opens or picks. |
| Calendar | Not asked | The app reads no calendar. Reminders are the app's own alarms. |
| Contacts | Not asked | The app has no contacts permission. |
| App activity | Not asked | There is no analytics. |
| Web browsing | Not asked | The app has no web view and reads no history. |
| App info and performance | Not asked | Crash and "not responding" entries stay in the diagnostic log until the person sends it. |
| Device or other IDs | Not asked | The app reads no device or advertising ID. |

## Data usage and handling

These are asked for each chosen data type, and none is chosen.

| Question | Answer | Reason |
|---|---|---|
| Is this data collected, shared, or both? | Not asked | No data type is chosen. |
| Is this data processed ephemerally? | Not asked | No data type is chosen. |
| Is this data required for your app, or can users choose whether it's collected? | Not asked | No data type is chosen. |
| Why is this user data collected? Select all that apply. | Not asked | No data type is chosen. |
| Why is this user data shared? Select all that apply. | Not asked | No data type is chosen. |

## Security practices

| Question | Answer | Reason |
|---|---|---|
| Families policy commitment | Not asked | The form shows it only when the target age group includes children. `unverified:` the target audience set in Play Console. |
| Has your app successfully completed an independent security review, according to the Mobile Application Security Assessment (MASA) framework? | **No** | No review was done. |
| Do you want to show this badge on your store listing? (UPI) | **No** | The app takes no payment. |

## Permissions in the merged release manifest

| Permission | Use |
|---|---|
| `android.permission.POST_NOTIFICATIONS` | Show reminders |
| `android.permission.RECEIVE_BOOT_COMPLETED` | Set reminders again after a restart |
| `android.permission.SCHEDULE_EXACT_ALARM` | Post a reminder on time when the person already allows it |
| `android.permission.USE_BIOMETRIC` | Open protected cards |
| `com.multithreadedllc.prayercards.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Declared by an AndroidX library to keep the app's own receivers private |

The manifest holds no network permission. `INTERNET`, `ACCESS_NETWORK_STATE`, `WAKE_LOCK`, `VIBRATE` and `USE_FINGERPRINT` are absent. `android:allowBackup` is `false`.

## What can leave the device

### Share links

- The person starts it with Share on a prayer or a card, then picks an app in the system share sheet. A protected card cannot be shared.
- A link is `https://practicingprayerapp.com/share/...` with the text in its query string, compressed and not encrypted, at most 1,800 characters.
- The message also holds the text in readable form: a prayer's title and details, or a card's title and prayer count.
- The website receives the link, and so the text, when a browser or a messaging app opens or previews it. With the app installed, Android can open the link in the app instead.
- **Answer given: not collection by the app**, because the app sends nothing itself and the person starts the share. **Confirm this on entry**, because the website that can receive the link is the developer's own.
- `unverified:` what the website and its host log about the link.

### `.prayercard` files

- Made in place of a link when the text is too long for one.
- The person picks the receiving app in the system share sheet, and only that app gets read access to the file.

### Backups

- The person starts Back Up Now and chooses where the `.pcrd` file is saved with the system file picker. The app sends it nowhere else.
- The file holds the database. It is readable by anyone who can open it, including locked and hidden cards, unless the person chooses a passphrase. With a passphrase, the protected cards are encrypted and the other cards stay readable.

### Diagnostic log

- `diagnostics.log` stays in the app's private folder and is cut to its newest 100 entries.
- The native app writes crashes, native crashes and "not responding" events: app version, build, Android version, device model, exception class or signal, and stack frames. It writes no exception message and no prayer text.
- The update keeps the file 1.7.2 wrote. Its entries hold exception messages, which could quote what a person typed.
- It leaves only through Send Diagnostic Info on the About page, which opens the system share sheet with no recipient filled in.

### Without the person starting it

No user data leaves this way. These are the paths found:

- **Emoji font:** `androidx.emoji2`, which comes with Compose, is in the merged manifest. At app start it asks the device's font provider for an emoji font, which is Google Play services on most devices, and Google says that query is logged (https://developer.android.com/develop/ui/views/text-and-emoji/emoji2). The query carries no prayer or setting. `unverified:` what the provider sends to Google.
- **App Links check:** because of the share link filter, Android itself fetches `https://practicingprayerapp.com/.well-known/assetlinks.json` to verify the app (https://developer.android.com/training/app-links/verify-applinks).
- **Phone to phone transfer:** on Android 12 and later, some makers' phones copy app files to a new phone during setup even with `allowBackup` off (https://developer.android.com/about/versions/12/behavior-changes-12). The developer receives nothing.

The release library list holds no HTTP, analytics, advertising or crash reporting library.

The Privacy Policy and Website rows on the About page open a browser at a fixed address with no data added.

## Privacy policy check

| The policy says | The app as built | Result |
|---|---|---|
| Prayers are stored on your device | The database is in the app's private folder, and the app has no network permission | Matches |
| No accounts, ads or analytics | No such screen or library | Matches |
| The developer can't see your prayers | True of prayers kept in the app. Shared links are covered by the Sharing paragraph | Matches |
| A backup is a file you create and save where you choose, and it never passes through our servers | Saved with the system file picker | Matches |
| Anyone who can open a backup can read it, and locked or hidden cards can be protected with a passphrase that cannot be recovered | The same | Matches |
| Nothing is shared unless you share it | Every share starts with the person | Matches |
| A share is a link, or a file if too long, and anyone with the link can read its text | The same. The message also shows the text | Matches |
| A browser or messaging app that opens or previews the link sends it to our website, hosted by Cloudflare, used only to show the page | The app builds that link. `unverified:` the website's host and what it does with the link | Matches the app |
| A small log is kept on your device and sent only if you choose | The same | Matches |
| Deleting the app deletes the prayers stored in it, while saved backups and shared prayers stay | All app data is in the app's private folders, and cloud backup is off | Matches |

**No website change is needed.**
