# Prayer Time as a stack of 3x5 cards

Redesign of the Prayer Time session screen in the native iOS app (`ios/PrayerApp/PrayerTime/PrayerSessionView.swift`) for iPhone, iPad and iPhone Duo. Part of 2.0.0, epic #441, release blocker 14. Native SwiftUI, minimum iOS 26.0. The Android app is out of scope.

## Goal

Praying through a session looks and feels like holding a stack of 3x5 index cards (Ken, 2026-12-25). The card has a name, a topic grouping such as a person's name, and several prayers written on it.

## Today

The session shows one prayer per screen: small card name, large prayer title and details at the top, blank below. Close, the "3 of 16" count and the auto-advance menu sit in the top bar. Previous, Mark Answered, Pause or Resume (only while auto-advance runs) and Next sit in the bottom bar as icons. It ends on a completion screen with Done. The layout is the same on every device, so iPad and an open Duo are mostly empty.

## Two layouts to compare

Draw both on iPhone so Ken can choose.

- **Layout A, one prayer per card face.** The card's name on the header line, one prayer below it. The next prayer of the same card is the next face.
- **Layout B, one card per screen.** The card's name on the header line, and all of its prayers in this session listed below it. Recommended.

Rules for layout B:

- A card whose prayers don't fit continues on another face of the same card, marked "1 of 2" beside the card's name. Text never shrinks to fit and a prayer is never split between faces, because a real card would continue on a second card.
- A single prayer too long for one face gets its own face, which scrolls.
- At accessibility text sizes a face holds one prayer, which is layout A.

Every screen after the comparison is drawn in layout B.

## Requirements

- The card reads as an index card: 5 by 3 landscape proportions where the screen is wide enough, taller on a portrait iPhone, a red header rule under the card's name, faint blue ruled lines, square-ish corners, and the edges of the remaining cards visible behind it. The stack gets thinner as the session goes on.
- Prayer text uses the system font at Dynamic Type sizes. The card name is a title style. Prayer titles are the most prominent text in the body, with details below each in a secondary style. No handwriting font, because it hurts legibility.
- The background around the card carries a light olive tint from the app's accent color. Dark mode uses a dark card with adjusted rules, not a white card.
- Swiping the top card away brings up the next one. Previous brings the last card back. With Reduce Motion on, the cards cross-fade.
- The controls are a labelled bottom bar: Previous, Pause or Resume while auto-advance runs, and Next as the prominent button. Every control is at least 44 by 44 pt. Standard SwiftUI toolbar controls.
- Mark Answered acts on one prayer. In layout B each prayer has its own circle control on its line, 44 by 44 pt, which fills with a checkmark when answered. An answered prayer stays on the card until the person moves on, and tapping the checkmark again undoes it.
- The top bar keeps Close (the system X), the position in the session, and the auto-advance menu (Auto Advance on or off, and 30 Seconds, 1 Minute or 2 Minutes). In layout B the position counts cards, "Card 2 of 6", and the interval applies to each face.
- Moving on from a face records every prayer on it as prayed.
- The end of the stack shows the completion screen: "You've prayed through all your cards" and a full-width Done.
- The word is "prayer", never "request".

## Devices and states to draw

- iPhone portrait: layout A, layout B, layout B in dark mode, a card that continues on a second face, one prayer answered with auto-advance running, the largest accessibility text size, and completion.
- iPhone landscape, layout B. Prayer Time may rotate when Allow Landscape is on.
- iPad: portrait and landscape. One large card, centered, not stretched to the edges. Text lines stay readable in length.
- iPhone Duo, first-class support, the same level of tailoring as iPhone and iPad:
  - Closed, 466 by 678 pt portrait. The system moves toolbar symbols to a side rail here.
  - Closed in landscape, 678 by 466 pt, during a session with Allow Landscape on.
  - Open wide, 951 by 669 pt, and open tall, 669 by 951 pt.
  - Half folded wide: the fold runs down the middle. The current card sits on one half and the next card on the other. No text or control crosses the fold.
  - Half folded tall: the fold runs across the middle. The card sits on the upper half, the controls on the lower half.
  - Folding or unfolding keeps the current card, the answered marks and the auto-advance state.

## Out of scope

- The dialogs that start Prayer Time (All, Choose Cards, By Collection, By Tags).
- Jumping to a card in the middle of a session.
