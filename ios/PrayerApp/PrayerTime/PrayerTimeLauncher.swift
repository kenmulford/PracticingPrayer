import PrayerKit
import SwiftUI

nonisolated struct PrayerTimeOption: Identifiable, Equatable, Sendable {
    let id: Int64
    let name: String
    let color: String?
    let activeCount: Int
    let isLocked: Bool
}

/// CardSection has no public initializer, so filtered sections are rebuilt in this type.
nonisolated struct PrayerTimeSection: Equatable, Sendable {
    let boxId: Int64
    let box: CardBoxRecord?
    let cards: [CardListItem]
}

nonisolated enum PrayerTimeLauncherError: LocalizedError {
    case noActivePrayers

    var errorDescription: String? {
        String(localized: "There are no active prayers to pray for.")
    }
}

nonisolated struct PrayerTimeLauncher: Sendable {
    private let database: PrayerDatabase

    init(database: PrayerDatabase) {
        self.database = database
    }

    func items(for scope: PrayerTimeScope, isSessionUnlocked: Bool = false) throws -> [PrayerListItem] {
        let store = PrayerStore(database: database)
        switch scope {
        case .all:
            let active = try store.prayers(segment: .active, isSessionUnlocked: isSessionUnlocked)
            let archived = try archivedCardIds(isSessionUnlocked: isSessionUnlocked)
            return active.filter { !archived.contains($0.record.prayerCardId) }
        case .tags(let ids):
            return try store.prayers(segment: .active, tagIds: ids, isSessionUnlocked: isSessionUnlocked)
        case .cards(let ids):
            let list = try database.cardList(filter: CardListFilter(searchText: ""), isSessionUnlocked: isSessionUnlocked)
            let cards = list.sections.flatMap(\.cards).filter { ids.contains($0.card.id) && !$0.isMasked }
            return try activePrayers(of: cards, store: store, isSessionUnlocked: isSessionUnlocked)
        case .prayers(let ids):
            return try store.prayers(segment: .active, isSessionUnlocked: isSessionUnlocked).items(withIds: ids)
        case .collection(let id):
            let cards = try eligibleCards(search: "", isSessionUnlocked: isSessionUnlocked).filter { $0.boxId == id }.flatMap(\.cards)
            return try activePrayers(of: cards, store: store, isSessionUnlocked: isSessionUnlocked)
        }
    }

    private func archivedCardIds(isSessionUnlocked: Bool) throws -> Set<Int64> {
        let list = try database.cardList(filter: CardListFilter(searchText: ""), isSessionUnlocked: isSessionUnlocked)
        return Set(list.sections.filter { $0.box?.systemKey == "archived" }.flatMap { $0.cards.map(\.card.id) })
    }

    func eligibleCards(search: String, isSessionUnlocked: Bool = false) throws -> [PrayerTimeSection] {
        let list = try database.cardList(filter: CardListFilter(searchText: search), isSessionUnlocked: isSessionUnlocked)
        return list.sections.compactMap { section in
            guard section.box?.systemKey != "archived" else { return nil }
            let cards = section.cards.filter {
                !$0.isMasked && $0.card.isSystem != true && ($0.activePrayerCount ?? 0) > 0
            }
            return cards.isEmpty ? nil : PrayerTimeSection(boxId: section.boxId, box: section.box, cards: cards)
        }
    }

    func tagOptions(isSessionUnlocked: Bool = false) throws -> [PrayerTimeOption] {
        try TagStore(database: database).tags(isSessionUnlocked: isSessionUnlocked).compactMap { summary in
            guard summary.prayerCount > 0 else { return nil }
            return PrayerTimeOption(
                id: summary.tag.id, name: summary.tag.name,
                color: summary.tag.color ?? UserColorStore.defaultPaletteHexValues[0],
                activeCount: summary.prayerCount, isLocked: false)
        }
    }

    func collectionOptions(isSessionUnlocked: Bool = false) throws -> [PrayerTimeOption] {
        let list = try database.cardList(filter: CardListFilter(searchText: ""), isSessionUnlocked: isSessionUnlocked)
        return list.sections.compactMap { section in
            guard section.box?.systemKey != "archived", let box = section.box, !box.isSystem,
                  CollectionProtection.rootState(of: box, isSessionUnlocked: isSessionUnlocked) != .hidden
            else { return nil }
            let userCards = section.cards.filter { $0.card.isSystem != true }
            let count = userCards.filter { !$0.isMasked }.reduce(0) { $0 + ($1.activePrayerCount ?? 0) }
            if count > 0 {
                return PrayerTimeOption(id: box.id, name: box.name, color: nil, activeCount: count, isLocked: false)
            }
            // A masked card's prayers are never read here, so a locked collection is listed whether or not it has active prayers.
            return userCards.contains { $0.isMasked } ? PrayerTimeOption(id: box.id, name: box.name, color: nil, activeCount: 0, isLocked: true) : nil
        }
    }

    func holdsMaskedUserCard(inCollection id: Int64) throws -> Bool {
        let list = try database.cardList(filter: CardListFilter(searchText: ""), isSessionUnlocked: false)
        return list.sections.filter { $0.boxId == id }.flatMap(\.cards).contains { $0.isMasked && $0.card.isSystem != true }
    }

    func holdsMaskedUserCard(reachedBy scope: PrayerTimeScope) throws -> Bool {
        let inReach: (CardSection) -> Bool
        let wanted: (CardListItem) -> Bool
        switch scope {
        case .prayers: return false
        case .collection(let id): return try holdsMaskedUserCard(inCollection: id)
        case .all:
            inReach = { $0.box?.systemKey != "archived" }
            wanted = { _ in true }
        case .tags:
            inReach = { _ in true }
            wanted = { _ in true }
        case .cards(let ids):
            inReach = { _ in true }
            wanted = { ids.contains($0.card.id) }
        }
        let list = try database.cardList(filter: CardListFilter(searchText: ""), isSessionUnlocked: false)
        return list.sections.filter(inReach).flatMap(\.cards).contains {
            $0.isMasked && $0.card.isSystem != true && wanted($0)
        }
    }

    /// In the store's order, by card title and then prayer title, not the card list's.
    private func activePrayers(
        of cards: [CardListItem], store: PrayerStore, isSessionUnlocked: Bool
    ) throws -> [PrayerListItem] {
        let ids = Set(cards.map(\.card.id))
        return try store.prayers(segment: .active, isSessionUnlocked: isSessionUnlocked)
            .filter { ids.contains($0.record.prayerCardId) }
    }
}

extension PrayerTimeLauncher {
    /// Protected prayers join a session only after the device owner verifies, every time, even when the
    /// session is already unlocked (1.7.2 #255: Prayer Time is an exposed landscape view).
    @MainActor
    func items(for scope: PrayerTimeScope, session: ConfidentialSession) async throws -> [PrayerListItem] {
        let visible = try items(for: scope, isSessionUnlocked: false)
        // A locked session decides from masked cards in the scope's reach, never from prayers, so Start reveals nothing.
        let reason: LocalizedStringResource = "Start Prayer Time with protected prayers"
        if session.isUnlocked {
            let unlocked = try items(for: scope, isSessionUnlocked: true)
            if Set(visible.map(\.record.id)) == Set(unlocked.map(\.record.id)) { return visible }
            return await session.verifyOwner(reason: reason) ? unlocked : visible
        }
        guard try holdsMaskedUserCard(reachedBy: scope) else { return visible }
        // The prompt doubles as the unlock on success.
        guard await session.authenticate(reason: reason) else { return visible }
        let revealed = try items(for: scope, isSessionUnlocked: true)
        if revealed.isEmpty { throw PrayerTimeLauncherError.noActivePrayers }
        return revealed
    }
}

enum PrayerTimeSheet: Identifiable {
    case cards, tags, collection
    var id: Self { self }
}

private struct PrayerTimeLauncherModifier: ViewModifier {
    @Binding var isPresented: Bool
    @Binding var sheet: PrayerTimeSheet?
    @Environment(AppServices.self) private var services
    @State private var hasTags = false
    @State private var hasCollections = false
    @State private var errorMessage: String?
    @State private var refreshTask: Task<Void, Never>?

    func body(content: Content) -> some View {
        content
            .confirmationDialog("Prayer Time", isPresented: $isPresented, titleVisibility: .visible) {
                Button("All Prayers") { start(.all) }
                Button("Choose Cards…") { sheet = .cards }
                if hasTags {
                    Button("By Tags…") { sheet = .tags }
                }
                if hasCollections {
                    Button("By Collection…") { sheet = .collection }
                }
            }
            .onChange(of: sheet) { if sheet == nil { refresh() } }
            .onAppear(perform: refresh)
            .onChange(of: services.confidential.isUnlocked) { refresh() }
            .alert("Couldn't Start Prayer Time", isPresented: errorBinding) {
                Button("OK") {}
            } message: {
                Text(errorMessage ?? "")
            }
    }

    private var errorBinding: Binding<Bool> {
        Binding(get: { errorMessage != nil }, set: { if !$0 { errorMessage = nil } })
    }

    private var launcher: PrayerTimeLauncher {
        PrayerTimeLauncher(database: services.database)
    }

    private func start(_ scope: PrayerTimeScope) {
        Task {
            do {
                let items = try await launcher.items(for: scope, session: services.confidential)
                services.prayerSession = PrayerSession(
                    items: items, database: services.database, reconcile: { services.reconcileReminders() })
            } catch {
                errorMessage = error.localizedDescription
            }
        }
    }

    private func refresh() {
        let launcher = launcher
        let isUnlocked = services.confidential.isUnlocked
        refreshTask?.cancel()
        refreshTask = Task {
            let result = await Task.detached {
                Result { (try launcher.tagOptions(isSessionUnlocked: isUnlocked).isEmpty == false, try launcher.collectionOptions(isSessionUnlocked: isUnlocked).isEmpty == false) }
            }.value
            // An overtaken read may come from a session that has since locked.
            guard !Task.isCancelled else { return }
            switch result {
            case .success(let flags): (hasTags, hasCollections) = flags
            case .failure(let error): errorMessage = error.localizedDescription
            }
        }
    }
}

/// The choice sheets sit on the screen's root, because folding a Duo rebuilds a sheet attached to the
/// Prayer Time button and drops its search text and selections.
private struct PrayerTimeSheetsModifier: ViewModifier {
    @Binding var sheet: PrayerTimeSheet?
    @Environment(AppServices.self) private var services
    @State private var pendingScope: PrayerTimeScope?
    @State private var startScope: PrayerTimeScope?

    func body(content: Content) -> some View {
        content
            .foldSheet(item: $sheet, onDismiss: startPending) { sheet in
                switch sheet {
                case .cards: ChooseCardsSheet(launcher: launcher, onStart: choose)
                case .tags: ChooseTagsSheet(
                    launcher: launcher, isSessionUnlocked: services.confidential.isUnlocked, onStart: choose)
                case .collection: ChooseCollectionSheet(
                    launcher: launcher, isSessionUnlocked: services.confidential.isUnlocked, onStart: choose)
                }
            }
            .prayerTimeStart($startScope)
    }

    private var launcher: PrayerTimeLauncher {
        PrayerTimeLauncher(database: services.database)
    }

    private func choose(_ scope: PrayerTimeScope) {
        pendingScope = scope
        sheet = nil
    }

    private func startPending() {
        startScope = pendingScope
        pendingScope = nil
    }
}

private struct PrayerTimeStartModifier: ViewModifier {
    @Binding var scope: PrayerTimeScope?
    @Environment(AppServices.self) private var services
    @State private var errorMessage: String?

    func body(content: Content) -> some View {
        content
            .onChange(of: scope) { _, newScope in
                guard let newScope else { return }
                scope = nil
                start(newScope)
            }
            .alert("Couldn't Start Prayer Time", isPresented: errorBinding) {
                Button("OK") {}
            } message: {
                Text(errorMessage ?? "")
            }
    }

    private var errorBinding: Binding<Bool> {
        Binding(get: { errorMessage != nil }, set: { if !$0 { errorMessage = nil } })
    }

    private func start(_ scope: PrayerTimeScope) {
        Task {
            do {
                let items = try await PrayerTimeLauncher(database: services.database)
                    .items(for: scope, session: services.confidential)
                services.prayerSession = PrayerSession(
                    items: items, database: services.database, reconcile: { services.reconcileReminders() })
            } catch {
                errorMessage = error.localizedDescription
            }
        }
    }
}

extension View {
    func prayerTimeStart(_ scope: Binding<PrayerTimeScope?>) -> some View {
        modifier(PrayerTimeStartModifier(scope: scope))
    }

    func prayerTimeLauncher(isPresented: Binding<Bool>, sheet: Binding<PrayerTimeSheet?>) -> some View {
        modifier(PrayerTimeLauncherModifier(isPresented: isPresented, sheet: sheet))
    }

    func prayerTimeSheets(_ sheet: Binding<PrayerTimeSheet?>) -> some View {
        modifier(PrayerTimeSheetsModifier(sheet: sheet))
    }
}
