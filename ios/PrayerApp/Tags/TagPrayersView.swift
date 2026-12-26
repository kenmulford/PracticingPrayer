import PrayerKit
import SwiftUI

struct TagPrayersView<Route: Hashable>: View {
    let tagId: Int64
    @Binding var path: [Route]
    let tagRoute: (Int64) -> Route
    let prayerRoute: (Int64) -> Route
    let onChange: () -> Void
    @Environment(AppServices.self) private var services
    @Environment(DetailEditorPresenter.self) private var editors

    private var isSessionUnlocked: Bool { services.confidential.isUnlocked }

    @State private var model: TagsModel?
    @State private var segment: PrayerSegment = .active
    @State private var searchText = ""
    @State private var load: Result<[PrayerListItem], any Error>?
    @State private var pendingDelete: PrayerListItem?
    @State private var errorMessage: String?
    @State private var prayScope: PrayerTimeScope?

    private struct Query: Hashable {
        var segment: PrayerSegment
        var searchText: String
    }

    private var tag: PrayerTagRecord? { model?.summary(id: tagId)?.tag }

    var body: some View {
        content
            .accessibilityIdentifier("TagPrayers_Root")
            .pageColor()
            .navigationTitle(tag?.name ?? "")
            .navigationBarTitleDisplayMode(.inline)
            .searchable(text: $searchText, prompt: Text("Search Prayers"))
            .safeAreaBar(edge: .top) {
                Picker("Prayers", selection: $segment) {
                    Text("Active").tag(PrayerSegment.active)
                    Text("Answered").tag(PrayerSegment.answered)
                    Text("All").tag(PrayerSegment.all)
                }
                .pickerStyle(.segmented)
                .labelsHidden()
                .padding(.horizontal)
                .padding(.bottom, 8)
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
            .task(id: Query(segment: segment, searchText: searchText)) { reload() }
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
                }
            }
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
