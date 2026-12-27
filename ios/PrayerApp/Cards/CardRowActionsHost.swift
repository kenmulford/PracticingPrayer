import PrayerKit
import SwiftUI

/// Owns the row-action state and presentations so every card list shares one set of sheets and dialogs.
struct CardRowActionsHost<Content: View>: View {
    let onChange: () -> Void
    let onRemoved: (Int64) -> Void
    let content: (_ perform: @escaping (CardRowAction, CardListItem) -> Void) -> Content

    @Environment(AppServices.self) private var services
    @Environment(DetailEditorPresenter.self) private var editors
    @State private var cardToDelete: CardListItem?
    @State private var rowError: String?
    @State private var prayScope: PrayerTimeScope?

    init(
        onChange: @escaping () -> Void,
        onRemoved: @escaping (Int64) -> Void,
        @ViewBuilder content: @escaping (_ perform: @escaping (CardRowAction, CardListItem) -> Void) -> Content
    ) {
        self.onChange = onChange
        self.onRemoved = onRemoved
        self.content = content
    }

    private var isSessionUnlocked: Bool { services.confidential.isUnlocked }

    var body: some View {
        content(rowAction)
            .modifier(
                CardDeleteConfirmation(
                    item: $cardToDelete, archivedFolderId: Int64(services.preferences.archivedFolderId)
                ) { card in
                    rowError = CardRowActionModel.perform(
                        .delete, cardId: card.card.id, database: services.database,
                        preferences: services.preferences, isSessionUnlocked: isSessionUnlocked,
                        reconcile: { services.reconcileReminders() })
                    if rowError == nil { onRemoved(card.card.id) }
                    onChange()
                }
            )
            .prayerTimeStart($prayScope)
            .onChange(of: services.confidential.relockCount) {
                if let id = cardToDelete?.card.id, ProtectedContent(services).hidesCard(id) { cardToDelete = nil }
            }
            .alert("Couldn't Update Card", isPresented: rowErrorBinding) {
                Button("OK") {}
            } message: {
                Text(rowError ?? "")
            }
    }

    // Read at presentation time: a @State copy set in the same transaction as the sheet flag reached the sheet empty.
    static func moveTargets(_ database: PrayerDatabase, isSessionUnlocked: Bool) -> [ListedCollection] {
        (try? CollectionProtection.moveTargets(database, isSessionUnlocked: isSessionUnlocked)) ?? []
    }

    private var rowErrorBinding: Binding<Bool> {
        Binding(get: { rowError != nil }, set: { if !$0 { rowError = nil } })
    }

    private func rowAction(_ action: CardRowAction, _ item: CardListItem) {
        switch action {
        case .pray:
            prayScope = .cards([item.card.id])
        case .edit:
            editors.open(
                .editCard(cardId: item.card.id, card: item.card), from: .list,
                actions: DetailPageActions(reload: onChange, close: { onRemoved(item.card.id) }))
        case .moveTo:
            let move = CardMove(currentBoxId: item.card.boxId ?? 0, cardId: item.card.id) {
                moveCard(item.card.id, toBox: $0)
            }
            editors.open(.moveCards(move), actions: DetailPageActions(reload: onChange, close: {}))
        case .delete:
            cardToDelete = item
        case .favorite, .unfavorite, .archive, .unarchive:
            let lowers = CardRowActionModel.requiresOwnerVerification(
                action, cardId: item.card.id, database: services.database, preferences: services.preferences)
            services.confidential.changeCard(lowering: lowers) { verified in
                rowError = CardRowActionModel.perform(
                    action, cardId: item.card.id, database: services.database, preferences: services.preferences,
                    isSessionUnlocked: isSessionUnlocked, ownerVerified: verified,
                    reconcile: { services.reconcileReminders() })
                if rowError == nil, action == .archive { onRemoved(item.card.id) }
                onChange()
            }
        }
    }

    private func moveCard(_ cardId: Int64, toBox boxId: Int64) {
        let lowers = CardRowActionModel.moveRequiresOwnerVerification(
            cardId: cardId, toBox: boxId, database: services.database, preferences: services.preferences)
        services.confidential.changeCard(lowering: lowers) { verified in
            rowError = CardRowActionModel.move(
                cardId: cardId, toBox: boxId, database: services.database, preferences: services.preferences,
                isSessionUnlocked: isSessionUnlocked, ownerVerified: verified,
                reconcile: { services.reconcileReminders() })
            onChange()
        }
    }
}
