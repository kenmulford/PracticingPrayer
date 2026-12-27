import PrayerKit
import SwiftUI

struct QuickAddView<Extra: View>: View {
    @State private var model: QuickAddModel
    @Environment(\.dismiss) private var dismiss
    @Environment(AppServices.self) private var services
    @State private var showingDiscard = false

    private let database: PrayerDatabase
    private let title: LocalizedStringKey
    private let extra: Extra

    init(
        database: PrayerDatabase, model: QuickAddModel, title: LocalizedStringKey,
        @ViewBuilder extra: () -> Extra
    ) {
        self.database = database
        self.title = title
        self.extra = extra()
        self.model = model
    }

    var body: some View {
        NavigationStack {
            Form {
                targetSection
                ForEach($model.prayers) { $entry in
                    prayerSection($entry)
                }
                extra
                Section {
                    Button("Add Prayer", systemImage: "plus") { model.addPrayer() }
                        .accessibilityIdentifier("QuickAdd_AddPrayer")
                }
            }
            .pageColor()
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(role: .close) {
                        if model.isDirty { showingDiscard = true } else { dismiss() }
                    }
                    .accessibilityIdentifier("QuickAdd_Cancel")
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(role: .confirm) {
                        Task { if await model.save() { dismiss() } }
                    } label: {
                        ConfirmSymbol()
                    }
                    .accessibilityLabel("Save")
                    .disabled(!model.canSave)
                    .accessibilityIdentifier("QuickAdd_Confirm")
                }
            }
            .disabled(model.isSaving)
            .overlay {
                if model.isSaving { ProgressView() }
            }
        }
        .interactiveDismissDisabled(model.isDirty)
        .confirmationDialog("Discard Changes", isPresented: $showingDiscard, titleVisibility: .hidden) {
            Button("Discard Changes", role: .destructive) { dismiss() }
            Button("Keep Editing", role: .cancel) {}
        }
        .alert("Couldn't Save", isPresented: errorBinding) {
            Button("OK") {}
        } message: {
            Text(model.errorMessage ?? "")
        }
        .alert("Can't Load Cards", isPresented: cardErrorBinding) {
            Button("OK") {}
        } message: {
            Text(model.cardErrorMessage ?? "")
        }
        .task(id: services.confidential.isUnlocked) {
            model.loadCollections(isSessionUnlocked: services.confidential.isUnlocked)
            model.loadSystemCard(isSessionUnlocked: services.confidential.isUnlocked)
            if !services.confidential.isUnlocked { model.clearProtectedPick() }
        }
    }

    private var errorBinding: Binding<Bool> {
        Binding(
            get: { model.errorMessage != nil },
            set: { if !$0 { model.errorMessage = nil } })
    }

    private var cardErrorBinding: Binding<Bool> {
        Binding(
            get: { model.cardErrorMessage != nil },
            set: { if !$0 { model.cardErrorMessage = nil } })
    }

    private var targetSection: some View {
        Section {
            Picker("Add To", selection: $model.addTo) {
                Text("New Card").tag(QuickAddModel.AddTo.newCard)
                Text("Existing Card").tag(QuickAddModel.AddTo.existingCard)
            }
            .pickerStyle(.segmented)
            switch model.addTo {
            case .newCard:
                TextField(
                    "Card Title", text: $model.cardTitle, prompt: Text("Card Title").foregroundStyle(.secondaryText),
                    axis: .vertical
                )
                .nameField($model.cardTitle)
                .accessibilityLabel("Card Title")
                CollectionPicker(selection: $model.collectionId) {
                    if let hidden = model.hiddenCollectionId {
                        Text(verbatim: "").tag(hidden).disabled(true)
                    }
                    Text("Loose Cards").tag(Int64(0))
                    ForEach(model.collections) { collection in
                        CollectionNameLabel(name: collection.name, isLocked: collection.isLocked)
                            .tag(collection.id)
                    }
                } value: {
                    if let chosen = model.collections.first(where: { $0.id == model.collectionId }) {
                        CollectionNameLabel(name: chosen.name, isLocked: chosen.isLocked)
                    } else if model.collectionId == 0 {
                        Text("Loose Cards")
                    }
                }
                .pickerValueColor()
            case .existingCard:
                NavigationLink {
                    CardPickerView(
                        database: database, selectedCardId: model.selectedCardId,
                        onSelect: { model.selectCard(id: $0, title: $1) })
                } label: {
                    LabeledContent("Card") {
                        Text(model.selectedCardTitle ?? String(localized: "None"))
                            .foregroundStyle(.secondaryText)
                    }
                }
                .accessibilityIdentifier("QuickAdd_CardRow")
            }
        } header: {
            Text("Add To")
                .foregroundStyle(.secondaryText)
                .accessibilityAddTraits(.isHeader)
        }
    }

    private func prayerSection(_ entry: Binding<QuickAddModel.PrayerEntry>) -> some View {
        let number = (model.prayers.firstIndex { $0.id == entry.wrappedValue.id } ?? 0) + 1
        return Section {
            TextField(
                "Title", text: entry.title, prompt: Text("Title").foregroundStyle(.secondaryText), axis: .vertical
            )
                .nameField(entry.title)
                .accessibilityLabel("Title")
                .swipeActions(edge: .trailing) {
                    if model.prayers.count > 1 {
                        Button("Delete", role: .destructive) {
                            model.removePrayer(id: entry.wrappedValue.id)
                        }
                    }
                }
            TextField(
                "Details", text: entry.details, prompt: Text("Details").foregroundStyle(.secondaryText),
                axis: .vertical)
            .accessibilityLabel("Details")
        } header: {
            Text("Prayer \(number)")
                .foregroundStyle(.secondaryText)
                .accessibilityAddTraits(.isHeader)
        }
    }
}

extension QuickAddView where Extra == EmptyView {
    init(database: PrayerDatabase) {
        let model = QuickAddModel(database: database, preselectsSystemCard: true)
        self.init(database: database, model: model, title: "Quick Add") {
            EmptyView()
        }
    }
}
