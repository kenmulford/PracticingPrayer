import SwiftUI

/// The layout Prayer Time takes from its view's size and a Duo's fold.
nonisolated enum PrayerTimeLayout: Equatable, Sendable {
    /// An iPhone or an iPad.
    case flat
    case closedTall, closedWide, openWide, openTall, halfFoldedWide, halfFoldedTall

    /// A fold, flat ones included, marks an open Duo.
    static func pick(size: CGSize, fold: FoldLayout.Fold?) -> PrayerTimeLayout {
        if let fold {
            if fold.runsTopToBottom { return fold.isHalfFolded ? .halfFoldedWide : .openWide }
            return fold.isHalfFolded ? .halfFoldedTall : .openTall
        }
        // A closed Duo, 466 by 678 pt, is wider than any iPhone, 440 pt at most, and shorter than the smallest
        // iPad, 1133 pt.
        let short = min(size.width, size.height)
        let long = max(size.width, size.height)
        guard short > 440, short <= 500, long <= 720 else { return .flat }
        return size.width > size.height ? .closedWide : .closedTall
    }

    /// The largest card a Duo draws, which the space it has can make smaller. Nil leaves an iPhone and an iPad to
    /// their size classes.
    var largestCard: CGSize? {
        switch self {
        case .flat: nil
        case .closedTall: CGSize(width: CGFloat.infinity, height: .infinity)
        case .closedWide: CGSize(width: 566, height: 372)
        case .openWide: CGSize(width: 760, height: 456)
        case .openTall: CGSize(width: 600, height: 400)
        case .halfFoldedWide: CGSize(width: 400, height: 570)
        case .halfFoldedTall: CGSize(width: 600, height: 352)
        }
    }

    /// Held wide, no button may cross the fold and folding moves nothing.
    var endsOnLeadingSide: Bool { self == .openWide || self == .halfFoldedWide }
}

/// Where the card sits between the bars: its size, and the layout it was measured in.
nonisolated struct PrayerCardSlot: Equatable, Sendable {
    var layout = PrayerTimeLayout.flat
    var size = CGSize.zero

    /// The completion screen has no bottom bar, so its height is not a card's, unless a fold changed the layout
    /// under it.
    func taking(_ new: PrayerCardSlot, isComplete: Bool) -> PrayerCardSlot {
        guard isComplete, new.layout == layout else { return new }
        return PrayerCardSlot(layout: layout, size: CGSize(width: new.size.width, height: size.height))
    }
}
