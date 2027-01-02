# UX-22: Android Play Store Screenshots

The Play Store images of the native app under `android/`, captured on virtual devices with sample data.

---

## Capture

```bash
bash android/scripts/store-screenshots.sh
```

The command runs from any directory. It builds the debug app, captures every image of the six sets and prints each file with its pixel size. It exits non-zero on the first set or screen that fails.

| Needed | Notes |
|---|---|
| macOS | The script reads pixel sizes with `sips` |
| Android SDK and JDK | `ANDROID_HOME` and `JAVA_HOME`, or the paths `android/scripts/common.sh` falls back to |
| `pp_api36`, `pp_tablet_api36`, `pp_fold_api36` | `bash android/scripts/create-avds.sh` creates the tablet and the foldable |

The script uses a virtual device that is already running, and shuts down only one it started. On every exit it puts back the window size, density, night mode, rotation, demo mode and fold state it changed. It uninstalls the app from each device it uses, so the data of an earlier install is lost.

---

## Play Store Requirements

Read 2027-01-01 from [Add preview assets to showcase your app](https://support.google.com/googleplay/android-developer/answer/9866151).

All images: JPEG or 24-bit PNG with no alpha, up to 8 MB each, and up to 8 per device type. Publishing needs at least 2 screenshots across device types.

| Section | Count | Sides | Aspect ratio |
|---|---|---|---|
| Phone | 2 to 8 | 320 to 3,840 px | 9:16 portrait or 16:9 landscape |
| 7-inch tablet | 4 to 8 | 1,080 to 7,680 px | 16:9 landscape or 9:16 portrait |
| 10-inch tablet | 4 to 8 | 1,080 to 7,680 px | 16:9 landscape or 9:16 portrait |
| Foldable | 3 to 8 | 960 to 3,840 px | At least one 1:1 unfolded, one 4:3 landscape and one 10:16 portrait folded. Others may be 4:3, 3:4, 16:10, 10:16, 1:1, 16:9 or 9:16 |

For promotion on Play, an app needs at least 4 screenshots of 1,080 px or more (1920x1080 landscape or 1080x1920 portrait).

---

## Sets

| Set | Virtual device | Size | Density | Play Console section |
|---|---|---|---|---|
| `phone` | `pp_api36` | 1080x1920 | 420 | Phone |
| `tablet-7` | `pp_tablet_api36` | 1920x1080 | 288 | 7-inch tablet |
| `tablet-10` | `pp_tablet_api36` | 2560x1440 | 320 | 10-inch tablet |
| `foldable-1x1` | `pp_fold_api36`, unfolded | 2106x2106 | 390 | Foldable |
| `foldable-4x3` | `pp_fold_api36`, unfolded | 2688x2016 | 480 | Foldable |
| `foldable-outer` | `pp_fold_api36`, folded | 1260x2016 | 480 | Foldable |

Size and density are set for the length of the capture. In `phone` and `foldable-outer` the Prayer Time image is landscape (1920x1080 and 2016x1260), because the app turns a phone-sized window.

Each status bar shows 9:00, a full battery, full signal and no notification icon.

---

## Screen List

`phone` and `foldable-outer` show one screen at a time:

| File | Screen | Light | Dark |
|---|---|---|---|
| `01-home.jpg` | Home | Yes | |
| `02-collection.jpg` | The "Personal" collection | Yes | Yes |
| `03-card.jpg` | The "Family & Health" card | Yes | |
| `04-prayers.jpg` | Prayers | Yes | |
| `05-prayer.jpg` | "Wisdom for the job transition" | Yes | |
| `06-prayer-time.jpg` | Prayer Time over All Prayers | Yes | Yes |
| `07-tags.jpg` | Tags | Yes | |
| `08-quick-add.jpg` | Quick Add | Yes | |

`tablet-7`, `tablet-10`, `foldable-1x1` and `foldable-4x3` show two panes where a screen has a list and a detail:

| File | Screen | Light | Dark |
|---|---|---|---|
| `01-home.jpg` | Home | Yes | |
| `02-collection.jpg` | Collections beside "Personal" | Yes | |
| `03-card.jpg` | "Personal" beside "Family & Health" | Yes | Yes |
| `05-prayer.jpg` | Prayers beside "Wisdom for the job transition" | Yes | |
| `06-prayer-time.jpg` | Prayer Time over All Prayers | Yes | Yes |
| `07-tags.jpg` | Tags beside the prayers of "Family" | Yes | |
| `08-quick-add.jpg` | Quick Add | Yes | |

---

## Seed Data

`android/app/src/androidTest/kotlin/com/multithreadedllc/prayercards/StoreScreenshots.kt` seeds this data through the app's own stores. The app's data is cleared before each light and each dark run. Dates are counted back in days from the run.

### Collections

| Name | Created |
|---|---|
| Personal | 90 |
| Ministry | 90 |

### Prayer Cards

| Title | Collection | Favorite | Created |
|---|---|---|---|
| Family & Health | Personal | Yes | 90 |
| Career & Purpose | Ministry | No | 14 |
| Gratitude | Personal | No | 30 |
| Quick Add | Made by the app | No | 7 |

No card is protected.

### Prayers

A prayer is created on the date of its card.

| Card | Title | Details | Answered |
|---|---|---|---|
| Family & Health | Mom's recovery from knee surgery | She had surgery last Tuesday. Praying for a smooth recovery and that physical therapy goes well. The doctor says 6-8 weeks for full mobility. | No |
| Family & Health | Peace for Sarah during finals | She's been so stressed with exams coming up. Praying she finds rest and clarity, and remembers how capable she is. | No |
| Family & Health | Strength for Dad during treatment | Grateful the prognosis is good. Praying for endurance through the remaining rounds and for the whole family's peace. | 10 |
| Career & Purpose | Wisdom for the job transition | The new role starts in April. Praying for confidence in the learning curve and discernment about which opportunities to pursue. | No |
| Career & Purpose | Direction for the ministry opportunity | The youth group asked me to lead a small group this fall. Praying about whether this is the right season to say yes. | No |
| Gratitude | Thankful for our new church community | We've felt so welcomed since joining. Grateful for the connections and friendships forming. Praying we can give back and serve. | No |
| Quick Add | Safe travels for the mission trip team | None | No |

### Tags

The app makes "Recently Notified" itself.

| Name | Color |
|---|---|
| Family | #B84040 |
| Health | #1E7870 |
| Work | #2E5A9A |
| Guidance | #663C8C |
| Gratitude | #B35A20 |

### Tag Assignments

| Prayer | Tags |
|---|---|
| Mom's recovery from knee surgery | Family, Health |
| Peace for Sarah during finals | Family |
| Strength for Dad during treatment | Health, Family |
| Wisdom for the job transition | Work, Guidance |
| Direction for the ministry opportunity | Guidance |
| Thankful for our new church community | Gratitude |

### Interactions

| Prayer | Last prayed |
|---|---|
| Mom's recovery from knee surgery | 7 |
| Peace for Sarah during finals | 7 |
| Safe travels for the mission trip team | 7 |
| Wisdom for the job transition | 0 |
| Direction for the ministry opportunity | 0 |
| Thankful for our new church community | 14 |

### Settings

The Welcome tour and its tips are off, and the Collections tip and the question about a shared prayer are marked as seen. No reminder is seeded, so no notification or permission prompt appears.

---

## Upload

Images are in `screenshots/android/<set>/light/` and `screenshots/android/<set>/dark/` at the repository root, which git ignores. A set that holds more images than its section takes is uploaded light first, in number order, then dark.

| Play Console section | Images to upload, in order |
|---|---|
| Phone | `phone/light` 01 to 08 |
| 7-inch tablet | `tablet-7/light` 01, 02, 03, 05, 06, 07, 08, then `tablet-7/dark` 03 |
| 10-inch tablet | `tablet-10/light` 01, 02, 03, 05, 06, 07, 08, then `tablet-10/dark` 03 |
| Foldable | `foldable-1x1/light` 01, 02, 03, then `foldable-4x3/light` 01, 02, 03, then `foldable-outer/light` 01, 02 |

---

## Failures

| What the script prints | Where to look |
|---|---|
| A virtual device does not exist | `android/scripts/create-avds.sh`, or the Device Manager of Android Studio for `pp_api36` |
| A screen was not captured | `android/build/store-screenshots/<set>-<light or dark>.log` |
| A virtual device did not boot | `android/build/store-screenshots/<virtual device>.log` |
