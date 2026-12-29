import PrayerKit
import SwiftUI

/// The tags column of two, and what each column adds to the system's 16 pt margin beside a Duo's fold.
nonisolated struct TagsColumns: Equatable, Sendable {
    var leadingWidth: CGFloat = 420
    var foldMargin: CGFloat = 0

    static func pick(fold: FoldLayout.Fold?) -> TagsColumns {
        guard let fold, fold.runsTopToBottom else { return TagsColumns() }
        return TagsColumns(leadingWidth: fold.leadingColumnWidth, foldMargin: fold.splitColumnMargin)
    }
}

struct TagsView: View {
    @Binding var path: [TagsRoute]
    @Environment(AppServices.self) private var services
    @Environment(\.horizontalSizeClass) private var horizontalSizeClass

    @State private var model: TagsModel?
    @State private var editingTagID: Int64?
    @State private var isCreatingTag = false
    @State private var layout = FoldLayout()
    // Above the choice of layouts, so a fold keeps the chosen tag's segment and search text and both scroll places.
    @State private var filter = TagPrayersFilter()
    @State private var scrollPlaces = ScrollPlaces()
    // There too, so a rebuilt card or tag page over the chosen tag's page is narrowed as it was.
    @State private var pageFilters: [PathPage<TagsRoute>: PageFilters] = [:]
    @State private var revision = 0
    // The split view's identity, so a new value builds it again.
    @State private var unfolds = 0

    private var chosenTagId: Int64? { TagsModel.chosenTagId(in: path) }

    private var hasLargeTitles: Bool {
        showsLargeTagTitles(horizontalSizeClass: horizontalSizeClass, fold: layout.fold)
    }

    // A Duo held wide keeps the tags list's large title, where a tag's page stays inline.
    private var listHasLargeTitle: Bool {
        hasLargeTitles || FoldLayout.isBesideFold(horizontalSizeClass: horizontalSizeClass, fold: layout.fold)
    }

    var body: some View {
        // A container of its own, so the sheets and tasks stay while the layouts are swapped.
        ZStack {
            switch layout.arrangement {
            case .oneColumn: oneColumn
            case .twoColumns: twoColumns.id(unfolds)
            case .splitAboveAndBelow: halfFolded
            }
        }
        .environment(\.scrollPlaces, scrollPlaces)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background {
            // The whole window, because the split view measures its columns from the window's edges.
            Color.clear
                .onFoldLayoutChange { arrange($0) }
                .onUnfold(keeping: scrollPlaces, rebuilding: $unfolds)
                .ignoresSafeArea()
        }
        // Behind the split view, which leaves the area of a top tab bar and of the tab sidebar undrawn.
        .pageBackdrop()
        .detailEditorSheets()
        .task {
            if model == nil { model = TagsModel(database: services.database, isSessionUnlocked: { services.confidential.isUnlocked }) }
            reload()
        }
        .onChange(of: services.confidential.isUnlocked) { reload() }
        .onChange(of: chosenTagId) { filter = TagPrayersFilter() }
        .onChange(of: path) { pageFilters = pageFilters.pruned(to: path) }
        .foldSheet(isPresented: $isCreatingTag, onDismiss: reload) {
            TagEditorView(database: services.database, tag: nil)
        }
        .foldSheet(isPresented: editingBinding, onDismiss: reload) {
            TagEditorView(
                database: services.database,
                tag: editingTagID.flatMap { model?.summary(id: $0)?.tag })
        }
    }

    private func arrange(_ next: FoldLayout) {
        if next.arrangement != layout.arrangement { scrollPlaces.keep() }
        layout = next
    }

    private func reload() {
        model?.reload()
        let kept = TagsModel.path(path, among: model?.load)
        if kept != path { path = kept }
        revision &+= 1
    }

    private var oneColumn: some View {
        NavigationStack(path: $path) {
            tagsColumn(selection: nil)
                .navigationDestination(for: TagsRoute.self) { destination($0) }
        }
    }

    private var twoColumns: some View {
        let columns = TagsColumns.pick(fold: layout.fold)
        let barRoom = FoldLayout.barRoom(horizontalSizeClass: horizontalSizeClass, fold: layout.fold)
        return NavigationSplitView(columnVisibility: .constant(.doubleColumn)) {
            tagsColumn(selection: chosenSelection)
                .leadingFoldColumn(margin: columns.foldMargin, barRoom: barRoom)
                .toolbar(removing: .sidebarToggle)
                .navigationSplitViewColumnWidth(columns.leadingWidth)
        } detail: {
            overTagStack
                .foldMargin(.leading, columns.foldMargin)
        }
        .navigationSplitViewStyle(.balanced)
    }

    // The list keeps its selection binding, so a tap on a row selects it and pushes nothing.
    private var halfFolded: some View {
        HalfFoldedArrangement {
            NavigationStack { tagsColumn(selection: chosenSelection) }
        } lower: {
            overTagStack
        }
    }

    private var overTagStack: some View {
        NavigationStack(path: overTag) {
            trailingRoot
                .navigationDestination(for: TagsRoute.self) { destination($0) }
        }
    }

    @ViewBuilder
    private var trailingRoot: some View {
        if let id = chosenTagId {
            // The page loads on appear and on its filter, not on its tag's id.
            tagPage(id, keptFilter: $filter, isBesideTags: true).id(id)
        } else {
            ContentUnavailableView("Select a Tag", systemImage: "tag")
                .pageColor()
        }
    }

    private var chosenSelection: Binding<TagsRoute?> {
        Binding(get: { path.first }, set: { path = TagsModel.path(path, choosing: $0) })
    }

    private var overTag: Binding<[TagsRoute]> {
        Binding(get: { Array(path.dropFirst()) }, set: { path = TagsModel.path(path, openingOver: $0) })
    }

    // A tag's page removes its own entry when its tag is deleted.
    private var tagPagePath: Binding<[TagsRoute]> {
        Binding(get: { path }, set: { path = TagsModel.keepingChosenTag($0) })
    }

    @ViewBuilder
    private func destination(_ route: TagsRoute) -> some View {
        switch route {
        case .tagPrayers(let id):
            // In one column the chosen tag's page is pushed, and keeps what the column beside the list shows.
            tagPage(id, keptFilter: layout.arrangement == .oneColumn ? $filter : nil)
        case .openedTag(let id):
            FilteredPage(route, in: path, filters: $pageFilters) { filters in
                tagPage(id, tagRoute: TagsRoute.openedTag(id:), keptFilter: filters.tag)
            }
        case .prayer(let id):
            PrayerDetailView(
                prayerId: id, cardRoute: TagsRoute.card(id:), openTag: { path.append(.openedTag(id: $0)) },
                revision: revision, onChange: reload, onClose: { closePage(route) })
        case .card(let id):
            FilteredPage(route, in: path, filters: $pageFilters) { filters in
                CardDetailView(
                    cardId: id, prayerRoute: TagsRoute.prayer(id:), revision: revision, onChange: reload,
                    onClose: { closePage(route) }, keptFilter: filters.card)
            }
        }
    }

    private func tagPage(
        _ id: Int64, tagRoute: @escaping (Int64) -> TagsRoute = TagsRoute.tagPrayers(id:),
        keptFilter: Binding<TagPrayersFilter>?, isBesideTags: Bool = false
    ) -> some View {
        TagPrayersView(
            tagId: id, path: tagPagePath, tagRoute: tagRoute, prayerRoute: TagsRoute.prayer(id:),
            onChange: reload, revision: revision, keptFilter: keptFilter, isBesideTags: isBesideTags,
            hasLargeTitle: hasLargeTitles)
    }

    private func closePage(_ route: TagsRoute) {
        path.close(route)
        reload()
    }

    private func tagsColumn(selection: Binding<TagsRoute?>?) -> some View {
        content(selection: selection)
            .accessibilityIdentifier("Shell_Root_tags")
            .pageColor()
            .navigationTitle(Text(AppTab.tags.title))
            .navigationBarTitleDisplayMode(.large)
            .background(
                LargeTitleRoom(isLarge: listHasLargeTitle, isHalfFolded: layout.fold?.isHalfFolded == true)
                    .ignoresSafeArea())
            .toolbar { TagsToolbar(newTag: { isCreatingTag = true }) }
            // On the column, which a pop back to it in one column shows again.
            .onAppear { reload() }
            .confirmationDialog(
                Text("Delete “\(model?.pendingDelete?.name ?? "")”?"), isPresented: deleteBinding,
                titleVisibility: .visible, presenting: model?.pendingDelete
            ) { _ in
                Button("Delete Tag", role: .destructive) {
                    model?.confirmDelete()
                    reload()
                }
                Button("Cancel", role: .cancel) {}
            } message: { _ in
                Text("It will be removed from all prayers.")
            }
            .alert("Couldn't Delete Tag", isPresented: errorBinding) {
                Button("OK") {}
            } message: {
                Text(model?.errorMessage ?? "")
            }
    }

    @ViewBuilder
    private func content(selection: Binding<TagsRoute?>?) -> some View {
        switch model?.load {
        case .none:
            ProgressView()
        case .failure:
            ContentUnavailableView {
                Label("Can't Load Tags", systemImage: "exclamationmark.triangle")
            } actions: {
                Button("Try Again") { reload() }
                    .stateButtonStyle()
                    .prominentLabel()
            }
        case .success(let summaries) where summaries.isEmpty:
            ContentUnavailableView {
                Label("No Tags", systemImage: "tag")
            } actions: {
                Button("New Tag") { isCreatingTag = true }
                    .stateButtonStyle()
                    .prominentLabel()
            }
        case .success(let summaries):
            List(selection: selection) {
                ForEach(summaries, id: \.tag.id) { summary in
                    NavigationLink(value: TagsRoute.tagPrayers(id: summary.tag.id)) {
                        TagRow(summary: summary)
                    }
                    .swipeActions(edge: .trailing, allowsFullSwipe: false) {
                        if TagsModel.canDelete(summary.tag) {
                            deleteButton(summary.tag)
                        }
                        editButton(summary.tag)
                    }
                    .contextMenu {
                        editButton(summary.tag)
                        if TagsModel.canDelete(summary.tag) {
                            deleteButton(summary.tag)
                        }
                    }
                    .tag(TagsRoute.tagPrayers(id: summary.tag.id))
                    .scrollRow(summary.tag.id)
                    .paperRow(isSelected: selection?.wrappedValue == .tagPrayers(id: summary.tag.id))
                    // A leading column would leave the arrow out.
                    .navigationLinkIndicatorVisibility(.visible)
                }
            }
            .listStyle(.insetGrouped)
            .keepsScroll("tags", rows: summaries.map(\.tag.id))
        }
    }

    private func deleteButton(_ tag: PrayerTagRecord) -> some View {
        Button("Delete", systemImage: "trash", role: .destructive) { model?.pendingDelete = tag }
    }

    private func editButton(_ tag: PrayerTagRecord) -> some View {
        Button("Edit", systemImage: "pencil") { editingTagID = tag.id }
    }

    private var deleteBinding: Binding<Bool> {
        Binding(get: { model?.pendingDelete != nil }, set: { if !$0 { model?.pendingDelete = nil } })
    }

    private var editingBinding: Binding<Bool> {
        Binding(get: { editingTagID != nil }, set: { if !$0 { editingTagID = nil } })
    }

    private var errorBinding: Binding<Bool> {
        Binding(get: { model?.errorMessage != nil }, set: { if !$0 { model?.errorMessage = nil } })
    }
}
