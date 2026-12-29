Status: approved 2026-12-25
Brief: docs/designs/prayer-time-as-a-stack-of-3x5-cards/brief.md

## Flows

- Move through a session: `iphone-portrait-layout-b`, `iphone-portrait-continued-face`, `iphone-portrait-completion`
- Mark answered during auto-advance: `iphone-portrait-layout-b`, `iphone-portrait-answered-auto`
- Rotate: `iphone-portrait-layout-b` to `iphone-landscape`, `ipad-portrait` to `ipad-landscape`, `duo-closed-portrait` to `duo-closed-landscape`
- Fold: `duo-closed-portrait` to `duo-open-wide` to `duo-half-folded-wide`, and `duo-open-tall` to `duo-half-folded-tall`

## Per-screen layout

In every layout the card fills the space between the bars, because a fixed size left too much empty space around it: the card's width is the space's width less the side margin on each side, and its height is the space's height less the room its edges reach below it, kept above it too, with no largest width or height. The side margin is 22 pt at standard text sizes in the flat layout when the card is neither the large one nor in compact height, none in the half folded wide card's half, whose row already pads it, and 16 pt everywhere else. Source: `docs/plans/2.0.0-ios-build-handoff.md`, changed by the maintainer 2026-12-27.

### iphone-portrait-layout-a

Not chosen (Ken, 2026-12-25). Do not build this layout. Kept as the comparison frame: one prayer per card face.

440 by 956 pt. Top bar: X, count, timer menu. Bottom bar: Previous leading, Next trailing and prominent, both labelled. Count "3 of 15". Header "Sarah Mitchell" with "1 of 3" beside it, one prayer on the face, three edges behind.

### iphone-portrait-layout-b

Chosen layout (Ken, 2026-12-25): one card per screen with all its prayers.

440 by 956 pt. Top bar: X, collection name, timer menu. Bottom bar: Previous leading, Next trailing and prominent, both labelled. Collection name "Family" with a down chevron, a button that opens the session's cards by collection. Card "Sarah Mitchell" with three prayers: Healing after knee surgery, Wisdom about the job offer, Peace for Eli. Three edges behind.

### iphone-portrait-layout-b-dark

Layout B in dark mode.

440 by 956 pt, dark. Same as layout B: a dark card on a dark olive background, adjusted rules, black text on Next.

### iphone-portrait-continued-face

A card whose prayers do not fit continues on a second face.

440 by 956 pt. Top bar: X, collection name, timer menu. Bottom bar: Previous leading, Next trailing and prominent, both labelled. Collection name "Church". Header "Small Group" with "1 of 2" beside it and three whole prayers. Two more are on face 2.

### iphone-portrait-answered-auto

One prayer answered while auto-advance runs.

440 by 956 pt. Layout B with the second prayer marked "Answered" and still on the card. The bottom bar adds Pause between Previous and Next.

### iphone-portrait-accessibility-text

Largest accessibility text size: a face holds one prayer.

440 by 956 pt at accessibility5. Collection name "Family", header "Sarah Mitchell" wrapping with "1 of 3". One prayer that scrolls inside the card. Nothing shrinks or truncates.

### iphone-portrait-completion

End of the stack.

440 by 956 pt. X and timer menu, no collection name and no bottom bar. Centered check symbol, the message and a full-width Done at the bottom.

### iphone-landscape

Layout B on iPhone in landscape, with Landscape Mode on.

956 by 440 pt. Top bar: X, collection name, timer menu. Bottom bar: Previous leading, Next trailing and prominent, both labelled. One card fills the space between the bars. Card "Sarah Mitchell" with three prayers: Healing after knee surgery, Wisdom about the job offer, Peace for Eli. A prayer that does not fit goes to another face.

### ipad-portrait

Layout B on iPad in portrait.

1032 by 1376 pt. Top bar: X, collection name, timer menu. Bottom bar: Previous leading, Next trailing and prominent, both labelled. One card fills the space between the bars, with text and controls about 1.45 times the phone size. Card "Sarah Mitchell" with three prayers: Healing after knee surgery, Wisdom about the job offer, Peace for Eli.

### ipad-landscape

Layout B on iPad in landscape.

1376 by 1032 pt. Top bar: X, collection name, timer menu. Bottom bar: Previous leading, Next trailing and prominent, both labelled. One card fills the space between the bars, with the same larger text. Card "Sarah Mitchell" with three prayers: Healing after knee surgery, Wisdom about the job offer, Peace for Eli.

### duo-closed-portrait

Layout B on a closed Duo in portrait.

466 by 678 pt. The system rail on the trailing edge holds symbols only: X, timer menu, previous, next (prominent). The collection name stays at the top of the content. No bottom bar. A card taller than wide fills the rest. Card "Sarah Mitchell" with three prayers: Healing after knee surgery, Wisdom about the job offer, Peace for Eli.

### duo-closed-landscape

Layout B on a closed Duo turned during a session, with Landscape Mode on.

678 by 466 pt. The system rail on the leading edge holds symbols only: X, timer menu, previous, next (prominent). The collection name stays at the top of the content. No bottom bar. One card fills the rest. Card "Sarah Mitchell" with three prayers: Healing after knee surgery, Wisdom about the job offer, Peace for Eli.

### duo-open-wide

Layout B on an open Duo, wide.

951 by 669 pt. The system rail on the trailing edge holds symbols only: X, timer menu, previous, next (prominent). The collection name stays at the top of the content. No bottom bar. One card fills the rest, centered across the fold. Card "Sarah Mitchell" with three prayers: Healing after knee surgery, Wisdom about the job offer, Peace for Eli.

### duo-open-tall

Layout B on an open Duo, tall.

669 by 951 pt. Top bar: X, collection name, timer menu. Bottom bar: Previous leading, Next trailing and prominent, both labelled. One card fills the space between the bars. Card "Sarah Mitchell" with three prayers: Healing after knee surgery, Wisdom about the job offer, Peace for Eli.

### duo-half-folded-wide

Half folded, fold down the middle: current card on one half, next card on the other.

951 by 669 pt, fold at x 475 with a clear gutter. The system rail on the trailing edge holds symbols only: X, timer menu, previous, next (prominent). The collection name stays at the top of the content. No bottom bar. The collection name sits over the leading half. Each card fills its half, both at the same height. Leading half: Sarah Mitchell, the current card. Trailing half, left of the rail: Small Group, "1 of 2", the next card, dimmed, with no checkbox and no More button.

### duo-half-folded-tall

Half folded, fold across the middle: card above, controls below.

669 by 951 pt, fold at y 475 with a clear gutter. Upper half: top bar and a card that fills the rest of the half. Lower half: Previous and Next as two large buttons, about 290 by 120 pt. Card "Sarah Mitchell" with three prayers: Healing after knee surgery, Wisdom about the job offer, Peace for Eli.

## Required states

- `iphone-portrait-layout-a`: empty never opens (`PrayerSession.init?` returns nil), loading is finished before it opens (`PrayerTimeLauncher`), error is the "Couldn't Mark Answered" alert, disabled is Previous, on the first face only.
- `iphone-portrait-layout-b`: empty never opens (`PrayerSession.init?` returns nil), loading is finished before it opens (`PrayerTimeLauncher`), error is the "Couldn't Mark Answered" alert, disabled is Previous, on the first face only.
- `iphone-portrait-layout-b-dark`: empty never opens (`PrayerSession.init?` returns nil), loading is finished before it opens (`PrayerTimeLauncher`), error is the "Couldn't Mark Answered" alert, disabled is Previous, on the first face only.
- `iphone-portrait-continued-face`: empty never opens (`PrayerSession.init?` returns nil), loading is finished before it opens (`PrayerTimeLauncher`), error is the "Couldn't Mark Answered" alert, disabled is Previous, on the first face only.
- `iphone-portrait-answered-auto`: empty never opens (`PrayerSession.init?` returns nil), loading is finished before it opens (`PrayerTimeLauncher`), error is the "Couldn't Mark Answered" alert, disabled is Previous, on the first face only.
- `iphone-portrait-accessibility-text`: empty never opens (`PrayerSession.init?` returns nil), loading is finished before it opens (`PrayerTimeLauncher`), error is the "Couldn't Mark Answered" alert, disabled is Previous, on the first face only.
- `iphone-portrait-completion`: empty never opens (`PrayerSession.init?` returns nil), loading is finished before it opens (`PrayerTimeLauncher`), error is the "Couldn't Mark Answered" alert, disabled is the Auto Advance toggle.
- `iphone-landscape`: empty never opens (`PrayerSession.init?` returns nil), loading is finished before it opens (`PrayerTimeLauncher`), error is the "Couldn't Mark Answered" alert, disabled is Previous, on the first face only.
- `ipad-portrait`: empty never opens (`PrayerSession.init?` returns nil), loading is finished before it opens (`PrayerTimeLauncher`), error is the "Couldn't Mark Answered" alert, disabled is Previous, on the first face only.
- `ipad-landscape`: empty never opens (`PrayerSession.init?` returns nil), loading is finished before it opens (`PrayerTimeLauncher`), error is the "Couldn't Mark Answered" alert, disabled is Previous, on the first face only.
- `duo-closed-portrait`: empty never opens (`PrayerSession.init?` returns nil), loading is finished before it opens (`PrayerTimeLauncher`), error is the "Couldn't Mark Answered" alert, disabled is Previous, on the first face only.
- `duo-closed-landscape`: empty never opens (`PrayerSession.init?` returns nil), loading is finished before it opens (`PrayerTimeLauncher`), error is the "Couldn't Mark Answered" alert, disabled is Previous, on the first face only.
- `duo-open-wide`: empty never opens (`PrayerSession.init?` returns nil), loading is finished before it opens (`PrayerTimeLauncher`), error is the "Couldn't Mark Answered" alert, disabled is Previous, on the first face only.
- `duo-open-tall`: empty never opens (`PrayerSession.init?` returns nil), loading is finished before it opens (`PrayerTimeLauncher`), error is the "Couldn't Mark Answered" alert, disabled is Previous, on the first face only.
- `duo-half-folded-wide`: empty never opens (`PrayerSession.init?` returns nil), loading is finished before it opens (`PrayerTimeLauncher`), error is the "Couldn't Mark Answered" alert, disabled is Previous, on the first face only.
- `duo-half-folded-tall`: empty never opens (`PrayerSession.init?` returns nil), loading is finished before it opens (`PrayerTimeLauncher`), error is the "Couldn't Mark Answered" alert, disabled is Previous, on the first face only.

## Affordances

| Screen | Platform | Item | Control | Action |
|---|---|---|---|---|
| iphone-portrait-layout-a | iPhone | Close | `Button(role: .close)` | End the session |
| iphone-portrait-layout-a | iPhone | Auto-advance | `Menu` | Holds a Toggle and a Picker: on or off, and 30 Seconds, 1 Minute or 2 Minutes |
| iphone-portrait-layout-a | iPhone | Previous | `Button` | Bring back the last face. Labelled, bottom bar |
| iphone-portrait-layout-a | iPhone | Next | `Button` | Record this face's checked prayers as prayed, or all of its prayers when none is checked, and bring up the next face. `.glassProminent`. Labelled, bottom bar |
| iphone-portrait-layout-a | iPhone | Card stack | custom: IndexCardStack, asked: "very much look and feel like they're holding a stack of 3x5 cards" | Swipe left for next, right for previous. Cross-fades with Reduce Motion |
| iphone-portrait-layout-a | iPhone | I Prayed checkbox | `Toggle` | Check that prayer as prayed, for this session. Writes nothing. At least 44 by 44 pt |
| iphone-portrait-layout-a | iPhone | More button | `Menu` | Mark Answered, or Mark Active for an answered prayer, which shows "Answered" under its title. At least 44 by 44 pt |
| iphone-portrait-layout-b | iPhone | Close | `Button(role: .close)` | End the session |
| iphone-portrait-layout-b | iPhone | Auto-advance | `Menu` | Holds a Toggle and a Picker: on or off, and 30 Seconds, 1 Minute or 2 Minutes |
| iphone-portrait-layout-b | iPhone | Previous | `Button` | Bring back the last face. Labelled, bottom bar |
| iphone-portrait-layout-b | iPhone | Next | `Button` | Record this face's checked prayers as prayed, or all of its prayers when none is checked, and bring up the next face. `.glassProminent`. Labelled, bottom bar |
| iphone-portrait-layout-b | iPhone | Card stack | custom: IndexCardStack, asked: "very much look and feel like they're holding a stack of 3x5 cards" | Swipe left for next, right for previous. Cross-fades with Reduce Motion |
| iphone-portrait-layout-b | iPhone | I Prayed checkbox | `Toggle` | Check that prayer as prayed, for this session. Writes nothing. At least 44 by 44 pt |
| iphone-portrait-layout-b | iPhone | More button | `Menu` | Mark Answered, or Mark Active for an answered prayer, which shows "Answered" under its title. At least 44 by 44 pt |
| iphone-portrait-layout-b-dark | iPhone | Close | `Button(role: .close)` | End the session |
| iphone-portrait-layout-b-dark | iPhone | Auto-advance | `Menu` | Holds a Toggle and a Picker: on or off, and 30 Seconds, 1 Minute or 2 Minutes |
| iphone-portrait-layout-b-dark | iPhone | Previous | `Button` | Bring back the last face. Labelled, bottom bar |
| iphone-portrait-layout-b-dark | iPhone | Next | `Button` | Record this face's checked prayers as prayed, or all of its prayers when none is checked, and bring up the next face. `.glassProminent`. Labelled, bottom bar |
| iphone-portrait-layout-b-dark | iPhone | Card stack | custom: IndexCardStack, asked: "very much look and feel like they're holding a stack of 3x5 cards" | Swipe left for next, right for previous. Cross-fades with Reduce Motion |
| iphone-portrait-layout-b-dark | iPhone | I Prayed checkbox | `Toggle` | Check that prayer as prayed, for this session. Writes nothing. At least 44 by 44 pt |
| iphone-portrait-layout-b-dark | iPhone | More button | `Menu` | Mark Answered, or Mark Active for an answered prayer, which shows "Answered" under its title. At least 44 by 44 pt |
| iphone-portrait-continued-face | iPhone | Close | `Button(role: .close)` | End the session |
| iphone-portrait-continued-face | iPhone | Auto-advance | `Menu` | Holds a Toggle and a Picker: on or off, and 30 Seconds, 1 Minute or 2 Minutes |
| iphone-portrait-continued-face | iPhone | Previous | `Button` | Bring back the last face. Labelled, bottom bar |
| iphone-portrait-continued-face | iPhone | Next | `Button` | Record this face's checked prayers as prayed, or all of its prayers when none is checked, and bring up the next face. `.glassProminent`. Labelled, bottom bar |
| iphone-portrait-continued-face | iPhone | Card stack | custom: IndexCardStack, asked: "very much look and feel like they're holding a stack of 3x5 cards" | Swipe left for next, right for previous. Cross-fades with Reduce Motion |
| iphone-portrait-continued-face | iPhone | I Prayed checkbox | `Toggle` | Check that prayer as prayed, for this session. Writes nothing. At least 44 by 44 pt |
| iphone-portrait-continued-face | iPhone | More button | `Menu` | Mark Answered, or Mark Active for an answered prayer, which shows "Answered" under its title. At least 44 by 44 pt |
| iphone-portrait-answered-auto | iPhone | Close | `Button(role: .close)` | End the session |
| iphone-portrait-answered-auto | iPhone | Auto-advance | `Menu` | Holds a Toggle and a Picker: on or off, and 30 Seconds, 1 Minute or 2 Minutes |
| iphone-portrait-answered-auto | iPhone | Previous | `Button` | Bring back the last face. Labelled, bottom bar |
| iphone-portrait-answered-auto | iPhone | Pause or Resume | `Button` | Pause or resume auto-advance |
| iphone-portrait-answered-auto | iPhone | Next | `Button` | Record this face's checked prayers as prayed, or all of its prayers when none is checked, and bring up the next face. `.glassProminent`. Labelled, bottom bar |
| iphone-portrait-answered-auto | iPhone | Card stack | custom: IndexCardStack, asked: "very much look and feel like they're holding a stack of 3x5 cards" | Swipe left for next, right for previous. Cross-fades with Reduce Motion |
| iphone-portrait-answered-auto | iPhone | I Prayed checkbox | `Toggle` | Check that prayer as prayed, for this session. Writes nothing. At least 44 by 44 pt |
| iphone-portrait-answered-auto | iPhone | More button | `Menu` | Mark Answered, or Mark Active for an answered prayer, which shows "Answered" under its title. At least 44 by 44 pt |
| iphone-portrait-accessibility-text | iPhone | Close | `Button(role: .close)` | End the session |
| iphone-portrait-accessibility-text | iPhone | Auto-advance | `Menu` | Holds a Toggle and a Picker: on or off, and 30 Seconds, 1 Minute or 2 Minutes |
| iphone-portrait-accessibility-text | iPhone | Previous | `Button` | Bring back the last face. Labelled, bottom bar |
| iphone-portrait-accessibility-text | iPhone | Next | `Button` | Record this face's checked prayers as prayed, or all of its prayers when none is checked, and bring up the next face. `.glassProminent`. Labelled, bottom bar |
| iphone-portrait-accessibility-text | iPhone | Card stack | custom: IndexCardStack, asked: "very much look and feel like they're holding a stack of 3x5 cards" | Swipe left for next, right for previous. Cross-fades with Reduce Motion |
| iphone-portrait-accessibility-text | iPhone | I Prayed checkbox | `Toggle` | Check that prayer as prayed, for this session. Writes nothing. At least 44 by 44 pt |
| iphone-portrait-accessibility-text | iPhone | More button | `Menu` | Mark Answered, or Mark Active for an answered prayer, which shows "Answered" under its title. At least 44 by 44 pt |
| iphone-portrait-accessibility-text | iPhone | Long prayer | `ScrollView` | Read the rest inside the card |
| iphone-portrait-completion | iPhone | Close | `Button(role: .close)` | End the session |
| iphone-portrait-completion | iPhone | Auto-advance | `Menu` | Holds a Toggle and a Picker: on or off, and 30 Seconds, 1 Minute or 2 Minutes |
| iphone-portrait-completion | iPhone | Done | `Button` | Full width, `.glassProminent`. End the session |
| iphone-landscape | iPhone | Close | `Button(role: .close)` | End the session |
| iphone-landscape | iPhone | Auto-advance | `Menu` | Holds a Toggle and a Picker: on or off, and 30 Seconds, 1 Minute or 2 Minutes |
| iphone-landscape | iPhone | Previous | `Button` | Bring back the last face. Labelled, bottom bar |
| iphone-landscape | iPhone | Next | `Button` | Record this face's checked prayers as prayed, or all of its prayers when none is checked, and bring up the next face. `.glassProminent`. Labelled, bottom bar |
| iphone-landscape | iPhone | Card stack | custom: IndexCardStack, asked: "very much look and feel like they're holding a stack of 3x5 cards" | Swipe left for next, right for previous. Cross-fades with Reduce Motion |
| iphone-landscape | iPhone | I Prayed checkbox | `Toggle` | Check that prayer as prayed, for this session. Writes nothing. At least 44 by 44 pt |
| iphone-landscape | iPhone | More button | `Menu` | Mark Answered, or Mark Active for an answered prayer, which shows "Answered" under its title. At least 44 by 44 pt |
| ipad-portrait | iPad | Close | `Button(role: .close)` | End the session |
| ipad-portrait | iPad | Auto-advance | `Menu` | Holds a Toggle and a Picker: on or off, and 30 Seconds, 1 Minute or 2 Minutes |
| ipad-portrait | iPad | Previous | `Button` | Bring back the last face. Labelled, bottom bar |
| ipad-portrait | iPad | Next | `Button` | Record this face's checked prayers as prayed, or all of its prayers when none is checked, and bring up the next face. `.glassProminent`. Labelled, bottom bar |
| ipad-portrait | iPad | Card stack | custom: IndexCardStack, asked: "very much look and feel like they're holding a stack of 3x5 cards" | Swipe left for next, right for previous. Cross-fades with Reduce Motion |
| ipad-portrait | iPad | I Prayed checkbox | `Toggle` | Check that prayer as prayed, for this session. Writes nothing. At least 44 by 44 pt |
| ipad-portrait | iPad | More button | `Menu` | Mark Answered, or Mark Active for an answered prayer, which shows "Answered" under its title. At least 44 by 44 pt |
| ipad-landscape | iPad | Close | `Button(role: .close)` | End the session |
| ipad-landscape | iPad | Auto-advance | `Menu` | Holds a Toggle and a Picker: on or off, and 30 Seconds, 1 Minute or 2 Minutes |
| ipad-landscape | iPad | Previous | `Button` | Bring back the last face. Labelled, bottom bar |
| ipad-landscape | iPad | Next | `Button` | Record this face's checked prayers as prayed, or all of its prayers when none is checked, and bring up the next face. `.glassProminent`. Labelled, bottom bar |
| ipad-landscape | iPad | Card stack | custom: IndexCardStack, asked: "very much look and feel like they're holding a stack of 3x5 cards" | Swipe left for next, right for previous. Cross-fades with Reduce Motion |
| ipad-landscape | iPad | I Prayed checkbox | `Toggle` | Check that prayer as prayed, for this session. Writes nothing. At least 44 by 44 pt |
| ipad-landscape | iPad | More button | `Menu` | Mark Answered, or Mark Active for an answered prayer, which shows "Answered" under its title. At least 44 by 44 pt |
| duo-closed-portrait | iPhone Duo | Close | `Button(role: .close)` | End the session |
| duo-closed-portrait | iPhone Duo | Auto-advance | `Menu` | Holds a Toggle and a Picker: on or off, and 30 Seconds, 1 Minute or 2 Minutes |
| duo-closed-portrait | iPhone Duo | Previous | `Button` | Bring back the last face. Symbol in the rail |
| duo-closed-portrait | iPhone Duo | Next | `Button` | Record this face's checked prayers as prayed, or all of its prayers when none is checked, and bring up the next face. `.glassProminent`. Symbol in the rail |
| duo-closed-portrait | iPhone Duo | Card stack | custom: IndexCardStack, asked: "very much look and feel like they're holding a stack of 3x5 cards" | Swipe left for next, right for previous. Cross-fades with Reduce Motion |
| duo-closed-portrait | iPhone Duo | I Prayed checkbox | `Toggle` | Check that prayer as prayed, for this session. Writes nothing. At least 44 by 44 pt |
| duo-closed-portrait | iPhone Duo | More button | `Menu` | Mark Answered, or Mark Active for an answered prayer, which shows "Answered" under its title. At least 44 by 44 pt |
| duo-closed-landscape | iPhone Duo | Close | `Button(role: .close)` | End the session |
| duo-closed-landscape | iPhone Duo | Auto-advance | `Menu` | Holds a Toggle and a Picker: on or off, and 30 Seconds, 1 Minute or 2 Minutes |
| duo-closed-landscape | iPhone Duo | Previous | `Button` | Bring back the last face. Symbol in the rail |
| duo-closed-landscape | iPhone Duo | Next | `Button` | Record this face's checked prayers as prayed, or all of its prayers when none is checked, and bring up the next face. `.glassProminent`. Symbol in the rail |
| duo-closed-landscape | iPhone Duo | Card stack | custom: IndexCardStack, asked: "very much look and feel like they're holding a stack of 3x5 cards" | Swipe left for next, right for previous. Cross-fades with Reduce Motion |
| duo-closed-landscape | iPhone Duo | I Prayed checkbox | `Toggle` | Check that prayer as prayed, for this session. Writes nothing. At least 44 by 44 pt |
| duo-closed-landscape | iPhone Duo | More button | `Menu` | Mark Answered, or Mark Active for an answered prayer, which shows "Answered" under its title. At least 44 by 44 pt |
| duo-open-wide | iPhone Duo | Close | `Button(role: .close)` | End the session |
| duo-open-wide | iPhone Duo | Auto-advance | `Menu` | Holds a Toggle and a Picker: on or off, and 30 Seconds, 1 Minute or 2 Minutes |
| duo-open-wide | iPhone Duo | Previous | `Button` | Bring back the last face. Symbol in the rail |
| duo-open-wide | iPhone Duo | Next | `Button` | Record this face's checked prayers as prayed, or all of its prayers when none is checked, and bring up the next face. `.glassProminent`. Symbol in the rail |
| duo-open-wide | iPhone Duo | Card stack | custom: IndexCardStack, asked: "very much look and feel like they're holding a stack of 3x5 cards" | Swipe left for next, right for previous. Cross-fades with Reduce Motion |
| duo-open-wide | iPhone Duo | I Prayed checkbox | `Toggle` | Check that prayer as prayed, for this session. Writes nothing. At least 44 by 44 pt |
| duo-open-wide | iPhone Duo | More button | `Menu` | Mark Answered, or Mark Active for an answered prayer, which shows "Answered" under its title. At least 44 by 44 pt |
| duo-open-tall | iPhone Duo | Close | `Button(role: .close)` | End the session |
| duo-open-tall | iPhone Duo | Auto-advance | `Menu` | Holds a Toggle and a Picker: on or off, and 30 Seconds, 1 Minute or 2 Minutes |
| duo-open-tall | iPhone Duo | Previous | `Button` | Bring back the last face. Labelled, bottom bar |
| duo-open-tall | iPhone Duo | Next | `Button` | Record this face's checked prayers as prayed, or all of its prayers when none is checked, and bring up the next face. `.glassProminent`. Labelled, bottom bar |
| duo-open-tall | iPhone Duo | Card stack | custom: IndexCardStack, asked: "very much look and feel like they're holding a stack of 3x5 cards" | Swipe left for next, right for previous. Cross-fades with Reduce Motion |
| duo-open-tall | iPhone Duo | I Prayed checkbox | `Toggle` | Check that prayer as prayed, for this session. Writes nothing. At least 44 by 44 pt |
| duo-open-tall | iPhone Duo | More button | `Menu` | Mark Answered, or Mark Active for an answered prayer, which shows "Answered" under its title. At least 44 by 44 pt |
| duo-half-folded-wide | iPhone Duo | Close | `Button(role: .close)` | End the session |
| duo-half-folded-wide | iPhone Duo | Auto-advance | `Menu` | Holds a Toggle and a Picker: on or off, and 30 Seconds, 1 Minute or 2 Minutes |
| duo-half-folded-wide | iPhone Duo | Previous | `Button` | Bring back the last face. Symbol in the rail |
| duo-half-folded-wide | iPhone Duo | Next | `Button` | Record this face's checked prayers as prayed, or all of its prayers when none is checked, and bring up the next face. `.glassProminent`. Symbol in the rail |
| duo-half-folded-wide | iPhone Duo | Card stack | custom: IndexCardStack, asked: "very much look and feel like they're holding a stack of 3x5 cards" | Swipe left for next, right for previous. Cross-fades with Reduce Motion |
| duo-half-folded-wide | iPhone Duo | I Prayed checkbox | `Toggle` | Check that prayer as prayed, for this session. Writes nothing. At least 44 by 44 pt |
| duo-half-folded-wide | iPhone Duo | More button | `Menu` | Mark Answered, or Mark Active for an answered prayer, which shows "Answered" under its title. At least 44 by 44 pt |
| duo-half-folded-tall | iPhone Duo | Close | `Button(role: .close)` | End the session |
| duo-half-folded-tall | iPhone Duo | Auto-advance | `Menu` | Holds a Toggle and a Picker: on or off, and 30 Seconds, 1 Minute or 2 Minutes |
| duo-half-folded-tall | iPhone Duo | Previous | `Button` | Bring back the last face. Labelled, bottom bar |
| duo-half-folded-tall | iPhone Duo | Next | `Button` | Record this face's checked prayers as prayed, or all of its prayers when none is checked, and bring up the next face. `.glassProminent`. Labelled, bottom bar |
| duo-half-folded-tall | iPhone Duo | Card stack | custom: IndexCardStack, asked: "very much look and feel like they're holding a stack of 3x5 cards" | Swipe left for next, right for previous. Cross-fades with Reduce Motion |
| duo-half-folded-tall | iPhone Duo | I Prayed checkbox | `Toggle` | Check that prayer as prayed, for this session. Writes nothing. At least 44 by 44 pt |
| duo-half-folded-tall | iPhone Duo | More button | `Menu` | Mark Answered, or Mark Active for an answered prayer, which shows "Answered" under its title. At least 44 by 44 pt |

## Pattern to mirror

The frames fix layout and words, and the app's own pattern decides navigation.

- `iphone-portrait-layout-a`: `ios/PrayerApp/PrayerTime/PrayerSessionView.swift`
- `iphone-portrait-layout-b`: `ios/PrayerApp/PrayerTime/PrayerSessionView.swift`
- `iphone-portrait-layout-b-dark`: `ios/PrayerApp/PrayerTime/PrayerSessionView.swift`
- `iphone-portrait-continued-face`: `ios/PrayerApp/PrayerTime/PrayerSessionView.swift`
- `iphone-portrait-answered-auto`: `ios/PrayerApp/PrayerTime/PrayerSessionView.swift`
- `iphone-portrait-accessibility-text`: `ios/PrayerApp/PrayerTime/PrayerSessionView.swift`
- `iphone-portrait-completion`: `ios/PrayerApp/PrayerTime/PrayerSessionView.swift`
- `iphone-landscape`: `ios/PrayerApp/PrayerTime/PrayerSessionView.swift`
- `ipad-portrait`: `ios/PrayerApp/PrayerTime/PrayerSessionView.swift`
- `ipad-landscape`: `ios/PrayerApp/PrayerTime/PrayerSessionView.swift`
- `duo-closed-portrait`: `ios/PrayerApp/PrayerTime/PrayerSessionView.swift`
- `duo-closed-landscape`: `ios/PrayerApp/PrayerTime/PrayerSessionView.swift`
- `duo-open-wide`: `ios/PrayerApp/PrayerTime/PrayerSessionView.swift`
- `duo-open-tall`: `ios/PrayerApp/PrayerTime/PrayerSessionView.swift`
- `duo-half-folded-wide`: `ios/PrayerApp/PrayerTime/PrayerSessionView.swift`
- `duo-half-folded-tall`: `ios/PrayerApp/PrayerTime/PrayerSessionView.swift`

## Gap resolutions

| Question | Resolution |
|---|---|
| Which layout ships, A or B | B, one card per screen with all its prayers (Ken, 2026-12-25). `iphone-portrait-layout-a` is not built |
| Does an answered prayer still show when Previous brings its card back | Yes, marked "Answered" and undoable from More, as `PrayerSession.answeredIds` keeps it today |
| Does the prayer wording reach outside this screen | Yes, by blocker 11 of the release review, built in its own issue |
| Does Landscape Mode govern an open Duo | No. An open Duo rotates freely, as it does today. A closed Duo rotates only during a session with the setting on (Ken, 2026-12-25) |
| Order after grouping | Cards by collection in the Cards tab's order, then by card name, and prayers by title within a card. It's Been a While keeps its list's order |
| Position text | The current card's collection name, a button that opens the session's cards by collection. No card count shows on screen. A card on several faces shows its face number beside its name |
| Going back | Swipe right or Previous steps back one face, and works from the completion screen |
| Undoing an answer | Marks the prayer active again and reconciles reminders. Neither answering nor undoing moves the face or restarts the countdown |
| Auto-advance on a scrolling face | Advances after the interval, as today |
| After a fold, rotation or text-size change | Show the face that holds the first prayer that was on screen |
| Card edges | One per remaining face, three at most |
| Card colors | The same paper, border, red rule and blue lines as the cards on Home and Cards, light and dark (Ken, 2026-12-25). Light: paper `FFFDF5`, cards behind `F6F0DF`, border `CFC5AC`, red `CF5A52`, blue `A9C4DC`. Dark: paper `322C1F`, cards behind `3D3626`, border `5A5140`, red `E58279`, blue `6F8BA3`. 1 pt border, 8 pt corners, no shadow. Layout, line spacing and the olive background stay as approved |
| Toolbar on Duo | The system puts symbols in a side rail when closed and when open wide, and in bars when open tall (seen on Dev Duo, release review screenshots duo-29, duo-30, duo-32 and duo-33) |
| Half folded, next card | A read-only preview, not recorded as prayed. Empty on the last face. Check the fold API against Apple's documentation before building |
| VoiceOver | A face change announces the position and the card name. The card name is a header, each checkbox reads "I Prayed, <title>" with its checked state, each menu button reads "More, <title>", and the edges are hidden |

## Copy

| Screen | Old | New |
|---|---|---|
| iphone-portrait-completion | You've prayed through all your requests! | You've prayed through all your cards |
| iphone-portrait-layout-b | 3 of 16 | The card's collection name, as in "Family" |
