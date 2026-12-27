import SwiftUI

struct MoveToCollectionSheet: View {
    let collections: [ListedCollection]
    let currentBoxId: Int64?
    let select: (Int64) -> Void

    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            List {
                row(id: 0) { Text("Loose Cards") }
                ForEach(collections) { collection in
                    row(id: collection.id) {
                        CollectionNameLabel(name: collection.name, isLocked: collection.isLocked)
                    }
                }
            }
            .pageColor()
            .navigationTitle("Move To")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(role: .close) { dismiss() }
                }
            }
        }
    }

    private func row(id: Int64, @ViewBuilder name: () -> some View) -> some View {
        Button {
            select(id)
            dismiss()
        } label: {
            HStack {
                name()
                    .foregroundStyle(Color.primary)
                Spacer()
                if id == currentBoxId {
                    Image(systemName: "checkmark").accessibilityHidden(true)
                }
            }
        }
        .accessibilityAddTraits(id == currentBoxId ? .isSelected : [])
    }
}
