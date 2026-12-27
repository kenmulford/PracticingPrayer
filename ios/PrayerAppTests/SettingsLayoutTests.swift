import SwiftUI
import Testing
@testable import PrayerApp

@MainActor
struct SettingsLayoutTests {
    private nonisolated static let topToBottom = CGRect(x: 455, y: 0, width: 40, height: 669)
    private nonisolated static let leftToRight = CGRect(x: 0, y: 455, width: 669, height: 40)

    // Compact is a closed Duo, and regular with no fold is an iPad in either orientation.
    @Test(arguments: [UserInterfaceSizeClass.compact, .regular])
    func `A closed Duo and an iPad are one column`(sizeClass: UserInterfaceSizeClass) {
        #expect(SettingsLayout.pick(horizontalSizeClass: sizeClass, fold: nil) == SettingsLayout())
    }

    @Test(arguments: [false, true])
    func `An open Duo held wide takes two columns that meet at the fold`(isHalfFolded: Bool) {
        let fold = FoldLayout.Fold(frame: Self.topToBottom, isHalfFolded: isHalfFolded)

        let layout = SettingsLayout.pick(horizontalSizeClass: .regular, fold: fold)

        #expect(
            layout == SettingsLayout(
                arrangement: .twoColumns, leadingWidth: 475, foldMargin: fold.splitColumnMargin))
    }

    @Test(arguments: [
        (false, FoldLayout.Arrangement.oneColumn),
        (true, .splitAboveAndBelow),
    ])
    func `An open Duo held tall splits above and below only half folded`(
        isHalfFolded: Bool, arrangement: FoldLayout.Arrangement
    ) {
        let fold = FoldLayout.Fold(frame: Self.leftToRight, isHalfFolded: isHalfFolded)

        let layout = SettingsLayout.pick(horizontalSizeClass: .regular, fold: fold)

        #expect(layout == SettingsLayout(arrangement: arrangement))
    }
}
