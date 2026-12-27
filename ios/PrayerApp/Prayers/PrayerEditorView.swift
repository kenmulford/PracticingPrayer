import PrayerKit
import SwiftUI

enum PrayerEditorTarget: Identifiable {
    case new
    case edit(Int64)

    var id: Int64? {
        if case .edit(let id) = self { id } else { nil }
    }

    var prayerId: Int64? { id }
}

struct PrayerEditorView: View {
    @State private var model: PrayerEditorModel
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    // Optional, because a test can host the editor alone.
    @Environment(AppServices.self) private var services: AppServices?
    @FocusState private var titleFocused: Bool
    @State private var showingDiscard = false
    @State private var showingDelete = false

    private let database: PrayerDatabase
    private let onFinish: (PrayerEditorModel.Outcome) -> Void

    init(
        prayerId: Int64?, cardId: Int64? = nil, cardTitle: String? = nil, database: PrayerDatabase,
        preferences: AppPreferences = AppServices.defaultPreferences,
        reminders: any ReminderReconciling,
        isSessionUnlocked: Bool = false,
        onFinish: @escaping (PrayerEditorModel.Outcome) -> Void = { _ in }
    ) {
        let model = PrayerEditorModel(
            prayerId: prayerId, cardId: cardId, cardTitle: cardTitle, database: database,
            preferences: preferences, reminders: reminders, isSessionUnlocked: isSessionUnlocked)
        model.load()
        self.model = model
        self.database = database
        self.onFinish = onFinish
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    NavigationLink {
                        CardPickerView(database: database, selectedCardId: model.cardId) { id, title in
                            model.selectCard(id: id, title: title)
                        }
                    } label: {
                        LabeledContent("Card") {
                            (model.cardTitle.isEmpty ? Text("Select Card") : Text(verbatim: model.cardTitle))
                                .foregroundStyle(.secondaryText)
                        }
                    }
                    .accessibilityIdentifier("PrayerEditor_Card")
                    TextField(
                        "Title", text: $model.title, prompt: Text("Title").foregroundStyle(.secondaryText),
                        axis: .vertical
                    )
                        .nameField($model.title)
                        .accessibilityLabel("Title")
                        .focused($titleFocused)
                        .accessibilityIdentifier("PrayerEditor_Title")
                    TextField(
                        "Details", text: $model.details, prompt: Text("Details").foregroundStyle(.secondaryText),
                        axis: .vertical
                    )
                        .lineLimit(3...8)
                        .accessibilityLabel("Details")
                        .accessibilityIdentifier("PrayerEditor_Details")
                }
                ReminderSection(model: model)
                Section {
                    Toggle("Answered", isOn: $model.isAnswered)
                        .accessibilityIdentifier("PrayerEditor_Answered")
                    if model.isAnswered {
                        DatePicker(
                            "Answered On", selection: $model.answeredOn, in: ...Date.now,
                            displayedComponents: .date
                        )
                        .accessibilityIdentifier("PrayerEditor_AnsweredOn")
                    }
                } header: {
                    Text("Status")
                        .foregroundStyle(.secondaryText)
                        .accessibilityAddTraits(.isHeader)
                }
                Section {
                    NavigationLink {
                        TagPickerView(selection: $model.tagIds)
                    } label: {
                        tagsLabel
                    }
                    .accessibilityIdentifier("PrayerEditor_Tags")
                } header: {
                    Text("Tags")
                        .foregroundStyle(.secondaryText)
                        .accessibilityAddTraits(.isHeader)
                }
                if model.isNew {
                    Section {
                        Button("Save and Add Another") {
                            Task { if await model.saveAndAddAnother() { titleFocused = true } }
                        }
                        .disabled(!model.canSave)
                        .accessibilityIdentifier("PrayerEditor_SaveAndAdd")
                    }
                } else {
                    Section {
                        Button(role: .destructive) { showingDelete = true } label: {
                            Text("Delete Prayer").foregroundStyle(.errorRed)
                        }
                    }
                }
            }
            .pageColor()
            .navigationTitle(model.isNew ? "New Prayer" : "Edit Prayer")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(role: .close) {
                        if model.isDirty { showingDiscard = true } else { finish(.saved) }
                    }
                    .accessibilityIdentifier("PrayerEditor_Cancel")
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button(role: .confirm) {
                        Task { if await model.save() { finish(.saved) } }
                    } label: {
                        ConfirmSymbol()
                    }
                    .accessibilityLabel("Save")
                    .disabled(!model.canSave)
                    .accessibilityIdentifier("PrayerEditor_Confirm")
                }
            }
        }
        .interactiveDismissDisabled(model.isDirty)
        .confirmationDialog("Discard Changes", isPresented: $showingDiscard, titleVisibility: .hidden) {
            Button("Discard Changes", role: .destructive) { finish(.saved) }
            Button("Keep Editing", role: .cancel) {}
        }
        .deletePrayerDialog(isPresented: $showingDelete, title: model.title) {
            Task { if await model.delete() { finish(.deleted) } }
        }
        .alert("Couldn't Save", isPresented: alertBinding) {
            Button("OK") {}
        } message: {
            Text(model.alert ?? "")
        }
        .alert("Reminder", isPresented: $model.showsPastReminderAlert) {
            Button("OK") {}
        } message: {
            Text("Pick a future date and time for this reminder.")
        }
        .onAppear { if model.isNew { titleFocused = true } }
        .task { await model.refreshAuthorization() }
        .onChange(of: model.tagIds) { model.loadTags() }
        .onChange(of: services?.confidential.relockCount) {
            guard model.isClosedByLock(ProtectedContent(database: database)) else { return }
            showingDiscard = false
            showingDelete = false
            dismiss()
        }
    }

    @ViewBuilder
    private var tagsLabel: some View {
        if model.selectedTags.isEmpty {
            Text("Tags").foregroundStyle(.secondaryText)
        } else {
            TagFlowLayout(isOnePerLine: dynamicTypeSize.isAccessibilitySize) {
                ForEach(model.selectedTags, id: \.id) { TagChip(tag: $0) }
            }
            .accessibilityElement(children: .combine)
        }
    }

    private func finish(_ outcome: PrayerEditorModel.Outcome) {
        dismiss()
        onFinish(outcome)
    }

    private var alertBinding: Binding<Bool> {
        Binding(
            get: { model.alert != nil },
            set: { if !$0 { model.alert = nil } })
    }
}
