Status: approved 2026-12-27
Brief: docs/plans/2.0.0-android-native-brief.md

Screens for the native Android app at 2.0.0. Each file in `screens/` is one screen at one size: a phone (412 by 915 dp), an unfolded foldable (840 by 900 dp) or a tablet in landscape (1280 by 800 dp). Sizes are in dp. The system's status bar and gesture area are left blank.

Where this spec is silent, the iOS screen named under "Pattern to mirror" decides the content and order, and Material 3 decides the control.

## Flows

- Open a card: `phone-collections-light`, `phone-collection-light`, `phone-card-light`
- Change several cards: `phone-collection-light`, `phone-collection-select-light`
- Open a card on a wide window: `tablet-collections-collection-light`, `tablet-collection-card-light`
- Fold and unfold Cards: `phone-collection-light`, `foldable-collection-card-light`
- Find a prayer: `phone-prayers-light`, `phone-prayer-light`
- Add a prayer: `phone-card-light`, `phone-new-prayer-light`
- Add prayers quickly: `phone-home-light`, `phone-quick-add-light`
- Open a tag from a prayer: `phone-prayer-light`, `phone-tag-light`
- Manage tags: `phone-tags-light`, `phone-tag-light`
- Start Prayer Time: `phone-home-light`, `phone-scope-sheet-light`, `phone-choose-cards-light`, `phone-prayer-time-light`
- Pray through the cards: `phone-prayer-time-light`, `phone-prayer-time-answered-auto-light`, `phone-prayer-time-continued-light`, `phone-prayer-time-finished-light`
- Fold Prayer Time: `foldable-prayer-time-light`, `foldable-prayer-time-book-light`, `foldable-prayer-time-tabletop-light`
- Protect a backup: `phone-settings-light`, `phone-protect-backup-light`
- Fold and unfold Settings: `phone-settings-light`, `foldable-settings-app-settings-light`
- First run: `phone-welcome-light` to `phone-home-light`

## Per-screen layout

### phone-home-light

Home.

412 by 915 dp. Medium top app bar “Home”. Full-width Prayer Time button with the praying hands, “Last prayed yesterday” centered under it, then the Today card as a stack of three sheets: “Today”, the date, the red rule, and four rows with their counts at the end. Extended floating button “Quick Add” at the bottom end. Navigation bar.

### phone-collections-light

Collections.

412 by 915 dp. Medium top app bar “Collections” with Filter and the lock (Show or Hide Confidential). Search bar “Search Cards”. Plain rows: icon, name, count of cards at the end. A divider, then Archived Cards. Floating “+” that opens a menu: New Card, New Collection.

### phone-collection-light

A collection.

412 by 915 dp. Small top app bar: back, “Church”, Pray, More. The collection’s cards as index cards 14 dp apart: name, star when favorite, count of active prayers, up to two prayers, then “… and N more prayers”. A protected card shows a lock, “Protected” and “Unlock to see prayers”. An empty card shows “No prayers yet”. Floating “+” for New Card.

### phone-card-light

A card.

412 by 915 dp. Small top app bar: back, New Prayer, Edit Card, Share, More. The bar shows the card’s name once the card’s own name has scrolled under it. One index card: name with star, collection, “Last prayed December 3”, the red rule, one row per active prayer, then “2 Answered” with an arrow that expands the group. Pray pinned at the bottom over a 28 dp fade.

### phone-prayers-light

Prayers.

412 by 915 dp. Medium top app bar “Prayers” with Prayer Time, Filter by tags and the lock. Search bar “Search Prayers”. Three connected buttons: Active, Answered, All. Rows: prayer title, card name under it. Floating “+” for New Prayer.

### phone-prayer-light

A prayer.

412 by 915 dp. Small top app bar: back, Share, Edit Prayer. Title and details. Rows with a label and a value: Card (a link), Started, Reminder, Prayed. “Tags” and the prayer’s tags as chips, each 48 dp high. Mark Answered as a tonal button, Delete Prayer as a text button in the error color.

### phone-tags-light

Tags.

412 by 915 dp. Medium top app bar “Tags”. Plain rows: color dot with a ring, name, count of active prayers at the end. “Recently Notified” has “System” under its name. Floating “+” for New Tag.

### phone-tag-light

A tag’s prayers.

412 by 915 dp. Small top app bar: back, the tag’s dot and name, Edit Tag, More. Search bar, the three connected buttons, then the tag’s prayers with their card names.

### phone-welcome-light

Welcome.

412 by 915 dp. Full screen, no bars. App icon, “Welcome to Practicing Prayer”, two rows with an icon each. Get Started (filled) and Skip Tour (text) pinned at the bottom.

### phone-prayer-time-light

Prayer Time.

412 by 915 dp. Prayer Time background. Top row: Close, “Card 2 of 6” centered, the auto advance button. The card fills the space down to the buttons, with the edges of the remaining cards under it: name, the red rule, then each prayer with its circle, title and details, blue rules between. Previous (tonal) and Next (filled) at the bottom, each half the width.

### phone-prayer-time-answered-auto-light

Answered, Auto Advance on.

412 by 915 dp. As `prayer-time` with the first prayer’s circle filled and checked, the auto advance button in the accent color, and Pause between Previous and Next.

### phone-prayer-time-continued-light

Long card, continued.

412 by 915 dp. A card whose prayers need two faces: “Small Group” with “1 of 2” at the end of the name’s line, and three prayers.

### phone-prayer-time-finished-light

Finished.

412 by 915 dp. Close at the top start. Centered: the praying hands, “You’ve prayed through all your cards”, Done.

### phone-choose-cards-light

Choose Cards.

412 by 915 dp. Full-screen dialog: Close, “Choose Cards”, Start. Search bar “Search Cards”. Cards grouped under their collection’s name, each row with the card’s name, its count of active prayers and a checkbox at the end.

### phone-quick-add-light

Quick Add.

412 by 915 dp. Full-screen dialog: Close, “Quick Add”, Save. “Add To” with two connected buttons, New Card and Existing Card. A Card field that opens a menu. “Prayer 1” with Title and Details. Add Prayer (tonal) adds “Prayer 2”.

### phone-home-dark

Home.

412 by 915 dp. As `phone-home-light` with the dark colors.

### phone-collections-dark

Collections.

412 by 915 dp. As `phone-collections-light` with the dark colors.

### phone-collection-dark

A collection.

412 by 915 dp. As `phone-collection-light` with the dark colors.

### phone-card-dark

A card.

412 by 915 dp. As `phone-card-light` with the dark colors.

### phone-prayers-dark

Prayers.

412 by 915 dp. As `phone-prayers-light` with the dark colors.

### phone-prayer-dark

A prayer.

412 by 915 dp. As `phone-prayer-light` with the dark colors.

### phone-tags-dark

Tags.

412 by 915 dp. As `phone-tags-light` with the dark colors.

### phone-tag-dark

A tag’s prayers.

412 by 915 dp. As `phone-tag-light` with the dark colors.

### phone-welcome-dark

Welcome.

412 by 915 dp. As `phone-welcome-light` with the dark colors.

### phone-prayer-time-dark

Prayer Time.

412 by 915 dp. As `phone-prayer-time-light` with the dark colors.

### phone-prayer-time-answered-auto-dark

Answered, Auto Advance on.

412 by 915 dp. As `phone-prayer-time-answered-auto-light` with the dark colors.

### phone-prayer-time-continued-dark

Long card, continued.

412 by 915 dp. As `phone-prayer-time-continued-light` with the dark colors.

### phone-prayer-time-finished-dark

Finished.

412 by 915 dp. As `phone-prayer-time-finished-light` with the dark colors.

### phone-choose-cards-dark

Choose Cards.

412 by 915 dp. As `phone-choose-cards-light` with the dark colors.

### phone-quick-add-dark

Quick Add.

412 by 915 dp. As `phone-quick-add-light` with the dark colors.

### phone-home-largest-text

Home.

412 by 915 dp. As `phone-home-light` at 200% text. Counts stay at the end of their rows. The floating button drops its label. The navigation bar’s labels are 16 dp.

### phone-collections-largest-text

Collections.

412 by 915 dp. As `phone-collections-light` at 200% text. Each count moves under its name with its unit, as “5 cards”. The navigation bar’s labels are 16 dp.

### phone-collection-largest-text

A collection.

412 by 915 dp. As `phone-collection-light` at 200% text. Text inside a card is 10 dp from its edge. Names and prayers wrap. The navigation bar’s labels are 16 dp.

### phone-card-largest-text

A card.

412 by 915 dp. As `phone-card-light` at 200% text. Text inside the card is 10 dp from its edge. The navigation bar’s labels are 16 dp.

### phone-prayers-largest-text

Prayers.

412 by 915 dp. As `phone-prayers-light` at 200% text. The three connected buttons become one menu button showing the current choice. The navigation bar’s labels are 16 dp.

### phone-prayer-largest-text

A prayer.

412 by 915 dp. As `phone-prayer-light` at 200% text. Each row puts its label above its value. The navigation bar’s labels are 16 dp.

### phone-tags-largest-text

Tags.

412 by 915 dp. As `phone-tags-light` at 200% text. Each count moves under its name, as “4 prayers”. The navigation bar’s labels are 16 dp.

### phone-tag-largest-text

A tag’s prayers.

412 by 915 dp. As `phone-tag-light` at 200% text. The three connected buttons become one menu button. The navigation bar’s labels are 16 dp.

### phone-welcome-largest-text

Welcome.

412 by 915 dp. As `phone-welcome-light` at 200% text. The icon is smaller and the text scrolls above the pinned buttons. The navigation bar’s labels are 16 dp.

### phone-prayer-time-largest-text

Prayer Time.

412 by 915 dp. As `phone-prayer-time-light` at 200% text. A face holds one prayer, and “1 of 3” sits under the card’s name. The navigation bar’s labels are 16 dp.

### phone-prayer-time-answered-auto-largest-text

Answered, Auto Advance on.

412 by 915 dp. As `phone-prayer-time-answered-auto-light` at 200% text. Pause takes its own full-width row above Previous and Next. The navigation bar’s labels are 16 dp.

### phone-prayer-time-continued-largest-text

Long card, continued.

412 by 915 dp. As `phone-prayer-time-continued-light` at 200% text. A face holds one prayer, so the card has five faces. The navigation bar’s labels are 16 dp.

### phone-prayer-time-finished-largest-text

Finished.

412 by 915 dp. As `phone-prayer-time-finished-light` at 200% text. The sentence wraps to more lines. The navigation bar’s labels are 16 dp.

### phone-choose-cards-largest-text

Choose Cards.

412 by 915 dp. As `phone-choose-cards-light` at 200% text. Each count moves under its name, as “3 prayers”. The navigation bar’s labels are 16 dp.

### phone-quick-add-largest-text

Quick Add.

412 by 915 dp. As `phone-quick-add-light` at 200% text. The two connected buttons become one menu button, and each field’s label sits above it. The navigation bar’s labels are 16 dp.

### phone-settings-light

Settings.

412 by 915 dp. Medium top app bar “Settings”. Five rows with an icon each: App Settings, Collections, Backup & Restore, Help, About.

### phone-scope-sheet-light

Prayer Time, what to pray.

412 by 915 dp. Home under a scrim. A modal bottom sheet with a drag handle, “Prayer Time”, and four rows: All Prayers, Choose Cards…, By Tags…, By Collection….

### phone-collection-select-light

A collection, selecting cards.

412 by 915 dp. A collection while cards are being selected. The top bar turns into a contextual bar: Close, “2 Selected”, Move To, Archive, Delete. Selected cards have a 3 dp accent outline.

### phone-new-prayer-light

New Prayer.

412 by 915 dp. Full-screen dialog: Close, “New Prayer”, Save. Card, Title, Details, Remind Me with a switch, Repeat, Day and Time side by side, Tags, then Save and Add Another.

### phone-protect-backup-light

Protect Backup.

412 by 915 dp. Full-screen dialog: Close, “Protect Backup”, Save. One Passphrase field with a show or hide button, and the supporting text under it.

### foldable-home-light

Home.

840 by 900 dp. Navigation rail. Home’s content in a column at most 600 dp wide, centered.

### foldable-collection-card-light

A collection beside its card.

840 by 900 dp. Navigation rail. The collection’s cards on the left, the opened card on the right. On a foldable the two panes meet at the fold.

### foldable-prayers-prayer-light

Prayers beside a prayer.

840 by 900 dp. Navigation rail. The Prayers list on the left with the open prayer highlighted, the prayer’s page on the right.

### foldable-tags-tag-light

Tags beside a tag’s prayers.

840 by 900 dp. Navigation rail. Tags on the left with the open tag highlighted, its prayers on the right.

### foldable-prayer-time-light

Prayer Time, flat.

840 by 900 dp. Prayer Time flat. The card fills the width less 24 dp on each side and the height between the top row and the buttons. Previous and Next stay centered, 688 dp wide together.

### foldable-prayer-time-book-light

Prayer Time, half-folded like a book.

840 by 900 dp. Half-folded with the fold upright. The current card and its buttons on the left half. The next card on the right half, dimmed, under the word “Next”, and not interactive.

### foldable-prayer-time-tabletop-light

Prayer Time, half-folded on a table.

840 by 900 dp. Half-folded with the fold level. The top row and the card on the upper half. Previous and Next, 96 dp high, on the lower half over a paler panel.

### foldable-settings-app-settings-light

Settings beside App Settings.

840 by 900 dp. Navigation rail. The Settings list on the left of the fold with App Settings marked as chosen, and the App Settings page on the right: Allow Notifications (a switch), Default Reminder Time, and “It’s Been a While After 30 Days” with minus and plus, each group under its heading with its note below. No “Prayer Time” group, because the unfolded display is 600 dp or more at its smallest.

### foldable-collection-card-dark

A collection beside its card.

840 by 900 dp. As `foldable-collection-card-light` with the dark colors.

### foldable-prayer-time-book-dark

Prayer Time, half-folded like a book.

840 by 900 dp. As `foldable-prayer-time-book-light` with the dark colors.

### foldable-prayer-time-tabletop-dark

Prayer Time, half-folded on a table.

840 by 900 dp. As `foldable-prayer-time-tabletop-light` with the dark colors.

### tablet-home-light

Home.

1280 by 800 dp. Navigation rail. Home’s content in a column at most 600 dp wide, centered.

### tablet-collections-collection-light

Collections beside a collection.

1280 by 800 dp. Navigation rail. Collections on the left with the open one highlighted, its cards on the right in a column at most 600 dp wide.

### tablet-collection-card-light

A collection beside its card.

1280 by 800 dp. Navigation rail. The collection’s cards on the left, the opened card on the right. On a foldable the two panes meet at the fold.

### tablet-prayers-prayer-light

Prayers beside a prayer.

1280 by 800 dp. Navigation rail. The Prayers list on the left with the open prayer highlighted, the prayer’s page on the right.

### tablet-tags-tag-light

Tags beside a tag’s prayers.

1280 by 800 dp. Navigation rail. Tags on the left with the open tag highlighted, its prayers on the right.

### tablet-prayer-time-light

Prayer Time.

1280 by 800 dp. Prayer Time flat. The card fills the width less 24 dp on each side and the height between the top row and the buttons. Previous and Next stay centered, 928 dp wide together.

### tablet-quick-add-light

Quick Add as a dialog.

1280 by 800 dp. Quick Add as a centered dialog 560 dp wide over a scrim, with the same content as `phone-quick-add-light`.

### tablet-collection-card-dark

A collection beside its card.

1280 by 800 dp. As `tablet-collection-card-light` with the dark colors.

### tablet-prayer-time-dark

Prayer Time.

1280 by 800 dp. As `tablet-prayer-time-light` with the dark colors.

## Required states

Every list screen has these states. The iOS screen supplies the words.

- **Loading:** the bars and an indeterminate progress indicator in the content area. No skeleton rows.
- **Empty:** the iOS empty text, centered, with the screen's add button still showing. Prayers with no active prayer says "No Active Prayers" with an Add Prayer button (tonal) under it.
- **Empty search or filter:** the iOS "no results" text. In two panes it shows in the pane that holds the list it describes, never in a pane that is hidden.
- **Error:** the iOS message with Retry.
- **Locked:** protected cards read "Protected" with a lock, and the lock icon in the top bar is open or closed to match. In the card picker of Quick Add, Confirm Import and the prayer editor, a Locked card's row is enabled, reads "Protected" with a lock, and asks to unlock when tapped. Unlocked, the picker lists protected cards by name.

Others:

- **Pressed and focused:** the Material state layers. A keyboard focus ring shows on every control.
- **Disabled:** Start in Choose Cards until a card is checked. Save in an editor whenever the iOS editor's checkmark is disabled. Previous on the first face of Prayer Time.
- **Selected in a two-pane list:** the open row or card has the indicator fill and, when the system's contrast setting is raised, an outline as well.
- **Snackbar:** shows each result iOS announces, such as "Archived 2 cards" and "Moved 2 cards to Family". It sits above the navigation bar and moves the floating button up. It has no Undo, because iOS has none.
- **Dialogs:** Delete confirmations name what is deleted and use the error color for the confirming button. Saving a One Time reminder that is not in the future shows "Reminder", "Pick a future date and time for this reminder.", OK, and the editor stays open.
- **Keyboard up:** the page color fills the window behind the keyboard and behind a dialog, and the field being typed in stays in view.

## Affordances

Shell:

- Navigation bar or rail item: opens that destination. Tapping the current one returns to its first screen and scrolls to the top.
- System back: closes the topmost sheet, dialog or menu, then goes up one screen, then goes to Home, then leaves the app.

Home:

- Prayer Time: opens the sheet in `phone-scope-sheet-light`. With nothing to pray, it shows the iOS message.
- A Today row: opens the list of what it counts.
- Quick Add: opens `phone-quick-add-light`. It shrinks to its icon while the list scrolls.

Collections:

- A row: opens the collection.
- Filter: the tag filter sheet. Lock: asks to unlock, then shows protected cards, and tapping again hides them.
- "+": a menu with New Card and New Collection.

A collection:

- A card: opens it. Long press: starts selection with that card selected. In selection, a tap toggles a card.
- Pray: Prayer Time with this collection's cards. More: Select Cards, Edit Collection, Delete Collection.
- Contextual bar: Close ends selection. Move To opens a bottom sheet of collections. Archive and Delete ask first when the iOS app does.

A card:

- A prayer row: opens the prayer. Swipe and long press as in Prayers.
- "2 Answered": expands and collapses the answered prayers.
- New Prayer, Edit Card, Share. More: Favorite or Unfavorite, Move To, Archive or Unarchive, Delete.
- Pray: Prayer Time with this card.

Prayers and a tag's prayers:

- A row: opens the prayer. Swipe toward the end: Mark Answered or Mark Active. Swipe toward the start: Delete, which asks first. Long press: Pray, Share, Mark Answered or Mark Active, Edit, Delete. TalkBack offers each as an action.
- The connected buttons: Active, Answered, All.
- Search: filters as the person types. The keyboard's search key closes the keyboard.

A prayer:

- Card: opens the card. A tag chip: opens that tag's prayers.
- Mark Answered: marks it, shows the answered date, and the button becomes Mark Active.
- Delete Prayer: asks first.

Tags:

- A row: opens the tag's prayers. Long press: Edit Tag, Delete Tag. The system tag has no menu.
- In the tag editor, a tap chooses a swatch. A long press on a custom swatch opens a menu with Delete Color, and a built-in swatch has none.

Prayer Time:

- A prayer's circle: marks it answered, and again undoes it.
- Next, or a swipe toward the start: the next face or card. Previous, or a swipe toward the end: the one before.
- The auto advance button: a menu with Auto Advance (a switch), 30 Seconds, 1 Minute, 2 Minutes.
- Pause and Resume: only while auto advance is on.
- Close, and system back: leave Prayer Time without asking.

Settings:

- A row: opens its page. In two panes the page shows beside the list and the row is marked as chosen.
- Send Diagnostic Info, on About when the log has entries: the share sheet with the log file.

Editors and dialogs:

- Close, and system back: leave. With unsaved changes they ask "Discard Changes" or "Keep Editing".
- Save: saves and closes. The keyboard's Next key moves through the fields.
- A field with an arrow opens a menu or a picker screen. Date opens the Material date picker, Time the Material time picker.

## Color roles

The app's palette from `.project/design-system.md`, mapped to Material 3 roles. Dynamic color is off.

| Role | Light | Dark | Used for |
|---|---|---|---|
| `background`, `surface` | `#EBE4D3` | `#12110B` | Page |
| `surfaceContainer` | `#E1D9C4` | `#1F1D15` | Navigation bar and rail |
| `surfaceContainerHigh` | `#F6F0DF` | `#27241A` | Search bar, bottom sheets, menus |
| `primary` | `#5A6E4B` | `#9DB58A` | Filled buttons, floating buttons, checked boxes |
| `onPrimary` | `#FFFFFF` | `#10160B` | Text and icons on those |
| `secondaryContainer` | `#CBD9BD` | `#3B4A2F` | Navigation indicator, tonal buttons, the selected row |
| `onSecondaryContainer` | `#25331B` | `#D6E8C6` | Text and icons on those |
| `onSurface` | `#1F1B12` | `#F1EBDA` | Text |
| `onSurfaceVariant` | `#5F5A4C` | `#C4BCA8` | Secondary text and icons |
| `outline` | `#857E6B` | `#948D79` | Field borders, unchecked circles |
| `outlineVariant` | `#CFC5AC` | `#5A5140` | Dividers, card borders |
| `error` | `#A2352D` | `#F0958C` | Delete |
| Accent as text | `#4A5D3D` | `#9DB58A` | Text buttons, links, section labels, counts on Today |

Outside Material's roles, with the names the code should use:

| Token | Light | Dark |
|---|---|---|
| `paper` | `#FFFDF5` | `#322C1F` |
| `cardsUnderneath` | `#F6F0DF` | `#3D3626` |
| `redRule` | `#CF5A52` | `#E58279` |
| `blueRule` | `#A9C4DC` | `#6F8BA3` |
| `favoriteStar` | `#9A6F00` | `#E3B94A` |
| `prayerTimeBackground` | `#E3E8DA` | `#1D2218` |

Every text pair above measures at least 4.5 to 1.

## Type and measures

- Roboto, the Material 3 type scale. Screen titles are Headline Medium in a medium top app bar and Title Large in a small one. Card names are 18 sp bold, 22 sp bold on an opened card and in Prayer Time. Rows and prayers are Body Large. Secondary lines are Body Medium.
- Index card: 8 dp corners, 1 dp border, no shadow, text 18 dp from the edge (10 dp at 200% text), 16 dp from the screen edge, 14 dp between cards, at most 600 dp wide on Home and in a collection.
- Stack: Home's Today card shows two sheets under it, inset 6 and 12 dp and each 6 dp lower. Prayer Time shows one per remaining face, three at most.
- Navigation bar 64 dp plus the gesture area. Navigation rail 80 dp wide. Floating button 56 dp, 16 dp from the edges.
- Buttons 56 dp high in Prayer Time and for a screen's main action. Rows at least 56 dp, 64 dp with two lines.
- Icons are Material Symbols, outlined, 24 dp, copied in as vector drawables. `folded_hands`, the praying hands, marks Prayer Time, Pray and the "I Prayed" checkbox, and nothing else.

## Pattern to mirror

| Android screen | iOS screen |
|---|---|
| `phone-home-*` | `ios/PrayerApp/Home/HomeView.swift` |
| `phone-collections-*` | `ios/PrayerApp/Cards/` (the Collections list) |
| `phone-collection-*`, `phone-collection-select-light` | `ios/PrayerApp/Cards/` (a collection, Select Cards) |
| `phone-card-*` | `ios/PrayerApp/Cards/` (a card) |
| `phone-prayers-*`, `phone-prayer-*`, `phone-new-prayer-light` | `ios/PrayerApp/Prayers/` |
| `phone-tags-*`, `phone-tag-*` | `ios/PrayerApp/Tags/` |
| `phone-welcome-*` | `ios/PrayerApp/Onboarding/` |
| `phone-prayer-time-*`, `phone-scope-sheet-light`, `phone-choose-cards-*` | `ios/PrayerApp/PrayerTime/` |
| `phone-quick-add-*` | `ios/PrayerApp/Home/` (Quick Add) |
| `phone-settings-light`, `foldable-settings-app-settings-light` | `ios/PrayerApp/Settings/` |
| `phone-protect-backup-light` | `ios/PrayerApp/Backup/` |
| `foldable-*` | The iPhone Duo screens in `docs/designs/` |
| `tablet-*` | The iPad screens in `docs/designs/` |

Screens with no file here (the lists Home opens, the card and collection editors, the tag editor, picker and filter, the color dialog, App Settings on a phone, Help, About, Backup & Restore, Confirm Import, Set PIN and Enter PIN, By Tags and By Collection) are built from the same parts: a small top app bar or a full-screen dialog, plain rows, the fields in `phone-new-prayer-light`, and the iOS screen's content and order.

## Gap resolutions

Choices made where the iOS design has no Android answer.

1. **Main actions are floating buttons**, one per screen: Quick Add on Home, add on Collections, New Card in a collection, New Prayer on Prayers, New Tag on Tags. A card's page has Pray pinned at the bottom instead, so New Prayer is in its top bar.
2. **No disclosure arrows** on rows. The arrow on "2 Answered" stays because it expands in place.
3. **Editors** are full-screen dialogs with Close and a "Save" text button on compact width, and centered dialogs 560 dp wide on wider windows. iOS uses an X and a checkmark.
4. **Choice lists** (what to pray, Move To, filters) are modal bottom sheets.
5. **Selection** starts from a long press as well as from the menu, and the top bar becomes a contextual bar.
6. **Swipe actions** are kept on prayer rows, with the same actions in the long-press menu and as TalkBack actions. Tag rows use the long-press menu alone, as 1.7.2 does.
7. **At 200% text** the three connected buttons become one menu button, counts move under names with their unit, and the navigation bar's labels stop at 16 dp.
8. **Width decides layout:** under 600 dp a bar and one pane, from 600 dp a rail, from 840 dp two panes. A foldable opened flat is usually 600 to 840 dp wide, and shows two panes because its fold separates them.
9. **Two panes:** Collections with a collection, a collection with a card, Prayers with a prayer, Tags with a tag's prayers. Home stays one pane with the content at most 600 dp wide. Settings is one pane with the same limit, tablets included, except where a fold separates the window: there the list is on one side of the fold and the chosen page on the other, with App Settings chosen on opening, and half-folded on a table the list is above the fold and the page below.
10. **Prayer Time half-folded like a book** shows the next card dimmed on the other half. **Half-folded on a table** puts the card above the fold and large Previous and Next below it. Both follow the iPhone Duo design.
11. **Prayer Time flat on a wide window** has no largest card: the card takes the width less its margins. On a flat foldable the card crosses the fold, which is the one exception, as on the Duo. Half-folded, the card fills its own half.
12. **The card in Prayer Time fills the space** between the top row and the buttons on every device, with no fixed shape.
13. **The navigation bar is hidden** in Prayer Time, Welcome and full-screen dialogs.
14. **Auto advance has no countdown** on screen, as on iOS.
15. **The praying hands** is Material's `folded_hands` symbol. The drawing in the screen files is a stand-in.

## Copy

Words that differ from iOS because of the platform. Everything else is the iOS string.

| iOS | Android |
|---|---|
| The checkmark in a sheet | Save |
| The X in a sheet | Close (content description) |
| Back | Navigate up (content description) |
| "%lld Selected" | "2 Selected" in the contextual bar |
| Face ID or your passcode | your fingerprint, face or screen lock |
| On iPhone, Prayer Time can rotate | On a phone, Prayer Time can rotate |

Content descriptions for icon buttons: Filter, Show confidential cards, Hide confidential cards, Pray, More options, New Card, New Prayer, New Tag, Quick Add, Edit Card, Edit Prayer, Edit Tag, Share, Close Prayer Time, Auto advance, Mark answered, Mark active, Show passphrase, Hide passphrase.
