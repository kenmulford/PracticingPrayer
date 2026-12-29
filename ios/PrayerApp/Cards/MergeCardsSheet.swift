import PrayerKit
import SwiftUI

struct MergeCardsSheet: View {
    @State private var model: MergeCardsModel
    @Environment(\.dismiss) private var dismiss

    private let merged: (Int64) -> Void

    init(merge: CardMerge, database: PrayerDatabase, preferences: AppPreferences, reconcile: @escaping () -> Void) {
        self.model = MergeCardsModel(
            database: database, preferences: preferences, cards: merge.cards, reconcile: reconcile)
        self.merged = merge.merged
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField(
                        "Name", text: $model.name, prompt: Text("Name").foregroundStyle(.secondaryText),
                        axis: .vertical
                    )
                    .nameField($model.name)
                    .accessibilityLabel("Name")
                    .accessibilityIdentifier("MergeCards_Name")
                }
                Section {
                    ForEach(model.cards, id: \.id) { card in
                        Text(verbatim: card.title)
                    }
                } footer: {
                    VStack(alignment: .leading, spacing: 8) {
                        Text(
                            "All of their prayers move to this new card, including answered ones. The original cards are deleted. This can't be undone."
                        )
                        switch model.addedProtection {
                        case .lockedVisible: Text("The new card will be Locked.")
                        case .hidden: Text("The new card will be Hidden.")
                        case .unprotected, nil: EmptyView()
                        }
                    }
                    .foregroundStyle(.secondaryText)
                }
            }
            .pageColor()
            .navigationTitle(Text("Merge \(model.cards.count) Cards"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(role: .close) { dismiss() }
                        .accessibilityIdentifier("MergeCards_Cancel")
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(role: .confirm) {
                        guard let id = model.merge() else { return }
                        merged(id)
                        dismiss()
                    } label: {
                        ConfirmSymbol()
                    }
                    .accessibilityLabel("Merge")
                    .disabled(!model.canMerge)
                    .accessibilityIdentifier("MergeCards_Confirm")
                }
            }
        }
        .interactiveDismissDisabled(model.isDirty)
        .alert("Couldn't Merge Cards", isPresented: failureBinding) {
            Button("OK") {}
        } message: {
            Text(model.failure ?? "")
        }
    }

    private var failureBinding: Binding<Bool> {
        Binding(get: { model.failure != nil }, set: { if !$0 { model.failure = nil } })
    }
}
