import Foundation
import Observation
import PrayerKit
import SwiftUI

/// The places VoiceOver focus can be that a move cares about. A face is keyed by its id.
nonisolated enum PrayerCardFocus: Hashable, Sendable {
    case name(face: Int64)
    case faceNumber(face: Int64)
    case title(prayer: Int64)
    case details(prayer: Int64)
    case checkbox(prayer: Int64)
    case more(prayer: Int64)
    case answeredMark(prayer: Int64)
    case checkedLine(face: Int64)
    case completionTitle
    case previous, pauseResume, next, done
}

@Observable
final class PrayerSession: Identifiable {
    #if DEBUG
    static let debugArgument = "-prayerSession"
    static let debugAutoArgument = "-prayerSessionAuto"
    #endif

    static let autoIntervals = [30, 60, 120]

    static func autoInterval(stored: Int) -> Int {
        autoIntervals.contains(stored) ? stored : 30
    }

    /// One card face: the card's name and the prayers that fit under it.
    nonisolated struct Face: Equatable, Sendable {
        /// The card's place among the session's cards, from 0.
        let cardIndex: Int
        let cardTitle: String
        /// This face's place among its card's faces, from 1.
        let number: Int
        let count: Int
        let items: [PrayerListItem]

        var id: Int64 { items[0].record.id }
    }

    /// What the screen measures for the face split. Name heights are keyed by card id, prayer heights by prayer id.
    nonisolated struct FaceMeasurements: Equatable, Sendable {
        var faceSize = CGSize.zero
        var spacing: CGFloat = 0
        var isAccessibilitySize = false
        var nameHeights: [Int64: CGFloat] = [:]
        /// The name with the face number beside it, which can wrap a long name.
        var numberedNameHeights: [Int64: CGFloat] = [:]
        var prayerHeights: [Int64: CGFloat] = [:]
        /// The line about checked prayers at the bottom of a card.
        var checkedLineHeight: CGFloat = 0
    }

    /// One of the session's cards, as the sheet of cards lists it.
    nonisolated struct SessionCard: Identifiable, Equatable, Sendable {
        let id: Int64
        /// The card's place among the session's cards, from 0.
        let index: Int
        let title: String
    }

    /// Cards that follow one another in one collection. Nil is Loose Cards.
    nonisolated struct CollectionRun: Identifiable, Equatable, Sendable {
        let collection: CardBoxRecord?
        var cards: [SessionCard]

        // Not a card's id, which a list would scroll to in place of that card's row.
        var id: [Int64] { [cards[0].id] }
    }

    let items: [PrayerListItem]
    /// Cards in order of first appearance in the session, each with its prayers in session order.
    @ObservationIgnored let cards: [[PrayerListItem]]
    /// Keyed by card id. A card with none is in Loose Cards.
    @ObservationIgnored private let collections: [Int64: CardBoxRecord]
    private(set) var faces: [Face]
    private(set) var faceIndex = 0
    /// Counts moves to another face. The countdown restarts on these and on no other change of `faceIndex`.
    private(set) var moves = 0
    private(set) var answeredIds: Set<Int64>
    private var checkedIds: Set<Int64> = []
    var errorMessage: String?
    /// Apart from `errorMessage`, so neither alert overwrites the other's text.
    private(set) var recordingFailure: String?
    var showsRecordingFailure: Bool {
        get { recordingFailure != nil }
        set { if !newValue { recordingFailure = nil } }
    }

    @ObservationIgnored private let recordPrayed: ([Int64]) throws -> Void
    @ObservationIgnored private let markAnsweredWrite: (Int64) throws -> Void
    @ObservationIgnored private let markActiveWrite: (Int64) throws -> Void
    @ObservationIgnored private let reconcile: () -> Void
    @ObservationIgnored private let announce: @MainActor (String) -> Void
    // The completion screen is taller than a face, so faces measured there are measured again after going back.
    @ObservationIgnored private var measuredAtEnd = false
    @ObservationIgnored private var showsLastFace = false
    // The first prayer of the face the last move showed, or nil before any move. Every regrouping reads this
    // one: taken from the face on screen, a grow and then a shrink would go back to prayers already recorded.
    @ObservationIgnored private var movedToId: Int64?
    private var recordedIds: Set<Int64> = []
    /// The cards that have been the current face.
    private var shownCards: Set<Int> = [0]
    // The card a failed write was on the way to, or nil when it was on the way to the next face.
    @ObservationIgnored private var failedCard: Int?

    var face: Face? { faces.indices.contains(faceIndex) ? faces[faceIndex] : nil }
    /// The face Next brings up. There is none on the last face.
    var nextFace: Face? { faces.indices.contains(faceIndex + 1) ? faces[faceIndex + 1] : nil }
    var isComplete: Bool { faceIndex >= faces.count }
    var isFirst: Bool { faceIndex == 0 }
    var cardCount: Int { cards.count }
    var canAutoAdvance: Bool { !isComplete }

    /// The current card's collection, which completion does not show.
    var collectionName: String? {
        face.map { collection(ofCard: $0.cardIndex)?.name ?? String(localized: "Loose Cards") }
    }

    /// A session over one card has nowhere to go.
    var canChooseCard: Bool { cardCount > 1 }

    var collectionRuns: [CollectionRun] {
        cards.enumerated().reduce(into: []) { runs, entry in
            let (index, prayers) = entry
            let card = SessionCard(id: prayers[0].record.prayerCardId, index: index, title: prayers[0].cardTitle)
            let collection = collection(ofCard: index)
            if let last = runs.indices.last, runs[last].collection?.id == collection?.id {
                runs[last].cards.append(card)
            } else {
                runs.append(CollectionRun(collection: collection, cards: [card]))
            }
        }
    }

    /// True once every prayer on the card has been recorded in this session.
    func isPrayed(card index: Int) -> Bool {
        cards[index].allSatisfy { recordedIds.contains($0.record.id) }
    }

    var completionMessage: String {
        shownCards.count < cards.count
            ? String(localized: "You've reached the end of your cards")
            : String(localized: "You've prayed through all your cards")
    }

    private func collection(ofCard index: Int) -> CardBoxRecord? {
        collections[cards[index][0].record.prayerCardId]
    }

    enum BarControl: Equatable { case previous, pauseResume, next }

    /// The bottom bar from its leading edge. Empty on completion, which has no bar.
    func barControls(isAuto: Bool) -> [BarControl] {
        if isComplete { return [] }
        return isAuto ? [.previous, .pauseResume, .next] : [.previous, .next]
    }

    var positionAnnouncement: String {
        guard let face else { return String(localized: "Prayer session complete") }
        if face.count > 1 {
            return String(localized: """
                Card \(face.cardIndex + 1) of \(cardCount). \(face.cardTitle). \(face.number) of \(face.count)
                """)
        }
        return String(localized: "Card \(face.cardIndex + 1) of \(cardCount). \(face.cardTitle)")
    }

    /// Where VoiceOver focus goes once a move is on screen, from where it was before. Nil leaves it alone.
    func focus(afterMoveFrom held: PrayerCardFocus?) -> PrayerCardFocus? {
        guard let held else { return nil }
        // Completion takes the bar's controls away as well as the card.
        guard let face else { return .completionTitle }
        switch held {
        case .previous, .pauseResume, .next: return nil
        case .name, .faceNumber, .title, .details, .checkbox, .more, .answeredMark, .checkedLine, .completionTitle,
             .done:
            return .name(face: face.id)
        }
    }

    init?(
        items: [PrayerListItem],
        collections: [Int64: CardBoxRecord] = [:],
        recordPrayed: @escaping ([Int64]) throws -> Void,
        markAnswered: @escaping (Int64) throws -> Void,
        markActive: @escaping (Int64) throws -> Void,
        reconcile: @escaping () -> Void = {},
        announce: @escaping @MainActor (String) -> Void = HighPriorityAnnouncement.post
    ) {
        guard !items.isEmpty else { return nil }
        let byCard = Dictionary(grouping: items, by: \.record.prayerCardId)
        var seen: Set<Int64> = []
        let cards = items.compactMap { item in
            seen.insert(item.record.prayerCardId).inserted ? byCard[item.record.prayerCardId] : nil
        }
        self.items = items
        self.cards = cards
        self.collections = collections
        faces = cards.enumerated().map { index, prayers in
            Face(cardIndex: index, cardTitle: prayers[0].cardTitle, number: 1, count: 1, items: prayers)
        }
        answeredIds = Set(items.filter(\.record.isAnswered).map(\.record.id))
        self.recordPrayed = recordPrayed
        self.markAnsweredWrite = markAnswered
        self.markActiveWrite = markActive
        self.reconcile = reconcile
        self.announce = announce
    }

    /// Runs the items by collection, or in the order given with `keepsOrder`. Throws when the collections can't
    /// be read.
    convenience init?(
        items: [PrayerListItem], database: PrayerDatabase, keepsOrder: Bool = false,
        now: @escaping () -> Date = { .now }, reconcile: @escaping () -> Void = {}
    ) throws {
        let list = try database.cardList(isSessionUnlocked: true)
        let collections = list.sections.flatMap { section in
            section.box.map { box in section.cards.map { ($0.card.id, box) } } ?? []
        }
        let recorder = PrayerInteractionRecorder(database: database)
        let store = PrayerStore(database: database)
        self.init(
            items: keepsOrder ? items : items.arranged(by: list),
            collections: Dictionary(uniqueKeysWithValues: collections),
            recordPrayed: { try recorder.recordPrayed(prayerIds: $0, now: now()) },
            markAnswered: { try store.markAnswered(id: $0, now: now()) },
            markActive: { try store.markActive(id: $0, now: now()) },
            reconcile: reconcile)
    }

    /// True when any prayer would be hidden by a locked session; a read failure counts as protected.
    func holdsProtectedPrayers(database: PrayerDatabase) -> Bool {
        ProtectedContent(database: database).hidesAnyPrayer(items.map(\.record.id))
    }

    func isAnswered(_ item: PrayerListItem) -> Bool {
        answeredIds.contains(item.record.id)
    }

    /// A prayer's "I Prayed" box. Held by prayer id, so a new face split keeps it.
    subscript(isChecked id: Int64) -> Bool {
        get { checkedIds.contains(id) }
        set {
            if newValue {
                checkedIds.insert(id)
            } else {
                checkedIds.remove(id)
            }
        }
    }

    /// With none or all of a face checked, moving on records all of it, so there is nothing to say.
    func showsCheckedLine(for face: Face) -> Bool {
        let checked = face.items.count { checkedIds.contains($0.record.id) }
        return checked > 0 && checked < face.items.count
    }

    static func checkboxLabel(_ title: String) -> String {
        String(localized: "I Prayed, \(title)")
    }

    static func moreLabel(_ title: String) -> String {
        String(localized: "More, \(title)")
    }

    /// Fills faces with whole prayers in order. A prayer taller than a face has one to itself, which scrolls.
    static func faceRanges(
        prayerHeights: [CGFloat], spacing: CGFloat, available: CGFloat, isAccessibilitySize: Bool
    ) -> [Range<Int>] {
        if isAccessibilitySize { return prayerHeights.indices.map { $0..<$0 + 1 } }
        var ranges: [Range<Int>] = []
        var start = 0
        var used: CGFloat = 0
        for (index, height) in prayerHeights.enumerated() {
            if index > start && used + spacing + height > available {
                ranges.append(start..<index)
                start = index
                used = height
            } else {
                used += index > start ? spacing + height : height
            }
        }
        if start < prayerHeights.count { ranges.append(start..<prayerHeights.count) }
        return ranges
    }

    /// Splits the cards into faces again and shows the face that holds the first prayer the last move showed.
    /// Nothing is recorded and it is no move. Without every height it changes nothing.
    func regroup(_ measurements: FaceMeasurements) {
        if isComplete { measuredAtEnd = true }
        guard measurements.faceSize.height > 0 else { return }
        var regrouped: [Face] = []
        for (cardIndex, prayers) in cards.enumerated() {
            let cardId = prayers[0].record.prayerCardId
            let heights = prayers.compactMap { measurements.prayerHeights[$0.record.id] }
            guard heights.count == prayers.count, let name = measurements.nameHeights[cardId],
                  let numberedName = measurements.numberedNameHeights[cardId]
            else { return }
            // The checked line's room is kept whether or not it shows, so checking a box moves nothing.
            func split(under nameHeight: CGFloat) -> [Range<Int>] {
                Self.faceRanges(
                    prayerHeights: heights, spacing: measurements.spacing,
                    available: measurements.faceSize.height - nameHeight - measurements.spacing
                        - measurements.checkedLineHeight,
                    isAccessibilitySize: measurements.isAccessibilitySize)
            }
            var ranges = split(under: name)
            if ranges.count > 1 { ranges = split(under: numberedName) }
            regrouped += ranges.enumerated().map { index, range in
                Face(
                    cardIndex: cardIndex, cardTitle: prayers[0].cardTitle, number: index + 1, count: ranges.count,
                    items: Array(prayers[range]))
            }
        }
        guard regrouped != faces else { return }
        let wasComplete = isComplete
        faces = regrouped
        if wasComplete {
            faceIndex = faces.count
        } else if showsLastFace {
            faceIndex = faces.count - 1
        } else {
            faceIndex = faces.firstIndex { $0.items.contains { $0.record.id == movedToId } } ?? 0
        }
    }

    func next() {
        leaveFace(for: nil)
    }

    /// Goes to the first face of the card at `index`, recording the face left. The current card stays as it is.
    func goToCard(_ index: Int) {
        guard let face, index != face.cardIndex else { return }
        leaveFace(for: index)
    }

    /// The failed move again, from the face then on screen.
    func tryAgain() {
        if let failedCard {
            goToCard(failedCard)
        } else {
            next()
        }
    }

    /// Makes the failed move without a write, so a write that keeps failing strands nobody.
    func continueWithoutRecording() {
        guard face != nil else { return }
        move(by: step(to: failedCard))
    }

    private func leaveFace(for card: Int?) {
        guard let face else { return }
        let shown = face.items.map(\.record.id)
        let checked = shown.filter(checkedIds.contains)
        let ids = checked.isEmpty ? shown : checked
        do {
            try recordPrayed(ids)
        } catch {
            failedCard = card
            recordingFailure = error.localizedDescription
            return
        }
        recordedIds.formUnion(ids)
        move(by: step(to: card))
    }

    // Nil is the next face.
    private func step(to card: Int?) -> Int {
        guard let card, let first = faces.firstIndex(where: { $0.cardIndex == card }) else { return 1 }
        return first - faceIndex
    }

    /// A failure pauses a running auto-advance, so the timer makes no second try behind the alert.
    static func isPaused(_ isPaused: Bool, isAuto: Bool, recordingFailed: Bool) -> Bool {
        isPaused || (isAuto && recordingFailed)
    }

    func previous() {
        guard faceIndex > 0 else { return }
        let goesToLast = isComplete && measuredAtEnd
        move(by: -1)
        showsLastFace = goesToLast
    }

    func toggleAnswered(_ item: PrayerListItem) {
        let id = item.record.id
        let wasAnswered = isAnswered(item)
        do {
            if wasAnswered {
                try markActiveWrite(id)
            } else {
                try markAnsweredWrite(id)
            }
        } catch {
            errorMessage = error.localizedDescription
            return
        }
        reconcile()
        let announcement: String
        if wasAnswered {
            answeredIds.remove(id)
            announcement = String(localized: "\(item.record.title) marked as active")
        } else {
            answeredIds.insert(id)
            announcement = String(localized: "\(item.record.title) marked as answered")
        }
        announce(announcement)
    }

    private func move(by step: Int) {
        faceIndex += step
        movedToId = face?.id
        if let face { shownCards.insert(face.cardIndex) }
        failedCard = nil
        moves += 1
        measuredAtEnd = false
        showsLastFace = false
        announce(positionAnnouncement)
    }
}
