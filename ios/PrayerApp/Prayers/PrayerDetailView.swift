import PrayerKit
import SwiftUI

struct PrayerDetailView<CardLink: Hashable>: View {
    let prayerId: Int64
    let cardRoute: (Int64) -> CardLink
    let openTag: (Int64) -> Void
    /// Bumped by a screen that changed tags or prayers while this page stayed up.
    var revision = 0
    let onChange: () -> Void
    let onClose: () -> Void

    @Environment(AppServices.self) private var services
    @Environment(DetailEditorPresenter.self) private var editors
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @State private var model: PrayerDetailModel?
    @State private var confirmDelete = false

    /// The rows from the top, which the list is put back on after a Duo's fold rebuilds it.
    private enum Row: Int64, CaseIterable {
        case title, details, card, started, reminder, answered, prayed, source, tags, status, delete
    }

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
        .onChange(of: revision) { model?.load() }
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
                    .scrollRow(Row.title.rawValue)
                if let details = prayer.details, !details.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    Text(verbatim: details).font(.body)
                        .scrollRow(Row.details.rawValue)
                }
            }
            Section {
                NavigationLink(value: cardRoute(prayer.prayerCardId)) {
                    LabeledContent("Card", value: model.cardTitle)
                }
                .accessibilityElement(children: .combine)
                .scrollRow(Row.card.rawValue)
                LabeledContent("Started", value: date(prayer.createdAtTicks))
                    .accessibilityElement(children: .combine)
                    .scrollRow(Row.started.rawValue)
                LabeledContent("Reminder", value: PrayerDetailModel.reminderSummary(prayer))
                    .accessibilityElement(children: .combine)
                    .accessibilityIdentifier("PrayerDetail_Reminder")
                    .scrollRow(Row.reminder.rawValue)
                if prayer.isAnswered, let answered = prayer.answeredAtTicks {
                    LabeledContent("Answered", value: date(answered))
                        .accessibilityElement(children: .combine)
                        .scrollRow(Row.answered.rawValue)
                }
                if let summary = model.prayedSummary {
                    LabeledContent("Prayed", value: summary)
                        .monospacedDigit()
                        .accessibilityElement(children: .combine)
                        .scrollRow(Row.prayed.rawValue)
                }
                if prayer.isImported == true {
                    LabeledContent("Source", value: String(localized: "Imported"))
                        .accessibilityElement(children: .combine)
                        .scrollRow(Row.source.rawValue)
                }
            }
            if !model.tags.isEmpty {
                Section {
                    // The 44 pt button frames already keep the lines apart.
                    TagFlowLayout(lineSpacing: 0, isOnePerLine: dynamicTypeSize.isAccessibilitySize) {
                        ForEach(model.tags, id: \.id) { tag in
                            // Not a `NavigationLink`: several in one `List` row act as the whole row.
                            Button { openTag(tag.id) } label: {
                                TagChip(tag: tag, opensPage: true)
                                    .frame(minWidth: 44, minHeight: 44)
                                    .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                            .accessibilityIdentifier("PrayerDetail_Tag_\(tag.id)")
                        }
                    }
                    .scrollRow(Row.tags.rawValue)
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
                    .scrollRow(Row.status.rawValue)
                } else {
                    Button("Mark Answered", systemImage: "checkmark.circle") {
                        perform { await model.markAnswered() }
                    }
                    .scrollRow(Row.status.rawValue)
                }
                Button("Delete Prayer", role: .destructive) { confirmDelete = true }
                    .scrollRow(Row.delete.rawValue)
            }
            .disabled(model.isMutating)
        }
        .listStyle(.insetGrouped)
        .keepsScroll("prayer-\(prayer.id)", rows: Row.allCases.map(\.rawValue))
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
    let openTag: (Int64) -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        PrayerDetailView(
            prayerId: prayerId, cardRoute: cardRoute, openTag: openTag, onChange: {}, onClose: { dismiss() })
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

struct TagChip: View {
    let tag: PrayerTagRecord
    var opensPage = false

    var body: some View {
        HStack(spacing: 6) {
            Text(verbatim: tag.name)
                .multilineTextAlignment(.leading)
            if opensPage {
                Image(systemName: "chevron.forward")
                    .imageScale(.small)
                    .fontWeight(.semibold)
                    .accessibilityHidden(true)
            }
        }
        .font(.subheadline)
        .foregroundStyle(PrayerDetailModel.prefersDarkText(onTagHex: tag.color) ? Color.black : Color.white)
        .padding(.leading, opensPage ? 14 : 10)
        .padding(.trailing, 10)
        .padding(.vertical, opensPage ? 8 : 4)
        // Not a capsule, whose round ends would cut into a name that wraps.
        .background(Color.tag(tag.color), in: RoundedRectangle(cornerRadius: opensPage ? 16 : 14))
    }
}

struct TagFlowLayout: Layout {
    var spacing: CGFloat = 8
    var lineSpacing: CGFloat = 8
    var isOnePerLine = false

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        arrange(width: proposal.width ?? .infinity, subviews: subviews).size
    }

    func placeSubviews(
        in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()
    ) {
        let result = arrange(width: bounds.width, subviews: subviews)
        for (index, origin) in result.origins.enumerated() {
            subviews[index].place(
                at: CGPoint(x: bounds.minX + origin.x, y: bounds.minY + origin.y),
                proposal: ProposedViewSize(width: bounds.width, height: nil))
        }
    }

    private func arrange(width: CGFloat, subviews: Subviews) -> (size: CGSize, origins: [CGPoint]) {
        // A subview asked for its ideal size never wraps, so each is offered the row's width.
        let sizes = subviews.map { $0.sizeThatFits(ProposedViewSize(width: width, height: nil)) }
        return Self.arrange(
            sizes: sizes, width: width, spacing: spacing, lineSpacing: lineSpacing, isOnePerLine: isOnePerLine)
    }

    static func arrange(
        sizes: [CGSize], width: CGFloat, spacing: CGFloat, lineSpacing: CGFloat, isOnePerLine: Bool
    ) -> (size: CGSize, origins: [CGPoint]) {
        var origins: [CGPoint] = []
        var x: CGFloat = 0
        var y: CGFloat = 0
        var rowHeight: CGFloat = 0
        var maxX: CGFloat = 0
        for size in sizes {
            if x > 0, isOnePerLine || x + size.width > width {
                x = 0
                y += rowHeight + lineSpacing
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
