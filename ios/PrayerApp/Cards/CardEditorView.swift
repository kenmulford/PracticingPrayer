import PrayerKit
import SwiftUI

struct CardEditorView: View {
    @State private var model: CardEditorModel
    @Environment(\.dismiss) private var dismiss
    @Environment(AppServices.self) private var services
    @FocusState private var titleFocused: Bool
    @State private var showingDiscard = false
    @State private var showingDelete = false

    private let onFinish: (CardEditorModel.Outcome) -> Void

    init(
        card: PrayerCardRecord?, initialBoxId: Int64 = 0, database: PrayerDatabase, preferences: AppPreferences,
        isSessionUnlocked: Bool = false, onFinish: @escaping (CardEditorModel.Outcome) -> Void
    ) {
        let model = CardEditorModel(
            card: card, initialBoxId: initialBoxId, database: database, preferences: preferences,
            isSessionUnlocked: isSessionUnlocked)
        model.load()
        self.model = model
        self.onFinish = onFinish
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField(
                        "Title", text: $model.title, prompt: Text("Title").foregroundStyle(.secondaryText),
                        axis: .vertical
                    )
                        .nameField($model.title)
                        .accessibilityLabel("Title")
                        .focused($titleFocused)
                        .accessibilityIdentifier("CardEditor_Title")
                    CollectionPicker(selection: $model.boxId) {
                        if let stored = model.storedSystemBox {
                            Text(verbatim: stored.name).tag(stored.id).disabled(true)
                        }
                        ForEach(model.hiddenBoxIds, id: \.self) { hidden in
                            Text(verbatim: "").tag(hidden).disabled(true)
                        }
                        Text("Loose Cards").tag(Int64(0))
                        ForEach(model.collections) { collection in
                            CollectionNameLabel(name: collection.name, isLocked: collection.isLocked)
                                .tag(collection.id)
                        }
                    } value: {
                        if let stored = model.storedSystemBox, stored.id == model.boxId {
                            Text(verbatim: stored.name)
                        } else if let chosen = model.collections.first(where: { $0.id == model.boxId }) {
                            CollectionNameLabel(name: chosen.name, isLocked: chosen.isLocked)
                        } else if model.boxId == 0 {
                            Text("Loose Cards")
                        }
                    }
                    .pickerValueColor()
                    .accessibilityIdentifier("CardEditor_Collection")
                }
                Section {
                    Picker("Protection", selection: $model.protectionMode) {
                        Text("Off").tag(CardProtectionMode.unprotected)
                        Text("Locked").tag(CardProtectionMode.lockedVisible)
                        Text("Hidden").tag(CardProtectionMode.hidden)
                    }
                    .pickerStyle(.segmented)
                    .accessibilityHint(protectionFooter)
                } footer: {
                    Text(protectionFooter)
                        .foregroundStyle(.secondaryText)
                }
                if model.isNew {
                    Section {
                        Button("Save and Add Another") {
                            if model.saveAndAddAnother(reconcile: { services.reconcileReminders() }) {
                                titleFocused = true
                            }
                        }
                        .disabled(!model.canSave)
                        .accessibilityIdentifier("CardEditor_SaveAndAdd")
                    }
                } else {
                    Section {
                        if model.isArchived {
                            Button("Unarchive Card", action: unarchive)
                        } else {
                            Button("Archive Card", action: archive)
                        }
                        Button(role: .destructive) { showingDelete = true } label: {
                            Text("Delete Card").foregroundStyle(.errorRed)
                        }
                    }
                    .disabled(model.isUnreadable)
                }
            }
            .pageColor()
            .navigationTitle(model.isNew ? "New Card" : "Edit Card")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(role: .close) {
                        if model.isDirty { showingDiscard = true } else { finish(.saved) }
                    }
                    .accessibilityIdentifier("CardEditor_Cancel")
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(role: .confirm, action: save) {
                        ConfirmSymbol()
                    }
                    .accessibilityLabel("Save")
                    .disabled(!model.canSave)
                    .accessibilityIdentifier("CardEditor_Confirm")
                }
            }
        }
        .interactiveDismissDisabled(model.isDirty)
        .confirmationDialog("Discard Changes", isPresented: $showingDiscard, titleVisibility: .hidden) {
            Button("Discard Changes", role: .destructive) { finish(.saved) }
            Button("Keep Editing", role: .cancel) {}
        }
        .confirmationDialog(
            Text("Delete “\(model.storedTitle)”?"), isPresented: $showingDelete, titleVisibility: .visible
        ) {
            Button("Delete Card", role: .destructive) {
                if model.delete() {
                    services.reconcileReminders()
                    finish(.deleted)
                }
            }
            Button("Cancel", role: .cancel) {}
        } message: {
            switch model.prayerCount {
            case 0: Text("This card has no prayers.")
            case 1: Text("This also deletes its 1 prayer.")
            default: Text("This also deletes its \(model.prayerCount) prayers.")
            }
        }
        .alert("Couldn't Save", isPresented: alertBinding) {
            Button("OK") {}
        } message: {
            Text(model.alert ?? "")
        }
        .onAppear { if model.isNew { titleFocused = true } }
        .onChange(of: services.confidential.relockCount) {
            guard model.sessionLocked() else { return }
            showingDiscard = false
            showingDelete = false
            dismiss()
        }
    }

    private var protectionFooter: LocalizedStringKey {
        Self.protectionFooter(for: model.protectionMode, idiom: UIDevice.current.userInterfaceIdiom)
    }

    /// The idiom names the device in the person's hand. It decides no layout.
    static func protectionFooter(for mode: CardProtectionMode, idiom: UIUserInterfaceIdiom) -> LocalizedStringKey {
        switch mode {
        case .unprotected:
            idiom == .pad
                ? "Anyone using this iPad can see this card." : "Anyone using this iPhone can see this card."
        case .lockedVisible: "The card shows as “Protected” until you unlock with Face ID or your passcode."
        case .hidden: "The card is hidden from every list until you choose Show Confidential."
        }
    }

    private func save() {
        services.confidential.changeCard(lowering: model.requiresOwnerVerification) { verified in
            run(.saved) { model.save(ownerVerified: verified, reconcile: { services.reconcileReminders() }) }
        }
    }

    private func archive() {
        services.confidential.changeCard(lowering: model.archiveRequiresOwnerVerification) { verified in
            run(.archived) { model.archive(ownerVerified: verified, reconcile: { services.reconcileReminders() }) }
        }
    }

    private func unarchive() {
        services.confidential.changeCard(lowering: model.unarchiveRequiresOwnerVerification) { verified in
            run(.unarchived) { model.unarchive(ownerVerified: verified, reconcile: { services.reconcileReminders() }) }
        }
    }

    private func run(_ outcome: CardEditorModel.Outcome, _ work: () -> Bool) {
        if work() { finish(outcome) }
    }

    private func finish(_ outcome: CardEditorModel.Outcome) {
        dismiss()
        onFinish(outcome)
    }

    private var alertBinding: Binding<Bool> {
        Binding(
            get: { model.alert != nil },
            set: { if !$0 { model.alert = nil } })
    }
}
