import SwiftUI
import Testing
import UIKit
@testable import PrayerApp

@MainActor
struct PrayerTimeLayoutTests {
    // An open Duo held wide and held tall, each with its fold across the middle.
    private nonisolated static let openWide = CGSize(width: 951, height: 669)
    private nonisolated static let openTall = CGSize(width: 669, height: 951)
    private nonisolated static let topToBottom = CGRect(x: 455, y: 0, width: 40, height: 669)
    private nonisolated static let leftToRight = CGRect(x: 0, y: 455, width: 669, height: 40)

    @Test(arguments: [
        (openWide, topToBottom, false, PrayerTimeLayout.openWide),
        (openTall, leftToRight, false, .openTall),
        (openWide, topToBottom, true, .halfFoldedWide),
        (openTall, leftToRight, true, .halfFoldedTall),
    ])
    func `Each open Duo state takes its layout from the fold`(
        size: CGSize, frame: CGRect, isHalfFolded: Bool, layout: PrayerTimeLayout
    ) {
        let fold = FoldLayout.Fold(frame: frame, isHalfFolded: isHalfFolded)

        #expect(PrayerTimeLayout.pick(size: size, fold: fold) == layout)
    }

    @Test(arguments: [
        (CGSize(width: 466, height: 678), PrayerTimeLayout.closedTall),
        (CGSize(width: 678, height: 466), .closedWide),
        // iPhones, held both ways
        (CGSize(width: 375, height: 667), .flat),
        (CGSize(width: 440, height: 956), .flat),
        (CGSize(width: 956, height: 440), .flat),
        // iPads, held both ways
        (CGSize(width: 744, height: 1133), .flat),
        (CGSize(width: 1032, height: 1376), .flat),
        (CGSize(width: 1376, height: 1032), .flat),
    ])
    func `Without a fold the size tells a closed Duo from an iPhone and an iPad`(
        size: CGSize, layout: PrayerTimeLayout
    ) {
        #expect(PrayerTimeLayout.pick(size: size, fold: nil) == layout)
    }

    // The space is what each state leaves between its bars, and an open Duo has a regular width and height.
    @Test(arguments: [
        (PrayerTimeLayout.closedTall, CGSize(width: 394, height: 600), CGSize(width: 362, height: 562)),
        (.closedWide, CGSize(width: 606, height: 420), CGSize(width: 574, height: 376)),
        (.openWide, CGSize(width: 879, height: 600), CGSize(width: 847, height: 550)),
        (.openTall, CGSize(width: 669, height: 800), CGSize(width: 637, height: 756)),
        // The half's row already pads the card.
        (.halfFoldedWide, CGSize(width: 439, height: 620), CGSize(width: 439, height: 580)),
        (.halfFoldedTall, CGSize(width: 669, height: 400), CGSize(width: 637, height: 356)),
    ])
    func `Each Duo state fills its space, with the iPhone's text`(
        layout: PrayerTimeLayout, space: CGSize, card: CGSize
    ) {
        for sizeClass in [UserInterfaceSizeClass.compact, .regular] {
            let size = IndexCardStackSize.pick(
                space: space, horizontal: sizeClass, vertical: sizeClass, isAccessibilitySize: false, layout: layout)

            #expect(size.card == card)
            #expect(size.textScale == 1)
            #expect(!size.isLarge)
        }
    }

    // The edges reach 20 pt below a 468 pt card, and as much is kept above it.
    @Test func `A Duo's card is capped by the space it has`() {
        let size = IndexCardStackSize.pick(
            space: CGSize(width: 500, height: 300), horizontal: .regular, vertical: .regular,
            isAccessibilitySize: false, layout: .openTall)

        #expect(size.card == CGSize(width: 468, height: 260))
    }

    @Test(arguments: [
        (PrayerTimeLayout.openWide, true), (.halfFoldedWide, true), (.openTall, false), (.halfFoldedTall, false),
        (.closedTall, false), (.closedWide, false), (.flat, false),
    ])
    func `The completion screen keeps to the leading side of an open Duo held wide`(
        layout: PrayerTimeLayout, keepsLeading: Bool
    ) {
        #expect(layout.endsOnLeadingSide == keepsLeading)
    }

    @Test(arguments: [
        // A card's screen reports its new size.
        (false, PrayerTimeLayout.flat, CGSize(width: 400, height: 700)),
        // The completion screen has no bottom bar, so its height is not a card's.
        (true, .flat, CGSize(width: 400, height: 600)),
        // Unless a fold changed the layout under it.
        (true, .openTall, CGSize(width: 400, height: 700)),
    ])
    func `The card's place keeps its height on the completion screen until the layout changes`(
        isComplete: Bool, layout: PrayerTimeLayout, size: CGSize
    ) {
        let slot = PrayerCardSlot(layout: .flat, size: CGSize(width: 390, height: 600))
        let measured = PrayerCardSlot(layout: layout, size: CGSize(width: 400, height: 700))

        #expect(slot.taking(measured, isComplete: isComplete) == PrayerCardSlot(layout: layout, size: size))
    }

    @Test(arguments: [false, true])
    func `The large buttons are 120 pt tall, with and without Pause`(isAuto: Bool) {
        let controls = PrayerTimeLargeControls(
            controls: isAuto ? [.previous, .pauseResume, .next] : [.previous, .next], isFirst: false,
            isPaused: false, previous: {}, pauseResume: {}, next: {})

        let size = UIHostingController(rootView: controls).sizeThatFits(in: CGSize(width: 669, height: 1000))

        #expect(abs(size.height - 120) < 1)
        #expect(size.width <= 669)
    }
}
