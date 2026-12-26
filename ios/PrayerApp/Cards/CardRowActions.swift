import PrayerKit
import SwiftUI

struct CardRowActions: ViewModifier {
    let item: CardListItem
    let archivedFolderId: Int64
    let perform: (CardRowAction) -> Void

    @Environment(AppServices.self) private var services
    @State private var share = ShareItemBuilder.RowShare()

    func body(content: Content) -> some View {
        let model = CardRowActionModel(item: item, archivedFolderId: archivedFolderId)
        if model.menuActions.isEmpty {
            content
        } else {
            content
                .swipeActions(edge: .leading) {
                    ForEach(model.leadingActions, id: \.self) { button($0).tint(.yellow) }
                }
                .swipeActions(edge: .trailing, allowsFullSwipe: false) {
                    ForEach(model.trailingActions, id: \.self) { action in
                        if action == .delete {
                            button(action, role: .destructive)
                        } else {
                            button(action).tint(.indigo)
                        }
                    }
                }
                .task(id: item) { share = .card(item.card, database: services.database) }
                .contextMenu {
                    // Share sits after Pray, and first when Pray is left out.
                    if model.menuActions.contains(.pray) { menuButton(.pray) }
                    if share.isShown { ShareMenuItem(item: share.item) }
                    ForEach(model.menuActions.filter { $0 != .pray }, id: \.self) { menuButton($0) }
                } preview: {
                    CardRowPreview(
                        title: item.card.title,
                        prayerTitles: CardRowActionModel.previewTitles(
                            cardId: item.card.id, database: services.database, preferences: services.preferences,
                            isSessionUnlocked: services.confidential.isUnlocked))
                }
        }
    }

    private func button(
        _ action: CardRowAction, role: ButtonRole? = nil, title: LocalizedStringResource? = nil
    ) -> some View {
        Button(role: role) {
            perform(action)
        } label: {
            CardRowActionLabel(action: action, title: title ?? action.title)
        }
    }

    private func menuButton(_ action: CardRowAction) -> some View {
        button(action, role: action == .delete ? .destructive : nil, title: action.menuTitle)
    }
}

struct CardRowActionLabel: View {
    let action: CardRowAction
    let title: LocalizedStringResource

    var body: some View {
        switch action.icon {
        case .prayingHands: Label(title, image: .prayingHands)
        case .system(let name): Label(title, systemImage: name)
        }
    }
}

struct CardDeleteConfirmation: ViewModifier {
    @Binding var item: CardListItem?
    let archivedFolderId: Int64
    let confirm: (CardListItem) -> Void

    func body(content: Content) -> some View {
        if #available(iOS 27, *) {
            content.confirmationDialog("Delete Card", item: $item, titleVisibility: .visible) { card in
                actions(card)
            } message: { card in
                Text(verbatim: message(card))
            }
        } else {
            content.confirmationDialog(
                "Delete Card", isPresented: presented, titleVisibility: .visible, presenting: item
            ) { card in
                actions(card)
            } message: { card in
                Text(verbatim: message(card))
            }
        }
    }

    private var presented: Binding<Bool> {
        Binding(get: { item != nil }, set: { if !$0 { item = nil } })
    }

    @ViewBuilder
    private func actions(_ card: CardListItem) -> some View {
        Button("Delete", role: .destructive) { confirm(card) }
        Button("Cancel", role: .cancel) {}
    }

    private func message(_ card: CardListItem) -> String {
        CardRowActionModel(item: card, archivedFolderId: archivedFolderId).deleteMessage
    }
}
