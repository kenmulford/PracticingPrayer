# Design system

<!--
Project doc (.project/). Cite as `.project/design-system.md#<section>`. Machine-readable
design tokens normally live in `tokens.json` alongside this file; this project keeps
none — the live XAML resource dictionaries (`Resources/Styles/Colors.xaml` +
`Styles.xaml`) are the token set. Absent or all-[TBD] →
no design-lens grounding (design-reviewer / coherence-reviewer / wireframing
skip it). Skip this file entirely for repos with no UI surface. Keep ## headings
stable — they are citation anchors.
-->

## Design tokens
Canonical color, type, spacing, and radius scales. Source of truth is `tokens.json`; describe intent and usage here.
> Native Android (`android/app`): the theme files `android/app/src/main/kotlin/com/multithreadedllc/prayercards/ui/theme/Theme.kt`, `Color.kt` and `Type.kt` are the token set, so no color value is copied here. Screens read `MaterialTheme` and `PracticingPrayerTheme`, and dynamic color is off.
>
> In `PrayerApp/`, the source of truth is the live XAML resource dictionaries `PrayerApp/Resources/Styles/Colors.xaml` (color tokens) and `Styles.xaml` (named styles) — there is no separate `tokens.json`; the XAML *is* the token set. Warm Journal aesthetic. Full light + dark via `AppThemeBinding` — never hardcode hex in XAML or C#; reference `StaticResource` tokens. Brand primary `#6B7D5A` for primary actions only; semantic surfaces (`PageLight`/`PageDark`, `CardLight`/`CardDark`); an 8-hue tag palette (light + dark variants, white text).
>
> Native iOS (`ios/PrayerApp`): system text styles first. Colors are the index card palette below, as named colors in `ios/PrayerApp/Assets.xcassets`, beside `CoverBackground`, which stays the color of the launch screen and the privacy cover. Tag colors come from the database through `Color+Hex.swift`. Errors show in an `.alert`, and a failed or empty list shows `ContentUnavailableView`.

### Index card palette (native iOS)

Approved by the maintainer 2026-12-25. Drawn in `docs/designs/home-cards-and-welcome-on-iphone-ipad-and-iphone-duo/` and `docs/designs/prayer-time-as-a-stack-of-3x5-cards/`.

| Use | Light | Dark |
|---|---|---|
| Page | `#EBE4D3` | `#12110B` |
| Prayer Time background | `#E3E8DA` | `#1D2218` |
| Paper | `#FFFDF5` | `#322C1F` |
| Cards underneath in a stack | `#F6F0DF` | `#3D3626` |
| Red rule | `#CF5A52` | `#E58279` |
| Blue rule | `#A9C4DC` | `#6F8BA3` |
| Card border | `#CFC5AC` | `#5A5140` |
| Accent | `#5A6E4B` | `#9DB58A` |
| Text on the accent | white | black |
| Secondary text | `#5F5A4C` | `#C4BCA8` |
| Favorite star | `#9A6F00` | `#E3B94A` |

Type on cards: `title2` bold for the Home card and an opened card, `title3` bold for a card in a collection, `body` for lines, `subheadline` for dates and collection names. The Pray label, row icons and arrows stop growing at `accessibility1`, because the words need the width.

## Component inventory
The canonical components and where they live. New UI reuses these before introducing a one-off.

| Component | Location | Use for |
|---|---|---|
| Card-wrapping Border | `PrayerApp/Resources/Styles/Styles.xaml` (`PrayerCardBorder`) | every card-wrapping `Border` |
| Color tokens | `PrayerApp/Resources/Styles/Colors.xaml` | all colors (`StaticResource` + `AppThemeBinding`) |
| Form label | `Styles.xaml` (`FormLabel`) | label-above-field forms |
| Reusable named styles | `PrayerApp/Resources/Styles/Styles.xaml` | buttons, chips, text styles |

Native Android, under `android/app/src/main/kotlin/com/multithreadedllc/prayercards/`:

| Component | Location | Use for |
|---|---|---|
| Index card and stack | `cards/IndexCard.kt`, `cards/IndexCardStack.kt` | cards on Home, in Cards and in Prayer Time |
| List screen | `ListScaffold.kt` | loading, empty, no results, error and content |
| Editor screen | `EditorScaffold.kt` | edit screens |
| Dialogs | `AdaptiveDialog.kt`, `ConfirmDialog.kt` | a form or page in a window, and confirmations |
| Bottom sheet | `ui/AppModalBottomSheet.kt` | choices |
| Progress | `ui/AppProgressIndicator.kt` | work in progress |
| Snackbar | `AppSnackbar.kt` | results of an action |
| Tag | `tags/TagChip.kt`, `tags/TagDot.kt` | tags |
| Fields and rows | `SearchBar.kt`, `NameField.kt`, `SegmentButtons.kt`, `CountRow.kt` | search, names, segmented choices and counts |
| One pane | `OnePaneColumn.kt` | a screen that stays one column |

### The index card (native iOS)

One shared card view draws every card on Home, in Cards and in Prayer Time, so a card looks the same wherever it appears.

| Part | Rule |
|---|---|
| Card | Paper color, 8 pt corners, 1 pt border, no shadow |
| Header | Card name, then a 2 pt red rule |
| Lines | A 1 pt blue rule between lines, none under the last |
| Spacing | 16 pt from the screen edge, 14 pt between cards. Text 18 pt inside the card, 10 pt at accessibility sizes. Lines have 11 pt above and below, 8 pt in a collection |
| Width | On Home and in Cards, 600 pt at most, because longer lines are harder to read. The Prayer Time card fills the space between the bars with the normal margins in every layout |
| Selected card | Tinted paper, same border and rules. With Differentiate Without Color or Increase Contrast on, the border is 2 pt in the accent, on a chosen row of the plain screens too, because the tint alone is 1.27:1 in light and 1.38:1 in dark (`showsChosenBorder` in `ios/PrayerApp/PageColor.swift`) |
| Behavior | Rows of a plain `List` with the paper and rules in `listRowBackground`, so swipe actions, selection and VoiceOver stay the system's |
| VoiceOver | Rules, borders and stack sheets are hidden |

**Stack.** Sheets showing underneath mean there are more cards, so they appear in two places only: the Today card on Home (two sheets, inset 6 and 12 pt, each 6 pt lower, not tilted) and Prayer Time (its own approved edges, one per remaining face, three at most). A single card has none.

**Plain screens.** Collections, Prayers, Tags, Settings and every edit screen use the system's rows on the page color, because they are lists and forms and not cards.

**Symbols.** The custom praying hands symbol marks actions that start prayer (Prayer Time and Pray) and the "I Prayed" checkbox, and nothing else. `hands.and.sparkles` is hand washing and is not used. The Prayers tab is `list.bullet`. On Home, It's Been a While is `clock`, Unanswered is `circle`, Active Cards is `rectangle.stack` and Answered on This Day is `checkmark.circle`.

**Sheets.** The system X (`Button(role: .close)`) and checkmark (`Button(role: .confirm)`).

### Home and Cards (native iOS)

- **Home:** Prayer Time at the top, then the Today card, whose lines are the counts. At accessibility sizes each count says what it counts, as in "21 prayers".
- **A collection:** one card per prayer card, with its first two active prayers, then "… and {n} more prayer(s)" when there are more.
- **An opened card:** the same card, larger, with every active prayer as a line. "{n} Answered" is the last line and shows or hides them.
- **Pray** is pinned to the bottom in `.safeAreaBar(edge: .bottom)`. Content fades into the page color above it and above the tab bar: 28 pt from clear to the page color, then solid. The system's edge effect alone let the largest text show through (Dev iPhone, 2026-12-25).

### Tags (native iOS)

- **Dots:** every tag has a dot in its color with a 1 pt ring in the secondary text color, in every list and menu, so dark colors show on dark paper and yellow on light paper. A tag with no saved color uses the default color.
- **Tags on a prayer's page** are tappable, with an arrow. A tap opens that tag's prayers in the same tab, with Back to the prayer. Each tag is a button with a touch area at least 44 pt tall that never overlaps its neighbors', so lines of tags are at least 44 pt apart from center to center. The drawn tag can stay smaller. A long name wraps and is never cut off.
- **The number beside a tag** is the number of active prayers its page opens to, because the two are read together. While cards are locked, both leave out the prayers on them. At accessibility sizes it says "4 prayers" under the name.
- **Text on a tag, and the checkmark on a color choice,** is black or white, whichever has more contrast with the tag's color. The lowest result for any color is 4.58:1, so preset and custom colors all meet 4.5:1.

## Layout & responsive rules
Grid, breakpoints, spacing rhythm, density.
> Native Android (`android/app`): the window is read once into `FoldLayout` (`FoldLayout.kt`). A navigation bar under 600 dp wide, a navigation rail from 600 dp. List and detail side by side from 840 dp, or across any fold that runs top to bottom, flat or half folded. A half-folded fold that runs left to right splits the screen above and below it. Home stays one pane, and Settings takes two only for a fold. Dialogs from `AdaptiveDialog` are full screen under 600 dp and centered from 600 dp. Choices are bottom sheets, confirmations are dialogs and results are snackbars. Nothing crosses a separating fold, and a resize or a fold keeps the selection and unsaved text. A device with a smallest width under 600 dp stays portrait except in Prayer Time with Landscape Mode on, and a larger one follows the device.
>
> In `PrayerApp/`: forms have the label above the field, both full-width (`VerticalStackLayout` with `FormLabel` above the input) — never side-by-side. Cards wrapped in `PrayerCardBorder`. Light / dark via `AppThemeBinding`. Prayer Time supports landscape. `SafeAreaEdges` for edge-to-edge layout. Spacing follows existing per-page rhythm (no formal token scale).

### iPad and iPhone Duo (native iOS)

| Screen size | Layout |
|---|---|
| Compact width | One column |
| iPad | Home gets a second column. Cards keeps the split view, selects the first unlocked collection on opening and shows three columns at most, tab sidebar included. Tags shows the tags beside the chosen tag's prayers. Settings stays one column |
| Duo open, held wide | Two columns that meet at the fold: Home and its second group, collections and cards, cards and the opened card, prayers and the prayer, tags and the tag's prayers, Settings and the chosen page |
| Duo open, held tall | Home shows its first group above the fold and its second below. Cards shows collections and cards side by side. Settings is one column |
| Duo half folded, held tall | The list scrolls above the fold and the open item sits below it, the Settings list and the chosen page included |

- **Nothing crosses the fold:** no card, row, button or sheet, because Apple says to "keep each view entirely on one side of the division" (`ReservedRegion`). Held wide, this holds flat and half folded with a 40 pt gutter, so nothing moves on folding. The one exception is the Prayer Time card on a flat Duo, which its approved spec centers across the fold and moves to one side when the Duo half folds. Held tall, lists scroll through the middle while the Duo is flat and split when it half folds.
- **Read the fold** with `reservedRegions(kind: .division, options: .includeInactive)` (iOS 27.1), which returns it on a flat Duo too. Otherwise read the view's size, never the device or orientation.
- **Sheets on a Duo held wide** sit on the trailing side of the fold, with `.presentationPlacement(.trailing)` (iOS 27). iPhone and iPad keep the system's placement.
- **Folding, unfolding and rotating** keep the selection, the scroll position and unsaved text.
- **A closed Duo** does not rotate to landscape outside Prayer Time, as on iPhone.

## Required states
Every interactive surface must handle these explicitly.

Native Android (`android/app`): loading, empty, empty search or filter, error with a retry (the `ListContentState` states in `ListScaffold.kt`), locked (a card under protection shows "Protected" until the owner unlocks it) and disabled.

In `PrayerApp/`:

- **Empty:** show an empty-state prompt (e.g. an "Add Prayer" affordance) — never a blank list.
- **Loading:** an `ActivityIndicator` over the loading scrim (`LoadingScrim` tokens); `IsBusy` save-indicator on writes.
- **Error:** surface via `DisplayAlertAsync`; never silently swallow a data error.
- **Disabled:** dim / disable the control (e.g. save while `IsBusy`) — reflect state, don't hide it.

## Accessibility baseline
The standard you hold, plus contrast, focus, target size, and semantics expectations.
> Screen-reader support via `SemanticProperties` (TalkBack / VoiceOver); heading levels; `AutomationId` on testable and interactive elements; suppress-on-load announcement guards; dynamic `Description` bindings. Honor light / dark contrast (Warm Journal tokens chosen for legibility). Touch targets sized for thumb reach. See the `prayer-app-accessibility` skill.
>
> Native Android (`android/app`): every control is at least 48 by 48 dp. Text has at least 4.5:1 contrast, and large text and icons at least 3:1. Screens work at 200% font with the largest display size, reflow from a font scale of 1.65, and the navigation labels stop growing at 130%. TalkBack names, actions and focus order are set, removed animations are respected, and color alone never carries meaning. `AccessibilityAuditTests` runs the accessibility checks on the screens.
>
> Native iOS: text up to 17 pt has at least 4.5:1 contrast, and 18 pt and up or bold at least 3:1 (Apple HIG, Accessibility). Accent text placed straight on the page color is bold, because the light accent there measures 4.40:1. Every screen is checked at `accessibility5`, the largest text size, in light and dark. Every control is at least 44 by 44 pt.

## Voice & microcopy
Tone for labels, errors, and empty states.
> Warm, calm, and personal — a prayer-journaling companion, not a productivity app. Plain, gentle labels; no gamification or streak-pressure language. Empty states invite ("Add your first prayer"); errors reassure. No social or broadcast framing (OS share sheets are a convenience, not a feature).
>
> Native iOS: the word is "prayer", never "request".
>
> Native Android: the word is "prayer", never "request".
