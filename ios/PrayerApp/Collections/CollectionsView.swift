import PrayerKit
import SwiftUI

struct CollectionsView: View {
    @Environment(AppServices.self) private var services
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    struct Loaded {
        let collections: [ListedCollection]
        let counts: [Int64: Int]
    }

    struct EditorTarget: Identifiable {
        let record: CardBoxRecord?
        var id: Int64 { record?.id ?? 0 }
    }

    // Held by the Settings root, which presents them, because a fold rebuilds this page.
    @Binding var editor: EditorTarget?
    @Binding var deleteTarget: CardBoxRecord?
    /// Counted up after a save or a delete. A binding, so this page reads it and reloads.
    @Binding var revision: Int

    @State private var load: Result<Loaded, any Error>?

    var body: some View {
        content
            .pageColor()
            .navigationTitle("Collections")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if #available(iOS 27, *) {
                    ToolbarItem(placement: .topBarTrailing) { addButton }
                } else {
                    ToolbarItem(placement: .topBarTrailing) { addButton }
                }
            }
            .task(id: services.confidential.isUnlocked) { reload() }
            .onChange(of: revision) { reload() }
    }

    private var addButton: some View {
        Button("Add Collection", systemImage: "plus") { editor = EditorTarget(record: nil) }
            .accessibilityIdentifier("Collections_Add")
    }

    @ViewBuilder
    private var content: some View {
        switch load {
        case .none:
            Color.clear
        case .failure:
            ContentUnavailableView {
                Label("Can't Load Collections", systemImage: "exclamationmark.triangle")
            } actions: {
                Button("Try Again") { reload() }
                    .stateButtonStyle()
                    .prominentLabel()
            }
        case .success(let loaded):
            list(loaded)
        }
    }

    private func list(_ loaded: Loaded) -> some View {
        let user = loaded.collections.filter { !$0.box.isSystem }
        return List {
            Section {
                ForEach(loaded.collections) { collection in
                    let box = collection.box
                    if box.isSystem {
                        row(collection, trailing: Text("System"))
                            .scrollRow(box.id)
                    } else {
                        Button { editor = EditorTarget(record: box) } label: {
                            row(collection, trailing: Text("\(loaded.counts[box.id] ?? 0) cards"))
                        }
                        .buttonStyle(.plain)
                        .swipeActions(edge: .trailing) {
                            Button("Delete", role: .destructive) { deleteTarget = box }
                        }
                        .contextMenu {
                            Button("Edit", systemImage: "pencil") { editor = EditorTarget(record: box) }
                            Button("Delete", systemImage: "trash", role: .destructive) { deleteTarget = box }
                        }
                        .scrollRow(box.id)
                    }
                }
            }
            if user.isEmpty {
                Section {
                    Text("No Collections Yet")
                        .foregroundStyle(.secondaryText)
                    Button("Add Collection") { editor = EditorTarget(record: nil) }
                }
            }
        }
        .keepsScroll("collections", rows: loaded.collections.map(\.id))
        .frame(maxWidth: 700)
    }

    private func row(_ collection: ListedCollection, trailing: Text) -> some View {
        let name = CollectionNameLabel(name: collection.name, isLocked: collection.isLocked)
        let value =
            trailing
            .foregroundStyle(.secondaryText)
            .monospacedDigit()
        return Group {
            if dynamicTypeSize.isAccessibilitySize {
                VStack(alignment: .leading) {
                    name
                    value
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            } else {
                HStack {
                    name
                    Spacer()
                    value
                }
            }
        }
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
    }

    static func loaded(_ database: PrayerDatabase, isSessionUnlocked: Bool) throws -> Loaded {
        let boxes = try CollectionStore(database: database).collections()
        let sections = try database.cardList(isSessionUnlocked: isSessionUnlocked).sections
        return Loaded(
            collections: CollectionProtection.listed(boxes, isSessionUnlocked: isSessionUnlocked),
            counts: Dictionary(sections.map { ($0.boxId, $0.cards.count) }, uniquingKeysWith: +))
    }

    private func reload() {
        load = Result {
            try Self.loaded(services.database, isSessionUnlocked: services.confidential.isUnlocked)
        }
    }
}
