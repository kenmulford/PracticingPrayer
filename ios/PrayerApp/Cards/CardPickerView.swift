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
        let isSessionUnlocked: Bool
    }

    let database: PrayerDatabase
    let selectedCardId: Int64?
    let onSelect: (Int64, String) -> Void

    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @Environment(AppServices.self) private var services
    @State private var searchText = ""
    @State private var state = LoadState.loading

    init(database: PrayerDatabase, selectedCardId: Int64?, onSelect: @escaping (Int64, String) -> Void) {
        self.database = database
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
        .task(id: LoadKey(searchText: searchText, isSessionUnlocked: services.confidential.isUnlocked)) {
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
            if item.isMasked {
                Task { await pickMasked(item) }
            } else {
                pick(item.card.id, item.card.title)
            }
        } label: {
            if item.isMasked, dynamicTypeSize.isAccessibilitySize {
                // The checkmark goes under, so it takes no width from the word.
                VStack(alignment: .leading) {
                    HStack { name(item) }
                    checkmark(item)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
            } else {
                HStack {
                    name(item)
                    Spacer()
                    checkmark(item)
                }
            }
        }
        .accessibilityLabel(item.isMasked ? String(localized: "Protected, locked") : item.card.title)
        .accessibilityInputLabels([item.isMasked ? String(localized: "Protected") : item.card.title])
        .accessibilityAddTraits(item.card.id == selectedCardId ? .isSelected : [])
    }

    @ViewBuilder
    private func name(_ item: CardListItem) -> some View {
        if item.isMasked {
            Image(systemName: "lock.fill")
                .secondaryRowStyle()
                .accessibilityHidden(true)
            Text("Protected")
                .foregroundStyle(Color.primary)
        } else {
            Text(item.card.title)
                .foregroundStyle(Color.primary)
        }
    }

    @ViewBuilder
    private func checkmark(_ item: CardListItem) -> some View {
        if item.card.id == selectedCardId {
            Image(systemName: "checkmark")
                .accessibilityHidden(true)
        }
    }

    private func pick(_ id: Int64, _ title: String) {
        onSelect(id, title)
        dismiss()
    }

    private func pickMasked(_ item: CardListItem) async {
        do {
            let title = try await Self.unlockedTitle(of: item, in: database, session: services.confidential)
            if let title { pick(item.card.id, title) }
        } catch {
            state = .failed
        }
    }

    /// What a tap on a masked row picks: the card's real title once the owner authenticates, or nil for no pick.
    static func unlockedTitle(
        of item: CardListItem, in database: PrayerDatabase, session: ConfidentialSession
    ) async throws -> String? {
        guard await session.authenticate(reason: "Open protected card") else { return nil }
        let title = try database.cardList(isSessionUnlocked: true).sections.flatMap(\.cards)
            .first { $0.card.id == item.card.id }?.card.title
        // The app can have locked again while the authentication was finishing.
        return session.isUnlocked ? title : nil
    }

    nonisolated static func sections(
        _ database: PrayerDatabase, filter: CardListFilter, isSessionUnlocked: Bool
    ) throws -> [PickerSection] {
        try database.cardList(filter: filter, isSessionUnlocked: isSessionUnlocked).sections.compactMap { section in
            guard !section.cards.isEmpty else { return nil }
            guard let box = section.box else { return PickerSection(section: section, isLocked: false) }
            return CollectionProtection.listed([box], isSessionUnlocked: isSessionUnlocked).first
                .map { PickerSection(section: section, isLocked: $0.isLocked) }
        }
    }

    private func load() async {
        let database = database
        let isSessionUnlocked = services.confidential.isUnlocked
        let filter = CardListFilter(searchText: searchText)
        let result = await Task.detached {
            try? Self.sections(database, filter: filter, isSessionUnlocked: isSessionUnlocked)
        }.value
        guard !Task.isCancelled else { return }
        state = result.map { .loaded($0) } ?? .failed
    }
}
