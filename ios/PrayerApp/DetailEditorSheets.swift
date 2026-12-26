import Observation
import PrayerKit
import SwiftUI

enum DetailPage: Hashable {
    case prayer(Int64)
    case card(Int64)
    case tag(Int64)
}

enum DetailEditorRequest: Identifiable {
    case editPrayer(Int64)
    case addPrayer(cardId: Int64, card: PrayerCardRecord?)
    case editCard(cardId: Int64, card: PrayerCardRecord?)
    case editTag(tagId: Int64, tag: PrayerTagRecord?)

    var id: String {
        switch self {
        case .editPrayer(let id): "editPrayer \(id)"
        case .addPrayer(let id, _): "addPrayer \(id)"
        case .editCard(let id, _): "editCard \(id)"
        case .editTag(let id, _): "editTag \(id)"
        }
    }

    var page: DetailPage {
        switch self {
        case .editPrayer(let id): .prayer(id)
        case .addPrayer(let id, _), .editCard(let id, _): .card(id)
        case .editTag(let id, _): .tag(id)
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
            .sheet(item: $presenter.request, onDismiss: presenter.editorDismissed) { editor($0) }
    }

    @ViewBuilder
    private func editor(_ request: DetailEditorRequest) -> some View {
        switch request {
        case .editPrayer(let id):
            PrayerEditorView(
                prayerId: id, database: services.database, isSessionUnlocked: services.confidential.isUnlocked
            ) { if $0 == .deleted { presenter.closePage() } }
        case .addPrayer(_, let card):
            PrayerEditorView(
                prayerId: nil, cardId: card?.id, cardTitle: card?.title, database: services.database,
                isSessionUnlocked: services.confidential.isUnlocked)
        case .editCard(_, let card):
            CardEditorView(
                card: card, database: services.database, preferences: services.preferences,
                isSessionUnlocked: services.confidential.isUnlocked
            ) { outcome in
                if outcome == .deleted || outcome == .archived { presenter.closePage() }
            }
        case .editTag(_, let tag):
            TagEditorView(database: services.database, tag: tag)
        }
    }
}

extension View {
    func detailEditorSheets() -> some View {
        modifier(DetailEditorSheetsModifier())
    }
}
