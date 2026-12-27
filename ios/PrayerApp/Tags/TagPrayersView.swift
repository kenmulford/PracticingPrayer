import PrayerKit
import SwiftUI

/// Tags and a tag's page take large titles only on iPad, which is a regular width with no fold.
nonisolated func showsLargeTagTitles(horizontalSizeClass: UserInterfaceSizeClass?, fold: FoldLayout.Fold?) -> Bool {
    horizontalSizeClass == .regular && fold == nil
}

/// UIKit can build a split view column's bar, or a pushed page's, with no room for the large title asked for, and
/// SwiftUI has no way to ask again. Sizing the bar to fit gives the title that room.
struct LargeTitleRoom: UIViewControllerRepresentable {
    let isLarge: Bool

    func makeUIViewController(context: Context) -> Controller { Controller() }

    func updateUIViewController(_ controller: Controller, context: Context) {
        controller.isLarge = isLarge
    }

    final class Controller: UIViewController {
        var isLarge = false {
            didSet { if isLarge != oldValue { apply() } }
        }

        override func viewDidAppear(_ animated: Bool) {
            super.viewDidAppear(animated)
            apply()
        }

        override func viewDidLayoutSubviews() {
            super.viewDidLayoutSubviews()
            apply()
        }

        // After the layout pass under way, which would size the bar again.
        private func apply() {
            Task { [weak self] in self?.sizeBar() }
        }

        private func sizeBar() {
            guard isLarge, let navigation = navigationController, let page = navigation.topViewController?.view
            else { return }
            // A scrolled list has put the title away, and sizing the bar then would bring it back over the list.
            let isScrolled = scrollViews(in: page).contains { $0.contentOffset.y + $0.adjustedContentInset.top > 1 }
            if !isScrolled { navigation.navigationBar.sizeToFit() }
        }

        private func scrollViews(in view: UIView) -> [UIScrollView] {
            ((view as? UIScrollView).map { [$0] } ?? []) + view.subviews.flatMap { scrollViews(in: $0) }
        }
    }
}

/// What a tag's page is narrowed to.
struct TagPrayersFilter: Hashable {
    var segment: PrayerSegment = .active
    var searchText = ""
}

struct TagPrayersView<Route: Hashable>: View {
    let tagId: Int64
    @Binding var path: [Route]
    let tagRoute: (Int64) -> Route
    let prayerRoute: (Int64) -> Route
    let onChange: () -> Void
    /// Bumped by a screen that changed tags or prayers while this page stayed up.
    var revision = 0
    /// Held by a screen that rebuilds this page when its layout changes.
    var keptFilter: Binding<TagPrayersFilter>?
    /// True beside or below the tags list, where the prayers are 600 pt wide at most.
    var isBesideTags = false
    /// Read by the screen above any split view column, because a column's own width class is compact.
    var hasLargeTitle = false
    @Environment(AppServices.self) private var services
    @Environment(DetailEditorPresenter.self) private var editors

    private var isSessionUnlocked: Bool { services.confidential.isUnlocked }

    @State private var model: TagsModel?
    @State private var ownFilter = TagPrayersFilter()
    @State private var load: Result<[PrayerListItem], any Error>?
    @State private var pendingDelete: PrayerListItem?
    @State private var errorMessage: String?
    @State private var prayScope: PrayerTimeScope?

    private var filter: Binding<TagPrayersFilter> { keptFilter ?? $ownFilter }
    private var segment: PrayerSegment { filter.wrappedValue.segment }
    private var searchText: String { filter.wrappedValue.searchText }

    private var tag: PrayerTagRecord? { model?.summary(id: tagId)?.tag }

    var body: some View {
        content
            .accessibilityIdentifier("TagPrayers_Root")
            .pageColor()
            .navigationTitle(tag?.name ?? "")
            .navigationBarTitleDisplayMode(hasLargeTitle ? .large : .inline)
            .background(LargeTitleRoom(isLarge: hasLargeTitle).ignoresSafeArea())
            .searchable(text: filter.searchText, prompt: Text("Search Prayers"))
            .safeAreaBar(edge: .top) {
                Picker("Prayers", selection: filter.segment) {
                    Text("Active").tag(PrayerSegment.active)
                    Text("Answered").tag(PrayerSegment.answered)
                    Text("All").tag(PrayerSegment.all)
                }
                .pickerStyle(.segmented)
                .labelsHidden()
                .padding(.horizontal)
                .padding(.bottom, 8)
                // 600 pt for the control and 16 pt of padding on each side.
                .frame(maxWidth: isBesideTags ? 632 : .infinity)
            }
            .toolbar {
                TagPrayersToolbar(
                    canDelete: tag.map(TagsModel.canDelete) ?? false,
                    edit: { editors.open(.editTag(tagId: tagId, tag: tag), actions: editorActions) },
                    requestDelete: { model?.pendingDelete = tag })
            }
            .prayerTimeStart($prayScope)
            .deletePrayerDialog(isPresented: deleteBinding, title: pendingDelete?.record.title ?? "") {
                if let item = pendingDelete { perform { try store.delete(id: item.record.id) } }
            }
            .confirmationDialog(
                Text("Delete “\(model?.pendingDelete?.name ?? "")”?"), isPresented: tagDeleteBinding,
                titleVisibility: .visible, presenting: model?.pendingDelete
            ) { _ in
                Button("Delete Tag", role: .destructive) {
                    if model?.confirmDelete() == true {
                        popSelf()
                        onChange()
                    }
                }
                Button("Cancel", role: .cancel) {}
            } message: { _ in
                Text("It will be removed from all prayers.")
            }
            .alert("Couldn't Update Prayer", isPresented: errorBinding) {
                Button("OK") {}
            } message: {
                Text(errorMessage ?? "")
            }
            .alert("Couldn't Delete Tag", isPresented: tagErrorBinding) {
                Button("OK") {}
            } message: {
                Text(model?.errorMessage ?? "")
            }
            .task {
                if model == nil { model = TagsModel(database: services.database, isSessionUnlocked: { services.confidential.isUnlocked }) }
                reloadTag()
            }
            .onAppear {
                reload()
                editors.pageAppeared(.tag(tagId), actions: editorActions)
            }
            .onChange(of: services.confidential.isUnlocked) {
                reload()
                reloadTag()
            }
            .onChange(of: revision) {
                reloadTag()
                reload()
            }
            .task(id: filter.wrappedValue) { reload() }
    }

    private var store: PrayerStore { PrayerStore(database: services.database) }

    // The page has nothing to close: a prayer deleted in its editor only leaves the list.
    private var editorActions: DetailPageActions {
        DetailPageActions(
            reload: {
                reloadTag()
                reload()
                onChange()
            }, close: {})
    }

    @ViewBuilder
    private var content: some View {
        switch load {
        case .none:
            ProgressView()
        case .failure:
            ContentUnavailableView {
                Label("Can't Load Prayers", systemImage: "exclamationmark.triangle")
            } actions: {
                Button("Try Again") { reload() }
                    .buttonStyle(.borderedProminent)
                    .prominentLabel()
            }
        case .success(let items) where items.isEmpty:
            if !searchText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                PageSearchEmptyState(text: searchText)
            } else {
                switch segment {
                case .active: ContentUnavailableView("No Active Prayers", systemImage: "list.bullet")
                case .answered: ContentUnavailableView("No Answered Prayers", systemImage: "list.bullet")
                case .all: ContentUnavailableView("No Prayers", systemImage: "list.bullet")
                }
            }
        case .success(let items):
            List {
                ForEach(items, id: \.record.id) { item in
                    NavigationLink(value: prayerRoute(item.record.id)) {
                        PrayerListRow(
                            prayer: item.record, cardTitle: item.cardTitle, isImported: item.record.isImported ?? false)
                    }
                    .prayerRowActions(
                            item,
                            setAnswered: { answered in
                                perform {
                                    if answered {
                                        try store.markAnswered(id: item.record.id, now: .now)
                                    } else {
                                        try store.markActive(id: item.record.id, now: .now)
                                    }
                                }
                            },
                            pray: { prayScope = .prayers([item.record.id]) },
                            edit: {
                                editors.open(.editPrayer(item.record.id), from: .tag(tagId), actions: editorActions)
                            },
                            requestDelete: { pendingDelete = item })
                    .scrollRow(item.record.id)
                    .paperRow()
                }
            }
            .listStyle(.insetGrouped)
            .sideMargins { width in
                guard isBesideTags else { return nil }
                let margin = indexCardMargin(listWidth: width)
                return EdgeInsets(top: 0, leading: margin, bottom: 0, trailing: margin)
            }
            .keepsScroll("tag-\(tagId)", rows: items.map(\.record.id))
        }
    }

    private var deleteBinding: Binding<Bool> {
        Binding(get: { pendingDelete != nil }, set: { if !$0 { pendingDelete = nil } })
    }

    private var tagDeleteBinding: Binding<Bool> {
        Binding(get: { model?.pendingDelete != nil }, set: { if !$0 { model?.pendingDelete = nil } })
    }

    private var errorBinding: Binding<Bool> {
        Binding(get: { errorMessage != nil }, set: { if !$0 { errorMessage = nil } })
    }

    private var tagErrorBinding: Binding<Bool> {
        Binding(get: { model?.errorMessage != nil }, set: { if !$0 { model?.errorMessage = nil } })
    }

    private func perform(_ change: () throws -> Void) {
        do {
            try change()
            services.reconcileReminders()
        } catch {
            errorMessage = error.localizedDescription
        }
        reload()
        onChange()
    }

    private func reload() {
        load = Result {
            try store.prayers(
                segment: segment, search: searchText, tagIds: [tagId], isSessionUnlocked: isSessionUnlocked)
        }
    }

    private func reloadTag() {
        model?.reload()
        if model?.summary(id: tagId) == nil, case .success? = model?.load { popSelf() }
    }

    private func popSelf() {
        path.removeAll { $0 == tagRoute(tagId) }
    }
}
