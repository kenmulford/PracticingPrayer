import PrayerKit
import SwiftUI

struct CollectionsView: View {
    @Environment(AppServices.self) private var services
    var onChange: () -> Void = {}

    struct Loaded {
        let collections: [ListedCollection]
        let counts: [Int64: Int]
    }

    private struct EditorTarget: Identifiable {
        let record: CardBoxRecord?
        var id: Int64 { record?.id ?? 0 }
    }

    @State private var load: Result<Loaded, any Error>?
    @State private var editor: EditorTarget?
    @State private var deleteTarget: CardBoxRecord?
    @State private var showingDelete = false
    @State private var deleteError: String?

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
            .sheet(item: $editor, onDismiss: changed) { target in
                CollectionEditorView(database: services.database, collection: target.record, onFinish: {})
            }
            .deleteCollectionDialog(isPresented: $showingDelete, name: deleteTarget?.name ?? "") { option in
                guard let target = deleteTarget else { return }
                Task { await delete(target, option) }
            }
            .alert("Couldn't Delete", isPresented: errorBinding) {
                Button("OK") {}
            } message: {
                Text(deleteError ?? "")
            }
            .task(id: services.confidential.isUnlocked) { reload() }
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
                    .buttonStyle(.borderedProminent)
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
                    } else {
                        Button { editor = EditorTarget(record: box) } label: {
                            row(collection, trailing: Text("\(loaded.counts[box.id] ?? 0) cards"))
                        }
                        .buttonStyle(.plain)
                        .swipeActions(edge: .trailing) {
                            Button("Delete", role: .destructive) { confirmDelete(box) }
                        }
                        .contextMenu {
                            Button("Edit", systemImage: "pencil") { editor = EditorTarget(record: box) }
                            Button("Delete", systemImage: "trash", role: .destructive) { confirmDelete(box) }
                        }
                    }
                }
            }
            if user.isEmpty {
                Section {
                    Text("No Collections Yet")
                        .foregroundStyle(.secondary)
                    Button("Add Collection") { editor = EditorTarget(record: nil) }
                }
            }
        }
    }

    private func row(_ collection: ListedCollection, trailing: Text) -> some View {
        HStack {
            CollectionNameLabel(name: collection.name, isLocked: collection.isLocked)
            Spacer()
            trailing
                .foregroundStyle(.secondary)
                .monospacedDigit()
        }
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
    }

    private var errorBinding: Binding<Bool> {
        Binding(
            get: { deleteError != nil },
            set: { if !$0 { deleteError = nil } })
    }

    private func delete(_ target: CardBoxRecord, _ option: CollectionDeleteOption) async {
        var verified = false
        if CollectionEditorModel.requiresOwnerVerificationToDelete(target) {
            guard await services.confidential.verifyOwner(reason: "Delete protected collection") else { return }
            verified = true
        }
        do {
            try CollectionStore(database: services.database).delete(
                id: target.id, option: option, ownerVerified: verified)
            services.reconcileReminders()
            changed()
        } catch {
            deleteError = error.localizedDescription
        }
    }

    private func confirmDelete(_ box: CardBoxRecord) {
        deleteTarget = box
        showingDelete = true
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

    private func changed() {
        reload()
        onChange()
    }
}
