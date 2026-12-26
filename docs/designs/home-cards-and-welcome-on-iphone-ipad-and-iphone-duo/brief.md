# Home, Cards and Welcome on iPhone, iPad and iPhone Duo

The index card look for Home and the Cards tab, a redesign of the Cards flow, fixes to the tag screens, and layout fixes to Welcome, in the native iOS app: `ios/PrayerApp/Home/HomeView.swift`, `ios/PrayerApp/Cards/CardsView.swift`, `ios/PrayerApp/Tags/`, `ios/PrayerApp/Onboarding/WelcomeSheet.swift`. Part of 2.0.0, epic #441, release blockers 12, 13, 15 and 18. Native SwiftUI, minimum iOS 26.0. The Android app is out of scope.

## Goal

The app looks like the 3x5 index cards it holds, and each screen uses the display it is on. iPhone Duo is first-class, with the same level of tailoring as iPhone and iPad (Ken, 2026-12-25).

## Today

- Home has four gray tiles with four different heights. On iPad and an open Duo they sit in one row, and most of the screen is empty. On a half folded Duo a tile crosses the fold.
- Cards on iPad and on an open Duo opens on "Select a Collection" and "Select a Prayer Card", with the collections list hidden. Unfolding a Duo makes the collections disappear.
- A card in a collection expands in place and has two arrows. Share and Edit sit behind More on the card's page, Archive asks first in some places and not in others, and Manage Collections is a second list of the same collections.
- The filter menu draws every tag dot black. By Tags draws no dot for a tag with no saved color. The delete message says "prayer requests".
- The Welcome sheet is centered text with a small button mid-screen. On an open Duo, New Prayer falls into the overflow menu.

## Requirements: the index card

Ken approved this look on 2026-12-25.

- One shared card view draws every card: paper, a 1 pt border, 8 pt corners, a 2 pt red rule under the header, a 1 pt blue rule between lines and none under the last line. No shadow.
- Colors, light then dark: page `EBE4D3`, `12110B`. Paper `FFFDF5`, `322C1F`. Cards underneath `F6F0DF`, `3D3626`. Red `CF5A52`, `E58279`. Blue `A9C4DC`, `6F8BA3`. Border `CFC5AC`, `5A5140`. Accent `5A6E4B`, `9DB58A`. Secondary text `5F5A4C`, `C4BCA8`. Star `9A6F00`, `E3B94A`. Text on the accent is white, then black.
- A stack, two sheets showing underneath, is drawn only where there is a real stack: the Today card on Home, and Prayer Time. A single card has none.
- The card look is for Home, prayer cards and Prayer Time. Collections, Prayers, Tags, Settings and every edit screen keep the system's plain rows on the same page color.
- Text never shows through the pinned Pray button or the tab bar. The content fades into the page color above them, because the system's edge effect alone lets the largest text show through (tested on Dev iPhone, 2026-12-25).
- A card is at most 600 pt wide and is never stretched, because longer lines are harder to read.
- No card crosses the fold of a half folded Duo.
- The praying hands symbol marks only actions that start prayer: Prayer Time and Pray. It is a custom symbol, because SF Symbols has none and `hands.and.sparkles` is hand washing. The Prayers tab uses `list.bullet`. Empty states use other symbols.

## Requirements: Home

- Prayer Time is a full-width button at the top, with "Last prayed yesterday" under it. It opens the Prayer Time dialog, as Last Prayed did.
- Below it, the Today card with the date and four lines: It's Been a While, Unanswered, Active Cards and Answered on This Day. Each has a symbol, a count and an arrow, and opens its list. "It's Been a While" replaces "Overdue" here, in its list and in Settings.
- Answered on This Day is left out when there is nothing to show.
- At accessibility text sizes each count moves under its title and says what it counts: "5 prayers", "21 prayers", "6 cards", "2 prayers". The date goes below "Today". From accessibility3 the Prayer Time button has no symbol, so its words fit.
- iPad and an open Duo held wide: two columns. The leading one is the iPhone layout. The trailing one holds two more cards, It's Been a While with its prayers and Answered on This Day with its prayers. Rows open the prayer.
- A Duo card lists three prayers, then "… and {n} more prayers", which opens the full list.
- With nothing overdue, the first trailing card is Unanswered, so the column is never blank.
- An open Duo held tall: the same cards one above the other, with the first group above the fold and the second below it.
- The title lines up with the content under it. Quick Add stays in the toolbar.

## Requirements: Cards, on every size

Ken approved this flow on 2026-12-25. Apple's list is the baseline, so the expanding card tile (`CardTile`) goes away.

- The path is Collections, then the cards in a collection, then the card. The first screen is titled Collections.
- A card in a collection shows its name, the star when it is a favorite, the number of active prayers, one arrow, and its first two active prayers on one line each, cut with an ellipsis.
- With more than two active prayers a third line says "… and 1 more prayer" or "… and {n} more prayers", where n is the count minus two.
- With no prayers it says "No prayers yet". A locked card shows a lock, "Protected" and "Unlock to see prayers", and never its name, count or prayers.
- At accessibility text sizes the name wraps, "3 prayers" gets its own line, and prayers wrap instead of being cut.
- Prayers in the preview are in the same order as on the card's page. Answered prayers are not counted or previewed.
- Tapping anywhere on a card opens it. A locked card asks to unlock first, as today.
- The opened card is the same card, bigger: the name, the collection beside it when there is room and below it when there is not, "Last prayed December 3" under the name, the red rule, every active prayer on its own line, and "2 Answered" as the last line, which opens the answered prayers. The answered count appears nowhere else.
- When the header scrolls away, the card's name moves into the top bar if it fits.
- Pray is pinned at the bottom of an opened card. Its text stops growing at accessibility1, so prayers keep the screen.
- Collections toolbar: Filter, a lock button that shows or hides confidential cards, and Add.
- Collection toolbar: Pray, Add Card and More. More holds Select Cards, Edit Collection and Delete Collection…. For Loose Cards and system collections only Select Cards applies, so it is a toolbar button there and there is no More menu.
- Card toolbar: Share, Edit, New Prayer and More. More holds Favorite or Unfavorite, Move To…, Archive or Unarchive, and Delete…. The Quick Add card leaves out what it can't do.
- Long press on a card: Pray, Share, Edit, Favorite or Unfavorite, Move To…, Archive or Unarchive, Delete…. Pray is left out when the card has no active prayers, because Apple's guidance is to hide unavailable context menu items.
- Long press on a collection of the person's own: Prayer Time, Edit Collection, Delete Collection…. Prayer Time is left out when there is nothing to pray for.
- Manage Collections goes away, because every action it holds is now on the collection itself. The Collections tip no longer points to it.
- Deleting a collection keeps today's choice between unassigning and deleting its cards, and today's owner check for a protected one.
- Archive never asks first, on one card or several, because Unarchive undoes it. Delete always asks.
- The words are "New Prayer", never "Add Prayer". Filter and More use Apple's symbols with no circle.
- Select Cards works as today: tap several, then Move To…, Archive or Delete.

## Requirements: Cards on iPad and an open Duo

- They keep the split view. The first collection is selected on opening, so cards show without another tap. A locked collection is never selected automatically.
- iPad shows three columns at most, tab sidebar included: collections, cards, card.
- An open Duo held wide shows two, split at the fold: collections and cards. Tapping a card opens it on the trailing side with Back.
- Half folded and held tall, the cards of the collection scroll above the fold and the opened card sits below it. With no card open, the collections list is below.
- Unfolding a Duo on the collections list keeps that list on screen, beside the cards of the first collection. Folding returns to where the person was.

## Requirements: Tags

- Every tag dot shows the tag's color in the filter menu, as it does in the Tags tab.
- Every tag has a visible dot everywhere. A tag with no saved color uses the default color, as the Tags tab does. Each dot has a thin ring in the secondary text color, so dark colors show on dark paper and yellow shows on light paper.
- The delete message is "It will be removed from all prayers."
- Tag names in the tag picker are plain text, not accent colored, because they are choices and not links.
- Edit Tag uses the system X and checkmark.
- Tapping a tag in the Tags tab keeps opening its prayers.
- Tapping a tag on a prayer's page opens that tag's prayers, in the same tab, with Back to the prayer (Ken, 2026-12-25).
- Each tag on a prayer has a touch area at least 44 pt tall that never overlaps its neighbors', because tags are buttons. The drawn tag can stay smaller (Ken, 2026-12-25).
- A tag's number is the number of active prayers its page opens to, because the two are read together (Ken, 2026-12-25). It leaves out answered prayers and prayers hidden by the lock.
- Text on a tag, and the checkmark on a chosen color, is black or white, whichever has more contrast, so every preset and custom color meets 4.5:1 (Ken, 2026-12-25).
- iPad and an open Duo held wide: the tags on the leading side and the chosen tag's prayers on the trailing side, split at the fold on a Duo.
- At accessibility text sizes a tag's count says "4 prayers" under its name.

## Requirements: Welcome sheet

- Same words as today. App icon and title at the top, the two messages as rows aligned left, each with a symbol.
- On an open Duo held wide the whole sheet is on one side of the fold, the trailing side (Ken, 2026-12-25).
- Get Started is a full-width prominent button pinned to the bottom of the sheet. Skip Tour sits under it with a target of at least 44 by 44 pt.

## Requirements: toolbars

- New Prayer in Prayers and Add in Cards are visible, not in overflow, in every Duo state. Less frequent actions go to overflow first.

## Rules for every screen

- Standard SwiftUI controls and system fonts at Dynamic Type sizes. Every control at least 44 by 44 pt.
- The word is "prayer", never "request".
- Folding, unfolding and rotating keep selection and scroll position.

## Devices and states to draw

- Home: iPhone light, dark, and at the largest accessibility text size in light, dark and scrolled. iPad portrait and landscape. Duo closed (466 by 678 pt), open wide (951 by 669 pt), open tall (669 by 951 pt), and half folded both ways.
- Cards on iPhone: Collections, a collection in light and dark, its More menu, Select Cards, a collection at the largest text size in light and dark, a card in light and dark, a card at the largest text size in light and dark, and a card with 15 prayers.
- Cards on Duo and iPad: a collection and a card on a closed Duo, open wide with and without a card open, open tall, half folded tall, iPad portrait on opening and landscape with a card open.
- Tags on iPhone: New Prayer with tags, the tag picker, tags on a prayer, a yellow tag on a prayer in light, dark and at the largest text size, the filter menu in light and dark, the Tags tab, the Tags tab at the largest text size, a tag's prayers, Edit Tag, Edit Tag with yellow chosen, the delete message, and By Tags in dark. Tags on iPad landscape, a closed Duo and an open wide Duo.
- Prayers with a prayer open, on an open wide Duo.
- Welcome sheet: iPhone and an open wide Duo.

## Out of scope

- The Prayer Time session, which has its own approved design in `docs/designs/prayer-time-as-a-stack-of-3x5-cards/`. It takes only this card's colors, border and rules.
- Cancel and Save in sheets other than Edit Tag, which move to the system X and checkmark in their own issue.
- New metrics or new lists beyond the ones named above.
