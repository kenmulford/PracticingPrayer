import PrayerKit
import SwiftUI

struct CardPickerView: View {
    nonisolated struct PickerSection: Sendable {
        let section: CardSection
        let isLocked: Bool
    }

    private enum LoadState {
        case loading
        case loaded([PickerSection])
        case failed
    }

    private struct LoadKey: Equatable {
        let searchText: String
        let isCollectionListUnlocked: Bool
    }

    let database: PrayerDatabase
    let selectedCardId: Int64?
    let isSessionUnlocked: Bool
    let onSelect: (Int64, String) -> Void

    @Environment(\.dismiss) private var dismiss
    @Environment(AppServices.self) private var services
    @State private var searchText = ""
    @State private var state = LoadState.loading

    init(
        database: PrayerDatabase, selectedCardId: Int64?, isSessionUnlocked: Bool = false,
        onSelect: @escaping (Int64, String) -> Void
    ) {
        self.database = database
        self.isSessionUnlocked = isSessionUnlocked
        self.selectedCardId = selectedCardId
        self.onSelect = onSelect
    }

    var body: some View {
        Group {
            switch state {
            case .loading:
                ProgressView()
            case .failed:
                ContentUnavailableView("Can't Load Cards", systemImage: "exclamationmark.triangle")
            case .loaded(let sections):
                list(sections)
            }
        }
        .pageColor()
        .navigationTitle("Select Card")
        .navigationBarTitleDisplayMode(.inline)
        .searchable(text: $searchText, prompt: "Search Cards")
        .task(id: LoadKey(searchText: searchText, isCollectionListUnlocked: services.confidential.isUnlocked)) {
            await load()
        }
        // The reload takes a moment, which may show no protected name either.
        .onChange(of: services.confidential.isUnlocked) { _, isUnlocked in
            if !isUnlocked { state = .loading }
        }
        .announcesResult(resultText, for: trimmedSearchText)
    }

    private var trimmedSearchText: String {
        searchText.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private var resultText: String? {
        guard case .loaded(let sections) = state else { return nil }
        return ResultAnnouncement.text(
            isNarrowed: !trimmedSearchText.isEmpty, count: sections.reduce(0) { $0 + $1.section.cards.count },
            unit: .cards, emptyTitle: PageSearchEmptyState.title(for: searchText), tagNames: [])
    }

    private func list(_ visible: [PickerSection]) -> some View {
        List {
            ForEach(visible, id: \.section.boxId) { entry in
                Section {
                    ForEach(entry.section.cards, id: \.card.id) { item in
                        row(item)
                    }
                } header: {
                    Group {
                        if entry.section.boxId == 0 {
                            Text("Loose Cards")
                        } else {
                            CollectionNameLabel(name: entry.section.box?.name ?? "", isLocked: entry.isLocked)
                        }
                    }
                    .foregroundStyle(.secondaryText)
                }
            }
        }
        .accessibilityIdentifier("CardPicker_List")
        .overlay {
            if visible.isEmpty, !searchText.isEmpty {
                PageSearchEmptyState(text: searchText)
            } else if visible.isEmpty {
                ContentUnavailableView("No Cards", systemImage: "rectangle.stack")
            }
        }
    }

    private func row(_ item: CardListItem) -> some View {
        Button {
            onSelect(item.card.id, item.card.title)
            dismiss()
        } label: {
            HStack {
                Text(item.card.title)
                Spacer()
                if item.card.id == selectedCardId {
                    Image(systemName: "checkmark")
                        .accessibilityHidden(true)
                }
            }
        }
        .foregroundStyle(.primary)
        .disabled(item.isMasked)
        .accessibilityAddTraits(item.card.id == selectedCardId ? .isSelected : [])
    }

    /// Two session states, because a picker opened with masked cards still lists collections as the live session does.
    nonisolated static func sections(
        _ database: PrayerDatabase, filter: CardListFilter, isCollectionListUnlocked: Bool, isSessionUnlocked: Bool
    ) throws -> [PickerSection] {
        try database.cardList(filter: filter, isSessionUnlocked: isSessionUnlocked).sections.compactMap { section in
            guard !section.cards.isEmpty else { return nil }
            guard let box = section.box else { return PickerSection(section: section, isLocked: false) }
            return CollectionProtection.listed([box], isSessionUnlocked: isCollectionListUnlocked).first
                .map { PickerSection(section: section, isLocked: $0.isLocked) }
        }
    }

    private func load() async {
        let database = database
        let isCollectionListUnlocked = services.confidential.isUnlocked
        // The caller's value dates from when its editor opened, and the app can have locked since.
        let isSessionUnlocked = isSessionUnlocked && isCollectionListUnlocked
        let filter = CardListFilter(searchText: searchText)
        let result = await Task.detached {
            try? Self.sections(
                database, filter: filter, isCollectionListUnlocked: isCollectionListUnlocked,
                isSessionUnlocked: isSessionUnlocked)
        }.value
        guard !Task.isCancelled else { return }
        state = result.map { .loaded($0) } ?? .failed
    }
}
