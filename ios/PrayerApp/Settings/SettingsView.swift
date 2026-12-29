import PrayerKit
import SwiftUI

/// The arrangement Settings takes from the width class and a Duo's fold. Its width alone never splits it, so an iPad
/// stays one column.
nonisolated struct SettingsLayout: Equatable, Sendable {
    var arrangement = FoldLayout.Arrangement.oneColumn
    var leadingWidth: CGFloat = 0
    /// What each column adds to the system's 16 pt margin beside the fold.
    var foldMargin: CGFloat = 0

    static func pick(horizontalSizeClass: UserInterfaceSizeClass?, fold: FoldLayout.Fold?) -> SettingsLayout {
        guard let fold else { return SettingsLayout() }
        if FoldLayout.isBesideFold(horizontalSizeClass: horizontalSizeClass, fold: fold) {
            return SettingsLayout(
                arrangement: .twoColumns, leadingWidth: fold.leadingColumnWidth, foldMargin: fold.splitColumnMargin)
        }
        let isAboveAndBelow = fold.isHalfFolded && !fold.runsTopToBottom
        return SettingsLayout(arrangement: isAboveAndBelow ? .splitAboveAndBelow : .oneColumn)
    }
}

struct SettingsView: View {
    @Binding var path: [SettingsRoute]
    @Environment(AppServices.self) private var services
    @Environment(\.horizontalSizeClass) private var horizontalSizeClass

    @State private var geometry: FoldGeometry?
    @State private var layout = SettingsLayout()
    // The split view's identity, so a new value builds it again.
    @State private var unfolds = 0
    // All of this is above the choice of layouts, because a fold or a rotation rebuilds the list and the page.
    @State private var scrollPlaces = ScrollPlaces()
    @State private var expandedQuestions: Set<Int64> = []
    @State private var backup: BackupExportFlow?
    @State private var restore: RestoreFlow?
    @State private var getBack: GetBackFlow?
    @State private var collectionEditor: CollectionsView.EditorTarget?
    @State private var collectionToDelete: CardBoxRecord?
    @State private var collectionsRevision = 0

    private var picked: SettingsLayout { .pick(horizontalSizeClass: horizontalSizeClass, fold: geometry?.fold) }

    /// `editing` opens the collection editor at once, for a test that cannot tap the Collections row.
    init(path: Binding<[SettingsRoute]>, editing: CollectionsView.EditorTarget? = nil) {
        _path = path
        _collectionEditor = State(initialValue: editing)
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
                .onGeometryChange(for: FoldGeometry.self) { FoldGeometry($0) } action: { geometry = $0 }
                .onUnfold(keeping: scrollPlaces, rebuilding: $unfolds)
                .ignoresSafeArea()
        }
        // Behind the split view, which leaves the area of a top tab bar and of the tab sidebar undrawn.
        .pageBackdrop()
        .onChange(of: picked) { arrange($1) }
        .task {
            if backup == nil { backup = BackupExportFlow(database: services.database) }
            if restore == nil { restore = RestoreFlow(services: services) }
            if getBack == nil { getBack = GetBackFlow(services: services) }
        }
        .backupPresentation(backup)
        .restorePresentation(restore)
        .getBackPresentation(getBack)
        .foldSheet(item: $collectionEditor, onDismiss: reloadCollections) { target in
            CollectionEditorView(database: services.database, collection: target.record, onFinish: {})
        }
        .collectionDeleteFlow(target: $collectionToDelete, onDeleted: reloadCollections)
        // A page left and opened again starts with its questions closed.
        .onChange(of: path.chosenPage) { expandedQuestions = [] }
    }

    private func arrange(_ next: SettingsLayout) {
        if next.arrangement != layout.arrangement { scrollPlaces.keep() }
        layout = next
    }

    private func reloadCollections() {
        collectionsRevision &+= 1
    }

    private var oneColumn: some View {
        NavigationStack(path: $path) {
            list(selection: nil)
                .navigationDestination(for: SettingsRoute.self) { page($0) }
        }
    }

    private var twoColumns: some View {
        NavigationSplitView(columnVisibility: .constant(.doubleColumn)) {
            list(selection: $path.chosenPage)
                .foldMargin(.trailing, layout.foldMargin)
                .toolbar(removing: .sidebarToggle)
                .navigationSplitViewColumnWidth(layout.leadingWidth)
        } detail: {
            chosenStack
                .foldMargin(.leading, layout.foldMargin)
        }
        .navigationSplitViewStyle(.balanced)
    }

    private var halfFolded: some View {
        HalfFoldedArrangement {
            NavigationStack { list(selection: $path.chosenPage) }
        } lower: {
            chosenStack
        }
    }

    private var chosenStack: some View {
        NavigationStack {
            if let route = path.chosenPage { page(route) }
        }
    }

    @ViewBuilder
    private func page(_ route: SettingsRoute) -> some View {
        switch route {
        case .appSettings:
            AppSettingsView(preferences: services.preferences)
        case .help:
            HelpView(expanded: $expandedQuestions)
        case .about:
            AboutView()
        case .collections:
            CollectionsView(editor: $collectionEditor, deleteTarget: $collectionToDelete, revision: $collectionsRevision)
        case .backup:
            BackupRestoreView(flow: backup, restore: restore, getBack: getBack)
        }
    }

    private func list(selection: Binding<SettingsRoute?>?) -> some View {
        List(selection: selection) {
            Section { row(.appSettings, selection: selection) }
            Section {
                row(.collections, selection: selection)
                row(.backup, selection: selection)
            }
            Section {
                row(.help, selection: selection)
                row(.about, selection: selection)
            }
        }
        .listStyle(.insetGrouped)
        .accessibilityIdentifier("Shell_Root_settings")
        .keepsScroll("settings", rows: [1, 2, 3, 4, 5])
        .frame(maxWidth: 700)
        .pageColor()
        .navigationTitle(Text(AppTab.settings.title))
        .navigationBarTitleDisplayMode(.large)
        .background(
            LargeTitleRoom(
                isLarge: layout.arrangement == .twoColumns, isHalfFolded: geometry?.fold?.isHalfFolded == true)
                .ignoresSafeArea())
    }

    @ViewBuilder
    private func row(_ route: SettingsRoute, selection: Binding<SettingsRoute?>?) -> some View {
        let link = NavigationLink(value: route) {
            SettingsRow(
                title: route.title, systemImage: route.systemImage, tint: route.tint, symbolColor: route.symbolColor)
        }
        .accessibilityIdentifier("settings.row.\(route.identifier)")
        .tag(route)
        .scrollRow(route.scrollID)
        if let selection {
            link
                .paperRow(isSelected: selection.wrappedValue == route)
                // A leading column would leave the arrow out.
                .navigationLinkIndicatorVisibility(.visible)
        } else {
            link
        }
    }
}

private extension [SettingsRoute] {
    /// App Settings shows beside or below the list until a row is tapped, and is not written to the path, so a one
    /// column layout still opens on the list. A list torn down by a switch of layouts can set nil, which is no
    /// choice of the person's.
    var chosenPage: SettingsRoute? {
        get { first ?? .appSettings }
        set { if let newValue { self = [newValue] } }
    }
}

private extension SettingsRoute {
    var scrollID: Int64 {
        switch self {
        case .appSettings: 1
        case .collections: 2
        case .backup: 3
        case .help: 4
        case .about: 5
        }
    }

    var identifier: String {
        switch self {
        case .appSettings: "appSettings"
        case .collections: "collections"
        case .backup: "backup"
        case .help: "help"
        case .about: "about"
        }
    }

    var title: LocalizedStringResource {
        switch self {
        case .appSettings: "App Settings"
        case .collections: "Collections"
        case .backup: "Backup & Restore"
        case .help: "Help"
        case .about: "About"
        }
    }

    var systemImage: String {
        switch self {
        case .appSettings: "gearshape.fill"
        case .collections: "folder.fill"
        case .backup: "arrow.triangle.2.circlepath"
        case .help: "questionmark"
        case .about: "info"
        }
    }

    var tint: Color {
        switch self {
        case .appSettings, .about: Color(.systemGray)
        case .collections: Color.accentColor
        case .backup: Color(.systemBlue)
        case .help: Color(.systemPurple)
        }
    }

    /// The accent is light in dark mode, where white on it is too faint.
    var symbolColor: Color {
        switch self {
        case .collections: Color.onAccent
        case .appSettings, .backup, .help, .about: Color.white
        }
    }
}
