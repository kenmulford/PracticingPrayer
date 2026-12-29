import Observation
import PrayerKit
import SwiftUI

enum DetailPage: Hashable {
    case prayer(Int64)
    case card(Int64)
    case tag(Int64)
    case list
}

/// A Move To choice.
struct CardMove {
    /// Nil checks no row.
    let currentBoxId: Int64?
    /// The one card moved from a list, whose turning protected closes the sheet. A card's page closes its own.
    var cardId: Int64? = nil
    let select: (Int64) -> Void
}

/// A Merge choice.
struct CardMerge {
    /// In the order they were selected.
    let cards: [PrayerCardRecord]
    /// Runs while the sheet is still up, with the new card's id.
    let merged: (Int64) -> Void
}

enum DetailEditorRequest: Identifiable {
    case editPrayer(Int64)
    case addPrayer(cardId: Int64, card: PrayerCardRecord?)
    case editCard(cardId: Int64, card: PrayerCardRecord?)
    case editTag(tagId: Int64, tag: PrayerTagRecord?)
    case moveCards(CardMove)
    case mergeCards(CardMerge)

    /// Whether this sheet names a card picked from a list that a lock may not leave on screen.
    func namesCard(hiddenBy content: ProtectedContent) -> Bool {
        switch self {
        case .moveCards(let move): move.cardId.map(content.hidesCard) ?? false
        case .mergeCards(let merge): merge.cards.contains { content.hidesCard($0.id) }
        case .editPrayer, .addPrayer, .editCard, .editTag: false
        }
    }

    var id: String {
        switch self {
        case .editPrayer(let id): "editPrayer \(id)"
        case .addPrayer(let id, _): "addPrayer \(id)"
        case .editCard(let id, _): "editCard \(id)"
        case .editTag(let id, _): "editTag \(id)"
        case .moveCards: "moveCards"
        case .mergeCards: "mergeCards"
        }
    }

    var page: DetailPage {
        switch self {
        case .editPrayer(let id): .prayer(id)
        case .addPrayer(let id, _), .editCard(let id, _): .card(id)
        case .editTag(let id, _): .tag(id)
        case .moveCards, .mergeCards: .list
        }
    }
}

struct DetailPageActions {
    let reload: () -> Void
    let close: () -> Void
}

/// Presents a detail page's editors from above the page, because folding a Duo rebuilds the page and would
/// take a sheet attached to it, and its unsaved text, with it.
@Observable
final class DetailEditorPresenter {
    var request: DetailEditorRequest?
    @ObservationIgnored private var openedFrom: DetailPage?
    @ObservationIgnored private var actions: DetailPageActions?
    @ObservationIgnored private var lockActions: [DetailPage: () -> Bool] = [:]

    func open(_ request: DetailEditorRequest, from page: DetailPage? = nil, actions: DetailPageActions) {
        openedFrom = page ?? request.page
        self.actions = actions
        self.request = request
    }

    /// A page rebuilt under the open editor takes over, so no result runs on the page it replaced.
    func pageAppeared(_ page: DetailPage, actions: DetailPageActions) {
        if page == openedFrom { self.actions = actions }
    }

    func closePage() {
        actions?.close()
    }

    /// Held here, above the stack, because a page covered by another is told nothing of a lock.
    /// The action answers whether the lock closed the page.
    func onLock(_ page: DetailPage, perform action: @escaping () -> Bool) {
        lockActions[page] = action
    }

    func sessionLocked() {
        for (page, action) in lockActions where action() {
            // What a closed page opened goes with it.
            if page == openedFrom { request = nil }
        }
    }

    func editorDismissed() {
        actions?.reload()
        openedFrom = nil
        actions = nil
    }
}

private struct DetailEditorSheetsModifier: ViewModifier {
    @Environment(AppServices.self) private var services
    @State private var presenter = DetailEditorPresenter()

    func body(content: Content) -> some View {
        content
            .environment(presenter)
            .foldSheet(item: $presenter.request, onDismiss: presenter.editorDismissed) { editor($0) }
            .onChange(of: services.confidential.relockCount) {
                presenter.sessionLocked()
                if presenter.request?.namesCard(hiddenBy: ProtectedContent(services)) == true {
                    presenter.request = nil
                }
            }
    }

    @ViewBuilder
    private func editor(_ request: DetailEditorRequest) -> some View {
        switch request {
        case .editPrayer(let id):
            PrayerEditorView(
                prayerId: id, database: services.database, reminders: services.reminders,
                isSessionUnlocked: services.confidential.isUnlocked
            ) { if $0 == .deleted { presenter.closePage() } }
        case .addPrayer(_, let card):
            PrayerEditorView(
                prayerId: nil, cardId: card?.id, cardTitle: card?.title, database: services.database,
                reminders: services.reminders, isSessionUnlocked: services.confidential.isUnlocked)
        case .editCard(_, let card):
            CardEditorView(
                card: card, database: services.database, preferences: services.preferences,
                isSessionUnlocked: services.confidential.isUnlocked
            ) { outcome in
                if outcome == .deleted || outcome == .archived { presenter.closePage() }
            }
        case .editTag(_, let tag):
            TagEditorView(database: services.database, tag: tag)
        case .moveCards(let move):
            // Read while the sheet renders, so a lock takes Hidden names out of an open one.
            MoveToCollectionSheet(
                collections: CardRowActionsHost<EmptyView>.moveTargets(
                    services.database, isSessionUnlocked: services.confidential.isUnlocked),
                currentBoxId: move.currentBoxId, select: move.select)
        case .mergeCards(let merge):
            MergeCardsSheet(
                merge: merge, database: services.database, preferences: services.preferences,
                reconcile: { services.reconcileReminders() })
        }
    }
}

extension View {
    func detailEditorSheets() -> some View {
        modifier(DetailEditorSheetsModifier())
    }
}
