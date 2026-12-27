import PrayerKit
import SwiftUI

struct AppShell: View {
    @Environment(AppServices.self) private var services
    @Environment(\.scenePhase) private var scenePhase
    @State private var selection: AppTab = .home
    @State private var homePath: [HomeRoute] = []
    @State private var cardsPath: [CardsRoute] = []
    @State private var prayersPath: [PrayersRoute] = []
    @State private var tagsPath: [TagsRoute] = []
    @State private var settingsPath: [SettingsRoute] = []
    @State private var showsPrayerTimeAlert = false
    @State private var notifiedPrayers: [PrayerListItem] = []
    @State private var coverWindow = PrivacyCoverWindow()
    @State private var isCovered = false

    var body: some View {
        Group {
            switch services.phase {
            case .opening:
                ProgressView()
                    .pageColor()
            case .failed:
                ContentUnavailableView {
                    Label("Can't Open Your Prayers", systemImage: "exclamationmark.triangle")
                } actions: {
                    Button("Try Again") {
                        Task { await services.open() }
                    }
                    .stateButtonStyle()
                    .prominentLabel()
                }
                .pageColor()
            case .open, .restoring:
                tabs
                    .accessibilityHidden(services.phase == .restoring)
                    .allowsHitTesting(services.phase != .restoring)
                    .overlay {
                        if services.phase == .restoring { RestoreOverlay() }
                    }
                    .fullScreenCover(item: Bindable(services).prayerSession) { PrayerSessionView(session: $0) }
                    .environment(services.onboarding)
                    .foldSheet(isPresented: welcomeBinding) {
                        WelcomeSheet(
                            getStarted: {
                                selection = .cards
                                services.onboarding.getStarted()
                            },
                            skip: services.onboarding.skip)
                    }
                    .foldSheet(item: importSheetBinding) { item in
                        if case .payload(let payload) = item.content {
                            ConfirmImportView(database: services.database, payload: payload, cardTitle: item.cardTitle)
                        }
                    }
                    .alert("Unable to Import", isPresented: failureBinding, presenting: failure) { _ in
                        Button("OK") {}
                    } message: { failure in
                        Text(failure.message)
                    }
                    .alert("Did someone share a prayer with you?", isPresented: promptBinding) {
                        Button("Cancel", role: .cancel) { services.clipboardHandoff.cancel() }
                        Button("Import") { services.clipboardHandoff.importClipboard() }
                    } message: {
                        Text("Import it from your clipboard.")
                    }
                    .alert("No Shared Prayer Found", isPresented: nothingFoundBinding) {
                        Button("OK") { services.clipboardHandoff.acknowledgeNothingFound() }
                    } message: {
                        Text("Tap the link you received to open it.")
                    }
                    .onChange(of: services.onboarding.stage, initial: true) { services.onboarding.syncTips() }
                    .task(id: services.onboarding.run) { await services.onboarding.watchTips() }
            }
        }
        .onOpenURL { services.inboundShare.handle($0) }
        .onContinueUserActivity(NSUserActivityTypeBrowsingWeb) { services.inboundShare.handle(userActivity: $0) }
        .onChange(of: services.inboundShare.isDeepLinkSession, initial: true) { _, isDeepLink in
            if isDeepLink { services.onboarding.markDeepLinkSession() }
        }
        .accessibilityHidden(isCovered)
        .onChange(of: scenePhase, initial: true) { _, phase in
            if phase == .background { services.confidential.relock() }
            if phase == .active {
                isCovered = false
                coverWindow.hide()
                return
            }
            let hasProtected = services.phase == .open
                ? PrivacyCoverPolicy.hasProtectedCards(in: services.database) : true
            isCovered = PrivacyCoverPolicy.isCovered(isSceneActive: false, hasProtectedCards: hasProtected)
            if isCovered { coverWindow.show() } else { coverWindow.hide() }
        }
        .task {
            #if DEBUG
            services.inboundShare.handleLaunchArgument()
            #endif
            await services.open()
            await services.clipboardHandoff.run(
                isEligible: services.phase == .open && services.onboarding.showsWelcome
                    && !services.inboundShare.isDeepLinkSession)
            #if DEBUG
            if ProcessInfo.processInfo.arguments.contains(PrayerSession.debugArgument), services.phase == .open {
                let items = (try? PrayerStore(database: services.database)
                    .prayers(segment: .active, isSessionUnlocked: false)) ?? []
                services.prayerSession = PrayerSession(items: Array(items.prefix(3)), database: services.database)
            }
            #endif
        }
        .onChange(of: services.confidential.relockCount) { closeProtectedContent() }
        // Only when something was unlocked, so leaving the app from a Settings page does not close it otherwise.
        .onChange(of: services.confidential.isUnlocked) { _, isUnlocked in
            if !isUnlocked { settingsPath = [] }
        }
        .onChange(
            of: services.phase == .open && !services.isShowingRestoreResult && NotificationTapHandler.shared.hasPendingTap,
            initial: true
        ) { _, ready in
            guard ready else { return }
            let tap = NotificationTapHandler.shared
            tap.takeTap(isImportOnScreen: importSheetBinding.wrappedValue != nil || failure != nil)
            // Not `.task(id:)` on the pending flag: taking the tap clears it, which would cancel the task.
            Task {
                notifiedPrayers = await tap.prayersToOffer(services)
                showsPrayerTimeAlert = !notifiedPrayers.isEmpty
            }
        }
        .alert("Prayer Time", isPresented: $showsPrayerTimeAlert) {
            Button("Cancel", role: .cancel) {}
            Button("Pray Now") {
                services.prayerSession = PrayerSession(
                    items: notifiedPrayers, database: services.database, reconcile: { services.reconcileReminders() })
            }
        } message: {
            Text("Would you like to pray for your recently notified prayers now?")
        }
        .alert(
            "Restore Failed", isPresented: Bindable(services).showsRestoreFailure,
            presenting: services.restoreFailure
        ) { _ in
            Button("OK") {}
        } message: { failure in
            Text(failure.message)
        }
        .alert(
            "Restore Complete", isPresented: Bindable(services).showsRestoreCompletion,
            presenting: services.restoreCompletion
        ) { _ in
            Button("OK") {}
        } message: { completion in
            Text(completion.message)
        }
        .task(id: isReadyForNotificationPrompt) {
            guard isReadyForNotificationPrompt else { return }
            await requestNotificationPermissionIfNeeded()
        }
        .onChange(of: isReadyForPendingImport, initial: true) { _, ready in
            if ready, let pending = PendingImport.pickUp() {
                services.inboundShare.enqueue(pending.payload, cardTitle: pending.cardTitle)
            }
        }
    }

    // The tabs are never rebuilt, so unprotected pages keep their place. The paths are cut from here, because a
    // covered page or one on another tab may run nothing of its own. Editors, sheets and dialogs close themselves.
    private func closeProtectedContent() {
        let content = ProtectedContent(services)
        if let session = services.prayerSession, session.holdsProtectedPrayers(database: services.database) {
            services.prayerSession = nil
        }
        homePath.close(where: content.hides)
        cardsPath.close(where: content.hides)
        prayersPath.close(where: content.hides)
        tagsPath.close(where: content.hides)
    }

    // The App Group pickup joins the same FIFO as links and files, so one sheet presents every import.
    private var isReadyForPendingImport: Bool {
        scenePhase == .active && services.phase == .open
    }

    // Covers upgraders whose notification permission was never decided; the ask waits for a clear screen.
    private var isReadyForNotificationPrompt: Bool {
        scenePhase == .active && importReady && services.clipboardHandoff.isFinished
            && services.inboundShare.queue.isEmpty && !AppServices.suppressesNotificationPrompt
    }

    private func requestNotificationPermissionIfNeeded() async {
        guard NotificationPromptPolicy.shouldRequest(
            status: await NotificationAuthorization.status(),
            allowNotifications: services.preferences.allowNotifications,
            hasReminder: NotificationPromptPolicy.hasReminder(in: services.database),
            isPresentationClear: isReadyForNotificationPrompt)
        else { return }
        if await NotificationAuthorization.request() {
            services.reconcileReminders()
        } else {
            services.preferences.allowNotifications = false
        }
    }

    // The queue head waits until nothing else covers the screen (one sheet at a time).
    private var importReady: Bool {
        services.phase == .open && services.prayerSession == nil && !showsPrayerTimeAlert
            && !NotificationTapHandler.shared.holdsImports
            && !services.isShowingRestoreResult && !services.onboarding.showsWelcome
    }

    private var importSheetBinding: Binding<InboundShareHandler.Item?> {
        Binding(
            get: {
                guard importReady, let head = services.inboundShare.queue.first, case .payload = head.content else { return nil }
                return head
            },
            set: { if $0 == nil { services.inboundShare.dismissHead() } })
    }

    private var failure: InboundShareHandler.Failure? {
        guard importReady, let head = services.inboundShare.queue.first, case .failure(let failure) = head.content else { return nil }
        return failure
    }

    private var failureBinding: Binding<Bool> {
        Binding(get: { failure != nil }, set: { if !$0 { services.inboundShare.dismissHead() } })
    }

    private var welcomeBinding: Binding<Bool> {
        Binding(
            get: {
                services.onboarding.showsWelcome && services.clipboardHandoff.isFinished
                    && !services.isShowingRestoreResult
            },
            set: { _ in })
    }

    private var promptBinding: Binding<Bool> {
        Binding(
            get: { services.clipboardHandoff.prompt == .importPrompt && !services.isShowingRestoreResult },
            set: { _ in })
    }

    private var nothingFoundBinding: Binding<Bool> {
        Binding(
            get: { services.clipboardHandoff.prompt == .nothingFound && !services.isShowingRestoreResult },
            set: { _ in })
    }

    private var tabs: some View {
        TabView(selection: $selection) {
            ForEach(AppTab.allCases, id: \.self) { tab in
                Tab(value: tab) {
                    root(for: tab)
                } label: {
                    Label {
                        Text(tab.label)
                    } icon: {
                        Image(systemName: tab.systemImage)
                    }
                }
            }
        }
        .tabViewStyle(.sidebarAdaptable)
        // An open sidebar takes the collections column's place on Cards, so a 13-inch iPad starts without it.
        .defaultAdaptableTabBarPlacement(.tabBar)
        .id(services.databaseGeneration)
        .onChange(of: services.databaseGeneration) {
            homePath = []
            cardsPath = []
            prayersPath = []
            tagsPath = []
            settingsPath = []
            selection = .home
        }
    }

    @ViewBuilder
    private func root(for tab: AppTab) -> some View {
        switch tab {
        case .home:
            NavigationStack(path: $homePath) { HomeView(path: $homePath) }
                .detailEditorSheets()
        case .cards:
            CardsView(path: $cardsPath)
        case .prayers:
            PrayersView(path: $prayersPath)
        case .tags:
            TagsView(path: $tagsPath)
        case .settings:
            SettingsView(path: $settingsPath)
        }
    }
}

private struct ProminentLabel: ViewModifier {
    @Environment(\.colorScheme) private var colorScheme

    func body(content: Content) -> some View {
        content.foregroundStyle(colorScheme == .dark ? Color.black : Color.white)
    }
}

extension View {
    func prominentLabel() -> some View {
        modifier(ProminentLabel())
    }
}

/// A confirm button's symbol, which the caller names for VoiceOver. A plain image, because a bar does not pass the
/// color to a `Label`'s symbol, and unstyled while disabled, where the system's own color is the signal.
struct ConfirmSymbol: View {
    @Environment(\.isEnabled) private var isEnabled

    var body: some View {
        if isEnabled {
            Image(systemName: "checkmark").prominentLabel()
        } else {
            Image(systemName: "checkmark")
        }
    }
}
