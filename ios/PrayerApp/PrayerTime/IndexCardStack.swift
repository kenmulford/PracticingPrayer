import PrayerKit
import SwiftUI

/// The card's size for the space between the bars, and whether its text and circles are the larger ones.
nonisolated struct IndexCardStackSize: Equatable, Sendable {
    let card: CGSize
    let isLarge: Bool

    var textScale: CGFloat { isLarge ? 1.45 : 1 }
    var circleSide: CGFloat { isLarge ? 60 : 44 }
    var nameHeight: CGFloat { isLarge ? 96 : 64 }

    static func pick(
        space: CGSize, horizontal: UserInterfaceSizeClass?, vertical: UserInterfaceSizeClass?,
        isAccessibilitySize: Bool, layout: PrayerTimeLayout = .flat
    ) -> IndexCardStackSize {
        // A Duo draws the iPhone's text whatever its size class.
        let isLarge = layout == .flat && horizontal == .regular && vertical == .regular
        // Half folded wide, the space is already inside the margins of its half.
        var side: CGFloat = layout == .halfFoldedWide ? 0 : 16
        let largest: CGSize
        if let named = layout.largestCard {
            largest = named
        } else if isLarge {
            largest = CGSize(width: space.height > space.width ? 940 : 1100, height: 664)
        } else if vertical == .compact {
            largest = CGSize(width: 560, height: 336)
        } else {
            side = isAccessibilitySize ? 16 : 22
            largest = CGSize(width: CGFloat.infinity, height: isAccessibilitySize ? 680 : 610)
        }
        let width = min(largest.width, max(0, space.width - 2 * side))
        // The card is centered, so the room its edges need under it is kept above it too.
        let height = min(largest.height, max(0, space.height - 2 * IndexCardEdge.reach(cardWidth: width)))
        return IndexCardStackSize(card: CGSize(width: width, height: height), isLarge: isLarge)
    }
}

/// Where an edge sits under the card.
nonisolated struct IndexCardEdge: Sendable {
    let x: CGFloat
    let y: CGFloat
    let degrees: Double

    /// The nearest first, as the frames of layout B draw them.
    static let all = [
        IndexCardEdge(x: 2, y: 5, degrees: 0.5),
        IndexCardEdge(x: -4, y: 9, degrees: -1.1),
        IndexCardEdge(x: 5, y: 14, degrees: 1.4),
    ]

    /// How far the lowest edge shows below a card of this width.
    static func reach(cardWidth: CGFloat) -> CGFloat {
        let lowest = all[2]
        return (lowest.y + cardWidth / 2 * sin(lowest.degrees * .pi / 180)).rounded(.up)
    }
}

/// What a drag across the card does.
nonisolated enum IndexCardSwipe: Equatable, Sendable {
    case next, previous

    static func isAcross(_ translation: CGSize) -> Bool {
        abs(translation.width) > abs(translation.height)
    }

    /// A short drag, or one more down than across, moves no card, so the card can scroll.
    static func pick(_ translation: CGSize) -> IndexCardSwipe? {
        guard isAcross(translation), abs(translation.width) > 50 else { return nil }
        return translation.width < 0 ? .next : .previous
    }
}

/// The session's cards as a stack: the face on screen, with an edge under it for each face still to come.
struct IndexCardStack: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    let session: PrayerSession
    let size: IndexCardStackSize
    let line: CGFloat
    /// How far left a card goes to leave the screen, past any safe area inset.
    let exit: CGFloat
    let isSwiping: Bool
    /// Off where the faces still to come lie beside the card.
    var showsEdges = true
    let focus: AccessibilityFocusState<PrayerCardFocus?>.Binding

    static func edgeCount(faceIndex: Int, faceCount: Int) -> Int {
        max(0, min(IndexCardEdge.all.count, faceCount - 1 - faceIndex))
    }

    var body: some View {
        ZStack {
            ForEach(shownFaces, id: \.element.id) { index, face in
                IndexCardFace(
                    session: session, face: face, size: size, line: line, isSwiping: isSwiping,
                    isBeside: index != session.faceIndex, focus: focus)
                    .offset(x: index < session.faceIndex ? -exit : 0)
                    .zIndex(Double(-index))
                    .transition(reduceMotion ? .opacity : .identity)
                    .allowsHitTesting(index == session.faceIndex)
            }
        }
        .frame(width: size.card.width, height: size.card.height)
        .background {
            if showsEdges {
                IndexCardEdges(count: Self.edgeCount(faceIndex: session.faceIndex, faceCount: session.faces.count))
            }
        }
    }

    /// Without Reduce Motion the faces on both sides are there to slide: the one before waits off the screen
    /// and the one after lies under the top card.
    private var shownFaces: [(offset: Int, element: PrayerSession.Face)] {
        let neighbors = reduceMotion ? 0 : 1
        return session.faces.enumerated().filter { abs($0.offset - session.faceIndex) <= neighbors }
    }
}

/// The face Next brings up, to read and not to act on, over an edge for each face after it.
struct IndexCardPreview: View {
    let session: PrayerSession
    let face: PrayerSession.Face
    let size: IndexCardStackSize
    let line: CGFloat

    var body: some View {
        IndexCardFace(
            session: session, face: face, size: size, line: line, isSwiping: false, isPreview: true)
            .foregroundStyle(.secondaryText)
            .id(face.id)
            .background {
                IndexCardEdges(
                    count: IndexCardStack.edgeCount(
                        faceIndex: session.faceIndex + 1, faceCount: session.faces.count))
            }
    }
}

private struct IndexCardEdges: View {
    let count: Int

    var body: some View {
        ZStack {
            // The farthest first, so each nearer edge lies on it.
            ForEach((0..<count).reversed(), id: \.self) { index in
                let edge = IndexCardEdge.all[index]
                IndexCardSheet()
                    .rotationEffect(.degrees(edge.degrees))
                    .offset(x: edge.x, y: edge.y)
            }
        }
        .accessibilityHidden(true)
    }
}

/// One face of a card. The name stays above the prayers, which scroll.
private struct IndexCardFace: View {
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @Environment(\.verticalSizeClass) private var verticalSizeClass
    let session: PrayerSession
    let face: PrayerSession.Face
    let size: IndexCardStackSize
    let line: CGFloat
    let isSwiping: Bool
    var isPreview = false
    /// The face before or after the one on screen.
    var isBeside = false
    var focus: AccessibilityFocusState<PrayerCardFocus?>.Binding?
    @State private var nameHeight: CGFloat = 0

    private var isHiddenFromAccessibility: Bool { isBeside || isPreview }

    // A name that stayed put here would leave the prayers no room.
    private var scrollsName: Bool {
        (dynamicTypeSize.isAccessibilitySize && verticalSizeClass == .compact) || nameHeight > size.card.height / 2
    }

    var body: some View {
        VStack(spacing: 0) {
            if !scrollsName { name }
            ScrollView {
                VStack(spacing: 0) {
                    if scrollsName { name }
                    VStack(alignment: .leading, spacing: line) {
                        ForEach(face.items, id: \.record.id) { item in
                            IndexCardPrayer(
                                session: session, item: item, size: size, line: line, isSwiping: isSwiping,
                                isPreview: isPreview, focus: focus)
                        }
                    }
                    .indexCardColumn()
                    .padding(.bottom, line)
                    // The rules run on below a short face, to the bottom of the card.
                    .background(alignment: .top) {
                        IndexCardRules(spacing: line).padding(.bottom, -size.card.height)
                    }
                }
            }
            .scrollBounceBehavior(.basedOnSize)
        }
        // The scrolling text stays off the card's bottom border.
        .padding(.bottom, 1)
        .frame(width: size.card.width, height: size.card.height)
        .clipShape(.rect(cornerRadius: 8))
        .background {
            IndexCardBackground(
                row: .pick(isHeader: false, isFirst: true, isLast: true), isSelected: false, isStacked: false)
        }
        .accessibilityElement(children: .contain)
        // UI tests read the hierarchy, which lists a container by its identifier even when it is hidden.
        .accessibilityIdentifier(isHiddenFromAccessibility ? "" : "PrayerSession_Card")
        .accessibilityHidden(isHiddenFromAccessibility)
    }

    private var name: some View {
        IndexCardName(
            title: face.cardTitle, number: face.number, count: face.count, size: size,
            isHiddenFromAccessibility: isHiddenFromAccessibility, focus: focus, faceId: face.id)
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { nameHeight = $0 }
    }
}

/// The blue rules of a card, one under each line.
private struct IndexCardRules: View {
    let spacing: CGFloat

    var body: some View {
        GeometryReader { area in
            VStack(spacing: 0) {
                ForEach(0..<Int(area.size.height / spacing), id: \.self) { _ in
                    IndexCardRule(rule: .blue)
                        .frame(height: spacing, alignment: .bottom)
                }
            }
        }
    }
}

/// The card's name over its red rule, with the face number beside a card on several faces.
private struct IndexCardName: View {
    let title: String
    let number: Int
    let count: Int
    let size: IndexCardStackSize
    var isHiddenFromAccessibility = false
    var focus: AccessibilityFocusState<PrayerCardFocus?>.Binding?
    var faceId: Int64 = 0

    // Hiding does not take a text out of the hierarchy when it is outside the card's scroll view, so a hidden
    // face's texts also lose their words.
    var body: some View {
        VStack(spacing: 0) {
            HStack(alignment: .firstTextBaseline, spacing: 12) {
                Text(title)
                    .font(.title.bold().scaled(by: size.textScale))
                    .accessibilityAddTraits(.isHeader)
                    .accessibilityLabel(Text(verbatim: ""), isEnabled: isHiddenFromAccessibility)
                    .prayerCardFocus(focus, equals: .name(face: faceId))
                    .frame(maxWidth: .infinity, alignment: .leading)
                if count > 1 {
                    Text("\(number) of \(count)")
                        .font(.subheadline.scaled(by: size.textScale))
                        .monospacedDigit()
                        .foregroundStyle(.secondaryText)
                        .fixedSize()
                        .accessibilityLabel(Text(verbatim: ""), isEnabled: isHiddenFromAccessibility)
                        .prayerCardFocus(focus, equals: .faceNumber(face: faceId))
                }
            }
            .padding(.horizontal, 20)
            .padding(.vertical, 8)
            .frame(minHeight: size.nameHeight - IndexCardRow.Rule.red.thickness, alignment: .bottom)
            IndexCardRule(rule: .red)
        }
        // Beside a scroll view a long name is otherwise offered half the card and truncated.
        .fixedSize(horizontal: false, vertical: true)
    }
}

/// A prayer on a card, whose lines sit on the card's rules.
private struct IndexCardPrayer: View {
    let session: PrayerSession
    let item: PrayerListItem
    let size: IndexCardStackSize
    let line: CGFloat
    let isSwiping: Bool
    var isPreview = false
    var focus: AccessibilityFocusState<PrayerCardFocus?>.Binding?

    var body: some View {
        let isAnswered = session.isAnswered(item)
        // The circle takes one line of the layout, and its touch area reaches below it.
        let touch = max(size.circleSide, line)
        HStack(alignment: .top, spacing: 4) {
            if !isPreview {
                Button {
                    session.toggleAnswered(item)
                } label: {
                    Image(systemName: isAnswered ? "checkmark.circle.fill" : "circle")
                        .font(.title2.scaled(by: size.textScale))
                        .frame(height: line)
                        .frame(minWidth: size.circleSide)
                        .frame(height: touch, alignment: .top)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.borderless)
                // A swipe that starts on the circle must not also mark the prayer.
                .disabled(isSwiping)
                .padding(.bottom, line - touch)
                .accessibilityLabel(PrayerSession.circleLabel(item.record.title, isAnswered: isAnswered))
                .prayerCardFocus(focus, equals: .circle(prayer: item.record.id))
            }
            VStack(alignment: .leading, spacing: 0) {
                Text(item.record.title)
                    .font(.title2.weight(.semibold).scaled(by: size.textScale))
                    .prayerCardFocus(focus, equals: .title(prayer: item.record.id))
                if let details = item.record.details, !details.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    Text(details)
                        .font(.body.scaled(by: size.textScale))
                        .foregroundStyle(.secondaryText)
                        .prayerCardFocus(focus, equals: .details(prayer: item.record.id))
                }
            }
            .lineHeight(.exact(points: line))
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        // Without its circle the text starts under the card's name.
        .padding(.leading, isPreview ? 14 : 0)
    }
}

/// Every name and prayer laid out as the card draws them and never seen, for the heights the face split reads.
struct IndexCardRuler: View {
    let session: PrayerSession
    let size: IndexCardStackSize
    let line: CGFloat
    @Binding var measurements: PrayerSession.FaceMeasurements

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            ForEach(session.cards, id: \.[0].record.prayerCardId) { prayers in
                let card = prayers[0]
                IndexCardName(title: card.cardTitle, number: 1, count: 1, size: size)
                    .onGeometryChange(for: CGFloat.self) { $0.size.height } action: {
                        measurements.nameHeights[card.record.prayerCardId] = $0
                    }
                IndexCardName(title: card.cardTitle, number: prayers.count, count: prayers.count, size: size)
                    .onGeometryChange(for: CGFloat.self) { $0.size.height } action: {
                        measurements.numberedNameHeights[card.record.prayerCardId] = $0
                    }
            }
            ForEach(session.items, id: \.record.id) { item in
                IndexCardPrayer(session: session, item: item, size: size, line: line, isSwiping: false)
                    .indexCardColumn()
                    .onGeometryChange(for: CGFloat.self) { $0.size.height } action: {
                        measurements.prayerHeights[item.record.id] = $0
                    }
            }
        }
        .frame(width: size.card.width)
        .fixedSize(horizontal: false, vertical: true)
        .hidden()
        .accessibilityHidden(true)
    }
}

extension View {
    /// Binds VoiceOver focus where the screen gives a binding. A view passes one, or none, for its whole life.
    @ViewBuilder
    func prayerCardFocus(
        _ focus: AccessibilityFocusState<PrayerCardFocus?>.Binding?, equals value: PrayerCardFocus
    ) -> some View {
        if let focus {
            accessibilityFocused(focus, equals: value)
        } else {
            self
        }
    }
}

private extension View {
    func indexCardColumn() -> some View {
        frame(maxWidth: .infinity, alignment: .leading)
            .padding(.leading, 6)
            .padding(.trailing, 16)
    }
}
