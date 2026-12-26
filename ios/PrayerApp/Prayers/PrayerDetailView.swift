import PrayerKit
import SwiftUI

struct PrayerDetailView<CardLink: Hashable>: View {
    let prayerId: Int64
    let cardRoute: (Int64) -> CardLink
    let onChange: () -> Void
    let onClose: () -> Void

    @Environment(AppServices.self) private var services
    @Environment(DetailEditorPresenter.self) private var editors
    @State private var model: PrayerDetailModel?
    @State private var confirmDelete = false

    var body: some View {
        Group {
            if let model {
                content(model)
            } else {
                ProgressView()
            }
        }
        .pageColor()
        .task(id: prayerId) {
            let loaded = PrayerDetailModel(
                prayerId: prayerId, database: services.database, reminders: services.reminders,
                isSessionUnlocked: { services.confidential.isUnlocked })
            loaded.load()
            model = loaded
        }
        .onAppear {
            model?.load()
            editors.pageAppeared(.prayer(prayerId), actions: editorActions)
        }
        .onChange(of: services.confidential.isUnlocked) { model?.load() }
    }

    private var editorActions: DetailPageActions {
        DetailPageActions(
            reload: {
                model?.load()
                onChange()
            }, close: onClose)
    }

    @ViewBuilder
    private func content(_ model: PrayerDetailModel) -> some View {
        switch model.phase {
        case .loading:
            ProgressView()
        case .notFound:
            ContentUnavailableView("Prayer Not Found", systemImage: "list.bullet")
        case .loaded:
            if let prayer = model.prayer {
                loadedList(model, prayer)
            }
        }
    }

    private func loadedList(_ model: PrayerDetailModel, _ prayer: PrayerRequestRecord) -> some View {
        List {
            Section {
                Text(verbatim: prayer.title).font(.title2.bold())
                if let details = prayer.details, !details.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    Text(verbatim: details).font(.body)
                }
            }
            Section {
                NavigationLink(value: cardRoute(prayer.prayerCardId)) {
                    LabeledContent("Card", value: model.cardTitle)
                }
                .accessibilityElement(children: .combine)
                LabeledContent("Started", value: date(prayer.createdAtTicks))
                    .accessibilityElement(children: .combine)
                LabeledContent("Reminder", value: PrayerDetailModel.reminderSummary(prayer))
                    .accessibilityElement(children: .combine)
                    .accessibilityIdentifier("PrayerDetail_Reminder")
                if prayer.isAnswered, let answered = prayer.answeredAtTicks {
                    LabeledContent("Answered", value: date(answered))
                        .accessibilityElement(children: .combine)
                }
                if let summary = model.prayedSummary {
                    LabeledContent("Prayed", value: summary)
                        .monospacedDigit()
                        .accessibilityElement(children: .combine)
                }
                if prayer.isImported == true {
                    LabeledContent("Source", value: String(localized: "Imported"))
                        .accessibilityElement(children: .combine)
                }
            }
            if !model.tags.isEmpty {
                Section {
                    TagFlowLayout {
                        ForEach(model.tags, id: \.id) { tag in
                            Text(verbatim: tag.name)
                                .font(.subheadline)
                                .foregroundStyle(PrayerDetailModel.prefersDarkText(onTagHex: tag.color) ? Color.black : Color.white)
                                .padding(.horizontal, 10)
                                .padding(.vertical, 4)
                                .background(Color.tag(tag.color), in: Capsule())
                        }
                    }
                } header: {
                    Text("Tags")
                        .foregroundStyle(.secondaryText)
                        .accessibilityAddTraits(.isHeader)
                }
            }
            Section {
                if prayer.isAnswered {
                    Button("Mark Active", systemImage: "arrow.uturn.backward.circle") {
                        perform { await model.markActive() }
                    }
                } else {
                    Button("Mark Answered", systemImage: "checkmark.circle") {
                        perform { await model.markAnswered() }
                    }
                }
                Button("Delete Prayer", role: .destructive) { confirmDelete = true }
            }
            .disabled(model.isMutating)
        }
        .listStyle(.insetGrouped)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if model.canShowShare {
                ToolbarItem(placement: .topBarTrailing) { ShareMenuItem(item: model.shareItem) }
            }
            ToolbarItem(placement: .topBarTrailing) {
                Button { editors.open(.editPrayer(prayer.id), actions: editorActions) } label: {
                    Label("Edit", systemImage: "pencil")
                }
                .accessibilityLabel("Edit Prayer")
                .disabled(model.isMutating)
            }
        }
        .deletePrayerDialog(isPresented: $confirmDelete, title: prayer.title) {
            Task {
                if await model.delete() {
                    onChange()
                    onClose()
                }
            }
        }
        .alert(
            "Couldn't Update Prayer",
            isPresented: Binding(
                get: { model.errorMessage != nil }, set: { if !$0 { model.errorMessage = nil } })
        ) {
            Button("OK") {}
        } message: {
            Text(model.errorMessage ?? "")
        }
        .alert(
            "Couldn't Share",
            isPresented: Binding(
                get: { model.shareError != nil }, set: { if !$0 { model.shareError = nil } })
        ) {
            Button("OK") {}
        } message: {
            Text(model.shareError ?? "")
        }
    }

    private func perform(_ action: @escaping () async -> Void) {
        Task {
            await action()
            if model?.errorMessage == nil { onChange() }
        }
    }

    private func date(_ ticks: Int64) -> String {
        guard let value = try? Date(ticks: ticks) else { return "" }
        return value.formatted(date: .abbreviated, time: .omitted)
    }
}

/// Detail screens for stacks whose route enum holds no selection state: closing pops the pushed screen.
struct PushedPrayerDetail<CardLink: Hashable>: View {
    let prayerId: Int64
    let cardRoute: (Int64) -> CardLink
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        PrayerDetailView(prayerId: prayerId, cardRoute: cardRoute, onChange: {}, onClose: { dismiss() })
    }
}

struct PushedCardDetail<PrayerLink: Hashable>: View {
    let cardId: Int64
    let prayerRoute: (Int64) -> PrayerLink
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        CardDetailView(cardId: cardId, prayerRoute: prayerRoute, onChange: {}, onClose: { dismiss() })
    }
}

struct TagFlowLayout: Layout {
    var spacing: CGFloat = 8

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        arrange(width: proposal.width ?? .infinity, subviews: subviews).size
    }

    func placeSubviews(
        in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()
    ) {
        let result = arrange(width: bounds.width, subviews: subviews)
        for (index, origin) in result.origins.enumerated() {
            subviews[index].place(
                at: CGPoint(x: bounds.minX + origin.x, y: bounds.minY + origin.y), proposal: .unspecified)
        }
    }

    private func arrange(width: CGFloat, subviews: Subviews) -> (size: CGSize, origins: [CGPoint]) {
        var origins: [CGPoint] = []
        var x: CGFloat = 0
        var y: CGFloat = 0
        var rowHeight: CGFloat = 0
        var maxX: CGFloat = 0
        for subview in subviews {
            let size = subview.sizeThatFits(.unspecified)
            if x > 0, x + size.width > width {
                x = 0
                y += rowHeight + spacing
                rowHeight = 0
            }
            origins.append(CGPoint(x: x, y: y))
            x += size.width + spacing
            rowHeight = max(rowHeight, size.height)
            maxX = max(maxX, x - spacing)
        }
        return (CGSize(width: maxX, height: y + rowHeight), origins)
    }
}
