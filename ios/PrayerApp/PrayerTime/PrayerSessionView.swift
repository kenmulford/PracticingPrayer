import PrayerKit
import SwiftUI

private let faceSpacing: CGFloat = 16

struct PrayerSessionView: View {
    @Environment(AppServices.self) private var services
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @Environment(\.scenePhase) private var scenePhase
    let session: PrayerSession
    @State private var isAuto = false
    @State private var isPaused = false
    @State private var secondsRemaining = 0
    @State private var interval = 30
    @State private var measurements = PrayerSession.FaceMeasurements(spacing: faceSpacing)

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
                        Button {
                            services.prayerSession = nil
                        } label: {
                            Label("Close", systemImage: "xmark")
                        }
                        .accessibilityLabel("Close")
                        .accessibilityIdentifier("PrayerSession_Close")
                    }
                    ToolbarItem(placement: .topBarTrailing) {
                        autoMenu
                    }
                    if let face = session.face {
                        ToolbarItem(placement: .principal) {
                            Text("Card \(face.cardIndex + 1) of \(session.cardCount)")
                                .monospacedDigit()
                                .accessibilityIdentifier("PrayerSession_Title")
                        }
                        ToolbarItemGroup(placement: .bottomBar) {
                            bottomBar
                        }
                    }
                }
        }
    }

    private var errorBinding: Binding<Bool> {
        Binding(get: { session.errorMessage != nil }, set: { if !$0 { session.errorMessage = nil } })
    }

    private var autoMenu: some View {
        Menu {
            Toggle("Auto Advance", isOn: Binding(get: { isAuto }, set: { $0 ? startAuto() : stopAuto() }))
                .disabled(session.isComplete)
                .accessibilityIdentifier("PrayerSession_AutoToggle")
            Picker("Interval", selection: Binding(get: { interval }, set: setInterval)) {
                Text("30 Seconds").tag(30)
                Text("1 Minute").tag(60)
                Text("2 Minutes").tag(120)
            }
            .accessibilityIdentifier("PrayerSession_IntervalPicker")
        } label: {
            Label("Auto Advance", systemImage: "timer")
        }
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
            // Fills the area between the bars, which is the size of a face.
            Color.clear
                .onGeometryChange(for: CGSize.self) { $0.size } action: { size in
                    measurements.faceSize.width = size.width
                    // The completion screen has no bottom bar, so its height is not a face's.
                    if !session.isComplete { measurements.faceSize.height = size.height }
                }
            content
        }
        .background {
            PrayerSessionRuler(session: session, measurements: $measurements)
        }
    }

    private var currentMeasurements: PrayerSession.FaceMeasurements {
        var current = measurements
        current.isAccessibilitySize = dynamicTypeSize.isAccessibilitySize
        return current
    }

    @ViewBuilder
    private var content: some View {
        if reduceMotion {
            page(at: session.faceIndex)
                .id(session.faceIndex)
                .transition(.opacity)
        } else {
            let layout = session.layout
            TabView(
                selection: Binding(get: { session.faceIndex }, set: { session.move(to: $0, layout: layout) })
            ) {
                ForEach(Array(session.faces.enumerated()), id: \.element.id) { index, face in
                    PrayerSessionPage(session: session, face: face).tag(index)
                }
                completion.tag(session.faces.count)
            }
            .tabViewStyle(.page(indexDisplayMode: .never))
            // A regrouping builds a new pager, so the old one cannot turn its changed pages into moves.
            .id(layout)
        }
    }

    @ViewBuilder
    private func page(at index: Int) -> some View {
        if index < session.faces.count {
            PrayerSessionPage(session: session, face: session.faces[index])
        } else {
            // No pager exists with Reduce Motion, so the completion screen takes its own way back.
            completion
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .contentShape(Rectangle())
                .simultaneousGesture(DragGesture().onEnded { drag in
                    if PrayerSession.isSwipeBack(drag.translation) { animated { session.previous() } }
                })
                .accessibilityAction(named: "Previous") { animated { session.previous() } }
        }
    }

    private var completion: some View {
        PrayerSessionCompletion { services.prayerSession = nil }
    }

    @ViewBuilder
    private var bottomBar: some View {
        Button {
            animated { session.previous() }
        } label: {
            Label("Previous", systemImage: "chevron.left")
        }
        .disabled(session.isFirst)
        .accessibilityLabel("Previous")
        Spacer()
        if isAuto {
            Button {
                isPaused ? resumeAuto() : pauseAuto()
            } label: {
                if isPaused {
                    Label("Resume", systemImage: "play.fill")
                } else {
                    Label("Pause", systemImage: "pause.fill")
                }
            }
            .accessibilityLabel(isPaused ? "Resume" : "Pause")
            .accessibilityIdentifier("PrayerSession_PauseResume")
        }
        Button {
            animated { session.next() }
        } label: {
            Label("Next", systemImage: "chevron.right")
        }
        .buttonStyle(.glassProminent)
        .accessibilityLabel("Next")
    }

    private func animated(_ action: () -> Void) {
        if reduceMotion {
            withAnimation(.easeInOut, action)
        } else {
            action()
        }
    }
}

/// The name and the prayers scroll together, so a long name and a tall prayer are never cut off.
private struct PrayerSessionPage: View {
    let session: PrayerSession
    let face: PrayerSession.Face

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: faceSpacing) {
                PrayerSessionHeader(title: face.cardTitle, number: face.number, count: face.count)
                ForEach(face.items, id: \.record.id) { item in
                    PrayerSessionRow(session: session, item: item)
                }
            }
            .faceColumn()
        }
    }
}

private struct PrayerSessionHeader: View {
    let title: String
    let number: Int
    let count: Int

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 12) {
            Text(title)
                .font(.title2.bold())
                .accessibilityAddTraits(.isHeader)
                .frame(maxWidth: .infinity, alignment: .leading)
            if count > 1 {
                Text("\(number) of \(count)")
                    .font(.subheadline)
                    .monospacedDigit()
                    .foregroundStyle(.secondaryText)
                    .fixedSize()
            }
        }
    }
}

private struct PrayerSessionRow: View {
    let session: PrayerSession
    let item: PrayerListItem

    var body: some View {
        let isAnswered = session.isAnswered(item)
        HStack(alignment: .firstTextBaseline, spacing: 8) {
            Button {
                session.toggleAnswered(item)
            } label: {
                Image(systemName: isAnswered ? "checkmark.circle.fill" : "circle")
                    .font(.title2)
                    .frame(minWidth: 44, minHeight: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.borderless)
            .accessibilityLabel(PrayerSession.circleLabel(item.record.title, isAnswered: isAnswered))
            VStack(alignment: .leading, spacing: 4) {
                Text(item.record.title)
                    .font(.title3.weight(.semibold))
                if let details = item.record.details, !details.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    Text(details)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}

/// Every name and prayer laid out at the face width and never seen, for the heights the face split reads.
private struct PrayerSessionRuler: View {
    let session: PrayerSession
    @Binding var measurements: PrayerSession.FaceMeasurements

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            ForEach(session.cards, id: \.[0].record.prayerCardId) { prayers in
                let card = prayers[0]
                PrayerSessionHeader(title: card.cardTitle, number: 1, count: 1)
                    .onGeometryChange(for: CGFloat.self) { $0.size.height } action: {
                        measurements.nameHeights[card.record.prayerCardId] = $0
                    }
                PrayerSessionHeader(title: card.cardTitle, number: prayers.count, count: prayers.count)
                    .onGeometryChange(for: CGFloat.self) { $0.size.height } action: {
                        measurements.numberedNameHeights[card.record.prayerCardId] = $0
                    }
            }
            ForEach(session.items, id: \.record.id) { item in
                PrayerSessionRow(session: session, item: item)
                    .onGeometryChange(for: CGFloat.self) { $0.size.height } action: {
                        measurements.prayerHeights[item.record.id] = $0
                    }
            }
        }
        .faceColumn()
        .fixedSize(horizontal: false, vertical: true)
        .hidden()
        .accessibilityHidden(true)
    }
}

private extension View {
    func faceColumn() -> some View {
        frame(maxWidth: 700, alignment: .leading)
            .padding(.horizontal)
            .frame(maxWidth: .infinity)
    }
}

private struct PrayerSessionCompletion: View {
    let done: () -> Void

    var body: some View {
        ContentUnavailableView {
            Label("You've prayed through all your prayers!", systemImage: "checkmark.circle")
        } actions: {
            Button("Done", action: done)
                .buttonStyle(.glassProminent)
        }
    }
}
