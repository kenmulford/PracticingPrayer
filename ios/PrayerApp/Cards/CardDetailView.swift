import PrayerKit
import SwiftUI
import TipKit

/// What an opened card's page is narrowed to and shows of its answered prayers.
struct CardDetailFilter: Hashable {
    var searchText = ""
    var showsAnswered = false
}

struct CardDetailView<PrayerLink: Hashable>: View {
    let cardId: Int64
    let prayerRoute: (Int64) -> PrayerLink
    var revision = 0
    let onChange: () -> Void
    let onClose: () -> Void
    /// Held by a screen that rebuilds this page when its layout changes.
    var keptFilter: Binding<CardDetailFilter>?

    @Environment(AppServices.self) private var services
    @State private var model: CardDetailModel?

    var body: some View {
        Group {
            if let model {
                CardDetailContent(
                    model: model, prayerRoute: prayerRoute, onChange: onChange, onClose: onClose,
                    keptFilter: keptFilter)
            } else {
                Color.clear
            }
        }
        .pageColor()
        .onChange(of: revision) { model?.load() }
        .task(id: cardId) {
            // The task runs again when the page reappears. A new model would drop the search text, and a
            // card whose collection turned Hidden in the meantime would not load into it at all.
            if let model, model.cardId == cardId {
                // A page that was covered when the app locked closes as one on screen does.
                if model.isSessionUnlocked, !services.confidential.isUnlocked,
                    ProtectedContent(services).hidesCard(cardId)
                {
                    onClose()
                    return
                }
                model.setSessionUnlocked(services.confidential.isUnlocked)
                model.load()
                if model.isCardDeleted { onClose() }
                return
            }
            let loaded = CardDetailModel(
                cardId: cardId, database: services.database, preferences: services.preferences,
                isSessionUnlocked: services.confidential.isUnlocked)
            // Ahead of the first load, so the list's scroll place is restored against the same rows.
            loaded.searchText = keptFilter?.wrappedValue.searchText ?? ""
            loaded.load()
            model = loaded
        }
    }
}

/// The first row of an opened card. VoiceOver reads it as one heading.
struct CardDetailHeader: View {
    let name: String
    let isHidden: Bool
    let isFavorite: Bool
    /// Empty when the collection's name is withheld.
    let collectionName: String
    let lastPrayed: Date?

    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        let prayed = Self.lastPrayedText(
            lastPrayed, now: .now, isAccessibilitySize: dynamicTypeSize.isAccessibilitySize)
        VStack(alignment: .leading, spacing: 0) {
            if dynamicTypeSize.isAccessibilitySize {
                nameLine
                collectionLine
            } else {
                ViewThatFits(in: .horizontal) {
                    HStack(alignment: .firstTextBaseline) {
                        nameLine
                        Spacer(minLength: 0)
                        collectionLine
                    }
                    VStack(alignment: .leading, spacing: 0) {
                        nameLine
                        collectionLine
                    }
                }
            }
            Text(prayed)
                .font(.subheadline)
                .foregroundStyle(.secondaryText)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(
            Self.voiceOverLabel(
                name: name, isHidden: isHidden, isFavorite: isFavorite, collectionName: collectionName,
                lastPrayed: prayed))
        .accessibilityAddTraits(.isHeader)
    }

    private var nameLine: some View {
        HStack(alignment: .firstTextBaseline) {
            Text(verbatim: name)
                .font(.title2.bold())
            if isHidden {
                CardSymbol(systemName: "eye.slash", color: .secondaryText)
            }
            if isFavorite {
                CardSymbol(systemName: "star.fill", color: .favoriteStar)
            }
        }
    }

    @ViewBuilder
    private var collectionLine: some View {
        if !collectionName.isEmpty {
            Text(verbatim: collectionName)
                .font(.subheadline)
                .foregroundStyle(.secondaryText)
        }
    }

    static func lastPrayedText(
        _ date: Date?, now: Date, isAccessibilitySize: Bool, calendar: Calendar = .current, locale: Locale = .current
    ) -> String {
        guard let date else { return String(localized: "Not prayed yet") }
        var style = Date.FormatStyle(locale: locale, calendar: calendar, timeZone: calendar.timeZone)
            .month(isAccessibilitySize ? .abbreviated : .wide)
            .day()
        if !calendar.isDate(date, equalTo: now, toGranularity: .year) { style = style.year() }
        let day = date.formatted(style)
        return isAccessibilitySize ? String(localized: "Prayed \(day)") : String(localized: "Last prayed \(day)")
    }

    static func voiceOverLabel(
        name: String, isHidden: Bool, isFavorite: Bool, collectionName: String, lastPrayed: String
    ) -> String {
        var parts = [name]
        if isHidden { parts.append(String(localized: "Hidden")) }
        if isFavorite { parts.append(String(localized: "Favorite")) }
        if !collectionName.isEmpty { parts.append(collectionName) }
        parts.append(lastPrayed)
        return parts.joined(separator: ", ")
    }

    nonisolated static func hasScrolledAway(offset: CGFloat, headerBottom: CGFloat) -> Bool {
        headerBottom > 0 && offset >= headerBottom
    }
}

private struct CardDetailContent<PrayerLink: Hashable>: View {
    let model: CardDetailModel
    let prayerRoute: (Int64) -> PrayerLink
    let onChange: () -> Void
    let onClose: () -> Void
    let keptFilter: Binding<CardDetailFilter>?

    @Environment(AppServices.self) private var services
    @Environment(DetailEditorPresenter.self) private var editors
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @State private var prayScope: PrayerTimeScope?
    @State private var confirmDelete = false
    @State private var prayerToDelete: PrayerRequestRecord?
    @State private var ownShowsAnswered = false
    @State private var tipHeight: CGFloat = 0
    @State private var headerHeight: CGFloat = 0
    @State private var isHeaderScrolledAway = false

    private var showsAnswered: Binding<Bool> { keptFilter?.showsAnswered ?? $ownShowsAnswered }

    private var isSearching: Bool {
        !model.searchText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    // Where the header row ends in the list's content, measured from the parts above it.
    private var headerBottom: CGFloat {
        guard headerHeight > 0 else { return 0 }
        let insets = IndexCardRow.pick(isHeader: true, isFirst: true, isLast: false)
            .contentInsets(isAccessibilitySize: dynamicTypeSize.isAccessibilitySize, isInCollection: false)
        // 14 pt is the list's space between the tip's section and the card's.
        let aboveCard = model.prayerCount > 0 && addPrayerTip != nil ? tipHeight + 14 : 0
        return aboveCard + insets.top + headerHeight + insets.bottom
    }

    var body: some View {
        List {
            if let card = model.card {
                // Modifiers on an empty view would still make a row, so the tip is unwrapped here.
                if model.prayerCount > 0, let tip = addPrayerTip {
                    TipView(tip, arrowEdge: .top)
                        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { tipHeight = $0 }
                        .listRowInsets(EdgeInsets())
                        .listRowBackground(Color.clear)
                        .listRowSeparator(.hidden)
                        .listSectionSeparator(.hidden)
                }
                IndexCard {
                    CardDetailHeader(
                        name: card.title, isHidden: model.isHiddenCard, isFavorite: card.isFavorite,
                        collectionName: model.collectionName, lastPrayed: model.lastPrayed
                    )
                    .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { headerHeight = $0 }
                    .scrollRow(0)
                } lines: {
                    ForEach(model.activePrayers, id: \.id) { prayerRow($0) }
                    if !model.answeredPrayers.isEmpty {
                        AnsweredPrayersDisclosure(prayers: model.answeredPrayers, isExpanded: showsAnswered) {
                            prayerRow($0)
                        }
                    }
                }
                rowsBelowCard
            }
        }
        .indexCardList()
        .keepsScroll(
            "card-\(model.cardId)", rows: [0] + (model.activePrayers + model.answeredPrayers).map(\.id))
        .onScrollGeometryChange(for: Bool.self) { [headerBottom] geometry in
            CardDetailHeader.hasScrolledAway(
                offset: geometry.contentOffset.y + geometry.contentInsets.top, headerBottom: headerBottom)
        } action: { _, isScrolledAway in
            isHeaderScrolledAway = isScrolledAway
        }
        .bottomFade { prayButton }
        // A pushed prayer's Back button reads this title, and the principal toolbar item draws over it.
        .navigationTitle(model.card?.title ?? "")
        .prayerTimeStart($prayScope)
        .navigationBarTitleDisplayMode(.inline)
        .searchable(text: searchBinding, prompt: Text("Search Prayers"))
        .toolbar { toolbar }
        // The session's cover leaves the page in place, so nothing else reads the date it wrote.
        .onChange(of: services.prayerSession == nil) { _, isOver in
            if isOver { model.load() }
        }
        .onChange(of: services.confidential.isUnlocked) { _, isUnlocked in
            // A page the lock is about to close reads nothing more, so no stored name reaches it on the way out.
            if isUnlocked || !ProtectedContent(services).hidesCard(model.cardId) {
                model.setSessionUnlocked(isUnlocked)
            }
        }
        .onChange(of: services.confidential.relockCount) {
            let content = ProtectedContent(services)
            if content.hidesCard(model.cardId) {
                onClose()
            } else if let id = prayerToDelete?.id, content.hidesPrayer(id) {
                prayerToDelete = nil
            }
        }
        .onAppear { editors.pageAppeared(.card(model.cardId), actions: editorActions) }
        // By card and not on appearing, because another card can take over a page that stays on screen.
        .onChange(of: model.cardId, initial: true) {
            editors.onLock(.card(model.cardId)) { [services] in
                let isHidden = ProtectedContent(services).hidesCard(model.cardId)
                if isHidden { onClose() }
                return isHidden
            }
        }
        .confirmationDialog(
            Text("Delete “\(model.card?.title ?? "")”?"), isPresented: $confirmDelete, titleVisibility: .visible
        ) {
            Button("Delete Card", role: .destructive) {
                if model.delete() {
                    services.reconcileReminders()
                    onClose()
                }
            }
            Button("Cancel", role: .cancel) {}
        } message: {
            switch model.prayerCount {
            case 0: EmptyView()
            case 1: Text("This also deletes its 1 prayer.")
            default: Text("This also deletes its \(model.prayerCount) prayers.")
            }
        }
        .deletePrayerDialog(isPresented: prayerDeleteBinding, title: prayerToDelete?.title ?? "") {
            if let prayer = prayerToDelete { perform {
                    model.deletePrayer(id: prayer.id)
                    services.reconcileReminders()
                } }
        }
        .alert("Couldn't Update Card", isPresented: errorBinding) {
            Button("OK") {}
        } message: {
            Text(model.errorMessage ?? "")
        }
        .alert("Couldn't Share", isPresented: shareErrorBinding) {
            Button("OK") {}
        } message: {
            Text(model.shareError ?? "")
        }
    }

    // MARK: - Toolbar

    @ToolbarContentBuilder
    private var toolbar: some ToolbarContent {
        // A name that does not fit on one line is left out, not cut off.
        ToolbarItem(placement: .principal) {
            ViewThatFits(in: .horizontal) {
                Text(verbatim: isHeaderScrolledAway ? model.card?.title ?? "" : "")
                    .font(.headline)
                    .lineLimit(1)
                Color.clear.frame(width: 0, height: 0)
            }
        }
        if #available(iOS 27, *) {
            ToolbarItemGroup(placement: .topBarTrailing) {
                shareButton
                editButton
            }
            .visibilityPriority(.high)
            ToolbarItem(placement: .topBarPinnedTrailing) { newPrayerButton }
            // A Menu of the app's own can land inside the system's More menu.
            ToolbarOverflowMenu {
                moreItems
                    .disabled(model.isMutating)
            }
        } else {
            ToolbarItemGroup(placement: .topBarTrailing) {
                shareButton
                editButton
                newPrayerButton
                moreMenu
            }
        }
    }

    @ViewBuilder
    private var shareButton: some View {
        if model.canShowShare {
            ShareMenuItem(item: model.shareItem)
                .disabled(model.isMutating)
        }
    }

    @ViewBuilder
    private var editButton: some View {
        if !model.isSystem {
            Button("Edit", systemImage: "pencil") {
                editors.open(.editCard(cardId: model.cardId, card: model.card), actions: editorActions)
            }
            .disabled(model.isMutating)
        }
    }

    private var newPrayerButton: some View {
        Button(action: addPrayer) {
            Label("New Prayer", systemImage: "plus")
        }
    }

    private var moreMenu: some View {
        Menu {
            moreItems
        } label: {
            Label("More", systemImage: "ellipsis")
        }
        .disabled(model.isMutating)
    }

    @ViewBuilder
    private var moreItems: some View {
        if !model.isSystem {
            Button(
                model.card?.isFavorite == true ? "Unfavorite" : "Favorite",
                systemImage: model.card?.isFavorite == true ? "star.slash" : "star"
            ) { perform { model.toggleFavorite() } }
        }
        Button("Move To…", systemImage: "folder", action: chooseCollection)
        if !model.isSystem {
            if model.isArchived {
                Button("Unarchive", systemImage: "tray.and.arrow.up", action: unarchive)
            } else {
                Button("Archive", systemImage: "archivebox", action: archive)
            }
            Button("Delete…", systemImage: "trash", role: .destructive) { confirmDelete = true }
        }
    }

    // MARK: - Pray

    private var prayButton: some View {
        Button {
            if let id = model.card?.id { prayScope = .cards([id]) }
        } label: {
            Label("Pray", image: .prayingHands)
                // The custom symbol vanishes from a button at accessibility sizes without this.
                .imageScale(.medium)
                .bold()
                .frame(maxWidth: .infinity)
                .prominentLabel()
        }
        .buttonStyle(.glassProminent)
        .controlSize(.large)
        .dynamicTypeSize(...DynamicTypeSize.accessibility1)
        .disabled(!model.canPray)
        // A split view also shows the collection's Pray.
        .accessibilityIdentifier("CardDetail_PrayButton")
    }

    // MARK: - Rows

    private func prayerRow(_ prayer: PrayerRequestRecord) -> some View {
        NavigationLink(value: prayerRoute(prayer.id)) {
            PrayerRow(prayer: prayer)
        }
        // The system's arrow keeps growing with the text size, so the row draws its own.
        .navigationLinkIndicatorVisibility(.hidden)
        .scrollRow(prayer.id)
        // Outside `scrollRow`, whose `id` drops the mark and leaves the line shorter than 44 pt.
        .indexCardControl()
        .swipeActions(edge: .leading) { statusButton(prayer) }
        .swipeActions(edge: .trailing) {
            Button("Delete", systemImage: "trash", role: .destructive) { prayerToDelete = prayer }
        }
        .contextMenu {
            statusButton(prayer)
            Button("Delete", systemImage: "trash", role: .destructive) { prayerToDelete = prayer }
        }
    }

    @ViewBuilder
    private func statusButton(_ prayer: PrayerRequestRecord) -> some View {
        if prayer.isAnswered {
            Button("Mark Active", systemImage: "arrow.uturn.backward") {
                perform {
                    model.markActive(prayerId: prayer.id)
                    services.reconcileReminders()
                }
            }
        } else {
            Button("Mark Answered", systemImage: "checkmark.circle") {
                perform {
                    model.markAnswered(prayerId: prayer.id)
                    services.reconcileReminders()
                }
            }
            .tint(.green)
        }
    }

    // Rows and not an overlay, so none of them covers the header card.
    private var rowsBelowCard: some View {
        Section {
            if model.prayerCount == 0 {
                if let tip = addPrayerTip { TipView(tip, arrowEdge: .top) }
                ContentUnavailableView {
                    Label("No Prayers", systemImage: "list.bullet")
                } description: {
                    Text("Add a prayer to this card.")
                        .foregroundStyle(.secondaryText)
                } actions: {
                    PageActionButton(title: "New Prayer", action: addPrayer)
                }
                // A row's default button style makes the whole row the button.
                .buttonStyle(.borderless)
            } else if isSearching && model.activePrayers.isEmpty && model.answeredPrayers.isEmpty {
                PageSearchEmptyState(text: model.searchText)
            }
            if model.isSystem {
                Text("This is the Quick Add card, so it can't be edited, favorited, archived, or deleted.")
                    .font(.footnote)
                    .foregroundStyle(.secondaryText)
            }
        }
        .listRowBackground(Color.clear)
        .listRowSeparator(.hidden)
        .listSectionSeparator(.hidden)
    }

    // MARK: - Helpers

    private func addPrayer() {
        editors.open(.addPrayer(cardId: model.cardId, card: model.card), actions: editorActions)
        services.onboarding.advance(from: .addPrayer)
    }

    private func chooseCollection() {
        // With no card loaded its collection is unknown, so no row is checked.
        let move = CardMove(currentBoxId: model.card.map { $0.boxId ?? 0 }) { boxId in
            let lowers = model.moveRequiresOwnerVerification(toBox: boxId)
            services.confidential.changeCard(lowering: lowers) { verified in
                perform {
                    model.move(toBox: boxId, ownerVerified: verified, reconcile: { services.reconcileReminders() })
                }
            }
        }
        editors.open(.moveCards(move), from: .card(model.cardId), actions: editorActions)
    }

    private func archive() {
        services.confidential.changeCard(lowering: model.archiveRequiresOwnerVerification) { verified in
            let archived = model.archive(ownerVerified: verified, reconcile: { services.reconcileReminders() })
            if archived { onClose() }
        }
    }

    private func unarchive() {
        services.confidential.changeCard(lowering: model.unarchiveRequiresOwnerVerification) { verified in
            perform { model.unarchive(ownerVerified: verified, reconcile: { services.reconcileReminders() }) }
        }
    }

    private var editorActions: DetailPageActions {
        DetailPageActions(reload: refresh, close: onClose)
    }

    private var addPrayerTip: AddPrayerTip? {
        services.onboarding.tips.currentTip as? AddPrayerTip
    }

    private func perform(_ action: () -> Void) {
        action()
        if model.errorMessage == nil { onChange() }
    }

    private func refresh() {
        model.load()
        onChange()
    }

    private var searchBinding: Binding<String> {
        Binding(
            get: { model.searchText },
            set: {
                model.searchText = $0
                keptFilter?.wrappedValue.searchText = $0
                model.load()
            })
    }

    private var errorBinding: Binding<Bool> {
        Binding(
            get: { model.errorMessage != nil },
            set: { if !$0 { model.errorMessage = nil } })
    }

    private var shareErrorBinding: Binding<Bool> {
        Binding(
            get: { model.shareError != nil },
            set: { if !$0 { model.shareError = nil } })
    }

    private var prayerDeleteBinding: Binding<Bool> {
        Binding(
            get: { prayerToDelete != nil },
            set: { if !$0 { prayerToDelete = nil } })
    }
}
