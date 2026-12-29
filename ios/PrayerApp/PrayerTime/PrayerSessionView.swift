import PrayerKit
import SwiftUI

struct PrayerSessionView: View {
    @Environment(AppServices.self) private var services
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @Environment(\.horizontalSizeClass) private var horizontalSizeClass
    @Environment(\.verticalSizeClass) private var verticalSizeClass
    @Environment(\.scenePhase) private var scenePhase
    // The spacing of the card's ruled lines, on the phone card and on the larger one.
    @ScaledMetric(relativeTo: .body) private var lineSpacing: CGFloat = 32
    @ScaledMetric(relativeTo: .body) private var largeLineSpacing: CGFloat = 46
    let session: PrayerSession
    @State private var isAuto = false
    @State private var isPaused = false
    @State private var secondsRemaining = 0
    @State private var interval = 30
    /// The window's size and fold, which pick the layout.
    @State private var geometry: FoldGeometry?
    /// The fold in the card area's coordinates, which an open Duo held wide lays its two sides beside.
    @State private var areaFold: FoldLayout.Fold?
    @State private var slot = PrayerCardSlot()
    @State private var hasVerticalBar = false
    @State private var measurements = PrayerSession.FaceMeasurements()
    @GestureState private var isSwiping = false
    @AccessibilityFocusState(for: .voiceOver) private var focus: PrayerCardFocus?
    // The alert takes focus off the card, so a try from it moves from where the failed move found focus.
    @State private var focusAtFailure: PrayerCardFocus?
    @State private var showsCards = false
    /// True from the sheet's opening until it has gone, which holds the countdown.
    @State private var isChoosingCard = false
    @State private var chosenCard: Int?

    init(session: PrayerSession) {
        self.session = session
    }

    private var layout: PrayerTimeLayout {
        // The Duo came with iOS 27.1, so an earlier system has the flat layout alone.
        guard #available(iOS 27.1, *), let geometry else { return .flat }
        return .pick(size: geometry.size, fold: geometry.fold)
    }

    var body: some View {
        // A container of its own, so the countdown, the alerts and the rotation allowance stay while a fold
        // swaps the layout under it.
        ZStack {
            if geometry != nil {
                if layout == .halfFoldedTall { halfFoldedTall } else { oneNavigationStack }
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background {
            Color.clear
                .onGeometryChange(for: FoldGeometry.self) { FoldGeometry($0) } action: { geometry = $0 }
                .ignoresSafeArea()
        }
        .background(.prayerTimeBackground)
        .onAppear {
            interval = PrayerSession.autoInterval(stored: services.preferences.autoModeIntervalSeconds)
            AppDelegate.setPrayerSessionActive(true)
            #if DEBUG
            if ProcessInfo.processInfo.arguments.contains(PrayerSession.debugAutoArgument) {
                startAuto()
            }
            #endif
        }
        .onDisappear { AppDelegate.setPrayerSessionActive(false) }
        .onReceive(NotificationCenter.default.publisher(for: UIScene.willDeactivateNotification)) { _ in
            AppDelegate.prayerSessionWillDeactivate()
        }
        .onReceive(NotificationCenter.default.publisher(for: UIScene.didActivateNotification)) { _ in
            AppDelegate.prayerSessionDidActivate()
        }
        .alert("Couldn't Mark Answered", isPresented: errorBinding) {
            Button("OK") {}
        } message: {
            Text(session.errorMessage ?? "")
        }
        .alert("Couldn't Record Prayer", isPresented: Bindable(session).showsRecordingFailure) {
            // A turn later, after the alert has cleared its binding, or that would clear this try's failure.
            Button("Try Again") { Task { animated(from: focusAtFailure) { session.tryAgain() } } }
            Button("Continue Without Recording") {
                animated(from: focusAtFailure) { session.continueWithoutRecording() }
            }
        } message: {
            Text(session.recordingFailure ?? "")
        }
        .onChange(of: session.showsRecordingFailure) { _, failed in
            isPaused = PrayerSession.isPaused(isPaused, isAuto: isAuto, recordingFailed: failed)
        }
        .foldSheet(isPresented: $showsCards, onDismiss: goToChosenCard) {
            SessionCardsSheet(session: session, isSessionUnlocked: services.confidential.isUnlocked) {
                chosenCard = $0
            }
        }
        .task(id: isCountingDown) {
            guard isCountingDown else { return }
            while true {
                try? await Task.sleep(for: .seconds(1))
                if Task.isCancelled { return }
                secondsRemaining -= 1
                if secondsRemaining <= 0 { animated { session.next() } }
            }
        }
        .onChange(of: currentMeasurements) { _, measured in
            session.regroup(measured)
        }
        .onChange(of: session.moves) {
            if isAuto { secondsRemaining = interval }
        }
        .sensoryFeedback(.success, trigger: session.answeredIds) { old, new in new.count > old.count }
        .onChange(of: session.isComplete) { _, complete in
            if complete { isAuto = false; isPaused = false }
        }
        .onChange(of: scenePhase) { _, phase in
            if phase == .background && isAuto { isPaused = true }
        }
    }

    private var isCountingDown: Bool {
        isAuto && !isPaused && !session.isComplete && !isChoosingCard
    }

    /// The move waits for the sheet to go, so VoiceOver hears it and the new card can take its focus.
    private func goToChosenCard() {
        isChoosingCard = false
        guard let card = chosenCard else { return }
        chosenCard = nil
        animated(from: session.face.map { .name(face: $0.id) }) { session.goToCard(card) }
    }

    /// Every layout but half folded tall, with the bars or the rail where the system puts them.
    private var oneNavigationStack: some View {
        NavigationStack {
            cardArea
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    topBar
                    bottomBar
                }
                .onVerticalBarChange { hasVerticalBar = $0 }
        }
    }

    /// The top bar and the card above the fold, and the controls as large buttons below it.
    private var halfFoldedTall: some View {
        HalfFoldedArrangement(background: .prayerTimeBackground) {
            NavigationStack {
                cardArea
                    .navigationBarTitleDisplayMode(.inline)
                    .toolbar { topBar }
            }
        } lower: {
            ZStack {
                if session.isComplete {
                    PrayerSessionDoneButton(isSwiping: isSwiping, focus: $focus) { services.prayerSession = nil }
                } else {
                    PrayerTimeLargeControls(
                        controls: session.barControls(isAuto: isAuto), isFirst: session.isFirst, isPaused: isPaused,
                        previous: { animated { session.previous() } },
                        pauseResume: { isPaused ? resumeAuto() : pauseAuto() },
                        next: { animated { session.next() } },
                        focus: $focus)
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }

    @ToolbarContentBuilder
    private var topBar: some ToolbarContent {
        ToolbarItem(placement: .topBarLeading) {
            Button(role: .close) {
                services.prayerSession = nil
            }
            .accessibilityLabel("Close")
            .accessibilityIdentifier("PrayerSession_Close")
        }
        ToolbarItem(placement: .topBarTrailing) {
            autoMenu
        }
        // Half folded wide, a centered name would sit on the fold, so the leading half draws it.
        if let name = session.collectionName, layout != .halfFoldedWide {
            ToolbarItem(placement: .principal) {
                collectionTitle(name)
                    .barLabel()
            }
        }
    }

    @ViewBuilder
    private func collectionTitle(_ name: String) -> some View {
        if session.canChooseCard {
            Button {
                isChoosingCard = true
                showsCards = true
            } label: {
                // Plain views, since a toolbar cuts a `Label` down to its symbol.
                HStack(spacing: 4) {
                    Text(verbatim: name)
                        .lineLimit(1)
                    Image(systemName: "chevron.down")
                        .imageScale(.small)
                        .accessibilityHidden(true)
                }
                .frame(minWidth: 44, minHeight: 44)
                .contentShape(.rect)
            }
            .accessibilityLabel(Text(verbatim: name))
            .accessibilityHint("Shows your cards by collection")
            .accessibilityIdentifier("PrayerSession_Title")
        } else {
            Text(verbatim: name)
                .lineLimit(1)
                .accessibilityIdentifier("PrayerSession_Title")
        }
    }

    private var errorBinding: Binding<Bool> {
        Binding(get: { session.errorMessage != nil }, set: { if !$0 { session.errorMessage = nil } })
    }

    private var autoMenu: some View {
        Menu {
            Toggle("Auto Advance", isOn: Binding(get: { isAuto }, set: { $0 ? startAuto() : stopAuto() }))
                .disabled(!session.canAutoAdvance)
                .accessibilityIdentifier("PrayerSession_AutoToggle")
            Picker("Interval", selection: Binding(get: { interval }, set: setInterval)) {
                Text("30 Seconds").tag(30)
                Text("1 Minute").tag(60)
                Text("2 Minutes").tag(120)
            }
            .accessibilityIdentifier("PrayerSession_IntervalPicker")
        } label: {
            if isAuto {
                // The color reaches a toolbar's plain image and not the symbol of its `Label`.
                Image(systemName: "timer")
                    .prominentLabel()
            } else {
                Label("Auto Advance", systemImage: "timer")
            }
        }
        .modifier(ProminentWhileOn(isOn: isAuto))
        .accessibilityLabel("Auto Advance")
        .accessibilityIdentifier("PrayerSession_AutoMenu")
    }

    private func startAuto() {
        isAuto = true
        isPaused = false
        secondsRemaining = interval
        AccessibilityNotification.Announcement(String(localized: "Auto-advance started")).post()
    }

    private func stopAuto() {
        isAuto = false
        isPaused = false
    }

    private func pauseAuto() {
        isPaused = true
        AccessibilityNotification.Announcement(String(localized: "Paused")).post()
    }

    private func resumeAuto() {
        secondsRemaining = interval
        isPaused = false
        AccessibilityNotification.Announcement(String(localized: "Resumed")).post()
    }

    private func setInterval(_ new: Int) {
        interval = new
        services.preferences.autoModeIntervalSeconds = new
        if isAuto { secondsRemaining = new }
    }

    private var cardArea: some View {
        content
            .onGeometryChange(for: FoldLayout.Fold?.self) { FoldGeometry($0).fold } action: { areaFold = $0 }
            .background {
                if let cardSize {
                    IndexCardRuler(
                        session: session, size: cardSize, line: line(for: cardSize), measurements: $measurements)
                }
            }
            .background(.prayerTimeBackground)
    }

    private var cardSize: IndexCardStackSize? {
        guard slot.size.width > 0, slot.size.height > 0 else { return nil }
        return .pick(
            space: slot.size, horizontal: horizontalSizeClass, vertical: verticalSizeClass,
            isAccessibilitySize: dynamicTypeSize.isAccessibilitySize, layout: layout)
    }

    private func line(for size: IndexCardStackSize) -> CGFloat {
        size.isLarge ? largeLineSpacing : lineSpacing
    }

    private var currentMeasurements: PrayerSession.FaceMeasurements {
        var current = measurements
        // A size from the layout before would split the cards once more on the way to the new one.
        if let cardSize, slot.layout == layout {
            // The card's bottom border is no room for a prayer, and one ruled line stays blank between prayers.
            current.faceSize = CGSize(width: cardSize.card.width, height: cardSize.card.height - 1)
            current.spacing = line(for: cardSize)
        }
        current.isAccessibilitySize = dynamicTypeSize.isAccessibilitySize
        return current
    }

    private var content: some View {
        // Nil leaves the completion screen the whole width.
        let leadingSide = layout.endsOnLeadingSide ? areaFold?.leadingColumnWidth : nil
        return ZStack {
            if session.isComplete {
                completion
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .padding(.trailing, leadingSide == nil ? 0 : FoldLayout.Fold.columnMargin)
                    .frame(width: leadingSide)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .accessibilityAction(named: "Previous") { animated { session.previous() } }
            }
            if layout == .halfFoldedWide {
                halves
            } else {
                cardPlace
            }
        }
        .contentShape(Rectangle())
        .simultaneousGesture(swipe)
        .accessibilityScrollAction { edge in
            switch edge {
            case .trailing: animated { session.next() }
            case .leading: animated { session.previous() }
            default: break
            }
        }
    }

    private var swipe: some Gesture {
        DragGesture(minimumDistance: 20)
            .updating($isSwiping) { drag, isSwiping, _ in
                if IndexCardSwipe.isAcross(drag.translation) { isSwiping = true }
            }
            .onEnded { drag in
                switch IndexCardSwipe.pick(drag.translation) {
                case .next: animated { session.next() }
                case .previous: animated { session.previous() }
                case nil: break
                }
            }
    }

    /// The card stack, centered in the space it is sized to.
    private var cardPlace: some View {
        ZStack {
            if let cardSize {
                IndexCardStack(
                    session: session, size: cardSize, line: line(for: cardSize), exit: slot.size.width * 1.5,
                    isSwiping: isSwiping, showsEdges: layout != .halfFoldedWide, focus: $focus)
            }
        }
        // With no minimum the frame is never smaller than the card, and the slot would report the old card's size.
        .frame(minWidth: 0, maxWidth: .infinity, minHeight: 0, maxHeight: .infinity)
        .background {
            Color.clear
                .onGeometryChange(for: PrayerCardSlot.self) { [layout] proxy in
                    PrayerCardSlot(layout: layout, size: proxy.size)
                } action: { measured in
                    slot = slot.taking(measured, isComplete: session.isComplete)
                }
                // A new layout reports its size even when it matches the size before.
                .id(layout)
                // It lies over the completion screen, which scrolls.
                .allowsHitTesting(false)
        }
    }

    /// Half folded wide: the card on the leading half, and on the trailing half the face Next brings up.
    private var halves: some View {
        VStack(spacing: 8) {
            row {
                if let name = session.collectionName {
                    collectionTitle(name)
                        .font(.headline)
                        // A swipe that starts on the name moves the card and does not also open the sheet.
                        .disabled(isSwiping)
                }
            } trailing: {
                if session.nextFace != nil {
                    Text("Next")
                        .font(.subheadline.weight(.semibold))
                        .foregroundStyle(.secondaryText)
                        .accessibilityHidden(true)
                }
            }
            row {
                cardPlace
            } trailing: {
                nextCard
            }
        }
    }

    private func row(
        @ViewBuilder leading: () -> some View, @ViewBuilder trailing: () -> some View
    ) -> some View {
        // Each side keeps 20 pt from the middle of the fold.
        HStack(spacing: 0) {
            ZStack { leading() }
                .frame(maxWidth: .infinity)
                .padding(.leading, 16)
                .padding(.trailing, 16 + FoldLayout.Fold.columnMargin)
                .frame(width: areaFold?.leadingColumnWidth)
            ZStack { trailing() }
                .frame(maxWidth: .infinity)
                .padding(.leading, 16 + FoldLayout.Fold.columnMargin)
                .padding(.trailing, 16)
        }
    }

    private var nextCard: some View {
        GeometryReader { side in
            ZStack {
                if let face = session.nextFace, let cardSize {
                    // The rail can leave this half narrower than the other.
                    let size = IndexCardStackSize(
                        card: CGSize(
                            width: min(cardSize.card.width, side.size.width), height: cardSize.card.height),
                        isLarge: false)
                    IndexCardPreview(session: session, face: face, size: size, line: line(for: size))
                }
            }
            .frame(width: side.size.width, height: side.size.height)
        }
    }

    private var completion: some View {
        // Half folded tall, Done sits below the fold.
        PrayerSessionCompletion(
            message: session.completionMessage, isSwiping: isSwiping, showsDone: layout != .halfFoldedTall,
            focus: $focus
        ) {
            services.prayerSession = nil
        }
    }

    @ToolbarContentBuilder
    private var bottomBar: some ToolbarContent {
        let controls = session.barControls(isAuto: isAuto)
        if !controls.isEmpty {
            ToolbarItem(placement: .bottomBar) { previousButton }
            ToolbarSpacer(.flexible, placement: .bottomBar)
            if controls.contains(.pauseResume) {
                ToolbarItem(placement: .bottomBar) { pauseResumeButton }
                ToolbarSpacer(.flexible, placement: .bottomBar)
            }
            ToolbarItem(placement: .bottomBar) { nextButton }
        }
    }

    private var previousButton: some View {
        Button {
            animated { session.previous() }
        } label: {
            // A side rail takes symbols and leaves a text item in a horizontal bar.
            if hasVerticalBar {
                Label("Previous", systemImage: "chevron.left")
            } else {
                // A toolbar cuts a `Label` down to its symbol whatever its style, so the bar's words are plain views.
                HStack {
                    Image(systemName: "chevron.left")
                    Text("Previous")
                }
                .barLabel()
            }
        }
        .disabled(session.isFirst)
        .accessibilityLabel("Previous")
        .accessibilityFocused($focus, equals: .previous)
    }

    private var pauseResumeButton: some View {
        Button {
            isPaused ? resumeAuto() : pauseAuto()
        } label: {
            if hasVerticalBar {
                Label(isPaused ? "Resume" : "Pause", systemImage: isPaused ? "play.fill" : "pause.fill")
            } else {
                HStack {
                    Image(systemName: isPaused ? "play.fill" : "pause.fill")
                    Text(isPaused ? "Resume" : "Pause")
                }
                .barLabel()
            }
        }
        .accessibilityLabel(isPaused ? "Resume" : "Pause")
        .accessibilityIdentifier("PrayerSession_PauseResume")
        .accessibilityFocused($focus, equals: .pauseResume)
    }

    private var nextButton: some View {
        Button {
            animated { session.next() }
        } label: {
            if hasVerticalBar {
                // The color reaches a toolbar's plain image and not the symbol of its `Label`.
                Image(systemName: "chevron.right")
                    .prominentLabel()
            } else {
                HStack {
                    Text("Next")
                    Image(systemName: "chevron.right")
                }
                .barLabel()
                .prominentLabel()
            }
        }
        .buttonStyle(.glassProminent)
        .accessibilityLabel("Next")
        .accessibilityFocused($focus, equals: .next)
    }

    private func animated(_ action: () -> Void) {
        animated(from: focus, action)
    }

    private func animated(from held: PrayerCardFocus?, _ action: () -> Void) {
        let moves = session.moves
        // The top card slides, or the faces cross-fade with Reduce Motion.
        withAnimation(reduceMotion ? .easeInOut : .snappy, action) {
            // Only now is the new face or the completion title there to take focus. A nil write would
            // dismiss VoiceOver's focus.
            if session.moves > moves, let target = session.focus(afterMoveFrom: held) { focus = target }
        }
        if session.showsRecordingFailure { focusAtFailure = held }
    }
}

/// The auto-advance button is drawn prominent and reads "On" while auto-advance is on.
private struct ProminentWhileOn: ViewModifier {
    let isOn: Bool

    func body(content: Content) -> some View {
        if isOn {
            content
                // A toolbar `Menu` draws `.glassProminent` as a plain button.
                .buttonStyle(.borderedProminent)
                .accessibilityValue("On")
        } else {
            content
        }
    }
}

private extension View {
    /// Bar text stops growing here, or Next moves into an overflow menu on a 375 pt screen.
    func barLabel() -> some View {
        dynamicTypeSize(...DynamicTypeSize.xLarge)
            .accessibilityShowsLargeContentViewer()
    }

    /// Reports whether the system puts the toolbar in a side rail.
    @ViewBuilder
    func onVerticalBarChange(_ action: @escaping (Bool) -> Void) -> some View {
        if #available(iOS 27.1, *) {
            modifier(VerticalBarReader(action: action))
        } else {
            self
        }
    }
}

@available(iOS 27.1, *)
private struct VerticalBarReader: ViewModifier {
    @Environment(\.toolbarVerticalEdge) private var edge
    let action: (Bool) -> Void

    func body(content: Content) -> some View {
        content.onChange(of: edge != nil, initial: true) { action($1) }
    }
}

private struct PrayerSessionCompletion: View {
    let message: String
    let isSwiping: Bool
    let showsDone: Bool
    let focus: AccessibilityFocusState<PrayerCardFocus?>.Binding
    let done: () -> Void

    var body: some View {
        ScrollView {
            VStack(spacing: 20) {
                Image(systemName: "checkmark.circle.fill")
                    .font(.system(size: 64))
                    .foregroundStyle(.tint)
                    .accessibilityHidden(true)
                Text(message)
                    .font(.title.bold())
                    .multilineTextAlignment(.center)
                    .accessibilityAddTraits(.isHeader)
                    .accessibilityFocused(focus, equals: .completionTitle)
            }
            .padding(.horizontal, 16)
            .frame(maxWidth: .infinity)
        }
        .defaultScrollAnchor(.center, for: .alignment)
        .scrollBounceBehavior(.basedOnSize)
        .safeAreaBar(edge: .bottom) {
            if showsDone {
                PrayerSessionDoneButton(isSwiping: isSwiping, focus: focus, done: done)
                    .padding(.bottom, 8)
            }
        }
    }
}

private struct PrayerSessionDoneButton: View {
    let isSwiping: Bool
    let focus: AccessibilityFocusState<PrayerCardFocus?>.Binding
    let done: () -> Void

    var body: some View {
        Button(action: done) {
            Text("Done")
                .bold()
                .frame(maxWidth: .infinity)
                .prominentLabel()
        }
        .buttonStyle(.glassProminent)
        .controlSize(.large)
        // A swipe that starts on Done must not also end the session.
        .disabled(isSwiping)
        .accessibilityFocused(focus, equals: .done)
        .frame(maxWidth: 600)
        .padding(.horizontal, 16)
    }
}
