Status: approved 2026-12-26
Brief: docs/designs/home-cards-and-welcome-on-iphone-ipad-and-iphone-duo/brief.md

## Flows

- Open a card: `cards-collections-iphone`, `cards-collection-iphone`, `cards-card-iphone`
- Edit or delete a collection: `cards-collection-iphone`, `cards-collection-iphone-more-menu`
- Change several cards: `cards-collection-iphone-more-menu`, `cards-collection-iphone-select`
- Open a card on an open Duo: `cards-duo-open-wide`, `cards-duo-open-wide-card`
- Fold and unfold Cards: `cards-collection-duo-closed`, `cards-duo-open-wide`, and `cards-duo-open-tall`, `cards-duo-half-folded-tall`
- Fold Home: `home-duo-closed`, `home-duo-open-wide`, `home-duo-half-folded-wide`, and `home-duo-open-tall`, `home-duo-half-folded-tall`
- Tag a prayer: `tags-new-prayer-iphone`, `tags-picker-iphone`, `tags-on-prayer-iphone`
- Open a tag from a prayer: `tags-on-prayer-iphone`, `tags-tag-iphone`
- Manage tags: `tags-list-iphone`, `tags-tag-iphone`, `tags-edit-iphone`, `tags-delete-iphone`
- First run: `welcome-iphone` to `home-iphone`

## Per-screen layout

### home-iphone

Home on iPhone.

440 by 956 pt. Large title, Prayer Time button, “Last prayed yesterday”, then the Today card as a stack: date, then It’s Been a While 5, Unanswered 21, Active Cards 6, Answered on This Day 2. Tab bar at the bottom.

### home-iphone-dark

Home on iPhone, dark.

440 by 956 pt. As `home-iphone` with the dark colors.

### home-iphone-accessibility-text

Home at the largest text size.

440 by 956 pt. Counts sit under their titles with their unit. The button has no symbol. The date is under “Today”. Content fades into the page color above the bar.

### home-iphone-accessibility-text-dark

Home at the largest text size, dark.

440 by 956 pt. As `home-iphone-accessibility-text` with the dark colors.

### home-iphone-accessibility-text-scrolled

Home at the largest text size, scrolled to the end.

440 by 956 pt. Title in the top bar. All four lines with “5 prayers”, “21 prayers”, “6 cards”, “2 prayers”.

### home-ipad-portrait

Home on iPad in portrait.

1032 by 1376 pt. Two 472 pt columns, 24 pt apart. Leading: button and Today card as a stack: date, then It’s Been a While 5, Unanswered 21, Active Cards 6, Answered on This Day 2. Trailing: It’s Been a While with its five prayers, then Answered on This Day.

### home-ipad-landscape

Home on iPad in landscape.

1376 by 1032 pt. As portrait, with two 600 pt columns, 32 pt apart, centered.

### home-duo-closed

Home on a closed Duo.

466 by 678 pt. One 374 pt column. The system rail on the trailing edge holds the toolbar symbols and the five tab symbols.

### home-duo-open-wide

Home on an open Duo held wide.

951 by 669 pt. Two columns that meet at x 475 with a 40 pt gutter. The trailing cards show three prayers, then “… and 2 more prayers”. The system rail on the trailing edge holds the toolbar symbols and the five tab symbols.

### home-duo-open-tall

Home on an open Duo held tall.

669 by 951 pt. 600 pt cards, centered. Button and Today card end above y 455. The second group starts at y 495. Tab bar at the bottom.

### home-duo-half-folded-wide

Home half folded, fold down the middle.

951 by 669 pt. Positions are those of `home-duo-open-wide`. No card crosses x 475.

### home-duo-half-folded-tall

Home half folded, fold across the middle.

669 by 951 pt. Positions are those of `home-duo-open-tall`. Each half scrolls on its own side of y 475.

### cards-collections-iphone

The collections.

440 by 956 pt. Large title, search, then plain rows with counts. Archived Cards in its own group.

### cards-collection-iphone

The cards in a collection.

440 by 956 pt. Cards in Church: Sarah Mitchell with a star, 3, two prayers and “… and 1 more prayer”. Pastor David, 1. Small Group, 15, and “… and 13 more prayers”. Then a locked card and an empty one. 14 pt between cards.

### cards-collection-iphone-dark

The cards in a collection, dark.

440 by 956 pt. As `cards-collection-iphone` with the dark colors.

### cards-collection-iphone-more-menu

The More menu of a collection.

440 by 956 pt. Select Cards, Edit Collection, Delete Collection… over `cards-collection-iphone`.

### cards-collection-iphone-select

Selecting several cards.

440 by 956 pt. Title “1 Selected”. A circle leads each card, no arrows. Done is a checkmark. Bottom bar: Move To…, Archive, Delete.

### cards-collection-iphone-accessibility-text

A collection at the largest text size.

440 by 956 pt. The name wraps, “3 prayers” is on its own line, prayers wrap. Content fades into the page color above the bar.

### cards-collection-iphone-accessibility-text-dark

A collection at the largest text size, dark.

440 by 956 pt. As the light one with the dark colors.

### cards-card-iphone

An opened card.

440 by 956 pt. Opened card: Sarah Mitchell with a star, Church, “Last prayed December 3”, three prayers, then “2 Answered”. Pray pinned at the bottom, above the tab bar.

### cards-card-iphone-dark

An opened card, dark.

440 by 956 pt. As `cards-card-iphone` with the dark colors.

### cards-card-iphone-accessibility-text

An opened card at the largest text size.

440 by 956 pt. Church is under the name, then “Prayed Dec 3”. Pray stops growing at accessibility1. Content fades into the page color above the bar.

### cards-card-iphone-accessibility-text-dark

An opened card at the largest text size, dark.

440 by 956 pt. As the light one with the dark colors.

### cards-card-iphone-15-prayers

A card with 15 prayers.

440 by 956 pt. One long card that scrolls behind Pray. Content fades into the page color above the bar.

### cards-card-iphone-15-prayers-scrolled

A card with 15 prayers, scrolled to the end, dark.

440 by 956 pt. The card’s name is in the top bar. “4 Answered” is the last line and clears Pray.

### cards-card-iphone-15-prayers-accessibility-text-dark

A card with 15 prayers at the largest text size, scrolled, dark.

440 by 956 pt. No name in the top bar, because it does not fit. Content fades into the page color above the bar.

### cards-collection-duo-closed

A collection on a closed Duo.

466 by 678 pt. 374 pt cards. Back at the top left. The system rail on the trailing edge holds the toolbar symbols and the five tab symbols.

### cards-card-duo-closed

An opened card on a closed Duo.

466 by 678 pt. Opened card: Sarah Mitchell with a star, Church, “Last prayed December 3”, three prayers, then “2 Answered”. Pray pinned at the bottom of the content, left of the rail. The system rail on the trailing edge holds the toolbar symbols and the five tab symbols.

### cards-ipad-portrait

Cards on iPad in portrait, on opening.

1032 by 1376 pt. Three columns: collections 300 pt with Church selected, its cards 370 pt, and “Select a Prayer Card”.

### cards-ipad-landscape

Cards on iPad in landscape with a card open.

1376 by 1032 pt. Three columns: collections 320 pt, cards 420 pt, and the opened card, 600 pt wide.

### cards-duo-open-wide

Cards on an open Duo held wide.

951 by 669 pt. Collections and cards meet at x 475 with a 40 pt gutter. The system rail on the trailing edge holds the toolbar symbols and the five tab symbols.

### cards-duo-open-wide-card

A card open on an open Duo held wide.

951 by 669 pt. The opened card replaces the cards on the trailing side, with Back above it. The collections stay.

### cards-duo-open-tall

Cards on an open Duo held tall.

669 by 951 pt. Collections 280 pt and cards 390 pt. Tab bar at the bottom.

### cards-duo-half-folded-tall

Cards half folded, fold across the middle.

669 by 951 pt. The collection’s cards scroll above y 455. The opened card and Pray sit below y 495.

### prayers-duo-open-wide

Prayers on an open Duo held wide.

951 by 669 pt. The list and the prayer meet at x 475 with a 40 pt gutter. New Prayer is visible. The system rail on the trailing edge holds the toolbar symbols and the five tab symbols.

### tags-list-iphone

The Tags tab.

440 by 956 pt. Plain rows: dot, name, number of active prayers, arrow.

### tags-list-iphone-accessibility-text

The Tags tab at the largest text size.

440 by 956 pt. The count sits under the name, as “4 prayers”.

### tags-tag-iphone

A tag’s prayers.

440 by 956 pt. Active, Answered or All, then the prayers with their card names.

### tags-edit-iphone

Edit Tag.

440 by 956 pt. Sheet with X and checkmark, the name, nine colors and a custom color, and Delete Tag.

### tags-delete-iphone

Deleting a tag.

440 by 956 pt. “Delete “Family”?” with “It will be removed from all prayers.”

### tags-new-prayer-iphone

New Prayer with two tags.

440 by 956 pt. The Tags row shows the chosen tags and opens the picker.

### tags-picker-iphone

Choosing tags.

440 by 956 pt. Dots, names in the plain text color, checkmarks on the chosen ones, search or create at the bottom.

### tags-on-prayer-iphone

Tags on a prayer’s page.

440 by 956 pt. The tags in their colors, in their own group. Each one has an arrow and opens that tag’s prayers.

### tags-on-prayer-yellow-iphone

A yellow tag on a prayer’s page.

440 by 956 pt. Black text on yellow, 13.66:1. White text on red, 5.46:1.

### tags-on-prayer-yellow-iphone-dark

A yellow tag on a prayer’s page, dark.

440 by 956 pt. The same tag colors and text colors as in light.

### tags-on-prayer-yellow-iphone-accessibility-text

Tags on a prayer’s page at the largest text size, scrolled.

440 by 956 pt. One tag per line. A long name wraps inside its tag and is never cut off.

### tags-edit-yellow-iphone

Edit Tag with yellow chosen.

440 by 956 pt. The checkmark on a color follows the same black or white rule as tag text.

### tags-filter-iphone

Filtering cards by tag.

440 by 956 pt. The filter menu with every dot in its tag’s color.

### tags-filter-iphone-dark

Filtering cards by tag, dark.

440 by 956 pt. As the light one. The ring keeps dark dots visible.

### tags-by-tags-iphone-dark

Choosing tags for Prayer Time, dark.

440 by 956 pt. Every tag has a dot, Unreached people groups included.

### tags-ipad-landscape

Tags on iPad in landscape.

1376 by 1032 pt. Tags 420 pt with Family selected, and its prayers in a centered 600 pt column.

### tags-duo-open-wide

Tags on an open Duo held wide.

951 by 669 pt. Tags and the tag’s prayers meet at x 475 with a 40 pt gutter. The system rail on the trailing edge holds the toolbar symbols and the five tab symbols.

### tags-duo-closed

Tags on a closed Duo.

466 by 678 pt. One column of plain rows. The system rail on the trailing edge holds the toolbar symbols and the five tab symbols.

### welcome-iphone

The first-run welcome sheet.

440 by 956 pt. App icon, title, two rows, then Get Started and Skip Tour pinned to the bottom.

### welcome-duo-open-wide

The welcome sheet on an open Duo held wide.

951 by 669 pt. The whole sheet is on the trailing side of the fold, 440 pt wide, with the same content and order. All visible without scrolling.

## Required states

- `home-iphone`: empty is a count of 0 on each line with Answered on This Day left out, and “Not prayed yet” under the button, loading is as `ios/PrayerApp/Home/HomeView.swift`, error is “Unable to Load Home” with Retry in place of the content, disabled is Prayer Time, when there are no unanswered prayers.
- `home-iphone-dark`: empty is a count of 0 on each line with Answered on This Day left out, and “Not prayed yet” under the button, loading is as `ios/PrayerApp/Home/HomeView.swift`, error is “Unable to Load Home” with Retry in place of the content, disabled is Prayer Time, when there are no unanswered prayers.
- `home-iphone-accessibility-text`: empty is a count of 0 on each line with Answered on This Day left out, and “Not prayed yet” under the button, loading is as `ios/PrayerApp/Home/HomeView.swift`, error is “Unable to Load Home” with Retry in place of the content, disabled is Prayer Time, when there are no unanswered prayers.
- `home-iphone-accessibility-text-dark`: empty is a count of 0 on each line with Answered on This Day left out, and “Not prayed yet” under the button, loading is as `ios/PrayerApp/Home/HomeView.swift`, error is “Unable to Load Home” with Retry in place of the content, disabled is Prayer Time, when there are no unanswered prayers.
- `home-iphone-accessibility-text-scrolled`: empty is a count of 0 on each line with Answered on This Day left out, and “Not prayed yet” under the button, loading is as `ios/PrayerApp/Home/HomeView.swift`, error is “Unable to Load Home” with Retry in place of the content, disabled is Prayer Time, when there are no unanswered prayers.
- `home-ipad-portrait`: empty with nothing overdue shows an Unanswered card in its place, and with none of those either “No Unanswered Prayers”, loading is as `ios/PrayerApp/Home/HomeView.swift`, error is “Unable to Load Home” with Retry, clear of the fold on a Duo, disabled is Prayer Time, when there are no unanswered prayers.
- `home-ipad-landscape`: empty with nothing overdue shows an Unanswered card in its place, and with none of those either “No Unanswered Prayers”, loading is as `ios/PrayerApp/Home/HomeView.swift`, error is “Unable to Load Home” with Retry, clear of the fold on a Duo, disabled is Prayer Time, when there are no unanswered prayers.
- `home-duo-closed`: empty is a count of 0 on each line with Answered on This Day left out, and “Not prayed yet” under the button, loading is as `ios/PrayerApp/Home/HomeView.swift`, error is “Unable to Load Home” with Retry in place of the content, disabled is Prayer Time, when there are no unanswered prayers.
- `home-duo-open-wide`: empty with nothing overdue shows an Unanswered card in its place, and with none of those either “No Unanswered Prayers”, loading is as `ios/PrayerApp/Home/HomeView.swift`, error is “Unable to Load Home” with Retry, clear of the fold on a Duo, disabled is Prayer Time, when there are no unanswered prayers.
- `home-duo-open-tall`: empty with nothing overdue shows an Unanswered card in its place, and with none of those either “No Unanswered Prayers”, loading is as `ios/PrayerApp/Home/HomeView.swift`, error is “Unable to Load Home” with Retry, clear of the fold on a Duo, disabled is Prayer Time, when there are no unanswered prayers.
- `home-duo-half-folded-wide`: empty with nothing overdue shows an Unanswered card in its place, and with none of those either “No Unanswered Prayers”, loading is as `ios/PrayerApp/Home/HomeView.swift`, error is “Unable to Load Home” with Retry, clear of the fold on a Duo, disabled is Prayer Time, when there are no unanswered prayers.
- `home-duo-half-folded-tall`: empty with nothing overdue shows an Unanswered card in its place, and with none of those either “No Unanswered Prayers”, loading is as `ios/PrayerApp/Home/HomeView.swift`, error is “Unable to Load Home” with Retry, clear of the fold on a Duo, disabled is Prayer Time, when there are no unanswered prayers.
- `cards-collections-iphone`: empty is “No Prayer Cards” with Add Card, loading is as `ios/PrayerApp/Cards/CardsView.swift`, error is “Can’t Load Prayer Cards” with Try Again, disabled is Filter, when there are no tags.
- `cards-collection-iphone`: empty is “No Cards”, loading is as `ios/PrayerApp/Cards/CollectionCardsView.swift`, error is “Can’t Load Prayer Cards” with Try Again, disabled is Pray, when no card has an active prayer.
- `cards-collection-iphone-dark`: empty is “No Cards”, loading is as `ios/PrayerApp/Cards/CollectionCardsView.swift`, error is “Can’t Load Prayer Cards” with Try Again, disabled is Pray, when no card has an active prayer.
- `cards-collection-iphone-more-menu`: empty is “No Cards”, loading is as `ios/PrayerApp/Cards/CollectionCardsView.swift`, error is “Can’t Load Prayer Cards” with Try Again, disabled is Pray, when no card has an active prayer.
- `cards-collection-iphone-select`: empty never happens, because Select Cards needs a card, loading is as `ios/PrayerApp/Cards/CollectionCardsView.swift`, error is the “Couldn’t Update Cards” alert, disabled is the bottom toolbar, titled “None Selected”, until a card is selected.
- `cards-collection-iphone-accessibility-text`: empty is “No Cards”, loading is as `ios/PrayerApp/Cards/CollectionCardsView.swift`, error is “Can’t Load Prayer Cards” with Try Again, disabled is Pray, when no card has an active prayer.
- `cards-collection-iphone-accessibility-text-dark`: empty is “No Cards”, loading is as `ios/PrayerApp/Cards/CollectionCardsView.swift`, error is “Can’t Load Prayer Cards” with Try Again, disabled is Pray, when no card has an active prayer.
- `cards-card-iphone`: empty is “No Prayers” with New Prayer, loading is as `ios/PrayerApp/Cards/CardDetailView.swift`, error is the “Couldn’t Update Card” alert, disabled is Pray, when the card has no active prayers.
- `cards-card-iphone-dark`: empty is “No Prayers” with New Prayer, loading is as `ios/PrayerApp/Cards/CardDetailView.swift`, error is the “Couldn’t Update Card” alert, disabled is Pray, when the card has no active prayers.
- `cards-card-iphone-accessibility-text`: empty is “No Prayers” with New Prayer, loading is as `ios/PrayerApp/Cards/CardDetailView.swift`, error is the “Couldn’t Update Card” alert, disabled is Pray, when the card has no active prayers.
- `cards-card-iphone-accessibility-text-dark`: empty is “No Prayers” with New Prayer, loading is as `ios/PrayerApp/Cards/CardDetailView.swift`, error is the “Couldn’t Update Card” alert, disabled is Pray, when the card has no active prayers.
- `cards-card-iphone-15-prayers`: empty is “No Prayers” with New Prayer, loading is as `ios/PrayerApp/Cards/CardDetailView.swift`, error is the “Couldn’t Update Card” alert, disabled is Pray, when the card has no active prayers.
- `cards-card-iphone-15-prayers-scrolled`: empty is “No Prayers” with New Prayer, loading is as `ios/PrayerApp/Cards/CardDetailView.swift`, error is the “Couldn’t Update Card” alert, disabled is Pray, when the card has no active prayers.
- `cards-card-iphone-15-prayers-accessibility-text-dark`: empty is “No Prayers” with New Prayer, loading is as `ios/PrayerApp/Cards/CardDetailView.swift`, error is the “Couldn’t Update Card” alert, disabled is Pray, when the card has no active prayers.
- `cards-collection-duo-closed`: empty is “No Cards”, loading is as `ios/PrayerApp/Cards/CollectionCardsView.swift`, error is “Can’t Load Prayer Cards” with Try Again, disabled is Pray, when no card has an active prayer.
- `cards-card-duo-closed`: empty is “No Prayers” with New Prayer, loading is as `ios/PrayerApp/Cards/CardDetailView.swift`, error is the “Couldn’t Update Card” alert, disabled is Pray, when the card has no active prayers.
- `cards-ipad-portrait`: empty is “No Prayer Cards” with Add Card in the first column, “No Cards” for a collection without cards, and “Select a Collection” when every collection is locked, loading is as `ios/PrayerApp/Cards/CardsView.swift`, error is “Can’t Load Prayer Cards” with Try Again in the column that failed, disabled is Pray with no active prayers, and Filter with no tags.
- `cards-ipad-landscape`: empty is “No Prayer Cards” with Add Card in the first column, “No Cards” for a collection without cards, and “Select a Collection” when every collection is locked, loading is as `ios/PrayerApp/Cards/CardsView.swift`, error is “Can’t Load Prayer Cards” with Try Again in the column that failed, disabled is Pray with no active prayers, and Filter with no tags.
- `cards-duo-open-wide`: empty is “No Prayer Cards” with Add Card in the first column, “No Cards” for a collection without cards, and “Select a Collection” when every collection is locked, loading is as `ios/PrayerApp/Cards/CardsView.swift`, error is “Can’t Load Prayer Cards” with Try Again in the column that failed, disabled is Pray with no active prayers, and Filter with no tags.
- `cards-duo-open-wide-card`: empty is “No Prayer Cards” with Add Card in the first column, “No Cards” for a collection without cards, and “Select a Collection” when every collection is locked, loading is as `ios/PrayerApp/Cards/CardsView.swift`, error is “Can’t Load Prayer Cards” with Try Again in the column that failed, disabled is Pray with no active prayers, and Filter with no tags.
- `cards-duo-open-tall`: empty is “No Prayer Cards” with Add Card in the first column, “No Cards” for a collection without cards, and “Select a Collection” when every collection is locked, loading is as `ios/PrayerApp/Cards/CardsView.swift`, error is “Can’t Load Prayer Cards” with Try Again in the column that failed, disabled is Pray with no active prayers, and Filter with no tags.
- `cards-duo-half-folded-tall`: empty is “No Prayer Cards” with Add Card in the first column, “No Cards” for a collection without cards, and “Select a Collection” when every collection is locked, loading is as `ios/PrayerApp/Cards/CardsView.swift`, error is “Can’t Load Prayer Cards” with Try Again in the column that failed, disabled is Pray with no active prayers, and Filter with no tags.
- `prayers-duo-open-wide`: empty is as `ios/PrayerApp/Prayers/PrayersView.swift`, loading is as `ios/PrayerApp/Prayers/PrayersView.swift`, error is as `ios/PrayerApp/Prayers/PrayersView.swift`, disabled is Prayer Time, with no active prayer in the list.
- `tags-list-iphone`: empty is “No Tags” with New Tag, loading is as `ios/PrayerApp/Tags/TagsView.swift`, error is as `ios/PrayerApp/Tags/TagsView.swift`, disabled is never.
- `tags-list-iphone-accessibility-text`: empty is “No Tags” with New Tag, loading is as `ios/PrayerApp/Tags/TagsView.swift`, error is as `ios/PrayerApp/Tags/TagsView.swift`, disabled is never.
- `tags-tag-iphone`: empty is as today, loading is as `ios/PrayerApp/Tags/TagPrayersView.swift`, error is as `ios/PrayerApp/Tags/TagPrayersView.swift`, disabled is never.
- `tags-edit-iphone`: empty is as today, loading is as `ios/PrayerApp/Tags/TagEditorView.swift`, error is as `ios/PrayerApp/Tags/TagEditorView.swift`, disabled is the checkmark, until there is a name.
- `tags-delete-iphone`: empty is “No Tags” with New Tag, loading is as `ios/PrayerApp/Tags/TagsView.swift`, error is as `ios/PrayerApp/Tags/TagsView.swift`, disabled is never.
- `tags-new-prayer-iphone`: empty is as today, loading is as `ios/PrayerApp/Prayers/PrayerEditorView.swift`, error is as `ios/PrayerApp/Prayers/PrayerEditorView.swift`, disabled is the checkmark, until there is a title.
- `tags-picker-iphone`: empty is “No Tags” with New Tag, loading is as `ios/PrayerApp/Tags/TagPickerView.swift`, error is as `ios/PrayerApp/Tags/TagPickerView.swift`, disabled is never.
- `tags-on-prayer-iphone`: empty is as today, loading is as `ios/PrayerApp/Prayers/PrayerDetailView.swift`, error is as `ios/PrayerApp/Prayers/PrayerDetailView.swift`, disabled is never.
- `tags-on-prayer-yellow-iphone`: empty is as today, loading is as `ios/PrayerApp/Prayers/PrayerDetailView.swift`, error is as `ios/PrayerApp/Prayers/PrayerDetailView.swift`, disabled is never.
- `tags-on-prayer-yellow-iphone-dark`: empty is as today, loading is as `ios/PrayerApp/Prayers/PrayerDetailView.swift`, error is as `ios/PrayerApp/Prayers/PrayerDetailView.swift`, disabled is never.
- `tags-on-prayer-yellow-iphone-accessibility-text`: empty is as today, loading is as `ios/PrayerApp/Prayers/PrayerDetailView.swift`, error is as `ios/PrayerApp/Prayers/PrayerDetailView.swift`, disabled is never.
- `tags-edit-yellow-iphone`: empty is as today, loading is as `ios/PrayerApp/Tags/TagEditorView.swift`, error is as `ios/PrayerApp/Tags/TagEditorView.swift`, disabled is the checkmark, until there is a name.
- `tags-filter-iphone`: empty is as today, loading is as `ios/PrayerApp/Tags/TagFilterMenu.swift`, error is as `ios/PrayerApp/Tags/TagFilterMenu.swift`, disabled is Filter, when there are no tags.
- `tags-filter-iphone-dark`: empty is as today, loading is as `ios/PrayerApp/Tags/TagFilterMenu.swift`, error is as `ios/PrayerApp/Tags/TagFilterMenu.swift`, disabled is Filter, when there are no tags.
- `tags-by-tags-iphone-dark`: empty is as today, loading is as `ios/PrayerApp/PrayerTime/ChooseTagsSheet.swift`, error is as `ios/PrayerApp/PrayerTime/ChooseTagsSheet.swift`, disabled is Start, until a tag is chosen.
- `tags-ipad-landscape`: empty is “No Tags” with New Tag, loading is as `ios/PrayerApp/Tags/TagsView.swift`, error is as `ios/PrayerApp/Tags/TagsView.swift`, disabled is never.
- `tags-duo-open-wide`: empty is “No Tags” with New Tag, loading is as `ios/PrayerApp/Tags/TagsView.swift`, error is as `ios/PrayerApp/Tags/TagsView.swift`, disabled is never.
- `tags-duo-closed`: empty is “No Tags” with New Tag, loading is as `ios/PrayerApp/Tags/TagsView.swift`, error is as `ios/PrayerApp/Tags/TagsView.swift`, disabled is never.
- `welcome-iphone`: empty does not apply, the words are fixed, loading does not apply, nothing loads, error does not apply, no data is read, disabled never happens, and the sheet can’t be swiped away.
- `welcome-duo-open-wide`: empty does not apply, the words are fixed, loading does not apply, nothing loads, error does not apply, no data is read, disabled never happens, and the sheet can’t be swiped away.

## Affordances

| Screen | Platform | Item | Control | Action |
|---|---|---|---|---|
| home-iphone | iPhone | Prayer Time | `Button` | Open the Prayer Time dialog. Full width of its column. Built as `Button` with `.buttonStyle(.glassProminent)` and `.controlSize(.large)` |
| home-iphone | iPhone | Quick Add | `Button` | Open Quick Add. Built as `Button` in `ToolbarItem(placement: .topBarTrailing)` |
| home-iphone | iPhone | It’s Been a While, Unanswered, Active Cards, Answered on This Day | `NavigationLink` | Open that list. Built as `NavigationLink` in a plain `List` |
| home-iphone | iPhone | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| home-iphone | iPhone | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| home-iphone-dark | iPhone | Prayer Time | `Button` | Open the Prayer Time dialog. Full width of its column. Built as `Button` with `.buttonStyle(.glassProminent)` and `.controlSize(.large)` |
| home-iphone-dark | iPhone | Quick Add | `Button` | Open Quick Add. Built as `Button` in `ToolbarItem(placement: .topBarTrailing)` |
| home-iphone-dark | iPhone | It’s Been a While, Unanswered, Active Cards, Answered on This Day | `NavigationLink` | Open that list. Built as `NavigationLink` in a plain `List` |
| home-iphone-dark | iPhone | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| home-iphone-dark | iPhone | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| home-iphone-accessibility-text | iPhone | Prayer Time | `Button` | Open the Prayer Time dialog. Full width of its column. Built as `Button` with `.buttonStyle(.glassProminent)` and `.controlSize(.large)` |
| home-iphone-accessibility-text | iPhone | Quick Add | `Button` | Open Quick Add. Built as `Button` in `ToolbarItem(placement: .topBarTrailing)` |
| home-iphone-accessibility-text | iPhone | It’s Been a While, Unanswered, Active Cards, Answered on This Day | `NavigationLink` | Open that list. Built as `NavigationLink` in a plain `List` |
| home-iphone-accessibility-text | iPhone | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| home-iphone-accessibility-text | iPhone | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| home-iphone-accessibility-text-dark | iPhone | Prayer Time | `Button` | Open the Prayer Time dialog. Full width of its column. Built as `Button` with `.buttonStyle(.glassProminent)` and `.controlSize(.large)` |
| home-iphone-accessibility-text-dark | iPhone | Quick Add | `Button` | Open Quick Add. Built as `Button` in `ToolbarItem(placement: .topBarTrailing)` |
| home-iphone-accessibility-text-dark | iPhone | It’s Been a While, Unanswered, Active Cards, Answered on This Day | `NavigationLink` | Open that list. Built as `NavigationLink` in a plain `List` |
| home-iphone-accessibility-text-dark | iPhone | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| home-iphone-accessibility-text-dark | iPhone | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| home-iphone-accessibility-text-scrolled | iPhone | Prayer Time | `Button` | Open the Prayer Time dialog. Full width of its column. Built as `Button` with `.buttonStyle(.glassProminent)` and `.controlSize(.large)` |
| home-iphone-accessibility-text-scrolled | iPhone | Quick Add | `Button` | Open Quick Add. Built as `Button` in `ToolbarItem(placement: .topBarTrailing)` |
| home-iphone-accessibility-text-scrolled | iPhone | It’s Been a While, Unanswered, Active Cards, Answered on This Day | `NavigationLink` | Open that list. Built as `NavigationLink` in a plain `List` |
| home-iphone-accessibility-text-scrolled | iPhone | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| home-iphone-accessibility-text-scrolled | iPhone | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| home-ipad-portrait | iPad | Prayer Time | `Button` | Open the Prayer Time dialog. Full width of its column. Built as `Button` with `.buttonStyle(.glassProminent)` and `.controlSize(.large)` |
| home-ipad-portrait | iPad | Quick Add | `Button` | Open Quick Add. Built as `Button` in `ToolbarItem(placement: .topBarTrailing)` |
| home-ipad-portrait | iPad | It’s Been a While, Unanswered, Active Cards, Answered on This Day | `NavigationLink` | Open that list. Built as `NavigationLink` in a plain `List` |
| home-ipad-portrait | iPad | Prayer on a trailing card | `NavigationLink` | Open the prayer |
| home-ipad-portrait | iPad | … and more prayers | `NavigationLink` | Open the full list |
| home-ipad-portrait | iPad | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| home-ipad-portrait | iPad | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| home-ipad-landscape | iPad | Prayer Time | `Button` | Open the Prayer Time dialog. Full width of its column. Built as `Button` with `.buttonStyle(.glassProminent)` and `.controlSize(.large)` |
| home-ipad-landscape | iPad | Quick Add | `Button` | Open Quick Add. Built as `Button` in `ToolbarItem(placement: .topBarTrailing)` |
| home-ipad-landscape | iPad | It’s Been a While, Unanswered, Active Cards, Answered on This Day | `NavigationLink` | Open that list. Built as `NavigationLink` in a plain `List` |
| home-ipad-landscape | iPad | Prayer on a trailing card | `NavigationLink` | Open the prayer |
| home-ipad-landscape | iPad | … and more prayers | `NavigationLink` | Open the full list |
| home-ipad-landscape | iPad | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| home-ipad-landscape | iPad | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| home-duo-closed | iPhone Duo | Prayer Time | `Button` | Open the Prayer Time dialog. Full width of its column. Built as `Button` with `.buttonStyle(.glassProminent)` and `.controlSize(.large)` |
| home-duo-closed | iPhone Duo | Quick Add | `Button` | Open Quick Add. Built as `Button` in `ToolbarItem(placement: .topBarTrailing)` |
| home-duo-closed | iPhone Duo | It’s Been a While, Unanswered, Active Cards, Answered on This Day | `NavigationLink` | Open that list. Built as `NavigationLink` in a plain `List` |
| home-duo-closed | iPhone Duo | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| home-duo-closed | iPhone Duo | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| home-duo-open-wide | iPhone Duo | Prayer Time | `Button` | Open the Prayer Time dialog. Full width of its column. Built as `Button` with `.buttonStyle(.glassProminent)` and `.controlSize(.large)` |
| home-duo-open-wide | iPhone Duo | Quick Add | `Button` | Open Quick Add. Built as `Button` in `ToolbarItem(placement: .topBarTrailing)` |
| home-duo-open-wide | iPhone Duo | It’s Been a While, Unanswered, Active Cards, Answered on This Day | `NavigationLink` | Open that list. Built as `NavigationLink` in a plain `List` |
| home-duo-open-wide | iPhone Duo | Prayer on a trailing card | `NavigationLink` | Open the prayer |
| home-duo-open-wide | iPhone Duo | … and more prayers | `NavigationLink` | Open the full list |
| home-duo-open-wide | iPhone Duo | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| home-duo-open-wide | iPhone Duo | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| home-duo-open-tall | iPhone Duo | Prayer Time | `Button` | Open the Prayer Time dialog. Full width of its column. Built as `Button` with `.buttonStyle(.glassProminent)` and `.controlSize(.large)` |
| home-duo-open-tall | iPhone Duo | Quick Add | `Button` | Open Quick Add. Built as `Button` in `ToolbarItem(placement: .topBarTrailing)` |
| home-duo-open-tall | iPhone Duo | It’s Been a While, Unanswered, Active Cards, Answered on This Day | `NavigationLink` | Open that list. Built as `NavigationLink` in a plain `List` |
| home-duo-open-tall | iPhone Duo | Prayer on a trailing card | `NavigationLink` | Open the prayer |
| home-duo-open-tall | iPhone Duo | … and more prayers | `NavigationLink` | Open the full list |
| home-duo-open-tall | iPhone Duo | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| home-duo-open-tall | iPhone Duo | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| home-duo-half-folded-wide | iPhone Duo | Prayer Time | `Button` | Open the Prayer Time dialog. Full width of its column. Built as `Button` with `.buttonStyle(.glassProminent)` and `.controlSize(.large)` |
| home-duo-half-folded-wide | iPhone Duo | Quick Add | `Button` | Open Quick Add. Built as `Button` in `ToolbarItem(placement: .topBarTrailing)` |
| home-duo-half-folded-wide | iPhone Duo | It’s Been a While, Unanswered, Active Cards, Answered on This Day | `NavigationLink` | Open that list. Built as `NavigationLink` in a plain `List` |
| home-duo-half-folded-wide | iPhone Duo | Prayer on a trailing card | `NavigationLink` | Open the prayer |
| home-duo-half-folded-wide | iPhone Duo | … and more prayers | `NavigationLink` | Open the full list |
| home-duo-half-folded-wide | iPhone Duo | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| home-duo-half-folded-wide | iPhone Duo | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| home-duo-half-folded-tall | iPhone Duo | Prayer Time | `Button` | Open the Prayer Time dialog. Full width of its column. Built as `Button` with `.buttonStyle(.glassProminent)` and `.controlSize(.large)` |
| home-duo-half-folded-tall | iPhone Duo | Quick Add | `Button` | Open Quick Add. Built as `Button` in `ToolbarItem(placement: .topBarTrailing)` |
| home-duo-half-folded-tall | iPhone Duo | It’s Been a While, Unanswered, Active Cards, Answered on This Day | `NavigationLink` | Open that list. Built as `NavigationLink` in a plain `List` |
| home-duo-half-folded-tall | iPhone Duo | Prayer on a trailing card | `NavigationLink` | Open the prayer |
| home-duo-half-folded-tall | iPhone Duo | … and more prayers | `NavigationLink` | Open the full list |
| home-duo-half-folded-tall | iPhone Duo | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| home-duo-half-folded-tall | iPhone Duo | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| cards-collections-iphone | iPhone | Collection | `NavigationLink` | Open its cards. A locked one is a `Button` that asks to unlock first. Built as `NavigationLink` in `List(selection:)` |
| cards-collections-iphone | iPhone | Collection, long press | `.contextMenu` | Prayer Time, Edit Collection, Delete Collection…. Own collections only |
| cards-collections-iphone | iPhone | Search | `.searchable` | Search cards |
| cards-collections-iphone | iPhone | Filter | `Menu` | Filter by tag. `line.3.horizontal.decrease`. Built as `Menu` of `Toggle` |
| cards-collections-iphone | iPhone | Show or Hide Confidential | `Button` | Lock or unlock. `lock` or `lock.open`. Built as `Button` in the toolbar |
| cards-collections-iphone | iPhone | Add | `Menu` | New Card, New Collection. Built as `Menu` in `ToolbarItem(placement: .topBarPinnedTrailing)` |
| cards-collections-iphone | iPhone | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| cards-collection-iphone | iPhone | Card row | `NavigationLink` | Open the card. A locked one is a `Button` that asks to unlock first. Built as `NavigationLink` in a plain `List` |
| cards-collection-iphone | iPhone | Card row, swipe | `.swipeActions` | Leading: Favorite or Unfavorite. Trailing: Archive or Unarchive, and Delete |
| cards-collection-iphone | iPhone | Card row, long press | `.contextMenu` | Pray, Share, Edit, Favorite or Unfavorite, Move To…, Archive or Unarchive, Delete…. Pray is left out with no active prayers |
| cards-collection-iphone | iPhone | Pray | `Button` | Start Prayer Time for the collection. Built as `Button` in the toolbar |
| cards-collection-iphone | iPhone | Add Card | `Button` | Add a card to this collection. Built as `Button` in `ToolbarItem(placement: .topBarPinnedTrailing)` |
| cards-collection-iphone | iPhone | More | `Menu` | Select Cards, Edit Collection, Delete Collection…. `ellipsis`. For Loose Cards and system collections it is a Select Cards `Button` instead. Built as `Menu` in the toolbar |
| cards-collection-iphone | iPhone | Delete Collection | `Button(role: .destructive)` | Delete the collection (DESTRUCTIVE). Confirm step: today's `deleteCollectionDialog`, after the owner check for a protected one |
| cards-collection-iphone | iPhone | Delete a card | `Button(role: .destructive)` | Delete the card (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| cards-collection-iphone | iPhone | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| cards-collection-iphone | iPhone | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| cards-collection-iphone-dark | iPhone | Card row | `NavigationLink` | Open the card. A locked one is a `Button` that asks to unlock first. Built as `NavigationLink` in a plain `List` |
| cards-collection-iphone-dark | iPhone | Card row, swipe | `.swipeActions` | Leading: Favorite or Unfavorite. Trailing: Archive or Unarchive, and Delete |
| cards-collection-iphone-dark | iPhone | Card row, long press | `.contextMenu` | Pray, Share, Edit, Favorite or Unfavorite, Move To…, Archive or Unarchive, Delete…. Pray is left out with no active prayers |
| cards-collection-iphone-dark | iPhone | Pray | `Button` | Start Prayer Time for the collection. Built as `Button` in the toolbar |
| cards-collection-iphone-dark | iPhone | Add Card | `Button` | Add a card to this collection. Built as `Button` in `ToolbarItem(placement: .topBarPinnedTrailing)` |
| cards-collection-iphone-dark | iPhone | More | `Menu` | Select Cards, Edit Collection, Delete Collection…. `ellipsis`. For Loose Cards and system collections it is a Select Cards `Button` instead. Built as `Menu` in the toolbar |
| cards-collection-iphone-dark | iPhone | Delete Collection | `Button(role: .destructive)` | Delete the collection (DESTRUCTIVE). Confirm step: today's `deleteCollectionDialog`, after the owner check for a protected one |
| cards-collection-iphone-dark | iPhone | Delete a card | `Button(role: .destructive)` | Delete the card (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| cards-collection-iphone-dark | iPhone | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| cards-collection-iphone-dark | iPhone | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| cards-collection-iphone-more-menu | iPhone | Card row | `NavigationLink` | Open the card. A locked one is a `Button` that asks to unlock first. Built as `NavigationLink` in a plain `List` |
| cards-collection-iphone-more-menu | iPhone | Card row, swipe | `.swipeActions` | Leading: Favorite or Unfavorite. Trailing: Archive or Unarchive, and Delete |
| cards-collection-iphone-more-menu | iPhone | Card row, long press | `.contextMenu` | Pray, Share, Edit, Favorite or Unfavorite, Move To…, Archive or Unarchive, Delete…. Pray is left out with no active prayers |
| cards-collection-iphone-more-menu | iPhone | Pray | `Button` | Start Prayer Time for the collection. Built as `Button` in the toolbar |
| cards-collection-iphone-more-menu | iPhone | Add Card | `Button` | Add a card to this collection. Built as `Button` in `ToolbarItem(placement: .topBarPinnedTrailing)` |
| cards-collection-iphone-more-menu | iPhone | More | `Menu` | Select Cards, Edit Collection, Delete Collection…. `ellipsis`. For Loose Cards and system collections it is a Select Cards `Button` instead. Built as `Menu` in the toolbar |
| cards-collection-iphone-more-menu | iPhone | Delete Collection | `Button(role: .destructive)` | Delete the collection (DESTRUCTIVE). Confirm step: today's `deleteCollectionDialog`, after the owner check for a protected one |
| cards-collection-iphone-more-menu | iPhone | Delete a card | `Button(role: .destructive)` | Delete the card (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| cards-collection-iphone-more-menu | iPhone | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| cards-collection-iphone-more-menu | iPhone | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| cards-collection-iphone-select | iPhone | Selection | `List(selection:)` | Select or deselect cards. Built as `List(selection:)` with `editMode` active |
| cards-collection-iphone-select | iPhone | Done | `Button` | Leave select mode. Built as `Button` in `ToolbarItem(placement: .confirmationAction)` |
| cards-collection-iphone-select | iPhone | Move To… | `Button` | Choose a collection. Built as `Button` in the bottom bar |
| cards-collection-iphone-select | iPhone | Archive | `Button` | Archive the selected cards. Never asks. Built as `Button` in the bottom bar |
| cards-collection-iphone-select | iPhone | Delete | `Button(role: .destructive)` | Delete the selected cards (DESTRUCTIVE). Confirm step: `.confirmationDialog`. Built as `Button(role: .destructive)` in the bottom bar |
| cards-collection-iphone-accessibility-text | iPhone | Card row | `NavigationLink` | Open the card. A locked one is a `Button` that asks to unlock first. Built as `NavigationLink` in a plain `List` |
| cards-collection-iphone-accessibility-text | iPhone | Card row, swipe | `.swipeActions` | Leading: Favorite or Unfavorite. Trailing: Archive or Unarchive, and Delete |
| cards-collection-iphone-accessibility-text | iPhone | Card row, long press | `.contextMenu` | Pray, Share, Edit, Favorite or Unfavorite, Move To…, Archive or Unarchive, Delete…. Pray is left out with no active prayers |
| cards-collection-iphone-accessibility-text | iPhone | Pray | `Button` | Start Prayer Time for the collection. Built as `Button` in the toolbar |
| cards-collection-iphone-accessibility-text | iPhone | Add Card | `Button` | Add a card to this collection. Built as `Button` in `ToolbarItem(placement: .topBarPinnedTrailing)` |
| cards-collection-iphone-accessibility-text | iPhone | More | `Menu` | Select Cards, Edit Collection, Delete Collection…. `ellipsis`. For Loose Cards and system collections it is a Select Cards `Button` instead. Built as `Menu` in the toolbar |
| cards-collection-iphone-accessibility-text | iPhone | Delete Collection | `Button(role: .destructive)` | Delete the collection (DESTRUCTIVE). Confirm step: today's `deleteCollectionDialog`, after the owner check for a protected one |
| cards-collection-iphone-accessibility-text | iPhone | Delete a card | `Button(role: .destructive)` | Delete the card (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| cards-collection-iphone-accessibility-text | iPhone | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| cards-collection-iphone-accessibility-text | iPhone | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| cards-collection-iphone-accessibility-text-dark | iPhone | Card row | `NavigationLink` | Open the card. A locked one is a `Button` that asks to unlock first. Built as `NavigationLink` in a plain `List` |
| cards-collection-iphone-accessibility-text-dark | iPhone | Card row, swipe | `.swipeActions` | Leading: Favorite or Unfavorite. Trailing: Archive or Unarchive, and Delete |
| cards-collection-iphone-accessibility-text-dark | iPhone | Card row, long press | `.contextMenu` | Pray, Share, Edit, Favorite or Unfavorite, Move To…, Archive or Unarchive, Delete…. Pray is left out with no active prayers |
| cards-collection-iphone-accessibility-text-dark | iPhone | Pray | `Button` | Start Prayer Time for the collection. Built as `Button` in the toolbar |
| cards-collection-iphone-accessibility-text-dark | iPhone | Add Card | `Button` | Add a card to this collection. Built as `Button` in `ToolbarItem(placement: .topBarPinnedTrailing)` |
| cards-collection-iphone-accessibility-text-dark | iPhone | More | `Menu` | Select Cards, Edit Collection, Delete Collection…. `ellipsis`. For Loose Cards and system collections it is a Select Cards `Button` instead. Built as `Menu` in the toolbar |
| cards-collection-iphone-accessibility-text-dark | iPhone | Delete Collection | `Button(role: .destructive)` | Delete the collection (DESTRUCTIVE). Confirm step: today's `deleteCollectionDialog`, after the owner check for a protected one |
| cards-collection-iphone-accessibility-text-dark | iPhone | Delete a card | `Button(role: .destructive)` | Delete the card (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| cards-collection-iphone-accessibility-text-dark | iPhone | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| cards-collection-iphone-accessibility-text-dark | iPhone | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| cards-card-iphone | iPhone | Pray | `Button` | Start Prayer Time for this card. Full width, pinned in `.safeAreaBar(edge: .bottom)`. Built as `Button` with `.buttonStyle(.glassProminent)` and `.controlSize(.large)` |
| cards-card-iphone | iPhone | Share | `ShareLink` | Share the card. Built as `ShareLink` in the toolbar |
| cards-card-iphone | iPhone | Edit | `Button` | Open the card editor. Built as `Button` in the toolbar |
| cards-card-iphone | iPhone | New Prayer | `Button` | Add a prayer to this card. Built as `Button` in `ToolbarItem(placement: .topBarPinnedTrailing)` |
| cards-card-iphone | iPhone | More | `Menu` | Favorite or Unfavorite, Move To…, Archive or Unarchive, Delete…. `ellipsis`. Built as `Menu` in the toolbar |
| cards-card-iphone | iPhone | Prayer row | `NavigationLink` | Open the prayer |
| cards-card-iphone | iPhone | Answered | `Button` | Show or hide answered prayers, as the card’s last line |
| cards-card-iphone | iPhone | Search | `.searchable` | Search this card's prayers |
| cards-card-iphone | iPhone | Delete the card | `Button(role: .destructive)` | Delete the card (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| cards-card-iphone | iPhone | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| cards-card-iphone | iPhone | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| cards-card-iphone-dark | iPhone | Pray | `Button` | Start Prayer Time for this card. Full width, pinned in `.safeAreaBar(edge: .bottom)`. Built as `Button` with `.buttonStyle(.glassProminent)` and `.controlSize(.large)` |
| cards-card-iphone-dark | iPhone | Share | `ShareLink` | Share the card. Built as `ShareLink` in the toolbar |
| cards-card-iphone-dark | iPhone | Edit | `Button` | Open the card editor. Built as `Button` in the toolbar |
| cards-card-iphone-dark | iPhone | New Prayer | `Button` | Add a prayer to this card. Built as `Button` in `ToolbarItem(placement: .topBarPinnedTrailing)` |
| cards-card-iphone-dark | iPhone | More | `Menu` | Favorite or Unfavorite, Move To…, Archive or Unarchive, Delete…. `ellipsis`. Built as `Menu` in the toolbar |
| cards-card-iphone-dark | iPhone | Prayer row | `NavigationLink` | Open the prayer |
| cards-card-iphone-dark | iPhone | Answered | `Button` | Show or hide answered prayers, as the card’s last line |
| cards-card-iphone-dark | iPhone | Search | `.searchable` | Search this card's prayers |
| cards-card-iphone-dark | iPhone | Delete the card | `Button(role: .destructive)` | Delete the card (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| cards-card-iphone-dark | iPhone | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| cards-card-iphone-dark | iPhone | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| cards-card-iphone-accessibility-text | iPhone | Pray | `Button` | Start Prayer Time for this card. Full width, pinned in `.safeAreaBar(edge: .bottom)`. Built as `Button` with `.buttonStyle(.glassProminent)` and `.controlSize(.large)` |
| cards-card-iphone-accessibility-text | iPhone | Share | `ShareLink` | Share the card. Built as `ShareLink` in the toolbar |
| cards-card-iphone-accessibility-text | iPhone | Edit | `Button` | Open the card editor. Built as `Button` in the toolbar |
| cards-card-iphone-accessibility-text | iPhone | New Prayer | `Button` | Add a prayer to this card. Built as `Button` in `ToolbarItem(placement: .topBarPinnedTrailing)` |
| cards-card-iphone-accessibility-text | iPhone | More | `Menu` | Favorite or Unfavorite, Move To…, Archive or Unarchive, Delete…. `ellipsis`. Built as `Menu` in the toolbar |
| cards-card-iphone-accessibility-text | iPhone | Prayer row | `NavigationLink` | Open the prayer |
| cards-card-iphone-accessibility-text | iPhone | Answered | `Button` | Show or hide answered prayers, as the card’s last line |
| cards-card-iphone-accessibility-text | iPhone | Search | `.searchable` | Search this card's prayers |
| cards-card-iphone-accessibility-text | iPhone | Delete the card | `Button(role: .destructive)` | Delete the card (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| cards-card-iphone-accessibility-text | iPhone | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| cards-card-iphone-accessibility-text | iPhone | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| cards-card-iphone-accessibility-text-dark | iPhone | Pray | `Button` | Start Prayer Time for this card. Full width, pinned in `.safeAreaBar(edge: .bottom)`. Built as `Button` with `.buttonStyle(.glassProminent)` and `.controlSize(.large)` |
| cards-card-iphone-accessibility-text-dark | iPhone | Share | `ShareLink` | Share the card. Built as `ShareLink` in the toolbar |
| cards-card-iphone-accessibility-text-dark | iPhone | Edit | `Button` | Open the card editor. Built as `Button` in the toolbar |
| cards-card-iphone-accessibility-text-dark | iPhone | New Prayer | `Button` | Add a prayer to this card. Built as `Button` in `ToolbarItem(placement: .topBarPinnedTrailing)` |
| cards-card-iphone-accessibility-text-dark | iPhone | More | `Menu` | Favorite or Unfavorite, Move To…, Archive or Unarchive, Delete…. `ellipsis`. Built as `Menu` in the toolbar |
| cards-card-iphone-accessibility-text-dark | iPhone | Prayer row | `NavigationLink` | Open the prayer |
| cards-card-iphone-accessibility-text-dark | iPhone | Answered | `Button` | Show or hide answered prayers, as the card’s last line |
| cards-card-iphone-accessibility-text-dark | iPhone | Search | `.searchable` | Search this card's prayers |
| cards-card-iphone-accessibility-text-dark | iPhone | Delete the card | `Button(role: .destructive)` | Delete the card (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| cards-card-iphone-accessibility-text-dark | iPhone | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| cards-card-iphone-accessibility-text-dark | iPhone | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| cards-card-iphone-15-prayers | iPhone | Pray | `Button` | Start Prayer Time for this card. Full width, pinned in `.safeAreaBar(edge: .bottom)`. Built as `Button` with `.buttonStyle(.glassProminent)` and `.controlSize(.large)` |
| cards-card-iphone-15-prayers | iPhone | Share | `ShareLink` | Share the card. Built as `ShareLink` in the toolbar |
| cards-card-iphone-15-prayers | iPhone | Edit | `Button` | Open the card editor. Built as `Button` in the toolbar |
| cards-card-iphone-15-prayers | iPhone | New Prayer | `Button` | Add a prayer to this card. Built as `Button` in `ToolbarItem(placement: .topBarPinnedTrailing)` |
| cards-card-iphone-15-prayers | iPhone | More | `Menu` | Favorite or Unfavorite, Move To…, Archive or Unarchive, Delete…. `ellipsis`. Built as `Menu` in the toolbar |
| cards-card-iphone-15-prayers | iPhone | Prayer row | `NavigationLink` | Open the prayer |
| cards-card-iphone-15-prayers | iPhone | Answered | `Button` | Show or hide answered prayers, as the card’s last line |
| cards-card-iphone-15-prayers | iPhone | Search | `.searchable` | Search this card's prayers |
| cards-card-iphone-15-prayers | iPhone | Delete the card | `Button(role: .destructive)` | Delete the card (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| cards-card-iphone-15-prayers | iPhone | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| cards-card-iphone-15-prayers | iPhone | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| cards-card-iphone-15-prayers-scrolled | iPhone | Pray | `Button` | Start Prayer Time for this card. Full width, pinned in `.safeAreaBar(edge: .bottom)`. Built as `Button` with `.buttonStyle(.glassProminent)` and `.controlSize(.large)` |
| cards-card-iphone-15-prayers-scrolled | iPhone | Share | `ShareLink` | Share the card. Built as `ShareLink` in the toolbar |
| cards-card-iphone-15-prayers-scrolled | iPhone | Edit | `Button` | Open the card editor. Built as `Button` in the toolbar |
| cards-card-iphone-15-prayers-scrolled | iPhone | New Prayer | `Button` | Add a prayer to this card. Built as `Button` in `ToolbarItem(placement: .topBarPinnedTrailing)` |
| cards-card-iphone-15-prayers-scrolled | iPhone | More | `Menu` | Favorite or Unfavorite, Move To…, Archive or Unarchive, Delete…. `ellipsis`. Built as `Menu` in the toolbar |
| cards-card-iphone-15-prayers-scrolled | iPhone | Prayer row | `NavigationLink` | Open the prayer |
| cards-card-iphone-15-prayers-scrolled | iPhone | Answered | `Button` | Show or hide answered prayers, as the card’s last line |
| cards-card-iphone-15-prayers-scrolled | iPhone | Search | `.searchable` | Search this card's prayers |
| cards-card-iphone-15-prayers-scrolled | iPhone | Delete the card | `Button(role: .destructive)` | Delete the card (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| cards-card-iphone-15-prayers-scrolled | iPhone | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| cards-card-iphone-15-prayers-scrolled | iPhone | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| cards-card-iphone-15-prayers-accessibility-text-dark | iPhone | Pray | `Button` | Start Prayer Time for this card. Full width, pinned in `.safeAreaBar(edge: .bottom)`. Built as `Button` with `.buttonStyle(.glassProminent)` and `.controlSize(.large)` |
| cards-card-iphone-15-prayers-accessibility-text-dark | iPhone | Share | `ShareLink` | Share the card. Built as `ShareLink` in the toolbar |
| cards-card-iphone-15-prayers-accessibility-text-dark | iPhone | Edit | `Button` | Open the card editor. Built as `Button` in the toolbar |
| cards-card-iphone-15-prayers-accessibility-text-dark | iPhone | New Prayer | `Button` | Add a prayer to this card. Built as `Button` in `ToolbarItem(placement: .topBarPinnedTrailing)` |
| cards-card-iphone-15-prayers-accessibility-text-dark | iPhone | More | `Menu` | Favorite or Unfavorite, Move To…, Archive or Unarchive, Delete…. `ellipsis`. Built as `Menu` in the toolbar |
| cards-card-iphone-15-prayers-accessibility-text-dark | iPhone | Prayer row | `NavigationLink` | Open the prayer |
| cards-card-iphone-15-prayers-accessibility-text-dark | iPhone | Answered | `Button` | Show or hide answered prayers, as the card’s last line |
| cards-card-iphone-15-prayers-accessibility-text-dark | iPhone | Search | `.searchable` | Search this card's prayers |
| cards-card-iphone-15-prayers-accessibility-text-dark | iPhone | Delete the card | `Button(role: .destructive)` | Delete the card (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| cards-card-iphone-15-prayers-accessibility-text-dark | iPhone | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| cards-card-iphone-15-prayers-accessibility-text-dark | iPhone | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| cards-collection-duo-closed | iPhone Duo | Card row | `NavigationLink` | Open the card. A locked one is a `Button` that asks to unlock first. Built as `NavigationLink` in a plain `List` |
| cards-collection-duo-closed | iPhone Duo | Card row, swipe | `.swipeActions` | Leading: Favorite or Unfavorite. Trailing: Archive or Unarchive, and Delete |
| cards-collection-duo-closed | iPhone Duo | Card row, long press | `.contextMenu` | Pray, Share, Edit, Favorite or Unfavorite, Move To…, Archive or Unarchive, Delete…. Pray is left out with no active prayers |
| cards-collection-duo-closed | iPhone Duo | Pray | `Button` | Start Prayer Time for the collection. Built as `Button` in the toolbar |
| cards-collection-duo-closed | iPhone Duo | Add Card | `Button` | Add a card to this collection. Built as `Button` in `ToolbarItem(placement: .topBarPinnedTrailing)` |
| cards-collection-duo-closed | iPhone Duo | More | `Menu` | Select Cards, Edit Collection, Delete Collection…. `ellipsis`. For Loose Cards and system collections it is a Select Cards `Button` instead. Built as `Menu` in the toolbar |
| cards-collection-duo-closed | iPhone Duo | Delete Collection | `Button(role: .destructive)` | Delete the collection (DESTRUCTIVE). Confirm step: today's `deleteCollectionDialog`, after the owner check for a protected one |
| cards-collection-duo-closed | iPhone Duo | Delete a card | `Button(role: .destructive)` | Delete the card (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| cards-collection-duo-closed | iPhone Duo | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| cards-collection-duo-closed | iPhone Duo | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| cards-card-duo-closed | iPhone Duo | Pray | `Button` | Start Prayer Time for this card. Full width, pinned in `.safeAreaBar(edge: .bottom)`. Built as `Button` with `.buttonStyle(.glassProminent)` and `.controlSize(.large)` |
| cards-card-duo-closed | iPhone Duo | Share | `ShareLink` | Share the card. Built as `ShareLink` in the toolbar |
| cards-card-duo-closed | iPhone Duo | Edit | `Button` | Open the card editor. Built as `Button` in the toolbar |
| cards-card-duo-closed | iPhone Duo | New Prayer | `Button` | Add a prayer to this card. Built as `Button` in `ToolbarItem(placement: .topBarPinnedTrailing)` |
| cards-card-duo-closed | iPhone Duo | More | `Menu` | Favorite or Unfavorite, Move To…, Archive or Unarchive, Delete…. `ellipsis`. Built as `Menu` in the toolbar |
| cards-card-duo-closed | iPhone Duo | Prayer row | `NavigationLink` | Open the prayer |
| cards-card-duo-closed | iPhone Duo | Answered | `Button` | Show or hide answered prayers, as the card’s last line |
| cards-card-duo-closed | iPhone Duo | Search | `.searchable` | Search this card's prayers |
| cards-card-duo-closed | iPhone Duo | Delete the card | `Button(role: .destructive)` | Delete the card (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| cards-card-duo-closed | iPhone Duo | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| cards-card-duo-closed | iPhone Duo | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| cards-ipad-portrait | iPad | Columns | `NavigationSplitView` | Collections, cards, card. Two columns on an open Duo |
| cards-ipad-portrait | iPad | Collection | `NavigationLink` | Open its cards. A locked one is a `Button` that asks to unlock first. Built as `NavigationLink` in `List(selection:)` |
| cards-ipad-portrait | iPad | Collection, long press | `.contextMenu` | Prayer Time, Edit Collection, Delete Collection…. Own collections only |
| cards-ipad-portrait | iPad | Search | `.searchable` | Search cards |
| cards-ipad-portrait | iPad | Filter | `Menu` | Filter by tag. `line.3.horizontal.decrease`. Built as `Menu` of `Toggle` |
| cards-ipad-portrait | iPad | Show or Hide Confidential | `Button` | Lock or unlock. `lock` or `lock.open`. Built as `Button` in the toolbar |
| cards-ipad-portrait | iPad | Add | `Menu` | New Card, New Collection. Built as `Menu` in `ToolbarItem(placement: .topBarPinnedTrailing)` |
| cards-ipad-portrait | iPad | Card row | `NavigationLink` | Open the card. A locked one is a `Button` that asks to unlock first. Built as `NavigationLink` in a plain `List` |
| cards-ipad-portrait | iPad | Card row, swipe | `.swipeActions` | Leading: Favorite or Unfavorite. Trailing: Archive or Unarchive, and Delete |
| cards-ipad-portrait | iPad | Card row, long press | `.contextMenu` | Pray, Share, Edit, Favorite or Unfavorite, Move To…, Archive or Unarchive, Delete…. Pray is left out with no active prayers |
| cards-ipad-portrait | iPad | Pray | `Button` | Start Prayer Time for the collection. Built as `Button` in the toolbar |
| cards-ipad-portrait | iPad | Add Card | `Button` | Add a card to this collection. Built as `Button` in `ToolbarItem(placement: .topBarPinnedTrailing)` |
| cards-ipad-portrait | iPad | More | `Menu` | Select Cards, Edit Collection, Delete Collection…. `ellipsis`. For Loose Cards and system collections it is a Select Cards `Button` instead. Built as `Menu` in the toolbar |
| cards-ipad-portrait | iPad | Delete Collection | `Button(role: .destructive)` | Delete the collection (DESTRUCTIVE). Confirm step: today's `deleteCollectionDialog`, after the owner check for a protected one |
| cards-ipad-portrait | iPad | Delete a card | `Button(role: .destructive)` | Delete the card (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| cards-ipad-portrait | iPad | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| cards-ipad-portrait | iPad | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| cards-ipad-landscape | iPad | Columns | `NavigationSplitView` | Collections, cards, card. Two columns on an open Duo |
| cards-ipad-landscape | iPad | Collection | `NavigationLink` | Open its cards. A locked one is a `Button` that asks to unlock first. Built as `NavigationLink` in `List(selection:)` |
| cards-ipad-landscape | iPad | Collection, long press | `.contextMenu` | Prayer Time, Edit Collection, Delete Collection…. Own collections only |
| cards-ipad-landscape | iPad | Search | `.searchable` | Search cards |
| cards-ipad-landscape | iPad | Filter | `Menu` | Filter by tag. `line.3.horizontal.decrease`. Built as `Menu` of `Toggle` |
| cards-ipad-landscape | iPad | Show or Hide Confidential | `Button` | Lock or unlock. `lock` or `lock.open`. Built as `Button` in the toolbar |
| cards-ipad-landscape | iPad | Add | `Menu` | New Card, New Collection. Built as `Menu` in `ToolbarItem(placement: .topBarPinnedTrailing)` |
| cards-ipad-landscape | iPad | Card row | `NavigationLink` | Open the card. A locked one is a `Button` that asks to unlock first. Built as `NavigationLink` in a plain `List` |
| cards-ipad-landscape | iPad | Card row, swipe | `.swipeActions` | Leading: Favorite or Unfavorite. Trailing: Archive or Unarchive, and Delete |
| cards-ipad-landscape | iPad | Card row, long press | `.contextMenu` | Pray, Share, Edit, Favorite or Unfavorite, Move To…, Archive or Unarchive, Delete…. Pray is left out with no active prayers |
| cards-ipad-landscape | iPad | Pray | `Button` | Start Prayer Time for the collection. Built as `Button` in the toolbar |
| cards-ipad-landscape | iPad | Add Card | `Button` | Add a card to this collection. Built as `Button` in `ToolbarItem(placement: .topBarPinnedTrailing)` |
| cards-ipad-landscape | iPad | More | `Menu` | Select Cards, Edit Collection, Delete Collection…. `ellipsis`. For Loose Cards and system collections it is a Select Cards `Button` instead. Built as `Menu` in the toolbar |
| cards-ipad-landscape | iPad | Delete Collection | `Button(role: .destructive)` | Delete the collection (DESTRUCTIVE). Confirm step: today's `deleteCollectionDialog`, after the owner check for a protected one |
| cards-ipad-landscape | iPad | Delete a card | `Button(role: .destructive)` | Delete the card (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| cards-ipad-landscape | iPad | Pray | `Button` | Start Prayer Time for this card. Full width, pinned in `.safeAreaBar(edge: .bottom)`. Built as `Button` with `.buttonStyle(.glassProminent)` and `.controlSize(.large)` |
| cards-ipad-landscape | iPad | Share | `ShareLink` | Share the card. Built as `ShareLink` in the toolbar |
| cards-ipad-landscape | iPad | Edit | `Button` | Open the card editor. Built as `Button` in the toolbar |
| cards-ipad-landscape | iPad | New Prayer | `Button` | Add a prayer to this card. Built as `Button` in `ToolbarItem(placement: .topBarPinnedTrailing)` |
| cards-ipad-landscape | iPad | More | `Menu` | Favorite or Unfavorite, Move To…, Archive or Unarchive, Delete…. `ellipsis`. Built as `Menu` in the toolbar |
| cards-ipad-landscape | iPad | Prayer row | `NavigationLink` | Open the prayer |
| cards-ipad-landscape | iPad | Answered | `Button` | Show or hide answered prayers, as the card’s last line |
| cards-ipad-landscape | iPad | Search | `.searchable` | Search this card's prayers |
| cards-ipad-landscape | iPad | Delete the card | `Button(role: .destructive)` | Delete the card (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| cards-ipad-landscape | iPad | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| cards-ipad-landscape | iPad | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| cards-duo-open-wide | iPhone Duo | Columns | `NavigationSplitView` | Collections, cards, card. Two columns on an open Duo |
| cards-duo-open-wide | iPhone Duo | Collection | `NavigationLink` | Open its cards. A locked one is a `Button` that asks to unlock first. Built as `NavigationLink` in `List(selection:)` |
| cards-duo-open-wide | iPhone Duo | Collection, long press | `.contextMenu` | Prayer Time, Edit Collection, Delete Collection…. Own collections only |
| cards-duo-open-wide | iPhone Duo | Search | `.searchable` | Search cards |
| cards-duo-open-wide | iPhone Duo | Filter | `Menu` | Filter by tag. `line.3.horizontal.decrease`. Built as `Menu` of `Toggle` |
| cards-duo-open-wide | iPhone Duo | Show or Hide Confidential | `Button` | Lock or unlock. `lock` or `lock.open`. Built as `Button` in the toolbar |
| cards-duo-open-wide | iPhone Duo | Add | `Menu` | New Card, New Collection. Built as `Menu` in `ToolbarItem(placement: .topBarPinnedTrailing)` |
| cards-duo-open-wide | iPhone Duo | Card row | `NavigationLink` | Open the card. A locked one is a `Button` that asks to unlock first. Built as `NavigationLink` in a plain `List` |
| cards-duo-open-wide | iPhone Duo | Card row, swipe | `.swipeActions` | Leading: Favorite or Unfavorite. Trailing: Archive or Unarchive, and Delete |
| cards-duo-open-wide | iPhone Duo | Card row, long press | `.contextMenu` | Pray, Share, Edit, Favorite or Unfavorite, Move To…, Archive or Unarchive, Delete…. Pray is left out with no active prayers |
| cards-duo-open-wide | iPhone Duo | Pray | `Button` | Start Prayer Time for the collection. Built as `Button` in the toolbar |
| cards-duo-open-wide | iPhone Duo | Add Card | `Button` | Add a card to this collection. Built as `Button` in `ToolbarItem(placement: .topBarPinnedTrailing)` |
| cards-duo-open-wide | iPhone Duo | More | `Menu` | Select Cards, Edit Collection, Delete Collection…. `ellipsis`. For Loose Cards and system collections it is a Select Cards `Button` instead. Built as `Menu` in the toolbar |
| cards-duo-open-wide | iPhone Duo | Delete Collection | `Button(role: .destructive)` | Delete the collection (DESTRUCTIVE). Confirm step: today's `deleteCollectionDialog`, after the owner check for a protected one |
| cards-duo-open-wide | iPhone Duo | Delete a card | `Button(role: .destructive)` | Delete the card (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| cards-duo-open-wide | iPhone Duo | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| cards-duo-open-wide | iPhone Duo | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| cards-duo-open-wide-card | iPhone Duo | Columns | `NavigationSplitView` | Collections, cards, card. Two columns on an open Duo |
| cards-duo-open-wide-card | iPhone Duo | Collection | `NavigationLink` | Open its cards. A locked one is a `Button` that asks to unlock first. Built as `NavigationLink` in `List(selection:)` |
| cards-duo-open-wide-card | iPhone Duo | Collection, long press | `.contextMenu` | Prayer Time, Edit Collection, Delete Collection…. Own collections only |
| cards-duo-open-wide-card | iPhone Duo | Search | `.searchable` | Search cards |
| cards-duo-open-wide-card | iPhone Duo | Filter | `Menu` | Filter by tag. `line.3.horizontal.decrease`. Built as `Menu` of `Toggle` |
| cards-duo-open-wide-card | iPhone Duo | Show or Hide Confidential | `Button` | Lock or unlock. `lock` or `lock.open`. Built as `Button` in the toolbar |
| cards-duo-open-wide-card | iPhone Duo | Add | `Menu` | New Card, New Collection. Built as `Menu` in `ToolbarItem(placement: .topBarPinnedTrailing)` |
| cards-duo-open-wide-card | iPhone Duo | Card row | `NavigationLink` | Open the card. A locked one is a `Button` that asks to unlock first. Built as `NavigationLink` in a plain `List` |
| cards-duo-open-wide-card | iPhone Duo | Card row, swipe | `.swipeActions` | Leading: Favorite or Unfavorite. Trailing: Archive or Unarchive, and Delete |
| cards-duo-open-wide-card | iPhone Duo | Card row, long press | `.contextMenu` | Pray, Share, Edit, Favorite or Unfavorite, Move To…, Archive or Unarchive, Delete…. Pray is left out with no active prayers |
| cards-duo-open-wide-card | iPhone Duo | Pray | `Button` | Start Prayer Time for the collection. Built as `Button` in the toolbar |
| cards-duo-open-wide-card | iPhone Duo | Add Card | `Button` | Add a card to this collection. Built as `Button` in `ToolbarItem(placement: .topBarPinnedTrailing)` |
| cards-duo-open-wide-card | iPhone Duo | More | `Menu` | Select Cards, Edit Collection, Delete Collection…. `ellipsis`. For Loose Cards and system collections it is a Select Cards `Button` instead. Built as `Menu` in the toolbar |
| cards-duo-open-wide-card | iPhone Duo | Delete Collection | `Button(role: .destructive)` | Delete the collection (DESTRUCTIVE). Confirm step: today's `deleteCollectionDialog`, after the owner check for a protected one |
| cards-duo-open-wide-card | iPhone Duo | Delete a card | `Button(role: .destructive)` | Delete the card (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| cards-duo-open-wide-card | iPhone Duo | Pray | `Button` | Start Prayer Time for this card. Full width, pinned in `.safeAreaBar(edge: .bottom)`. Built as `Button` with `.buttonStyle(.glassProminent)` and `.controlSize(.large)` |
| cards-duo-open-wide-card | iPhone Duo | Share | `ShareLink` | Share the card. Built as `ShareLink` in the toolbar |
| cards-duo-open-wide-card | iPhone Duo | Edit | `Button` | Open the card editor. Built as `Button` in the toolbar |
| cards-duo-open-wide-card | iPhone Duo | New Prayer | `Button` | Add a prayer to this card. Built as `Button` in `ToolbarItem(placement: .topBarPinnedTrailing)` |
| cards-duo-open-wide-card | iPhone Duo | More | `Menu` | Favorite or Unfavorite, Move To…, Archive or Unarchive, Delete…. `ellipsis`. Built as `Menu` in the toolbar |
| cards-duo-open-wide-card | iPhone Duo | Prayer row | `NavigationLink` | Open the prayer |
| cards-duo-open-wide-card | iPhone Duo | Answered | `Button` | Show or hide answered prayers, as the card’s last line |
| cards-duo-open-wide-card | iPhone Duo | Search | `.searchable` | Search this card's prayers |
| cards-duo-open-wide-card | iPhone Duo | Delete the card | `Button(role: .destructive)` | Delete the card (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| cards-duo-open-wide-card | iPhone Duo | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| cards-duo-open-wide-card | iPhone Duo | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| cards-duo-open-tall | iPhone Duo | Columns | `NavigationSplitView` | Collections, cards, card. Two columns on an open Duo |
| cards-duo-open-tall | iPhone Duo | Collection | `NavigationLink` | Open its cards. A locked one is a `Button` that asks to unlock first. Built as `NavigationLink` in `List(selection:)` |
| cards-duo-open-tall | iPhone Duo | Collection, long press | `.contextMenu` | Prayer Time, Edit Collection, Delete Collection…. Own collections only |
| cards-duo-open-tall | iPhone Duo | Search | `.searchable` | Search cards |
| cards-duo-open-tall | iPhone Duo | Filter | `Menu` | Filter by tag. `line.3.horizontal.decrease`. Built as `Menu` of `Toggle` |
| cards-duo-open-tall | iPhone Duo | Show or Hide Confidential | `Button` | Lock or unlock. `lock` or `lock.open`. Built as `Button` in the toolbar |
| cards-duo-open-tall | iPhone Duo | Add | `Menu` | New Card, New Collection. Built as `Menu` in `ToolbarItem(placement: .topBarPinnedTrailing)` |
| cards-duo-open-tall | iPhone Duo | Card row | `NavigationLink` | Open the card. A locked one is a `Button` that asks to unlock first. Built as `NavigationLink` in a plain `List` |
| cards-duo-open-tall | iPhone Duo | Card row, swipe | `.swipeActions` | Leading: Favorite or Unfavorite. Trailing: Archive or Unarchive, and Delete |
| cards-duo-open-tall | iPhone Duo | Card row, long press | `.contextMenu` | Pray, Share, Edit, Favorite or Unfavorite, Move To…, Archive or Unarchive, Delete…. Pray is left out with no active prayers |
| cards-duo-open-tall | iPhone Duo | Pray | `Button` | Start Prayer Time for the collection. Built as `Button` in the toolbar |
| cards-duo-open-tall | iPhone Duo | Add Card | `Button` | Add a card to this collection. Built as `Button` in `ToolbarItem(placement: .topBarPinnedTrailing)` |
| cards-duo-open-tall | iPhone Duo | More | `Menu` | Select Cards, Edit Collection, Delete Collection…. `ellipsis`. For Loose Cards and system collections it is a Select Cards `Button` instead. Built as `Menu` in the toolbar |
| cards-duo-open-tall | iPhone Duo | Delete Collection | `Button(role: .destructive)` | Delete the collection (DESTRUCTIVE). Confirm step: today's `deleteCollectionDialog`, after the owner check for a protected one |
| cards-duo-open-tall | iPhone Duo | Delete a card | `Button(role: .destructive)` | Delete the card (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| cards-duo-open-tall | iPhone Duo | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| cards-duo-open-tall | iPhone Duo | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| cards-duo-half-folded-tall | iPhone Duo | Columns | `NavigationSplitView` | Collections, cards, card. Two columns on an open Duo |
| cards-duo-half-folded-tall | iPhone Duo | Collection | `NavigationLink` | Open its cards. A locked one is a `Button` that asks to unlock first. Built as `NavigationLink` in `List(selection:)` |
| cards-duo-half-folded-tall | iPhone Duo | Collection, long press | `.contextMenu` | Prayer Time, Edit Collection, Delete Collection…. Own collections only |
| cards-duo-half-folded-tall | iPhone Duo | Search | `.searchable` | Search cards |
| cards-duo-half-folded-tall | iPhone Duo | Filter | `Menu` | Filter by tag. `line.3.horizontal.decrease`. Built as `Menu` of `Toggle` |
| cards-duo-half-folded-tall | iPhone Duo | Show or Hide Confidential | `Button` | Lock or unlock. `lock` or `lock.open`. Built as `Button` in the toolbar |
| cards-duo-half-folded-tall | iPhone Duo | Add | `Menu` | New Card, New Collection. Built as `Menu` in `ToolbarItem(placement: .topBarPinnedTrailing)` |
| cards-duo-half-folded-tall | iPhone Duo | Card row | `NavigationLink` | Open the card. A locked one is a `Button` that asks to unlock first. Built as `NavigationLink` in a plain `List` |
| cards-duo-half-folded-tall | iPhone Duo | Card row, swipe | `.swipeActions` | Leading: Favorite or Unfavorite. Trailing: Archive or Unarchive, and Delete |
| cards-duo-half-folded-tall | iPhone Duo | Card row, long press | `.contextMenu` | Pray, Share, Edit, Favorite or Unfavorite, Move To…, Archive or Unarchive, Delete…. Pray is left out with no active prayers |
| cards-duo-half-folded-tall | iPhone Duo | Pray | `Button` | Start Prayer Time for the collection. Built as `Button` in the toolbar |
| cards-duo-half-folded-tall | iPhone Duo | Add Card | `Button` | Add a card to this collection. Built as `Button` in `ToolbarItem(placement: .topBarPinnedTrailing)` |
| cards-duo-half-folded-tall | iPhone Duo | More | `Menu` | Select Cards, Edit Collection, Delete Collection…. `ellipsis`. For Loose Cards and system collections it is a Select Cards `Button` instead. Built as `Menu` in the toolbar |
| cards-duo-half-folded-tall | iPhone Duo | Delete Collection | `Button(role: .destructive)` | Delete the collection (DESTRUCTIVE). Confirm step: today's `deleteCollectionDialog`, after the owner check for a protected one |
| cards-duo-half-folded-tall | iPhone Duo | Delete a card | `Button(role: .destructive)` | Delete the card (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| cards-duo-half-folded-tall | iPhone Duo | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| cards-duo-half-folded-tall | iPhone Duo | Index card | custom: IndexCard, asked: "center around the index card vibe" | Draws the paper, border and rules behind standard `List` rows |
| prayers-duo-open-wide | iPhone Duo | New Prayer | `Button` | Add a prayer. Never in overflow. Built as `Button` in `ToolbarItem(placement: .topBarPinnedTrailing)` |
| prayers-duo-open-wide | iPhone Duo | Prayer Time | `Button` | Open the Prayer Time dialog. Built as `Button` in `ToolbarItem` with `.visibilityPriority(.high)` |
| prayers-duo-open-wide | iPhone Duo | More | `ToolbarOverflowMenu` | Filter, Show or Hide Confidential |
| prayers-duo-open-wide | iPhone Duo | Active, Answered or All | `Picker` | Choose the list. Built as `Picker` with `.pickerStyle(.segmented)` |
| prayers-duo-open-wide | iPhone Duo | Prayer row | `NavigationLink` | Open the prayer. Built as `NavigationLink` in `List(selection:)` |
| prayers-duo-open-wide | iPhone Duo | Share | `ShareLink` | Share the open prayer |
| prayers-duo-open-wide | iPhone Duo | Edit | `Button` | Edit the open prayer |
| prayers-duo-open-wide | iPhone Duo | Card | `NavigationLink` | Open the prayer's card |
| prayers-duo-open-wide | iPhone Duo | Mark Answered | `Button` | Mark the open prayer answered |
| prayers-duo-open-wide | iPhone Duo | Delete Prayer | `Button(role: .destructive)` | Delete the prayer (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| prayers-duo-open-wide | iPhone Duo | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| tags-list-iphone | iPhone | Tag | `NavigationLink` | Open the tag’s prayers |
| tags-list-iphone | iPhone | Tag, swipe | `.swipeActions` | Edit, Delete. System tags have no Delete |
| tags-list-iphone | iPhone | Tag, long press | `.contextMenu` | Edit, Delete |
| tags-list-iphone | iPhone | New Tag | `Button` | Open the tag editor. Built as `Button` in the toolbar |
| tags-list-iphone | iPhone | Delete | `Button(role: .destructive)` | Delete the tag (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| tags-list-iphone | iPhone | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| tags-list-iphone-accessibility-text | iPhone | Tag | `NavigationLink` | Open the tag’s prayers |
| tags-list-iphone-accessibility-text | iPhone | Tag, swipe | `.swipeActions` | Edit, Delete. System tags have no Delete |
| tags-list-iphone-accessibility-text | iPhone | Tag, long press | `.contextMenu` | Edit, Delete |
| tags-list-iphone-accessibility-text | iPhone | New Tag | `Button` | Open the tag editor. Built as `Button` in the toolbar |
| tags-list-iphone-accessibility-text | iPhone | Delete | `Button(role: .destructive)` | Delete the tag (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| tags-list-iphone-accessibility-text | iPhone | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| tags-tag-iphone | iPhone | Active, Answered or All | `Picker` | Choose the list. Built as `Picker` with `.pickerStyle(.segmented)` |
| tags-tag-iphone | iPhone | Prayer | `NavigationLink` | Open the prayer |
| tags-tag-iphone | iPhone | Edit | `Button` | Open Edit Tag. Built as `Button` in the toolbar |
| tags-tag-iphone | iPhone | More | `Menu` | Delete Tag. Built as `Menu` in the toolbar |
| tags-tag-iphone | iPhone | Search | `.searchable` | Search the tag’s prayers |
| tags-tag-iphone | iPhone | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| tags-edit-iphone | iPhone | Close | `Button(role: .close)` | Close without saving, with today’s check for unsaved changes |
| tags-edit-iphone | iPhone | Save | `Button(role: .confirm)` | Save and close |
| tags-edit-iphone | iPhone | Name | `TextField` | Rename the tag |
| tags-edit-iphone | iPhone | Color | `Button` | Choose a color. One per swatch, 44 by 44 pt |
| tags-edit-iphone | iPhone | Custom color | `ColorPicker` | Choose any color |
| tags-edit-iphone | iPhone | Delete Tag | `Button(role: .destructive)` | Delete the tag (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| tags-delete-iphone | iPhone | Tag | `NavigationLink` | Open the tag’s prayers |
| tags-delete-iphone | iPhone | Tag, swipe | `.swipeActions` | Edit, Delete. System tags have no Delete |
| tags-delete-iphone | iPhone | Tag, long press | `.contextMenu` | Edit, Delete |
| tags-delete-iphone | iPhone | New Tag | `Button` | Open the tag editor. Built as `Button` in the toolbar |
| tags-delete-iphone | iPhone | Delete | `Button(role: .destructive)` | Delete the tag (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| tags-delete-iphone | iPhone | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| tags-new-prayer-iphone | iPhone | Close | `Button(role: .close)` | Close without saving, with today’s check for unsaved changes |
| tags-new-prayer-iphone | iPhone | Save | `Button(role: .confirm)` | Save and close |
| tags-new-prayer-iphone | iPhone | Tags | `NavigationLink` | Open the tag picker |
| tags-new-prayer-iphone | iPhone | Save and Add Another | `Button` | Save and start another prayer |
| tags-new-prayer-iphone | iPhone | Remind Me | `Toggle` | Turn the reminder on or off |
| tags-new-prayer-iphone | iPhone | Answered | `Toggle` | Mark the prayer answered or active |
| tags-new-prayer-iphone | iPhone | Card | `NavigationLink` | Choose the card |
| tags-picker-iphone | iPhone | Tag | `Button` | Add or remove the tag. The name uses the primary text color |
| tags-picker-iphone | iPhone | Search or create | `.searchable` | Find a tag or create one |
| tags-on-prayer-iphone | iPhone | Tag | `Button` with `.buttonStyle(.plain)` | Open that tag’s prayers in the current tab, with Back to the prayer. It appends the route, because several `NavigationLink`s in one `List` row act as the whole row. The touch area is at least 44 pt tall and never overlaps its neighbors', and the drawn tag can stay smaller |
| tags-on-prayer-iphone | iPhone | Card | `NavigationLink` | Open the card |
| tags-on-prayer-iphone | iPhone | Share | `ShareLink` | Share the prayer |
| tags-on-prayer-iphone | iPhone | Edit | `Button` | Edit the prayer |
| tags-on-prayer-iphone | iPhone | Mark Answered | `Button` | Mark the prayer answered |
| tags-on-prayer-iphone | iPhone | Delete Prayer | `Button(role: .destructive)` | Delete the prayer (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| tags-on-prayer-iphone | iPhone | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| tags-on-prayer-yellow-iphone | iPhone | Tag | `Button` with `.buttonStyle(.plain)` | Open that tag’s prayers in the current tab, with Back to the prayer. It appends the route, because several `NavigationLink`s in one `List` row act as the whole row. The touch area is at least 44 pt tall and never overlaps its neighbors', and the drawn tag can stay smaller |
| tags-on-prayer-yellow-iphone | iPhone | Card | `NavigationLink` | Open the card |
| tags-on-prayer-yellow-iphone | iPhone | Share | `ShareLink` | Share the prayer |
| tags-on-prayer-yellow-iphone | iPhone | Edit | `Button` | Edit the prayer |
| tags-on-prayer-yellow-iphone | iPhone | Mark Answered | `Button` | Mark the prayer answered |
| tags-on-prayer-yellow-iphone | iPhone | Delete Prayer | `Button(role: .destructive)` | Delete the prayer (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| tags-on-prayer-yellow-iphone | iPhone | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| tags-on-prayer-yellow-iphone-dark | iPhone | Tag | `Button` with `.buttonStyle(.plain)` | Open that tag’s prayers in the current tab, with Back to the prayer. It appends the route, because several `NavigationLink`s in one `List` row act as the whole row. The touch area is at least 44 pt tall and never overlaps its neighbors', and the drawn tag can stay smaller |
| tags-on-prayer-yellow-iphone-dark | iPhone | Card | `NavigationLink` | Open the card |
| tags-on-prayer-yellow-iphone-dark | iPhone | Share | `ShareLink` | Share the prayer |
| tags-on-prayer-yellow-iphone-dark | iPhone | Edit | `Button` | Edit the prayer |
| tags-on-prayer-yellow-iphone-dark | iPhone | Mark Answered | `Button` | Mark the prayer answered |
| tags-on-prayer-yellow-iphone-dark | iPhone | Delete Prayer | `Button(role: .destructive)` | Delete the prayer (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| tags-on-prayer-yellow-iphone-dark | iPhone | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| tags-on-prayer-yellow-iphone-accessibility-text | iPhone | Tag | `Button` with `.buttonStyle(.plain)` | Open that tag’s prayers in the current tab, with Back to the prayer. It appends the route, because several `NavigationLink`s in one `List` row act as the whole row. The touch area is at least 44 pt tall and never overlaps its neighbors', and the drawn tag can stay smaller |
| tags-on-prayer-yellow-iphone-accessibility-text | iPhone | Card | `NavigationLink` | Open the card |
| tags-on-prayer-yellow-iphone-accessibility-text | iPhone | Share | `ShareLink` | Share the prayer |
| tags-on-prayer-yellow-iphone-accessibility-text | iPhone | Edit | `Button` | Edit the prayer |
| tags-on-prayer-yellow-iphone-accessibility-text | iPhone | Mark Answered | `Button` | Mark the prayer answered |
| tags-on-prayer-yellow-iphone-accessibility-text | iPhone | Delete Prayer | `Button(role: .destructive)` | Delete the prayer (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| tags-on-prayer-yellow-iphone-accessibility-text | iPhone | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| tags-edit-yellow-iphone | iPhone | Close | `Button(role: .close)` | Close without saving, with today’s check for unsaved changes |
| tags-edit-yellow-iphone | iPhone | Save | `Button(role: .confirm)` | Save and close |
| tags-edit-yellow-iphone | iPhone | Name | `TextField` | Rename the tag |
| tags-edit-yellow-iphone | iPhone | Color | `Button` | Choose a color. One per swatch, 44 by 44 pt |
| tags-edit-yellow-iphone | iPhone | Custom color | `ColorPicker` | Choose any color |
| tags-edit-yellow-iphone | iPhone | Delete Tag | `Button(role: .destructive)` | Delete the tag (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| tags-filter-iphone | iPhone | Filter | `Menu` | Filter by tag. `line.3.horizontal.decrease`. Dots are original-color images, because a menu ignores a symbol’s foreground style. Built as `Menu` of `Toggle` |
| tags-filter-iphone | iPhone | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| tags-filter-iphone-dark | iPhone | Filter | `Menu` | Filter by tag. `line.3.horizontal.decrease`. Dots are original-color images, because a menu ignores a symbol’s foreground style. Built as `Menu` of `Toggle` |
| tags-filter-iphone-dark | iPhone | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| tags-by-tags-iphone-dark | iPhone | Close | `Button(role: .close)` | Close |
| tags-by-tags-iphone-dark | iPhone | Start | `Button` | Start Prayer Time with the chosen tags |
| tags-by-tags-iphone-dark | iPhone | Tag | `Button` | Choose or clear the tag |
| tags-ipad-landscape | iPad | Columns | `NavigationSplitView` | Tags, then the tag’s prayers |
| tags-ipad-landscape | iPad | Tag | `NavigationLink` | Open the tag’s prayers |
| tags-ipad-landscape | iPad | Tag, swipe | `.swipeActions` | Edit, Delete. System tags have no Delete |
| tags-ipad-landscape | iPad | Tag, long press | `.contextMenu` | Edit, Delete |
| tags-ipad-landscape | iPad | New Tag | `Button` | Open the tag editor. Built as `Button` in the toolbar |
| tags-ipad-landscape | iPad | Delete | `Button(role: .destructive)` | Delete the tag (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| tags-ipad-landscape | iPad | Active, Answered or All | `Picker` | Choose the list. Built as `Picker` with `.pickerStyle(.segmented)` |
| tags-ipad-landscape | iPad | Prayer | `NavigationLink` | Open the prayer |
| tags-ipad-landscape | iPad | Edit | `Button` | Open Edit Tag. Built as `Button` in the toolbar |
| tags-ipad-landscape | iPad | More | `Menu` | Delete Tag. Built as `Menu` in the toolbar |
| tags-ipad-landscape | iPad | Search | `.searchable` | Search the tag’s prayers |
| tags-ipad-landscape | iPad | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| tags-duo-open-wide | iPhone Duo | Columns | `NavigationSplitView` | Tags, then the tag’s prayers |
| tags-duo-open-wide | iPhone Duo | Tag | `NavigationLink` | Open the tag’s prayers |
| tags-duo-open-wide | iPhone Duo | Tag, swipe | `.swipeActions` | Edit, Delete. System tags have no Delete |
| tags-duo-open-wide | iPhone Duo | Tag, long press | `.contextMenu` | Edit, Delete |
| tags-duo-open-wide | iPhone Duo | New Tag | `Button` | Open the tag editor. Built as `Button` in the toolbar |
| tags-duo-open-wide | iPhone Duo | Delete | `Button(role: .destructive)` | Delete the tag (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| tags-duo-open-wide | iPhone Duo | Active, Answered or All | `Picker` | Choose the list. Built as `Picker` with `.pickerStyle(.segmented)` |
| tags-duo-open-wide | iPhone Duo | Prayer | `NavigationLink` | Open the prayer |
| tags-duo-open-wide | iPhone Duo | Edit | `Button` | Open Edit Tag. Built as `Button` in the toolbar |
| tags-duo-open-wide | iPhone Duo | More | `Menu` | Delete Tag. Built as `Menu` in the toolbar |
| tags-duo-open-wide | iPhone Duo | Search | `.searchable` | Search the tag’s prayers |
| tags-duo-open-wide | iPhone Duo | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| tags-duo-closed | iPhone Duo | Tag | `NavigationLink` | Open the tag’s prayers |
| tags-duo-closed | iPhone Duo | Tag, swipe | `.swipeActions` | Edit, Delete. System tags have no Delete |
| tags-duo-closed | iPhone Duo | Tag, long press | `.contextMenu` | Edit, Delete |
| tags-duo-closed | iPhone Duo | New Tag | `Button` | Open the tag editor. Built as `Button` in the toolbar |
| tags-duo-closed | iPhone Duo | Delete | `Button(role: .destructive)` | Delete the tag (DESTRUCTIVE). Confirm step: `.confirmationDialog` |
| tags-duo-closed | iPhone Duo | Switch tab | `TabView` | Change tab. The Prayers tab uses `list.bullet`. Built as `TabView` with `.tabViewStyle(.sidebarAdaptable)` |
| welcome-iphone | iPhone | Get Started | `Button` | Start the first card. Full width, in `.safeAreaBar(edge: .bottom)`. Built as `Button` with `.buttonStyle(.glassProminent)` and `.controlSize(.large)` |
| welcome-iphone | iPhone | Skip Tour | `Button` | Close the sheet. At least 44 by 44 pt. Built as `Button` with `.buttonStyle(.plain)` |
| welcome-duo-open-wide | iPhone Duo | Get Started | `Button` | Start the first card. Full width, in `.safeAreaBar(edge: .bottom)`. Built as `Button` with `.buttonStyle(.glassProminent)` and `.controlSize(.large)` |
| welcome-duo-open-wide | iPhone Duo | Skip Tour | `Button` | Close the sheet. At least 44 by 44 pt. Built as `Button` with `.buttonStyle(.plain)` |

## Pattern to mirror

The frames fix layout and words, and the app's own pattern decides navigation.

- `home-iphone`: `ios/PrayerApp/Home/HomeView.swift`
- `home-iphone-dark`: `ios/PrayerApp/Home/HomeView.swift`
- `home-iphone-accessibility-text`: `ios/PrayerApp/Home/HomeView.swift`
- `home-iphone-accessibility-text-dark`: `ios/PrayerApp/Home/HomeView.swift`
- `home-iphone-accessibility-text-scrolled`: `ios/PrayerApp/Home/HomeView.swift`
- `home-ipad-portrait`: `ios/PrayerApp/Home/HomeView.swift`
- `home-ipad-landscape`: `ios/PrayerApp/Home/HomeView.swift`
- `home-duo-closed`: `ios/PrayerApp/Home/HomeView.swift`
- `home-duo-open-wide`: `ios/PrayerApp/Home/HomeView.swift`
- `home-duo-open-tall`: `ios/PrayerApp/Home/HomeView.swift`
- `home-duo-half-folded-wide`: `ios/PrayerApp/Home/HomeView.swift`
- `home-duo-half-folded-tall`: `ios/PrayerApp/Home/HomeView.swift`
- `cards-collections-iphone`: `ios/PrayerApp/Cards/CardsView.swift`
- `cards-collection-iphone`: `ios/PrayerApp/Cards/CollectionCardsView.swift`
- `cards-collection-iphone-dark`: `ios/PrayerApp/Cards/CollectionCardsView.swift`
- `cards-collection-iphone-more-menu`: `ios/PrayerApp/Cards/CollectionCardsView.swift`
- `cards-collection-iphone-select`: `ios/PrayerApp/Cards/CollectionCardsView.swift`
- `cards-collection-iphone-accessibility-text`: `ios/PrayerApp/Cards/CollectionCardsView.swift`
- `cards-collection-iphone-accessibility-text-dark`: `ios/PrayerApp/Cards/CollectionCardsView.swift`
- `cards-card-iphone`: `ios/PrayerApp/Cards/CardDetailView.swift`
- `cards-card-iphone-dark`: `ios/PrayerApp/Cards/CardDetailView.swift`
- `cards-card-iphone-accessibility-text`: `ios/PrayerApp/Cards/CardDetailView.swift`
- `cards-card-iphone-accessibility-text-dark`: `ios/PrayerApp/Cards/CardDetailView.swift`
- `cards-card-iphone-15-prayers`: `ios/PrayerApp/Cards/CardDetailView.swift`
- `cards-card-iphone-15-prayers-scrolled`: `ios/PrayerApp/Cards/CardDetailView.swift`
- `cards-card-iphone-15-prayers-accessibility-text-dark`: `ios/PrayerApp/Cards/CardDetailView.swift`
- `cards-collection-duo-closed`: `ios/PrayerApp/Cards/CollectionCardsView.swift`
- `cards-card-duo-closed`: `ios/PrayerApp/Cards/CardDetailView.swift`
- `cards-ipad-portrait`: `ios/PrayerApp/Cards/CardsView.swift`
- `cards-ipad-landscape`: `ios/PrayerApp/Cards/CardsView.swift`
- `cards-duo-open-wide`: `ios/PrayerApp/Cards/CardsView.swift`
- `cards-duo-open-wide-card`: `ios/PrayerApp/Cards/CardsView.swift`
- `cards-duo-open-tall`: `ios/PrayerApp/Cards/CardsView.swift`
- `cards-duo-half-folded-tall`: `ios/PrayerApp/Cards/CardsView.swift`
- `prayers-duo-open-wide`: `ios/PrayerApp/Prayers/PrayersView.swift`
- `tags-list-iphone`: `ios/PrayerApp/Tags/TagsView.swift`
- `tags-list-iphone-accessibility-text`: `ios/PrayerApp/Tags/TagsView.swift`
- `tags-tag-iphone`: `ios/PrayerApp/Tags/TagPrayersView.swift`
- `tags-edit-iphone`: `ios/PrayerApp/Tags/TagEditorView.swift`
- `tags-delete-iphone`: `ios/PrayerApp/Tags/TagsView.swift`
- `tags-new-prayer-iphone`: `ios/PrayerApp/Prayers/PrayerEditorView.swift`
- `tags-picker-iphone`: `ios/PrayerApp/Tags/TagPickerView.swift`
- `tags-on-prayer-iphone`: `ios/PrayerApp/Prayers/PrayerDetailView.swift`
- `tags-on-prayer-yellow-iphone`: `ios/PrayerApp/Prayers/PrayerDetailView.swift`
- `tags-on-prayer-yellow-iphone-dark`: `ios/PrayerApp/Prayers/PrayerDetailView.swift`
- `tags-on-prayer-yellow-iphone-accessibility-text`: `ios/PrayerApp/Prayers/PrayerDetailView.swift`
- `tags-edit-yellow-iphone`: `ios/PrayerApp/Tags/TagEditorView.swift`
- `tags-filter-iphone`: `ios/PrayerApp/Tags/TagFilterMenu.swift`
- `tags-filter-iphone-dark`: `ios/PrayerApp/Tags/TagFilterMenu.swift`
- `tags-by-tags-iphone-dark`: `ios/PrayerApp/PrayerTime/ChooseTagsSheet.swift`
- `tags-ipad-landscape`: `ios/PrayerApp/Tags/TagsView.swift`
- `tags-duo-open-wide`: `ios/PrayerApp/Tags/TagsView.swift`
- `tags-duo-closed`: `ios/PrayerApp/Tags/TagsView.swift`
- `welcome-iphone`: `ios/PrayerApp/Onboarding/WelcomeSheet.swift`
- `welcome-duo-open-wide`: `ios/PrayerApp/Onboarding/WelcomeSheet.swift`

## Gap resolutions

| Question | Resolution |
|---|---|
| Is the expanding card tile (`CardTile`) kept, or aligned to the framework | answered: align to SwiftUI `List` rows with `NavigationLink` (Ken, 2026-12-25) |
| How the card look keeps the system's row behavior | A plain `List` with `.scrollContentBackground(.hidden)` and the paper and rules in `listRowBackground`, so swipe actions, selection and VoiceOver stay the system's. Built and run on Dev iPhone and Dev iPad |
| Measures | Card 16 pt from the screen edge, text 18 pt inside it and 10 pt at accessibility sizes. Rows 11 pt above and below, 8 pt in collection cards. 14 pt between cards. Stack sheets inset 6 and 12 pt, each 6 pt lower, not tilted |
| Text styles | Opened card and Home card name `title2` bold, card name in a collection `title3` bold, lines `body`, date and collection `subheadline` |
| Fade above Pray and the tab bar | A 28 pt gradient from clear to the page color, then solid page color to the bottom edge. `.scrollEdgeEffectStyle(.hard)` still let the largest text show through the tab bar on Dev iPhone |
| Reading width | 600 pt at most |
| What picks the layout | Compact width is one column. Regular width with room for two 400 pt columns, or a Duo held wide, is two. Cards on an open Duo held tall is also two, 280 pt of collections beside 390 pt of cards. Otherwise one. Read the view's size, never the device or orientation |
| Where a Duo splits | At the fold with a 40 pt gutter, flat or half folded, so nothing moves on folding. Read the fold with `reservedRegions(kind: .division, options: .includeInactive)`, which also returns it when the Duo is flat (Apple, `ReservedRegion.QueryOptions`, iOS 27.1) |
| Half folded and held tall | Each side of the fold scrolls on its own, because a card must not cross it. The other tabs follow the same rule: list above, open item below |
| A selected card | Tinted paper with the same border and rules |
| A card whose prayers are all answered | Shows 0 and “No active prayers” in place of “No prayers yet” |
| VoiceOver on a card in a collection | One element: name, favorite, count, then the previewed prayers. A locked card says only that it is protected. Rules, borders and stack sheets are hidden |
| Hidden cards while confidential cards are shown | Keep today's `eye.slash` symbol beside the name |
| Search and tag filter results | Keep today's compact rows grouped by collection |
| The Quick Add card | Leaves out Edit, Favorite, Archive and Delete. Its row still opens and Pray still works |
| iOS 26 | `.topBarPinnedTrailing`, `ToolbarOverflowMenu` and `.visibilityPriority` need iOS 27. iOS 26 keeps `.topBarTrailing` |
| Which collection opens first | The first unlocked row in the order shown. With none unlocked, “Select a Collection” |
| Which card opens first on iPad | None. The card column says “Select a Prayer Card” until one is tapped |
| Columns on iPad with the tab sidebar open | The collections column hides, so there are never more than three |
| Folding after unfolding | With no tap while open, back to the list. Otherwise the collection, card, tag or prayer that was open |
| Why By Tags has no dot for some tags | `ScopeOptionRow` draws a dot only when the option has a color, and a tag without a saved color has none. `tagOptions()` passes the default color, so collections, which have no dot, do not change |
| Sheet size on an open Duo | Fits one side of the fold, 440 pt wide at most. `.presentationPlacement(.trailing)` puts it on the trailing side (iOS 27), only when the window has a fold that runs top to bottom. iPhone and iPad keep `.automatic`. unverified: the exact width the system gives, to check on Dev Duo in the build |
| What a tag's number counts | The active prayers its page opens to: `PrayerStore.prayers(segment: .active, tagIds:, isSessionUnlocked:)`, everywhere a tag shows a number. Today `TagStore.tags` also counts answered prayers and, while locked, prayers on locked cards that its list leaves out. A tag with none shows 0 and stays in the list |
| Text on a tag | Black or white, whichever has more contrast with the tag's color. `PrayerDetailModel.prefersDarkText(onTagHex:)` already does this. The lowest result for any color is 4.58:1, so presets and custom colors all meet 4.5:1. The checkmark in `TagEditorView` is always white today, 1.54:1 on yellow, and takes the same rule |
| Tapping a tag from any tab | A prayer's page also opens from Home, Cards and Prayers, and only `TagsRoute` has `tagPrayers(id:)` today. Each tab's stack gets the route, so Back returns to the prayer. On a split layout it opens on the side that showed the prayer |
| Contrast of Skip Tour | Bold, because the light accent on the page color measures 4.40:1, under the 4.5:1 for regular text and over the 3:1 for bold |

## Copy

| Screen | Old | New |
|---|---|---|
| home-iphone | Overdue | It’s Been a While |
| cards-collections-iphone | Cards | Collections |
| cards-collection-iphone | Add Prayer | New Prayer |
| tags-delete-iphone | It will be removed from all prayer requests. | It will be removed from all prayers. |
