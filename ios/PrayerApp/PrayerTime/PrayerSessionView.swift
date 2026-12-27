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
    /// The area between the bars.
    @State private var space = CGSize.zero
    @State private var measurements = PrayerSession.FaceMeasurements()
    @GestureState private var isSwiping = false

    init(session: PrayerSession) {
        self.session = session
    }

    var body: some View {
        NavigationStack {
            cardArea
                .navigationBarTitleDisplayMode(.inline)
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
                .alert("Couldn't Mark Answered", isPresented: errorBinding) {
                    Button("OK") {}
                } message: {
                    Text(session.errorMessage ?? "")
                }
                .alert("Couldn't Record Prayer", isPresented: Bindable(session).showsRecordingFailure) {
                    // A turn later, after the alert has cleared its binding, or that would clear this try's failure.
                    Button("Try Again") { Task { animated { session.next() } } }
                    Button("Continue Without Recording") { animated { session.continueWithoutRecording() } }
                } message: {
                    Text(session.recordingFailure ?? "")
                }
                .onChange(of: session.showsRecordingFailure) { _, failed in
                    isPaused = PrayerSession.isPaused(isPaused, isAuto: isAuto, recordingFailed: failed)
                }
                .task(id: isAuto && !isPaused && !session.isComplete) {
                    guard isAuto && !isPaused && !session.isComplete else { return }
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
                .toolbar {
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
                    if let count = session.countText {
                        ToolbarItem(placement: .principal) {
                            Text(count)
                                .monospacedDigit()
                                .accessibilityIdentifier("PrayerSession_Title")
                        }
                    }
                    bottomBar
                }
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
        ZStack {
            // Fills the area between the bars, which the card is sized to.
            Color.clear
                .onGeometryChange(for: CGSize.self) { $0.size } action: { size in
                    space.width = size.width
                    // The completion screen has no bottom bar, so its height is not a card's.
                    if !session.isComplete { space.height = size.height }
                }
            content
        }
        .background {
            if let cardSize {
                IndexCardRuler(
                    session: session, size: cardSize, line: line(for: cardSize), measurements: $measurements)
            }
        }
        .background(.prayerTimeBackground)
    }

    private var cardSize: IndexCardStackSize? {
        guard space.width > 0, space.height > 0 else { return nil }
        return .pick(
            space: space, horizontal: horizontalSizeClass, vertical: verticalSizeClass,
            isAccessibilitySize: dynamicTypeSize.isAccessibilitySize)
    }

    private func line(for size: IndexCardStackSize) -> CGFloat {
        size.isLarge ? largeLineSpacing : lineSpacing
    }

    private var currentMeasurements: PrayerSession.FaceMeasurements {
        var current = measurements
        if let cardSize {
            // The card's bottom border is no room for a prayer, and one ruled line stays blank between prayers.
            current.faceSize = CGSize(width: cardSize.card.width, height: cardSize.card.height - 1)
            current.spacing = line(for: cardSize)
        }
        current.isAccessibilitySize = dynamicTypeSize.isAccessibilitySize
        return current
    }

    private var content: some View {
        ZStack {
            if session.isComplete {
                completion
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .accessibilityAction(named: "Previous") { animated { session.previous() } }
            }
            if let cardSize {
                IndexCardStack(
                    session: session, size: cardSize, line: line(for: cardSize), exit: space.width * 1.5,
                    isSwiping: isSwiping)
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

    private var completion: some View {
        PrayerSessionCompletion(isSwiping: isSwiping) { services.prayerSession = nil }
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
            // A toolbar cuts a `Label` down to its symbol whatever its style, so the bar's words are plain views.
            HStack {
                Image(systemName: "chevron.left")
                Text("Previous")
            }
            .barLabel()
        }
        .disabled(session.isFirst)
        .accessibilityLabel("Previous")
    }

    private var pauseResumeButton: some View {
        Button {
            isPaused ? resumeAuto() : pauseAuto()
        } label: {
            HStack {
                Image(systemName: isPaused ? "play.fill" : "pause.fill")
                Text(isPaused ? "Resume" : "Pause")
            }
            .barLabel()
        }
        .accessibilityLabel(isPaused ? "Resume" : "Pause")
        .accessibilityIdentifier("PrayerSession_PauseResume")
    }

    private var nextButton: some View {
        Button {
            animated { session.next() }
        } label: {
            HStack {
                Text("Next")
                Image(systemName: "chevron.right")
            }
            .barLabel()
            .prominentLabel()
        }
        .buttonStyle(.glassProminent)
        .accessibilityLabel("Next")
    }

    private func animated(_ action: () -> Void) {
        // The top card slides, or the faces cross-fade with Reduce Motion.
        withAnimation(reduceMotion ? .easeInOut : .snappy, action)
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
}

private struct PrayerSessionCompletion: View {
    let isSwiping: Bool
    let done: () -> Void

    var body: some View {
        ScrollView {
            VStack(spacing: 20) {
                Image(systemName: "checkmark.circle.fill")
                    .font(.system(size: 64))
                    .foregroundStyle(.tint)
                    .accessibilityHidden(true)
                Text("You've prayed through all your cards")
                    .font(.title.bold())
                    .multilineTextAlignment(.center)
            }
            .padding(.horizontal, 16)
            .frame(maxWidth: .infinity)
        }
        .defaultScrollAnchor(.center, for: .alignment)
        .scrollBounceBehavior(.basedOnSize)
        .safeAreaBar(edge: .bottom) {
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
            .frame(maxWidth: 600)
            .padding(.horizontal, 16)
            .padding(.bottom, 8)
        }
    }
}
